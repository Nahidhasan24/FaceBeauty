package com.facebeauty.livekit;

import android.content.Context;
import android.graphics.Matrix;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import com.facebeauty.BeautyConfig;
import com.facebeauty.BeautyParams;
import com.facebeauty.BeautyRenderer;
import com.facebeauty.FaceTracker;
import com.facebeauty.SyncedBeautyRenderer;
import com.facebeauty.WorkHint;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import livekit.org.webrtc.EglBase;
import livekit.org.webrtc.SurfaceTextureHelper;
import livekit.org.webrtc.VideoFrame;
import livekit.org.webrtc.VideoProcessor;
import livekit.org.webrtc.VideoSink;

/**
 * LiveKit/WebRTC {@link VideoProcessor} that beautifies the camera track before it is encoded.
 *
 * <pre>
 * BeautyVideoProcessor beauty = new BeautyVideoProcessor(context, room.getLkObjects().getEglBase());
 * LocalVideoTrack track = room.getLocalParticipant().createVideoTrack("camera", options, beauty);
 * beauty.setParams(BeautyParams.natural());
 * </pre>
 *
 * How it stays fast and aligned: camera frames arrive as GPU textures and never touch the CPU.
 * On a dedicated GL thread (context shared with LiveKit's) each frame is copied into a short GPU
 * queue ({@link SyncedBeautyRenderer}) and drawn once landmarks for that exact moment are known,
 * straight into the output SurfaceTexture that LiveKit encodes and previews from, with the
 * original capture timestamp. Makeup and lipstick therefore stay locked to the face even though
 * the landmark model is slower than the camera; the price is a short constant delay
 * ({@link BeautyConfig#maxSyncDelayMs} at most). An unfiltered frame is never sent while enabled.
 *
 * <p><b>Frame geometry.</b> By default ({@link #setPreserveOrientation}) every output frame has
 * the same buffer size and rotation as the camera frame it came from, whether it was processed
 * or passed through. Effects are computed upright internally and written back in sensor
 * orientation with WebRTC's rotation metadata, like WebRTC's own camera capturers. This keeps
 * the encoder input stable: turning an effect on or off, or hold-to-compare, does not change the
 * frame size (which makes hardware encoders re-initialise) and does not turn a landscape buffer
 * into a portrait one (which changes the simulcast layer sizes the publisher configured).
 */
public final class BeautyVideoProcessor implements VideoProcessor {

    private static final String TAG = "BeautyVideoProcessor";
    /** Longest {@link #dispose()} waits for the GL thread before giving up (and leaking). */
    private static final long DISPOSE_TIMEOUT_MS = 2000;
    /** Output frames are paced by the consumer, unless it has taken none for this long. */
    private static final long OUTPUT_STALL_MS = 100;

    private final BeautyConfig config;
    private final FaceTracker tracker;
    private final HandlerThread glThread;
    private final Handler glHandler;
    private final SurfaceTextureHelper output;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    // A frame was swapped into the output SurfaceTexture and its consumer has not taken it yet.
    // The SurfaceTexture queues one frame: swapping another before it is taken replaces (drops)
    // it, so frames are drawn one at a time, paced by the consumer.
    private final AtomicBoolean outputPending = new AtomicBoolean(false);
    private final FrameGeometry.RotationLog rotations = new FrameGeometry.RotationLog(32);

    private volatile VideoSink sink;
    private volatile BeautyParams params = BeautyParams.natural();
    private volatile boolean enabled = true;
    private volatile boolean preserveOrientation = true;
    private volatile boolean disposed;
    private volatile float fps;
    private volatile float inputFps;
    private volatile float frameMs;
    private int inputFrames;
    private long inputStartMs;

    /**
     * If false (default), frames are processed even while the track is unpublished, so a local
     * preview works before connecting. Set true to skip frames WebRTC would drop anyway
     * (encoder frame-rate limits, not published) and save power.
     */
    public volatile boolean allowDropping;

    // Handed from the capture thread to the GL thread; at most one in flight (guarded by busy).
    // getAndSet(null) on every consumer, so exactly one side (GL thread or dispose) releases it.
    private final AtomicReference<VideoFrame> pending = new AtomicReference<>();
    private final Runnable processPending = () -> {
        VideoFrame f = pending.getAndSet(null);
        if (f != null) process(f);
    };
    private final Runnable drainReadyTask = this::drainReady;
    private final Runnable pollTask = this::pollTracker;

    // GL thread only.
    private EglBase egl;
    /** Performance hint for this GL thread (see {@link WorkHint}). */
    private WorkHint glHint;
    private SyncedBeautyRenderer synced;
    private final BeautyRenderer.Target target = new BeautyRenderer.Target();
    private final SyncedBeautyRenderer.Output swap = this::onFrameRendered;
    private final Matrix rotation = new Matrix();
    private final Matrix texMatrix = new Matrix();
    private final float[] matrixValues = new float[9];
    private final float[] glMatrix = new float[16];
    private final int[] geometry = new int[3];
    private int outW;
    private int outH;
    private int outRotation;
    private boolean warnedNonTexture;
    private int frames;
    private long fpsStartMs;
    private long lastSwapNs;

    public BeautyVideoProcessor(Context context, EglBase rootEglBase) {
        this(context, rootEglBase, BeautyConfig.forDevice(context));
    }

    public BeautyVideoProcessor(Context context, EglBase rootEglBase, BeautyConfig config) {
        this.config = config;
        tracker = new FaceTracker(context, config);
        output = SurfaceTextureHelper.create("BeautyOutput", rootEglBase.getEglBaseContext());
        glThread = new HandlerThread("BeautyGL", Process.THREAD_PRIORITY_DISPLAY);
        glThread.start();
        glHandler = new Handler(glThread.getLooper());
        EglBase.Context shared = rootEglBase.getEglBaseContext();
        glHandler.post(() -> {
            egl = createEgl(shared);
            glHint = WorkHint.forCurrentThread(context, config.renderHintMs * 1_000_000L);
        });
    }

    /** Thread-safe; takes effect on the next frame. */
    public void setParams(BeautyParams p) {
        BeautyParams copy = p.copy();
        params = copy;
        SyncedBeautyRenderer r = synced;
        if (r != null) r.setParams(copy);
    }

    /** When disabled, camera frames pass through untouched (zero cost). */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * True (default): processed frames keep the camera frame's buffer size and rotation (see the
     * class docs). False: legacy behaviour, processed frames are pre-rotated upright with rotation
     * 0, so their geometry differs from pass-through frames. Thread-safe; applies from the next
     * frame (queued frames are flushed with the old geometry first).
     */
    public void setPreserveOrientation(boolean preserve) {
        preserveOrientation = preserve;
    }

    public boolean isPreserveOrientation() {
        return preserveOrientation;
    }

    /** Frames per second actually processed and sent. */
    public float getFps() {
        return fps;
    }

    /** Frames per second arriving from the camera. */
    public float getInputFps() {
        return inputFps;
    }

    /** GL time per processed frame, ms. */
    public float getFrameMs() {
        return frameMs;
    }

    /** Duration of the last landmark-model run, ms. */
    public float getDetectionMs() {
        return tracker.getDetectMs();
    }

    public boolean hasFace() {
        return tracker.getLatest().faces.length > 0;
    }

    /** Last face-model error (loading or detection), or null. */
    public Throwable getTrackerError() {
        return tracker.getError();
    }

    public BeautyConfig getConfig() {
        return config;
    }

    // ------------------------------------------------------------ VideoProcessor

    @Override
    public void setSink(VideoSink sink) {
        this.sink = sink;
    }

    @Override
    public void onCapturerStarted(boolean started) {
        if (!started || disposed) return;
        output.stopListening();
        output.startListening(this::deliverProcessed);
    }

    @Override
    public void onCapturerStopped() {
        output.stopListening();
    }

    @Override
    public void onFrameCaptured(VideoFrame frame, FrameAdaptationParameters parameters) {
        if (allowDropping) {
            VideoProcessor.super.onFrameCaptured(frame, parameters);
            return;
        }
        // Same as LiveKit's NoDropVideoProcessor: apply crop/scale but ignore the drop flag.
        VideoFrame adapted = VideoProcessor.applyFrameAdaptationParameters(frame, parameters);
        if (adapted != null) {
            onFrameCaptured(adapted);
            adapted.release();
        } else {
            onFrameCaptured(frame);
        }
    }

    @Override
    public void onFrameCaptured(VideoFrame frame) {
        countInput();
        VideoSink s = sink;
        if (s == null || disposed) return;
        if (!(frame.getBuffer() instanceof VideoFrame.TextureBuffer)) {
            if (!warnedNonTexture) {
                warnedNonTexture = true;
                Log.w(TAG, "Non-texture frames are passed through unprocessed; use a texture capturer");
            }
            s.onFrame(frame);
            return;
        }
        // The GL thread has not copied the previous frame yet: drop this one. The camera can't
        // deliver a new frame until we release the current one anyway.
        if (!busy.compareAndSet(false, true)) return;
        frame.retain();
        pending.set(frame);
        if (!glHandler.post(processPending)) {
            VideoFrame f = pending.getAndSet(null);
            if (f != null) f.release();
            busy.set(false);
        }
    }

    /**
     * Output SurfaceTexture thread: forwards a processed frame, tagged with the rotation it was
     * drawn for. SurfaceTextureHelper itself always reports rotation 0.
     */
    private void deliverProcessed(VideoFrame frame) {
        // The consumer took a frame: the next one can be drawn without replacing it.
        outputPending.set(false);
        glHandler.post(drainReadyTask);
        VideoSink s = sink;
        if (s == null) return;
        int rot = rotations.lookup(frame.getTimestampNs());
        if (rot == frame.getRotation()) {
            s.onFrame(frame);
            return;
        }
        VideoFrame.Buffer buffer = frame.getBuffer();
        buffer.retain();
        VideoFrame tagged = new VideoFrame(buffer, rot, frame.getTimestampNs());
        try {
            s.onFrame(tagged);
        } finally {
            tagged.release();
        }
    }

    // ------------------------------------------------------------ GL thread

    private static EglBase createEgl(EglBase.Context shared) {
        // GLES3 enables async (PBO) readback for the landmark model; fall back to GLES2.
        try {
            int[] es3 = EglBase.configBuilder().setOpenGlesVersion(3).setSupportsPixelBuffer(true)
                    .createConfigAttributes();
            return EglBase.create(shared, es3);
        } catch (RuntimeException e) {
            Log.i(TAG, "GLES3 shared context unavailable, using GLES2", e);
            int[] es2 = EglBase.configBuilder().setOpenGlesVersion(2).setSupportsPixelBuffer(true)
                    .createConfigAttributes();
            return EglBase.create(shared, es2);
        }
    }

    private void process(VideoFrame frame) {
        long t0 = SystemClock.elapsedRealtimeNanos();
        boolean released = false;
        try {
            if (disposed || egl == null) return;
            VideoFrame.TextureBuffer buffer = (VideoFrame.TextureBuffer) frame.getBuffer();
            // Upright size: what the effects are computed at (landmarks need an upright face).
            int w = frame.getRotatedWidth();
            int h = frame.getRotatedHeight();
            FrameGeometry.output(buffer.getWidth(), buffer.getHeight(), frame.getRotation(),
                    preserveOrientation, geometry);
            int ow = geometry[0];
            int oh = geometry[1];
            int orot = geometry[2];
            if (ow != outW || oh != outH || orot != outRotation || !egl.hasSurface()) {
                if (synced != null && egl.hasSurface()) {
                    // Flush queued frames with the geometry they were captured with.
                    egl.makeCurrent();
                    synced.drain(target, swap, true);
                }
                if (ow != outW || oh != outH || !egl.hasSurface()) {
                    output.setTextureSize(ow, oh);
                    if (egl.hasSurface()) egl.releaseSurface();
                    egl.createSurface(output.getSurfaceTexture());
                    outputPending.set(false);
                }
                outW = ow;
                outH = oh;
                outRotation = orot;
            }
            egl.makeCurrent();
            target.framebuffer = 0;
            target.width = ow;
            target.height = oh;
            target.rotation = orot;
            if (synced == null) {
                synced = new SyncedBeautyRenderer(config, tracker, config.maxSyncDelayMs,
                        () -> glHandler.post(drainReadyTask));
                synced.setParams(params);
                synced.init();
            }

            if (!enabled) {
                // Pass-through: flush queued (filtered) frames first so timestamps stay in order.
                synced.drain(target, swap, true);
                VideoSink s = sink;
                if (s != null) s.onFrame(frame);
                return;
            }

            synced.submit(buffer.getTextureId(), buffer.getType() == VideoFrame.TextureBuffer.Type.OES,
                    uprightTexMatrix(buffer, frame.getRotation()), w, h, frame.getTimestampNs(),
                    target, swap);
            // The camera reuses this buffer once released; make sure our copy has executed.
            GLES20.glFinish();
            frame.release();
            released = true;
            busy.set(false);

            drainPaced();
            schedulePollIfPending();
            long took = SystemClock.elapsedRealtimeNanos() - t0;
            frameMs = frameMs * 0.9f + took / 1e6f * 0.1f;
            if (glHint != null) glHint.report(took);
        } catch (RuntimeException e) {
            Log.e(TAG, "Frame processing failed", e);
        } finally {
            if (!released) {
                frame.release();
                busy.set(false);
            }
        }
    }

    /**
     * Upright uv -> texture coords: undo the frame rotation, then the buffer's own transform (same
     * math as WebRTC's VideoFrameDrawer and RendererCommon#convertMatrixFromAndroidGraphicsMatrix),
     * into a reused array. The result is consumed immediately by {@link SyncedBeautyRenderer#submit}.
     */
    private float[] uprightTexMatrix(VideoFrame.TextureBuffer buffer, int frameRotation) {
        rotation.reset();
        rotation.preTranslate(0.5f, 0.5f);
        rotation.preRotate(frameRotation);
        rotation.preTranslate(-0.5f, -0.5f);
        texMatrix.set(buffer.getTransformMatrix());
        texMatrix.preConcat(rotation);
        float[] v = matrixValues;
        texMatrix.getValues(v);
        float[] m = glMatrix;
        m[0] = v[0]; m[1] = v[3]; m[2] = 0f; m[3] = v[6];
        m[4] = v[1]; m[5] = v[4]; m[6] = 0f; m[7] = v[7];
        m[8] = 0f;   m[9] = 0f;   m[10] = 1f; m[11] = 0f;
        m[12] = v[2]; m[13] = v[5]; m[14] = 0f; m[15] = v[8];
        return m;
    }

    /** New landmarks arrived: draw any queued frames they unblock. */
    private void drainReady() {
        if (disposed || egl == null || synced == null || !egl.hasSurface()) return;
        try {
            egl.makeCurrent();
            drainPaced();
            schedulePollIfPending();
        } catch (RuntimeException e) {
            Log.e(TAG, "Drain failed", e);
        }
    }

    /**
     * The detection copy is still on the GPU: look again in a few ms rather than at the next
     * camera frame, so the landmark model does not idle for up to a frame after every run.
     */
    private void schedulePollIfPending() {
        if (synced != null && synced.pollTracker()) {
            glHandler.removeCallbacks(pollTask);
            glHandler.postDelayed(pollTask, 3);
        }
    }

    private void pollTracker() {
        if (disposed || egl == null || synced == null || !egl.hasSurface()) return;
        try {
            egl.makeCurrent();
            schedulePollIfPending();
        } catch (RuntimeException e) {
            Log.e(TAG, "Poll failed", e);
        }
    }

    /**
     * Draws the oldest ready frame if the output is free. Called for every captured frame, every
     * landmark result and every frame the consumer takes, so ready frames go out one per hand-off
     * instead of in a burst that the output SurfaceTexture would partly drop. If the consumer has
     * not taken a frame for {@value #OUTPUT_STALL_MS} ms (output stopped), drawing goes on anyway.
     */
    private void drainPaced() {
        if (outputPending.get()
                && SystemClock.elapsedRealtimeNanos() - lastSwapNs < OUTPUT_STALL_MS * 1_000_000L) {
            return;
        }
        synced.drain(target, swap, false, 1);
    }

    private void onFrameRendered(long timestampNs) {
        // Before the swap: the output thread may deliver this frame as soon as it is queued.
        rotations.record(timestampNs, target.rotation);
        outputPending.set(true);
        lastSwapNs = SystemClock.elapsedRealtimeNanos();
        egl.swapBuffers(timestampNs);
        long now = SystemClock.uptimeMillis();
        if (fpsStartMs == 0) fpsStartMs = now;
        frames++;
        if (now - fpsStartMs >= 1000) {
            fps = frames * 1000f / (now - fpsStartMs);
            frames = 0;
            fpsStartMs = now;
        }
    }

    /** Frames currently waiting for their landmarks. */
    public int getQueuedFrames() {
        SyncedBeautyRenderer s = synced;
        return s != null ? s.getQueuedFrames() : 0;
    }

    private void countInput() {
        long now = SystemClock.uptimeMillis();
        if (inputStartMs == 0) inputStartMs = now;
        inputFrames++;
        if (now - inputStartMs >= 1000) {
            inputFps = inputFrames * 1000f / (now - inputStartMs);
            inputFrames = 0;
            inputStartMs = now;
        }
    }

    /**
     * Releases everything. Stop/dispose the video track first. Waits at most
     * {@value #DISPOSE_TIMEOUT_MS} ms for the GL thread (it is called from the main thread on room
     * exit); if the GL thread is stuck, the GL objects and output SurfaceTexture are leaked rather
     * than torn down under it.
     */
    public void dispose() {
        if (disposed) return;
        disposed = true;
        CountDownLatch done = new CountDownLatch(1);
        boolean posted = glHandler.post(() -> {
            try {
                if (egl != null) {
                    if (egl.hasSurface()) egl.makeCurrent();
                    if (synced != null) synced.release();
                    egl.release();
                }
                if (glHint != null) {
                    glHint.close();
                    glHint = null;
                }
            } finally {
                synced = null;
                egl = null;
                done.countDown();
            }
        });
        boolean finished = false;
        if (posted) {
            try {
                finished = done.await(DISPOSE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        glThread.quitSafely();
        output.stopListening();
        if (finished) {
            output.dispose();
        } else {
            Log.w(TAG, "GL thread did not finish within " + DISPOSE_TIMEOUT_MS
                    + " ms; leaking its GL resources instead of blocking");
        }
        tracker.close();
        rotations.clear();
        VideoFrame f = pending.getAndSet(null);
        if (f != null) f.release();
    }
}
