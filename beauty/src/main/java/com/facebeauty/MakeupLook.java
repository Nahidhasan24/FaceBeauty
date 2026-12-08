package com.facebeauty;

/**
 * Ready-made makeup looks: lips, blush, eyeshadow, eyeliner, lashes, brows and lenses together,
 * with one strength. Unlike {@link HeroFilter} a look owns only those makeup fields, so it goes on top of
 * whatever skin, reshape and filter the user already has. They are the live panel's Makeup tab.
 * <pre>
 * MakeupLook.PARTY.apply(params, 0.8f);     // party makeup at 80, the rest of params untouched
 * MakeupLook.clear(params);                 // makeup off
 * MakeupLook.of(params);                    // PARTY (or null)
 * </pre>
 * Applying a look again with another strength re-tunes it; applying another look replaces it.
 */
public enum MakeupLook {

    /** Barely-there: nude-rose lips, a warm flush, soft brown liner. */
    NUDE("makeup_nude", "Nude", false),
    /** Pink lips with gloss, pink cheeks, a touch of mauve on the lids. */
    SOFT_PINK("makeup_soft_pink", "Soft pink", false),
    /** Coral lips, peach blush, warm golden lids. */
    CORAL("makeup_coral", "Coral", false),
    /** Bold black kajal and lashes, the rest natural. */
    KAJAL("makeup_kajal", "Kajal", false),
    /** Big, soft eyes: hazel lenses, long lashes, brown liner, pink lips. */
    DOE_EYES("makeup_doe_eyes", "Doe eyes", false),
    /** Festive: glossy berry-pink lips, mauve lids, liner, coral blush. */
    PARTY("makeup_party", "Party", false),
    /** Dark smoky lids, heavy liner and lashes, nude lips. */
    SMOKY("makeup_smoky", "Smoky", false),
    /** Deep berry lips with matching cheeks and lids. */
    BERRY("makeup_berry", "Berry", false),
    /** Bengali bride: red lips, gold lids, heavy kajal and lashes. */
    BRIDAL("makeup_bridal", "Bridal", false),
    /**
     * Men: groomed, filled brows, evened lip colour, warm cheek contour, a faint lash-line
     * tightline. Reads as no makeup.
     */
    GROOMED("makeup_groomed", "Groomed", true),
    /** Men: strong, dark, defined brows, stronger contour and deeper-set eyes. */
    SHARP("makeup_sharp", "Sharp", true);

    /** Stable id, also stored in {@link BeautyParams#makeupLook}. */
    public final String id;
    public final String label;
    /** A look for men. */
    public final boolean forMen;

    // Template at full strength. Colours are ARGB; amounts 0..1.
    private float lipstick, gloss, blush, shadow, liner, lashes, brows, lens;
    private int lipColor = 0xFFC48A7A, blushColor = 0xFFF06C8C, shadowColor = 0xFF9C6B5A,
            linerColor = 0xFF1A1414, lashColor = 0xFF100C0C, browColor = 0xFF3E2C23, lensColor = 0xFF6E4B2A;

    MakeupLook(String id, String label, boolean forMen) {
        this.id = id;
        this.label = label;
        this.forMen = forMen;
    }

    // Brow colours (BeautyCatalog.BROW_COLORS): black-brown, dark brown, brown.
    private static final int BLACK_BROWN = 0xFF2B201C, DARK_BROWN = 0xFF3E2C23, BROWN = 0xFF5A4030;

    static {
        NUDE.lips(0.35f, 0xFFC48A7A, 0.25f).blush(0.15f, 0xFFD4846A).shadow(0.20f, 0xFFC28E6E)
                .liner(0.25f, 0xFF4E342E).lashes(0.30f, 0xFF100C0C).brows(0.20f, BROWN);
        SOFT_PINK.lips(0.45f, 0xFFE05A7A, 0.35f).blush(0.30f, 0xFFF06C8C).shadow(0.18f, 0xFF8E5A7A)
                .liner(0.30f, 0xFF1A1414).lashes(0.35f, 0xFF100C0C).brows(0.25f, DARK_BROWN);
        CORAL.lips(0.50f, 0xFFFF6F61, 0.30f).blush(0.30f, 0xFFFFA07A).shadow(0.25f, 0xFFB08D57)
                .liner(0.35f, 0xFF4E342E).lashes(0.40f, 0xFF100C0C).brows(0.30f, BROWN);
        KAJAL.lips(0.25f, 0xFFC48A7A, 0.10f).shadow(0.20f, 0xFF6D4C41)
                .liner(0.90f, 0xFF1A1414).lashes(0.65f, 0xFF100C0C).brows(0.40f, BLACK_BROWN);
        DOE_EYES.lips(0.35f, 0xFFE05A7A, 0.30f).blush(0.25f, 0xFFF06C8C).shadow(0.15f, 0xFFC28E6E)
                .liner(0.40f, 0xFF4E342E).lashes(0.70f, 0xFF100C0C).lens(0.40f, 0xFF9C7A3C)
                .brows(0.30f, BROWN);
        PARTY.lips(0.55f, 0xFFD81B60, 0.45f).blush(0.30f, 0xFFFF8A80).shadow(0.45f, 0xFF8E5A7A)
                .liner(0.75f, 0xFF1A1414).lashes(0.60f, 0xFF100C0C).brows(0.45f, DARK_BROWN);
        SMOKY.lips(0.35f, 0xFFC48A7A, 0.15f).blush(0.10f, 0xFFD4846A).shadow(0.60f, 0xFF4A3B3F)
                .liner(0.85f, 0xFF1A1414).lashes(0.70f, 0xFF100C0C).brows(0.55f, BLACK_BROWN);
        BERRY.lips(0.60f, 0xFF8E244D, 0.25f).blush(0.25f, 0xFFE57373).shadow(0.35f, 0xFF8E5A7A)
                .liner(0.55f, 0xFF1A1414).lashes(0.50f, 0xFF100C0C).brows(0.40f, DARK_BROWN);
        BRIDAL.lips(0.70f, 0xFFC62828, 0.30f).blush(0.35f, 0xFFE57373).shadow(0.55f, 0xFFB08D57)
                .liner(0.95f, 0xFF1A1414).lashes(0.75f, 0xFF100C0C).brows(0.60f, BLACK_BROWN);
        // Men: low amounts in skin-near browns. Blush in a brown deepens the cheek hollow toward
        // the temple (contour); shadow deepens the lid crease; liner is a tightline, not a wing.
        // Groomed, filled brows are the main thing a men's look does.
        GROOMED.lips(0.18f, 0xFFB07A6E, 0f).blush(0.12f, 0xFFA0705A).shadow(0.12f, 0xFF6D4C41)
                .liner(0.12f, 0xFF3E2723).brows(0.45f, DARK_BROWN);
        SHARP.lips(0.22f, 0xFFA8705F, 0f).blush(0.20f, 0xFF8D5F4A).shadow(0.22f, 0xFF5D4037)
                .liner(0.22f, 0xFF2E1F1A).lashes(0.15f, 0xFF100C0C).brows(0.60f, BLACK_BROWN);
    }

    private MakeupLook lips(float amount, int color, float gloss) {
        lipstick = amount;
        lipColor = color;
        this.gloss = gloss;
        return this;
    }

    private MakeupLook blush(float amount, int color) {
        blush = amount;
        blushColor = color;
        return this;
    }

    private MakeupLook shadow(float amount, int color) {
        shadow = amount;
        shadowColor = color;
        return this;
    }

    private MakeupLook liner(float amount, int color) {
        liner = amount;
        linerColor = color;
        return this;
    }

    private MakeupLook lashes(float amount, int color) {
        lashes = amount;
        lashColor = color;
        return this;
    }

    private MakeupLook brows(float amount, int color) {
        brows = amount;
        browColor = color;
        return this;
    }

    private MakeupLook lens(float amount, int color) {
        lens = amount;
        lensColor = color;
        return this;
    }

    /**
     * Sets {@code p}'s makeup to this look at {@code intensity} (0..1) and returns {@code p}.
     * Only lips, gloss, blush, eyeshadow, eyeliner, lashes, brows and lenses change.
     */
    public BeautyParams apply(BeautyParams p, float intensity) {
        float a = Math.max(0f, Math.min(1f, intensity));
        p.lipstick = lipstick * a;
        p.lipColor = lipColor;
        p.lipGloss = gloss * a;
        p.blush = blush * a;
        p.blushColor = blushColor;
        p.eyeshadow = shadow * a;
        p.eyeshadowColor = shadowColor;
        p.eyeliner = liner * a;
        p.eyelinerColor = linerColor;
        p.eyelashes = lashes * a;
        p.eyelashColor = lashColor;
        p.brows = brows * a;
        p.browColor = browColor;
        p.lens = lens * a;
        p.lensColor = lensColor;
        p.makeupLook = id;
        p.makeupIntensity = a;
        return p;
    }

    /** Strength this look is applied at in {@code p}, or 0 if another look (or none) is. */
    public float intensityIn(BeautyParams p) {
        return id.equals(p.makeupLook) ? p.makeupIntensity : 0f;
    }

    /** Lipstick colour, for a swatch. */
    public int lipColor() {
        return lipColor;
    }

    /** Eyeshadow colour, for a swatch. */
    public int shadowColor() {
        return shadowColor;
    }

    /** Eyeliner colour, for a swatch. */
    public int linerColor() {
        return linerColor;
    }

    /** Brow colour, for a swatch. */
    public int browColor() {
        return browColor;
    }

    /** Blush colour, for a swatch. */
    public int blushColor() {
        return blushColor;
    }

    /** Makeup off: the same as {@link BeautyParams#clearMakeup()}. */
    public static BeautyParams clear(BeautyParams p) {
        return p.clearMakeup();
    }

    /** The look applied in {@code p}, or null. */
    public static MakeupLook of(BeautyParams p) {
        return p.makeupLook != null ? find(p.makeupLook) : null;
    }

    /** Look by {@link #id}, or null. */
    public static MakeupLook find(String id) {
        for (MakeupLook m : values()) if (m.id.equals(id)) return m;
        return null;
    }
}
