package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The live filter set, tone curves, and the live panel's catalog entries. */
public class ColorFiltersTest {

    private static final int[] INPUTS = {0xE0AC8E, 0x201814, 0x9CC6E8, 0xD0453E, 0xFFFFFF, 0x000000, 0x808080};

    /** Outputs of the fitting model (Python) for INPUTS; the Java curves must reproduce them. */
    private static final Object[][] EXPECTED = {
            {"filter_pink6", new int[]{0xDAB7AB, 0x372E37, 0xABCCF5, 0xDB5356, 0xE5EEFC, 0x141423, 0x9997A8}},
            {"filter_cold4", new int[]{0xF0CCBD, 0x41261C, 0xDBDBEC, 0xE76657, 0xFFFFFF, 0x1D0700, 0xB9A09E}},
            {"filter_pers1", new int[]{0xCAB1D7, 0x19173A, 0x94C9FD, 0xAC4C7E, 0xEDFFFF, 0x000020, 0x737FC2}},
            {"filter_fade3", new int[]{0x9B8F84, 0x120E0C, 0xA0948A, 0x554941, 0xE7E0D5, 0x000000, 0x65584F}},
            {"filter_nature1", new int[]{0xF0B593, 0x1F1612, 0xA4D3F4, 0xE0463E, 0xFFFFFF, 0x000000, 0x888686}},
    };

    @Test
    public void javaCurvesMatchTheFittedModel() {
        for (Object[] row : EXPECTED) {
            ColorFilters.Filter f = ColorFilters.find((String) row[0]);
            assertNotNull((String) row[0], f);
            ColorGrade g = f.grade();
            int[] want = (int[]) row[1];
            for (int i = 0; i < INPUTS.length; i++) {
                int got = g.applyTo(0xFF000000 | INPUTS[i]);
                for (int shift = 0; shift <= 16; shift += 8) {
                    int a = got >> shift & 0xFF, b = want[i] >> shift & 0xFF;
                    assertTrue(row[0] + " input #" + i + ": " + Integer.toHexString(got) + " vs "
                            + Integer.toHexString(want[i]), Math.abs(a - b) <= 1);
                }
            }
        }
    }

    @Test
    public void sixtyThreeFiltersInPanelOrder() {
        List<ColorFilters.Filter> all = ColorFilters.all();
        assertEquals(63, all.size());
        int[] perFamily = {8, 8, 8, 7, 7, 7, 2, 8, 4, 4};
        ColorFilters.Family[] families = ColorFilters.Family.values();
        for (int i = 0; i < families.length; i++) {
            assertEquals(families[i].label, perFamily[i], ColorFilters.family(families[i]).size());
        }
        assertEquals("Nature 1", all.get(0).label);
        assertEquals("Fade 4", all.get(62).label);
        // Families are contiguous and in enum order.
        for (int i = 1; i < all.size(); i++) {
            assertTrue(all.get(i).family.ordinal() >= all.get(i - 1).family.ordinal());
        }
        Set<String> ids = new HashSet<>(), keys = new HashSet<>();
        for (ColorFilters.Filter f : all) {
            assertTrue("unique id " + f.id, ids.add(f.id));
            assertTrue("distinct look " + f.label, keys.add(f.grade().key()));
            assertTrue(f.label.startsWith(f.family.label + " "));
        }
    }

    @Test
    public void everyFilterKeepsToneOrderOnAGreyRamp() {
        for (ColorFilters.Filter f : ColorFilters.all()) {
            ColorGrade g = f.grade();
            int prev = -1;
            for (int v = 0; v <= 255; v += 5) {
                int out = g.applyTo(0xFF000000 | v << 16 | v << 8 | v);
                int luma = (299 * (out >> 16 & 0xFF) + 587 * (out >> 8 & 0xFF) + 114 * (out & 0xFF)) / 1000;
                assertTrue(f.label + " darker at " + v, luma >= prev - 1);
                prev = luma;
            }
        }
    }

    @Test
    public void ofFindsTheFilterOfAGrade() {
        ColorFilters.Filter pink = ColorFilters.find("filter_pink6");
        assertSame(pink, ColorFilters.of(pink.grade()));
        assertTrue(pink.matches(pink.grade()));
        assertNull(ColorFilters.of(ColorGrade.golden()));
        assertNull(ColorFilters.of(null));
    }

    @Test
    public void straightCurveIsIdentityAndCurvesChangeTheKey() {
        ColorGrade g = new ColorGrade();
        g.curveR = new float[]{0f, 0.5f, 1f};
        g.curveG = new float[]{0f, 0.25f, 0.5f, 0.75f, 1f};
        for (int v = 0; v <= 255; v += 15) {
            int c = 0xFF000000 | v << 16 | (255 - v) << 8 | v / 2;
            assertEquals(c, g.applyTo(c));
        }
        assertNotEquals(new ColorGrade().key(), g.key());
        ColorGrade h = g.copy();
        h.curveR[1] = 0.6f;
        assertEquals(0.5f, g.curveR[1], 0f); // copy() does not share arrays
        assertNotEquals(g.key(), h.key());
    }

    @Test
    public void lerpBlendsCurvesFromAStraightLine() {
        ColorGrade a = new ColorGrade();
        ColorGrade b = new ColorGrade();
        b.curveR = new float[]{0.2f, 0.6f, 1f};
        ColorGrade mid = ColorGrade.lerp(a, b, 0.5f);
        assertEquals(0.1f, mid.curveR[0], 1e-6f);
        assertEquals(0.55f, mid.curveR[1], 1e-6f);
        assertNull(mid.curveG);
        assertNull(ColorGrade.lerp(a, a, 0.5f).curveR);
    }

    @Test
    public void filterTabIsOriginThenEveryFilter() {
        List<BeautyCatalog.Item> items = BeautyCatalog.items(BeautyCatalog.Category.FILTER);
        assertEquals(64, items.size());
        assertEquals(BeautyCatalog.FILTER_ORIGIN, items.get(0).id);
        assertNull(items.get(0).look);
        for (int i = 1; i < items.size(); i++) {
            assertEquals(ColorFilters.all().get(i - 1).id, items.get(i).id);
            assertTrue(items.get(i).isLook());
            float def = items.get(i).id.equals(BeautyCatalog.LIVE_DEFAULT_FILTER)
                    ? BeautyCatalog.LIVE_DEFAULT_FILTER_STRENGTH : ColorFilters.DEFAULT_STRENGTH;
            assertEquals(def, items.get(i).defaultValue, 0f);
        }
    }

    @Test
    public void pickingAFilterSelectsOnlyIt() {
        BeautyParams p = BeautyParams.none();
        p.skinTint = 0xFF123456;
        BeautyCatalog.Item pink = BeautyCatalog.find("filter_pink6");
        BeautyCatalog.Item cold = BeautyCatalog.find("filter_cold4");
        BeautyCatalog.Item origin = BeautyCatalog.find(BeautyCatalog.FILTER_ORIGIN);
        pink.set(p, 0.4f);
        assertTrue(pink.isSelectedLook(p));
        assertFalse(cold.isSelectedLook(p));
        assertFalse(origin.isSelectedLook(p));
        assertEquals(0.4f, pink.get(p), 1e-6f);
        assertEquals(0f, cold.get(p), 0f);
        assertEquals("live filters leave the skin tone alone", 0xFF123456, p.skinTint);
        origin.set(p, 1f);
        assertNull(p.grade);
        assertTrue(origin.isSelectedLook(p));
    }

    @Test
    public void liveDefaults() {
        BeautyParams p = BeautyCatalog.liveDefaults();
        assertEquals(0.70f * 0.85f, p.smoothing, 1e-5f);
        assertEquals(0.30f * 0.60f, p.whitening, 1e-5f);
        assertEquals(1f, p.whiteningOverall, 0f);
        assertEquals(0.35f * 0.60f, p.rosy, 1e-5f);
        assertTrue(BeautyCatalog.find(BeautyCatalog.LIVE_DEFAULT_FILTER).isSelectedLook(p));
        assertEquals(0.7f, p.gradeStrength, 0f);
        assertEquals(BeautyCatalog.LIVE_DEFAULT_FILTER_STRENGTH, p.gradeStrength, 0f);
        assertEquals(0f, p.faceSlim, 0f);
        assertEquals(0f, p.eyeEnlarge, 0f);
    }

    @Test
    public void liveSlidersAreCappedAndTwoWayWhereNeeded() {
        BeautyParams p = BeautyParams.none();
        for (BeautyCatalog.Category c : new BeautyCatalog.Category[]{
                BeautyCatalog.Category.LIVE_SKIN, BeautyCatalog.Category.LIVE_RESHAPE,
                BeautyCatalog.Category.LIVE_IMAGE}) {
            // LIVE_MAKEUP is left out: its items are whole looks, not capped sliders.
            if (c == BeautyCatalog.Category.LIVE_IMAGE) {
                assertEquals(4, BeautyCatalog.items(c).size());
            }
            for (BeautyCatalog.Item item : BeautyCatalog.items(c)) {
                item.set(p, 1f);
                assertEquals(item.label + " reads back 100", 1f, item.get(p), 1e-6f);
                if (item.bipolar) {
                    item.set(p, -1f);
                    assertEquals(item.label + " reads back -100", -1f, item.get(p), 1e-6f);
                }
            }
        }
        assertTrue(p.smoothing < 1f && p.whitening < 1f && p.faceSlim < 1f && p.eyeEnlarge < 1f);
        assertTrue(BeautyCatalog.find("live_chin").bipolar);
        assertFalse(BeautyCatalog.find("live_cheek_thin").bipolar);
        assertFalse(BeautyCatalog.find("live_tan").bipolar);
        assertTrue(p.tan < 1f);
        for (BeautyCatalog.Item item : BeautyCatalog.items(BeautyCatalog.Category.LIVE_IMAGE)) {
            assertTrue(item.id + " is two-way", item.bipolar);
        }
        // Image sliders go the full -1..1 (no cap): -100 reads back -1 on the field.
        assertEquals(-1f, p.brightness, 1e-6f);
        assertEquals(-1f, p.warmth, 1e-6f);
    }

    @Test
    public void fullPanelTabsExcludeLiveAndSimple() {
        for (BeautyCatalog.Category c : BeautyCatalog.Category.values()) {
            boolean live = c == BeautyCatalog.Category.LIVE_SKIN || c == BeautyCatalog.Category.LIVE_RESHAPE
                    || c == BeautyCatalog.Category.LIVE_MAKEUP || c == BeautyCatalog.Category.LIVE_IMAGE
                    || c == BeautyCatalog.Category.FILTER || c == BeautyCatalog.Category.SIMPLE;
            assertEquals(c.name(), !live, c.inFullPanel());
        }
    }
}
