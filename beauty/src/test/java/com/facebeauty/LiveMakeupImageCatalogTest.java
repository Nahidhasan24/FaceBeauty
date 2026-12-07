package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** The live panel's Tan slider, Makeup tab (one {@link MakeupLook} at a time) and Image tab. */
public class LiveMakeupImageCatalogTest {

    private static final String[] IMAGE_IDS = {"live_brightness", "live_contrast", "live_saturation", "live_warmth"};

    private static float imageField(BeautyParams p, String id) {
        switch (id) {
            case "live_brightness":
                return p.brightness;
            case "live_contrast":
                return p.contrast;
            case "live_saturation":
                return p.saturation;
            case "live_warmth":
                return p.warmth;
            default:
                throw new AssertionError(id);
        }
    }

    private static int indexOf(List<BeautyCatalog.Item> items, String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(id)) return i;
        return -1;
    }

    @Test
    public void newTabsAreLiveOnly() {
        assertEquals("Makeup", BeautyCatalog.Category.LIVE_MAKEUP.label);
        assertEquals("Image", BeautyCatalog.Category.LIVE_IMAGE.label);
        assertFalse(BeautyCatalog.Category.LIVE_MAKEUP.inFullPanel());
        assertFalse(BeautyCatalog.Category.LIVE_IMAGE.inFullPanel());
    }

    // ------------------------------------------------------------ tan

    @Test
    public void liveTanComesRightAfterRuddyAndIsCapped() {
        List<BeautyCatalog.Item> skin = BeautyCatalog.items(BeautyCatalog.Category.LIVE_SKIN);
        int ruddy = indexOf(skin, "live_ruddy");
        assertTrue(ruddy >= 0);
        BeautyCatalog.Item tan = skin.get(ruddy + 1);
        assertEquals("live_tan", tan.id);
        assertEquals("Tan", tan.label);
        assertSame(tan, BeautyCatalog.find("live_tan"));
        assertFalse(tan.bipolar);
        assertFalse(tan.hasColors());
        assertEquals(0.5f, tan.defaultValue, 0f);

        BeautyParams p = BeautyParams.none();
        tan.set(p, 1f);
        assertEquals("100 = the 0.8 cap", 0.8f, p.tan, 1e-6f);
        assertEquals(1f, tan.get(p), 1e-6f);
        tan.set(p, 0.5f);
        assertEquals(0.4f, p.tan, 1e-6f);
        assertEquals(0.5f, tan.get(p), 1e-6f);
        tan.set(p, -1f);
        assertEquals("one-way", 0f, p.tan, 0f);
        assertFalse(tan.isActive(p));
        assertEquals(0f, p.whitening, 0f);
        assertEquals(0f, p.rosy, 0f);
    }

    @Test
    public void fullPanelTanComesRightAfterRosy() {
        List<BeautyCatalog.Item> skin = BeautyCatalog.items(BeautyCatalog.Category.SKIN);
        int rosy = indexOf(skin, "rosy");
        assertTrue(rosy >= 0);
        BeautyCatalog.Item tan = skin.get(rosy + 1);
        assertEquals("tan", tan.id);
        assertSame(tan, BeautyCatalog.find("tan"));
        assertFalse(tan.bipolar);
        assertEquals(0.4f, tan.defaultValue, 0f);
        BeautyParams p = BeautyParams.none();
        tan.set(p, 0.7f);
        assertEquals("plain 0..1 slider", 0.7f, p.tan, 1e-6f);
        assertEquals(0.7f, tan.get(p), 1e-6f);
        tan.set(p, 1f);
        assertEquals(1f, p.tan, 1e-6f);
    }

    // ------------------------------------------------------------ makeup

    @Test
    public void makeupTabIsEveryLookInOrder() {
        List<BeautyCatalog.Item> items = BeautyCatalog.items(BeautyCatalog.Category.LIVE_MAKEUP);
        MakeupLook[] looks = MakeupLook.values();
        assertEquals(looks.length, items.size());
        for (int i = 0; i < looks.length; i++) {
            BeautyCatalog.Item item = items.get(i);
            assertEquals(looks[i].id, item.id);
            assertEquals(looks[i].label, item.label);
            assertFalse(item.id, item.bipolar);
            assertFalse(item.id, item.hasColors());
            assertFalse(item.id, item.isLook());
            assertEquals(item.id, 0.8f, item.defaultValue, 0f);
            assertSame("ids do not clash with other items", item, BeautyCatalog.find(looks[i].id));
        }
    }

    @Test
    public void makeupItemIsTheLook() throws IllegalAccessException {
        for (MakeupLook look : MakeupLook.values()) {
            BeautyCatalog.Item item = BeautyCatalog.find(look.id);
            assertNotNull(look.id, item);
            for (float v : new float[]{0.8f, 0.35f, 1f}) {
                BeautyParams viaItem = BeautyCatalog.liveDefaults();
                BeautyParams viaLook = BeautyCatalog.liveDefaults();
                item.set(viaItem, v);
                look.apply(viaLook, v);
                assertTrue(look + " amounts at " + v,
                        Arrays.equals(MakeupLookTest.amounts(viaLook), MakeupLookTest.amounts(viaItem)));
                assertTrue(look + " colours at " + v,
                        Arrays.equals(MakeupLookTest.colors(viaLook), MakeupLookTest.colors(viaItem)));
                assertEquals(look.id, viaItem.makeupLook);
                assertEquals(v, item.get(viaItem), 1e-6f);
                assertEquals(look.intensityIn(viaItem), item.get(viaItem), 0f);
                assertEquals("skin untouched", viaLook.smoothing, viaItem.smoothing, 0f);
                assertEquals("filter untouched", viaLook.gradeStrength, viaItem.gradeStrength, 0f);
            }
            assertEquals(0f, item.get(BeautyParams.none()), 0f);
        }
        // Over a fully set-up params object, too.
        BeautyParams filled = MakeupLookTest.filled();
        BeautyCatalog.find(MakeupLook.KAJAL.id).set(filled, 0.6f);
        assertEquals(0.6f, MakeupLook.KAJAL.intensityIn(filled), 1e-6f);
    }

    @Test
    public void onlyOneMakeupLookIsActiveAtATime() {
        List<BeautyCatalog.Item> items = BeautyCatalog.items(BeautyCatalog.Category.LIVE_MAKEUP);
        BeautyParams p = BeautyCatalog.liveDefaults();
        for (BeautyCatalog.Item item : items) assertFalse(item.id + " off by default", item.isActive(p));
        for (BeautyCatalog.Item picked : items) {
            picked.set(p, picked.defaultValue);
            for (BeautyCatalog.Item item : items) {
                assertEquals(picked.id + " picked, " + item.id, item == picked, item.isActive(p));
                if (item != picked) assertEquals(0f, item.get(p), 0f);
            }
        }
        BeautyCatalog.Item last = items.get(items.size() - 1);
        last.set(p, 0f);
        assertFalse("0 = off", last.isActive(p));
        MakeupLook.clear(p);
        for (BeautyCatalog.Item item : items) assertFalse(item.isActive(p));
    }

    // ------------------------------------------------------------ image

    @Test
    public void imageTabIsFourTwoWaySliders() {
        List<BeautyCatalog.Item> items = BeautyCatalog.items(BeautyCatalog.Category.LIVE_IMAGE);
        assertEquals(IMAGE_IDS.length, items.size());
        for (int i = 0; i < IMAGE_IDS.length; i++) {
            BeautyCatalog.Item item = items.get(i);
            assertEquals(IMAGE_IDS[i], item.id);
            assertSame(item, BeautyCatalog.find(IMAGE_IDS[i]));
            assertTrue(item.id, item.bipolar);
            assertFalse(item.id, item.hasColors());
            assertEquals(item.id, 0f, item.defaultValue, 0f);

            BeautyParams p = BeautyParams.none();
            item.set(p, -1f);
            assertEquals(item.id + " -100", -1f, imageField(p, item.id), 1e-6f);
            assertEquals(-1f, item.get(p), 1e-6f);
            assertTrue(item.isActive(p));
            item.set(p, 1f);
            assertEquals(item.id + " 100", 1f, imageField(p, item.id), 1e-6f);
            assertEquals(1f, item.get(p), 1e-6f);
            item.set(p, 0.3f);
            assertEquals(0.3f, imageField(p, item.id), 1e-6f);
            item.set(p, 0f);
            assertFalse(item.isActive(p));
            // Each slider moves only its own field.
            item.set(p, 0.5f);
            for (String other : IMAGE_IDS) {
                if (!other.equals(item.id)) assertEquals(other, 0f, imageField(p, other), 0f);
            }
        }
    }

    // ------------------------------------------------------------ defaults

    @Test
    public void liveDefaultsHaveNoMakeupTanOrImage() {
        BeautyParams p = BeautyCatalog.liveDefaults();
        assertNull(p.makeupLook);
        assertEquals(0f, p.makeupIntensity, 0f);
        assertEquals(0f, p.tan, 0f);
        for (String id : IMAGE_IDS) {
            assertEquals(id, 0f, imageField(p, id), 0f);
            assertFalse(id, BeautyCatalog.find(id).isActive(p));
        }
        assertFalse(BeautyCatalog.find("live_tan").isActive(p));
        assertEquals(0f, p.lipstick, 0f);
        assertEquals(0f, p.eyeliner, 0f);
    }
}
