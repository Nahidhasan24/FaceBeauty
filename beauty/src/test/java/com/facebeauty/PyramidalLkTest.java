package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PyramidalLkTest {

    private static final int W = 144;
    private static final int H = 256;

    private static PyramidalLk.Pyramid pyramid(byte[] img) {
        PyramidalLk.Pyramid p = new PyramidalLk.Pyramid(W, H, 3);
        p.build(img, W);
        return p;
    }

    /** Grid of points well inside the image. */
    private static float[] grid(int nx, int ny) {
        float[] pts = new float[2 * nx * ny];
        int k = 0;
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx; i++) {
                pts[k++] = 30 + i * (W - 60f) / (nx - 1);
                pts[k++] = 40 + j * (H - 80f) / (ny - 1);
            }
        }
        return pts;
    }

    /** Largest tracking error against the known motion; fails on a lost track. */
    private static float maxError(float tx, float ty, float deg, float s) {
        FlowTestImages tex = new FlowTestImages(7, 3f, 400);
        PyramidalLk.Pyramid a = pyramid(tex.render(W, H, 0, 0, 0, 1));
        PyramidalLk.Pyramid b = pyramid(tex.render(W, H, tx, ty, deg, s));
        float[] in = grid(6, 8);
        int n = in.length / 2;
        float[] out = new float[in.length];
        boolean[] ok = new boolean[n];
        new PyramidalLk(11, 10, 0.01f).track(a, b, in, null, out, ok, n);
        float worst = 0f;
        float[] expect = new float[2];
        for (int i = 0; i < n; i++) {
            assertTrue("point " + i + " lost", ok[i]);
            FlowTestImages.move(in[2 * i], in[2 * i + 1], W, H, tx, ty, deg, s, expect);
            worst = Math.max(worst, (float) Math.hypot(out[2 * i] - expect[0], out[2 * i + 1] - expect[1]));
        }
        return worst;
    }

    @Test
    public void tracksSubPixelShift() {
        assertEquals(0f, maxError(0.4f, -0.3f, 0f, 1f), 0.05f);
    }

    @Test
    public void tracksLargerShiftThroughThePyramid() {
        // About 9 px at this size: beyond a single 11x11 window, found from the coarse levels.
        assertEquals(0f, maxError(7.5f, -5.2f, 0f, 1f), 0.15f);
    }

    @Test
    public void tracksRotationAndScale() {
        // A head roll of 4 degrees and 3 % closer, plus a shift.
        assertEquals(0f, maxError(2.2f, 1.4f, 4f, 1.03f), 0.25f);
    }

    @Test
    public void rejectsTexturelessWindow() {
        byte[] flat = new byte[W * H];
        java.util.Arrays.fill(flat, (byte) 128);
        PyramidalLk.Pyramid a = pyramid(flat);
        PyramidalLk.Pyramid b = pyramid(flat);
        float[] in = {70, 120};
        float[] out = new float[2];
        boolean[] ok = new boolean[1];
        new PyramidalLk(11, 10, 0.01f).track(a, b, in, null, out, ok, 1);
        assertFalse(ok[0]);
        // A lost point stays where it was (plus the guess, here none).
        assertEquals(70f, out[0], 0f);
        assertEquals(120f, out[1], 0f);
    }

    @Test
    public void pyramidHalvesAndAverages() {
        byte[] img = new byte[W * H];
        for (int i = 0; i < img.length; i++) img[i] = (byte) ((i % W) < W / 2 ? 0 : 200);
        PyramidalLk.Pyramid p = pyramid(img);
        assertEquals(72, p.w[1]);
        assertEquals(128, p.h[1]);
        assertEquals(36, p.w[2]);
        assertEquals(0f, p.img[2][0], 0f);
        assertEquals(200f, p.img[2][35], 0f);
        // Central-difference gradient at the step: (200 - 0) / 2.
        assertEquals(100f, p.gx[0][W / 2], 0f);
        assertTrue(p.fits(W, H, 3));
    }
}
