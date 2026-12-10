package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The landmark side of pixel-guided makeup: the soft UV regions eye and cheek makeup may act in
 * ({@link MakeupTexture}) and the colour reference points the composite shader samples
 * ({@link BeautyRenderer#makeupReferences}).
 */
public class PixelGuidedMakeupTest {

    private static float u(int lm) {
        return FaceMesh.UV[2 * lm];
    }

    private static float v(int lm) {
        return FaceMesh.UV[2 * lm + 1];
    }

    /** R blush, G eyeshadow, B liner, A lashes. */
    private static float[] at(float u, float v) {
        return MakeupTexture.at(u, v);
    }

    @Test
    public void linerAndLashesHugTheUpperLashLineOnBothEyes() {
        for (int[] lid : new int[][]{MakeupTexture.RIGHT_LID, MakeupTexture.LEFT_LID}) {
            for (int k = 1; k < lid.length - 1; k++) {
                int i = lid[k];
                // Just above the lash line: liner and lashes act.
                float[] on = at(u(i), v(i) - 0.002f);
                assertTrue("liner at " + i + ": " + on[2], on[2] > 0.3f);
                assertTrue("lashes at " + i + ": " + on[3], on[3] > 0.5f);
                // Well up the lid: neither (the crease is not lined).
                float[] lid3 = at(u(i), v(i) - 0.035f);
                assertEquals(0f, lid3[2], 0f);
                assertEquals(0f, lid3[3], 0f);
            }
        }
    }

    @Test
    public void lashesReachHigherThanLiner() {
        int i = 160; // right upper lid, toward the outer corner
        float[] p = at(u(i), v(i) - 0.012f);
        assertTrue("lashes " + p[3] + " > liner " + p[2], p[3] > p[2]);
    }

    @Test
    public void nothingActsInsideTheEyeOrOnTheBrows() {
        float[][] eyes = {{u(159), u(145), v(159), v(145)}, {u(386), u(374), v(386), v(374)}};
        for (float[] e : eyes) {
            float[] mid = at((e[0] + e[1]) * 0.5f, (e[2] + e[3]) * 0.5f);
            assertEquals(0f, mid[1], 0f);
            assertEquals(0f, mid[2], 0f);
            assertEquals(0f, mid[3], 0f);
        }
        for (int b : new int[]{52, 65, 282, 295}) {
            float[] brow = at(u(b), v(b));
            assertEquals(0f, brow[2], 0f);
            assertEquals(0f, brow[3], 0f);
            assertTrue("shadow on brow " + b + ": " + brow[1], brow[1] < 0.05f);
        }
    }

    @Test
    public void noPaintedWingPastTheOuterCorner() {
        // Where the old texture drew the wing tip: outward and up from the outer corner.
        float[] r = at(u(33) - 0.035f, v(33) - 0.025f);
        float[] l = at(u(263) + 0.035f, v(263) - 0.025f);
        for (int c = 1; c < 4; c++) {
            assertEquals(0f, r[c], 0f);
            assertEquals(0f, l[c], 0f);
        }
    }

    @Test
    public void eyeshadowFadesFromTheLashLineToTheBrow() {
        float prev = 2f;
        for (int k = 0; k <= 10; k++) {
            float t = 0.05f + 0.09f * k; // from just above the lid at 159 toward the brow at 52
            float s = at(u(159) + (u(52) - u(159)) * t, v(159) + (v(52) - v(159)) * t)[1];
            assertTrue("t " + t + ": " + s + " <= " + prev, s <= prev + 1e-4f);
            prev = s;
        }
        assertTrue(at(u(159), v(159) - 0.006f)[1] > 0.9f);
    }

    @Test
    public void blushStaysOnTheCheeks() {
        assertTrue(at(u(50) + (u(116) - u(50)) * 0.35f, v(50) + (v(116) - v(50)) * 0.35f)[0] > 0.9f);
        for (int lm : new int[]{1, 13, 14, 159, 386, 10, 152}) {
            assertEquals("landmark " + lm, 0f, at(u(lm), v(lm))[0], 0f);
        }
    }

    @Test
    public void textureHasFourChannelsPerTexel() {
        assertEquals(MakeupTexture.SIZE * MakeupTexture.SIZE * 4, MakeupTexture.create().capacity());
        float[][] ch = MakeupTexture.channels(32);
        assertEquals(4, ch.length);
        for (float[] c : ch) assertEquals(32 * 32, c.length);
    }

    @Test
    public void referencePointsSitOnTheLipsAndOnSkin() {
        int w = 720, h = 1280;
        Object[][] poses = {{0f, 0f, false}, {0.4f, 0f, false}, {-0.3f, 20f, true}, {0f, -35f, false}};
        for (Object[] pose : poses) {
            float[] lm = SyntheticFace.make((float) pose[0], (float) pose[1], 0.5f, 0.5f, 0.5f, w, h, (boolean) pose[2]);
            float[] lip = new float[4], skin = new float[4], chin = new float[4], brow = new float[4];
            BeautyRenderer.makeupReferences(lm, 0, lip, skin, chin, brow);
            String at = "pose " + pose[0] + "/" + pose[1] + "/" + pose[2];
            float[] outer = upright(lm, FaceRegions.LIPS_OUTER), inner = upright(lm, FaceRegions.LIPS_INNER);
            for (int k = 0; k < 4; k += 2) {
                assertTrue(at + " lip ref " + k, inside(outer, lip[k], lip[k + 1]));
                assertFalse(at + " lip ref " + k, inside(inner, lip[k], lip[k + 1]));
                assertFalse(at + " skin ref " + k, inside(outer, skin[k], skin[k + 1]));
            }
            assertFalse(at + " chin ref", inside(outer, chin[2], chin[3]));
            // Below the lower lip (upright v is up) and beside the corners, not above or below them.
            assertTrue(at, chin[3] < 1f - lm[2 * FaceRegions.LIP_BOTTOM + 1]);
            float mouthW = (float) Math.hypot((lm[2 * 291] - lm[2 * 61]) * w, (lm[2 * 291 + 1] - lm[2 * 61 + 1]) * h);
            float d = (float) Math.hypot((skin[0] - lm[2 * 61]) * w, (skin[1] - (1f - lm[2 * 61 + 1])) * h);
            assertEquals(at, BeautyRenderer.SKIN_REF_OUT * mouthW, d, 0.5f);
            // Forehead references: above each brow, outside it.
            float[] rb = upright(lm, new int[]{70, 63, 105, 66, 107, 55, 65, 52, 53, 46});
            float[] lb = upright(lm, new int[]{300, 293, 334, 296, 336, 285, 295, 282, 283, 276});
            assertFalse(at, inside(rb, brow[0], brow[1]));
            assertFalse(at, inside(lb, brow[2], brow[3]));
            assertTrue(at, distanceAlongUp(lm, brow[0], brow[1], 105) > 0f);
            assertTrue(at, distanceAlongUp(lm, brow[2], brow[3], 334) > 0f);
        }
    }

    @Test
    public void compositeGetsTheReferencesAndNoNewTextureUnits() {
        String fs = LipMemoryTest.withoutLipMemory(Shaders.COMPOSITE_FS);
        for (String u : new String[]{"uMkFace[MAX_BODY]", "uMkLip[MAX_BODY]", "uMkSkin[MAX_BODY]"}) {
            assertTrue(u, fs.contains("uniform vec4 " + u + ";"));
        }
        int samplers = 0;
        for (String s : fs.split("\n")) if (s.startsWith("uniform sampler2D ") || s.startsWith("uniform INPUT_SAMPLER ")) samplers++;
        // Seven without the frame memory (it takes unit 7 under LIP_MEM, eight in all).
        assertEquals(7, samplers);
    }

    /** Signed distance of an upright-uv point above landmark {@code i} along the face's up axis (px). */
    private static float distanceAlongUp(float[] lm, float x, float y, int i) {
        float upX = lm[2 * FaceRegions.FOREHEAD] - lm[2 * FaceRegions.CHIN];
        float upY = lm[2 * FaceRegions.CHIN + 1] - lm[2 * FaceRegions.FOREHEAD + 1];
        return (x - lm[2 * i]) * upX + (y - (1f - lm[2 * i + 1])) * upY;
    }

    private static float[] upright(float[] lm, int[] idx) {
        float[] out = new float[idx.length * 2];
        for (int i = 0; i < idx.length; i++) {
            out[2 * i] = lm[2 * idx[i]];
            out[2 * i + 1] = 1f - lm[2 * idx[i] + 1];
        }
        return out;
    }

    private static boolean inside(float[] poly, float px, float py) {
        boolean c = false;
        int n = poly.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float yi = poly[2 * i + 1], yj = poly[2 * j + 1];
            if ((yi > py) != (yj > py)) {
                float xi = poly[2 * i], xj = poly[2 * j];
                if (px < (xj - xi) * (py - yi) / (yj - yi) + xi) c = !c;
            }
        }
        return c;
    }
}
