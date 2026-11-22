package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** The simple panel's presets: Beauty Level + seven capped effects. */
public class SimplePresetsTest {

    private static final String[] LABELS = {"Beauty Level", "Smooth Skin", "Skin Tone", "Face Slim",
            "Big Eyes", "Nose Slim", "Bright Eyes", "Teeth Whitening"};

    private static float[] simpleFields(BeautyParams p) {
        return new float[]{p.smoothing, p.whitening, p.faceSlim, p.eyeEnlarge, p.noseSlim,
                p.eyeBrighten, p.teethWhiten};
    }

    @Test
    public void simpleCategoryHasExactlyTheEightControlsInOrder() {
        List<BeautyCatalog.Item> items = BeautyCatalog.items(BeautyCatalog.Category.SIMPLE);
        assertEquals(LABELS.length, items.size());
        for (int i = 0; i < LABELS.length; i++) {
            assertEquals(LABELS[i], items.get(i).label);
            assertTrue("no two-way sliders", !items.get(i).bipolar);
            assertTrue("no colour pickers", !items.get(i).hasColors());
        }
        assertEquals(BeautyCatalog.BEAUTY_LEVEL, items.get(0).id);
    }

    @Test
    public void slidersAreCappedSoHundredStaysNatural() {
        BeautyParams p = BeautyParams.none();
        List<BeautyCatalog.Item> items = BeautyCatalog.items(BeautyCatalog.Category.SIMPLE);
        for (BeautyCatalog.Item item : items.subList(1, items.size())) item.set(p, 1f);
        float[] max = simpleFields(p);
        // smoothing, whitening, faceSlim, eyeEnlarge, noseSlim, eyeBrighten, teethWhiten
        float[] caps = {0.85f, 0.60f, 0.40f, 0.35f, 0.40f, 0.70f, 0.80f};
        for (int i = 0; i < caps.length; i++) {
            assertEquals(caps[i], max[i], 1e-6f);
            assertTrue("reshape/skin never at full strength", max[i] < 1f);
        }
        // Slider reads back 100 at the cap, 0 when off.
        for (BeautyCatalog.Item item : items.subList(1, items.size())) {
            assertEquals(1f, item.get(p), 1e-6f);
            assertEquals(0f, item.get(BeautyParams.none()), 0f);
        }
    }

    @Test
    public void beautyLevelRoundTrips() {
        for (float level : new float[]{0f, 0.25f, 0.6f, 1f}) {
            assertEquals(level, BeautyCatalog.beautyLevelOf(BeautyCatalog.beautyLevel(level)), 1e-5f);
        }
        float[] full = simpleFields(BeautyCatalog.beautyLevel(1f));
        float[] half = simpleFields(BeautyCatalog.beautyLevel(0.5f));
        for (int i = 0; i < full.length; i++) {
            assertTrue(full[i] > 0f);
            assertEquals(full[i] * 0.5f, half[i], 1e-6f);
        }
    }

    @Test
    public void beautyLevelItemMovesAllSevenAndNothingElse() {
        BeautyParams p = BeautyParams.none();
        p.lipstick = 0.4f;
        BeautyCatalog.Item level = BeautyCatalog.find(BeautyCatalog.BEAUTY_LEVEL);
        level.set(p, 0.8f);
        float[] want = simpleFields(BeautyCatalog.beautyLevel(0.8f));
        float[] got = simpleFields(p);
        for (int i = 0; i < want.length; i++) assertEquals(want[i], got[i], 1e-6f);
        assertEquals("other effects untouched", 0.4f, p.lipstick, 0f);
        assertEquals(0.8f, level.get(p), 1e-5f);
    }

    @Test
    public void simpleDefaultsTurnEverythingElseOff() {
        BeautyParams p = BeautyCatalog.beautyLevel(BeautyCatalog.DEFAULT_BEAUTY_LEVEL);
        assertEquals(0f, p.lipstick, 0f);
        assertEquals(0f, p.blush, 0f);
        assertEquals(0f, p.chinSlim, 0f);
        assertEquals(0f, p.rosy, 0f);
        assertNull("no colour filter", p.grade);
        assertEquals(BeautyCatalog.DEFAULT_BEAUTY_LEVEL, BeautyCatalog.beautyLevelOf(p), 1e-5f);
    }

    @Test
    public void fullPanelCategoriesAreUnchanged() {
        // The old catalog (hero, filters, skin, reshape, eyes, makeup) is still there for FULL mode.
        assertTrue(BeautyCatalog.items(BeautyCatalog.Category.MAKEUP).size() > 0);
        assertTrue(BeautyCatalog.find("lipstick") != null);
        assertTrue(BeautyCatalog.find("chin_length").bipolar);
    }
}
