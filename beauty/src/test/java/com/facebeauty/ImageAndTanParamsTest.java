package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** BeautyParams' tan, image adjustments (brightness, contrast, saturation, warmth) and makeup look. */
public class ImageAndTanParamsTest {

    private static BeautyParams sample() {
        BeautyParams p = BeautyParams.none();
        p.smoothing = 0.6f;
        p.tan = 0.4f;
        p.brightness = 0.3f;
        p.contrast = -0.5f;
        p.saturation = 0.8f;
        p.warmth = -0.6f;
        MakeupLook.CORAL.apply(p, 0.8f);
        return p;
    }

    private static void assertNewFields(BeautyParams want, BeautyParams got) {
        assertEquals(want.tan, got.tan, 0f);
        assertEquals(want.brightness, got.brightness, 0f);
        assertEquals(want.contrast, got.contrast, 0f);
        assertEquals(want.saturation, got.saturation, 0f);
        assertEquals(want.warmth, got.warmth, 0f);
        assertEquals(want.makeupLook, got.makeupLook);
        assertEquals(want.makeupIntensity, got.makeupIntensity, 0f);
    }

    @Test
    public void copyAndSetKeepTheNewFields() {
        BeautyParams p = sample();
        BeautyParams c = p.copy();
        assertNotSame(p, c);
        assertNewFields(p, c);
        assertEquals("makeup_coral", c.makeupLook);

        BeautyParams target = BeautyParams.none();
        target.makeupLook = "makeup_party";
        target.tan = 0.9f;
        target.set(p);
        assertNewFields(p, target);

        BeautyParams viaCtor = new BeautyParams(p);
        assertNewFields(p, viaCtor);

        // set() from a params without a look forgets the old one.
        target.set(BeautyParams.none());
        assertNull(target.makeupLook);
        assertEquals(0f, target.tan, 0f);
        assertEquals(0f, target.warmth, 0f);
    }

    @Test
    public void withIntensityScalesTanAndImageKeepsTheLook() {
        BeautyParams p = sample();
        BeautyParams half = p.withIntensity(0.5f);
        assertEquals(0.2f, half.tan, 1e-6f);
        assertEquals(0.15f, half.brightness, 1e-6f);
        assertEquals(-0.25f, half.contrast, 1e-6f);
        assertEquals(0.4f, half.saturation, 1e-6f);
        assertEquals(-0.3f, half.warmth, 1e-6f);
        assertEquals("makeup_coral", half.makeupLook);
        assertEquals(0.4f, half.makeupIntensity, 1e-6f);
        assertEquals(p.lipstick * 0.5f, half.lipstick, 1e-6f);
        // The look's own read-back follows the scaled makeup.
        assertEquals(0.4f, MakeupLook.CORAL.intensityIn(half), 1e-6f);
        // Low intensity still names the look (lerp takes it from the zeroed copy, which kept it).
        assertEquals("makeup_coral", p.withIntensity(0.2f).makeupLook);
        BeautyParams full = p.withIntensity(1f);
        assertNewFields(p, full);
    }

    @Test
    public void lerpBlendsImageLinearlyAndPicksTheNearerLook() {
        BeautyParams a = BeautyParams.none();
        a.brightness = -0.4f;
        a.warmth = 0.2f;
        a.tan = 0f;
        MakeupLook.NUDE.apply(a, 1f);
        BeautyParams b = BeautyParams.none();
        b.brightness = 0.6f;
        b.warmth = -0.8f;
        b.tan = 0.8f;
        MakeupLook.SMOKY.apply(b, 0.5f);

        for (float t : new float[]{0f, 0.25f, 0.4f, 0.5f, 0.75f, 1f}) {
            BeautyParams m = BeautyParams.lerp(a, b, t);
            assertEquals("brightness at " + t, -0.4f + 1.0f * t, m.brightness, 1e-6f);
            assertEquals("warmth at " + t, 0.2f - 1.0f * t, m.warmth, 1e-6f);
            assertEquals("tan at " + t, 0.8f * t, m.tan, 1e-6f);
            assertEquals("makeupIntensity at " + t, 1f - 0.5f * t, m.makeupIntensity, 1e-6f);
            assertEquals("look at " + t, t < 0.5f ? "makeup_nude" : "makeup_smoky", m.makeupLook);
        }

        BeautyParams none = BeautyParams.none();
        assertEquals("makeup_nude", BeautyParams.lerp(a, none, 0.3f).makeupLook);
        assertNull(BeautyParams.lerp(a, none, 0.7f).makeupLook);
    }

    @Test
    public void clearImageResetsOnlyTheImage() {
        BeautyParams p = sample();
        p.clearImage();
        assertEquals(0f, p.brightness, 0f);
        assertEquals(0f, p.contrast, 0f);
        assertEquals(0f, p.saturation, 0f);
        assertEquals(0f, p.warmth, 0f);
        assertEquals(0.4f, p.tan, 0f);
        assertEquals(0.6f, p.smoothing, 0f);
        assertEquals("makeup_coral", p.makeupLook);
    }

    @Test
    public void clearSkinTurnsOffTanButNotImageOrMakeup() {
        BeautyParams p = sample();
        float lipstick = p.lipstick;
        p.clearSkin();
        assertEquals(0f, p.tan, 0f);
        assertEquals(0f, p.smoothing, 0f);
        assertEquals(0.3f, p.brightness, 0f);
        assertEquals(-0.6f, p.warmth, 0f);
        assertEquals(lipstick, p.lipstick, 0f);
        assertEquals("makeup_coral", p.makeupLook);
    }

    @Test
    public void clearMakeupForgetsTheLookKeepsSkinAndImage() {
        BeautyParams p = sample();
        int lipColor = p.lipColor;
        p.clearMakeup();
        assertNull(p.makeupLook);
        assertEquals(0f, p.makeupIntensity, 0f);
        assertEquals(0f, p.lipstick, 0f);
        assertEquals(0f, p.blush, 0f);
        assertEquals(0f, p.eyeliner, 0f);
        assertEquals("colours are kept", lipColor, p.lipColor);
        assertEquals(0.4f, p.tan, 0f);
        assertEquals(0.3f, p.brightness, 0f);
        assertEquals(0.6f, p.smoothing, 0f);
    }

    @Test
    public void newFieldsDefaultToOff() {
        for (BeautyParams p : new BeautyParams[]{new BeautyParams(), BeautyParams.none()}) {
            assertEquals(0f, p.tan, 0f);
            assertEquals(0f, p.brightness, 0f);
            assertEquals(0f, p.contrast, 0f);
            assertEquals(0f, p.saturation, 0f);
            assertEquals(0f, p.warmth, 0f);
            assertNull(p.makeupLook);
            assertEquals(0f, p.makeupIntensity, 0f);
        }
    }
}
