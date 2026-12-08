package com.facebeauty;

/**
 * Blends two detections to a frame time without allocating per frame (the synced pipeline calls
 * this for nearly every rendered frame: 478 landmarks x 2 floats per face). Interpolates between
 * a detection before and after the frame, or extrapolates past the newest one along the motion
 * between the last two (the live preview draws frames before their own landmarks exist).
 *
 * <p>Results are written into two alternating internal buffers. A returned {@link FaceFrame} is
 * therefore only valid until the second-next call. That is safe for its one caller,
 * {@link SyncedBeautyRenderer}, which hands each result to the renderer for exactly one draw
 * before the next one is produced. Do not publish these frames anywhere else.
 *
 * <p>GL thread only (not thread-safe).
 */
final class LandmarkInterpolator {

    private final float[][][] pool = new float[2][][];
    private int next;

    /** Linear blend of {@code a} and {@code b} at {@code ts}; the nearer one if the faces differ. */
    FaceFrame interpolate(FaceFrame a, FaceFrame b, long ts) {
        if (a == b || a.timestampNs == b.timestampNs) return b;
        float t = (ts - a.timestampNs) / (float) (b.timestampNs - a.timestampNs);
        if (a.faces.length != b.faces.length) return t < 0.5f ? a : b;
        for (int f = 0; f < b.faces.length; f++) {
            float[] fa = a.faces[f], fb = b.faces[f];
            if (fa == null || fb == null || fa.length != fb.length) return t < 0.5f ? a : b;
        }
        return blend(a, b, t, ts);
    }

    /**
     * Where the face in {@code newest} is expected to be at {@code ts} (after it): continues the
     * motion from {@code prev} to {@code newest} for at most {@code maxAheadNs}, scaled by
     * {@code gain} (below 1 undershoots a little, which looks better than overshooting when the
     * head stops or turns back). Returns {@code newest} itself if the motion is unknown (no
     * previous detection, different faces, or detections too far apart to tell a velocity).
     *
     * @param maxGapNs longest gap between {@code prev} and {@code newest} still used for velocity
     */
    FaceFrame extrapolate(FaceFrame prev, FaceFrame newest, long ts, float gain, long maxAheadNs,
                          long maxGapNs) {
        if (prev == null || prev == newest || ts <= newest.timestampNs) return newest;
        long gap = newest.timestampNs - prev.timestampNs;
        if (gap <= 0 || gap > maxGapNs || !sameShape(prev, newest)) return newest;
        long ahead = Math.min(ts - newest.timestampNs, maxAheadNs);
        // Same formula as interpolation, with t > 1.
        float t = 1f + gain * ahead / (float) gap;
        return blend(prev, newest, t, ts);
    }

    private static boolean sameShape(FaceFrame a, FaceFrame b) {
        if (a.faces.length != b.faces.length || b.faces.length == 0) return false;
        for (int f = 0; f < b.faces.length; f++) {
            float[] fa = a.faces[f], fb = b.faces[f];
            if (fa == null || fb == null || fa.length != fb.length) return false;
        }
        return true;
    }

    private FaceFrame blend(FaceFrame a, FaceFrame b, float t, long ts) {
        next ^= 1;
        float[][] out = pool[next];
        if (out == null || out.length != b.faces.length) {
            out = new float[b.faces.length][];
            pool[next] = out;
        }
        for (int f = 0; f < out.length; f++) {
            float[] fa = a.faces[f], fb = b.faces[f];
            float[] o = out[f];
            if (o == null || o.length != fb.length) {
                o = new float[fb.length];
                out[f] = o;
            }
            for (int i = 0; i < o.length; i++) o[i] = fa[i] + (fb[i] - fa[i]) * t;
        }
        return new FaceFrame(out, ts);
    }
}
