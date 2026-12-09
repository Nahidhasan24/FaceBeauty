package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The skin look uniforms ({@link BeautyRenderer#skinLook}): the default look and every slider's range. */
public class SkinLookTest {

    private static float[] look(BeautyParams p) {
        return BeautyRenderer.skinLook(p, new float[BeautyRenderer.LOOK_SIZE]);
    }

    @Test
    public void offMeansOff() {
        float[] l = look(BeautyParams.none());
        assertEquals(0f, l[BeautyRenderer.LOOK_SMOOTH_MIX], 0f);
        assertEquals(0f, l[BeautyRenderer.LOOK_WIDE], 0f);
        assertEquals(0f, l[BeautyRenderer.LOOK_CLARITY], 0f);
        assertEquals(0f, l[BeautyRenderer.LOOK_LIFT], 0f);
        assertEquals(0f, l[BeautyRenderer.LOOK_PINK], 0f);
        assertEquals(0f, l[BeautyRenderer.LOOK_GLOW], 0f);
    }

    @Test
    public void liveDefaultSmoothsFullyWithCrispFeatures() {
        float[] l = look(BeautyCatalog.liveDefaults());
        // Fine smooth 70 already blends fully into the guided filter; higher only widens it.
        assertEquals(1f, l[BeautyRenderer.LOOK_SMOOTH_MIX], 0f);
        assertTrue(l[BeautyRenderer.LOOK_EPS] > 0.004f && l[BeautyRenderer.LOOK_EPS] < 0.006f);
        assertTrue(l[BeautyRenderer.LOOK_WIDE] > 0.8f);
        assertEquals(0.3f, l[BeautyRenderer.LOOK_GRAIN], 0.01f);
        assertEquals(0.3f, l[BeautyRenderer.LOOK_CLARITY], 0.01f);
        // Whiten 30: a gentle lift and pull toward pink-white.
        assertEquals(0.126f, l[BeautyRenderer.LOOK_LIFT], 1e-4f);
        assertEquals(0.288f, l[BeautyRenderer.LOOK_PINK], 1e-4f);
    }

    @Test
    public void everyValueStaysInItsSafeRange() {
        for (float v = 0f; v <= 1.0001f; v += 0.05f) {
            BeautyParams p = BeautyParams.none();
            p.smoothing = v;
            p.whitening = v;
            float[] l = look(p);
            assertTrue(l[BeautyRenderer.LOOK_SMOOTH_MIX] <= 1f);
            assertTrue(l[BeautyRenderer.LOOK_EPS] > 0f && l[BeautyRenderer.LOOK_EPS] < 0.0130f);
            assertTrue(l[BeautyRenderer.LOOK_GRAIN] > 0.19f);
            assertTrue(l[BeautyRenderer.LOOK_WIDE] <= 1f);
            assertTrue(l[BeautyRenderer.LOOK_CLARITY] <= 0.5f);
            assertTrue(l[BeautyRenderer.LOOK_LIFT] <= 0.7f);
            // The pink-white pull never replaces the skin's own colour completely.
            assertTrue(l[BeautyRenderer.LOOK_PINK] <= 0.5f);
            assertTrue(l[BeautyRenderer.LOOK_GLOW] <= 0.5f);
        }
        BeautyParams p = BeautyParams.none();
        p.smoothing = 5f;
        p.whitening = -1f;
        float[] l = look(p);
        assertEquals(1f, l[BeautyRenderer.LOOK_SMOOTH_MIX], 0f);
        assertEquals(0f, l[BeautyRenderer.LOOK_LIFT], 0f);
    }

    @Test
    public void liveDefaultFilterIsPink6At70() {
        BeautyParams p = BeautyCatalog.liveDefaults();
        BeautyCatalog.Item pink = BeautyCatalog.find(BeautyCatalog.LIVE_DEFAULT_FILTER);
        assertTrue(pink.isSelectedLook(p));
        assertEquals(0.7f, pink.get(p), 1e-6f);
        assertEquals(0.7f, pink.defaultValue, 0f);
        // Other filters still start at the general first-tap strength.
        assertEquals(ColorFilters.DEFAULT_STRENGTH, BeautyCatalog.find("filter_pink7").defaultValue, 0f);
    }
}
