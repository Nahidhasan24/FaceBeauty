package com.facebeauty;

/**
 * Decides how many camera frames the live preview runs behind the camera (pure logic, no GL).
 *
 * <p>Why: on low-end phones the landmark model needs 50-100 ms per frame. Holding every frame
 * until its own landmarks exist (the video pipelines' strict sync) caps the preview at the model's
 * rate (10-15 fps on a Helio G85). Drawing every frame at once instead means guessing the face
 * position 50-150 ms ahead, and guesses that far ahead visibly swim on fast head turns. The
 * preview therefore shows each frame a short, constant number of frames after it arrives (at
 * least the landmark latency): then the frames the model saw get their own landmarks, about half
 * of the others are interpolated between two real detections and the rest need a short
 * extrapolation, while the preview stays responsive. One frame is shown per camera frame, so the
 * preview always runs at the camera's frame rate.
 *
 * <p>The delay follows the measured landmark latency (on fast phones it is 0-1 frames), capped by
 * {@link BeautyConfig#maxPreviewDelayMs}. It changes by at most one frame every
 * {@link #RAMP_FRAMES} frames: each step repeats or skips one frame, which is invisible when
 * spread out but would be a visible hitch if several came at once.
 *
 * <p>Single thread (the GL thread).
 */
final class PreviewPacer {

    /** Frames between two delay steps. */
    static final int RAMP_FRAMES = 8;
    private static final long DEFAULT_PERIOD_NS = 33_333_333L;
    /** Arrival gaps longer than this are pauses, not the frame period. */
    private static final long MAX_PERIOD_NS = 200_000_000L;

    private final long maxDelayNs;
    private long lastArrivalNs;
    private float periodNs = DEFAULT_PERIOD_NS;
    private float latencyNs = -1f;
    private int delay;
    private int sinceChange = RAMP_FRAMES;

    PreviewPacer(long maxDelayNs) {
        this.maxDelayNs = Math.max(0L, maxDelayNs);
    }

    /** A camera frame arrived (elapsedRealtimeNanos). Tracks the frame period. */
    void onFrame(long arrivalNs) {
        if (lastArrivalNs != 0L) {
            long gap = arrivalNs - lastArrivalNs;
            if (gap > 0 && gap < MAX_PERIOD_NS) periodNs += (gap - periodNs) * 0.1f;
        }
        lastArrivalNs = arrivalNs;
    }

    /** Time from a frame's arrival to its landmarks being available. */
    void onLatency(long ns) {
        if (ns <= 0) return;
        latencyNs = latencyNs < 0f ? ns : latencyNs + (ns - latencyNs) * 0.2f;
    }

    float periodMs() {
        return periodNs / 1e6f;
    }

    float latencyMs() {
        return Math.max(0f, latencyNs) / 1e6f;
    }

    /** Most frames the preview may run behind. */
    int maxDelayFrames() {
        return (int) (maxDelayNs / periodNs + 0.1f);
    }

    /**
     * Frames needed to cover the landmark latency, within the cap. Rounded up: a delay even a
     * few ms short of the latency means every frame is drawn with landmarks extrapolated over a
     * whole detection interval (measured: no better than no delay at all), because the detection
     * after the frame is never there in time.
     */
    int wantedDelayFrames() {
        if (latencyNs < 0f) return 0;
        int frames = (int) Math.ceil(latencyNs / periodNs - 0.1f);
        return Math.max(0, Math.min(maxDelayFrames(), frames));
    }

    /**
     * Call once per camera frame, before drawing it.
     *
     * @return how many frames behind the newest one to draw now
     */
    int next() {
        int target = wantedDelayFrames();
        if (sinceChange < RAMP_FRAMES) sinceChange++;
        if (target != delay && sinceChange >= RAMP_FRAMES) {
            delay += target > delay ? 1 : -1;
            sinceChange = 0;
        }
        return delay;
    }

    int delayFrames() {
        return delay;
    }

    void reset() {
        lastArrivalNs = 0L;
        periodNs = DEFAULT_PERIOD_NS;
        latencyNs = -1f;
        delay = 0;
        sinceChange = RAMP_FRAMES;
    }
}
