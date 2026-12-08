package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ready-made makeup looks: they own only the makeup fields, scale with one strength, one at a time. */
public class MakeupLookTest {

    /** Every field a look may write; everything else in BeautyParams must survive apply(). */
    private static final Set<String> MAKEUP_FIELDS = new HashSet<>(Arrays.asList(
            "lipstick", "lipColor", "lipGloss", "blush", "blushColor", "eyeshadow", "eyeshadowColor",
            "eyeliner", "eyelinerColor", "eyelashes", "eyelashColor", "lens", "lensColor", "brows", "browColor",
            "makeupLook", "makeupIntensity"));

    /** lipstick, lipGloss, blush, eyeshadow, eyeliner, eyelashes, lens. */
    static float[] amounts(BeautyParams p) {
        return new float[]{p.lipstick, p.lipGloss, p.blush, p.eyeshadow, p.eyeliner, p.eyelashes, p.lens};
    }

    /** lipColor, blushColor, eyeshadowColor, eyelinerColor, eyelashColor, lensColor. */
    static int[] colors(BeautyParams p) {
        return new int[]{p.lipColor, p.blushColor, p.eyeshadowColor, p.eyelinerColor, p.eyelashColor, p.lensColor};
    }

    private static float sum(float[] a) {
        float s = 0f;
        for (float v : a) s += v;
        return s;
    }

    private static List<Field> instanceFields() {
        List<Field> out = new java.util.ArrayList<>();
        for (Field f : BeautyParams.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers())) out.add(f);
        }
        return out;
    }

    /** Every public field set to a distinct non-default value (the custom LUT stays null). */
    static BeautyParams filled() throws IllegalAccessException {
        BeautyParams p = new BeautyParams();
        int i = 0;
        for (Field f : instanceFields()) {
            i++;
            Class<?> t = f.getType();
            if (t == float.class) f.setFloat(p, 0.11f + 0.013f * i);
            else if (t == int.class) f.setInt(p, 0xFF000000 | (0x010305 * i));
            else if (t == String.class) f.set(p, "x_" + f.getName());
            else if (t == ColorGrade.class) f.set(p, ColorGrade.golden());
        }
        p.brightness = -0.3f;
        p.warmth = -0.6f;
        p.chinLength = -0.2f;
        return p;
    }

    private static Map<String, Object> others(BeautyParams p) throws IllegalAccessException {
        Map<String, Object> m = new HashMap<>();
        for (Field f : instanceFields()) {
            if (!MAKEUP_FIELDS.contains(f.getName())) m.put(f.getName(), f.get(p));
        }
        return m;
    }

    @Test
    public void makeupFieldListMatchesBeautyParams() throws NoSuchFieldException {
        for (String name : MAKEUP_FIELDS) assertTrue(name, BeautyParams.class.getField(name) != null);
    }

    @Test
    public void applyLeavesEveryNonMakeupFieldAlone() throws IllegalAccessException {
        for (MakeupLook look : MakeupLook.values()) {
            BeautyParams p = filled();
            ColorGrade grade = p.grade;
            String gradeKey = grade.key();
            Map<String, Object> before = others(p);
            assertSame(p, look.apply(p, 1f));
            Map<String, Object> after = others(p);
            for (Map.Entry<String, Object> e : before.entrySet()) {
                assertEquals(look + " changed " + e.getKey(), e.getValue(), after.get(e.getKey()));
            }
            assertSame(grade, p.grade);
            assertEquals(gradeKey, p.grade.key());
            assertEquals("x_preset", p.preset);
        }
    }

    @Test
    public void applyDoesNotDependOnPreviousMakeup() throws IllegalAccessException {
        for (MakeupLook look : MakeupLook.values()) {
            BeautyParams fresh = look.apply(BeautyParams.none(), 0.7f);
            BeautyParams over = look.apply(filled(), 0.7f);
            assertTrue(look.name(), Arrays.equals(amounts(fresh), amounts(over)));
            assertTrue(look.name(), Arrays.equals(colors(fresh), colors(over)));
            assertEquals(fresh.makeupLook, over.makeupLook);
            assertEquals(fresh.makeupIntensity, over.makeupIntensity, 0f);
        }
    }

    @Test
    public void amountsStayInRangeAndEveryLookDoesSomething() {
        for (MakeupLook look : MakeupLook.values()) {
            BeautyParams p = look.apply(BeautyParams.none(), 1f);
            for (float v : amounts(p)) assertTrue(look + " amount " + v, v >= 0f && v <= 1f);
            assertTrue(look + " has lipstick", p.lipstick > 0f);
            assertTrue(look + " has liner", p.eyeliner > 0f);
            for (int c : colors(p)) assertEquals(look + " colour opaque", 0xFF, c >>> 24);
        }
    }

    @Test
    public void mensLooksAreSubtlerThanEveryWomensLook() {
        float womenSum = 0f;
        int women = 0, men = 0;
        for (MakeupLook look : MakeupLook.values()) {
            if (look.forMen) continue;
            womenSum += sum(amounts(look.apply(BeautyParams.none(), 1f)));
            women++;
        }
        for (MakeupLook m : MakeupLook.values()) {
            if (!m.forMen) continue;
            men++;
            BeautyParams pm = m.apply(BeautyParams.none(), 1f);
            assertEquals(m + ": no gloss", 0f, pm.lipGloss, 0f);
            assertEquals(m + ": no lenses", 0f, pm.lens, 0f);
            assertTrue(m + " lighter overall", sum(amounts(pm)) < womenSum / women);
            for (MakeupLook w : MakeupLook.values()) {
                if (w.forMen) continue;
                BeautyParams pw = w.apply(BeautyParams.none(), 1f);
                assertTrue(m + " lipstick vs " + w, pm.lipstick < pw.lipstick);
                assertTrue(m + " liner vs " + w, pm.eyeliner < pw.eyeliner);
            }
        }
        assertEquals(2, men);
        assertEquals(MakeupLook.values().length - 2, women);
        assertTrue(MakeupLook.GROOMED.forMen && MakeupLook.SHARP.forMen);
    }

    @Test
    public void halfStrengthIsHalfTheAmountsSameColours() {
        for (MakeupLook look : MakeupLook.values()) {
            BeautyParams full = look.apply(BeautyParams.none(), 1f);
            BeautyParams half = look.apply(BeautyParams.none(), 0.5f);
            float[] a = amounts(full), b = amounts(half);
            for (int i = 0; i < a.length; i++) assertEquals(look + " #" + i, a[i] * 0.5f, b[i], 1e-6f);
            assertTrue(look.name(), Arrays.equals(colors(full), colors(half)));
            assertEquals(0.5f, half.makeupIntensity, 0f);
        }
    }

    @Test
    public void reapplyingRetunesIntensity() {
        BeautyParams p = BeautyParams.none();
        MakeupLook.PARTY.apply(p, 0.8f);
        MakeupLook.PARTY.apply(p, 0.3f);
        BeautyParams want = MakeupLook.PARTY.apply(BeautyParams.none(), 0.3f);
        assertTrue(Arrays.equals(amounts(want), amounts(p)));
        assertEquals(0.3f, MakeupLook.PARTY.intensityIn(p), 1e-6f);
    }

    @Test
    public void intensityIsClamped() {
        BeautyParams p = MakeupLook.BRIDAL.apply(BeautyParams.none(), 1.7f);
        assertEquals(1f, MakeupLook.BRIDAL.intensityIn(p), 0f);
        assertTrue(Arrays.equals(amounts(MakeupLook.BRIDAL.apply(BeautyParams.none(), 1f)), amounts(p)));
        MakeupLook.BRIDAL.apply(p, -0.5f);
        assertEquals(0f, MakeupLook.BRIDAL.intensityIn(p), 0f);
        for (float v : amounts(p)) assertEquals(0f, v, 0f);
    }

    @Test
    public void intensityInAndOfReadBack() {
        for (MakeupLook look : MakeupLook.values()) {
            BeautyParams p = look.apply(BeautyParams.none(), 0.65f);
            assertEquals(look.id, p.makeupLook);
            assertEquals(0.65f, look.intensityIn(p), 1e-6f);
            assertSame(look, MakeupLook.of(p));
            assertSame(look, MakeupLook.find(look.id));
            for (MakeupLook other : MakeupLook.values()) {
                if (other != look) assertEquals(other + " in " + look, 0f, other.intensityIn(p), 0f);
            }
        }
        assertNull(MakeupLook.of(BeautyParams.none()));
        assertEquals(0f, MakeupLook.NUDE.intensityIn(BeautyParams.none()), 0f);
    }

    @Test
    public void anotherLookReplacesTheFirst() {
        BeautyParams p = MakeupLook.DOE_EYES.apply(BeautyParams.none(), 1f);
        assertTrue("doe eyes has lenses", p.lens > 0f);
        MakeupLook.SMOKY.apply(p, 0.6f);
        assertEquals(0f, MakeupLook.DOE_EYES.intensityIn(p), 0f);
        assertEquals(0.6f, MakeupLook.SMOKY.intensityIn(p), 1e-6f);
        assertSame(MakeupLook.SMOKY, MakeupLook.of(p));
        BeautyParams want = MakeupLook.SMOKY.apply(BeautyParams.none(), 0.6f);
        assertTrue("no leftover lens or lashes", Arrays.equals(amounts(want), amounts(p)));
        assertTrue(Arrays.equals(colors(want), colors(p)));
    }

    @Test
    public void clearZeroesAmountsAndForgetsTheLook() throws IllegalAccessException {
        BeautyParams p = filled();
        MakeupLook.BERRY.apply(p, 0.9f);
        int[] cols = colors(p);
        Map<String, Object> rest = others(p);
        assertSame(p, MakeupLook.clear(p));
        for (float v : amounts(p)) assertEquals(0f, v, 0f);
        assertNull(p.makeupLook);
        assertEquals(0f, p.makeupIntensity, 0f);
        assertNull(MakeupLook.of(p));
        assertEquals(0f, MakeupLook.BERRY.intensityIn(p), 0f);
        assertTrue("colours kept", Arrays.equals(cols, colors(p)));
        assertEquals("skin, reshape, filter untouched", rest, others(p));
    }

    @Test
    public void findUnknownIsNull() {
        assertNull(MakeupLook.find("makeup_nope"));
        assertNull(MakeupLook.find(""));
        assertNull(MakeupLook.find(null));
        BeautyParams p = BeautyParams.none();
        p.makeupLook = "makeup_removed_in_a_later_version";
        assertNull(MakeupLook.of(p));
    }

    @Test
    public void idsAndLabelsAreUnique() {
        Set<String> ids = new HashSet<>(), labels = new HashSet<>();
        for (MakeupLook look : MakeupLook.values()) {
            assertTrue(look.id, look.id.startsWith("makeup_"));
            assertTrue("unique id " + look.id, ids.add(look.id));
            assertTrue("unique label " + look.label, labels.add(look.label));
            assertFalse(look.label.isEmpty());
        }
        assertEquals(11, MakeupLook.values().length);
    }

    @Test
    public void swatchColoursMatchTheTemplate() {
        for (MakeupLook look : MakeupLook.values()) {
            BeautyParams p = look.apply(BeautyParams.none(), 1f);
            assertEquals(look.name(), look.lipColor(), p.lipColor);
            assertEquals(look.name(), look.blushColor(), p.blushColor);
            assertEquals(look.name(), look.shadowColor(), p.eyeshadowColor);
            assertEquals(look.name(), look.linerColor(), p.eyelinerColor);
        }
    }
}
