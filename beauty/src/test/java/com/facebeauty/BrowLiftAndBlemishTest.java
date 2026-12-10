package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * Brow lift and blemish removal: params, catalog; no brow powder or brow band in the skin mask,
 * and the brow-hair zone the composite keeps hairs in.
 */
public class BrowLiftAndBlemishTest {

    private static BeautyParams sample() {
        BeautyParams p = BeautyParams.none();
        p.browLift = -0.6f;
        p.blemish = 0.7f;
        return p;
    }

    @Test
    public void fieldsAreCopiedLerpedAndScaled() {
        BeautyParams c = sample().copy();
        assertEquals(-0.6f, c.browLift, 0f);
        assertEquals(0.7f, c.blemish, 0f);
        BeautyParams d = new BeautyParams().set(sample());
        assertEquals(-0.6f, d.browLift, 0f);
        BeautyParams m = BeautyParams.lerp(BeautyParams.none(), sample(), 0.5f);
        assertEquals(-0.3f, m.browLift, 1e-6f);
        assertEquals(0.35f, m.blemish, 1e-6f);
        BeautyParams h = sample().withIntensity(0.5f);
        assertEquals(-0.3f, h.browLift, 1e-6f);
        assertEquals(0.35f, h.blemish, 1e-6f);
        BeautyParams z = sample().withIntensity(0f);
        assertEquals(0f, z.browLift, 0f);
        assertEquals(0f, z.blemish, 0f);
    }

    @Test
    public void defaultsAreOff() {
        BeautyParams p = new BeautyParams();
        assertEquals(0f, p.browLift, 0f);
        assertEquals(0f, p.blemish, 0f);
    }

    @Test
    public void clearGroups() {
        BeautyParams p = sample();
        p.clearMakeup();
        assertEquals("not makeup", -0.6f, p.browLift, 0f);
        assertEquals("not makeup", 0.7f, p.blemish, 0f);
        p = sample().clearReshape();
        assertEquals(0f, p.browLift, 0f);
        p = sample().clearSkin();
        assertEquals(0f, p.blemish, 0f);
    }

    /** 478 landmarks at the frame centre, with one brow placed (normalised, y down). */
    private static float[] faceWithRightBrow() {
        float[] lm = new float[478 * 2];
        java.util.Arrays.fill(lm, 0.5f);
        int[] up = FaceRegions.RIGHT_BROW_UPPER, lo = FaceRegions.RIGHT_BROW_LOWER;
        // Outer end at x 0.30, inner at 0.42; arched (middle 0.01 higher); 0.02 thick.
        for (int i = 0; i < up.length; i++) {
            float x = 0.30f + 0.03f * i;
            float arch = 0.01f * (1f - Math.abs(i - 2) / 2f);
            lm[2 * up[i]] = x;
            lm[2 * up[i] + 1] = 0.40f - arch;
            lm[2 * lo[i]] = x;
            lm[2 * lo[i] + 1] = 0.42f - arch;
        }
        return lm;
    }

    private static float distToSegment(float x, float y, float[] s) {
        float ax = s[2] - s[0], ay = s[3] - s[1];
        float t = Math.max(0f, Math.min(1f, ((x - s[0]) * ax + (y - s[1]) * ay) / (ax * ax + ay * ay)));
        return (float) Math.hypot(x - s[0] - ax * t, y - s[1] - ay * t);
    }

    @Test
    public void browZoneCoversTheBrowAndStopsShortOfTheEye() {
        int w = 1000, h = 1000;
        float[] lm = faceWithRightBrow();
        float[] seg = new float[4];
        float r = BeautyRenderer.browZone(lm, FaceRegions.RIGHT_BROW_UPPER, FaceRegions.RIGHT_BROW_LOWER, w, h, seg, 0);
        // Pixel space, v up: the brow's ends, raised half way toward its arch.
        assertEquals(300f, seg[0], 0.5f);
        assertEquals(420f, seg[2], 0.5f);
        assertEquals(1000f - 410f + 5f, seg[1], 0.5f);
        // Every brow landmark is in the full-strength core (half the radius).
        for (int i : FaceRegions.RIGHT_BROW_UPPER) {
            assertTrue(distToSegment(lm[2 * i] * w, (1f - lm[2 * i + 1]) * h, seg) < 0.5f * r);
        }
        for (int i : FaceRegions.RIGHT_BROW_LOWER) {
            assertTrue(distToSegment(lm[2 * i] * w, (1f - lm[2 * i + 1]) * h, seg) < 0.5f * r);
        }
        // An eye a brow length below is outside the zone.
        assertTrue(distToSegment(360f, 1000f - 530f, seg) > r);
    }

    @Test
    public void compositeKeepsOnlyBrowHairs() {
        String fs = Shaders.COMPOSITE_FS;
        assertTrue(fs.contains("uniform vec4 uBrow[MAX_BODY * 2];"));
        // Hair = darker than the forehead above the brow; it is kept from smoothing, the whitening
        // lift's skin curve and pink, glow, rosy, tint and tan.
        assertTrue(fs.contains("smoothstep(0.1, 0.25, (lr - ls) / max(lr, 0.04))"));
        assertTrue(fs.contains("* uSmoothMix * (1.0 - hair);"));
        assertTrue(fs.contains("feat = max(hair, "));
        assertTrue(fs.contains("float th = tone * (1.0 - hair);"));
        assertTrue(fs.contains("float gw = th * uGlow;"));
        assertTrue(fs.contains("float tt = th;"));
    }

    @Test
    public void noBrowPowderAnywhere() {
        // No panel item, in the full panel or the live one.
        assertNull(BeautyCatalog.find("brows"));
        assertNull(BeautyCatalog.find("live_brows"));
        // No field (so nothing saved; fromJson ignores the keys in an old preset).
        for (java.lang.reflect.Field f : BeautyParams.class.getFields()) {
            assertFalse(f.getName(), f.getName().equals("brows") || f.getName().equals("browColor"));
        }
        // No pass, map or colour in the composite.
        String fs = Shaders.COMPOSITE_FS;
        assertFalse(fs.contains("uBrows"));
        assertFalse(fs.contains("uBrow;"));
        assertFalse(fs.contains("uMkBrow"));
    }

    @Test
    public void fullPanelItems() {
        BeautyParams p = BeautyParams.none();
        BeautyCatalog.Item lift = BeautyCatalog.find("brow_lift");
        assertNotNull(lift);
        assertEquals(BeautyCatalog.Category.RESHAPE, lift.category);
        assertEquals("Brow lift", lift.label);
        assertTrue(lift.bipolar);
        lift.set(p, -2f);
        assertEquals(-1f, p.browLift, 0f);

        BeautyCatalog.Item blemish = BeautyCatalog.find("blemish");
        assertNotNull(blemish);
        assertEquals(BeautyCatalog.Category.SKIN, blemish.category);
        assertEquals("Blemish", blemish.label);
        assertFalse(blemish.bipolar);
    }

    @Test
    public void livePanelItemsAreCappedAndPlaced() {
        List<BeautyCatalog.Item> skin = BeautyCatalog.items(BeautyCatalog.Category.LIVE_SKIN);
        int smooth = indexOf(skin, "live_smooth");
        assertEquals("Acne right after Fine smooth", smooth + 1, indexOf(skin, "live_blemish"));
        BeautyCatalog.Item acne = skin.get(smooth + 1);
        assertEquals("Acne", acne.label);
        assertEquals(0.6f, acne.defaultValue, 0f);
        BeautyParams p = BeautyParams.none();
        acne.set(p, 1f);
        assertEquals(0.9f, p.blemish, 1e-6f);
        assertEquals(1f, acne.get(p), 1e-6f);

        BeautyCatalog.Item lift = BeautyCatalog.find("live_brow_lift");
        assertNotNull(lift);
        assertEquals(BeautyCatalog.Category.LIVE_RESHAPE, lift.category);
        assertTrue(lift.bipolar);
        lift.set(p, 1f);
        assertEquals(0.5f, p.browLift, 1e-6f);
        lift.set(p, -1f);
        assertEquals(-0.5f, p.browLift, 1e-6f);
        assertEquals(-1f, lift.get(p), 1e-6f);
    }

    @Test
    public void compositeStaysWithinGles2Limits() {
        // 8 texture units are all GLES2 guarantees, the frame memory's included.
        String fs = Shaders.COMPOSITE_FS;
        int samplers = count(fs, "uniform sampler2D ") + count(fs, "uniform INPUT_SAMPLER ");
        assertTrue("samplers " + samplers, samplers <= 8);
        assertTrue(fs.contains("uniform float uBlemish;"));
        // Room for brow lift (4 ops) on top of the other 20 per face, inside 128 vertex vectors.
        assertTrue(Shaders.MAX_OPS >= 2 * 24);
        assertTrue(2 * Shaders.MAX_OPS + 4 <= 128);
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
    }

    private static int indexOf(List<BeautyCatalog.Item> items, String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(id)) return i;
        return -1;
    }
}
