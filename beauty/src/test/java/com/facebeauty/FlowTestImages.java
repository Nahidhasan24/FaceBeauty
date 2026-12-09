package com.facebeauty;

import java.util.Random;

/** Smooth random textures moved by known transforms, for the optical-flow tests. */
final class FlowTestImages {

    private final Octave fine;
    private final Octave coarse;

    /**
     * Value noise (random grey levels on a grid, smoothly interpolated) at two scales, {@code cell}
     * and 4x coarser, like skin detail over facial features.
     */
    FlowTestImages(long seed, float cell, int extentPx) {
        Random r = new Random(seed);
        fine = new Octave(r, cell, extentPx);
        coarse = new Octave(r, 4 * cell, extentPx);
    }

    /** Texture value at a continuous position (texture pixels, origin at the centre). */
    float at(float x, float y) {
        return 30f + 0.4f * fine.at(x, y) + 0.6f * coarse.at(x, y);
    }

    private static final class Octave {
        private final float[] grid;
        private final int gw;
        private final int gh;
        private final float cell;

        Octave(Random r, float cell, int extentPx) {
            this.cell = cell;
            gw = (int) (extentPx / cell) + 4;
            gh = gw;
            grid = new float[gw * gh];
            for (int i = 0; i < grid.length; i++) grid[i] = 195f * r.nextFloat();
        }

        float at(float x, float y) {
            float gx = x / cell + gw / 2f, gy = y / cell + gh / 2f;
            int ix = (int) Math.floor(gx), iy = (int) Math.floor(gy);
            float fx = smooth(gx - ix), fy = smooth(gy - iy);
            ix = Math.max(0, Math.min(gw - 2, ix));
            iy = Math.max(0, Math.min(gh - 2, iy));
            float a = grid[iy * gw + ix], b = grid[iy * gw + ix + 1];
            float c = grid[(iy + 1) * gw + ix], d = grid[(iy + 1) * gw + ix + 1];
            return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy;
        }
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    /**
     * Renders the texture moved by: scale {@code s} and rotation {@code deg} about the image
     * centre, then shifted by ({@code tx}, {@code ty}). A texture point at image position p moves
     * to {@link #move}(p).
     */
    byte[] render(int w, int h, float tx, float ty, float deg, float s) {
        byte[] out = new byte[w * h];
        double a = Math.toRadians(deg);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        float cx = (w - 1) / 2f, cy = (h - 1) / 2f;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                // Inverse of move(): image pixel -> texture position.
                float qx = (x - tx - cx) / s, qy = (y - ty - cy) / s;
                float ux = cos * qx + sin * qy, uy = -sin * qx + cos * qy;
                float v = at(ux, uy);
                out[y * w + x] = (byte) Math.max(0, Math.min(255, Math.round(v)));
            }
        }
        return out;
    }

    /** Where image point (x, y) of the unmoved texture goes; writes {x', y'} into out. */
    static void move(float x, float y, int w, int h, float tx, float ty, float deg, float s, float[] out) {
        double a = Math.toRadians(deg);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        float cx = (w - 1) / 2f, cy = (h - 1) / 2f;
        float px = x - cx, py = y - cy;
        out[0] = s * (cos * px - sin * py) + cx + tx;
        out[1] = s * (sin * px + cos * py) + cy + ty;
    }
}
