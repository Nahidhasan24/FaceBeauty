package com.facebeauty;

/**
 * Sparse pyramidal Lucas-Kanade optical flow (Bouguet's scheme) on small 8-bit luma images, in
 * plain Java and allocation-free once sized: the live preview tracks a few dozen face points from
 * one camera frame to the next with it (see {@link FlowTracker}).
 *
 * <p>Each frame is turned into a {@link Pyramid} once (levels halved by 2x2 averaging, with
 * central-difference gradients per level), so a pyramid built for frame n is reused as the
 * "previous" image when tracking n to n+1. Coordinates are pixels of level 0, pixel centres at
 * integers.
 *
 * <p>Not thread-safe; one instance per thread.
 */
final class PyramidalLk {

    /** One frame's image pyramid with gradients. */
    static final class Pyramid {
        final int levels;
        final int[] w;
        final int[] h;
        final float[][] img;
        final float[][] gx;
        final float[][] gy;
        long timestampNs;

        Pyramid(int width, int height, int levels) {
            this.levels = levels;
            w = new int[levels];
            h = new int[levels];
            img = new float[levels][];
            gx = new float[levels][];
            gy = new float[levels][];
            int lw = width, lh = height;
            for (int l = 0; l < levels; l++) {
                w[l] = lw;
                h[l] = lh;
                img[l] = new float[lw * lh];
                gx[l] = new float[lw * lh];
                gy[l] = new float[lw * lh];
                lw = Math.max(1, lw / 2);
                lh = Math.max(1, lh / 2);
            }
        }

        boolean fits(int width, int height, int levels) {
            return this.levels == levels && w[0] == width && h[0] == height;
        }

        /** Fills the pyramid from 8-bit luma, rows top-down, {@code stride} bytes per row. */
        void build(byte[] luma, int stride) {
            float[] dst = img[0];
            int width = w[0];
            for (int y = 0; y < h[0]; y++) {
                int s = y * stride;
                int d = y * width;
                for (int x = 0; x < width; x++) dst[d + x] = luma[s + x] & 0xff;
            }
            for (int l = 1; l < levels; l++) {
                float[] src = img[l - 1];
                float[] out = img[l];
                int sw = w[l - 1], sh = h[l - 1];
                for (int y = 0; y < h[l]; y++) {
                    int y0 = Math.min(2 * y, sh - 1), y1 = Math.min(2 * y + 1, sh - 1);
                    for (int x = 0; x < w[l]; x++) {
                        int x0 = Math.min(2 * x, sw - 1), x1 = Math.min(2 * x + 1, sw - 1);
                        out[y * w[l] + x] = 0.25f * (src[y0 * sw + x0] + src[y0 * sw + x1]
                                + src[y1 * sw + x0] + src[y1 * sw + x1]);
                    }
                }
            }
            for (int l = 0; l < levels; l++) gradients(l);
        }

        private void gradients(int l) {
            float[] im = img[l];
            float[] ox = gx[l];
            float[] oy = gy[l];
            int lw = w[l], lh = h[l];
            for (int y = 0; y < lh; y++) {
                int ym = Math.max(0, y - 1) * lw, yp = Math.min(lh - 1, y + 1) * lw, row = y * lw;
                for (int x = 0; x < lw; x++) {
                    int xm = Math.max(0, x - 1), xp = Math.min(lw - 1, x + 1);
                    ox[row + x] = 0.5f * (im[row + xp] - im[row + xm]);
                    oy[row + x] = 0.5f * (im[yp + x] - im[ym + x]);
                }
            }
        }
    }

    private final int half;
    private final int maxIterations;
    private final float epsilon2;
    /** Template window values and gradients for the point being tracked. */
    private final float[] tI;
    private final float[] tX;
    private final float[] tY;

    /**
     * @param window        square window side in pixels (odd, e.g. 11)
     * @param maxIterations Gauss-Newton steps per level
     * @param epsilon       stop when an update is shorter than this (pixels)
     */
    PyramidalLk(int window, int maxIterations, float epsilon) {
        this.half = window / 2;
        this.maxIterations = maxIterations;
        this.epsilon2 = epsilon * epsilon;
        int n = (2 * half + 1) * (2 * half + 1);
        tI = new float[n];
        tX = new float[n];
        tY = new float[n];
    }

    /**
     * Tracks {@code count} points from {@code a} to {@code b}.
     *
     * @param in    x0, y0, x1, y1... in {@code a} (level-0 pixels)
     * @param guess initial displacement per point (dx, dy), or null for none
     * @param out   positions in {@code b}; may alias nothing else
     * @param ok    false where the point could not be tracked (textureless, left the image)
     */
    void track(Pyramid a, Pyramid b, float[] in, float[] guess, float[] out, boolean[] ok, int count) {
        for (int i = 0; i < count; i++) {
            float px = in[2 * i], py = in[2 * i + 1];
            float gxs = guess != null ? guess[2 * i] : 0f;
            float gys = guess != null ? guess[2 * i + 1] : 0f;
            boolean good = true;
            int top = a.levels - 1;
            float scale = 1f / (1 << top);
            // Guess carried down the pyramid in the coordinates of the current level.
            float dx = gxs * scale, dy = gys * scale;
            for (int l = top; l >= 0 && good; l--) {
                float s = 1f / (1 << l);
                float[] d = trackLevel(a, b, l, px * s, py * s, dx, dy);
                if (d == null) {
                    good = false;
                    break;
                }
                dx = d[0];
                dy = d[1];
                if (l > 0) {
                    dx *= 2f;
                    dy *= 2f;
                }
            }
            float qx = px + dx, qy = py + dy;
            if (good && (qx < 0 || qy < 0 || qx > b.w[0] - 1 || qy > b.h[0] - 1)) good = false;
            out[2 * i] = good ? qx : px + gxs;
            out[2 * i + 1] = good ? qy : py + gys;
            ok[i] = good;
        }
    }

    private final float[] result = new float[2];

    /** One level: returns the refined displacement (this level's pixels) or null if lost. */
    private float[] trackLevel(Pyramid a, Pyramid b, int l, float px, float py, float dx, float dy) {
        int lw = a.w[l], lh = a.h[l];
        if (px < 0 || py < 0 || px > lw - 1 || py > lh - 1) return null;
        float[] ai = a.img[l], ax = a.gx[l], ay = a.gy[l], bi = b.img[l];
        // Template: same sub-pixel weights for every window pixel.
        int ix = (int) Math.floor(px), iy = (int) Math.floor(py);
        float fx = px - ix, fy = py - iy;
        float w00 = (1 - fx) * (1 - fy), w10 = fx * (1 - fy), w01 = (1 - fx) * fy, w11 = fx * fy;
        float gxx = 0, gxy = 0, gyy = 0;
        int k = 0;
        boolean inside = ix - half >= 0 && iy - half >= 0 && ix + half + 1 < lw && iy + half + 1 < lh;
        for (int wy = -half; wy <= half; wy++) {
            int y0 = clamp(iy + wy, lh), y1 = clamp(iy + wy + 1, lh);
            if (inside) {
                // Fast path: whole window inside, neighbours are +1 / +lw.
                int i = y0 * lw + ix - half;
                for (int wx = -half; wx <= half; wx++, k++, i++) {
                    float vi = w00 * ai[i] + w10 * ai[i + 1] + w01 * ai[i + lw] + w11 * ai[i + lw + 1];
                    float vx = w00 * ax[i] + w10 * ax[i + 1] + w01 * ax[i + lw] + w11 * ax[i + lw + 1];
                    float vy = w00 * ay[i] + w10 * ay[i + 1] + w01 * ay[i + lw] + w11 * ay[i + lw + 1];
                    tI[k] = vi;
                    tX[k] = vx;
                    tY[k] = vy;
                    gxx += vx * vx;
                    gxy += vx * vy;
                    gyy += vy * vy;
                }
                continue;
            }
            for (int wx = -half; wx <= half; wx++, k++) {
                int x0 = clamp(ix + wx, lw), x1 = clamp(ix + wx + 1, lw);
                int i00 = y0 * lw + x0, i10 = y0 * lw + x1, i01 = y1 * lw + x0, i11 = y1 * lw + x1;
                float vi = w00 * ai[i00] + w10 * ai[i10] + w01 * ai[i01] + w11 * ai[i11];
                float vx = w00 * ax[i00] + w10 * ax[i10] + w01 * ax[i01] + w11 * ax[i11];
                float vy = w00 * ay[i00] + w10 * ay[i10] + w01 * ay[i01] + w11 * ay[i11];
                tI[k] = vi;
                tX[k] = vx;
                tY[k] = vy;
                gxx += vx * vx;
                gxy += vx * vy;
                gyy += vy * vy;
            }
        }
        int n = k;
        float det = gxx * gyy - gxy * gxy;
        // Smallest eigenvalue per pixel: below ~1e-2 grey levels^2 the window has no texture.
        float tr = 0.5f * (gxx + gyy);
        float minEig = tr - (float) Math.sqrt(Math.max(0f, tr * tr - det));
        if (minEig / n < 1e-2f || det < 1e-6f) return null;
        float inv = 1f / det;
        int bw = b.w[l], bh = b.h[l];
        for (int it = 0; it < maxIterations; it++) {
            float qx = px + dx, qy = py + dy;
            if (qx < -half || qy < -half || qx > bw - 1 + half || qy > bh - 1 + half) return null;
            int jx = (int) Math.floor(qx), jy = (int) Math.floor(qy);
            float ex = qx - jx, ey = qy - jy;
            float v00 = (1 - ex) * (1 - ey), v10 = ex * (1 - ey), v01 = (1 - ex) * ey, v11 = ex * ey;
            float bx = 0, by = 0;
            k = 0;
            boolean in = jx - half >= 0 && jy - half >= 0 && jx + half + 1 < bw && jy + half + 1 < bh;
            for (int wy = -half; wy <= half; wy++) {
                int y0 = clamp(jy + wy, bh), y1 = clamp(jy + wy + 1, bh);
                int r0 = y0 * bw, r1 = y1 * bw;
                if (in) {
                    int i = r0 + jx - half;
                    for (int wx = -half; wx <= half; wx++, k++, i++) {
                        float vb = v00 * bi[i] + v10 * bi[i + 1] + v01 * bi[i + bw] + v11 * bi[i + bw + 1];
                        float diff = tI[k] - vb;
                        bx += diff * tX[k];
                        by += diff * tY[k];
                    }
                    continue;
                }
                for (int wx = -half; wx <= half; wx++, k++) {
                    int x0 = clamp(jx + wx, bw), x1 = clamp(jx + wx + 1, bw);
                    float vb = v00 * bi[r0 + x0] + v10 * bi[r0 + x1] + v01 * bi[r1 + x0] + v11 * bi[r1 + x1];
                    float diff = tI[k] - vb;
                    bx += diff * tX[k];
                    by += diff * tY[k];
                }
            }
            float sx = (gyy * bx - gxy * by) * inv;
            float sy = (gxx * by - gxy * bx) * inv;
            dx += sx;
            dy += sy;
            if (sx * sx + sy * sy < epsilon2) break;
        }
        result[0] = dx;
        result[1] = dy;
        return result;
    }

    private static int clamp(int v, int size) {
        return v < 0 ? 0 : (v >= size ? size - 1 : v);
    }
}
