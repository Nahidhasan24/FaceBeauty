package com.facebeauty;

/**
 * Blends two detections to a frame time without allocating per frame (the synced pipeline calls
 * this for nearly every rendered frame: 478 landmarks x 2 floats per face).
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
