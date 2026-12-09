package com.facebeauty;

import android.os.SystemClock;

import java.util.ArrayList;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Frame-accurate beauty rendering for video calls and recording.
 *
 * <p>The landmark model is slower than the camera on low-end phones (60-100 ms vs 33-40 ms per
 * frame). Drawing the newest frame with the newest landmarks makes lipstick and makeup trail the
 * face. Instead, each camera frame is copied into a small GPU queue and drawn only once landmarks
 * for its own moment exist: exact for frames the model saw, interpolated between the detections
 * before and after for the others. Effects stay locked to the face during fast head turns, at the
 * cost of a short constant delay (about one to two detection times).
 *
 * <p>GL thread only, except {@link #setParams}. Usage per camera frame: {@link #submit}, release
 * the camera frame, then {@link #drain}. Also call {@link #drain} when the tracker reports a
 * result ({@link FaceTracker#setListener}), since that is what makes queued frames ready.
 *
 * <p>Live previews use {@link #drainPreview} instead: one frame drawn per camera frame, a short
 * constant number of frames behind the camera, with landmarks interpolated where a later
 * detection already exists and extrapolated a little where not (see {@link PreviewPacer}). The
 * preview then always runs at the camera's frame rate, whatever the model's speed.
 *
 * <p>With optical-flow tracking ({@link BeautyConfig#flowTracking}, GLES3) the preview runs only
 * one frame behind the camera instead: each frame's small luma image goes to a worker thread
 * ({@link FlowWorker}) that carries the newest detection's landmarks forward to it with optical
 * flow, so effects stay on the face without waiting for the model.
 */
public final class SyncedBeautyRenderer {

    /** Receives each finished frame right after it is drawn into the target. */
    public interface Output {
        void onFrameRendered(long timestampNs);
    }

    private static final int MAX_RESULTS = 16;
    /** Never draw a frame with landmarks older than this, even for a still face. */
    private static final long STILL_MAX_GAP_NS = 200_000_000L;
    /**
     * Extrapolation limits. Measured on a talking-head video with 55-80 ms detections: continuing
     * the last motion at 0.8x for at most 120 ms halves the error of simply reusing the newest
     * landmarks; further ahead the guess is worse than no guess on head turns.
     */
    private static final float PREDICT_GAIN = 0.8f;
    private static final long PREDICT_MAX_AHEAD_NS = 120_000_000L;
    /** Two detections further apart than this do not give a usable velocity. */
    private static final long PREDICT_MAX_GAP_NS = 250_000_000L;
    /** Frames the preview runs behind the camera with flow tracking (the luma readback and
     * tracking of a frame finish well within one frame period). */
    static final int FLOW_DELAY_FRAMES = 1;

    private final BeautyConfig config;
    private final FaceTracker tracker;
    private final BeautyRenderer renderer;
    private final long maxDelayNs;
    private final ConcurrentLinkedQueue<FaceFrame> incoming = new ConcurrentLinkedQueue<>();
    // Reused landmark blend buffers (GL thread): no per-frame float[] garbage.
    private final LandmarkInterpolator lerp = new LandmarkInterpolator();
    /** Newest detection seen and how fast the face moved into it (px/s; MAX_VALUE = unknown). */
    private FaceFrame newest;
    private float faceSpeedPx = Float.MAX_VALUE;
    private long lastFeedNs;
    /** Capture time and arrival of the frame now with the model, to measure landmark latency. */
    private long fedTs = Long.MIN_VALUE;
    private long fedArrivalNs;
    private final PreviewPacer pacer;
    private final AlignmentProbe probe = new AlignmentProbe();
    private volatile TruthProbe truth;
    /** Flow tracking for the live preview (see {@link #setFlowTracking}). */
    private boolean flowWanted;
    private boolean flowActive;
    private boolean flowPending;
    private volatile FlowWorker flow;
    private final LumaReadback luma = new LumaReadback();
    private int flowShown;
    private int flowMissed;

    // GL thread.
    private final Fbo[] slots;
    private final long[] slotTs;
    private final long[] slotArrival;
    private final boolean[] slotFed;
    private int head;
    private int count;
    private int width;
    private int height;
    private final ArrayList<FaceFrame> results = new ArrayList<>();
    private final float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

    /**
     * @param maxDelayMs longest a frame may wait for its landmarks before it is drawn with the
     *                   latest ones available (bounds the added latency if the model stalls)
     */
    public SyncedBeautyRenderer(BeautyConfig config, FaceTracker tracker, int maxDelayMs) {
        this(config, tracker, maxDelayMs, null);
    }

    /**
     * @param onLandmarks optional, called on the tracker thread whenever new landmarks arrive;
     *                    use it to schedule {@link #drain} on the GL thread
     */
    public SyncedBeautyRenderer(BeautyConfig config, FaceTracker tracker, int maxDelayMs, Runnable onLandmarks) {
        this.config = config;
        this.tracker = tracker;
        this.maxDelayNs = maxDelayMs * 1_000_000L;
        renderer = new BeautyRenderer(config, null);
        renderer.asyncLut = true;
        // Interpolation already smooths over time; keep the jitter filter light so it adds no lag.
        // A faster speed estimate (4 Hz instead of 1) stops it trailing at motion onset (mouth
        // opening, head starting to turn); simulated on a talking-head clip this lowers the
        // lip/eye error by about 10 % for 5 % more jitter.
        tracker.setSmoothing(6f, 40f, 4f);
        tracker.setListener(frame -> {
            incoming.add(frame);
            FlowWorker fw = flow;
            if (fw != null) fw.onDetection(frame);
            if (onLandmarks != null) onLandmarks.run();
        });
        pacer = new PreviewPacer(config.maxPreviewDelayMs * 1_000_000L);
        // Enough slots for max delay at 30 fps plus headroom.
        int n = Math.max(3, (int) Math.ceil(Math.max(maxDelayMs, config.maxPreviewDelayMs) / 33.0) + 2);
        slots = new Fbo[n];
        slotTs = new long[n];
        slotArrival = new long[n];
        slotFed = new boolean[n];
        for (int i = 0; i < n; i++) slots[i] = new Fbo();
    }

    public void setParams(BeautyParams p) {
        renderer.setParams(p);
    }

    /**
     * Debugging: draws the landmarks each frame is rendered with as coloured dots on the output
     * (lips red, eyes cyan, brows yellow), to see whether tracking stays on the face. Any thread.
     */
    public void setDebugLandmarks(boolean on) {
        renderer.debugLandmarks = on;
    }

    /** Testing only: measure every drawn frame's landmarks against an independent detection. */
    void setTruthProbe(TruthProbe probe) {
        truth = probe;
    }

    /**
     * Live preview only ({@link #drainPreview}): track landmarks with optical flow and run one
     * frame behind the camera (see {@link BeautyConfig#flowTracking}). Needs a GLES3 context, else
     * ignored. Call before {@link #init}. Video pipelines ({@link #drain}) must leave it off: the
     * landmark jitter filter is turned off while it is on.
     */
    void setFlowTracking(boolean on) {
        flowWanted = on;
    }

    /** True if the preview is tracked with optical flow (set at {@link #init}). */
    public boolean isFlowTracking() {
        return flowActive;
    }

    public void init() {
        renderer.init();
        luma.reset();
        flowActive = flowWanted && LumaReadback.isSupported();
        flowPending = false;
        if (flowActive) {
            if (flow == null) flow = new FlowWorker(config.maxFaces);
            else flow.reset();
            // Flow carries the motion and the filter in FlowTracker removes jitter; smoothing the
            // detections as well only adds lag (simulated: 15-40 % more error).
            tracker.setSmoothing(LandmarkSmoother.OFF, 0f, LandmarkSmoother.DEFAULT_D_CUTOFF);
        } else {
            FlowWorker fw = flow;
            flow = null;
            if (fw != null) fw.release();
            tracker.setSmoothing(6f, 40f, 4f);
        }
        for (Fbo f : slots) f.framebuffer = 0;
        head = count = 0;
        results.clear();
        newest = null;
        faceSpeedPx = Float.MAX_VALUE;
        lastFeedNs = 0;
        fedTs = Long.MIN_VALUE;
        pacer.reset();
        probe.reset();
    }

    /** Draws a finished frame (e.g. the target texture of {@link #drain}) onto the screen. */
    void present(int texture, int w, int h, BeautyRenderer.Target out) {
        renderer.present(texture, w, h, out);
    }

    /** Frames waiting for landmarks. */
    public int getQueuedFrames() {
        return count;
    }

    /**
     * Copies a camera frame into the queue and hands a small copy to the landmark model when it
     * is idle. The source texture is not used after this returns.
     *
     * @param out used only if the queue is full and the oldest frame must be drawn early
     */
    public void submit(int texture, boolean oes, float[] texMatrix, int w, int h, long timestampNs,
                       BeautyRenderer.Target target, Output out) {
        if (w != width || h != height) {
            // Resolution change: flush what we have, then resize the slots.
            drain(target, out, true);
            width = w;
            height = h;
        }
        if (count == slots.length) drainOne(target, out, true);
        int slot = (head + count) % slots.length;
        slots[slot].ensure(w, h);
        renderer.copyFrame(texture, oes, texMatrix, slots[slot]);
        if (flowActive) luma.capture(slots[slot].texture, w, h, timestampNs);
        slotTs[slot] = timestampNs;
        slotArrival[slot] = SystemClock.elapsedRealtimeNanos();
        slotFed[slot] = false;
        count++;
        feedNewestIfIdle();
    }

    /**
     * Gives the model the newest frame it has not seen, as soon as it is free (at a reduced rate
     * while the face holds still). Also completes an in-flight async readback.
     */
    private void feedNewestIfIdle() {
        FlowWorker fw = flow;
        if (flowActive && fw != null) flowPending = luma.poll(fw);
        // Take finished results first: they are matched to the frame now with the model (latency).
        collectResults();
        if (renderer.pollReadback(tracker)) return;
        if (count == 0 || !tracker.isIdle()) return;
        int slot = (head + count - 1) % slots.length;
        if (slotFed[slot]) return;
        long now = SystemClock.elapsedRealtimeNanos();
        if (config.stillDetectionFps > 0 && isStill(STILL_MAX_GAP_NS)
                && now - lastFeedNs < 1_000_000_000L / config.stillDetectionFps) {
            return;
        }
        slotFed[slot] = true;
        lastFeedNs = now;
        fedTs = slotTs[slot];
        fedArrivalNs = slotArrival[slot];
        renderer.feedTracker(tracker, slots[slot].texture, false, identity, width, height, slotTs[slot]);
    }

    /**
     * Lets a finished async readback reach the model, and gives the model the newest frame if it
     * is idle, without waiting for the next camera frame.
     *
     * @return true while a detection readback is still in flight on the GPU: poll again shortly
     *         (a few ms), otherwise the model idles until the next camera frame
     */
    public boolean pollTracker() {
        feedNewestIfIdle();
        return renderer.isReadbackPending() || flowPending;
    }

    /**
     * Draws every queued frame whose landmarks are known (or that waited too long), oldest first.
     * Use this for video (recording, calls), where every frame must be delivered.
     *
     * @param force draw everything now, e.g. before stopping
     */
    public void drain(BeautyRenderer.Target target, Output out, boolean force) {
        drain(target, out, force, Integer.MAX_VALUE);
    }

    /**
     * Like {@link #drain(BeautyRenderer.Target, Output, boolean)}, but draws at most {@code max}
     * frames. Lets a caller pace its output, e.g. one frame per consumer hand-off, instead of
     * drawing a burst whenever a detection lands.
     *
     * @return the number of frames drawn
     */
    public int drain(BeautyRenderer.Target target, Output out, boolean force, int max) {
        feedNewestIfIdle();
        int drawn = 0;
        while (drawn < max && count > 0 && drainOne(target, out, force)) {
            drawn++;
        }
        return drawn;
    }

    /**
     * Preview variant of {@link #drain}: draws only the newest frame that is ready and drops the
     * older ready ones, which would be overwritten before ever reaching the screen. On phones
     * where the model is slower than the camera this saves one or two full renders per detection.
     */
    public void drainLatest(BeautyRenderer.Target target, Output out) {
        feedNewestIfIdle();
        collectResults();
        long now = SystemClock.elapsedRealtimeNanos();
        for (int i = count - 1; i >= 0; i--) {
            int slot = (head + i) % slots.length;
            FaceFrame faces = facesFor(slot, false, now);
            if (faces == null) continue;
            renderSlot(slot, faces, target, out);
            head = (slot + 1) % slots.length;
            count -= i + 1;
            pruneResults(count > 0 ? slotTs[head] : slotTs[slot]);
            return;
        }
    }

    /**
     * Live-preview pacing: call on every GL wake-up, with {@code newFrame} true right after
     * {@link #submit} of a new camera frame. Draws exactly one frame per camera frame, a few
     * frames behind the newest (see {@link PreviewPacer}), so the preview keeps the camera's
     * frame rate even when the landmark model is several times slower. Older queued frames are
     * dropped (they would never reach the screen). Wake-ups without a new frame (new landmarks)
     * only feed the model.
     *
     * @return true if a frame was drawn into {@code target}
     */
    public boolean drainPreview(BeautyRenderer.Target target, Output out, boolean newFrame) {
        feedNewestIfIdle();
        collectResults();
        if (!newFrame || count == 0) return false;
        int newestSlot = (head + count - 1) % slots.length;
        pacer.onFrame(slotArrival[newestSlot]);
        // Always the full delay, even for a still face or none: every change of the delay
        // repeats or skips a frame, and measured on a talking-head video, winding it down while
        // the face looked still (as the video pipelines skip their wait) cost 1-2 fps in repeated
        // frames and doubled the lip/eyelid error at motion onset (p90 10-12 px vs 5-8 px).
        int behind = flowActive ? FLOW_DELAY_FRAMES : pacer.next();
        // Not enough frames queued yet (start, or the delay just grew by a step): show nothing
        // new this time, so the queue fills up to the delay. Drawing the newest frame instead
        // would empty the queue every time and the delay would never take effect.
        if (count - 1 < behind) return false;
        int i = count - 1 - behind;
        int slot = (head + i) % slots.length;
        FaceFrame faces = null;
        float confidence = 1f;
        FlowWorker fw = flow;
        if (flowActive && fw != null) {
            faces = fw.estimate(slotTs[slot]);
            flowShown++;
            if (faces == null) flowMissed++;
            else confidence = fw.estimateConfidence();
        }
        boolean tracked = faces != null;
        if (faces == null) faces = facesFor(slot, true, SystemClock.elapsedRealtimeNanos());
        if (faces == null) faces = FaceFrame.EMPTY;
        if (slotFed[slot]) {
            FaceFrame own = resultFor(slotTs[slot]);
            if (own == null) {
                probe.drawn(slotTs[slot], faces, newest);
            } else if (tracked) {
                // Its own landmarks already exist but the tracked ones were drawn: score now.
                probe.drawn(slotTs[slot], faces, newest);
                probe.detected(own, width, height);
            } else {
                probe.drawnExact();
            }
        }
        renderSlot(slot, faces, confidence, target, out);
        head = (slot + 1) % slots.length;
        count -= i + 1;
        pruneResults(count > 0 ? slotTs[head] : slotTs[slot]);
        return true;
    }

    private FaceFrame resultFor(long ts) {
        for (int i = results.size() - 1; i >= 0; i--) {
            if (results.get(i).timestampNs == ts) return results.get(i);
        }
        return null;
    }

    /** Frames the preview currently runs behind the camera ({@link #drainPreview}). */
    public int getPreviewDelayFrames() {
        return flowActive ? FLOW_DELAY_FRAMES : pacer.delayFrames();
    }

    /**
     * Flow-tracking diagnostics since the last call: {worker ms per frame (smoothed), share of
     * drawn frames that had no tracked landmarks and fell back to interpolation/extrapolation,
     * frames skipped because the worker was busy}. Zeros when flow tracking is off.
     */
    public float[] takeFlowStats() {
        FlowWorker fw = flow;
        if (!flowActive || fw == null) return new float[3];
        float missed = flowShown > 0 ? flowMissed / (float) flowShown : 0f;
        flowShown = flowMissed = 0;
        return new float[]{fw.getTrackMs(), missed, fw.takeDropped()};
    }

    /** Smoothed time from a frame's arrival to its landmarks, ms. */
    public float getLandmarkLatencyMs() {
        return pacer.latencyMs();
    }

    /**
     * Diagnostics for the preview ({@link #drainPreview}): how far the landmarks a frame was
     * drawn with were from the landmarks later detected for that very frame, in input pixels
     * (mean over all landmarks), since the last call, over the frames the model saw. {mean,
     * 95th percentile, mean of the predicted frames had the newest landmarks been used unchanged,
     * frames, of which drawn with predicted landmarks, largest lip/eyelid point error: median,
     * 90th percentile}. Frames drawn with their own landmarks count as 0.
     */
    public float[] takeAlignmentStats() {
        return probe.take();
    }

    private boolean drainOne(BeautyRenderer.Target target, Output out, boolean force) {
        collectResults();
        int slot = head;
        FaceFrame faces = facesFor(slot, force, SystemClock.elapsedRealtimeNanos());
        if (faces == null) return false;
        renderSlot(slot, faces, target, out);
        head = (head + 1) % slots.length;
        count--;
        pruneResults(count > 0 ? slotTs[head] : slotTs[slot]);
        return true;
    }

    private void renderSlot(int slot, FaceFrame faces, BeautyRenderer.Target target, Output out) {
        renderSlot(slot, faces, 1f, target, out);
    }

    /** @param confidence how much {@code faces} can be trusted (flow tracking), see BeautyRenderer */
    private void renderSlot(int slot, FaceFrame faces, float confidence, BeautyRenderer.Target target, Output out) {
        renderer.setSyncedFaces(faces, confidence);
        renderer.render(slots[slot].texture, false, identity, width, height, target);
        TruthProbe tp = truth;
        if (tp != null) tp.onDrawn(slots[slot].framebuffer, width, height, slotTs[slot], faces, renderer.effectPresence());
        out.onFrameRendered(slotTs[slot]);
    }

    /**
     * Landmarks to draw {@code slot} with, or null if it should keep waiting for them. Drawn
     * without its own landmarks (forced, waited too long), a frame gets the newest ones moved
     * along the face's recent motion rather than the stale ones as they are.
     */
    private FaceFrame facesFor(int slot, boolean force, long nowNs) {
        long ts = slotTs[slot];
        FaceFrame prev = null;
        FaceFrame before = null;
        FaceFrame after = null;
        for (FaceFrame r : results) {
            if (r.timestampNs <= ts) {
                prev = before;
                before = r;
            }
            if (r.timestampNs >= ts && after == null) after = r;
        }
        if (after != null) return lerp.interpolate(before != null ? before : after, after, ts);
        // A still face is where it was at the last detection: draw now instead of waiting.
        if (before != null && isStill(ts - before.timestampNs)) return before;
        boolean waitedTooLong = nowNs - slotArrival[slot] > maxDelayNs;
        if (force || waitedTooLong || !tracker.isReady()) {
            if (before == null) return FaceFrame.EMPTY;
            return lerp.extrapolate(prev, before, ts, PREDICT_GAIN, PREDICT_MAX_AHEAD_NS, PREDICT_MAX_GAP_NS);
        }
        return null;
    }

    /** True if the face should have drifted less than the configured pixels over {@code gapNs}. */
    private boolean isStill(long gapNs) {
        float maxDrift = config.stillFaceDriftPx;
        if (maxDrift <= 0f || gapNs > STILL_MAX_GAP_NS || faceSpeedPx == Float.MAX_VALUE) return false;
        return faceSpeedPx * Math.max(0L, gapNs) / 1e9f <= maxDrift;
    }

    private void collectResults() {
        FaceFrame f;
        while ((f = incoming.poll()) != null) {
            if (f.timestampNs == fedTs) {
                pacer.onLatency(SystemClock.elapsedRealtimeNanos() - fedArrivalNs);
                fedTs = Long.MIN_VALUE;
            }
            probe.detected(f, width, height);
            if (newest != null && f.timestampNs > newest.timestampNs) faceSpeedPx = speedPx(newest, f);
            newest = f;
            results.add(f);
            if (results.size() > MAX_RESULTS) results.remove(0);
        }
    }

    /** Lip and eyelid points: where makeup sits and what moves most while the head holds still. */
    private static final int[][] KEY_POINTS = {FaceRegions.LIPS_OUTER, FaceRegions.LIPS_INNER,
            FaceRegions.LEFT_EYE, FaceRegions.RIGHT_EYE};

    /**
     * How fast the face moved between two detections, in px/s: the larger of the mean landmark
     * shift and the largest single lip or eyelid shift. A mean hides a mouth opening or a blink
     * (most points stay put), and lipstick drawn with stale landmarks then lands beside the lips.
     */
    private float speedPx(FaceFrame a, FaceFrame b) {
        float dt = (b.timestampNs - a.timestampNs) / 1e9f;
        if (a.faces.length != b.faces.length) return Float.MAX_VALUE;
        float worst = 0f;
        for (int f = 0; f < b.faces.length; f++) {
            float[] fa = a.faces[f], fb = b.faces[f];
            if (fa == null || fb == null || fa.length != fb.length) return Float.MAX_VALUE;
            worst = Math.max(worst, meanShift(fa, fb, null));
            if (fb.length >= FaceRegions.MIN_LANDMARKS * 2) {
                for (int[] idx : KEY_POINTS) worst = Math.max(worst, maxShift(fa, fb, idx));
            }
        }
        return worst / dt;
    }

    private float maxShift(float[] a, float[] b, int[] idx) {
        float max = 0f;
        for (int i : idx) {
            float dx = (b[2 * i] - a[2 * i]) * width;
            float dy = (b[2 * i + 1] - a[2 * i + 1]) * height;
            max = Math.max(max, dx * dx + dy * dy);
        }
        return (float) Math.sqrt(max);
    }

    private float meanShift(float[] a, float[] b, int[] idx) {
        int n = idx != null ? idx.length : a.length / 2;
        if (n == 0) return 0f;
        float sum = 0f;
        for (int k = 0; k < n; k++) {
            int i = idx != null ? idx[k] : k;
            float dx = (b[2 * i] - a[2 * i]) * width;
            float dy = (b[2 * i + 1] - a[2 * i + 1]) * height;
            sum += (float) Math.sqrt(dx * dx + dy * dy);
        }
        return sum / n;
    }

    /**
     * Keep the two newest results at or before {@code oldestNeeded} (the second one gives the
     * motion for extrapolation) and everything after them.
     */
    private void pruneResults(long oldestNeeded) {
        int keepFrom = 0;
        for (int i = 0; i < results.size(); i++) {
            if (results.get(i).timestampNs <= oldestNeeded) keepFrom = i;
        }
        keepFrom--;
        if (keepFrom > 0) results.subList(0, keepFrom).clear();
    }

    public void release() {
        tracker.setListener(null);
        FlowWorker fw = flow;
        flow = null;
        if (fw != null) fw.release();
        luma.release();
        renderer.release();
        for (Fbo f : slots) f.release();
        count = 0;
    }
}
