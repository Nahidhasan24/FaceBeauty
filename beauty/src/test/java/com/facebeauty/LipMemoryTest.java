package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Lip memory: occluders over the mouth (a hand, a brush) must not take lip colour. */
public class LipMemoryTest {

    /** The composite shader as compiled without the frame memory (a GPU short of texture units). */
    static String withoutLipMemory(String fs) {
        return fs.replaceAll("(?s)#ifdef LIP_MEM\\n.*?#endif\\n", "");
    }

    private static int samplers(String fs) {
        int n = 0;
        for (String s : fs.split("\n")) {
            if (s.startsWith("uniform sampler2D ") || s.startsWith("uniform INPUT_SAMPLER ")) n++;
        }
        return n;
    }

    @Test
    public void memoryFitsTheEightUnitsGles2Guarantees() {
        // The brow powder map is gone, so the frame memory takes unit 7: eight in all, on any GPU.
        String fs = Shaders.COMPOSITE_FS;
        assertEquals(8, samplers(fs));
        String plain = withoutLipMemory(fs);
        assertEquals(7, samplers(plain));
        assertFalse(plain.contains("uLipMem"));
        assertFalse(plain.contains("LIP_MEM_RANGE"));
        // Every #ifdef LIP_MEM block is closed before the next one starts (no nesting to confuse it).
        assertEquals(count(fs, "#ifdef LIP_MEM\n"), 2);
    }

    @Test
    public void memoryShaderReadsTheSameReferences() {
        String m = Shaders.LIP_MEMORY_FS;
        assertEquals(2, samplers(m));
        for (String u : new String[]{"uMkFace[MAX_BODY]", "uMkLip[MAX_BODY]", "uMkSkin[MAX_BODY]", "uState[MAX_BODY]"}) {
            assertTrue(u, m.contains("uniform vec4 " + u + ";"));
        }
        // Range shared with the composite's decode (Java constant spliced into both).
        assertTrue(m.contains("#define RANGE " + Shaders.LIP_MEM_RANGE + "\n"));
        assertTrue(Shaders.COMPOSITE_FS.contains("(2.0 * LIP_MEM_RANGE)"));
    }

    @Test
    public void lightTexelIsTheLastOne() {
        // The memory is MAX_BODY + 2 texels wide: lips per face, the light, the natural skin warmth.
        assertTrue(Shaders.LIP_MEMORY_FS.contains("float fi = floor(vUv.x * float(MAX_BODY + 2));"));
        assertTrue(Shaders.LIP_MEMORY_FS.contains("if (fi > float(MAX_BODY) + 0.5) {"));
        assertTrue(Shaders.LIP_MEMORY_FS.contains("if (fi >= float(MAX_BODY)) {"));
        assertTrue(Shaders.LIP_MEMORY_FS.indexOf("if (fi > float(MAX_BODY) + 0.5) {")
                < Shaders.LIP_MEMORY_FS.indexOf("if (fi >= float(MAX_BODY)) {"));
        assertTrue(Shaders.COMPOSITE_VS.contains("texture2D(uLipMem, vec2((float(MAX_BODY) + 0.5) / float(MAX_BODY + 2), 0.5))"));
        assertTrue(Shaders.COMPOSITE_VS.contains("texture2D(uLipMem, vec2((float(MAX_BODY) + 1.5) / float(MAX_BODY + 2), 0.5))"));
        assertTrue(Shaders.LIP_MEMORY_FS.contains("texture2D(uPrev, vec2((float(MAX_BODY) + 0.5) / float(MAX_BODY + 2), 0.5))"));
        assertTrue(Shaders.COMPOSITE_FS.contains("texture2D(uLipMem, vec2((fi + 0.5) / float(MAX_BODY + 2), 0.5))"));
        // Both read the warmth through the same shared code, with the same skin refs.
        assertTrue(Shaders.LIP_MEMORY_FS.contains("vec3 skinStats(out float fl) {"));
        assertTrue(Shaders.COMPOSITE_VS.contains("vec3 skinStats(out float fl) {"));
        assertTrue(Shaders.LIP_MEMORY_FS.contains("uniform vec4 uRef[3];"));
        for (String sh : new String[]{Shaders.LIP_MEMORY_FS, Shaders.COMPOSITE_VS, Shaders.COMPOSITE_FS}) {
            assertFalse(sh.contains("null"));
        }
    }

    @Test
    public void lightSettlesLikeACameraIndependentOfFrameRate() {
        assertEquals(0f, BeautyRenderer.lightRate(0f, Shaders.LIGHT_TAU_S), 0f);
        // After one time constant ~63 % of a step, whether at 30 or 15 fps.
        int n30 = Math.round(Shaders.LIGHT_TAU_S * 30f), n15 = Math.round(Shaders.LIGHT_TAU_S * 15f);
        float a = 1f, b = 1f;
        for (int i = 0; i < n30; i++) a *= 1f - BeautyRenderer.lightRate(1f / 30f, Shaders.LIGHT_TAU_S);
        for (int i = 0; i < n15; i++) b *= 1f - BeautyRenderer.lightRate(1f / 15f, Shaders.LIGHT_TAU_S);
        assertEquals(1f - (float) Math.exp(-1.0), 1f - a, 0.01f);
        assertEquals(1f - a, 1f - b, 0.03f);
    }

    /** encWarmth / decWarmth through an RGBA8 texel, as on the GPU. */
    private static float storeAndLoad(float w) {
        float v = Math.max(0f, Math.min(1f, (w - Shaders.WARMTH_LO) / Shaders.WARMTH_SPAN)) * 255f;
        float hi = (float) Math.floor(v);
        float eHi = Math.round(hi) / 255f, eLo = Math.round((v - hi) * 255f) / 255f;
        return ((float) Math.floor(eHi * 255f + 0.5f) + eLo) / 255f * Shaders.WARMTH_SPAN + Shaders.WARMTH_LO;
    }

    @Test
    public void settlingDoesNotStallOnRounding() {
        // A slow drift (0.05 of warmth) must still be followed at 30 fps: with one 8-bit channel the
        // per-frame step (~0.003) would round away and the white balance would freeze.
        float w = storeAndLoad(0.60f), target = 0.65f, k = BeautyRenderer.lightRate(1f / 30f, Shaders.LIGHT_TAU_S);
        for (int i = 0; i < 6 * 30 * Shaders.LIGHT_TAU_S; i++) w = storeAndLoad(w + (target - w) * k);
        assertEquals(target, w, 0.005f);
        assertEquals(0.4321f, storeAndLoad(0.4321f), 1e-3f);
    }

    private static int count(String s, String sub) {
        int n = 0;
        for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + 1)) n++;
        return n;
    }
}
