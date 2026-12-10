package com.facebeauty;

import android.os.Process;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs {@link FlowTracker} on its own thread (not the GL thread, not the landmark model's).
 *
 * <p>The GL thread hands over each camera frame's small luma image ({@link #obtain} a pooled
 * buffer, fill it, {@link #submit}); the tracker thread hands over detections
 * ({@link #onDetection}). After every frame or detection the worker publishes the landmarks of
 * the newest two frames, which the GL thread picks up by timestamp ({@link #estimate}). No
 * allocation per frame: buffers are pooled and the queues are array-backed.
 */
final class FlowWorker {

    /** A luma image handed to the worker. */
    static final class Luma {
        long timestampNs;
        int width;
        int height;
        byte[] data = new byte[0];

        void ensure(int w, int h) {
            width = w;
            height = h;
            if (data.length < w * h) data = new byte[w * h];
        }
    }

    private static final int POOL = 4;
    private static final int PUBLISHED = 4;
    private static final Luma WAKE = new Luma();

    private final FlowTracker core;
    private final int maxFaces;
    private final ArrayBlockingQueue<Luma> inbox = new ArrayBlockingQueue<>(POOL + 2);
    private final ArrayBlockingQueue<Luma> free = new ArrayBlockingQueue<>(POOL);
    private final AtomicReference<FaceFrame> detection = new AtomicReference<>();
    private final Thread thread;
    private volatile boolean running = true;
    private volatile boolean resetRequested;

    // Published results, guarded by lock.
    private final Object lock = new Object();
    private final long[] pubTs = new long[PUBLISHED];
    private final int[] pubFaces = new int[PUBLISHED];
    private final float[][][] pubX;
    private final float[] pubConf = new float[PUBLISHED];
    private int pubNext;

    // Worker thread scratch.
    private final float[][] scratch;

    // GL thread: two alternating output buffers (a result is used for one draw).
    private final float[][][] glOut = new float[2][][];
    private int glNext;
    private float glConfidence = 1f;

    // Statistics.
    private volatile float trackMs;
    private int dropped;

    FlowWorker(int maxFaces) {
        this(new FlowTracker(maxFaces), maxFaces);
    }

    FlowWorker(FlowTracker core, int maxFaces) {
        this.core = core;
        this.maxFaces = Math.max(1, maxFaces);
        pubX = new float[PUBLISHED][this.maxFaces][];
        scratch = new float[this.maxFaces][];
        for (int i = 0; i < PUBLISHED; i++) pubTs[i] = Long.MIN_VALUE;
        for (int i = 0; i < POOL; i++) free.offer(new Luma());
        thread = new Thread(this::loop, "FaceFlow");
        thread.setDaemon(true);
        thread.start();
    }

    /** A free buffer for the next frame, or null if the worker is behind (skip the frame). */
    Luma obtain() {
        Luma l = free.poll();
        if (l == null) dropped++;
        return l;
    }

    /** Gives back a buffer that will not be submitted. */
    void recycle(Luma l) {
        if (l != null) free.offer(l);
    }

    /** Queues a filled buffer from {@link #obtain}. Frames must come in capture order. */
    void submit(Luma l) {
        if (!inbox.offer(l)) free.offer(l);
    }

    /** New landmarks (any thread). Only the newest pending one is kept. */
    void onDetection(FaceFrame f) {
        detection.set(f);
        inbox.offer(WAKE);
    }

    /** Forgets all frames and detections, e.g. after the stream changed. */
    void reset() {
        resetRequested = true;
        synchronized (lock) {
            for (int i = 0; i < PUBLISHED; i++) pubTs[i] = Long.MIN_VALUE;
        }
        inbox.offer(WAKE);
    }

    /**
     * Landmarks tracked to the frame captured at {@code timestampNs}, or null if not (yet)
     * available. GL thread; the result is valid until the second-next call.
     */
    FaceFrame estimate(long timestampNs) {
        synchronized (lock) {
            for (int i = 0; i < PUBLISHED; i++) {
                if (pubTs[i] != timestampNs) continue;
                int n = pubFaces[i];
                glConfidence = pubConf[i];
                glNext ^= 1;
                float[][] out = glOut[glNext];
                if (out == null || out.length != n) {
                    out = new float[n][];
                    glOut[glNext] = out;
                }
                for (int f = 0; f < n; f++) {
                    float[] src = pubX[i][f];
                    if (out[f] == null || out[f].length != src.length) out[f] = new float[src.length];
                    System.arraycopy(src, 0, out[f], 0, src.length);
                }
                return new FaceFrame(out, timestampNs);
            }
        }
        return null;
    }

    /**
     * Confidence of the landmarks last returned by {@link #estimate} (see
     * {@link FlowTracker#confidence}); 0 with no faces means the face was lost. GL thread.
     */
    float estimateConfidence() {
        return glConfidence;
    }

    /** Mean worker time per camera frame (pyramid + tracking), ms. */
    float getTrackMs() {
        return trackMs;
    }

    /** Frames skipped because the worker was still busy, since the last call. GL thread. */
    int takeDropped() {
        int d = dropped;
        dropped = 0;
        return d;
    }

    void release() {
        running = false;
        thread.interrupt();
    }

    private void loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
        while (running) {
            Luma l;
            try {
                l = inbox.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                break;
            }
            if (resetRequested) {
                resetRequested = false;
                core.reset();
            }
            if (l != null && l != WAKE) {
                long t0 = System.nanoTime();
                core.onFrame(l.timestampNs, l.data, l.width, l.height);
                float ms = (System.nanoTime() - t0) / 1e6f;
                trackMs = trackMs == 0f ? ms : trackMs + (ms - trackMs) * 0.05f;
                free.offer(l);
                publishRecent();
            }
            FaceFrame d = detection.getAndSet(null);
            if (d != null) {
                core.onDetection(d);
                publishRecent();
            }
        }
    }

    /** Publishes the newest two frames (both may change when a detection arrives). */
    private void publishRecent() {
        publish(core.recentTimestamp(1));
        publish(core.recentTimestamp(0));
    }

    private void publish(long ts) {
        if (ts == Long.MIN_VALUE) return;
        int n = core.get(ts, scratch);
        if (n < 0) return;
        float conf = core.confidence(ts);
        synchronized (lock) {
            int slot = -1;
            for (int i = 0; i < PUBLISHED; i++) if (pubTs[i] == ts) slot = i;
            if (slot < 0) {
                slot = pubNext;
                pubNext = (pubNext + 1) % PUBLISHED;
            }
            pubTs[slot] = ts;
            pubFaces[slot] = n;
            pubConf[slot] = conf;
            for (int f = 0; f < n; f++) {
                float[] src = scratch[f];
                float[] dst = pubX[slot][f];
                if (dst == null || dst.length != src.length) {
                    dst = new float[src.length];
                    pubX[slot][f] = dst;
                }
                System.arraycopy(src, 0, dst, 0, src.length);
            }
        }
    }
}
