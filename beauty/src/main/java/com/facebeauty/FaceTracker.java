package com.facebeauty;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.Closeable;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs the landmark model on its own thread. Frames are offered with {@link #submit}; while a
 * frame is in flight new ones are rejected, so the camera/render loop never waits on the model and
 * slow phones simply detect at a lower rate while rendering stays at full frame rate.
 */
public final class FaceTracker implements Closeable {

    private static final String TAG = "FaceTracker";
    private static final float MATCH_DISTANCE = 0.2f;

    private final HandlerThread thread;
    private final Handler handler;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile LandmarkDetector detector;
    private volatile boolean closed;
    private volatile FaceFrame latest = FaceFrame.EMPTY;
    private volatile float detectMs;
    private volatile Throwable error;
    private volatile Listener listener;
    private volatile float minCutoff = LandmarkSmoother.DEFAULT_MIN_CUTOFF;
    private volatile float beta = LandmarkSmoother.DEFAULT_BETA;
    private volatile float dCutoff = LandmarkSmoother.DEFAULT_D_CUTOFF;

    /** Called on the tracker thread for every processed frame, including frames with no face. */
    public interface Listener {
        void onFaces(FaceFrame frame);
    }

    // Tracker thread only.
    private final List<LandmarkSmoother> tracks = new ArrayList<>();
    private Bitmap bitmap;
    private long lastTsMs;
    private final Context app;
    private final BeautyConfig config;
    /** Threads that existed before MediaPipe started its own (see {@link #startHint}). */
    private Set<Integer> threadsBefore;
    private WorkHint hint;
    private int runs;

    public FaceTracker(Context context, BeautyConfig config) {
        app = context.getApplicationContext();
        this.config = config;
        thread = new HandlerThread("FaceTracker", Process.THREAD_PRIORITY_DISPLAY);
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(() -> {
            try {
                threadsBefore = config.detectionHintMs > 0 ? listThreads() : null;
                detector = new LandmarkDetector(app, config, true, config.maxFaces);
            } catch (Throwable t) {
                error = t;
                Log.e(TAG, "Failed to load face model '" + config.modelAssetPath + "'", t);
            }
        });
    }

    public boolean isReady() {
        return detector != null && !closed;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     * One-Euro jitter filter tuning. Lower {@code minCutoff} = steadier at rest but laggier;
     * higher {@code beta} = less lag while moving; {@code minCutoff} 0 turns the filter off.
     * Applies to faces that appear afterwards.
     */
    public void setSmoothing(float minCutoff, float beta) {
        setSmoothing(minCutoff, beta, LandmarkSmoother.DEFAULT_D_CUTOFF);
    }

    /**
     * Like {@link #setSmoothing(float, float)}; {@code dCutoff} (Hz, default 1) is the cutoff of
     * the filter's speed estimate: higher reacts sooner when the face starts moving.
     */
    public void setSmoothing(float minCutoff, float beta, float dCutoff) {
        this.minCutoff = minCutoff;
        this.beta = beta;
        this.dCutoff = dCutoff;
    }

    /** True when a new frame would be accepted. */
    public boolean isIdle() {
        return isReady() && !busy.get();
    }

    /**
     * Queues an RGBA frame (rows top-down). The buffer must stay untouched until
     * {@link #isIdle()} is true again.
     *
     * @return false if the tracker is busy or not ready; the frame was ignored.
     */
    public boolean submit(ByteBuffer rgba, int width, int height, long timeNs) {
        if (!isReady() || !busy.compareAndSet(false, true)) return false;
        long fedNs = SystemClock.elapsedRealtimeNanos();
        handler.post(() -> process(rgba, width, height, timeNs, fedNs));
        return true;
    }

    public FaceFrame getLatest() {
        return latest;
    }

    /** Duration of the last landmark-model run. */
    public float getDetectMs() {
        return detectMs;
    }

    /** Last model-loading or detection error, if any. */
    public Throwable getError() {
        return error;
    }

    private void process(ByteBuffer rgba, int width, int height, long timeNs, long fedNs) {
        FaceFrame result = null;
        try {
            LandmarkDetector det = detector;
            if (closed || det == null) return;
            if (bitmap == null || bitmap.isRecycled()
                    || bitmap.getWidth() != width || bitmap.getHeight() != height) {
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            }
            rgba.rewind();
            bitmap.copyPixelsFromBuffer(rgba);

            long ts = Math.max(lastTsMs + 1, timeNs / 1_000_000L);
            lastTsMs = ts;
            long t0 = SystemClock.elapsedRealtimeNanos();
            float[][] raw = det.detect(bitmap, ts);
            long took = SystemClock.elapsedRealtimeNanos() - t0;
            // Testing only: make the model as slow as a budget phone's (see BeautyConfig).
            long simulated = config.simulatedDetectionMs * 1_000_000L;
            long waitNs = simulated - (SystemClock.elapsedRealtimeNanos() - fedNs);
            if (simulated > 0 && waitNs > 0) SystemClock.sleep((waitNs + 999_999L) / 1_000_000L);
            detectMs = (simulated > 0 ? Math.max(took, SystemClock.elapsedRealtimeNanos() - t0) : took) / 1e6f;
            // MediaPipe starts its worker threads lazily: by the third run they all exist.
            if (++runs == 3) startHint();
            if (hint != null) hint.report(took);
            float[][] smoothed = smooth(raw, timeNs);
            float[][] velocity = new float[smoothed.length][];
            for (int f = 0; f < smoothed.length; f++) velocity[f] = tracks.get(f).velocity();
            result = new FaceFrame(smoothed, velocity, timeNs);
            latest = result;
        } catch (Throwable t) {
            error = t;
            Log.w(TAG, "Detection failed", t);
        } finally {
            // Idle before notifying, so a listener can submit the next frame right away.
            busy.set(false);
        }
        Listener l = listener;
        if (l != null && result != null) l.onFaces(result);
    }

    /**
     * Performance hint for the model's threads: this one plus the worker threads MediaPipe
     * started (every thread of the process that did not exist before the model was loaded; other
     * threads started meanwhile only get the same treatment, which is harmless). The model's
     * work runs almost entirely on MediaPipe's threads, so hinting only this (waiting) thread would
     * change nothing.
     */
    private void startHint() {
        if (threadsBefore == null) return;
        Set<Integer> now = listThreads();
        now.removeAll(threadsBefore);
        threadsBefore = null;
        now.add(Process.myTid());
        int[] tids = new int[now.size()];
        int i = 0;
        for (int t : now) tids[i++] = t;
        hint = WorkHint.create(app, tids, config.detectionHintMs * 1_000_000L);
        Log.i(TAG, "Performance hint for " + tids.length + " detection threads: "
                + (hint.isActive() ? "on" : "unsupported"));
    }

    private static Set<Integer> listThreads() {
        Set<Integer> out = new HashSet<>();
        File[] tasks = new File("/proc/self/task").listFiles();
        if (tasks != null) {
            for (File f : tasks) {
                try {
                    out.add(Integer.parseInt(f.getName()));
                } catch (NumberFormatException ignored) {
                    // Not a thread id.
                }
            }
        }
        return out;
    }

    /** Matches faces to existing tracks by nose position so each face keeps its own filter. */
    private float[][] smooth(float[][] raw, long timeNs) {
        List<LandmarkSmoother> next = new ArrayList<>(raw.length);
        float[][] out = new float[raw.length][];
        for (int f = 0; f < raw.length; f++) {
            LandmarkSmoother best = null;
            float bestDist = MATCH_DISTANCE;
            for (LandmarkSmoother s : tracks) {
                if (next.contains(s)) continue;
                float d = s.distanceTo(raw[f]);
                if (d < bestDist) {
                    bestDist = d;
                    best = s;
                }
            }
            if (best == null) best = new LandmarkSmoother(minCutoff, beta, dCutoff);
            next.add(best);
            out[f] = best.filter(raw[f], timeNs);
        }
        tracks.clear();
        tracks.addAll(next);
        return out;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        handler.post(() -> {
            if (detector != null) detector.close();
            detector = null;
            if (hint != null) hint.close();
            hint = null;
            if (bitmap != null) bitmap.recycle();
            bitmap = null;
            thread.quitSafely();
        });
    }
}
