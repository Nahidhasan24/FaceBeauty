package com.facebeauty;

/**
 * Turns the displacements of a few tracked face points into displacements of all landmarks: a
 * robust similarity transform (scale, rotation, shift; least squares started around the median
 * shift, then Huber-weighted with far outliers dropped) for the head motion, plus each landmark's
 * share of the residual motion of its nearest tracked points (Gaussian weights, damped so that a
 * lone noisy track cannot pull a landmark far). Lips and lids
 * are tracked points themselves, so their own motion (mouth opening, blinking) comes through the
 * residual.
 *
 * <p>{@link #prepare} once per detection (neighbour search on that detection's shape), then
 * {@link #apply} per frame. Allocation-free after the first {@link #prepare} for a given size.
 * Not thread-safe.
 */
final class FlowField {

    /** Neighbours per landmark. */
    static final int NEIGHBOURS = 6;
    /** Damping of the residual (in units of neighbour weight, each at most 1). */
    static final float DAMPING = 3f;
    /** Gaussian radius of the neighbour weights, as a fraction of the face width. */
    static final float SIGMA = 0.07f;
    /** Huber threshold of the similarity fit, as a fraction of the face width. */
    static final float HUBER = 0.005f;
    private static final int FIT_ITERATIONS = 4;
    /**
     * Scale of the robust start, face widths: the fit starts from Cauchy weights around the
     * median shift, so that a large minority moving together (a hand over a third of the face)
     * cannot drag the least-squares start toward itself.
     */
    static final float START_SCALE = 0.02f;
    /** Points further than this from the fitted motion get no weight at all, face widths. */
    static final float REJECT = 0.05f;

    private int dense;
    private int sparse;
    private int[] nbIdx = new int[0];
    private float[] nbW = new float[0];
    /** Shape the field was prepared on: tracked points (x, y). */
    private float[] src = new float[0];
    private float[] fitW = new float[0];
    private float[] resid = new float[0];
    private float huber;
    private float faceW = 1f;
    /** Scratch for the median of the shifts (robust start of the fit). */
    private float[] medX = new float[0];
    private float[] medY = new float[0];
    /** Landmark positions of the shape the field was prepared on (for the similarity part). */
    private float[] shapeCopy = new float[0];
    private final double[] m = new double[20];
    // Fitted similarity: d(p) = [a -b; b a] (p - c) + t
    private float fa, fb, ftx, fty, fcx, fcy;

    /**
     * @param shape  all landmarks of the detection, x0, y0, ... (same units as later calls)
     * @param idx    landmark index of each tracked point
     * @param faceW  face width in those units (scales the neighbour radius)
     */
    void prepare(float[] shape, int[] idx, float faceW) {
        dense = shape.length / 2;
        sparse = idx.length;
        if (nbIdx.length != dense * NEIGHBOURS) {
            nbIdx = new int[dense * NEIGHBOURS];
            nbW = new float[dense * NEIGHBOURS];
        }
        if (src.length != sparse * 2) {
            src = new float[sparse * 2];
            fitW = new float[sparse];
            resid = new float[sparse * 2];
            medX = new float[sparse];
            medY = new float[sparse];
        }
        if (shapeCopy.length != shape.length) shapeCopy = new float[shape.length];
        System.arraycopy(shape, 0, shapeCopy, 0, shape.length);
        for (int s = 0; s < sparse; s++) {
            src[2 * s] = shape[2 * idx[s]];
            src[2 * s + 1] = shape[2 * idx[s] + 1];
        }
        float sigma = Math.max(1e-6f, SIGMA * faceW);
        float inv2s2 = 1f / (2f * sigma * sigma);
        huber = Math.max(1e-6f, HUBER * faceW);
        this.faceW = Math.max(1e-6f, faceW);
        for (int p = 0; p < dense; p++) {
            float x = shape[2 * p], y = shape[2 * p + 1];
            int base = p * NEIGHBOURS;
            int found = 0;
            // Insertion sort into the K nearest (K is small).
            for (int s = 0; s < sparse; s++) {
                float ddx = src[2 * s] - x, ddy = src[2 * s + 1] - y;
                float d2 = ddx * ddx + ddy * ddy;
                int pos = found;
                while (pos > 0 && nbW[base + pos - 1] > d2) pos--;
                if (pos >= NEIGHBOURS) continue;
                int end = Math.min(found, NEIGHBOURS - 1);
                for (int j = end; j > pos; j--) {
                    nbW[base + j] = nbW[base + j - 1];
                    nbIdx[base + j] = nbIdx[base + j - 1];
                }
                nbW[base + pos] = d2;
                nbIdx[base + pos] = s;
                if (found < NEIGHBOURS) found++;
            }
            for (int j = 0; j < NEIGHBOURS; j++) {
                nbW[base + j] = j < found ? (float) Math.exp(-nbW[base + j] * inv2s2) : 0f;
                if (j >= found) nbIdx[base + j] = 0;
            }
        }
    }

    boolean isPrepared() {
        return sparse > 0;
    }

    /**
     * Displacements of all landmarks from those of the tracked points.
     *
     * @param disp  per tracked point (dx, dy)
     * @param valid which tracked points to trust (null = all)
     * @param out   per landmark (dx, dy), {@code 2 * landmarks} floats
     * @param only  if non-null, evaluate only these landmarks (e.g. the tracked points
     *              themselves); {@code out} is then indexed by position in this array
     */
    void apply(float[] disp, boolean[] valid, float[] out, int[] only) {
        fit(disp, valid);
        for (int s = 0; s < sparse; s++) {
            float x = src[2 * s] - fcx, y = src[2 * s + 1] - fcy;
            resid[2 * s] = disp[2 * s] - (fa * x - fb * y + ftx);
            resid[2 * s + 1] = disp[2 * s + 1] - (fb * x + fa * y + fty);
        }
        int n = only != null ? only.length : dense;
        for (int q = 0; q < n; q++) {
            int p = only != null ? only[q] : q;
            float num0 = 0, num1 = 0, den = DAMPING;
            int base = p * NEIGHBOURS;
            for (int j = 0; j < NEIGHBOURS; j++) {
                int s = nbIdx[base + j];
                if (valid != null && !valid[s]) continue;
                float w = nbW[base + j];
                num0 += w * resid[2 * s];
                num1 += w * resid[2 * s + 1];
                den += w;
            }
            float x = px(p) - fcx, y = py(p) - fcy;
            out[2 * q] = fa * x - fb * y + ftx + num0 / den;
            out[2 * q + 1] = fb * x + fa * y + fty + num1 / den;
        }
    }

    /** Fits the head motion only (see {@link #apply}); then {@link #rigidResidual} per point. */
    void fitRigid(float[] disp, boolean[] valid) {
        fit(disp, valid);
    }

    /** Distance of tracked point {@code s}'s displacement from the last fitted head motion. */
    float rigidResidual(float[] disp, int s) {
        float x = src[2 * s] - fcx, y = src[2 * s + 1] - fcy;
        float ex = disp[2 * s] - (fa * x - fb * y + ftx);
        float ey = disp[2 * s + 1] - (fb * x + fa * y + fty);
        return (float) Math.sqrt(ex * ex + ey * ey);
    }

    /** Face width the field was prepared with (same units as the shapes). */
    float faceWidth() {
        return faceW;
    }

    private float px(int p) {
        return shapeCopy[2 * p];
    }

    private float py(int p) {
        return shapeCopy[2 * p + 1];
    }

    /** Weighted similarity fit with Huber re-weighting; falls back to a plain shift. */
    private void fit(float[] disp, boolean[] valid) {
        int n = 0;
        float cx = 0, cy = 0;
        for (int s = 0; s < sparse; s++) {
            fitW[s] = valid == null || valid[s] ? 1f : 0f;
            if (fitW[s] > 0) {
                cx += src[2 * s];
                cy += src[2 * s + 1];
                n++;
            }
        }
        fa = fb = ftx = fty = 0f;
        if (n == 0) {
            fcx = fcy = 0f;
            return;
        }
        fcx = cx / n;
        fcy = cy / n;
        int k = 0;
        for (int s = 0; s < sparse; s++) {
            if (fitW[s] <= 0) continue;
            medX[k] = disp[2 * s];
            medY[k] = disp[2 * s + 1];
            k++;
        }
        float mx = median(medX, k), my = median(medY, k);
        float c = START_SCALE * faceW;
        for (int s = 0; s < sparse; s++) {
            if (fitW[s] <= 0) continue;
            float ex = disp[2 * s] - mx, ey = disp[2 * s + 1] - my;
            fitW[s] = 1f / (1f + (ex * ex + ey * ey) / (c * c));
        }
        for (int it = 0; it < FIT_ITERATIONS; it++) {
            // Normal equations of dx = a x - b y + tx, dy = b x + a y + ty (centred x, y).
            double sw = 0, sxx = 0, sx = 0, sy = 0, r0 = 0, r1 = 0, r2 = 0, r3 = 0;
            for (int s = 0; s < sparse; s++) {
                float w = fitW[s];
                if (w <= 0) continue;
                float x = src[2 * s] - fcx, y = src[2 * s + 1] - fcy;
                float u = disp[2 * s], v = disp[2 * s + 1];
                sw += w;
                sxx += w * (x * x + y * y);
                sx += w * x;
                sy += w * y;
                r0 += w * (x * u + y * v);
                r1 += w * (x * v - y * u);
                r2 += w * u;
                r3 += w * v;
            }
            // [sxx 0 sx sy; 0 sxx -sy sx; sx -sy sw 0; sy sx 0 sw] [a b tx ty] = [r0 r1 r2 r3]
            set(m, 0, sxx + 1e-6, 0, sx, sy, r0);
            set(m, 1, 0, sxx + 1e-6, -sy, sx, r1);
            set(m, 2, sx, -sy, sw + 1e-6, 0, r2);
            set(m, 3, sy, sx, 0, sw + 1e-6, r3);
            if (!solve4(m)) {
                fa = fb = 0f;
                ftx = (float) (r2 / sw);
                fty = (float) (r3 / sw);
                return;
            }
            fa = (float) m[4];
            fb = (float) m[9];
            ftx = (float) m[14];
            fty = (float) m[19];
            if (it == FIT_ITERATIONS - 1) break;
            for (int s = 0; s < sparse; s++) {
                if (valid != null && !valid[s]) continue;
                float x = src[2 * s] - fcx, y = src[2 * s + 1] - fcy;
                float ex = disp[2 * s] - (fa * x - fb * y + ftx);
                float ey = disp[2 * s + 1] - (fb * x + fa * y + fty);
                float r = (float) Math.sqrt(ex * ex + ey * ey);
                fitW[s] = r <= huber ? 1f : huber / r;
                if (r > REJECT * faceW) fitW[s] = 0f;
            }
        }
    }

    /** Median of the first {@code n} values (reorders them); 0 if none. */
    private static float median(float[] v, int n) {
        if (n == 0) return 0f;
        // Insertion sort: n is about a hundred.
        for (int i = 1; i < n; i++) {
            float x = v[i];
            int j = i - 1;
            while (j >= 0 && v[j] > x) {
                v[j + 1] = v[j];
                j--;
            }
            v[j + 1] = x;
        }
        return (n & 1) == 1 ? v[n / 2] : 0.5f * (v[n / 2 - 1] + v[n / 2]);
    }

    private static void set(double[] m, int row, double a, double b, double c, double d, double e) {
        m[row * 5] = a;
        m[row * 5 + 1] = b;
        m[row * 5 + 2] = c;
        m[row * 5 + 3] = d;
        m[row * 5 + 4] = e;
    }

    /** Gauss-Jordan on a 4x5 augmented matrix in place; solution in column 4. */
    private static boolean solve4(double[] m) {
        for (int c = 0; c < 4; c++) {
            int piv = c;
            for (int r = c + 1; r < 4; r++) if (Math.abs(m[r * 5 + c]) > Math.abs(m[piv * 5 + c])) piv = r;
            if (Math.abs(m[piv * 5 + c]) < 1e-12) return false;
            if (piv != c) {
                for (int k = 0; k < 5; k++) {
                    double t = m[c * 5 + k];
                    m[c * 5 + k] = m[piv * 5 + k];
                    m[piv * 5 + k] = t;
                }
            }
            double d = m[c * 5 + c];
            for (int k = 0; k < 5; k++) m[c * 5 + k] /= d;
            for (int r = 0; r < 4; r++) {
                if (r == c) continue;
                double f = m[r * 5 + c];
                if (f == 0) continue;
                for (int k = 0; k < 5; k++) m[r * 5 + k] -= f * m[c * 5 + k];
            }
        }
        return true;
    }
}
