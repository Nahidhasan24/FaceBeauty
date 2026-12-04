package com.facebeauty;

import android.graphics.Bitmap;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Locale;

/**
 * A colour "look" (white balance, tone, saturation, split toning). It is baked into a 32x32x32
 * LUT once and applied on the GPU with one texture lookup per pixel, so any grade costs the same.
 * All values are roughly -1..1 (0 = neutral) unless noted.
 */
public final class ColorGrade {

    static final int LUT_N = 32;
    static final int LUT_COLS = 8;

    /** Brightness in stops. */
    public float exposure;
    public float contrast;
    public float saturation;
    /** Saturation boost that favours muted colours (keeps skin from going orange). */
    public float vibrance;
    /** Cool (-) to warm (+). */
    public float temperature;
    /** Green (-) to magenta (+). */
    public float tint;
    /** 0..1, soft lift of highlights for a luminous look. */
    public float glow;
    /** 0..1, raised blacks for a soft matte look. */
    public float fade;
    /** 0..1, strength of the shadow/highlight colours below. */
    public float splitTone;
    public int shadowColor = 0xFF808080;
    public int highlightColor = 0xFF808080;
    /**
     * Optional tone curve per channel, applied right after saturation/vibrance: output values at
     * evenly spaced inputs 0..1 (at least 2 points, monotone cubic between them). Null = straight
     * line. The {@link ColorFilters} looks are built from these.
     */
    public float[] curveR, curveG, curveB;

    public ColorGrade copy() {
        ColorGrade g = new ColorGrade();
        g.exposure = exposure;
        g.contrast = contrast;
        g.saturation = saturation;
        g.vibrance = vibrance;
        g.temperature = temperature;
        g.tint = tint;
        g.glow = glow;
        g.fade = fade;
        g.splitTone = splitTone;
        g.shadowColor = shadowColor;
        g.highlightColor = highlightColor;
        g.curveR = curveR != null ? curveR.clone() : null;
        g.curveG = curveG != null ? curveG.clone() : null;
        g.curveB = curveB != null ? curveB.clone() : null;
        return g;
    }

    /** Mix of two grades: t = 0 gives {@code a}, 1 gives {@code b}. */
    public static ColorGrade lerp(ColorGrade a, ColorGrade b, float t) {
        t = clamp01(t);
        ColorGrade g = new ColorGrade();
        g.exposure = a.exposure + (b.exposure - a.exposure) * t;
        g.contrast = a.contrast + (b.contrast - a.contrast) * t;
        g.saturation = a.saturation + (b.saturation - a.saturation) * t;
        g.vibrance = a.vibrance + (b.vibrance - a.vibrance) * t;
        g.temperature = a.temperature + (b.temperature - a.temperature) * t;
        g.tint = a.tint + (b.tint - a.tint) * t;
        g.glow = a.glow + (b.glow - a.glow) * t;
        g.fade = a.fade + (b.fade - a.fade) * t;
        g.splitTone = a.splitTone + (b.splitTone - a.splitTone) * t;
        g.shadowColor = BeautyCatalog.blend(a.shadowColor, b.shadowColor, t);
        g.highlightColor = BeautyCatalog.blend(a.highlightColor, b.highlightColor, t);
        g.curveR = lerpCurve(a.curveR, b.curveR, t);
        g.curveG = lerpCurve(a.curveG, b.curveG, t);
        g.curveB = lerpCurve(a.curveB, b.curveB, t);
        return g;
    }

    /** Point-wise mix of two curves (null = straight line); resampled if their lengths differ. */
    private static float[] lerpCurve(float[] a, float[] b, float t) {
        if (a == null && b == null) return null;
        int n = Math.max(a != null ? a.length : 0, b != null ? b.length : 0);
        float[] out = new float[n];
        float[] ma = a != null ? slopes(a) : null;
        float[] mb = b != null ? slopes(b) : null;
        for (int i = 0; i < n; i++) {
            float x = i / (n - 1f);
            float va = a != null ? curve(a, ma, x) : x;
            float vb = b != null ? curve(b, mb, x) : x;
            out[i] = va + (vb - va) * t;
        }
        return out;
    }

    JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("exposure", round(exposure));
        o.put("contrast", round(contrast));
        o.put("saturation", round(saturation));
        o.put("vibrance", round(vibrance));
        o.put("temperature", round(temperature));
        o.put("tint", round(tint));
        o.put("glow", round(glow));
        o.put("fade", round(fade));
        o.put("splitTone", round(splitTone));
        o.put("shadowColor", BeautyParams.hex(shadowColor));
        o.put("highlightColor", BeautyParams.hex(highlightColor));
        putCurve(o, "curveR", curveR);
        putCurve(o, "curveG", curveG);
        putCurve(o, "curveB", curveB);
        return o;
    }

    private static void putCurve(JSONObject o, String name, float[] c) throws JSONException {
        if (c == null) return;
        JSONArray a = new JSONArray();
        for (float v : c) a.put(round(v));
        o.put(name, a);
    }

    private static float[] getCurve(JSONObject o, String name) throws JSONException {
        JSONArray a = o.optJSONArray(name);
        if (a == null || a.length() < 2) return null;
        float[] c = new float[a.length()];
        for (int i = 0; i < c.length; i++) c[i] = (float) a.getDouble(i);
        return c;
    }

    static ColorGrade fromJson(JSONObject o) throws JSONException {
        ColorGrade g = new ColorGrade();
        g.exposure = (float) o.optDouble("exposure", 0);
        g.contrast = (float) o.optDouble("contrast", 0);
        g.saturation = (float) o.optDouble("saturation", 0);
        g.vibrance = (float) o.optDouble("vibrance", 0);
        g.temperature = (float) o.optDouble("temperature", 0);
        g.tint = (float) o.optDouble("tint", 0);
        g.glow = (float) o.optDouble("glow", 0);
        g.fade = (float) o.optDouble("fade", 0);
        g.splitTone = (float) o.optDouble("splitTone", 0);
        if (o.has("shadowColor")) g.shadowColor = BeautyParams.parseColor(o.get("shadowColor"));
        if (o.has("highlightColor")) g.highlightColor = BeautyParams.parseColor(o.get("highlightColor"));
        g.curveR = getCurve(o, "curveR");
        g.curveG = getCurve(o, "curveG");
        g.curveB = getCurve(o, "curveB");
        return g;
    }

    private static double round(float v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    // ------------------------------------------------------------ looks

    public static ColorGrade natural() {
        ColorGrade g = new ColorGrade();
        g.temperature = 0.05f;
        g.vibrance = 0.10f;
        g.contrast = 0.03f;
        return g;
    }

    /** Soft, low-contrast. */
    public static ColorGrade smooth() {
        ColorGrade g = new ColorGrade();
        g.contrast = -0.08f;
        g.saturation = -0.05f;
        g.fade = 0.25f;
        g.glow = 0.15f;
        return g;
    }

    /** Warm and luminous. */
    public static ColorGrade glow() {
        ColorGrade g = new ColorGrade();
        g.exposure = 0.10f;
        g.glow = 0.55f;
        g.temperature = 0.10f;
        g.vibrance = 0.15f;
        g.fade = 0.08f;
        g.splitTone = 0.25f;
        g.highlightColor = 0xFFFFC8A0;
        return g;
    }

    /** Cool, clean and bright. */
    public static ColorGrade fresh() {
        ColorGrade g = new ColorGrade();
        g.exposure = 0.06f;
        g.temperature = -0.14f;
        g.vibrance = 0.25f;
        g.saturation = 0.05f;
        g.contrast = 0.06f;
        g.splitTone = 0.2f;
        g.shadowColor = 0xFF6A8CA8;
        return g;
    }

    /** Pink, romantic. */
    public static ColorGrade rosy() {
        ColorGrade g = new ColorGrade();
        g.tint = 0.18f;
        g.temperature = 0.04f;
        g.glow = 0.2f;
        g.splitTone = 0.3f;
        g.highlightColor = 0xFFFFB6C8;
        return g;
    }

    /** Bright, low-saturation porcelain skin. */
    public static ColorGrade fair() {
        ColorGrade g = new ColorGrade();
        g.exposure = 0.14f;
        g.saturation = -0.14f;
        g.temperature = -0.05f;
        g.glow = 0.25f;
        g.contrast = -0.03f;
        return g;
    }

    /** Warm honey-gold, lifted highlights. */
    public static ColorGrade golden() {
        ColorGrade g = new ColorGrade();
        g.temperature = 0.22f;
        g.tint = 0.03f;
        g.glow = 0.35f;
        g.vibrance = 0.12f;
        g.contrast = 0.04f;
        g.splitTone = 0.35f;
        g.highlightColor = 0xFFFFD27A;
        g.shadowColor = 0xFF8A6A50;
        return g;
    }

    /** Soft peach-pink, airy. */
    public static ColorGrade peach() {
        ColorGrade g = new ColorGrade();
        g.exposure = 0.08f;
        g.temperature = 0.08f;
        g.tint = 0.10f;
        g.fade = 0.18f;
        g.glow = 0.25f;
        g.splitTone = 0.3f;
        g.highlightColor = 0xFFFFC4A8;
        return g;
    }

    /** Milky soft white, low contrast. */
    public static ColorGrade milk() {
        ColorGrade g = new ColorGrade();
        g.exposure = 0.16f;
        g.contrast = -0.10f;
        g.saturation = -0.18f;
        g.fade = 0.30f;
        g.glow = 0.30f;
        return g;
    }

    /** Deep warm bronze, richer contrast. */
    public static ColorGrade bronze() {
        ColorGrade g = new ColorGrade();
        g.exposure = -0.04f;
        g.temperature = 0.28f;
        g.contrast = 0.12f;
        g.vibrance = 0.10f;
        g.splitTone = 0.4f;
        g.shadowColor = 0xFF6A4A3A;
        g.highlightColor = 0xFFFFC890;
        return g;
    }

    /** Classic black and white. */
    public static ColorGrade mono() {
        ColorGrade g = new ColorGrade();
        g.saturation = -1f;
        g.contrast = 0.12f;
        return g;
    }

    /** Applies the grade to one colour (for UI previews). */
    public int applyTo(int argb) {
        return new Prepared(this).apply(argb);
    }

    /**
     * A copy of {@code src} with the grade applied at {@code strength} (0..1), the same way the
     * renderer mixes it. For thumbnails and previews; costs about one pass of math per pixel, so
     * keep the bitmap small or call it off the main thread.
     */
    public Bitmap applyTo(Bitmap src, float strength) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        Prepared p = new Prepared(this);
        float s = clamp01(strength);
        for (int i = 0; i < px.length; i++) {
            int a = px[i];
            int b = p.apply(a);
            px[i] = (a & 0xFF000000) | (mix8(a >> 16, b >> 16, s) << 16) | (mix8(a >> 8, b >> 8, s) << 8)
                    | mix8(a, b, s);
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    private static int mix8(int a, int b, float t) {
        a &= 0xFF;
        b &= 0xFF;
        return Math.round(a + (b - a) * t);
    }

    // ------------------------------------------------------------ baking

    /** Identity of the bake; equal keys produce the same LUT. */
    String key() {
        String base = String.format(Locale.US, "%.3f|%.3f|%.3f|%.3f|%.3f|%.3f|%.3f|%.3f|%.3f|%x|%x",
                exposure, contrast, saturation, vibrance, temperature, tint, glow, fade, splitTone,
                shadowColor, highlightColor);
        if (curveR == null && curveG == null && curveB == null) return base;
        return base + "|" + Arrays.toString(curveR) + Arrays.toString(curveG) + Arrays.toString(curveB);
    }

    /** LUT in the "N slices side by side" layout ({@value LUT_COLS} columns, {@value LUT_N}^3). */
    Bitmap bake() {
        int n = LUT_N;
        int w = n * LUT_COLS;
        int h = n * (n / LUT_COLS);
        int[] px = new int[w * h];
        float[] c = new float[3];
        Prepared p = new Prepared(this);
        for (int b = 0; b < n; b++) {
            for (int g = 0; g < n; g++) {
                for (int r = 0; r < n; r++) {
                    c[0] = r / (n - 1f);
                    c[1] = g / (n - 1f);
                    c[2] = b / (n - 1f);
                    p.apply(c);
                    int x = (b % LUT_COLS) * n + r;
                    int y = (b / LUT_COLS) * n + g;
                    px[y * w + x] = 0xFF000000 | to8(c[0]) << 16 | to8(c[1]) << 8 | to8(c[2]);
                }
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** The grade with everything derived from its fields worked out once (per bake or preview). */
    private static final class Prepared {
        final ColorGrade g;
        final float exp, sr, sg, sb, hr, hg, hb;
        final float[] mr, mg, mb;

        Prepared(ColorGrade g) {
            this.g = g;
            exp = (float) Math.pow(2.0, g.exposure);
            float st = g.splitTone;
            sr = ((g.shadowColor >> 16 & 0xFF) / 255f - 0.5f) * st;
            sg = ((g.shadowColor >> 8 & 0xFF) / 255f - 0.5f) * st;
            sb = ((g.shadowColor & 0xFF) / 255f - 0.5f) * st;
            hr = ((g.highlightColor >> 16 & 0xFF) / 255f - 0.5f) * st;
            hg = ((g.highlightColor >> 8 & 0xFF) / 255f - 0.5f) * st;
            hb = ((g.highlightColor & 0xFF) / 255f - 0.5f) * st;
            mr = g.curveR != null && g.curveR.length >= 2 ? slopes(g.curveR) : null;
            mg = g.curveG != null && g.curveG.length >= 2 ? slopes(g.curveG) : null;
            mb = g.curveB != null && g.curveB.length >= 2 ? slopes(g.curveB) : null;
        }

        int apply(int argb) {
            float[] c = {(argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f};
            apply(c);
            return 0xFF000000 | to8(c[0]) << 16 | to8(c[1]) << 8 | to8(c[2]);
        }

        void apply(float[] c) {
            ColorGrade q = g;
            float r = c[0] * exp, gr = c[1] * exp, b = c[2] * exp;

            // White balance.
            r *= 1f + 0.10f * q.temperature + 0.04f * q.tint;
            gr *= 1f - 0.06f * q.tint;
            b *= 1f - 0.10f * q.temperature + 0.04f * q.tint;

            // Glow: lift the upper tones toward white, smoothly.
            float l = luma(r, gr, b);
            if (q.glow > 0f) {
                float k = q.glow * smoothstep(0.3f, 1f, l) * 0.35f;
                r += (1f - r) * k;
                gr += (1f - gr) * k;
                b += (1f - b) * k;
            }

            // Contrast around mid grey.
            float ct = 1f + q.contrast;
            r = 0.5f + (r - 0.5f) * ct;
            gr = 0.5f + (gr - 0.5f) * ct;
            b = 0.5f + (b - 0.5f) * ct;

            // Saturation + vibrance.
            l = luma(r, gr, b);
            float sat = Math.max(r, Math.max(gr, b)) - Math.min(r, Math.min(gr, b));
            float f = 1f + q.saturation + q.vibrance * (1f - Math.min(1f, sat * 2f));
            r = l + (r - l) * f;
            gr = l + (gr - l) * f;
            b = l + (b - l) * f;

            // Tone curves.
            if (mr != null) r = curve(q.curveR, mr, r);
            if (mg != null) gr = curve(q.curveG, mg, gr);
            if (mb != null) b = curve(q.curveB, mb, b);

            // Split toning: colour the shadows and highlights separately.
            if (q.splitTone > 0f) {
                l = clamp01(luma(r, gr, b));
                float ws = (1f - l) * (1f - l) * 0.5f;
                float wh = l * l * 0.5f;
                r += sr * ws + hr * wh;
                gr += sg * ws + hg * wh;
                b += sb * ws + hb * wh;
            }

            // Fade: raise the black point.
            float fd = q.fade * 0.12f;
            r = fd + r * (1f - fd);
            gr = fd + gr * (1f - fd);
            b = fd + b * (1f - fd);

            c[0] = clamp01(r);
            c[1] = clamp01(gr);
            c[2] = clamp01(b);
        }
    }

    // ------------------------------------------------------------ curves
    // Monotone cubic through evenly spaced points: smooth and never overshoots, so a rising curve
    // cannot invert tones or band.

    /** Tangent at every point: harmonic mean of the neighbouring secants, 0 at a local extremum. */
    static float[] slopes(float[] y) {
        int n = y.length;
        float h = 1f / (n - 1);
        float[] m = new float[n];
        float dPrev = (y[1] - y[0]) / h;
        m[0] = dPrev;
        for (int k = 1; k < n - 1; k++) {
            float d = (y[k + 1] - y[k]) / h;
            m[k] = dPrev * d > 0f ? 2f / (1f / dPrev + 1f / d) : 0f;
            dPrev = d;
        }
        m[n - 1] = dPrev;
        return m;
    }

    /** The curve {@code y} (tangents {@code m}) at {@code x}, which is clamped to 0..1. */
    static float curve(float[] y, float[] m, float x) {
        int n = y.length;
        float h = 1f / (n - 1);
        x = clamp01(x);
        int k = Math.min((int) (x / h), n - 2);
        float t = x / h - k;
        float t2 = t * t, t3 = t2 * t;
        return (2f * t3 - 3f * t2 + 1f) * y[k] + (t3 - 2f * t2 + t) * h * m[k]
                + (-2f * t3 + 3f * t2) * y[k + 1] + (t3 - t2) * h * m[k + 1];
    }

    private static float luma(float r, float g, float b) {
        return 0.299f * r + 0.587f * g + 0.114f * b;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = clamp01((x - e0) / (e1 - e0));
        return t * t * (3f - 2f * t);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static int to8(float v) {
        return Math.round(v * 255f);
    }
}
