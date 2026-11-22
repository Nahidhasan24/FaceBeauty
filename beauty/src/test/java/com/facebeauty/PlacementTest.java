package com.facebeauty;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** {@link BeautyRenderer#placement}: aspect fitting, mirror/flip and the output rotation. */
public class PlacementTest {

    private static final float EPS = 1e-6f;

    private static float[] place(int inW, int inH, int outW, int outH, BeautyRenderer.ScaleType type,
                                 boolean mirror, boolean flipY, int rotation) {
        float[] dst = new float[8];
        BeautyRenderer.placement(inW, inH, outW, outH, type, mirror, flipY, rotation, dst);
        return dst;
    }

    /** The pre-change formula, kept here to prove rotation 0 is bit-for-bit unchanged. */
    private static float[] legacy(int inW, int inH, int outW, int outH, BeautyRenderer.ScaleType type,
                                  boolean mirror, boolean flipY) {
        float inAspect = inW / (float) inH;
        float outAspect = outW / (float) outH;
        float scaleX = 1f, scaleY = 1f;
        if ((inAspect > outAspect) == (type == BeautyRenderer.ScaleType.FILL)) {
            scaleX = inAspect / outAspect;
        } else {
            scaleY = outAspect / inAspect;
        }
        if (mirror) scaleX = -scaleX;
        if (flipY) scaleY = -scaleY;
        return new float[]{scaleX, scaleY, 0f, 0f};
    }

    @Test
    public void rotationZeroMatchesLegacyPlacementExactly() {
        int[][] sizes = {{720, 1280, 720, 1280}, {720, 1280, 1080, 1920}, {720, 1280, 1280, 720},
                {1280, 720, 720, 1280}, {540, 960, 1000, 1000}, {1080, 1920, 1080, 2400}};
        for (int[] s : sizes) {
            for (BeautyRenderer.ScaleType type : BeautyRenderer.ScaleType.values()) {
                for (int flags = 0; flags < 4; flags++) {
                    boolean mirror = (flags & 1) != 0, flip = (flags & 2) != 0;
                    float[] got = place(s[0], s[1], s[2], s[3], type, mirror, flip, 0);
                    float[] want = legacy(s[0], s[1], s[2], s[3], type, mirror, flip);
                    assertEquals(want[0], got[0], 0f);
                    assertEquals(want[1], got[1], 0f);
                    assertArrayEquals("identity rotation", new float[]{1, 0, 0, 1},
                            new float[]{got[4], got[5], got[6], got[7]}, 0f);
                }
            }
        }
    }

    @Test
    public void sensorOrientedTargetFillsWithoutStretch() {
        // Upright 720x1280 processed into a 1280x720 sensor buffer with rotation 90/270:
        // same aspect once rotated, so no scaling at all.
        for (int rot : new int[]{90, 270}) {
            float[] p = place(720, 1280, 1280, 720, BeautyRenderer.ScaleType.FILL, false, false, rot);
            assertEquals(1f, p[0], EPS);
            assertEquals(1f, p[1], EPS);
        }
        // 180 keeps the axes.
        float[] p = place(1280, 720, 1280, 720, BeautyRenderer.ScaleType.FILL, false, false, 180);
        assertEquals(1f, p[0], EPS);
        assertEquals(1f, p[1], EPS);
    }

    @Test
    public void rotationMatricesAreExact() {
        assertArrayEquals(new float[]{0, 1, -1, 0}, rot(90), 0f);
        assertArrayEquals(new float[]{-1, 0, 0, -1}, rot(180), 0f);
        assertArrayEquals(new float[]{0, -1, 1, 0}, rot(270), 0f);
        assertArrayEquals(rot(270), rot(-90), 0f);
        assertArrayEquals(rot(90), rot(450), 0f);
    }

    /**
     * The point of the change: a consumer that rotates the written buffer by {@code rotation}
     * degrees clockwise (WebRTC's VideoFrame contract) must see the upright image. In y-up clip
     * space a clockwise display rotation is [c s; -s c]. For every corner, display(write(u)) == u.
     * Also checks the WebRTC convention: with rotation 90, the buffer's top-left corner is shown
     * at the top-right.
     */
    @Test
    public void consumerRotationRestoresUprightImage() {
        float[][] corners = {{-1, -1}, {1, -1}, {-1, 1}, {1, 1}, {0.3f, -0.7f}};
        for (int rot : new int[]{0, 90, 180, 270}) {
            float[] m = rot(rot);
            double rad = Math.toRadians(rot);
            float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
            for (float[] u : corners) {
                // write: b = [m4 m6; m5 m7] * u   (column-major mat2(m4,m5 | m6,m7))
                float bx = m[0] * u[0] + m[2] * u[1];
                float by = m[1] * u[0] + m[3] * u[1];
                // consumer: rotate b clockwise by rot (y-up) -> [c s; -s c]
                float dx = c * bx + s * by;
                float dy = -s * bx + c * by;
                assertEquals("x rot=" + rot, u[0], dx, 1e-5f);
                assertEquals("y rot=" + rot, u[1], dy, 1e-5f);
            }
        }
        // rotation 90: upright top-right (1,1) is written at buffer top-left (-1,1).
        float[] m = rot(90);
        assertEquals(-1f, m[0] * 1 + m[2] * 1, 0f);
        assertEquals(1f, m[1] * 1 + m[3] * 1, 0f);
    }

    private static float[] rot(int rotation) {
        float[] p = place(16, 16, 16, 16, BeautyRenderer.ScaleType.FILL, false, false, rotation);
        return new float[]{p[4], p[5], p[6], p[7]};
    }
}
