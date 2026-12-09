package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** Brow fill, brow lift and blemish removal: params, looks, catalog and the brow mask. */
public class BrowsAndBlemishTest {

    private static BeautyParams sample() {
        BeautyParams p = BeautyParams.none();
        p.brows = 0.8f;
        p.browColor = 0xFF2B201C;
        p.browLift = -0.6f;
        p.blemish = 0.7f;
        return p;
    }

    @Test
    public void newFieldsAreCopied() {
        BeautyParams c = sample().copy();
        assertEquals(0.8f, c.brows, 0f);
        assertEquals(0xFF2B201C, c.browColor);
        assertEquals(-0.6f, c.browLift, 0f);
        assertEquals(0.7f, c.blemish, 0f);
        BeautyParams d = new BeautyParams().set(sample());
        assertEquals(0.8f, d.brows, 0f);
        assertEquals(0xFF2B201C, d.browColor);
    }

    @Test
    public void defaultsAreOffWithADarkBrownBrowColour() {
        BeautyParams p = new BeautyParams();
        assertEquals(0f, p.brows, 0f);
        assertEquals(0f, p.browLift, 0f);
        assertEquals(0f, p.blemish, 0f);
        assertEquals(0xFF3E2C23, p.browColor);
        assertTrue(Arrays.stream(boxed(BeautyCatalog.BROW_COLORS)).anyMatch(c -> c == p.browColor));
        assertFalse(p.hasBrows());
        p.brows = 0.1f;
        assertTrue(p.hasBrows());
    }

    @Test
    public void newFieldsLerp() {
        BeautyParams a = BeautyParams.none();
        a.browColor = 0xFF000000;
        BeautyParams b = sample();
        b.browColor = 0xFF646464;
        BeautyParams m = BeautyParams.lerp(a, b, 0.5f);
        assertEquals(0.4f, m.brows, 1e-6f);
        assertEquals(-0.3f, m.browLift, 1e-6f);
        assertEquals(0.35f, m.blemish, 1e-6f);
        assertEquals(0xFF323232, m.browColor);
    }

    @Test
    public void withIntensityScalesStrengthsAndKeepsTheColour() {
        BeautyParams h = sample().withIntensity(0.5f);
        assertEquals(0.4f, h.brows, 1e-6f);
        assertEquals(-0.3f, h.browLift, 1e-6f);
        assertEquals(0.35f, h.blemish, 1e-6f);
        assertEquals(0xFF2B201C, h.browColor);
        BeautyParams z = sample().withIntensity(0f);
        assertEquals(0f, z.brows, 0f);
        assertEquals(0f, z.browLift, 0f);
        assertEquals(0f, z.blemish, 0f);
    }

    @Test
    public void clearGroupsCoverTheNewFields() {
        BeautyParams p = sample();
        p.clearMakeup();
        assertEquals(0f, p.brows, 0f);
        assertEquals("colour kept", 0xFF2B201C, p.browColor);
        assertEquals("not makeup", -0.6f, p.browLift, 0f);
        assertEquals("not makeup", 0.7f, p.blemish, 0f);

        p = sample().clearReshape();
        assertEquals(0f, p.browLift, 0f);
        assertEquals(0.8f, p.brows, 0f);

        p = sample().clearSkin();
        assertEquals(0f, p.blemish, 0f);
        assertEquals(0.8f, p.brows, 0f);

        p = sample();
        MakeupLook.clear(p);
        assertEquals(0f, p.brows, 0f);
    }

    @Test
    public void everyMakeupLookSetsFittingBrows() {
        List<Integer> palette = Arrays.asList(boxed(BeautyCatalog.BROW_COLORS));
        for (MakeupLook look : MakeupLook.values()) {
            BeautyParams p = look.apply(BeautyParams.none(), 1f);
            assertTrue(look + " fills the brows", p.brows > 0f && p.brows <= 1f);
            assertTrue(look + " brow colour from the palette", palette.contains(p.browColor));
            assertEquals(look.browColor(), p.browColor);
            BeautyParams half = look.apply(BeautyParams.none(), 0.5f);
            assertEquals(p.brows * 0.5f, half.brows, 1e-6f);
            if (look.forMen) {
                assertTrue(look + ": brows are the main thing a men's look does", p.brows > p.lipstick);
                assertTrue(look + ": brows stronger than any other makeup", p.brows > Math.max(p.blush,
                        Math.max(p.eyeshadow, Math.max(p.eyeliner, p.eyelashes))));
            }
        }
        float nude = MakeupLook.NUDE.apply(BeautyParams.none(), 1f).brows;
        assertTrue(nude < MakeupLook.BRIDAL.apply(BeautyParams.none(), 1f).brows);
        assertTrue(nude < MakeupLook.SMOKY.apply(BeautyParams.none(), 1f).brows);
        for (MakeupLook look : MakeupLook.values()) {
            assertTrue(look + " no subtler than nude", look.apply(BeautyParams.none(), 1f).brows >= nude);
        }
    }

    @Test
    public void heroLooksHaveBrows() {
        for (HeroFilter h : HeroFilter.values()) {
            assertTrue(h + " brows", h.params().brows > 0f);
            assertEquals(h + " scales", h.params().brows * 0.5f, h.params(0.5f).brows, 1e-5f);
        }
        assertTrue(HeroFilter.BRIDAL.params().brows > HeroFilter.EVERYDAY.params().brows);
    }

    @Test
    public void fullPanelItems() {
        BeautyCatalog.Item brows = BeautyCatalog.find("brows");
        assertNotNull(brows);
        assertEquals(BeautyCatalog.Category.MAKEUP, brows.category);
        assertEquals("Brows", brows.label);
        assertTrue(Arrays.equals(BeautyCatalog.BROW_COLORS, brows.colors));
        BeautyParams p = BeautyParams.none();
        brows.set(p, 0.7f);
        brows.setColor(p, BeautyCatalog.BROW_COLORS[3]);
        assertEquals(0.7f, p.brows, 0f);
        assertEquals(BeautyCatalog.BROW_COLORS[3], p.browColor);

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

        BeautyCatalog.Item brows = BeautyCatalog.find("live_brows");
        assertNotNull(brows);
        assertEquals(BeautyCatalog.Category.LIVE_SKIN, brows.category);
        assertEquals(0.5f, brows.defaultValue, 0f);
        brows.set(p, 1f);
        assertTrue("capped", p.brows > 0.5f && p.brows < 1f);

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
    public void browMaskFollowsTheBrowLandmarks() {
        // Middle of the right brow (between upper 105 and lower 52): solid.
        float mu = (u(105) + u(52)) * 0.5f, mv = (v(105) + v(52)) * 0.5f;
        assertTrue(BrowTexture.densityAt(mu, mv) > 0.6f);
        // Mirror image on the left brow.
        float lu = (u(334) + u(282)) * 0.5f, lv = (v(334) + v(282)) * 0.5f;
        assertEquals(BrowTexture.densityAt(mu, mv), BrowTexture.densityAt(lu, lv), 0.05f);
        // Nothing on the eye, the forehead centre, the nose bridge or the cheek.
        for (int lm : new int[]{159, 386, 151, 168, 50, 10}) {
            assertEquals("landmark " + lm, 0f, BrowTexture.densityAt(u(lm), v(lm)), 1e-3f);
        }
        // Denser toward the lower edge than toward the top.
        float low = BrowTexture.densityAt(u(52) + (u(105) - u(52)) * 0.2f, v(52) + (v(105) - v(52)) * 0.2f);
        float top = BrowTexture.densityAt(u(52) + (u(105) - u(52)) * 0.8f, v(52) + (v(105) - v(52)) * 0.8f);
        assertTrue("lower " + low + " > top " + top, low > top);
        // Soft head near the nose: lighter than the body.
        float head = BrowTexture.densityAt((u(107) + u(55)) * 0.5f, (v(107) + v(55)) * 0.5f);
        assertTrue("head " + head + " < body", head < BrowTexture.densityAt(mu, mv) * 0.8f);
        // Thickened slightly: just outside the lower landmark row is still painted.
        assertTrue(BrowTexture.densityAt(u(52), v(52) + 0.002f) > 0.2f);
    }

    @Test
    public void browTextureBytesAreTheDensity() {
        float[] d = BrowTexture.density(64);
        float max = 0f;
        for (float x : d) max = Math.max(max, x);
        assertTrue(max > 0.8f && max <= 1f);
    }

    @Test
    public void compositeStaysWithinGles2Limits() {
        // 8 texture units are all GLES2 guarantees (the lip memory's ninth only with LIP_MEM).
        String fs = LipMemoryTest.withoutLipMemory(Shaders.COMPOSITE_FS);
        int samplers = count(fs, "uniform sampler2D ") + count(fs, "uniform INPUT_SAMPLER ");
        assertTrue("samplers " + samplers, samplers <= 8);
        assertTrue(fs.contains("uniform sampler2D uBrows;"));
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

    private static float u(int lm) {
        return FaceMesh.UV[2 * lm];
    }

    private static float v(int lm) {
        return FaceMesh.UV[2 * lm + 1];
    }

    private static Integer[] boxed(int[] a) {
        Integer[] b = new Integer[a.length];
        for (int i = 0; i < a.length; i++) b[i] = a[i];
        return b;
    }
}
