package com.facebeauty;

import android.graphics.Color;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Strength of every effect. Floats are 0..1 unless documented as -1..1 (two-way sliders where 0
 * is neutral); values outside are clamped at render time. Mutable on purpose so a UI can bind
 * sliders straight to fields; renderers copy it on {@code setParams}, so it is safe to keep
 * editing the same instance. {@link BeautyCatalog} describes every field for building selectors.
 *
 * <p>Besides the fields there are chainable feature sets and helpers:
 * <pre>
 * BeautyParams p = BeautyParams.natural().skinWhite(0.7f).noseSet(0.5f).eyeSet(0.6f).lipsNatural(0.5f);
 * BeautyParams bride = HeroFilter.BRIDAL.params(0.8f);          // a complete look at 80 %
 * BeautyParams half = bride.withIntensity(0.5f);                 // any look, weaker
 * BeautyParams mid = BeautyParams.lerp(p, bride, 0.3f);          // blend two looks
 * String saved = p.toJson();  BeautyParams back = BeautyParams.fromJson(saved);
 * </pre>
 */
public final class BeautyParams {

    /** Edge-preserving skin smoothing (fast guided filter, keeps eyes/brows/lips sharp). */
    public float smoothing;
    /**
     * Removes small spots, acne and red marks on facial skin (pores and fine texture stay; eyes,
     * brows, lips, nostrils and hair are never touched). Very dark spots such as moles are kept at
     * low strength, and a bindi between the brows is always kept.
     */
    public float blemish;
    /** Skin brightening, applied only to skin (face + matching neck skin) unless {@link #whiteningOverall}. */
    public float whitening;
    /**
     * Where {@link #whitening} applies: 0 = skin only (default), 1 = the whole frame ("Overall" in
     * the live panel), so the background brightens with the face.
     */
    public float whiteningOverall;
    /** Healthy pink tint on skin. */
    public float rosy;
    /** Detail/clarity on non-skin areas (eyes, brows, hair, lips) so the result stays crisp. */
    public float sharpen;

    /** Eye enlargement. */
    public float eyeEnlarge;
    /** Jaw/cheek slimming (V-line). */
    public float faceSlim;
    /** Shorter, narrower chin. */
    public float chinSlim;
    /** Narrower nose wings. */
    public float noseSlim;

    /**
     * Lip colour strength: a tint of the person's own lips toward {@link #lipColor} (hue, and
     * partly lightness), keeping their texture, lines and highlights. Where it goes is decided per
     * pixel from the frame (lip colour vs the skin around the mouth, inside a soft landmark
     * region), so it follows the real lip edge. 1 = the lips take the colour's hue fully.
     */
    public float lipstick;
    /** Lip colour as ARGB (alpha ignored). */
    public int lipColor = 0xFFC2185B;
    /** Gloss: strengthens the lips' own highlights; only visible when lipstick &gt; 0. */
    public float lipGloss;

    /** Whitens teeth while leaving tongue/gums alone. */
    public float teethWhiten;
    /** Brightens sclera and adds iris contrast. */
    public float eyeBrighten;
    /**
     * How strongly visible skin around the face (neck, ears) follows the face's whitening and
     * smoothing, so the face never looks like a mask pasted on a darker neck.
     */
    public float bodySkin = 0.7f;

    /** Blush on the cheek apples (skin pixels only, not hair falling over the cheek). */
    public float blush;
    public int blushColor = 0xFFF06C8C;
    /**
     * Eyeshadow: a soft tint (lightness kept, a little deeper for dark shades) on the lid skin,
     * strongest at the lash line and fading toward the brow. Lashes, brow hairs and the eye itself
     * are never tinted.
     */
    public float eyeshadow;
    public int eyeshadowColor = 0xFF9C6B5A;
    /**
     * Eyeliner along the upper lash line, kajal-style: the person's own lash line is darkened
     * toward {@link #eyelinerColor} and thickened a little upward onto the lid, with a soft
     * smudge right at the lash line. No painted stroke or wing.
     */
    public float eyeliner;
    public int eyelinerColor = 0xFF1A1414;
    /**
     * Fills and defines the brows: sparse gaps filled and the shape thickened slightly with a soft
     * powder in {@link #browColor}, denser toward the lower edge with a feathered tail. Real hairs
     * stay visible (they are only tinted toward the colour, never painted over). Only acts where
     * the frame shows brow hair, so the powder never lands on bare skin.
     */
    public float brows;
    /** Brow powder colour; the default dark brown suits black-brown South Asian hair. */
    public int browColor = 0xFF3E2C23;

    /** Colour look applied to the whole frame (null = none). */
    public ColorGrade grade;
    /**
     * Custom LUT image instead of {@link #grade}: a standard 512x512 (64^3) or N^2 x N strip,
     * e.g. exported from Photoshop/Resolve. Treated as immutable once set.
     */
    public android.graphics.Bitmap lut;
    /** Strength of the colour look, 0..1. */
    public float gradeStrength = 1f;

    // ---- skin tone and retouch
    /** Skin-only tint (soft light), e.g. golden, peach or porcelain. Background is untouched. */
    public int skinTint = 0xFFE8B060;
    public float skinTintAmount;
    /** Lightens and neutralises the dark/purple area under the eyes. */
    public float darkCircles;
    /** Softens the nose-to-mouth (nasolabial) folds. */
    public float smileLines;
    /** Soft highlight on nose bridge, cheekbones and chin for a 3D, dewy face. */
    public float highlight;
    /**
     * Sun-kissed tan on skin only: warmer, golden-brown and slightly deeper. The opposite of
     * {@link #whitening}; the neck follows like it does for whitening ({@link #bodySkin}).
     */
    public float tan;

    // ---- reshape (two-way fields are -1..1)
    /** Whole face slightly smaller. */
    public float faceSmall;
    /** Narrower cheekbones. */
    public float cheekbone;
    /** -1 shorter .. +1 longer chin. */
    public float chinLength;
    /** -1 lower .. +1 higher forehead. */
    public float forehead;
    /** -1 shorter .. +1 longer nose. */
    public float noseLength;
    /** -1 smaller .. +1 fuller mouth. */
    public float mouthSize;
    /** -1 closer .. +1 wider-set eyes. */
    public float eyeDistance;
    /** -1 lower .. +1 raised brows (the eyes stay where they are). */
    public float browLift;

    // ---- image (whole frame, after the colour look; all -1..1, 0 = unchanged)
    /** -1 darker .. +1 brighter (a gamma curve, so whites and blacks never clip). */
    public float brightness;
    /** -1 flatter .. +1 punchier (an S-curve, no clipping). */
    public float contrast;
    /** -1 grey .. +1 more colourful (skin is protected from turning orange). */
    public float saturation;
    /** -1 cooler (blue) .. +1 warmer (amber). */
    public float warmth;

    // ---- eyes
    /** Coloured contact lenses (iris recolour, pupil and eye whites untouched). */
    public float lens;
    public int lensColor = 0xFF6E4B2A;
    /**
     * Fuller upper lashes: the person's own lashes darkened toward {@link #eyelashColor} and
     * thickened a little (no drawn lash strokes, so nothing shows when the eye moves).
     */
    public float eyelashes;
    public int eyelashColor = 0xFF100C0C;

    // ---- template info (renderers ignore these)
    /** Id of the {@link HeroFilter} these params were built from, or null for a custom look. */
    public String preset;
    /** Intensity {@link #preset} was applied at, 0..1. */
    public float presetIntensity;
    /** Id of the {@link MakeupLook} the makeup fields were set from, or null. */
    public String makeupLook;
    /** Intensity {@link #makeupLook} was applied at, 0..1. */
    public float makeupIntensity;

    // ---- AR sticker
    /**
     * Id of the {@link Stickers} sticker drawn on every tracked face (ears, glasses, face paint) or
     * over the whole frame (grids), or null for none. Unknown ids are ignored.
     */
    public String sticker;

    public BeautyParams() {
    }

    public BeautyParams(BeautyParams other) {
        set(other);
    }

    public BeautyParams set(BeautyParams o) {
        for (FloatField f : FLOATS) f.set.set(this, f.get.get(o));
        for (ColorField c : COLORS) c.set.set(this, c.get.get(o));
        grade = o.grade != null ? o.grade.copy() : null;
        lut = o.lut;
        preset = o.preset;
        makeupLook = o.makeupLook;
        sticker = o.sticker;
        return this;
    }

    public BeautyParams copy() {
        return new BeautyParams(this);
    }

    // ------------------------------------------------------------ feature sets
    // Each set owns a few fields and writes them as (its template value x amount), so calling it
    // again with a new amount re-tunes it. Chain them on any preset; amount is 0..1.

    static final float SKIN_WHITE_WHITENING = 0.65f;
    static final float NOSE_SET_SLIM = 0.55f;
    static final float EYE_SET_LINER = 0.55f;
    static final float LIPS_NATURAL_LIPSTICK = 0.40f;
    static final float FACE_SET_SLIM = 0.35f;

    /**
     * Bright, even, fair skin that keeps a warm undertone: smoothing, whitening, porcelain tint, a
     * touch of pink, dark-circle removal, and a stronger neck match so the face is not a mask.
     */
    public BeautyParams skinWhite(float amount) {
        float a = clamp01(amount);
        smoothing = 0.55f * a;
        whitening = SKIN_WHITE_WHITENING * a;
        skinTint = 0xFFFFE4E1;
        skinTintAmount = 0.30f * a;
        rosy = 0.12f * a;
        darkCircles = 0.50f * a;
        bodySkin = 0.70f + 0.15f * a;
        return this;
    }

    /** Slimmer nose wings, a slightly lifted tip and a highlighted bridge for a sharp nose. */
    public BeautyParams noseSet(float amount) {
        float a = clamp01(amount);
        noseSlim = NOSE_SET_SLIM * a;
        noseLength = -0.10f * a;
        highlight = 0.30f * a;
        return this;
    }

    /** Big, bright eyes lined with kajal: enlarge, eye whites, black liner and fuller lashes. */
    public BeautyParams eyeSet(float amount) {
        float a = clamp01(amount);
        eyeEnlarge = 0.35f * a;
        eyeBrighten = 0.50f * a;
        eyeliner = EYE_SET_LINER * a;
        eyelinerColor = 0xFF1A1414;
        eyelashes = 0.45f * a;
        eyelashColor = 0xFF100C0C;
        return this;
    }

    /** Soft rosy-pink lips with a little gloss, slightly fuller. Keeps the real lip texture. */
    public BeautyParams lipsNatural(float amount) {
        float a = clamp01(amount);
        lipstick = LIPS_NATURAL_LIPSTICK * a;
        lipColor = 0xFFE05A7A;
        lipGloss = 0.25f * a;
        mouthSize = 0.10f * a;
        return this;
    }

    /** V-line oval face: slimmer jaw, narrower chin and cheekbones, slightly smaller face. */
    public BeautyParams faceSet(float amount) {
        float a = clamp01(amount);
        faceSlim = FACE_SET_SLIM * a;
        chinSlim = 0.30f * a;
        cheekbone = 0.15f * a;
        faceSmall = 0.15f * a;
        return this;
    }

    // How strong each set currently looks, read back from its main field (for selector sliders).

    float skinWhiteAmount() {
        return clamp01(whitening / SKIN_WHITE_WHITENING);
    }

    float noseSetAmount() {
        return clamp01(noseSlim / NOSE_SET_SLIM);
    }

    float eyeSetAmount() {
        return clamp01(eyeliner / EYE_SET_LINER);
    }

    float lipsNaturalAmount() {
        return clamp01(lipstick / LIPS_NATURAL_LIPSTICK);
    }

    float faceSetAmount() {
        return clamp01(faceSlim / FACE_SET_SLIM);
    }

    // ------------------------------------------------------------ clearing

    /**
     * Turns off skin retouch: smoothing, blemish removal, whitening, tint, tan, rosy, clarity,
     * under-eye, folds, highlight, eyes, teeth.
     */
    public BeautyParams clearSkin() {
        smoothing = blemish = whitening = skinTintAmount = tan = rosy = sharpen = 0f;
        darkCircles = smileLines = highlight = eyeBrighten = teethWhiten = 0f;
        return this;
    }

    /** Turns off every reshape effect. */
    public BeautyParams clearReshape() {
        eyeEnlarge = faceSlim = faceSmall = chinSlim = chinLength = cheekbone = 0f;
        forehead = noseSlim = noseLength = mouthSize = eyeDistance = browLift = 0f;
        return this;
    }

    /**
     * Turns off lipstick, gloss, blush, eyeshadow, eyeliner, lashes, brows and lenses (colours are
     * kept), and forgets the {@link MakeupLook}.
     */
    public BeautyParams clearMakeup() {
        lipstick = lipGloss = blush = eyeshadow = eyeliner = eyelashes = brows = lens = 0f;
        makeupLook = null;
        makeupIntensity = 0f;
        return this;
    }

    /** Resets the image adjustments: brightness, contrast, saturation and warmth. */
    public BeautyParams clearImage() {
        brightness = contrast = saturation = warmth = 0f;
        return this;
    }

    /** Removes the colour look ({@link #grade} and {@link #lut}). */
    public BeautyParams clearFilter() {
        grade = null;
        lut = null;
        return this;
    }

    // ------------------------------------------------------------ intensity and blending

    /**
     * A copy with every effect scaled by {@code intensity} (0 = nothing, 1 = unchanged), including
     * the colour look's strength. Colours and the neck match stay as they are. Handy as the one
     * "strength" slider of a whole look.
     */
    public BeautyParams withIntensity(float intensity) {
        BeautyParams zero = copy();
        for (FloatField f : FLOATS) if (f.scales) f.set.set(zero, 0f);
        zero.clearFilter(); // lerp() then fades this look in from nothing
        return lerp(zero, this, intensity);
    }

    /**
     * Blends two looks: strengths and colours mix, colour grades mix, a look that only one side has
     * fades in or out. Two different LUT images cannot mix, so the nearer one is used. Blending
     * between two different grades re-bakes the LUT for every new {@code t}; fine for a transition,
     * avoid it on every frame of a long animation on low-end phones.
     */
    public static BeautyParams lerp(BeautyParams a, BeautyParams b, float t) {
        t = clamp01(t);
        BeautyParams out = new BeautyParams();
        for (FloatField f : FLOATS) {
            float va = f.get.get(a);
            f.set.set(out, va + (f.get.get(b) - va) * t);
        }
        for (ColorField c : COLORS) c.set.set(out, BeautyCatalog.blend(c.get.get(a), c.get.get(b), t));
        out.preset = t < 0.5f ? a.preset : b.preset;
        out.makeupLook = t < 0.5f ? a.makeupLook : b.makeupLook;
        out.sticker = t < 0.5f ? a.sticker : b.sticker;

        float ea = a.lookStrength(), eb = b.lookStrength();
        BeautyParams near = t < 0.5f ? a : b;
        if (ea <= 0f && eb <= 0f) {
            out.grade = null;
            out.lut = null;
        } else if (ea <= 0f) {
            out.takeLook(b, eb * t);
        } else if (eb <= 0f) {
            out.takeLook(a, ea * (1f - t));
        } else if (a.lut == null && b.lut == null) {
            out.grade = ColorGrade.lerp(a.grade, b.grade, t);
            out.lut = null;
        } else if (a.lut == b.lut) {
            out.lut = a.lut;
        } else {
            out.takeLook(near, near.gradeStrength);
        }
        return out;
    }

    private float lookStrength() {
        return grade != null || lut != null ? gradeStrength : 0f;
    }

    /** Uses src's look at {@code strength}; a look faded to nothing is removed, not kept at 0. */
    private void takeLook(BeautyParams src, float strength) {
        if (strength <= 0f) {
            clearFilter();
            return;
        }
        grade = src.grade != null ? src.grade.copy() : null;
        lut = src.lut;
        gradeStrength = strength;
    }

    // ------------------------------------------------------------ saving

    /**
     * Every setting as JSON, for saving a user's look (prefs, server, sharing). Colours are
     * "#AARRGGBB". A custom {@link #lut} bitmap is not included; set it again after loading.
     */
    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("version", 1);
            for (FloatField f : FLOATS) o.put(f.name, Math.round(f.get.get(this) * 1000.0) / 1000.0);
            for (ColorField c : COLORS) o.put(c.name, hex(c.get.get(this)));
            if (grade != null) o.put("grade", grade.toJson());
            if (preset != null) o.put("preset", preset);
            if (makeupLook != null) o.put("makeupLook", makeupLook);
            if (sticker != null) o.put("sticker", sticker);
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Reads {@link #toJson()} output. Missing keys keep their defaults and unknown keys are ignored,
     * so looks saved by older or newer versions still load. Colours may be "#RRGGBB",
     * "#AARRGGBB" or ARGB numbers.
     *
     * @throws IllegalArgumentException if the text is not a JSON object
     */
    public static BeautyParams fromJson(String json) {
        BeautyParams p = new BeautyParams();
        try {
            JSONObject o = new JSONObject(json);
            for (FloatField f : FLOATS) if (o.has(f.name)) f.set.set(p, (float) o.getDouble(f.name));
            for (ColorField c : COLORS) if (o.has(c.name)) c.set.set(p, parseColor(o.get(c.name)));
            JSONObject g = o.optJSONObject("grade");
            p.grade = g != null ? ColorGrade.fromJson(g) : null;
            p.preset = o.isNull("preset") ? null : o.getString("preset");
            p.makeupLook = o.isNull("makeupLook") ? null : o.getString("makeupLook");
            p.sticker = o.isNull("sticker") ? null : o.getString("sticker");
        } catch (JSONException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Not a BeautyParams JSON: " + e.getMessage(), e);
        }
        return p;
    }

    static String hex(int color) {
        return String.format(Locale.US, "#%08X", color);
    }

    static int parseColor(Object v) {
        if (v instanceof Number) return (int) ((Number) v).longValue();
        return Color.parseColor(v.toString());
    }

    /** Everything off: renders the camera image unchanged. */
    public static BeautyParams none() {
        BeautyParams p = new BeautyParams();
        p.bodySkin = 0f;
        return p;
    }

    /** Subtle everyday look. */
    public static BeautyParams natural() {
        BeautyParams p = new BeautyParams();
        p.smoothing = 0.45f;
        p.whitening = 0.25f;
        p.rosy = 0.10f;
        p.sharpen = 0.30f;
        p.eyeEnlarge = 0.15f;
        p.faceSlim = 0.15f;
        p.chinSlim = 0.10f;
        p.noseSlim = 0.10f;
        p.eyeBrighten = 0.30f;
        p.teethWhiten = 0.30f;
        p.darkCircles = 0.35f;
        p.smileLines = 0.25f;
        p.grade = ColorGrade.natural();
        p.gradeStrength = 0.8f;
        return p;
    }

    /** Warm golden skin with a sun-kissed glow. */
    public static BeautyParams golden() {
        BeautyParams p = natural();
        p.smoothing = 0.55f;
        p.whitening = 0.20f;
        p.skinTint = 0xFFE8B060;
        p.skinTintAmount = 0.45f;
        p.highlight = 0.35f;
        p.grade = ColorGrade.golden();
        p.gradeStrength = 1f;
        return p;
    }

    /** Strongest skin smoothing, soft matte tone. */
    public static BeautyParams smooth() {
        BeautyParams p = natural();
        p.smoothing = 0.80f;
        p.whitening = 0.30f;
        p.sharpen = 0.20f;
        p.grade = ColorGrade.smooth();
        p.gradeStrength = 1f;
        return p;
    }

    /** Warm, luminous skin with a hint of blush. */
    public static BeautyParams glow() {
        BeautyParams p = natural();
        p.smoothing = 0.55f;
        p.whitening = 0.35f;
        p.rosy = 0.20f;
        p.blush = 0.25f;
        p.blushColor = 0xFFFF8A80;
        p.grade = ColorGrade.glow();
        p.gradeStrength = 1f;
        return p;
    }

    /** Cool, clean and bright. */
    public static BeautyParams fresh() {
        BeautyParams p = natural();
        p.smoothing = 0.45f;
        p.whitening = 0.30f;
        p.sharpen = 0.40f;
        p.eyeBrighten = 0.45f;
        p.grade = ColorGrade.fresh();
        p.gradeStrength = 1f;
        return p;
    }

    /** Pink cheeks and lips. */
    public static BeautyParams rosyLook() {
        BeautyParams p = natural();
        p.smoothing = 0.50f;
        p.whitening = 0.25f;
        p.rosy = 0.50f;
        p.blush = 0.45f;
        p.blushColor = 0xFFF06C8C;
        p.lipstick = 0.30f;
        p.lipColor = 0xFFE05A7A;
        p.lipGloss = 0.3f;
        p.grade = ColorGrade.rosy();
        p.gradeStrength = 1f;
        return p;
    }

    /** Bright porcelain skin. */
    public static BeautyParams fair() {
        BeautyParams p = natural();
        p.smoothing = 0.55f;
        p.whitening = 0.60f;
        p.rosy = 0.05f;
        p.skinTint = 0xFFFFE4E1;
        p.skinTintAmount = 0.25f;
        p.darkCircles = 0.5f;
        p.grade = ColorGrade.fair();
        p.gradeStrength = 1f;
        return p;
    }

    /** Strong social-media look: full makeup (liner, shadow, blush, lipstick). */
    public static BeautyParams glam() {
        BeautyParams p = natural();
        p.smoothing = 0.75f;
        p.whitening = 0.50f;
        p.rosy = 0.20f;
        p.sharpen = 0.40f;
        p.eyeEnlarge = 0.40f;
        p.faceSlim = 0.40f;
        p.chinSlim = 0.35f;
        p.noseSlim = 0.25f;
        p.lipstick = 0.55f;
        p.lipGloss = 0.40f;
        p.eyeBrighten = 0.50f;
        p.teethWhiten = 0.50f;
        p.blush = 0.40f;
        p.eyeshadow = 0.50f;
        p.eyeliner = 0.85f;
        p.eyelashes = 0.6f;
        p.highlight = 0.3f;
        p.darkCircles = 0.5f;
        p.grade = ColorGrade.glow();
        p.gradeStrength = 0.7f;
        return p;
    }

    boolean hasMakeup() {
        return blush > 0f || eyeshadow > 0f || eyeliner > 0f || eyelashes > 0f;
    }

    /** Brow fill is on (it has its own small mask map, drawn only then). */
    boolean hasBrows() {
        return brows > 0f;
    }

    /** Any image adjustment is on. */
    boolean hasImage() {
        return brightness != 0f || contrast != 0f || saturation != 0f || warmth != 0f;
    }

    /** Effects that need the UV region map (eye openings, under-eye, folds, highlight). */
    boolean hasRegions() {
        return darkCircles > 0f || smileLines > 0f || highlight > 0f || lens > 0f || eyeBrighten > 0f;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    // ------------------------------------------------------------ field table
    // Every float and colour field, once. set(), lerp(), withIntensity() and JSON all walk these,
    // so a new field only needs a line here.

    private static final class FloatField {
        final String name;
        /** A strength that withIntensity() scales (false for bodySkin, a ratio, and gradeStrength, which lerp() fades). */
        final boolean scales;
        final BeautyCatalog.Getter get;
        final BeautyCatalog.Setter set;

        FloatField(String name, boolean scales, BeautyCatalog.Getter get, BeautyCatalog.Setter set) {
            this.name = name;
            this.scales = scales;
            this.get = get;
            this.set = set;
        }
    }

    private static final class ColorField {
        final String name;
        final BeautyCatalog.ColorGetter get;
        final BeautyCatalog.ColorSetter set;

        ColorField(String name, BeautyCatalog.ColorGetter get, BeautyCatalog.ColorSetter set) {
            this.name = name;
            this.get = get;
            this.set = set;
        }
    }

    private static final FloatField[] FLOATS = {
            new FloatField("smoothing", true, p -> p.smoothing, (p, v) -> p.smoothing = v),
            new FloatField("blemish", true, p -> p.blemish, (p, v) -> p.blemish = v),
            new FloatField("whitening", true, p -> p.whitening, (p, v) -> p.whitening = v),
            new FloatField("whiteningOverall", false, p -> p.whiteningOverall, (p, v) -> p.whiteningOverall = v),
            new FloatField("rosy", true, p -> p.rosy, (p, v) -> p.rosy = v),
            new FloatField("sharpen", true, p -> p.sharpen, (p, v) -> p.sharpen = v),
            new FloatField("eyeEnlarge", true, p -> p.eyeEnlarge, (p, v) -> p.eyeEnlarge = v),
            new FloatField("faceSlim", true, p -> p.faceSlim, (p, v) -> p.faceSlim = v),
            new FloatField("chinSlim", true, p -> p.chinSlim, (p, v) -> p.chinSlim = v),
            new FloatField("noseSlim", true, p -> p.noseSlim, (p, v) -> p.noseSlim = v),
            new FloatField("lipstick", true, p -> p.lipstick, (p, v) -> p.lipstick = v),
            new FloatField("lipGloss", true, p -> p.lipGloss, (p, v) -> p.lipGloss = v),
            new FloatField("teethWhiten", true, p -> p.teethWhiten, (p, v) -> p.teethWhiten = v),
            new FloatField("eyeBrighten", true, p -> p.eyeBrighten, (p, v) -> p.eyeBrighten = v),
            new FloatField("bodySkin", false, p -> p.bodySkin, (p, v) -> p.bodySkin = v),
            new FloatField("blush", true, p -> p.blush, (p, v) -> p.blush = v),
            new FloatField("eyeshadow", true, p -> p.eyeshadow, (p, v) -> p.eyeshadow = v),
            new FloatField("eyeliner", true, p -> p.eyeliner, (p, v) -> p.eyeliner = v),
            new FloatField("brows", true, p -> p.brows, (p, v) -> p.brows = v),
            new FloatField("gradeStrength", false,p -> p.gradeStrength, (p, v) -> p.gradeStrength = v),
            new FloatField("skinTintAmount", true, p -> p.skinTintAmount, (p, v) -> p.skinTintAmount = v),
            new FloatField("darkCircles", true, p -> p.darkCircles, (p, v) -> p.darkCircles = v),
            new FloatField("smileLines", true, p -> p.smileLines, (p, v) -> p.smileLines = v),
            new FloatField("highlight", true, p -> p.highlight, (p, v) -> p.highlight = v),
            new FloatField("tan", true, p -> p.tan, (p, v) -> p.tan = v),
            new FloatField("brightness", true, p -> p.brightness, (p, v) -> p.brightness = v),
            new FloatField("contrast", true, p -> p.contrast, (p, v) -> p.contrast = v),
            new FloatField("saturation", true, p -> p.saturation, (p, v) -> p.saturation = v),
            new FloatField("warmth", true, p -> p.warmth, (p, v) -> p.warmth = v),
            new FloatField("faceSmall", true, p -> p.faceSmall, (p, v) -> p.faceSmall = v),
            new FloatField("cheekbone", true, p -> p.cheekbone, (p, v) -> p.cheekbone = v),
            new FloatField("chinLength", true, p -> p.chinLength, (p, v) -> p.chinLength = v),
            new FloatField("forehead", true, p -> p.forehead, (p, v) -> p.forehead = v),
            new FloatField("noseLength", true, p -> p.noseLength, (p, v) -> p.noseLength = v),
            new FloatField("mouthSize", true, p -> p.mouthSize, (p, v) -> p.mouthSize = v),
            new FloatField("eyeDistance", true, p -> p.eyeDistance, (p, v) -> p.eyeDistance = v),
            new FloatField("browLift", true, p -> p.browLift, (p, v) -> p.browLift = v),
            new FloatField("lens", true, p -> p.lens, (p, v) -> p.lens = v),
            new FloatField("eyelashes", true, p -> p.eyelashes, (p, v) -> p.eyelashes = v),
            new FloatField("presetIntensity", true, p -> p.presetIntensity, (p, v) -> p.presetIntensity = v),
            new FloatField("makeupIntensity", true, p -> p.makeupIntensity, (p, v) -> p.makeupIntensity = v),
    };

    private static final ColorField[] COLORS = {
            new ColorField("lipColor", p -> p.lipColor, (p, c) -> p.lipColor = c),
            new ColorField("blushColor", p -> p.blushColor, (p, c) -> p.blushColor = c),
            new ColorField("eyeshadowColor", p -> p.eyeshadowColor, (p, c) -> p.eyeshadowColor = c),
            new ColorField("eyelinerColor", p -> p.eyelinerColor, (p, c) -> p.eyelinerColor = c),
            new ColorField("browColor", p -> p.browColor, (p, c) -> p.browColor = c),
            new ColorField("skinTint", p -> p.skinTint, (p, c) -> p.skinTint = c),
            new ColorField("lensColor", p -> p.lensColor, (p, c) -> p.lensColor = c),
            new ColorField("eyelashColor", p -> p.eyelashColor, (p, c) -> p.eyelashColor = c),
    };
}
