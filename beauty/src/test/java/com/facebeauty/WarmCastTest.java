package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Warm-light white balance in COMPOSITE_VS: when it fires and how far it goes. {@link #cast} mirrors
 * the shader's estimate (the test below checks the shader still has the same lines). The (scene,
 * skin) warmth pairs are log(red / blue) of the low-res mean, measured on the test clips.
 */
public class WarmCastTest {

    /** {t, ts}: the cast taken out of the frame (log red/blue) and the amount skin takes. */
    private static float[] cast(float ws, float wk) {
        return cast(ws, wk, Shaders.WARMTH_LO);
    }

    /** As above, with the natural skin warmth wn the light memory learnt (WARMTH_LO: none yet). */
    private static float[] cast(float ws, float wk, float wn) {
        float fl0 = wn > Shaders.WARMTH_LO + 0.01f
                ? Math.max(Shaders.CAST_FLOOR_MIN, Math.min(wn, Shaders.CAST_FLOOR)) : Shaders.CAST_FLOOR;
        float sw = ws + Math.min(wk, ws + Shaders.CAST_D);
        float t = Shaders.CAST_K * (sw - Shaders.CAST_S0) * smoothstep(Shaders.CAST_T0, Shaders.CAST_T1, sw);
        t = Math.min(t, Shaders.CAST_MAX);
        float ts = Math.min(Shaders.CAST_SKIN * t, Math.max(wk - fl0, 0f));
        return new float[] {t, ts};
    }

    private static float smoothstep(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }

    @Test
    public void neutralLightIsLeftAlone() {
        float[][] neutral = {
            {0.20f, 0.81f}, // brown man, olive skin, daylight
            {0.51f, 0.51f}, // dark skin in a warm-toned room, the warmest neutral-lit frame
            {0.39f, 0.42f}, // light skin, bedroom lamp
            {0.38f, 0.52f}, // dark skin, dim real room
            {0.34f, 0.49f}, // two faces, indoor
            {0.01f, 0.13f}, // ring light
            {0.06f, 0.38f}, // outdoor dusk
            {0.20f, 1.40f}, // very warm (golden, yellow-toned) skin in a neutral room
        };
        for (float[] n : neutral) {
            float[] c = cast(n[0], n[1]);
            assertEquals(n[0] + "/" + n[1], 0f, c[0], 0f);
            assertEquals(n[0] + "/" + n[1], 0f, c[1], 0f);
        }
        // A warm-coloured room (orange walls) around neutral-lit, light skin: the skin is not cooled.
        assertEquals(0f, cast(0.90f, 0.20f)[1], 0f);
    }

    @Test
    public void warmLightIsCorrected() {
        // Yellow bulb, dim (studyvlog): about the 0.37 the skin's warmth rose by.
        float[] dim = cast(0.65f, 0.82f);
        assertTrue(dim[0] > 0.3f && dim[0] < 0.45f);
        // Dark warm room: more.
        float[] dark = cast(1.14f, 1.13f);
        assertTrue(dark[0] > 0.7f);
        // Sodium street light: capped.
        assertEquals(Shaders.CAST_MAX, cast(1.17f, 1.38f)[0], 0f);
        // Stronger on skin than on the room.
        assertTrue(dim[1] > dim[0]);
    }

    @Test
    public void skinIsNeverCooledPastNaturalSkin() {
        for (float ws = 0f; ws <= 2f; ws += 0.05f) {
            float prev = -1f;
            for (float wk = 0f; wk <= 2.5f; wk += 0.05f) {
                float[] c = cast(ws, wk);
                assertTrue(c[0] >= 0f && c[0] <= Shaders.CAST_MAX);
                assertTrue(c[1] >= 0f && c[1] <= Shaders.CAST_SKIN * c[0] + 1e-6f);
                // What is left of the skin's warmth stays at least that of natural skin.
                if (c[1] > 0f) assertTrue(wk - c[1] >= Shaders.CAST_FLOOR - 1e-5f);
                // Warmer never gets less correction.
                assertTrue(c[0] >= prev - 1e-6f);
                prev = c[0];
            }
        }
    }

    @Test
    public void lightSkinSeenInNeutralLightLosesTheWholeCast() {
        // bd_woman: 0.39 in good light; the same frames in a dark warm room read 1.21 (scene 2.04).
        float before = 1.21f - cast(2.04f, 1.21f)[1];
        float after = 1.21f - cast(2.04f, 1.21f, 0.39f)[1];
        assertEquals(Shaders.CAST_FLOOR, before, 1e-5f);
        assertEquals(0.39f, after, 1e-5f);
        // Dim warm (0.83 under the bulb): all the way back too.
        assertEquals(0.39f, 0.83f - cast(1.25f, 0.83f, 0.39f)[1], 1e-5f);
        // The memory only ever lowers the floor: brown skin's own 0.6 keeps the usual one...
        assertEquals(cast(1.42f, 1.36f)[1], cast(1.42f, 1.36f, 0.6f)[1], 0f);
        // ...and a face learnt under a cool screen is not taken below CAST_FLOOR_MIN.
        assertEquals(Shaders.CAST_FLOOR_MIN, 1.0f - cast(2.04f, 1.0f, -0.2f)[1], 1e-5f);
        // No cast, no change, whatever was learnt.
        assertEquals(0f, cast(0.22f, 0.25f, 0.25f)[1], 0f);
        assertTrue(Shaders.CAST_FLOOR_MIN < Shaders.CAST_FLOOR);
    }

    @Test
    public void naturalWarmthIsLearntOnlyInNeutralLight() {
        String m = Shaders.LIP_MEMORY_FS;
        // From the settled light texel; not under a cast, a cool screen, or on a dark face.
        assertTrue(m.contains("float learn = smoothstep(" + Shaders.CAST_T0 + ", " + (Shaders.CAST_T0 - 0.3f) + ", sw)"));
        assertTrue(m.contains("* smoothstep(-0.1, 0.05, ws) * smoothstep(0.25, 0.35, fl)"));
        // Forgotten after NATURAL_FORGET_S without a face (the next face may be someone else),
        // and on a fresh start.
        assertTrue(m.contains("gone = min(1.0, gone + uForget);"));
        assertTrue(m.contains("uniform float uForget;"));
        assertTrue(Shaders.COMPOSITE_VS.contains(
                "float fl0 = wn > " + (Shaders.WARMTH_LO + 0.01f) + " ? clamp(wn, CAST_FLOOR_MIN, CAST_FLOOR) : CAST_FLOOR;"));
    }

    @Test
    public void shaderMatchesTheMirrorAndStaysWithinGles2() {
        String vs = Shaders.COMPOSITE_VS;
        String fs = Shaders.COMPOSITE_FS;
        assertTrue(vs.contains("float sw = ws + min(wk, ws + CAST_D);"));
        assertTrue(vs.contains("float t = CAST_K * (sw - CAST_S0) * smoothstep(CAST_T0, CAST_T1, sw);"));
        assertTrue(vs.contains("t = min(t, CAST_MAX) * uLow.y;"));
        // Settled warmths from the light memory, not this frame's; on with or without a face.
        assertTrue(vs.contains("if (uLow.y > 0.0) warmCast();"));
        assertTrue(vs.contains("float ws = decWarmth(lm.rg);"));
        assertTrue(vs.contains("float ts = min(CAST_SKIN * t, max(wk - fl0, 0.0));"));
        assertTrue(vs.contains("#define CAST_FLOOR_MIN " + Shaders.CAST_FLOOR_MIN + "\n"));
        assertTrue(vs.contains("#define CAST_FLOOR " + Shaders.CAST_FLOOR + "\n"));
        assertTrue(fs.contains("#define CAST_FRAME " + Shaders.CAST_FRAME + "\n"));
        // Both stages agree on the varying; without vertex textures (NO_VTF) it stays "no cast",
        // which the fragment shader skips.
        assertTrue(vs.contains("varying vec4 vCast;"));
        assertTrue(fs.contains("varying vec4 vCast;"));
        int main = vs.indexOf("void main()");
        int none = vs.indexOf("vCast = vec4(1.0);", main);
        assertTrue(none > main && none < vs.indexOf("#ifndef NO_VTF", main));
        assertTrue(fs.contains("if (vCast.b > 1.0001) {"));
        // No new sampler or uniform: the scene grid and skin refs are the dim-room ones; with
        // LIP_MEM the settled warmth comes from the frame memory (the fragment shader's unit).
        String plain = LipMemoryTest.withoutLipMemory(vs);
        assertEquals(1, count(plain, "uniform sampler2D "));
        assertEquals(9, count(plain, "uniform "));
        assertEquals(10, count(vs, "uniform "));
        assertFalse(fs.contains("uniform vec4 uLow;"));
    }

    @Test
    public void onWithTheBeautyLookOnly() {
        BeautyParams p = BeautyParams.none();
        assertEquals(0f, BeautyRenderer.skinLook(p, new float[BeautyRenderer.LOOK_SIZE])[BeautyRenderer.LOOK_CAST], 0f);
        p.smoothing = 0.1f;
        assertEquals(0.4f, BeautyRenderer.skinLook(p, new float[BeautyRenderer.LOOK_SIZE])[BeautyRenderer.LOOK_CAST], 1e-6f);
        float[] l = BeautyRenderer.skinLook(BeautyCatalog.liveDefaults(), new float[BeautyRenderer.LOOK_SIZE]);
        assertEquals(1f, l[BeautyRenderer.LOOK_CAST], 0f);
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
    }
}
