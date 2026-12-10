package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Dim-room look: the skin references the composite vertex shader reads its per-frame light
 * statistics from ({@link BeautyRenderer#skinReferences}), and the shader's GLES2 budget.
 */
public class LowLightTest {

    @Test
    public void cheekReferencesSitOnTheCheeks() {
        int w = 720, h = 1280;
        Object[][] poses = {{0f, 0f, false}, {0.4f, 0f, false}, {-0.3f, 20f, true}, {0f, -35f, false}};
        for (Object[] pose : poses) {
            float[] lm = SyntheticFace.make((float) pose[0], (float) pose[1], 0.5f, 0.5f, 0.5f, w, h, (boolean) pose[2]);
            float[] lip = new float[4], skin = new float[4], chin = new float[4], brow = new float[4];
            BeautyRenderer.makeupReferences(lm, 0, lip, skin, chin, brow);
            float[] ref = new float[12];
            ref[10] = 7f;
            ref[11] = 9f;
            BeautyRenderer.skinReferences(lm, chin, brow, ref);
            String at = "pose " + pose[0] + "/" + pose[1] + "/" + pose[2];
            float[] oval = upright(lm, FaceRegions.FACE_OVAL);
            float[] re = upright(lm, FaceRegions.RIGHT_EYE), le = upright(lm, FaceRegions.LEFT_EYE);
            float[] lips = upright(lm, FaceRegions.LIPS_OUTER);
            for (int k = 0; k < 4; k += 2) {
                assertTrue(at + " cheek " + k, inside(oval, ref[k], ref[k + 1]));
                assertFalse(at + " cheek " + k, inside(re, ref[k], ref[k + 1]) || inside(le, ref[k], ref[k + 1]));
                assertFalse(at + " cheek " + k, inside(lips, ref[k], ref[k + 1]));
            }
            // Right cheek on the right eye's side, left on the left's (whatever the mirroring).
            float rx = lm[2 * FaceRegions.RIGHT_EYE_OUTER], lx = lm[2 * FaceRegions.LEFT_EYE_OUTER];
            assertTrue(at, Math.abs(ref[0] - rx) < Math.abs(ref[0] - lx));
            assertTrue(at, Math.abs(ref[2] - lx) < Math.abs(ref[2] - rx));
            // Forehead and chin are the makeup references; the last two floats are the caller's.
            for (int k = 0; k < 4; k++) assertEquals(brow[k], ref[4 + k], 0f);
            assertEquals(chin[2], ref[8], 0f);
            assertEquals(chin[3], ref[9], 0f);
            assertEquals(7f, ref[10], 0f);
            assertEquals(9f, ref[11], 0f);
        }
    }

    @Test
    public void vertexShaderStatisticsStayWithinGles2() {
        String vs = Shaders.COMPOSITE_VS;
        // The texture read is optional: devices without vertex texture units compile without it.
        assertTrue(vs.contains("#ifndef NO_VTF"));
        int a = vs.indexOf("#ifndef NO_VTF"), b = vs.indexOf("#endif", a);
        assertTrue(vs.substring(a, b).contains("uniform sampler2D uMean;"));
        // One vertex sampler; with LIP_MEM a second, the frame memory, on the unit the fragment
        // shader already uses for it.
        assertEquals(1, count(LipMemoryTest.withoutLipMemory(vs), "uniform sampler2D "));
        assertEquals(2, count(vs, "uniform sampler2D "));
        // 2 x MAX_OPS warp vectors + 4 placement uniforms + uRef[3] + uLow inside 128 vertex vectors.
        assertTrue(2 * Shaders.MAX_OPS + 4 + 3 + 1 <= 128);
        assertTrue(vs.contains("uniform vec4 uRef[3];"));
        // Both stages agree on the varying.
        assertTrue(vs.contains("varying vec4 vLow;"));
        assertTrue(Shaders.COMPOSITE_FS.contains("varying vec4 vLow;"));
        // The fragment shader must not declare the vertex-only uniforms (precision would clash).
        assertFalse(Shaders.COMPOSITE_FS.contains("uniform vec4 uLow;"));
        assertFalse(Shaders.COMPOSITE_FS.contains("uniform vec4 uRef"));
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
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
