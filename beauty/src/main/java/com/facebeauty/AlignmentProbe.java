package com.facebeauty;

import java.util.Arrays;

/**
 * Measures how well effects sit on the face in the live preview: when a frame that was sent to
 * the landmark model is drawn before its own landmarks exist (with predicted ones), the landmarks
 * it was drawn with are kept, and compared with the real ones once the model returns them. Also
 * records what simply reusing the newest landmarks would have cost, for comparison. Errors are the
 * mean distance over all landmarks of the first face, and the largest distance of any lip or
 * eyelid point (where makeup sits; a mean hides a mouth opening or a blink), in input pixels.
 *
 * <p>Costs one copy of 956 floats per detection. Single thread (the GL thread).
 */
final class AlignmentProbe {

    private static final int MAX_SAMPLES = 512;

    private long ts = Long.MIN_VALUE;
    private float[] drawn;
    private float[] stale;
    private final float[] errors = new float[MAX_SAMPLES];
    private final float[] keyErrors = new float[MAX_SAMPLES];
    private final int[][] keyPoints;
    private int n;
    private int exact;
    private double sum;
    private double staleSum;

    AlignmentProbe() {
        this(new int[][]{FaceRegions.LIPS_OUTER, FaceRegions.LIPS_INNER, FaceRegions.LEFT_EYE,
                FaceRegions.RIGHT_EYE});
    }

    AlignmentProbe(int[][] keyPoints) {
        this.keyPoints = keyPoints;
    }

    /** {@code used} was drawn for the frame at {@code frameTs}; {@code newest} was the newest detection then. */
    void drawn(long frameTs, FaceFrame used, FaceFrame newest) {
        if (used.faces.length == 0 || newest == null || newest.faces.length == 0) {
            ts = Long.MIN_VALUE;
            return;
        }
        drawn = copy(used.faces[0], drawn);
        stale = copy(newest.faces[0], stale);
        ts = frameTs;
    }

    /** A frame the model saw was drawn with its own landmarks (error 0). */
    void drawnExact() {
        exact++;
    }

    /** A detection arrived; scores the drawn frame it belongs to, if any. */
    void detected(FaceFrame f, int width, int height) {
        if (f.timestampNs != ts) return;
        ts = Long.MIN_VALUE;
        if (f.faces.length == 0 || f.faces[0].length != drawn.length || stale.length != drawn.length) return;
        float e = meanDistance(drawn, f.faces[0], width, height);
        staleSum += meanDistance(stale, f.faces[0], width, height);
        sum += e;
        if (n < MAX_SAMPLES) {
            errors[n] = e;
            keyErrors[n] = maxDistance(drawn, f.faces[0], keyPoints, width, height);
        }
        n++;
    }

    /**
     * Over all frames the model saw, including those drawn with their own landmarks (error 0):
     * {mean, p95, mean of predicted frames had the newest landmarks been used unchanged, frames,
     * of which predicted, lip/eyelid max error: median, p90}; then starts over.
     */
    float[] take() {
        float[] out = new float[7];
        int total = n + exact;
        if (total > 0) {
            int k = Math.min(n, MAX_SAMPLES);
            float[] sorted = new float[Math.min(total, MAX_SAMPLES)];
            System.arraycopy(errors, 0, sorted, 0, Math.min(k, sorted.length));
            Arrays.sort(sorted); // the rest are exact frames: 0
            out[0] = (float) (sum / total);
            out[1] = sorted[Math.min(sorted.length - 1, (int) Math.ceil(0.95 * sorted.length) - 1)];
            out[2] = n > 0 ? (float) (staleSum / n) : 0f;
            out[3] = total;
            out[4] = n;
            float[] key = new float[sorted.length];
            System.arraycopy(keyErrors, 0, key, 0, Math.min(k, key.length));
            Arrays.sort(key);
            out[5] = key[(key.length - 1) / 2];
            out[6] = key[Math.min(key.length - 1, (int) Math.ceil(0.9 * key.length) - 1)];
            if (k < n) out[1] = out[5] = out[6] = Float.NaN; // more samples than kept
        }
        n = 0;
        exact = 0;
        sum = staleSum = 0;
        return out;
    }

    void reset() {
        ts = Long.MIN_VALUE;
        take();
    }

    static float meanDistance(float[] a, float[] b, int width, int height) {
        int pts = a.length / 2;
        if (pts == 0) return 0f;
        double s = 0;
        for (int i = 0; i < pts; i++) {
            float dx = (a[2 * i] - b[2 * i]) * width;
            float dy = (a[2 * i + 1] - b[2 * i + 1]) * height;
            s += Math.sqrt(dx * dx + dy * dy);
        }
        return (float) (s / pts);
    }

    /** Largest distance of the given points (any index past the arrays is skipped). */
    static float maxDistance(float[] a, float[] b, int[][] points, int width, int height) {
        float max = 0f;
        for (int[] idx : points) {
            for (int i : idx) {
                if (2 * i + 1 >= a.length) continue;
                float dx = (a[2 * i] - b[2 * i]) * width;
                float dy = (a[2 * i + 1] - b[2 * i + 1]) * height;
                max = Math.max(max, dx * dx + dy * dy);
            }
        }
        return (float) Math.sqrt(max);
    }

    private static float[] copy(float[] src, float[] dst) {
        if (dst == null || dst.length != src.length) dst = new float[src.length];
        System.arraycopy(src, 0, dst, 0, src.length);
        return dst;
    }
}
