package com.facebeauty;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The live-streaming filter set: 63 colour filters in ten families, in the order live-streaming
 * beauty panels show them (Nature, Grey, Peach, Bright, Pink, Cold tone, Warm tone, Personality,
 * Fresh, Fade). {@link BeautyPanelView.Mode#LIVE} shows them in its Filter tab, after "Origin"
 * (no filter).
 *
 * <p>Each filter is a {@link ColorGrade} made of a tone curve per channel plus saturation and
 * vibrance. It is baked into the same 32<sup>3</sup> LUT as every other look, so any filter costs
 * one texture lookup per pixel, and the strength slider mixes it with the original like any grade.
 *
 * <pre>
 * params.grade = ColorFilters.find("filter_pink6").grade();
 * params.gradeStrength = ColorFilters.DEFAULT_STRENGTH;   // 0.4, what a first tap gives
 * </pre>
 */
public final class ColorFilters {

    /** Strength (0..1) a filter starts at when the user first picks it. */
    public static final float DEFAULT_STRENGTH = 0.4f;

    public enum Family {
        NATURE("Nature"), GREY("Grey"), PEACH("Peach"), BRIGHT("Bright"), PINK("Pink"),
        COLD("Cold tone"), WARM("Warm tone"), PERSONALITY("Personality"), FRESH("Fresh"), FADE("Fade");

        public final String label;

        Family(String label) {
            this.label = label;
        }
    }

    /** One filter. */
    public static final class Filter {
        public final String id;
        public final String label;
        public final Family family;
        private final ColorGrade grade;
        /** The grade's LUT key, cached: the panel compares against every filter on each refresh. */
        private final String key;

        Filter(String id, String label, Family family, ColorGrade grade) {
            this.id = id;
            this.label = label;
            this.family = family;
            this.grade = grade;
            this.key = grade.key();
        }

        /** The filter's grade (a fresh copy, safe to change). */
        public ColorGrade grade() {
            return grade.copy();
        }

        /** True when {@code g} is this filter's grade. */
        public boolean matches(ColorGrade g) {
            return g != null && g.key().equals(key);
        }
    }

    private ColorFilters() {
    }

    /** All 63 filters, in panel order. */
    public static List<Filter> all() {
        return ALL;
    }

    /** All filters of one family, in order. */
    public static List<Filter> family(Family family) {
        List<Filter> out = new ArrayList<>();
        for (Filter f : ALL) if (f.family == family) out.add(f);
        return Collections.unmodifiableList(out);
    }

    /** The filter with this id (e.g. "filter_pink6"), or null. */
    public static Filter find(String id) {
        for (Filter f : ALL) if (f.id.equals(id)) return f;
        return null;
    }

    /** The filter whose grade {@code g} is, or null (no grade, or a grade from elsewhere). */
    public static Filter of(ColorGrade g) {
        if (g == null) return null;
        String k = g.key();
        for (Filter f : ALL) if (f.key.equals(k)) return f;
        return null;
    }

    private static Filter f(String id, String label, Family family, float[] r, float[] g, float[] b,
                            float saturation, float vibrance) {
        ColorGrade grade = new ColorGrade();
        grade.curveR = r;
        grade.curveG = g;
        grade.curveB = b;
        grade.saturation = saturation;
        grade.vibrance = vibrance;
        return new Filter(id, label, family, grade);
    }

    // Tone curves (values at inputs 0, 1/8, ..., 1) for R, G, B, then saturation and vibrance.
    // Generated from reference footage and thumbnails by a fitting script; edit as data.
    private static final List<Filter> ALL = Collections.unmodifiableList(Arrays.asList(
            f("filter_nature1", "Nature 1", Family.NATURE,
                    new float[]{0f, 0.1201f, 0.2557f, 0.3924f, 0.5293f, 0.6651f, 0.7981f, 0.933f, 1f},
                    new float[]{0f, 0.1181f, 0.2525f, 0.3882f, 0.5245f, 0.6601f, 0.7945f, 0.9298f, 1f},
                    new float[]{0f, 0.1186f, 0.2514f, 0.3866f, 0.5227f, 0.6573f, 0.7918f, 0.9276f, 1f}, 0.01f, 0.0795f),
            f("filter_nature2", "Nature 2", Family.NATURE,
                    new float[]{0f, 0.1279f, 0.2655f, 0.4013f, 0.5355f, 0.668f, 0.7977f, 0.9286f, 1f},
                    new float[]{0f, 0.1264f, 0.2615f, 0.3957f, 0.529f, 0.661f, 0.7923f, 0.9245f, 1f},
                    new float[]{0f, 0.1277f, 0.2631f, 0.3978f, 0.5306f, 0.6608f, 0.791f, 0.9225f, 1f}, 0.0145f, 0.0872f),
            f("filter_nature3", "Nature 3", Family.NATURE,
                    new float[]{0.0048f, 0.1368f, 0.2711f, 0.4044f, 0.5365f, 0.6696f, 0.803f, 0.9401f, 1f},
                    new float[]{0.0008f, 0.1323f, 0.2658f, 0.3986f, 0.5316f, 0.6662f, 0.8018f, 0.9381f, 1f},
                    new float[]{0.0057f, 0.1339f, 0.2648f, 0.3962f, 0.5286f, 0.6624f, 0.7978f, 0.934f, 1f}, 0.0064f, 0.0829f),
            f("filter_nature4", "Nature 4", Family.NATURE,
                    new float[]{0f, 0.1266f, 0.267f, 0.4055f, 0.5434f, 0.6799f, 0.8122f, 0.9432f, 1f},
                    new float[]{0f, 0.1248f, 0.2642f, 0.4027f, 0.5409f, 0.6778f, 0.8111f, 0.9411f, 1f},
                    new float[]{0f, 0.1268f, 0.2641f, 0.4021f, 0.5396f, 0.6745f, 0.8066f, 0.9364f, 1f}, 0.0143f, 0.0829f),
            f("filter_nature5", "Nature 5", Family.NATURE,
                    new float[]{0f, 0.1345f, 0.2723f, 0.4086f, 0.5432f, 0.6771f, 0.8086f, 0.942f, 1f},
                    new float[]{0f, 0.133f, 0.2691f, 0.4041f, 0.5383f, 0.6722f, 0.8057f, 0.9394f, 1f},
                    new float[]{0.0019f, 0.1323f, 0.2656f, 0.3989f, 0.5325f, 0.6663f, 0.8003f, 0.9348f, 1f}, 0.0066f, 0.083f),
            f("filter_nature6", "Nature 6", Family.NATURE,
                    new float[]{0f, 0.1297f, 0.2649f, 0.3991f, 0.5325f, 0.6654f, 0.7971f, 0.9314f, 1f},
                    new float[]{0f, 0.1261f, 0.2604f, 0.3939f, 0.5273f, 0.6608f, 0.7945f, 0.9295f, 1f},
                    new float[]{0f, 0.1233f, 0.2575f, 0.3914f, 0.5252f, 0.6581f, 0.7919f, 0.927f, 1f}, 0.0099f, 0.0825f),
            f("filter_nature7", "Nature 7", Family.NATURE,
                    new float[]{0f, 0.1262f, 0.2644f, 0.4013f, 0.5383f, 0.6753f, 0.8093f, 0.942f, 1f},
                    new float[]{0f, 0.1291f, 0.2677f, 0.4056f, 0.5435f, 0.6805f, 0.8135f, 0.9419f, 1f},
                    new float[]{0f, 0.1252f, 0.2637f, 0.4024f, 0.5407f, 0.6764f, 0.8086f, 0.9371f, 1f}, -0.0019f, 0.0751f),
            f("filter_nature8", "Nature 8", Family.NATURE,
                    new float[]{0f, 0.1106f, 0.2283f, 0.3461f, 0.4654f, 0.5879f, 0.7128f, 0.8403f, 0.9219f},
                    new float[]{0.0009f, 0.1154f, 0.2325f, 0.3504f, 0.4717f, 0.598f, 0.7297f, 0.8647f, 0.9559f},
                    new float[]{0.0048f, 0.1199f, 0.2381f, 0.3574f, 0.4808f, 0.6091f, 0.7424f, 0.8774f, 0.9697f}, -0.0211f, 0.0738f),
            f("filter_grey1", "Grey 1", Family.GREY,
                    new float[]{0.051f, 0.1778f, 0.3042f, 0.4296f, 0.5535f, 0.6741f, 0.7888f, 0.8977f, 1f},
                    new float[]{0.0542f, 0.1777f, 0.3009f, 0.4235f, 0.5454f, 0.6651f, 0.7811f, 0.8941f, 1f},
                    new float[]{0.0591f, 0.1815f, 0.3037f, 0.4253f, 0.5463f, 0.6656f, 0.7817f, 0.8947f, 1f}, -0.3148f, 0.0037f),
            f("filter_grey2", "Grey 2", Family.GREY,
                    new float[]{0.0374f, 0.1456f, 0.2566f, 0.3745f, 0.4976f, 0.6237f, 0.751f, 0.8778f, 1f},
                    new float[]{0.0361f, 0.1436f, 0.2551f, 0.3737f, 0.4974f, 0.6243f, 0.752f, 0.8795f, 1f},
                    new float[]{0.0349f, 0.1448f, 0.2571f, 0.3762f, 0.5002f, 0.627f, 0.7546f, 0.8812f, 1f}, -0.3208f, -0.0017f),
            f("filter_grey3", "Grey 3", Family.GREY,
                    new float[]{0.0498f, 0.1789f, 0.3076f, 0.4353f, 0.5608f, 0.6813f, 0.7945f, 0.9008f, 1f},
                    new float[]{0.0518f, 0.178f, 0.304f, 0.4292f, 0.5521f, 0.6711f, 0.7853f, 0.8962f, 1f},
                    new float[]{0.0483f, 0.1743f, 0.3003f, 0.4253f, 0.5482f, 0.6676f, 0.7833f, 0.8956f, 1f}, -0.3126f, 0.0054f),
            f("filter_grey4", "Grey 4", Family.GREY,
                    new float[]{0.074f, 0.1897f, 0.3043f, 0.4164f, 0.5274f, 0.6386f, 0.751f, 0.865f, 0.9796f},
                    new float[]{0.084f, 0.1975f, 0.3101f, 0.4215f, 0.533f, 0.6453f, 0.7595f, 0.875f, 0.9908f},
                    new float[]{0.0877f, 0.2f, 0.3115f, 0.4215f, 0.5315f, 0.6428f, 0.7568f, 0.8724f, 0.9884f}, -0.3225f, -0.0032f),
            f("filter_grey5", "Grey 5", Family.GREY,
                    new float[]{0.0309f, 0.1286f, 0.2305f, 0.3427f, 0.4615f, 0.5842f, 0.7099f, 0.8381f, 0.9672f},
                    new float[]{0.028f, 0.1248f, 0.2284f, 0.3429f, 0.4641f, 0.5903f, 0.7206f, 0.8534f, 0.9867f},
                    new float[]{0.0256f, 0.125f, 0.2283f, 0.3421f, 0.4627f, 0.5886f, 0.7191f, 0.8522f, 0.9856f}, -0.3261f, -0.007f),
            f("filter_grey6", "Grey 6", Family.GREY,
                    new float[]{0.0746f, 0.2051f, 0.3346f, 0.4609f, 0.5834f, 0.6995f, 0.807f, 0.907f, 1f},
                    new float[]{0.0791f, 0.2051f, 0.3303f, 0.4533f, 0.573f, 0.6876f, 0.7964f, 0.9017f, 1f},
                    new float[]{0.0686f, 0.1942f, 0.3194f, 0.4429f, 0.5634f, 0.6797f, 0.7915f, 0.8996f, 1f}, -0.3124f, 0.006f),
            f("filter_grey7", "Grey 7", Family.GREY,
                    new float[]{0.0512f, 0.1669f, 0.2821f, 0.3964f, 0.5093f, 0.621f, 0.7332f, 0.8475f, 0.9627f},
                    new float[]{0.0519f, 0.1667f, 0.2811f, 0.3949f, 0.5081f, 0.6223f, 0.7396f, 0.8596f, 0.9802f},
                    new float[]{0.0531f, 0.1677f, 0.2821f, 0.3956f, 0.5085f, 0.6225f, 0.7395f, 0.8593f, 0.9796f}, -0.3204f, -0.0016f),
            f("filter_grey8", "Grey 8", Family.GREY,
                    new float[]{0.0334f, 0.1405f, 0.2527f, 0.3759f, 0.5045f, 0.6336f, 0.7596f, 0.8825f, 1f},
                    new float[]{0.0315f, 0.1397f, 0.2549f, 0.3801f, 0.5089f, 0.637f, 0.7622f, 0.8849f, 1f},
                    new float[]{0.0302f, 0.1427f, 0.2595f, 0.3853f, 0.5145f, 0.6425f, 0.7668f, 0.8876f, 1f}, -0.3212f, -0.0022f),
            f("filter_peach1", "Peach 1", Family.PEACH,
                    new float[]{0.0575f, 0.2034f, 0.3471f, 0.4864f, 0.6269f, 0.7655f, 0.8995f, 0.9983f, 1f},
                    new float[]{0.0638f, 0.1911f, 0.3236f, 0.4566f, 0.5919f, 0.7236f, 0.8532f, 0.9668f, 1f},
                    new float[]{0.0568f, 0.1994f, 0.3331f, 0.4697f, 0.6078f, 0.7435f, 0.8818f, 0.9898f, 1f}, -0.1473f, 0.0358f),
            f("filter_peach2", "Peach 2", Family.PEACH,
                    new float[]{0.0642f, 0.2091f, 0.3529f, 0.4906f, 0.6277f, 0.7616f, 0.8923f, 0.9896f, 1f},
                    new float[]{0.0705f, 0.2013f, 0.3385f, 0.4761f, 0.6149f, 0.7469f, 0.8726f, 0.9807f, 1f},
                    new float[]{0.0738f, 0.221f, 0.3606f, 0.5007f, 0.6401f, 0.7715f, 0.8972f, 0.9899f, 1f}, -0.1695f, 0.0233f),
            f("filter_peach3", "Peach 3", Family.PEACH,
                    new float[]{0.0578f, 0.2057f, 0.3506f, 0.4911f, 0.6322f, 0.7705f, 0.9027f, 0.9985f, 1f},
                    new float[]{0.0656f, 0.1932f, 0.3253f, 0.4571f, 0.5904f, 0.7195f, 0.8466f, 0.958f, 1f},
                    new float[]{0.0533f, 0.1919f, 0.3213f, 0.4539f, 0.5874f, 0.7191f, 0.8555f, 0.9636f, 0.998f}, -0.1357f, 0.0443f),
            f("filter_peach4", "Peach 4", Family.PEACH,
                    new float[]{0.0573f, 0.2042f, 0.3488f, 0.4891f, 0.6301f, 0.7685f, 0.9014f, 0.9984f, 1f},
                    new float[]{0.0635f, 0.1943f, 0.3302f, 0.4658f, 0.603f, 0.7355f, 0.8646f, 0.9773f, 1f},
                    new float[]{0.0529f, 0.1956f, 0.3293f, 0.4657f, 0.6029f, 0.7378f, 0.8754f, 0.9838f, 1f}, -0.1443f, 0.0397f),
            f("filter_peach5", "Peach 5", Family.PEACH,
                    new float[]{0.0548f, 0.1938f, 0.3316f, 0.4668f, 0.6059f, 0.7455f, 0.8845f, 0.9895f, 1f},
                    new float[]{0.0564f, 0.1821f, 0.3148f, 0.4501f, 0.5881f, 0.7217f, 0.8521f, 0.9663f, 1f},
                    new float[]{0.0495f, 0.1876f, 0.3186f, 0.4537f, 0.5909f, 0.7251f, 0.8627f, 0.9717f, 1f}, -0.1637f, 0.0188f),
            f("filter_peach6", "Peach 6", Family.PEACH,
                    new float[]{0.0576f, 0.2023f, 0.3455f, 0.4842f, 0.6237f, 0.7608f, 0.8944f, 0.9946f, 1f},
                    new float[]{0.0594f, 0.1917f, 0.3306f, 0.4703f, 0.6114f, 0.7456f, 0.8726f, 0.9811f, 1f},
                    new float[]{0.0522f, 0.1963f, 0.3327f, 0.4716f, 0.6114f, 0.7468f, 0.883f, 0.9896f, 1f}, -0.1609f, 0.0241f),
            f("filter_peach7", "Peach 7", Family.PEACH,
                    new float[]{0.0568f, 0.2008f, 0.3435f, 0.4819f, 0.6213f, 0.758f, 0.891f, 0.9905f, 1f},
                    new float[]{0.0595f, 0.1922f, 0.3316f, 0.4715f, 0.6124f, 0.7464f, 0.8729f, 0.9811f, 1f},
                    new float[]{0.0521f, 0.1963f, 0.3332f, 0.4726f, 0.6126f, 0.7479f, 0.8837f, 0.9896f, 1f}, -0.1617f, 0.0244f),
            f("filter_peach8", "Peach 8", Family.PEACH,
                    new float[]{0.0533f, 0.1851f, 0.3198f, 0.4541f, 0.5946f, 0.7359f, 0.8757f, 0.9742f, 0.9887f},
                    new float[]{0.0615f, 0.1932f, 0.3337f, 0.4764f, 0.6198f, 0.7536f, 0.8771f, 0.9794f, 1f},
                    new float[]{0.0635f, 0.2129f, 0.3582f, 0.5025f, 0.6451f, 0.7763f, 0.8993f, 0.9847f, 1f}, -0.2007f, 0.0045f),
            f("filter_bright1", "Bright 1", Family.BRIGHT,
                    new float[]{0.0409f, 0.19f, 0.3345f, 0.4727f, 0.6091f, 0.7409f, 0.866f, 0.9761f, 1f},
                    new float[]{0.0513f, 0.1929f, 0.3338f, 0.4696f, 0.6046f, 0.7365f, 0.8663f, 0.9788f, 1f},
                    new float[]{0.0202f, 0.1724f, 0.3154f, 0.46f, 0.5998f, 0.7361f, 0.8746f, 0.9848f, 1f}, -0.0853f, 0.0789f),
            f("filter_bright2", "Bright 2", Family.BRIGHT,
                    new float[]{0.0003f, 0.1477f, 0.2942f, 0.4402f, 0.5883f, 0.733f, 0.8666f, 0.981f, 1f},
                    new float[]{0f, 0.1368f, 0.28f, 0.4286f, 0.5808f, 0.7261f, 0.863f, 0.9792f, 1f},
                    new float[]{0.0034f, 0.1467f, 0.2846f, 0.4323f, 0.5822f, 0.7282f, 0.8719f, 0.9867f, 1f}, -0.073f, 0.083f),
            f("filter_bright3", "Bright 3", Family.BRIGHT,
                    new float[]{0.0046f, 0.149f, 0.2904f, 0.4284f, 0.5666f, 0.7048f, 0.8416f, 0.9643f, 1f},
                    new float[]{0.0037f, 0.1433f, 0.2842f, 0.4254f, 0.568f, 0.7061f, 0.842f, 0.962f, 1f},
                    new float[]{0.0054f, 0.1422f, 0.2737f, 0.4141f, 0.5574f, 0.6995f, 0.8444f, 0.9632f, 0.9977f}, -0.0635f, 0.083f),
            f("filter_bright4", "Bright 4", Family.BRIGHT,
                    new float[]{0.0037f, 0.1497f, 0.293f, 0.433f, 0.5731f, 0.7115f, 0.8477f, 0.9642f, 1f},
                    new float[]{0.0216f, 0.1635f, 0.3072f, 0.448f, 0.5867f, 0.7177f, 0.8447f, 0.9541f, 0.9938f},
                    new float[]{0.0075f, 0.152f, 0.2874f, 0.4262f, 0.561f, 0.6863f, 0.8077f, 0.8986f, 0.9272f}, -0.1097f, 0.0621f),
            f("filter_bright5", "Bright 5", Family.BRIGHT,
                    new float[]{0f, 0.1469f, 0.2928f, 0.4375f, 0.5839f, 0.728f, 0.8634f, 0.9806f, 1f},
                    new float[]{0f, 0.1399f, 0.2863f, 0.4369f, 0.5894f, 0.7334f, 0.8677f, 0.9802f, 1f},
                    new float[]{0.0068f, 0.1639f, 0.313f, 0.4661f, 0.6135f, 0.7515f, 0.8841f, 0.9882f, 1f}, -0.0764f, 0.0862f),
            f("filter_bright6", "Bright 6", Family.BRIGHT,
                    new float[]{0.0073f, 0.1545f, 0.2986f, 0.4391f, 0.5797f, 0.7203f, 0.8575f, 0.9794f, 1f},
                    new float[]{0.0135f, 0.1563f, 0.3003f, 0.4429f, 0.5856f, 0.723f, 0.8575f, 0.976f, 1f},
                    new float[]{0.0075f, 0.1562f, 0.2972f, 0.4434f, 0.5878f, 0.7285f, 0.8704f, 0.9862f, 1f}, -0.0752f, 0.08f),
            f("filter_bright7", "Bright 7", Family.BRIGHT,
                    new float[]{0.0109f, 0.1492f, 0.2848f, 0.4166f, 0.5484f, 0.6825f, 0.8191f, 0.9425f, 0.9832f},
                    new float[]{0.0044f, 0.1403f, 0.2771f, 0.4139f, 0.5526f, 0.6883f, 0.8238f, 0.9437f, 0.9858f},
                    new float[]{0.0072f, 0.1469f, 0.2823f, 0.4247f, 0.5672f, 0.7084f, 0.8536f, 0.9723f, 1f}, -0.0399f, 0.1006f),
            f("filter_pink1", "Pink 1", Family.PINK,
                    new float[]{0.0746f, 0.201f, 0.3339f, 0.4661f, 0.5889f, 0.6933f, 0.7749f, 0.8467f, 0.9154f},
                    new float[]{0.0699f, 0.206f, 0.3461f, 0.4783f, 0.5891f, 0.686f, 0.7742f, 0.8555f, 0.9349f},
                    new float[]{0.1153f, 0.237f, 0.3672f, 0.5001f, 0.625f, 0.7293f, 0.8168f, 0.8961f, 0.9694f}, 0.1638f, -0.0551f),
            f("filter_pink2", "Pink 2", Family.PINK,
                    new float[]{0.0615f, 0.2088f, 0.3506f, 0.4925f, 0.6239f, 0.7341f, 0.8174f, 0.8859f, 0.9544f},
                    new float[]{0.0636f, 0.22f, 0.3743f, 0.5199f, 0.6384f, 0.7362f, 0.819f, 0.889f, 0.9578f},
                    new float[]{0.0982f, 0.2395f, 0.3743f, 0.5128f, 0.6419f, 0.7486f, 0.8354f, 0.9105f, 0.9844f}, 0.2094f, -0.0211f),
            f("filter_pink3", "Pink 3", Family.PINK,
                    new float[]{0.0617f, 0.2053f, 0.3449f, 0.4851f, 0.6156f, 0.7261f, 0.8103f, 0.8802f, 0.9508f},
                    new float[]{0.059f, 0.2086f, 0.3579f, 0.5f, 0.6177f, 0.7177f, 0.8048f, 0.8799f, 0.9538f},
                    new float[]{0.0975f, 0.2355f, 0.3691f, 0.5067f, 0.6352f, 0.7421f, 0.8304f, 0.9074f, 0.983f}, 0.2055f, -0.0257f),
            f("filter_pink5", "Pink 5", Family.PINK,
                    new float[]{0.0741f, 0.2002f, 0.3331f, 0.4654f, 0.5884f, 0.693f, 0.7745f, 0.8463f, 0.9149f},
                    new float[]{0.0651f, 0.2003f, 0.3404f, 0.4736f, 0.5856f, 0.6834f, 0.7723f, 0.8543f, 0.9345f},
                    new float[]{0.1094f, 0.2269f, 0.3536f, 0.4836f, 0.6068f, 0.7105f, 0.7986f, 0.8797f, 0.9561f}, 0.163f, -0.055f),
            f("filter_pink6", "Pink 6", Family.PINK,
                    new float[]{0.0771f, 0.2096f, 0.342f, 0.4761f, 0.6001f, 0.7014f, 0.7722f, 0.8351f, 0.8986f},
                    new float[]{0.0782f, 0.2135f, 0.3495f, 0.4798f, 0.5888f, 0.6875f, 0.7788f, 0.855f, 0.9326f},
                    new float[]{0.1375f, 0.2683f, 0.3991f, 0.5317f, 0.6571f, 0.7577f, 0.8415f, 0.9155f, 0.99f}, 0.2776f, -0.1097f),
            f("filter_pink7", "Pink 7", Family.PINK,
                    new float[]{0.0829f, 0.2107f, 0.3387f, 0.4646f, 0.5763f, 0.677f, 0.7688f, 0.8563f, 0.9458f},
                    new float[]{0.0584f, 0.1932f, 0.3288f, 0.4567f, 0.565f, 0.6692f, 0.7725f, 0.8702f, 0.9683f},
                    new float[]{0.1016f, 0.2246f, 0.3476f, 0.4715f, 0.5853f, 0.6913f, 0.7923f, 0.8853f, 0.979f}, 0.1349f, 0.0427f),
            f("filter_pink8", "Pink 8", Family.PINK,
                    new float[]{0.0409f, 0.1896f, 0.3383f, 0.4864f, 0.6266f, 0.7448f, 0.829f, 0.8951f, 0.9624f},
                    new float[]{0.0392f, 0.1925f, 0.3468f, 0.4924f, 0.6096f, 0.7022f, 0.7796f, 0.8538f, 0.9285f},
                    new float[]{0.0782f, 0.2171f, 0.3559f, 0.4972f, 0.627f, 0.7269f, 0.805f, 0.8784f, 0.9522f}, 0.128f, -0.1058f),
            f("filter_cold1", "Cold tone 1", Family.COLD,
                    new float[]{0.0921f, 0.2355f, 0.385f, 0.5421f, 0.6867f, 0.8023f, 0.8842f, 0.9428f, 0.9953f},
                    new float[]{0.025f, 0.169f, 0.3173f, 0.4674f, 0.6042f, 0.7236f, 0.8312f, 0.9143f, 0.9904f},
                    new float[]{0f, 0.1382f, 0.2826f, 0.436f, 0.5823f, 0.7144f, 0.8222f, 0.901f, 0.9748f}, -0.2263f, -0.4147f),
            f("filter_cold2", "Cold tone 2", Family.COLD,
                    new float[]{0.1613f, 0.3076f, 0.4507f, 0.5847f, 0.6968f, 0.7797f, 0.8364f, 0.8758f, 0.9081f},
                    new float[]{0.103f, 0.2423f, 0.3788f, 0.5058f, 0.6145f, 0.7058f, 0.7869f, 0.85f, 0.9068f},
                    new float[]{0.0541f, 0.1846f, 0.3162f, 0.4473f, 0.5657f, 0.6679f, 0.7507f, 0.8103f, 0.8634f}, -0.192f, -0.4154f),
            f("filter_cold3", "Cold tone 3", Family.COLD,
                    new float[]{0.0959f, 0.2442f, 0.3986f, 0.5566f, 0.6958f, 0.8019f, 0.875f, 0.9257f, 0.9659f},
                    new float[]{0.0205f, 0.1593f, 0.3049f, 0.4548f, 0.5899f, 0.705f, 0.8071f, 0.8856f, 0.9553f},
                    new float[]{0f, 0.1383f, 0.2854f, 0.4394f, 0.582f, 0.7051f, 0.8038f, 0.8733f, 0.9332f}, -0.1775f, -0.4329f),
            f("filter_cold4", "Cold tone 4", Family.COLD,
                    new float[]{0.1154f, 0.2726f, 0.43f, 0.5866f, 0.7252f, 0.8334f, 0.9089f, 0.962f, 1f},
                    new float[]{0.0279f, 0.1819f, 0.3363f, 0.4886f, 0.625f, 0.742f, 0.8492f, 0.9296f, 1f},
                    new float[]{0f, 0.1501f, 0.3043f, 0.4653f, 0.6165f, 0.7513f, 0.8625f, 0.9396f, 1f}, -0.1886f, -0.4384f),
            f("filter_cold7", "Cold tone 7", Family.COLD,
                    new float[]{0.1278f, 0.2463f, 0.3629f, 0.4725f, 0.5656f, 0.6375f, 0.6889f, 0.7257f, 0.7568f},
                    new float[]{0.0674f, 0.1774f, 0.2868f, 0.3927f, 0.4867f, 0.5687f, 0.6442f, 0.7048f, 0.7606f},
                    new float[]{0.027f, 0.1299f, 0.2348f, 0.3425f, 0.4427f, 0.5326f, 0.6085f, 0.665f, 0.7167f}, -0.2033f, -0.408f),
            f("filter_cold8", "Cold tone 8", Family.COLD,
                    new float[]{0.088f, 0.2084f, 0.3305f, 0.4523f, 0.5609f, 0.6477f, 0.7103f, 0.7554f, 0.7947f},
                    new float[]{0.0193f, 0.131f, 0.2464f, 0.366f, 0.477f, 0.5758f, 0.6672f, 0.7398f, 0.8065f},
                    new float[]{0f, 0.0984f, 0.2045f, 0.3216f, 0.4352f, 0.5387f, 0.6249f, 0.6888f, 0.7481f}, -0.2142f, -0.4086f),
            f("filter_cold11", "Cold tone 11", Family.COLD,
                    new float[]{0.119f, 0.2412f, 0.3627f, 0.4792f, 0.5777f, 0.6513f, 0.7024f, 0.7384f, 0.7689f},
                    new float[]{0.0633f, 0.1805f, 0.2971f, 0.4082f, 0.5051f, 0.5879f, 0.6627f, 0.7221f, 0.7767f},
                    new float[]{0.0104f, 0.1222f, 0.2361f, 0.352f, 0.4578f, 0.5504f, 0.6263f, 0.6821f, 0.7332f}, -0.204f, -0.4098f),
            f("filter_warm1", "Warm tone 1", Family.WARM,
                    new float[]{0f, 0.1378f, 0.2855f, 0.4296f, 0.5739f, 0.7165f, 0.8572f, 0.9681f, 0.9835f},
                    new float[]{0f, 0.1298f, 0.27f, 0.4094f, 0.5493f, 0.6853f, 0.817f, 0.9384f, 0.9964f},
                    new float[]{0f, 0.131f, 0.2678f, 0.4029f, 0.5353f, 0.6637f, 0.791f, 0.9151f, 1f}, -0.1043f, 0.0393f),
            f("filter_warm2", "Warm tone 2", Family.WARM,
                    new float[]{0f, 0.1387f, 0.2883f, 0.4347f, 0.5832f, 0.7321f, 0.8784f, 0.9941f, 1f},
                    new float[]{0f, 0.1247f, 0.2682f, 0.4125f, 0.5611f, 0.7078f, 0.8458f, 0.9694f, 1f},
                    new float[]{0f, 0.1108f, 0.2412f, 0.374f, 0.5111f, 0.6504f, 0.7895f, 0.9262f, 1f}, -0.041f, 0.0465f),
            f("filter_pers1", "Personality 1", Family.PERSONALITY,
                    new float[]{0f, 0.0996f, 0.2055f, 0.325f, 0.4504f, 0.5747f, 0.6927f, 0.8111f, 0.9307f},
                    new float[]{0f, 0.1209f, 0.2429f, 0.367f, 0.4954f, 0.6325f, 0.7659f, 0.8835f, 1f},
                    new float[]{0.126f, 0.2878f, 0.4496f, 0.6134f, 0.7603f, 0.8806f, 0.9622f, 0.9912f, 1f}, -0.2172f, 0.2014f),
            f("filter_pers2", "Personality 2", Family.PERSONALITY,
                    new float[]{0.0532f, 0.1457f, 0.2387f, 0.3397f, 0.4505f, 0.5631f, 0.6749f, 0.7906f, 0.9092f},
                    new float[]{0.0183f, 0.1182f, 0.2195f, 0.3246f, 0.437f, 0.5624f, 0.6906f, 0.8119f, 0.9329f},
                    new float[]{0.0568f, 0.1593f, 0.2647f, 0.3845f, 0.5075f, 0.6176f, 0.689f, 0.7361f, 0.7806f}, -0.3766f, 0.1512f),
            f("filter_pers3", "Personality 3", Family.PERSONALITY,
                    new float[]{0.0399f, 0.1477f, 0.2563f, 0.3723f, 0.4965f, 0.6182f, 0.733f, 0.8449f, 0.9568f},
                    new float[]{0.0001f, 0.0869f, 0.1801f, 0.2856f, 0.4025f, 0.5335f, 0.6665f, 0.7931f, 0.9194f},
                    new float[]{0.0233f, 0.1113f, 0.2072f, 0.33f, 0.4636f, 0.5834f, 0.6639f, 0.7203f, 0.7747f}, -0.4172f, 0.1402f),
            f("filter_pers4", "Personality 4", Family.PERSONALITY,
                    new float[]{0.0336f, 0.1273f, 0.2216f, 0.3231f, 0.4317f, 0.5394f, 0.6457f, 0.758f, 0.8744f},
                    new float[]{0f, 0.0839f, 0.1738f, 0.2745f, 0.3859f, 0.5117f, 0.6425f, 0.7695f, 0.8972f},
                    new float[]{0.0645f, 0.1705f, 0.2784f, 0.3947f, 0.5054f, 0.5994f, 0.6588f, 0.6962f, 0.7309f}, -0.3543f, 0.154f),
            f("filter_pers5", "Personality 5", Family.PERSONALITY,
                    new float[]{0.0621f, 0.1542f, 0.2466f, 0.3463f, 0.4539f, 0.5613f, 0.6666f, 0.776f, 0.8885f},
                    new float[]{0.0317f, 0.1323f, 0.2334f, 0.3366f, 0.4445f, 0.5623f, 0.6827f, 0.7984f, 0.9146f},
                    new float[]{0.0958f, 0.2075f, 0.32f, 0.4387f, 0.5515f, 0.6473f, 0.7075f, 0.7445f, 0.7788f}, -0.3461f, 0.1572f),
            f("filter_pers7", "Personality 7", Family.PERSONALITY,
                    new float[]{0.001f, 0.0859f, 0.1738f, 0.2758f, 0.3911f, 0.5087f, 0.6256f, 0.7482f, 0.875f},
                    new float[]{0f, 0.074f, 0.1569f, 0.2545f, 0.3659f, 0.4938f, 0.6281f, 0.7592f, 0.8909f},
                    new float[]{0.0576f, 0.1622f, 0.2711f, 0.3932f, 0.5128f, 0.6159f, 0.6812f, 0.7215f, 0.7589f}, -0.3508f, 0.1566f),
            f("filter_pers10", "Personality 10", Family.PERSONALITY,
                    new float[]{0.0123f, 0.1074f, 0.2035f, 0.3078f, 0.4204f, 0.5326f, 0.6435f, 0.7596f, 0.8796f},
                    new float[]{0.0007f, 0.0906f, 0.1844f, 0.2857f, 0.395f, 0.5166f, 0.6431f, 0.7667f, 0.891f},
                    new float[]{0.0595f, 0.1644f, 0.2722f, 0.3909f, 0.5063f, 0.606f, 0.6695f, 0.71f, 0.7479f}, -0.3604f, 0.1533f),
            f("filter_pers11", "Personality 11", Family.PERSONALITY,
                    new float[]{0.0001f, 0.1009f, 0.207f, 0.3272f, 0.4553f, 0.5812f, 0.6985f, 0.8133f, 0.9285f},
                    new float[]{0.0684f, 0.1846f, 0.2994f, 0.4114f, 0.522f, 0.6359f, 0.7467f, 0.8495f, 0.9521f},
                    new float[]{0.1862f, 0.3357f, 0.4809f, 0.6183f, 0.7379f, 0.8347f, 0.8981f, 0.9244f, 0.9427f}, -0.2421f, 0.1866f),
            f("filter_fresh1", "Fresh 1", Family.FRESH,
                    new float[]{0.0329f, 0.1755f, 0.315f, 0.4479f, 0.5753f, 0.6982f, 0.8176f, 0.9313f, 0.991f},
                    new float[]{0.0407f, 0.182f, 0.322f, 0.4563f, 0.5855f, 0.7082f, 0.8283f, 0.939f, 0.9881f},
                    new float[]{0.0443f, 0.1854f, 0.3207f, 0.4544f, 0.583f, 0.7077f, 0.8345f, 0.9472f, 0.9913f}, -0.0515f, 0.0533f),
            f("filter_fresh3", "Fresh 3", Family.FRESH,
                    new float[]{0.0043f, 0.1339f, 0.2653f, 0.4021f, 0.5454f, 0.6905f, 0.8306f, 0.9628f, 1f},
                    new float[]{0.0034f, 0.14f, 0.2795f, 0.4226f, 0.569f, 0.7115f, 0.8484f, 0.971f, 1f},
                    new float[]{0.0074f, 0.1461f, 0.283f, 0.4274f, 0.5737f, 0.7168f, 0.8569f, 0.9774f, 1f}, -0.0515f, 0.0466f),
            f("filter_fresh4", "Fresh 4", Family.FRESH,
                    new float[]{0.0118f, 0.1605f, 0.3076f, 0.451f, 0.5908f, 0.7253f, 0.8514f, 0.968f, 1f},
                    new float[]{0.01f, 0.1565f, 0.3033f, 0.4484f, 0.5914f, 0.7274f, 0.8573f, 0.9731f, 1f},
                    new float[]{0.0082f, 0.1501f, 0.2897f, 0.4332f, 0.5755f, 0.7155f, 0.8558f, 0.9779f, 1f}, -0.0307f, 0.0662f),
            f("filter_fresh6", "Fresh 6", Family.FRESH,
                    new float[]{0.0051f, 0.1416f, 0.2774f, 0.4132f, 0.5516f, 0.6914f, 0.8291f, 0.9601f, 1f},
                    new float[]{0.0037f, 0.1347f, 0.2682f, 0.4053f, 0.547f, 0.6882f, 0.8287f, 0.9575f, 1f},
                    new float[]{0.0073f, 0.1481f, 0.2848f, 0.4257f, 0.5671f, 0.706f, 0.8454f, 0.9659f, 1f}, -0.0647f, 0.0399f),
            f("filter_fade1", "Fade 1", Family.FADE,
                    new float[]{0f, 0.1174f, 0.247f, 0.3782f, 0.509f, 0.6395f, 0.77f, 0.8961f, 1f},
                    new float[]{0f, 0.1234f, 0.2538f, 0.3849f, 0.5151f, 0.6445f, 0.7733f, 0.8977f, 1f},
                    new float[]{0f, 0.1241f, 0.2545f, 0.3855f, 0.5157f, 0.645f, 0.7739f, 0.8981f, 1f}, -0.9991f, -0.0033f),
            f("filter_fade2", "Fade 2", Family.FADE,
                    new float[]{0.0916f, 0.2255f, 0.3586f, 0.4877f, 0.6113f, 0.7264f, 0.8315f, 0.9257f, 1f},
                    new float[]{0.1025f, 0.2338f, 0.3645f, 0.4919f, 0.6139f, 0.7277f, 0.8318f, 0.9257f, 1f},
                    new float[]{0.1034f, 0.2352f, 0.3664f, 0.4939f, 0.6159f, 0.7298f, 0.8338f, 0.9268f, 1f}, -0.9989f, -0.0031f),
            f("filter_fade3", "Fade 3", Family.FADE,
                    new float[]{0f, 0.0869f, 0.184f, 0.2856f, 0.3932f, 0.5096f, 0.6361f, 0.7703f, 0.9059f},
                    new float[]{0f, 0.0697f, 0.1516f, 0.2423f, 0.3434f, 0.4592f, 0.5905f, 0.7326f, 0.8765f},
                    new float[]{0f, 0.0599f, 0.1319f, 0.2139f, 0.3079f, 0.4186f, 0.5477f, 0.6896f, 0.8336f}, -0.9987f, -0.0033f),
            f("filter_fade4", "Fade 4", Family.FADE,
                    new float[]{0f, 0.1126f, 0.2397f, 0.3706f, 0.5023f, 0.6339f, 0.7655f, 0.8933f, 1f},
                    new float[]{0f, 0.1112f, 0.2366f, 0.3662f, 0.497f, 0.6288f, 0.7615f, 0.8909f, 1f},
                    new float[]{0f, 0.1109f, 0.2362f, 0.3658f, 0.4967f, 0.6284f, 0.761f, 0.8903f, 1f}, -0.9991f, -0.0035f)
    ));
}
