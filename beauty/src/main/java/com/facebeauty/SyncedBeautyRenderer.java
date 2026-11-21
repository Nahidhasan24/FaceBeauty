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
 */
public final class SyncedBeautyRenderer {

    /** Receives each finished frame right after it is drawn into the target. */
    public interface Output {
        void onFrameRendered(long timestampNs);
    }

    private static final int MAX_RESULTS = 16;
    /** Never draw a frame with landmarks older than this, even for a still face. */
    private static final long STILL_MAX_GAP_NS = 200_000_000L;

    private final BeautyConfig config;
    private final FaceTracker tracker;
    private final BeautyRenderer renderer;
    private final long maxDelayNs;
    private final ConcurrentLinkedQueue<FaceFrame> incoming = new ConcurrentLinkedQueue<>();
    /** Newest detection seen and how fast the face moved into it (px/s; MAX_VALUE = unknown). */
    private FaceFrame newest;
    private float faceSpeedPx = Float.MAX_VALUE;
    private long lastFeedNs;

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
        tracker.setSmoothing(3f, 40f);
        tracker.setListener(frame -> {
            incoming.add(frame);
            if (onLandmarks != null) onLandmarks.run();
        });
        // Enough slots for max delay at 30 fps plus headroom.
        int n = Math.max(3, (int) Math.ceil(maxDelayMs / 33.0) + 2);
        slots = new Fbo[n];
        slotTs = new long[n];
        slotArrival = new long[n];
        slotFed = new boolean[n];
        for (int i = 0; i < n; i++) slots[i] = new Fbo();
    }

    public void setParams(BeautyParams p) {
        renderer.setParams(p);
    }

    public void init() {
        renderer.init();
        for (Fbo f : slots) f.framebuffer = 0;
        head = count = 0;
        results.clear();
        newest = null;
        faceSpeedPx = Float.MAX_VALUE;
        lastFeedNs = 0;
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
        renderer.feedTracker(tracker, slots[slot].texture, false, identity, width, height, slotTs[slot]);
    }

    /** Lets a finished async readback reach the model without waiting for the next frame. */
    void pollTracker() {
        feedNewestIfIdle();
    }

    /**
     * Draws every queued frame whose landmarks are known (or that waited too long), oldest first.
     * Use this for video (recording, calls), where every frame must be delivered.
     *
     * @param force draw everything now, e.g. before stopping
     */
    public void drain(BeautyRenderer.Target target, Output out, boolean force) {
        feedNewestIfIdle();
        while (count > 0 && drainOne(target, out, force)) {
            // keep going
        }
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
        renderer.setSyncedFaces(faces);
        renderer.render(slots[slot].texture, false, identity, width, height, target);
        out.onFrameRendered(slotTs[slot]);
    }

    /** Landmarks to draw {@code slot} with, or null if it should keep waiting for them. */
    private FaceFrame facesFor(int slot, boolean force, long nowNs) {
        long ts = slotTs[slot];
        FaceFrame before = null;
        FaceFrame after = null;
        for (FaceFrame r : results) {
            if (r.timestampNs <= ts) before = r;
            if (r.timestampNs >= ts && after == null) after = r;
        }
        if (after != null) return interpolate(before != null ? before : after, after, ts);
        // A still face is where it was at the last detection: draw now instead of waiting.
        if (before != null && isStill(ts - before.timestampNs)) return before;
        boolean waitedTooLong = nowNs - slotArrival[slot] > maxDelayNs;
        if (force || waitedTooLong || !tracker.isReady()) return before != null ? before : FaceFrame.EMPTY;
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
            if (newest != null && f.timestampNs > newest.timestampNs) faceSpeedPx = speedPx(newest, f);
            newest = f;
            results.add(f);
            if (results.size() > MAX_RESULTS) results.remove(0);
        }
    }

    /**
     * How fast the face moved between two detections, in px/s: the larger of the mean landmark
     * shift and the mean lip shift (talking moves the lips while the head stays put).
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
                worst = Math.max(worst, meanShift(fa, fb, FaceRegions.LIPS_OUTER));
            }
        }
        return worst / dt;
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

    /** Keep the newest result at or before {@code oldestNeeded} and everything after it. */
    private void pruneResults(long oldestNeeded) {
        int keepFrom = 0;
        for (int i = 0; i < results.size(); i++) {
            if (results.get(i).timestampNs <= oldestNeeded) keepFrom = i;
        }
        if (keepFrom > 0) results.subList(0, keepFrom).clear();
    }

    /** Linear blend of two detections at time {@code ts}; nearest one if the faces differ. */
    private static FaceFrame interpolate(FaceFrame a, FaceFrame b, long ts) {
        if (a == b || a.timestampNs == b.timestampNs) return b;
        float t = (ts - a.timestampNs) / (float) (b.timestampNs - a.timestampNs);
        if (a.faces.length != b.faces.length) return t < 0.5f ? a : b;
        float[][] out = new float[b.faces.length][];
        for (int f = 0; f < out.length; f++) {
            float[] fa = a.faces[f], fb = b.faces[f];
            if (fa.length != fb.length) return t < 0.5f ? a : b;
            float[] o = new float[fb.length];
            for (int i = 0; i < o.length; i++) o[i] = fa[i] + (fb[i] - fa[i]) * t;
            out[f] = o;
        }
        return new FaceFrame(out, ts);
    }

    public void release() {
        tracker.setListener(null);
        renderer.release();
        for (Fbo f : slots) f.release();
        count = 0;
    }
}
