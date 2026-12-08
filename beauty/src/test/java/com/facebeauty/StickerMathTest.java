package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** {@link StickerMath}: head pose from landmarks, part placement, warp inversion, grid, packing. */
public class StickerMathTest {

    private static final int W = 720;
    private static final int H = 1280;

    private static StickerMath.Pose pose(float yawDeg, float rollDeg, boolean mirror) {
        float[] lm = SyntheticFace.make((float) Math.toRadians(yawDeg), rollDeg, 0.5f, 0.5f, 0.5f, W, H, mirror);
        StickerMath.Pose p = new StickerMath.Pose();
        assertTrue(StickerMath.pose(lm, W, H, p));
        return p;
    }

    @Test
    public void frontalFaceIsUprightWithNoYaw() {
        StickerMath.Pose p = pose(0f, 0f, false);
        assertEquals(1f, p.exX, 1e-3f);
        assertEquals(0f, p.exY, 1e-3f);
        assertEquals(0f, p.eyX, 1e-3f);
        assertEquals(1f, p.eyY, 1e-3f);
        assertEquals(0f, p.yaw, 0.02f);
        assertFalse(p.mirrored);
        // Scale = outer eye-corner distance in pixels.
        float[] lm = SyntheticFace.make(0f, 0f, 0.5f, 0.5f, 0.5f, W, H, false);
        float eyeD = (lm[2 * 263] - lm[2 * 33]) * W;
        assertEquals(eyeD, p.scale, eyeD * 0.02f);
    }

    @Test
    public void rollFollowsTheEyeLine() {
        for (float roll : new float[]{-30f, -10f, 15f, 40f}) {
            StickerMath.Pose p = pose(0f, roll, false);
            // Pixel space is y up, so a counter-clockwise roll is a positive angle.
            assertEquals(roll, (float) Math.toDegrees(Math.atan2(p.exY, p.exX)), 0.5f);
            assertEquals(0f, p.exX * p.eyX + p.exY * p.eyY, 1e-4f);
        }
    }

    @Test
    public void yawHasTheRightSignGrowsMonotonicallyAndIsRoughlyRight() {
        float prev = -10f;
        for (float deg = -50f; deg <= 50f; deg += 10f) {
            StickerMath.Pose p = pose(deg, 0f, false);
            assertTrue("monotonic at " + deg, p.yaw > prev);
            prev = p.yaw;
            float est = (float) Math.toDegrees(p.yaw);
            if (deg != 0f) assertEquals("sign at " + deg, Math.signum(deg), Math.signum(est), 0f);
            assertEquals("estimate at " + deg, deg, est, Math.max(6f, Math.abs(deg) * 0.4f));
        }
    }

    @Test
    public void scaleStaysSteadyWhenTheHeadTurns() {
        float s0 = pose(0f, 0f, false).scale;
        for (float deg : new float[]{-45f, -25f, 25f, 45f}) {
            assertEquals("yaw " + deg, s0, pose(deg, 0f, false).scale, s0 * 0.15f);
        }
        float rolled = pose(0f, 30f, false).scale;
        assertEquals(s0, rolled, s0 * 0.02f);
    }

    @Test
    public void mirroredInputIsDetectedAndStaysUpright() {
        StickerMath.Pose p = pose(0f, 0f, true);
        assertTrue(p.mirrored);
        assertEquals(1f, p.eyY, 1e-3f);
        assertEquals(1f, p.exX, 1e-3f);
    }

    @Test
    public void mirroredInputPlacesTheMirrorImage() {
        StickerSpec spec = StickerArt.spec(Stickers.HEARTS);
        float[] lmA = SyntheticFace.make(0.3f, 10f, 0.5f, 0.45f, 0.5f, W, H, false);
        float[] lmB = SyntheticFace.make(0.3f, 10f, 0.5f, 0.45f, 0.5f, W, H, true);
        StickerMath.Pose pa = new StickerMath.Pose(), pb = new StickerMath.Pose();
        StickerMath.pose(lmA, W, H, pa);
        StickerMath.pose(lmB, W, H, pb);
        float[] a = new float[2], b = new float[2], ca = new float[8], cb = new float[8];
        for (StickerSpec.Part part : spec.parts) {
            StickerMath.anchor(lmA, part.anchor, W, H, a);
            StickerMath.anchor(lmB, part.anchor, W, H, b);
            float alphaA = StickerMath.place(pa, a[0], a[1], part, 0.3f, ca);
            float alphaB = StickerMath.place(pb, b[0], b[1], part, 0.3f, cb);
            assertEquals(alphaA, alphaB, 1e-3f);
            for (int k = 0; k < 4; k++) {
                // Same corner of the art, mirrored about the image centre.
                assertEquals(W - ca[2 * k], cb[2 * k], 0.5f);
                assertEquals(ca[2 * k + 1], cb[2 * k + 1], 0.5f);
            }
        }
    }

    @Test
    public void placeBuildsTheRotatedScaledRectangle() {
        StickerMath.Pose p = new StickerMath.Pose();
        p.scale = 100f;
        p.exX = 1f;
        p.eyY = 1f;
        StickerSpec.Part part = new StickerSpec.Part(0).at(0.5f, 0.25f, 0f).width(0.8f).pivot(0.5f, 1f);
        part.aspect = 0.5f;
        float[] c = new float[8];
        assertEquals(1f, StickerMath.place(p, 300f, 400f, part, 0f, c), 0f);
        // Pivot = bottom centre at anchor + (50, 25): box 80 x 40 above it.
        assertEquals(310f, c[0], 1e-3f); // TL x
        assertEquals(465f, c[1], 1e-3f); // TL y (y up)
        assertEquals(390f, c[2], 1e-3f); // TR x
        assertEquals(425f, c[5], 1e-3f); // BL y
        // 90 degrees counter-clockwise around the pivot: the top now points to -x.
        part.rotation(90f);
        StickerMath.place(p, 300f, 400f, part, 0f, c);
        assertEquals(350f - 40f, c[0], 1e-3f);
        assertEquals(425f - 40f, c[1], 1e-3f);
    }

    @Test
    public void yawSquashesAndHidesTheFarSide() {
        StickerMath.Pose p = new StickerMath.Pose();
        p.scale = 100f;
        p.exX = 1f;
        p.eyY = 1f;
        StickerSpec.Part right = new StickerSpec.Part(0).width(1f).facing(0.6f); // image-right cheek
        StickerSpec.Part left = right.mirrored();
        float[] c = new float[8];
        p.yaw = 0f;
        StickerMath.place(p, 0f, 0f, right, 0f, c);
        float w0 = c[2] - c[0];
        assertEquals(100f, w0, 1e-3f);
        // Nose toward +x: the right cheek turns away (narrower, then gone), the left one toward us.
        p.yaw = 0.5f;
        assertTrue(StickerMath.place(p, 0f, 0f, right, 0f, c) > 0f);
        assertTrue(c[2] - c[0] < w0 * 0.75f);
        assertTrue(StickerMath.place(p, 0f, 0f, left, 0f, c) == 1f);
        assertTrue(c[2] - c[0] > w0);
        p.yaw = 1.2f;
        assertEquals(0f, StickerMath.place(p, 0f, 0f, right, 0f, c), 0f);
        // Depth swings sideways with yaw: something behind the anchor moves against the nose.
        StickerSpec.Part behind = new StickerSpec.Part(0).at(0f, 0f, -0.4f);
        p.yaw = 0.4f;
        StickerMath.place(p, 0f, 0f, behind, 0f, c);
        assertTrue((c[0] + c[2]) * 0.5f < -10f);
    }

    @Test
    public void mouthTriggeredPartsWaitForAnOpenMouth() {
        StickerMath.Pose p = new StickerMath.Pose();
        p.scale = 100f;
        p.exX = 1f;
        p.eyY = 1f;
        StickerSpec.Part tongue = new StickerSpec.Part(0).onMouthOpen();
        float[] c = new float[8];
        p.mouthOpen = 0.02f;
        assertEquals(0f, StickerMath.place(p, 0f, 0f, tongue, 0f, c), 0f);
        p.mouthOpen = 0.3f;
        assertEquals(1f, StickerMath.place(p, 0f, 0f, tongue, 0f, c), 0f);
    }

    @Test
    public void bobAnimationIsPeriodic() {
        StickerMath.Pose p = new StickerMath.Pose();
        p.scale = 100f;
        p.exX = 1f;
        p.eyY = 1f;
        StickerSpec.Part part = new StickerSpec.Part(0).anim(StickerSpec.ANIM_BOB, 0.1f, 0.5f, 0f);
        float[] c = new float[8];
        StickerMath.place(p, 0f, 0f, part, 0.5f, c); // quarter period: top of the bob
        assertEquals(10f + 50f, c[1], 1e-3f);
        StickerMath.place(p, 0f, 0f, part, 2.5f, c); // one period later
        assertEquals(10f + 50f, c[1], 1e-3f);
    }

    @Test
    public void unwarpInvertsTheReshapeWarp() {
        Random r = new Random(3);
        int count = 30;
        float[] opA = new float[count * 4], opB = new float[count * 4];
        for (int i = 0; i < count; i++) {
            float radius = 40f + r.nextFloat() * 160f;
            opA[4 * i] = 200f + r.nextFloat() * 300f;
            opA[4 * i + 1] = 400f + r.nextFloat() * 500f;
            opA[4 * i + 2] = 1f / (radius * radius);
            opA[4 * i + 3] = i % 3 == 0 ? (r.nextFloat() - 0.3f) * 0.25f : 0f;
            // Moves are capped at 0.4 r like BeautyRenderer#addMoveOp.
            float ang = r.nextFloat() * 6.28f, len = r.nextFloat() * 0.4f * radius * (i % 3 == 0 ? 0f : 1f);
            opB[4 * i] = (float) Math.cos(ang) * len;
            opB[4 * i + 1] = (float) Math.sin(ang) * len;
        }
        float[] q = new float[2], back = new float[2];
        float worst = 0f;
        for (int k = 0; k < 400; k++) {
            float x = r.nextFloat() * W, y = r.nextFloat() * H;
            StickerMath.unwarp(x, y, opA, opB, count, 8, q);
            StickerMath.warp(q[0], q[1], opA, opB, count, back);
            worst = Math.max(worst, (float) Math.hypot(back[0] - x, back[1] - y));
        }
        assertTrue("worst error " + worst + " px", worst < 1.5f);
        // No ops: identity.
        StickerMath.unwarp(12f, 34f, opA, opB, 0, 4, q);
        assertEquals(12f, q[0], 0f);
        assertEquals(34f, q[1], 0f);
    }

    @Test
    public void gridTilesCoverTheTargetExactly() {
        int[][] cases = {{2, 2, 1080, 1920, 0}, {3, 3, 1081, 1919, 0}, {2, 1, 720, 1280, 0}, {2, 1, 1280, 720, 90},
                {3, 3, 640, 480, 270}};
        int[] rects = new int[4 * 9];
        for (int[] cs : cases) {
            int n = StickerMath.gridRects(cs[0], cs[1], cs[2], cs[3], cs[4], rects);
            assertEquals(cs[0] * cs[1], n);
            long area = 0;
            for (int i = 0; i < n; i++) {
                int x = rects[4 * i], y = rects[4 * i + 1], w = rects[4 * i + 2], h = rects[4 * i + 3];
                assertTrue(w > 0 && h > 0 && x + w <= cs[2] && y + h <= cs[3]);
                area += (long) w * h;
            }
            assertEquals((long) cs[2] * cs[3], area);
        }
        // An upright side-by-side split on a 90-degree buffer splits the buffer's height.
        StickerMath.gridRects(2, 1, 1280, 720, 90, rects);
        assertEquals(1280, rects[2]);
        assertEquals(360, rects[3]);
    }

    @Test
    public void packedCellsNeverOverlap() {
        int[] w = {256, 512, 128, 1024, 256, 128, 256};
        int[] h = {256, 256, 128, 384, 512, 128, 192};
        int[] xy = new int[2 * w.length];
        int pad = 4;
        int used = StickerMath.pack(w, h, 1024, pad, xy);
        for (int i = 0; i < w.length; i++) {
            assertTrue(xy[2 * i] >= pad && xy[2 * i] + w[i] + pad <= 1024 + 8);
            assertTrue(xy[2 * i + 1] + h[i] <= used);
            for (int j = i + 1; j < w.length; j++) {
                boolean apart = xy[2 * i] + w[i] + pad <= xy[2 * j] || xy[2 * j] + w[j] + pad <= xy[2 * i]
                        || xy[2 * i + 1] + h[i] + pad <= xy[2 * j + 1] || xy[2 * j + 1] + h[j] + pad <= xy[2 * i + 1];
                assertTrue(i + " overlaps " + j, apart);
            }
        }
        assertEquals(1024, StickerMath.nextPow2(1000));
        assertEquals(512, StickerMath.nextPow2(512));
    }
}
