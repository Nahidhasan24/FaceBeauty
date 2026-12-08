package com.facebeauty;

/**
 * Complete, ready-made looks tuned for South Asian (Bangladeshi) taste and skin tones: bright,
 * glowing skin that stays warm instead of ashy, a sharp nose, big kajal-lined eyes, a V-line face
 * and natural to bridal lips. Each is built from the feature sets on {@link BeautyParams}
 * ({@code skinWhite}, {@code noseSet}, {@code eyeSet}, {@code lipsNatural}, {@code faceSet}) plus
 * makeup and a colour look.
 * <pre>
 * view.setParams(HeroFilter.BRIDAL.params());              // full strength
 * view.setParams(HeroFilter.KAJAL.params(0.6f));           // 60 %
 * BeautyParams mine = HeroFilter.EID_GLAM.params().noseSet(0.3f);   // tweak after applying
 * </pre>
 * They also appear first in {@link BeautyPanelView}, under the "Beauty" tab.
 */
public enum HeroFilter {

    /** Light everyday polish: soft bright skin, a hint of kajal, rosy lips. */
    EVERYDAY("hero_everyday", "Everyday", "🌼"),
    /** Milky, fair skin with a pink flush and soft glow ("dudh-alta"). */
    FAIR_GLOW("hero_fair_glow", "Fair glow", "✨"),
    /** Big eyes with bold kohl liner and lashes, everything else natural. */
    KAJAL("hero_kajal", "Kajal", "🖤"),
    /** Festive glam: berry gloss lips, mauve shadow, liner, blush and highlight. */
    EID_GLAM("hero_eid_glam", "Eid glam", "🌙"),
    /** Bengali bride: golden glow, red lips, gold shadow, heavy kajal and lashes. */
    BRIDAL("hero_bridal", "Bridal", "💍");

    /** Stable id, also stored in {@link BeautyParams#preset}. */
    public final String id;
    public final String label;
    /** Short glyph (emoji) for a button. */
    public final String icon;

    HeroFilter(String id, String label, String icon) {
        this.id = id;
        this.label = label;
        this.icon = icon;
    }

    /** The look at full strength. Returns a new object; edit it freely. */
    public BeautyParams params() {
        return params(1f);
    }

    /** The look at {@code intensity} (0..1): every effect and the colour look scale together. */
    public BeautyParams params(float intensity) {
        BeautyParams p = build();
        p.preset = id;
        p.presetIntensity = 1f;
        return p.withIntensity(intensity);
    }

    /** True when {@code p} was built from this filter. */
    public boolean isAppliedTo(BeautyParams p) {
        return id.equals(p.preset);
    }

    /** Filter by {@link #id}, or null. */
    public static HeroFilter find(String id) {
        for (HeroFilter h : values()) if (h.id.equals(id)) return h;
        return null;
    }

    private BeautyParams build() {
        BeautyParams p;
        switch (this) {
            case EVERYDAY:
                p = new BeautyParams().skinWhite(0.5f).noseSet(0.4f).eyeSet(0.35f).lipsNatural(0.6f).faceSet(0.4f);
                p.sharpen = 0.30f;
                p.teethWhiten = 0.30f;
                p.smileLines = 0.25f;
                p.brows = 0.25f;
                p.grade = ColorGrade.natural();
                p.gradeStrength = 0.8f;
                return p;

            case FAIR_GLOW:
                p = new BeautyParams().skinWhite(1f).noseSet(0.5f).eyeSet(0.3f).lipsNatural(0.7f).faceSet(0.5f);
                p.rosy = 0.20f;
                p.highlight = 0.35f;
                p.blush = 0.15f;
                p.blushColor = 0xFFF06C8C;
                p.sharpen = 0.25f;
                p.teethWhiten = 0.40f;
                p.smileLines = 0.30f;
                p.brows = 0.20f;
                p.browColor = 0xFF5A4030; // brown: softer next to fair, glowing skin
                p.grade = ColorGrade.fair();
                p.gradeStrength = 0.7f;
                return p;

            case KAJAL:
                p = new BeautyParams().skinWhite(0.6f).noseSet(0.4f).eyeSet(1f).lipsNatural(0.5f).faceSet(0.4f);
                p.eyeliner = 0.90f;
                p.eyelashes = 0.60f;
                p.eyeEnlarge = 0.40f;
                p.eyeshadow = 0.20f;
                p.eyeshadowColor = 0xFF6D4C41;
                p.brows = 0.40f;
                p.browColor = 0xFF2B201C;
                p.sharpen = 0.40f;
                p.teethWhiten = 0.30f;
                p.grade = ColorGrade.natural();
                p.gradeStrength = 0.8f;
                return p;

            case EID_GLAM:
                p = new BeautyParams().skinWhite(0.8f).noseSet(0.7f).eyeSet(0.8f).faceSet(0.7f);
                p.lipstick = 0.50f;
                p.lipColor = 0xFFD81B60;
                p.lipGloss = 0.45f;
                p.mouthSize = 0.10f;
                p.blush = 0.30f;
                p.blushColor = 0xFFFF8A80;
                p.eyeshadow = 0.40f;
                p.eyeshadowColor = 0xFF8E5A7A;
                p.brows = 0.40f;
                p.highlight = 0.40f;
                p.sharpen = 0.35f;
                p.teethWhiten = 0.45f;
                p.smileLines = 0.30f;
                p.grade = ColorGrade.glow();
                p.gradeStrength = 0.7f;
                return p;

            default: // BRIDAL
                p = new BeautyParams().skinWhite(0.8f).noseSet(0.7f).eyeSet(1f).faceSet(0.6f);
                // Golden bridal glow instead of the set's porcelain tint.
                p.skinTint = 0xFFE8B060;
                p.skinTintAmount = 0.25f;
                p.eyeliner = 0.95f;
                p.eyelashes = 0.75f;
                p.eyeshadow = 0.55f;
                p.eyeshadowColor = 0xFFB08D57;
                p.lipstick = 0.70f;
                p.lipColor = 0xFFC62828;
                p.lipGloss = 0.30f;
                p.mouthSize = 0.10f;
                p.blush = 0.35f;
                p.blushColor = 0xFFE57373;
                p.brows = 0.50f;
                p.browColor = 0xFF2B201C;
                p.highlight = 0.45f;
                p.sharpen = 0.35f;
                p.teethWhiten = 0.45f;
                p.smileLines = 0.30f;
                p.grade = ColorGrade.golden();
                p.gradeStrength = 0.6f;
                return p;
        }
    }
}
