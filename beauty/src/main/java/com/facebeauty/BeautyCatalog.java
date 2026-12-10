package com.facebeauty;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Every effect the library offers, described for selector UIs: category, label, icon, slider
 * type and colour palette. {@link BeautyPanelView} is built entirely from this; apps with their
 * own UI can use it the same way:
 * <pre>
 * for (BeautyCatalog.Item item : BeautyCatalog.items(Category.RESHAPE)) {
 *     slider.setValue(item.get(params));            // -1..1 if item.bipolar, else 0..1
 *     onChange(v -> { item.set(params, v); view.setParams(params); });
 * }
 * </pre>
 */
public final class BeautyCatalog {

    public enum Category {
        /** {@link HeroFilter} looks and the feature sets (skin white, nose, eyes, lips, face). */
        HERO("Beauty"), LOOKS("Filters"), SKIN("Skin"), RESHAPE("Reshape"), EYES("Eyes"), MAKEUP("Makeup"),
        /**
         * The simple panel ({@link BeautyPanelView.Mode#SIMPLE}, the default): Beauty Level plus
         * seven capped effects. Not shown as a tab in the full panel.
         */
        SIMPLE("Beauty"),
        /** Live panel ({@link BeautyPanelView.Mode#LIVE}) skin tab: capped sliders, 0-100, incl. Tan. */
        LIVE_SKIN("Skin"),
        /** Live panel reshape tab: capped sliders, 0-100 (two-way where noted). */
        LIVE_RESHAPE("Reshape"),
        /**
         * Live panel makeup tab: one item per {@link MakeupLook}, the slider is the look's strength.
         * One look at a time; tapping another replaces it.
         */
        LIVE_MAKEUP("Makeup"),
        /** Live panel filter tab: "Origin" (no filter), then the 63 {@link ColorFilters}. */
        FILTER("Filter"),
        /**
         * Live panel image tab: brightness, contrast, saturation and warmth of the whole frame
         * (after the filter), all two-way with 0 = unchanged.
         */
        LIVE_IMAGE("Image");

        public final String label;

        Category(String label) {
            this.label = label;
        }

        /** True for the tabs of the full panel ({@link BeautyPanelView.Mode#FULL}). */
        boolean inFullPanel() {
            return ordinal() < SIMPLE.ordinal();
        }
    }

    interface Getter {
        float get(BeautyParams p);
    }

    interface Setter {
        void set(BeautyParams p, float v);
    }

    interface ColorAccess {
        int get(BeautyParams p);

        void set(BeautyParams p, int color);
    }

    /** One selectable effect. */
    public static final class Item {
        public final String id;
        public final String label;
        /** Short glyph (emoji) for the button. */
        public final String icon;
        public final Category category;
        /** Two-way slider: -1..1 with 0 = neutral. Otherwise 0..1. */
        public final boolean bipolar;
        /** Colour choices (ARGB) for colour effects, else empty. */
        public final int[] colors;
        /** For filter looks: the colour grade (null for "None"). */
        public final ColorGrade look;
        /** Suggested value when the user first taps the item. */
        public final float defaultValue;

        private final Getter getter;
        private final Setter setter;
        private final ColorAccess color;
        private final int lookTint;
        private final float lookTintAmount;
        private final String lookKey;

        private Item(String id, String label, String icon, Category category, boolean bipolar, float defaultValue,
                     int[] colors, Getter getter, Setter setter, ColorAccess color,
                     ColorGrade look, int lookTint, float lookTintAmount) {
            this.id = id;
            this.label = label;
            this.icon = icon;
            this.category = category;
            this.bipolar = bipolar;
            this.defaultValue = defaultValue;
            this.colors = colors != null ? colors : new int[0];
            this.getter = getter;
            this.setter = setter;
            this.color = color;
            this.look = look;
            this.lookTint = lookTint;
            this.lookTintAmount = lookTintAmount;
            this.lookKey = look != null ? look.key() : null;
        }

        /** A colour filter (the "Filters" or "Filter" tab): one at a time, slider = strength. */
        public boolean isLook() {
            return category == Category.LOOKS || category == Category.FILTER;
        }

        /** A whole {@link HeroFilter} look: setting it replaces every other effect. */
        public boolean isHero() {
            return HeroFilter.find(id) != null;
        }

        public boolean hasColors() {
            return colors.length > 0;
        }

        /** Current strength (filters: strength if this filter is the active one, else 0). */
        public float get(BeautyParams p) {
            if (isLook()) return isSelectedLook(p) ? (look == null ? 1f : p.gradeStrength) : 0f;
            return getter.get(p);
        }

        public void set(BeautyParams p, float v) {
            if (!isLook()) {
                setter.set(p, bipolar ? clamp(v, -1f, 1f) : clamp(v, 0f, 1f));
                return;
            }
            v = clamp(v, 0f, 1f);
            if (look == null) {
                p.grade = null;
                p.lut = null;
                p.skinTintAmount = 0f;
                return;
            }
            if (!isSelectedLook(p)) p.grade = look.copy();
            p.lut = null;
            p.gradeStrength = v;
            if (category == Category.LOOKS) {
                p.skinTint = lookTint;
                p.skinTintAmount = lookTintAmount * v;
            }
        }

        /** True when this filter is the one currently applied. */
        public boolean isSelectedLook(BeautyParams p) {
            if (!isLook()) return false;
            if (look == null) return p.grade == null && p.lut == null;
            return p.grade != null && p.lut == null && p.grade.key().equals(lookKey);
        }

        public boolean isActive(BeautyParams p) {
            return isLook() ? isSelectedLook(p) && look != null : Math.abs(get(p)) > 0.005f;
        }

        public int getColor(BeautyParams p) {
            return color != null ? color.get(p) : 0;
        }

        public void setColor(BeautyParams p, int c) {
            if (color != null) color.set(p, c);
        }

        /** Preview swatch for filter buttons: the look applied to a typical skin tone. */
        public int previewColor() {
            int skin = 0xFFD8A589;
            if (look == null) return skin;
            int c = look.applyTo(skin);
            if (lookTintAmount > 0f) c = blend(c, lookTint, lookTintAmount * 0.5f);
            return c;
        }
    }

    // ------------------------------------------------------------ palettes

    public static final int[] LIP_COLORS = {
            0xFFC62828, 0xFFD81B60, 0xFFE05A7A, 0xFFFF6F61, 0xFFC48A7A, 0xFF8E244D, 0xFF6A1B4D, 0xFFE65100};
    public static final int[] BLUSH_COLORS = {0xFFF06C8C, 0xFFFF8A80, 0xFFFFA07A, 0xFFE57373, 0xFFD4846A};
    public static final int[] SHADOW_COLORS = {
            0xFF9C6B5A, 0xFFB08D57, 0xFF8E5A7A, 0xFF6D4C41, 0xFFC28E6E, 0xFF5D6B8A};
    public static final int[] LINER_COLORS = {0xFF1A1414, 0xFF4E342E, 0xFF263B5C};
    public static final int[] LENS_COLORS = {
            0xFF6E4B2A, 0xFF9C7A3C, 0xFF8A9AA8, 0xFF4F86C6, 0xFF5E9E6E, 0xFF8E6BBF};
    public static final int[] LASH_COLORS = {0xFF100C0C, 0xFF3E2723};
    /** Brow powder: black-brown, dark brown (default), brown, soft brown, grey-black. */
    public static final int[] BROW_COLORS = {0xFF2B201C, 0xFF3E2C23, 0xFF5A4030, 0xFF7A5C4A, 0xFF3A3A3C};
    public static final int[] SKIN_TONES = {0xFFE8B060, 0xFFFFC4A8, 0xFFFFE4E1, 0xFFC68A55, 0xFFF4A7B9};

    // ------------------------------------------------------------ simple panel

    /** Item id of the Beauty Level master slider. */
    public static final String BEAUTY_LEVEL = "simple_level";
    /** Beauty Level the simple panel starts at and resets to (0..1, shown as 0-100). */
    public static final float DEFAULT_BEAUTY_LEVEL = 0.6f;

    /**
     * One simple-panel effect. Its slider shows 0-100 for 0..{@code max} of the underlying
     * parameter, so even 100 stays natural; Beauty Level L sets it to {@code full} x L.
     */
    private static final class SimpleEffect {
        final String id, label, icon;
        final float max, full;
        final Getter get;
        final Setter set;

        SimpleEffect(String id, String label, String icon, float max, float full, Getter get, Setter set) {
            this.id = id;
            this.label = label;
            this.icon = icon;
            this.max = max;
            this.full = full;
            this.get = get;
            this.set = set;
        }
    }

    // Must stay above ALL (static initialisation order). max: strongest value the slider allows;
    // full: value at Beauty Level 100 (about the strength of BeautyParams.natural()).
    private static final SimpleEffect[] SIMPLE = {
            new SimpleEffect("simple_smooth", "Smooth Skin", "✨", 0.85f, 0.55f,
                    p -> p.smoothing, (p, v) -> p.smoothing = v),
            new SimpleEffect("simple_skin_tone", "Skin Tone", "🤍", 0.60f, 0.35f,
                    p -> p.whitening, (p, v) -> p.whitening = v),
            new SimpleEffect("simple_face_slim", "Face Slim", "💎", 0.40f, 0.20f,
                    p -> p.faceSlim, (p, v) -> p.faceSlim = v),
            new SimpleEffect("simple_big_eyes", "Big Eyes", "👁", 0.35f, 0.18f,
                    p -> p.eyeEnlarge, (p, v) -> p.eyeEnlarge = v),
            new SimpleEffect("simple_nose_slim", "Nose Slim", "👃", 0.40f, 0.18f,
                    p -> p.noseSlim, (p, v) -> p.noseSlim = v),
            new SimpleEffect("simple_bright_eyes", "Bright Eyes", "✦", 0.70f, 0.40f,
                    p -> p.eyeBrighten, (p, v) -> p.eyeBrighten = v),
            new SimpleEffect("simple_teeth", "Teeth Whitening", "😁", 0.80f, 0.40f,
                    p -> p.teethWhiten, (p, v) -> p.teethWhiten = v),
    };

    /**
     * Everything off except the seven simple effects at Beauty Level {@code level} (0..1). This is
     * what the simple panel starts with and what its reset button restores.
     */
    public static BeautyParams beautyLevel(float level) {
        BeautyParams p = BeautyParams.none();
        applyBeautyLevel(p, level);
        return p;
    }

    /** Sets the seven simple effects of {@code p} to Beauty Level {@code level}; others untouched. */
    public static void applyBeautyLevel(BeautyParams p, float level) {
        float l = clamp(level, 0f, 1f);
        for (SimpleEffect e : SIMPLE) e.set.set(p, e.full * l);
    }

    /**
     * Beauty Level shown for {@code p}: the mean of each simple effect relative to its Level-100
     * strength, so it is exact after {@link #applyBeautyLevel} and a fair summary after the user
     * fine-tunes single effects.
     */
    public static float beautyLevelOf(BeautyParams p) {
        float sum = 0f;
        for (SimpleEffect e : SIMPLE) sum += clamp(e.get.get(p) / e.full, 0f, 1f);
        return sum / SIMPLE.length;
    }

    private static final List<Item> ALL = build();

    private BeautyCatalog() {
    }

    public static List<Item> all() {
        return ALL;
    }

    public static List<Item> items(Category category) {
        List<Item> out = new ArrayList<>();
        for (Item i : ALL) if (i.category == category) out.add(i);
        return Collections.unmodifiableList(out);
    }

    public static Item find(String id) {
        for (Item i : ALL) if (i.id.equals(id)) return i;
        return null;
    }

    private static List<Item> build() {
        List<Item> l = new ArrayList<>();

        // Hero looks (the slider is the look's intensity), then the feature sets they are made of.
        Category h = Category.HERO;
        for (HeroFilter hero : HeroFilter.values()) {
            slider(l, hero.id, hero.label, hero.icon, h, 0.8f,
                    p -> hero.isAppliedTo(p) ? p.presetIntensity : 0f, (p, v) -> p.set(hero.params(v)));
        }
        slider(l, "set_skin_white", "Skin white", "🤍", h, 0.6f, BeautyParams::skinWhiteAmount, BeautyParams::skinWhite);
        slider(l, "set_nose", "Nose set", "👃", h, 0.6f, BeautyParams::noseSetAmount, BeautyParams::noseSet);
        slider(l, "set_eyes", "Eye set", "👁", h, 0.6f, BeautyParams::eyeSetAmount, BeautyParams::eyeSet);
        slider(l, "set_lips_natural", "Lips natural", "💋", h, 0.6f,
                BeautyParams::lipsNaturalAmount, BeautyParams::lipsNatural);
        slider(l, "set_face", "Face V-line", "💎", h, 0.6f, BeautyParams::faceSetAmount, BeautyParams::faceSet);

        // Filters: colour grade + matching skin tone, one slider for strength.
        look(l, "look_none", "None", null, 0, 0f);
        look(l, "look_natural", "Natural", ColorGrade.natural(), 0, 0f);
        look(l, "look_white", "White", ColorGrade.fair(), 0xFFFFE4E1, 0.30f);
        look(l, "look_golden", "Golden", ColorGrade.golden(), 0xFFE8B060, 0.45f);
        look(l, "look_smooth", "Silky", ColorGrade.smooth(), 0xFFFFE0D0, 0.15f);
        look(l, "look_glow", "Glow", ColorGrade.glow(), 0xFFFFC8A0, 0.20f);
        look(l, "look_fresh", "Fresh", ColorGrade.fresh(), 0, 0f);
        look(l, "look_rosy", "Rosy", ColorGrade.rosy(), 0xFFF4A7B9, 0.30f);
        look(l, "look_peach", "Peach", ColorGrade.peach(), 0xFFFFC4A8, 0.30f);
        look(l, "look_milk", "Milk", ColorGrade.milk(), 0xFFFFF0EA, 0.25f);
        look(l, "look_bronze", "Bronze", ColorGrade.bronze(), 0xFFC68A55, 0.40f);
        look(l, "look_mono", "Mono", ColorGrade.mono(), 0, 0f);

        Category s = Category.SKIN;
        slider(l, "smooth", "Smooth", "✨", s, 0.5f, p -> p.smoothing, (p, v) -> p.smoothing = v);
        slider(l, "blemish", "Blemish", "🩹", s, 0.6f, p -> p.blemish, (p, v) -> p.blemish = v);
        slider(l, "whiten", "Whiten", "🤍", s, 0.35f, p -> p.whitening, (p, v) -> p.whitening = v);
        color(l, "skin_tone", "Skin tone", "🎨", s, 0.35f, SKIN_TONES,
                p -> p.skinTintAmount, (p, v) -> p.skinTintAmount = v,
                p -> p.skinTint, (p, c) -> p.skinTint = c);
        slider(l, "rosy", "Rosy", "🌸", s, 0.3f, p -> p.rosy, (p, v) -> p.rosy = v);
        slider(l, "tan", "Tan", "☀", s, 0.4f, p -> p.tan, (p, v) -> p.tan = v);
        slider(l, "clarity", "Clarity", "🔍", s, 0.3f, p -> p.sharpen, (p, v) -> p.sharpen = v);
        slider(l, "dark_circles", "Dark circles", "🌙", s, 0.5f, p -> p.darkCircles, (p, v) -> p.darkCircles = v);
        slider(l, "smile_lines", "Smile lines", "〰", s, 0.4f, p -> p.smileLines, (p, v) -> p.smileLines = v);
        slider(l, "highlight", "Highlight", "💡", s, 0.35f, p -> p.highlight, (p, v) -> p.highlight = v);
        slider(l, "neck", "Neck match", "👤", s, 0.7f, p -> p.bodySkin, (p, v) -> p.bodySkin = v);

        Category r = Category.RESHAPE;
        slider(l, "big_eyes", "Big eyes", "👁", r, 0.3f, p -> p.eyeEnlarge, (p, v) -> p.eyeEnlarge = v);
        slider(l, "slim_face", "Slim face", "💎", r, 0.3f, p -> p.faceSlim, (p, v) -> p.faceSlim = v);
        slider(l, "small_face", "Small face", "🙂", r, 0.3f, p -> p.faceSmall, (p, v) -> p.faceSmall = v);
        slider(l, "small_chin", "V chin", "🔻", r, 0.3f, p -> p.chinSlim, (p, v) -> p.chinSlim = v);
        bipolar(l, "chin_length", "Chin length", "↕", r, p -> p.chinLength, (p, v) -> p.chinLength = v);
        slider(l, "cheekbones", "Cheekbones", "◇", r, 0.3f, p -> p.cheekbone, (p, v) -> p.cheekbone = v);
        bipolar(l, "forehead", "Forehead", "⬆", r, p -> p.forehead, (p, v) -> p.forehead = v);
        slider(l, "slim_nose", "Slim nose", "👃", r, 0.3f, p -> p.noseSlim, (p, v) -> p.noseSlim = v);
        bipolar(l, "nose_length", "Nose length", "↧", r, p -> p.noseLength, (p, v) -> p.noseLength = v);
        bipolar(l, "mouth", "Mouth", "👄", r, p -> p.mouthSize, (p, v) -> p.mouthSize = v);
        bipolar(l, "eye_distance", "Eye distance", "↔", r, p -> p.eyeDistance, (p, v) -> p.eyeDistance = v);
        bipolar(l, "brow_lift", "Brow lift", "⤴", r, p -> p.browLift, (p, v) -> p.browLift = v);

        Category e = Category.EYES;
        slider(l, "eyes_big", "Big eyes", "👁", e, 0.3f, p -> p.eyeEnlarge, (p, v) -> p.eyeEnlarge = v);
        slider(l, "bright_eyes", "Bright eyes", "✦", e, 0.5f, p -> p.eyeBrighten, (p, v) -> p.eyeBrighten = v);
        slider(l, "eyes_dark_circles", "Dark circles", "🌙", e, 0.5f, p -> p.darkCircles, (p, v) -> p.darkCircles = v);
        color(l, "lenses", "Lenses", "🔵", e, 0.6f, LENS_COLORS,
                p -> p.lens, (p, v) -> p.lens = v, p -> p.lensColor, (p, c) -> p.lensColor = c);
        color(l, "lashes", "Lashes", "🪶", e, 0.6f, LASH_COLORS,
                p -> p.eyelashes, (p, v) -> p.eyelashes = v, p -> p.eyelashColor, (p, c) -> p.eyelashColor = c);
        color(l, "eye_liner", "Eyeliner", "✒", e, 0.7f, LINER_COLORS,
                p -> p.eyeliner, (p, v) -> p.eyeliner = v, p -> p.eyelinerColor, (p, c) -> p.eyelinerColor = c);
        color(l, "eye_shadow", "Eyeshadow", "🎨", e, 0.5f, SHADOW_COLORS,
                p -> p.eyeshadow, (p, v) -> p.eyeshadow = v, p -> p.eyeshadowColor, (p, c) -> p.eyeshadowColor = c);

        Category m = Category.MAKEUP;
        color(l, "lipstick", "Lipstick", "💄", m, 0.5f, LIP_COLORS,
                p -> p.lipstick, (p, v) -> p.lipstick = v, p -> p.lipColor, (p, c) -> p.lipColor = c);
        slider(l, "gloss", "Gloss", "💧", m, 0.4f, p -> p.lipGloss, (p, v) -> p.lipGloss = v);
        color(l, "blush", "Blush", "🍑", m, 0.4f, BLUSH_COLORS,
                p -> p.blush, (p, v) -> p.blush = v, p -> p.blushColor, (p, c) -> p.blushColor = c);
        color(l, "shadow", "Eyeshadow", "🎨", m, 0.5f, SHADOW_COLORS,
                p -> p.eyeshadow, (p, v) -> p.eyeshadow = v, p -> p.eyeshadowColor, (p, c) -> p.eyeshadowColor = c);
        color(l, "liner", "Eyeliner", "✒", m, 0.7f, LINER_COLORS,
                p -> p.eyeliner, (p, v) -> p.eyeliner = v, p -> p.eyelinerColor, (p, c) -> p.eyelinerColor = c);
        color(l, "makeup_lashes", "Lashes", "🪶", m, 0.6f, LASH_COLORS,
                p -> p.eyelashes, (p, v) -> p.eyelashes = v, p -> p.eyelashColor, (p, c) -> p.eyelashColor = c);
        color(l, "brows", "Brows", "⌒", m, 0.5f, BROW_COLORS,
                p -> p.brows, (p, v) -> p.brows = v, p -> p.browColor, (p, c) -> p.browColor = c);
        slider(l, "teeth", "Teeth", "😁", m, 0.5f, p -> p.teethWhiten, (p, v) -> p.teethWhiten = v);

        // Simple panel: Beauty Level first, then the seven effects, each scaled to its safe max.
        Category q = Category.SIMPLE;
        slider(l, BEAUTY_LEVEL, "Beauty Level", "⭐", q, DEFAULT_BEAUTY_LEVEL,
                BeautyCatalog::beautyLevelOf, BeautyCatalog::applyBeautyLevel);
        for (SimpleEffect fx : SIMPLE) {
            slider(l, fx.id, fx.label, fx.icon, q, fx.full / fx.max,
                    p -> clamp(fx.get.get(p) / fx.max, 0f, 1f), (p, v) -> fx.set.set(p, v * fx.max));
        }

        // Live panel. Slider 100 = the cap (max), so every effect stays natural at full.
        Category ls = Category.LIVE_SKIN;
        capped(l, "live_smooth", "Fine smooth", "✨", ls, 0.7f, 0.85f, false,
                p -> p.smoothing, (p, v) -> p.smoothing = v);
        capped(l, "live_blemish", "Acne", "🩹", ls, 0.6f, 0.90f, false,
                p -> p.blemish, (p, v) -> p.blemish = v);
        capped(l, LIVE_WHITEN, "Whiten", "🤍", ls, 0.5f, 0.60f, false,
                p -> p.whitening, (p, v) -> p.whitening = v);
        capped(l, "live_ruddy", "Ruddy", "🌸", ls, 0.5f, 0.60f, false, p -> p.rosy, (p, v) -> p.rosy = v);
        capped(l, "live_tan", "Tan", "☀", ls, 0.5f, 0.8f, false, p -> p.tan, (p, v) -> p.tan = v);
        capped(l, "live_clarity", "Clarity", "🔍", ls, 0.5f, 0.60f, false,
                p -> p.sharpen, (p, v) -> p.sharpen = v);
        capped(l, "live_face_3d", "Face 3D", "◇", ls, 0.5f, 0.60f, false,
                p -> p.highlight, (p, v) -> p.highlight = v);
        capped(l, "live_eye_brighten", "Eye brighten", "✦", ls, 0.5f, 0.70f, false,
                p -> p.eyeBrighten, (p, v) -> p.eyeBrighten = v);
        capped(l, "live_tooth_whiten", "Tooth whiten", "😁", ls, 0.5f, 0.80f, false,
                p -> p.teethWhiten, (p, v) -> p.teethWhiten = v);
        capped(l, "live_dark_circles", "Dark circles", "🌙", ls, 0.5f, 0.80f, false,
                p -> p.darkCircles, (p, v) -> p.darkCircles = v);
        capped(l, "live_wrinkles", "Wrinkles", "〰", ls, 0.5f, 0.70f, false,
                p -> p.smileLines, (p, v) -> p.smileLines = v);
        capped(l, "live_brows", "Brows", "⌒", ls, 0.5f, 0.80f, false, p -> p.brows, (p, v) -> p.brows = v);

        Category lr = Category.LIVE_RESHAPE;
        capped(l, "live_cheek_thin", "Cheek thin", "💎", lr, 0.4f, 0.5f, false,
                p -> p.faceSlim, (p, v) -> p.faceSlim = v);
        capped(l, "live_v_face", "V face", "🔻", lr, 0.4f, 0.5f, false, p -> p.chinSlim, (p, v) -> p.chinSlim = v);
        capped(l, "live_cheek_small", "Cheek small", "🙂", lr, 0.4f, 0.5f, false,
                p -> p.faceSmall, (p, v) -> p.faceSmall = v);
        capped(l, "live_cheekbones", "Cheekbones", "◇", lr, 0.4f, 0.5f, false,
                p -> p.cheekbone, (p, v) -> p.cheekbone = v);
        capped(l, "live_eye_enlarge", "Eye enlarge", "👁", lr, 0.4f, 0.5f, false,
                p -> p.eyeEnlarge, (p, v) -> p.eyeEnlarge = v);
        capped(l, "live_chin", "Chin", "↕", lr, 0f, 0.5f, true, p -> p.chinLength, (p, v) -> p.chinLength = v);
        capped(l, "live_forehead", "Forehead", "⬆", lr, 0f, 0.5f, true, p -> p.forehead, (p, v) -> p.forehead = v);
        capped(l, "live_nose_thin", "Nose thin", "👃", lr, 0.4f, 0.5f, false,
                p -> p.noseSlim, (p, v) -> p.noseSlim = v);
        capped(l, "live_nose_long", "Nose long", "↧", lr, 0f, 0.5f, true,
                p -> p.noseLength, (p, v) -> p.noseLength = v);
        capped(l, "live_mouth", "Mouth", "👄", lr, 0f, 0.5f, true, p -> p.mouthSize, (p, v) -> p.mouthSize = v);
        capped(l, "live_eye_space", "Eye space", "↔", lr, 0f, 0.5f, true,
                p -> p.eyeDistance, (p, v) -> p.eyeDistance = v);
        capped(l, "live_brow_lift", "Brow lift", "⤴", lr, 0f, 0.5f, true,
                p -> p.browLift, (p, v) -> p.browLift = v);

        // Whole makeup looks. A look owns only the makeup fields, so it stacks on skin and filter;
        // the panel draws each button as a swatch of the look's colours, hence no icon.
        for (MakeupLook look : MakeupLook.values()) {
            l.add(new Item(look.id, look.label, "", Category.LIVE_MAKEUP, false, 0.8f, null,
                    look::intensityIn, (p, v) -> look.apply(p, v), null, null, 0, 0f));
        }

        filter(l, FILTER_ORIGIN, "Origin", null);
        for (ColorFilters.Filter f : ColorFilters.all()) filter(l, f.id, f.label, f.grade());

        // Image adjustments: two-way, 0 = unchanged (the engine curves never clip at +-1).
        Category li = Category.LIVE_IMAGE;
        capped(l, "live_brightness", "Brightness", "☼", li, 0f, 1f, true,
                p -> p.brightness, (p, v) -> p.brightness = v);
        capped(l, "live_contrast", "Contrast", "◐", li, 0f, 1f, true, p -> p.contrast, (p, v) -> p.contrast = v);
        capped(l, "live_saturation", "Saturation", "🎨", li, 0f, 1f, true,
                p -> p.saturation, (p, v) -> p.saturation = v);
        capped(l, "live_warmth", "Warmth", "🌡", li, 0f, 1f, true, p -> p.warmth, (p, v) -> p.warmth = v);
        return Collections.unmodifiableList(l);
    }

    // ------------------------------------------------------------ live panel

    /** Item id of the live panel's Whiten slider (it has the Overall / Skin switch). */
    public static final String LIVE_WHITEN = "live_whiten";
    /** Item id of "Origin" (no filter) in {@link Category#FILTER}. */
    public static final String FILTER_ORIGIN = "filter_origin";
    /** The filter the live panel starts with and Recover returns to. */
    public static final String LIVE_DEFAULT_FILTER = "filter_pink6";
    /**
     * Strength of {@link #LIVE_DEFAULT_FILTER} in the default look (and when it is picked again).
     * Live-streaming beauty panels run this pink filter at full strength; 0.7 gives most of that
     * bright pink-white look while grey or sallow skin does not turn lavender.
     */
    public static final float LIVE_DEFAULT_FILTER_STRENGTH = 0.7f;

    /**
     * What the live panel ({@link BeautyPanelView.Mode#LIVE}) starts with and Recover restores:
     * Fine smooth 70, Whiten 30 (Overall), Ruddy 35 and the Pink 6 filter at 70; everything else
     * off.
     */
    public static BeautyParams liveDefaults() {
        BeautyParams p = BeautyParams.none();
        find("live_smooth").set(p, 0.70f);
        find(LIVE_WHITEN).set(p, 0.30f);
        p.whiteningOverall = 1f;
        find("live_ruddy").set(p, 0.35f);
        find(LIVE_DEFAULT_FILTER).set(p, LIVE_DEFAULT_FILTER_STRENGTH);
        return p;
    }

    /** Slider -1..1 or 0..1 maps to the parameter times {@code max}. */
    private static void capped(List<Item> l, String id, String label, String icon, Category c, float def,
                               float max, boolean bipolar, Getter g, Setter s) {
        float lo = bipolar ? -1f : 0f;
        l.add(new Item(id, label, icon, c, bipolar, def, null,
                p -> clamp(g.get(p) / max, lo, 1f), (p, v) -> s.set(p, v * max), null, null, 0, 0f));
    }

    private static void filter(List<Item> l, String id, String label, ColorGrade grade) {
        float def = grade == null ? 0f
                : id.equals(LIVE_DEFAULT_FILTER) ? LIVE_DEFAULT_FILTER_STRENGTH : ColorFilters.DEFAULT_STRENGTH;
        l.add(new Item(id, label, "", Category.FILTER, false, def,
                null, null, null, null, grade, 0, 0f));
    }

    private static void look(List<Item> l, String id, String label, ColorGrade grade, int tint, float tintAmount) {
        l.add(new Item(id, label, "", Category.LOOKS, false, grade == null ? 0f : 0.8f, null,
                null, null, null, grade, tint, tintAmount));
    }

    private static void slider(List<Item> l, String id, String label, String icon, Category c, float def,
                               Getter g, Setter s) {
        l.add(new Item(id, label, icon, c, false, def, null, g, s, null, null, 0, 0f));
    }

    private static void bipolar(List<Item> l, String id, String label, String icon, Category c,
                                Getter g, Setter s) {
        l.add(new Item(id, label, icon, c, true, 0f, null, g, s, null, null, 0, 0f));
    }

    private static void color(List<Item> l, String id, String label, String icon, Category c, float def,
                              int[] colors, Getter g, Setter s, ColorGetter colorGet, ColorSetter colorSet) {
        ColorAccess access = new ColorAccess() {
            @Override
            public int get(BeautyParams p) {
                return colorGet.get(p);
            }

            @Override
            public void set(BeautyParams p, int color) {
                colorSet.set(p, color);
            }
        };
        l.add(new Item(id, label, icon, c, false, def, Arrays.copyOf(colors, colors.length), g, s, access,
                null, 0, 0f));
    }

    interface ColorGetter {
        int get(BeautyParams p);
    }

    interface ColorSetter {
        void set(BeautyParams p, int color);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static int blend(int a, int b, float t) {
        int r = Math.round((a >> 16 & 0xFF) * (1 - t) + (b >> 16 & 0xFF) * t);
        int g = Math.round((a >> 8 & 0xFF) * (1 - t) + (b >> 8 & 0xFF) * t);
        int bl = Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }
}
