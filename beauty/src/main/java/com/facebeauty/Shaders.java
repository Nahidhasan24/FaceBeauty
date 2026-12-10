package com.facebeauty;

/**
 * GLSL ES 1.00 sources (run on every GLES2/GLES3 GPU).
 *
 * Coordinate convention everywhere: "upright uv" = the image as displayed, u right, v up.
 * {@code uTexMatrix} maps upright uv to the input texture's own coordinates (camera rotation,
 * crop, or a bitmap flip), so the input is never copied just to straighten it.
 */
final class Shaders {

    /**
     * Warp operations the composite vertex shader accepts (2 faces x 24). 2 x 48 vec4 uniforms
     * plus 4 others stay well inside GLES2's guaranteed 128 vertex uniform vectors.
     */
    static final int MAX_OPS = 48;
    /** Faces whose neck/skin region the composite shader evaluates. */
    static final int MAX_BODY = 2;

    static final String FRAG_PRECISION =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n"
                    + "#else\n"
                    + "precision mediump float;\n"
                    + "#endif\n";

    /** Header for fragment shaders that read the input frame. */
    static String inputHeader(boolean oes) {
        return oes
                ? "#extension GL_OES_EGL_image_external : require\n" + FRAG_PRECISION
                + "#define INPUT_SAMPLER samplerExternalOES\n"
                : FRAG_PRECISION + "#define INPUT_SAMPLER sampler2D\n";
    }

    /** Full-screen pass; vIn is the upright uv already mapped into the input texture. */
    static final String QUAD_VS = ""
            + "attribute vec2 aPos;\n"
            + "uniform mat4 uTexMatrix;\n"
            + "uniform float uFlipY;\n"
            + "varying vec2 vUv;\n"
            + "varying vec2 vIn;\n"
            + "void main() {\n"
            + "  vUv = aPos;\n"
            + "  vIn = (uTexMatrix * vec4(aPos, 0.0, 1.0)).xy;\n"
            + "  gl_Position = vec4(aPos.x * 2.0 - 1.0, (aPos.y * 2.0 - 1.0) * uFlipY, 0.0, 1.0);\n"
            + "}\n";

    /** Draws a finished frame onto the screen with crop/letterbox, mirror and flip. */
    // uPosXform: upright placement (scale.xy, offset.zw). uPosRot: 2x2 output rotation, columns
    // (xy, zw), applied after placement so an upright image can be written into a sensor-oriented
    // buffer (see BeautyRenderer.Target#rotation). Identity is (1, 0, 0, 1).
    static final String PRESENT_VS = ""
            + "attribute vec2 aPos;\n"
            + "uniform vec4 uPosXform;\n"
            + "uniform vec4 uPosRot;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vUv = aPos;\n"
            + "  vec2 p = (aPos * 2.0 - 1.0) * uPosXform.xy + uPosXform.zw;\n"
            + "  gl_Position = vec4(mat2(uPosRot.xy, uPosRot.zw) * p, 0.0, 1.0);\n"
            + "}\n";

    static final String PRESENT_FS = FRAG_PRECISION
            + "uniform sampler2D uTex;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  gl_FragColor = vec4(texture2D(uTex, vUv).rgb, 1.0);\n"
            + "}\n";

    /** Straight copy of the input (used for the small frame handed to the landmark model). */
    static final String COPY_FS = ""
            + "uniform INPUT_SAMPLER uInput;\n"
            + "varying vec2 vIn;\n"
            + "void main() {\n"
            + "  gl_FragColor = vec4(texture2D(uInput, vIn).rgb, 1.0);\n"
            + "}\n";

    // 9-tap Gaussian done with 5 bilinear fetches (offsets/weights of the linear-sampling trick).
    private static final String GAUSS = ""
            + "const float O1 = 1.3846154;\n"
            + "const float O2 = 3.2307692;\n"
            + "const float W0 = 0.2270270;\n"
            + "const float W1 = 0.3162162;\n"
            + "const float W2 = 0.0702703;\n";

    /** Horizontal blur that also downsamples the input into the low-res buffer. */
    static final String BLUR_INPUT_FS = GAUSS
            + "uniform INPUT_SAMPLER uInput;\n"
            + "uniform vec2 uStepIn;\n"
            + "varying vec2 vIn;\n"
            + "void main() {\n"
            + "  vec2 o1 = uStepIn * O1;\n"
            + "  vec2 o2 = uStepIn * O2;\n"
            + "  vec3 c = texture2D(uInput, vIn).rgb * W0\n"
            + "      + (texture2D(uInput, vIn + o1).rgb + texture2D(uInput, vIn - o1).rgb) * W1\n"
            + "      + (texture2D(uInput, vIn + o2).rgb + texture2D(uInput, vIn - o2).rgb) * W2;\n"
            + "  gl_FragColor = vec4(c, 1.0);\n"
            + "}\n";

    /** Generic separable blur pass on a low-res texture. */
    static final String BLUR_FS = GAUSS
            + "uniform sampler2D uTex;\n"
            + "uniform vec2 uStep;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vec2 o1 = uStep * O1;\n"
            + "  vec2 o2 = uStep * O2;\n"
            + "  gl_FragColor = texture2D(uTex, vUv) * W0\n"
            + "      + (texture2D(uTex, vUv + o1) + texture2D(uTex, vUv - o1)) * W1\n"
            + "      + (texture2D(uTex, vUv + o2) + texture2D(uTex, vUv - o2)) * W2;\n"
            + "}\n";

    /**
     * Local mean absolute deviation of luminance around the blurred mean (horizontal half; a
     * vertical BLUR_FS pass finishes it). Stored x4 to use the 8-bit range well. This is the
     * "how much detail is here" signal the guided filter uses to keep edges.
     */
    /** Range of the light memory's stored warmth (log red/blue), see {@link #LIP_MEMORY_FS}. */
    static final float WARMTH_LO = -1f;
    static final float WARMTH_SPAN = 4f;
    /** Time constant of the light memory (s): white balance settles like a camera's, no flicker. */
    static final float LIGHT_TAU_S = 1.0f;
    /**
     * Time constant of the skin's warmth in the light memory (s): one person's skin under one
     * light does not change, while hands, a cup or a brush often cover a skin ref for a moment.
     */
    static final float SKIN_TAU_S = 3.0f;
    /**
     * How long (s) the light memory keeps a person's natural skin warmth (learnt under neutral
     * light) once no face is seen: after that the next face may be someone else.
     */
    static final float NATURAL_FORGET_S = 3.0f;

    /**
     * Light statistics shared by COMPOSITE_VS and LIP_MEMORY_FS (needs uMean, uRef[3], LUMA and
     * refAt): the scene colour (3x3 grid), warmth (log red/blue) and face 0's skin.
     */
    private static final String LIGHT_STATS = ""
            // Scene colour: the mean of a 3x3 grid over the frame.
            + "vec3 sceneColor() {\n"
            + "  vec3 s = vec3(0.0);\n"
            + "  for (int i = 0; i < 3; i++) {\n"
            + "    for (int j = 0; j < 3; j++) {\n"
            + "      s += refAt(vec2(float(i) + 0.5, float(j) + 0.5) / 3.0);\n"
            + "    }\n"
            + "  }\n"
            + "  return s / 9.0;\n"
            + "}\n"
            + "float warmth(vec3 c) { return log((c.r + 0.004) / (c.b + 0.004)); }\n"
            // Face 0's skin: fl = brightness, the mean of the five refs without the darkest and the
            // brightest (a beard, a fringe or a specular spot on one of them does not count); the
            // colour returned is that of the refs near that brightness.
            + "vec3 skinStats(out float fl) {\n"
            + "  vec3 k0 = refAt(uRef[0].xy);\n"
            + "  vec3 k1 = refAt(uRef[0].zw);\n"
            + "  vec3 k2 = refAt(uRef[1].xy);\n"
            + "  vec3 k3 = refAt(uRef[1].zw);\n"
            + "  vec3 k4 = refAt(uRef[2].xy);\n"
            + "  vec4 l = vec4(dot(k0, LUMA), dot(k1, LUMA), dot(k2, LUMA), dot(k3, LUMA));\n"
            + "  float l4 = dot(k4, LUMA);\n"
            + "  float lmin = min(min(min(l.x, l.y), min(l.z, l.w)), l4);\n"
            + "  float lmax = max(max(max(l.x, l.y), max(l.z, l.w)), l4);\n"
            + "  fl = (dot(l, vec4(1.0)) + l4 - lmin - lmax) / 3.0;\n"
            + "  vec3 kw = vec3(1.0) - smoothstep(vec3(0.03), vec3(0.12), abs(vec3(l.x, l.y, l.z) - fl)) + 0.01;\n"
            + "  vec2 kv = vec2(1.0) - smoothstep(vec2(0.03), vec2(0.12), abs(vec2(l.w, l4) - fl)) + 0.01;\n"
            + "  return (k0 * kw.x + k1 * kw.y + k2 * kw.z + k3 * kv.x + k4 * kv.y) / (kw.x + kw.y + kw.z + kv.x + kv.y);\n"
            + "}\n"
            // Warmth stored in two 8-bit channels (16 bits: slow settling must not stall on rounding).
            + "vec2 encWarmth(float w) {\n"
            + "  float v = clamp((w - (" + WARMTH_LO + ")) / " + WARMTH_SPAN + ", 0.0, 1.0) * 255.0;\n"
            + "  float hi = floor(v);\n"
            + "  return vec2(hi / 255.0, v - hi);\n"
            + "}\n"
            + "float decWarmth(vec2 e) { return (floor(e.x * 255.0 + 0.5) + e.y) / 255.0 * " + WARMTH_SPAN + " + (" + WARMTH_LO + "); }\n";

    /** Range of the lip memory's stored chroma difference (each way), see {@link #LIP_MEMORY_FS}. */
    static final float LIP_MEM_RANGE = 0.4f;

    /**
     * Frame memory, drawn into a (MAX_BODY + 2) x 1 target, ping-pong with {@code uPrev}. Texel
     * MAX_BODY is the light memory: the scene's and face 0's skin warmth (log red/blue, 16 bits
     * each, see LIGHT_STATS), settled over LIGHT_TAU_S, for COMPOSITE_VS's warm-light white balance.
     * Texel MAX_BODY + 1 is face 0's natural skin warmth: rg = the settled skin warmth while the
     * light is neutral and the face well lit (how warm this person's skin is without a cast; light
     * skin is less warm than brown), b = how long no face has been seen (forgotten at 1).
     * The others are the lip memory, one texel per face: rg = how this face's lips differ in chroma from the skin around the mouth,
     * divided by the skin's luma (so it holds as the light dims), 0.5 = none; b = how much it can
     * be trusted (0-1); a = how long the frame has disagreed with it (0-1). It learns only from
     * frames where the lips clearly differ from the skin, so a hand over the mouth (lip and skin
     * references alike) teaches it nothing; a lasting clear disagreement (another person, a new
     * lipstick in the video) makes it start over after about four seconds.
     */
    static final String LIP_MEMORY_FS = FRAG_PRECISION
            + "#define MAX_BODY " + MAX_BODY + "\n"
            + "#define RANGE " + LIP_MEM_RANGE + "\n"
            + "uniform sampler2D uMean;\n"
            + "uniform sampler2D uPrev;\n"
            + "uniform vec4 uRef[3];\n"  // face 0 skin refs, as COMPOSITE_VS
            + "uniform vec4 uLight;\n"   // light texel: x = scene settling rate, y = 1: start over, z = 1: a face is there, w = skin settling rate
            + "uniform float uForget;\n"  // natural skin texel: share of NATURAL_FORGET_S this frame took
            + "uniform vec4 uMkFace[MAX_BODY];\n"
            + "uniform vec4 uMkLip[MAX_BODY];\n"
            + "uniform vec4 uMkSkin[MAX_BODY];\n"
            + "uniform vec4 uState[MAX_BODY];\n" // x = learn weight (face there, landmarks trusted), y = 1: forget
            + "varying vec2 vUv;\n"
            + "const vec3 LUMA = vec3(0.299, 0.587, 0.114);\n"
            + "vec2 chroma(vec3 c) { return vec2(dot(c, vec3(-0.168736, -0.331264, 0.5)), dot(c, vec3(0.5, -0.418688, -0.081312))); }\n"
            + "vec3 refAt(vec2 uv) { return texture2D(uMean, uv).rgb; }\n"
            + LIGHT_STATS
            // The scene's warmth, robust to colourful things (a marigold garland, a pink curtain, a
            // screen) moving through the frame: the 3x3 grid cells' warmths, sorted, the two warmest
            // and the two coolest dropped, the middle five averaged weighted by brightness (near
            // black cells say little). A plain mean followed them and the face's colour drifted.
            + "float sceneWarmth() {\n"
            + "  float w[9];\n"
            + "  float y[9];\n"
            + "  for (int i = 0; i < 3; i++) {\n"
            + "    for (int j = 0; j < 3; j++) {\n"
            + "      vec3 c = refAt(vec2(float(i) + 0.5, float(j) + 0.5) / 3.0);\n"
            + "      w[i * 3 + j] = warmth(c);\n"
            + "      y[i * 3 + j] = dot(c, LUMA) + 0.02;\n"
            + "    }\n"
            + "  }\n"
            + "  for (int i = 0; i < 8; i++) {\n"
            + "    for (int j = 0; j < 8; j++) {\n"
            + "      if (j < 8 - i && w[j] > w[j + 1]) {\n"
            + "        float t = w[j]; w[j] = w[j + 1]; w[j + 1] = t;\n"
            + "        t = y[j]; y[j] = y[j + 1]; y[j + 1] = t;\n"
            + "      }\n"
            + "    }\n"
            + "  }\n"
            + "  float sw = 0.0;\n"
            + "  float sy = 0.0;\n"
            + "  for (int i = 2; i < 7; i++) {\n"
            + "    sw += w[i] * y[i];\n"
            + "    sy += y[i];\n"
            + "  }\n"
            + "  return sw / sy;\n"
            + "}\n"
            + "void main() {\n"
            + "  float fi = floor(vUv.x * float(MAX_BODY + 2));\n"
            // Last texel: face 0's natural skin warmth, learnt from the settled light texel (last
            // frame's) only while the light is neutral (no cast, not a cool screen) and the face is
            // well lit (a dark face reads warmer). COMPOSITE_VS lets the skin's correction go down to
            // it instead of a fixed floor, so light skin loses all of a later warm cast.
            + "  if (fi > float(MAX_BODY) + 0.5) {\n"
            + "    vec4 pn = texture2D(uPrev, vUv);\n"
            + "    float wn = decWarmth(pn.rg);\n"
            + "    float gone = pn.b;\n"
            + "    if (uLight.y > 0.5) {\n"
            + "      wn = " + WARMTH_LO + ";\n"
            + "      gone = 0.0;\n"
            + "    } else if (uLight.z > 0.5) {\n"
            + "      gone = 0.0;\n"
            + "      vec4 pw = texture2D(uPrev, vec2((float(MAX_BODY) + 0.5) / float(MAX_BODY + 2), 0.5));\n"
            + "      float ws = decWarmth(pw.rg);\n"
            + "      float wk = decWarmth(pw.ba);\n"
            + "      float fl;\n"
            + "      skinStats(fl);\n"
            + "      float sw = ws + min(wk, ws + " + Shaders.CAST_D + ");\n"
            + "      float learn = smoothstep(" + Shaders.CAST_T0 + ", " + (Shaders.CAST_T0 - 0.3f) + ", sw)\n"
            + "          * smoothstep(-0.1, 0.05, ws) * smoothstep(0.25, 0.35, fl)\n"
            + "          * step(" + (WARMTH_LO + 0.01f) + ", wk);\n"
            + "      if (wn <= " + (WARMTH_LO + 0.01f) + ") { if (learn > 0.5) wn = wk; }\n"
            + "      else wn = mix(wn, wk, uLight.w * learn);\n"
            + "    } else {\n"
            + "      gone = min(1.0, gone + uForget);\n"
            + "      if (gone >= 1.0) wn = " + WARMTH_LO + ";\n"
            + "    }\n"
            + "    gl_FragColor = vec4(encWarmth(wn), gone, 0.0);\n"
            + "    return;\n"
            + "  }\n"
            // Texel MAX_BODY: the scene's and the skin's warmth, settled over time (COMPOSITE_VS reads it).
            + "  if (fi >= float(MAX_BODY)) {\n"
            + "    float fl;\n"
            + "    vec3 skc = skinStats(fl);\n"
            + "    vec2 now = vec2(sceneWarmth(), warmth(skc));\n"
            + "    vec4 pw = texture2D(uPrev, vUv);\n"
            + "    vec2 w = vec2(decWarmth(pw.rg), decWarmth(pw.ba));\n"
            // Starting over: take this frame as it is. Skin warmth "unknown" is the bottom of the
            // range, which COMPOSITE_VS never reads as a cast; it is learnt at once when a face shows.
            + "    if (uLight.y > 0.5) w = vec2(now.x, " + WARMTH_LO + ");\n"
            + "    else w.x = mix(w.x, now.x, uLight.x);\n"
            + "    if (uLight.z > 0.5) w.y = w.y <= " + (WARMTH_LO + 0.01f) + " ? now.y : mix(w.y, now.y, uLight.w);\n"
            + "    gl_FragColor = vec4(encWarmth(w.x), encWarmth(w.y));\n"
            + "    return;\n"
            + "  }\n"
            + "  vec4 fa = uMkFace[0];\n"
            + "  vec4 fl = uMkLip[0];\n"
            + "  vec4 fs = uMkSkin[0];\n"
            + "  vec4 st = uState[0];\n"
            + "  for (int i = 1; i < MAX_BODY; i++) {\n"
            + "    if (float(i) == fi) {\n"
            + "      fa = uMkFace[i];\n"
            + "      fl = uMkLip[i];\n"
            + "      fs = uMkSkin[i];\n"
            + "      st = uState[i];\n"
            + "    }\n"
            + "  }\n"
            + "  vec4 prev = texture2D(uPrev, vUv);\n"
            + "  if (st.y > 0.5) {\n"
            + "    gl_FragColor = vec4(0.5, 0.5, 0.0, 0.0);\n"
            + "    return;\n"
            + "  }\n"
            + "  vec3 lip = (texture2D(uMean, fl.xy).rgb + texture2D(uMean, fl.zw).rgb) * 0.5;\n"
            + "  vec3 sk = (texture2D(uMean, fs.xy).rgb + texture2D(uMean, fs.zw).rgb + texture2D(uMean, fa.zw).rgb) / 3.0;\n"
            + "  vec2 now = (chroma(lip) - chroma(sk)) / max(dot(sk, LUMA), 0.04);\n"
            + "  vec2 dm = (prev.rg - 0.5) * (2.0 * RANGE);\n"
            + "  float valid = prev.b;\n"
            + "  float clear = smoothstep(0.03, 0.07, length(now)) * st.x;\n"
            + "  float agree = 1.0 - smoothstep(0.04, 0.08, distance(now, dm));\n"
            // Empty: learn fast. Known: follow slow changes (light) only while they agree.
            + "  float k = clear * mix(0.3, 0.15 * agree, step(0.5, valid));\n"
            + "  dm = mix(dm, now, k);\n"
            + "  valid = min(1.0, valid + clear * 0.08);\n"
            + "  float off = prev.a;\n"
            + "  off = valid >= 0.5 ? clamp(off + clear * (1.0 - agree) / 128.0 - agree * clear / 32.0, 0.0, 1.0) : 0.0;\n"
            + "  if (off >= 1.0) {\n"
            + "    dm = vec2(0.0);\n"
            + "    valid = 0.0;\n"
            + "    off = 0.0;\n"
            + "  }\n"
            + "  gl_FragColor = vec4(clamp(dm / (2.0 * RANGE) + 0.5, 0.0, 1.0), valid, off);\n"
            + "}\n";

    static final String DEV_FS = GAUSS
            + "uniform INPUT_SAMPLER uInput;\n"
            + "uniform sampler2D uMean;\n"
            + "uniform vec2 uStepIn;\n"
            + "uniform vec2 uStep;\n"
            + "varying vec2 vUv;\n"
            + "varying vec2 vIn;\n"
            + "const vec3 LUMA = vec3(0.299, 0.587, 0.114);\n"
            + "float dev(float k) {\n"
            + "  return abs(dot(texture2D(uInput, vIn + uStepIn * k).rgb\n"
            + "      - texture2D(uMean, vUv + uStep * k).rgb, LUMA));\n"
            + "}\n"
            + "void main() {\n"
            + "  float d = dev(0.0) * W0 + (dev(O1) + dev(-O1)) * W1 + (dev(O2) + dev(-O2)) * W2;\n"
            + "  gl_FragColor = vec4(min(d * 4.0, 1.0), 0.0, 0.0, 1.0);\n"
            + "}\n";

    /** Feathered region polygons: R skin, G lips, B eyes, A inner mouth (teeth). */
    static final String MASK_VS = ""
            + "attribute vec2 aPos;\n"
            + "attribute float aVal;\n"
            + "varying float vVal;\n"
            + "void main() {\n"
            + "  vVal = aVal;\n"
            + "  gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0);\n"
            + "}\n";

    static final String MASK_FS = ""
            + "precision mediump float;\n"
            + "uniform vec4 uColor;\n"
            + "varying float vVal;\n"
            + "void main() {\n"
            + "  gl_FragColor = uColor * vVal;\n"
            + "}\n";

    /**
     * Face mesh with canonical UVs: rasterizes the UV-space makeup texture onto the tracked face
     * (R blush, G eyeshadow, B eyeliner), in input space like the region masks.
     */
    static final String MAKEUP_VS = ""
            + "attribute vec2 aPos;\n"
            + "attribute vec2 aUv;\n"
            + "varying vec2 vTex;\n"
            + "void main() {\n"
            + "  vTex = aUv;\n"
            + "  gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0);\n"
            + "}\n";

    static final String MAKEUP_FS = ""
            + "precision mediump float;\n"
            + "uniform sampler2D uTex;\n"
            + "uniform float uFade;\n"
            + "varying vec2 vTex;\n"
            + "void main() {\n"
            // All four channels are data (A = lashes / smile-line folds), so alpha must pass through.
            + "  gl_FragColor = texture2D(uTex, vTex) * uFade;\n"
            + "}\n";

    /**
     * Mesh warp. Each op is a smooth bump-weighted displacement in pixel space:
     * q -= w * (scale * (q - center) + move), w = (1 - |q - center|^2 / r^2)^2.
     * scale > 0 magnifies (eyes), move translates content (jaw, chin, nose). Computed per vertex
     * of a fine grid so the fragment shader pays nothing for warping.
     */
    /**
     * Warm-light white balance (COMPOSITE_VS / COMPOSITE_FS). Warmth = log(red / blue) of the
     * low-res mean: a 3x3 grid over the frame (scene) and the face's skin refs. Neutral-lit frames
     * stay below CAST_T0 for scene + skin warmth (the skin's term capped at the scene's +
     * CAST_D); the cast amount (log red/blue to take out) is CAST_K x (sum - CAST_S0), faded in
     * from CAST_T0 to CAST_T1 and capped at CAST_MAX. The frame takes CAST_FRAME of it, skin
     * CAST_SKIN, but skin warmth never drops below CAST_FLOOR, or below this person's own skin
     * warmth (down to CAST_FLOOR_MIN) once the light memory has seen them in neutral light,
     * which lets light skin lose the whole cast. Measured on dim/dark warm test
     * clips and well-lit clips (see CHANGELOG).
     */
    static final float CAST_K = 0.5f;
    static final float CAST_S0 = 0.75f;
    static final float CAST_T0 = 1.05f;
    static final float CAST_T1 = 1.35f;
    static final float CAST_D = 0.3f;
    static final float CAST_MAX = 0.8f;
    static final float CAST_FRAME = 0.6f;
    static final float CAST_SKIN = 1.2f;
    static final float CAST_FLOOR = 0.45f;
    /**
     * Lowest skin warmth the correction may reach when the light memory has learnt this person's
     * natural skin warmth under neutral light (light skin is ~0.1-0.4, brown ~0.45-0.85): CAST_FLOOR
     * then gives way to it, down to here (a cool screen while learning must not make skin grey).
     */
    static final float CAST_FLOOR_MIN = 0.2f;

    static final String COMPOSITE_VS = ""
            + "#define MAX_OPS " + MAX_OPS + "\n"
            + "#define MAX_BODY " + MAX_BODY + "\n"
            + "#define CAST_K " + CAST_K + "\n"
            + "#define CAST_T0 " + CAST_T0 + "\n"
            + "#define CAST_T1 " + CAST_T1 + "\n"
            + "#define CAST_D " + CAST_D + "\n"
            + "#define CAST_S0 " + CAST_S0 + "\n"
            + "#define CAST_MAX " + CAST_MAX + "\n"
            + "#define CAST_SKIN " + CAST_SKIN + "\n"
            + "#define CAST_FLOOR " + CAST_FLOOR + "\n"
            + "#define CAST_FLOOR_MIN " + CAST_FLOOR_MIN + "\n"
            + "attribute vec2 aPos;\n"
            + "uniform vec4 uPosXform;\n"
            + "uniform vec4 uPosRot;\n"
            + "uniform vec2 uWarpSize;\n"
            + "uniform int uOpCount;\n"
            + "uniform vec4 uOpA[MAX_OPS];\n" // center.xy, 1/r^2, scale
            + "uniform vec4 uOpB[MAX_OPS];\n" // move.xy
            + "varying vec2 vUv;\n"
            // Per-frame light statistics for the fragment shader, read here from the
            // low-res mean (vertex texture fetch: a few hundred vertices instead of every pixel; the
            // values are the same at every vertex, so the varying is a constant). x = low-light
            // exposure gain for the face, y = how dark the room is (0 = well lit, 1 = dim room),
            // z = the face's skin brightness, w = how much of the dim-room lift applies.
            + "varying vec4 vLow;\n"
            // How dark the whole scene is (0 = lit, 1 = dark room), with or without a face.
            + "varying float vScene;\n"
            // Warm-light (tungsten, yellow bulb) white balance: rgb = the gains for the whole cast
            // (1 = none), w = the share of it skin takes (the frame takes CAST_FRAME).
            + "varying vec4 vCast;\n"
            + "#ifndef NO_VTF\n"
            + "uniform sampler2D uMean;\n"
            + "uniform vec4 uRef[3];\n" // face 0 skin refs (uv): cheeks; forehead; chin, -, presence
            + "uniform vec4 uLow;\n"    // x = low-light lift amount, y = warm-cast correction amount
            + "#ifdef LIP_MEM\n"
            + "uniform sampler2D uLipMem;\n" // LIP_MEMORY_FS output; texel MAX_BODY = settled warmth
            + "#endif\n"
            + "const vec3 LUMA = vec3(0.299, 0.587, 0.114);\n"
            + "vec3 refAt(vec2 uv) { return texture2D(uMean, uv).rgb; }\n"
            + LIGHT_STATS
            + "void lowLight(vec3 sc) {\n"
            + "  float sl = dot(sc, LUMA);\n"
            + "  float fl;\n"
            + "  vec3 skc = skinStats(fl);\n"
            // Dim room = the face AND the scene are dark (dark skin in a bright room is not).
            + "  float dim = smoothstep(0.46, 0.26, fl) * smoothstep(0.48, 0.30, sl) * uRef[2].w;\n"
            + "  float g = mix(1.0, clamp(0.42 / max(fl, 0.05), 1.0, 1.6), dim * uLow.x);\n"
            + "  vLow = vec4(g, dim, fl, dim * uLow.x);\n"
            + "}\n"
            + "#ifdef LIP_MEM\n"
            // Warm cast (tungsten, yellow bulbs): the warmth (log red/blue) of the scene plus that of
            // the face's skin (the refs near the trimmed brightness: a beard or a highlight does not
            // count), the skin's capped at the scene's + CAST_D so warm skin (olive, golden, brown) in
            // a neutral room does not add up to a cast. Only past what neutral-lit frames reach
            // (CAST_T0) is it a cast. The correction is a white balance: red down, blue up, in the
            // direction a tungsten bulb shifts skin, scaled so the skin keeps its brightness. The
            // skin takes more of it than the frame (w = its share), but is never made cooler than
            // natural skin is under neutral light (CAST_FLOOR): brown skin does not turn grey or pink.
            // Light skin is naturally less warm than that floor, and pixels cannot tell light skin in
            // warm light from brown skin in neutral light; so when the light memory has seen this
            // face in neutral light it knows: the floor becomes that face's own warmth (wn).
            // The warmths come settled over time from the light memory (LIP_MEMORY_FS): measured
            // fresh each frame they jump as hands or bright objects cross the grid, and the face's
            // colour would pump. The memory keeps the skin's warmth while the face is briefly lost,
            // so the correction holds instead of switching off and on; its brightness is kept for
            // a typical skin colour (not this frame's refs, which come and go with the face).
            // Without the memory (8 texture units) the cast is off (uLow.y = 0).
            + "void warmCast() {\n"
            + "  vec4 lm = texture2D(uLipMem, vec2((float(MAX_BODY) + 0.5) / float(MAX_BODY + 2), 0.5));\n"
            + "  float ws = decWarmth(lm.rg);\n"
            + "  float wk = decWarmth(lm.ba);\n"
            + "  float wn = decWarmth(texture2D(uLipMem, vec2((float(MAX_BODY) + 1.5) / float(MAX_BODY + 2), 0.5)).rg);\n"
            + "  float fl0 = wn > " + (WARMTH_LO + 0.01f) + " ? clamp(wn, CAST_FLOOR_MIN, CAST_FLOOR) : CAST_FLOOR;\n"
            + "  float sw = ws + min(wk, ws + CAST_D);\n"
            + "  float t = CAST_K * (sw - CAST_S0) * smoothstep(CAST_T0, CAST_T1, sw);\n"
            + "  t = min(t, CAST_MAX) * uLow.y;\n"
            + "  float ts = min(CAST_SKIN * t, max(wk - fl0, 0.0));\n"
            + "  vec3 gn = exp(vec3(-0.3, 0.0, 0.7) * t);\n"
            + "  vec3 skc = vec3(0.78, 0.58, 0.48);\n"
            + "  vCast = vec4(gn * (dot(skc, LUMA) / max(dot(skc * gn, LUMA), 0.01)), ts / max(t, 0.001));\n"
            + "}\n"
            + "#endif\n"
            + "#endif\n"
            + "void main() {\n"
            + "  vLow = vec4(1.0, 0.0, 0.0, 0.0);\n"
            + "  vScene = 0.0;\n"
            + "  vCast = vec4(1.0);\n"
            + "#ifndef NO_VTF\n"
            + "  vec3 sc = sceneColor();\n"
            + "  vScene = smoothstep(0.40, 0.22, dot(sc, LUMA));\n"
            + "  if (uRef[2].w > 0.0) lowLight(sc);\n"
            + "#ifdef LIP_MEM\n"
            + "  if (uLow.y > 0.0) warmCast();\n"
            + "#endif\n"
            + "#endif\n"
            + "  vec2 q = aPos * uWarpSize;\n"
            + "  for (int i = 0; i < MAX_OPS; i++) {\n"
            + "    if (i >= uOpCount) break;\n"
            + "    vec4 a = uOpA[i];\n"
            + "    vec2 d = q - a.xy;\n"
            + "    float t = max(0.0, 1.0 - dot(d, d) * a.z);\n"
            + "    q -= (t * t) * (a.w * d + uOpB[i].xy);\n"
            + "  }\n"
            + "  vUv = q / uWarpSize;\n"
            + "  vec2 p = (aPos * 2.0 - 1.0) * uPosXform.xy + uPosXform.zw;\n"
            + "  gl_Position = vec4(mat2(uPosRot.xy, uPosRot.zw) * p, 0.0, 1.0);\n"
            + "}\n";

    /** Everything else, in one full-resolution pass. */
    static final String COMPOSITE_FS = ""
            + "#define MAX_BODY " + MAX_BODY + "\n"
            + "#define CAST_FRAME " + CAST_FRAME + "\n"
            + "uniform INPUT_SAMPLER uInput;\n"
            + "uniform sampler2D uMean;\n"
            + "uniform sampler2D uDev;\n"
            + "uniform sampler2D uMask;\n"
            + "uniform mat4 uTexMatrix;\n"
            + "uniform vec2 uInStepX;\n"
            + "uniform vec2 uInStepY;\n"
            + "uniform vec2 uSize;\n"
            + "uniform float uSmoothMix;\n"
            + "uniform float uEps;\n"
            + "uniform float uGrain;\n"       // fine skin texture put back after smoothing
            + "uniform vec4 uWide;\n"         // wider smoothing base: low-res step (xy), amount (z), skin chroma from it (w)
            + "uniform float uSharpen;\n"
            + "uniform float uFaceClarity;\n" // eyes, brows, lips, hair: crisper as the skin gets smoother
            + "uniform float uWhiteLift;\n"   // lightness lift (mid-tones; blacks stay deep)
            + "uniform float uWhitePink;\n"   // skin colour toward a clean pink-white
            + "uniform float uWhiteAll;\n"   // 0 = skin only, 1 = whole frame (the lift)
            + "uniform float uGlow;\n"        // soft glow on the skin's highlights
            + "uniform float uRosy;\n"
            + "uniform float uTan;\n"
            + "uniform vec4 uImage;\n"      // brightness, contrast, saturation, warmth (-1..1)
            + "uniform vec4 uLip;\n"
            + "uniform float uGloss;\n"
            + "uniform float uTeeth;\n"
            + "uniform float uEyeBright;\n"
            + "uniform float uBodySkin;\n"
            + "uniform int uBodyCount;\n"
            + "uniform vec4 uBodyA[MAX_BODY];\n" // center.xy, axis.xy
            + "uniform vec4 uBodyB[MAX_BODY];\n" // 1/rx, 1/ry, presence, bindi-zone radius (px)
            + "uniform vec4 uBindi[MAX_BODY];\n" // bindi zone per face: segment from xy to zw (px)
            + "uniform float uBlemish;\n"         // blemish removal strength, 0 = off
            + "uniform float uBlemishR;\n"        // spot-detector ring radius (input px)
            + "uniform sampler2D uMakeup;\n" // MakeupTexture regions: r blush, g lid, b lash line, a lashes
            + "uniform vec4 uMkFace[MAX_BODY];\n" // up axis (xy, unit, px), uv of the skin below the lower lip (zw)
            + "uniform vec4 uMkLip[MAX_BODY];\n"  // uv of the upper / lower lip middles (colour refs)
            + "uniform vec4 uMkSkin[MAX_BODY];\n" // uv of the skin beside the mouth corners
            + "uniform vec4 uMkBrow[MAX_BODY];\n" // uv of the forehead skin above each brow
            + "#ifdef LIP_MEM\n"
            + "uniform sampler2D uLipMem;\n" // LIP_MEMORY_FS output: one texel per face
            + "#endif\n"
            + "uniform vec4 uBlush;\n"  // rgb, amount
            + "uniform vec4 uShadow;\n"
            + "uniform vec4 uLiner;\n"
            + "uniform sampler2D uBrows;\n" // r = brow powder density (BrowTexture on the mesh)
            + "uniform vec4 uBrow;\n"       // rgb, amount
            + "uniform sampler2D uLut;\n"
            + "uniform vec4 uLutP;\n"   // N, columns, 1/width, 1/height
            + "uniform float uGrade;\n"
            + "#define MAX_IRIS " + (MAX_BODY * 2) + "\n"
            + "uniform sampler2D uRegions;\n" // r under-eye, g eye opening, b highlight, a folds
            + "uniform vec4 uRetouch;\n"      // dark circles, smile lines, highlight, eye whites
            + "uniform vec4 uSkinTint;\n"     // rgb, amount
            + "uniform vec4 uLens;\n"         // rgb, amount
            + "uniform vec4 uLash;\n"         // rgb, amount
            + "uniform int uIrisCount;\n"
            + "uniform vec4 uIris[MAX_IRIS];\n" // centre.xy, radius (px), presence
            + "varying vec2 vUv;\n"
            + "varying float vScene;\n" // how dark the scene is, face or not (COMPOSITE_VS)
            + "varying vec4 vLow;\n" // dim-room lift, dim factor, face brightness, lift amount (COMPOSITE_VS)
            + "varying vec4 vCast;\n" // warm-light white balance: gains, skin's share (COMPOSITE_VS)
            + "const vec3 LUMA = vec3(0.299, 0.587, 0.114);\n"
            + "float luma(vec3 c) { return dot(c, LUMA); }\n"
            // Pegtop soft light: tints while keeping the skin's own shading.
            + "vec3 softLight(vec3 b, vec3 s) { return (1.0 - 2.0 * s) * b * b + 2.0 * s * b; }\n"
            // N^3 LUT stored as N slices of NxN laid out in a grid; trilinear via two lookups.
            + "vec3 applyLut(vec3 c) {\n"
            + "  float n1 = uLutP.x - 1.0;\n"
            + "  float b = c.b * n1;\n"
            + "  float s0 = floor(b);\n"
            + "  float s1 = min(s0 + 1.0, n1);\n"
            + "  vec2 rg = c.rg * n1 + 0.5;\n"
            + "  vec2 t0 = (vec2(mod(s0, uLutP.y), floor(s0 / uLutP.y)) * uLutP.x + rg) * uLutP.zw;\n"
            + "  vec2 t1 = (vec2(mod(s1, uLutP.y), floor(s1 / uLutP.y)) * uLutP.x + rg) * uLutP.zw;\n"
            + "  return mix(texture2D(uLut, t0).rgb, texture2D(uLut, t1).rgb, b - s0);\n"
            + "}\n"
            // W3C "color" blend: hue/saturation of c, given luminance, clipped back into gamut.
            + "vec3 setLum(vec3 c, float l) {\n"
            + "  c += l - luma(c);\n"
            + "  float y = luma(c);\n"
            + "  float n = min(min(c.r, c.g), c.b);\n"
            + "  float x = max(max(c.r, c.g), c.b);\n"
            + "  if (n < 0.0) c = y + (c - y) * y / max(y - n, 1e-4);\n"
            + "  if (x > 1.0) c = y + (c - y) * (1.0 - y) / max(x - y, 1e-4);\n"
            + "  return c;\n"
            + "}\n"
            // Soft YCbCr skin classifier; covers light to dark skin tones.
            + "float skinProb(vec3 c) {\n"
            + "  float cb = dot(c, vec3(-0.168736, -0.331264, 0.5)) + 0.5;\n"
            + "  float cr = dot(c, vec3(0.5, -0.418688, -0.081312)) + 0.5;\n"
            + "  return smoothstep(0.26, 0.31, cb) * (1.0 - smoothstep(0.50, 0.55, cb))\n"
            + "       * smoothstep(0.50, 0.535, cr) * (1.0 - smoothstep(0.68, 0.72, cr))\n"
            + "       * smoothstep(0.06, 0.18, luma(c));\n"
            + "}\n"
            // Chroma as a 2D vector (Cb, Cr): hue and saturation without brightness.
            + "vec2 chroma(vec3 c) { return vec2(dot(c, vec3(-0.168736, -0.331264, 0.5)), dot(c, vec3(0.5, -0.418688, -0.081312))); }\n"
            + "vec3 fromYc(float y, vec2 q) { return vec3(y + 1.402 * q.y, y - 0.344136 * q.x - 0.714136 * q.y, y + 1.772 * q.x); }\n"
            // Where chroma q lies from a skin colour s (0) to the lip colour l (1).
            + "float lipT(vec2 q, vec2 l, vec2 s) {\n"
            + "  vec2 d = l - s;\n"
            + "  return clamp(dot(q - s, d) / max(dot(d, d), 1e-5), -0.5, 1.5);\n"
            + "}\n"
            // Redness relative to brightness, so it means the same on light and brown skin.
            + "float redness(vec3 c) { return (c.r - c.g) / max(luma(c), 0.08); }\n"
            // One tap of the blemish detector's ring: darkest, brightest, reddest, and the sum.
            + "void ringTap(vec2 at, inout float lo, inout float hi, inout float rd, inout vec3 sum) {\n"
            + "  vec3 t = texture2D(uInput, at).rgb;\n"
            + "  float l = luma(t);\n"
            + "  lo = min(lo, l);\n"
            + "  hi = max(hi, l);\n"
            + "  rd = max(rd, redness(t));\n"
            + "  sum += t;\n"
            + "}\n"
            + "void main() {\n"
            + "  vec2 inUv = (uTexMatrix * vec4(vUv, 0.0, 1.0)).xy;\n"
            + "  vec3 src = texture2D(uInput, inUv).rgb;\n"
            + "  vec3 mean = texture2D(uMean, vUv).rgb;\n"
            + "  vec4 m = texture2D(uMask, vUv);\n"
            // Neck/ears: skin-coloured pixels inside an ellipse hanging below each face.
            + "  float body = 0.0;\n"
            + "  vec2 p = vUv * uSize;\n"
            + "  for (int i = 0; i < MAX_BODY; i++) {\n"
            + "    if (i >= uBodyCount) break;\n"
            + "    vec2 d = p - uBodyA[i].xy;\n"
            + "    vec2 ax = uBodyA[i].zw;\n"
            + "    vec2 l = vec2(dot(d, ax), dot(d, vec2(-ax.y, ax.x))) * uBodyB[i].xy;\n"
            + "    body = max(body, (1.0 - smoothstep(0.7, 1.0, length(l))) * uBodyB[i].z);\n"
            + "  }\n"
            // Head and neck, before the skin test: where face clarity may go (eyes, brows, hair).
            + "  float near = body;\n"
            // The skin classifier only matters on/around faces; the background skips it.
            + "  float sp = (m.r > 0.0 || body * uBodySkin > 0.0) ? skinProb(src) : 0.0;\n"
            + "  body *= sp * uBodySkin;\n"
            + "  float faceSkin = m.r * mix(0.4, 1.0, sp);\n"
            // 0. Blemishes: an isolated dark or red spot at spot size, i.e. darker/redder than
            // every tap of a ring around it (lines, edges and bigger features such as nostrils
            // have dark taps on the ring, or darken the blurred mean too), is replaced by the
            // ring's average skin plus a little fine texture. All taps sit on texel corners, so
            // each is a free 2x2 average (less camera noise, so no flicker). Thresholds are
            // relative to the local brightness, so brown skin works like light skin.
            + "  float blA = 0.0;\n"
            + "  if (uBlemish > 0.0 && faceSkin > 0.01) {\n"
            + "    vec2 c0 = inUv + (uInStepX + uInStepY) * 0.5;\n"
            + "    vec3 t0 = texture2D(uInput, c0).rgb;\n"
            + "    vec3 t1 = texture2D(uInput, c0 + uInStepX * 1.5).rgb;\n"
            + "    vec3 t2 = texture2D(uInput, c0 - uInStepX * 1.5).rgb;\n"
            + "    vec3 t3 = texture2D(uInput, c0 + uInStepY * 1.5).rgb;\n"
            + "    vec3 t4 = texture2D(uInput, c0 - uInStepY * 1.5).rgb;\n"
            + "    float lo = 1.0;\n"
            + "    float hi = 0.0;\n"
            + "    float rd = -10.0;\n"
            + "    vec3 sum = vec3(0.0);\n"
            + "    vec2 rx = uInStepX * uBlemishR;\n"
            + "    vec2 ry = uInStepY * uBlemishR;\n"
            + "    ringTap(c0 + rx * 0.9238795 + ry * 0.3826834, lo, hi, rd, sum);\n"
            + "    ringTap(c0 + rx * 0.3826834 + ry * 0.9238795, lo, hi, rd, sum);\n"
            + "    ringTap(c0 - rx * 0.3826834 + ry * 0.9238795, lo, hi, rd, sum);\n"
            + "    ringTap(c0 - rx * 0.9238795 + ry * 0.3826834, lo, hi, rd, sum);\n"
            + "    ringTap(c0 - rx * 0.9238795 - ry * 0.3826834, lo, hi, rd, sum);\n"
            + "    ringTap(c0 - rx * 0.3826834 - ry * 0.9238795, lo, hi, rd, sum);\n"
            + "    ringTap(c0 + rx * 0.3826834 - ry * 0.9238795, lo, hi, rd, sum);\n"
            + "    ringTap(c0 + rx * 0.9238795 - ry * 0.3826834, lo, hi, rd, sum);\n"
            + "    vec3 avg = sum * 0.125;\n"
            + "    vec4 tl = vec4(luma(t1), luma(t2), luma(t3), luma(t4));\n"
            // Centre = darkest / reddest of five taps: the whole spot, rim included, is found.
            + "    float lc = min(luma(t0), min(min(tl.x, tl.y), min(tl.z, tl.w)));\n"
            + "    float rc = max(redness(t0), max(max(redness(t1), redness(t2)), max(redness(t3), redness(t4))));\n"
            + "    float inv = 1.0 / max(lo, 0.05);\n"
            + "    float dark = (lo - lc) * inv;\n"
            // A thin line (hair strand, crease) is dark along one axis and bright across it.
            + "    vec4 rel = (lo - tl) * inv;\n"
            + "    float line = max(max(min(rel.x, rel.y) - max(rel.z, rel.w), min(rel.z, rel.w) - max(rel.x, rel.y)), 0.0);\n"
            + "    dark -= line * 2.0;\n"
            + "    float red = rc - rd;\n"
            + "    float spot = smoothstep(0.035, 0.09, max(dark, red * 0.5));\n"
            // Very dark and not red = a mole: kept at low strength, faded only near the top.
            + "    spot *= 1.0 - smoothstep(0.25, 0.45, dark) * (1.0 - smoothstep(0.03, 0.08, red)) * (1.0 - uBlemish);\n"
            // Nostrils, folds and other big features also darken the blurred mean; spots barely do.
            + "    spot *= 1.0 - smoothstep(0.08, 0.16, (hi - luma(mean)) / max(hi, 0.05));\n"
            + "    spot *= skinProb(avg);\n"
            // Never take a bindi (between the brows, up the forehead centre).
            + "    for (int i = 0; i < MAX_BODY; i++) {\n"
            + "      if (i >= uBodyCount) break;\n"
            + "      vec4 bz = uBindi[i];\n"
            + "      vec2 ab = bz.zw - bz.xy;\n"
            + "      float bt = clamp(dot(p - bz.xy, ab) / max(dot(ab, ab), 1.0), 0.0, 1.0);\n"
            + "      spot *= smoothstep(0.7, 1.0, length(p - bz.xy - ab * bt) / max(uBodyB[i].w, 1.0));\n"
            + "    }\n"
            + "    blA = spot * min(1.0, uBlemish * 1.4) * min(1.0, faceSkin * 1.5);\n"
            + "    vec3 fine = clamp(src - (t1 + t2 + t3 + t4) * 0.25, -0.02, 0.02) * 0.6;\n"
            + "    src = mix(src, avg + fine, blA);\n"
            + "  }\n"
            // Tone (whitening/rosy) also covers the eye area at reduced strength so the whole
            // face shifts evenly; smoothing still skips the eyes.
            + "  float skin = max(faceSkin, body);\n"
            + "  float tone = max(skin, m.b * 0.7);\n"
            + "  vec3 c = src;\n"
            + "  float eye = m.b * uEyeBright;\n"
            // Face clarity: the features (not skin) around each face get local contrast against the
            // blurred mean (no extra texture reads); the eyes also get the fine unsharp mask.
            // In a dim room (noisy, soft frames) the clarity and the texture restore back off: they
            // would mostly sharpen noise.
            + "  float dim = vLow.y;\n"
            + "  float fc = uFaceClarity * near * (1.0 - skin) * (1.0 - 0.6 * dim);\n"
            + "  float w = uSharpen * (1.0 - 0.85 * skin) + (eye + fc * m.b) * 0.9;\n"
            // Smoothing trusts the face mask more than the colour classifier: hazy or grey video
            // (low skin probability) still gets even skin; edges are kept by the guided filter.
            + "  float sk = max(m.r * mix(0.4, 1.0, sp), body * 0.5) * uSmoothMix;\n"
            // 4-neighbour average: feeds both sharpening and the skin-texture restore below.
            + "  vec3 nb = src;\n"
            + "  if (w > 0.001 || sk > 0.001) {\n"
            + "    nb = (texture2D(uInput, inUv + uInStepX).rgb + texture2D(uInput, inUv - uInStepX).rgb\n"
            + "        + texture2D(uInput, inUv + uInStepY).rgb + texture2D(uInput, inUv - uInStepY).rgb) * 0.25;\n"
            // A healed spot must not come back through the texture/sharpen terms (src - nb).
            + "    nb = mix(nb, src, blA);\n"
            + "  }\n"
            // 1. Fast guided filter: flat skin -> local mean, edges/features (high deviation) kept.
            // Then put back a little of the finest (pore-scale) texture so skin looks smooth but
            // real instead of plastic; clamped so blemish edges and noise spikes stay removed.
            + "  if (sk > 0.001) {\n"
            + "    float dv = texture2D(uDev, vUv).r * 0.25;\n"
            + "    dv *= dv;\n"
            // Wider base: four diagonal taps of the low-res mean one blur radius out even out tone
            // patches a little bigger than the blur, not only fine texture. Where they disagree with
            // the mean (hairline, jaw, nostrils) the narrow mean stays, so nothing bleeds in.
            + "    vec3 base = mean;\n"
            + "    if (uWide.z > 0.0) {\n"
            + "      vec2 d2 = vec2(uWide.x, -uWide.y);\n"
            + "      vec3 wide = (texture2D(uMean, vUv + uWide.xy).rgb + texture2D(uMean, vUv - uWide.xy).rgb\n"
            + "          + texture2D(uMean, vUv + d2).rgb + texture2D(uMean, vUv - d2).rgb) * 0.25;\n"
            + "      base = mix(mean, wide, uWide.z * (1.0 - smoothstep(0.02, 0.06, abs(luma(wide) - luma(mean)))));\n"
            + "    }\n"
            // In a dim room the edge threshold rises (more of the noisy mid-detail counts as flat).
            + "    vec3 sm = base + (dv / (dv + uEps * (1.0 + 4.0 * dim))) * (src - base);\n"
            + "    c = mix(src, sm, sk);\n"
            + "    c += clamp(src - nb, -0.035, 0.035) * (sk * uGrain * (1.0 - dim));\n"
            // Skin chroma comes partly from the smooth base (scaled to this pixel's brightness; most of
            // it in a dim room): colour speckle a phone's ISP leaves goes, the luma detail stays.
            + "    float ce = min(0.9, uWide.w + 0.6 * dim) * sk;\n"
            + "    if (ce > 0.0) {\n"
            + "      float y = luma(c);\n"
            + "      c = fromYc(y, mix(chroma(c), chroma(base) * (y / max(luma(base), 0.04)), ce));\n"
            + "    }\n"
            + "  }\n"
            // Retouch regions drawn on the face mesh.
            + "  vec4 rg = vec4(0.0);\n"
            + "  if (uRetouch.x + uRetouch.y + uRetouch.z + uRetouch.w + uLens.a > 0.0) {\n"
            + "    rg = texture2D(uRegions, vUv);\n"
            + "  }\n"
            // Dark circles: lift and neutralise the purple/brown under the eyes.
            + "  float dk = rg.r * uRetouch.x;\n"
            + "  if (dk > 0.002) {\n"
            + "    vec3 lifted = log(max(c, 0.0) * 3.0 + 1.0) * 0.7213475;\n"
            + "    c = mix(c, mix(lifted, vec3(luma(lifted)), 0.3), dk * 0.75);\n"
            + "  }\n"
            // Smile lines: fill the fold's shadow from the local mean, keep a little texture.
            + "  float fold = rg.a * uRetouch.y;\n"
            + "  if (fold > 0.002) {\n"
            + "    vec3 filled = mean + (c - mean) * 0.3 + max(0.0, luma(mean) - luma(c)) * 0.6;\n"
            + "    c = mix(c, filled, fold);\n"
            + "  }\n"
            // 2. Clarity: unsharp mask + local contrast on everything that is not skin.
            + "  if (w > 0.001) {\n"
            + "    c += (src - nb) * (w * 2.0) + (src - mean) * (w * 0.25 * (1.0 - skin));\n"
            + "  }\n"
            + "  c += clamp(src - mean, -0.12, 0.12) * (fc * 0.7);\n"
            + "  c = mix(c, c * 1.07 + 0.015, eye);\n"
            // 3. Whitening. Lightness: a lift that peaks in the mid-tones and fades toward black and
            // white, so the face brightens while hair, eyes and shadows stay deep (no haze, no
            // clipping). Skin colour: its chroma moves toward a clean pink-white (less yellow, a
            // little pink on grey or sallow skin), within a band that keeps brown skin's own
            // richness (the darker the skin, the more of its own hue and chroma it keeps).
            // Pixels clearly darker than their surroundings (brow and lash hairs, nostrils, strands)
            // are features, not skin, even where their colour is skin-like.
            + "  float mlum = luma(mean);\n"
            // Warm light: white balance over the frame (some of the room's warmth stays), more of it on
            // skin anywhere (face, neck, hands: no seam between them); near-white highlights stay neutral.
            + "  if (vCast.b > 1.0001) {\n"
            + "    float sk = max(tone, skinProb(c));\n"
            + "    float cw = mix(CAST_FRAME, vCast.w, sk);\n"
            + "    cw *= 1.0 - smoothstep(0.8, 1.0, min(min(c.r, c.g), c.b));\n"
            + "    vec3 c0 = c;\n"
            + "    c *= mix(vec3(1.0), vCast.rgb, cw);\n"
            // Off the face, never past neutral: a warm pixel is brought at most to grey, one that was
            // not warm keeps its own red/blue balance (surfaces the bulb lit less, a pale sky, must
            // not turn blue). The face and neck (landmark masks, not the colour test: a pale warm
            // wall looks like skin) take the full correction.
            + "    vec3 cn = c;\n"
            + "    cn.b = min(cn.b, max(cn.r, c0.b));\n"
            + "    cn.r = max(cn.r, min(c0.r, cn.b));\n"
            + "    c = mix(cn, c, tone);\n"
            + "  }\n"
            // 3a. Dim room: an exposure lift on the face and neck (not the noisy, unsmoothed rest of the
            // frame), on a curve that keeps white white and black black; the skin was smoothed above,
            // so its noise is not lifted with it. Colour grows with the square root of the lift only,
            // so a warm bulb's orange does not deepen.
            + "  float lw = max(tone, near);\n"
            + "  if (vLow.x > 1.0001 && lw > 0.001) {\n"
            + "    float g = vLow.x - 1.0;\n"
            + "    float l = clamp(luma(c), 0.0, 1.0);\n"
            + "    float r = (1.0 + g) / (1.0 + g * l);\n"
            + "    r = mix(1.0, r, lw * smoothstep(0.0, 0.06, l));\n"
            // Shaded skin (eye sockets, the far cheek, under the jaw) comes up toward the face's own
            // brightness; hairs, lashes and pupils (darker than their surroundings) do not.
            + "    float sk2 = tone * (1.0 - smoothstep(0.12, 0.3, (mlum - l) / max(mlum, 0.04)));\n"
            + "    r *= mix(1.0, clamp(vLow.z / max(mlum, 0.03), 1.0, 1.5), 0.5 * sk2 * vLow.w);\n"
            // On skin the lift goes to the local mean, not to the detail left after smoothing: the
            // face gets brighter, its remaining noise does not get bigger.
            + "    float lo = mix(l, min(mlum, l * 1.5), sk2);\n"
            + "    c = l + lo * (r - 1.0) + (c - l) * sqrt(r);\n"
            + "    mlum *= mix(1.0, (1.0 + g) / (1.0 + g * mlum), lw);\n"
            + "  }\n"
            + "  float feat = -1.0;\n"
            + "  float wt = max(tone, uWhiteAll) * uWhiteLift;\n"
            + "  if (wt > 0.001) {\n"
            + "    float l0 = clamp(luma(c), 0.0, 1.0);\n"
            + "    float lift = wt * (1.0 - l0) * (1.0 - 0.6 * smoothstep(0.65, 1.0, l0));\n"
            // On skin the lift reaches further into the shadows (sqrt), so shaded or darker skin
            // and under-eye circles brighten with the rest of the face instead of standing out.
            // Chroma grows with the lift there too (half of the lightness ratio), so lifted skin
            // keeps its saturation: no ashy grey on brown skin. Everything else (hair, background)
            // just gets the mid-tone lift.
            + "    float ss = skin * sp;\n"
            + "    feat = smoothstep(0.12, 0.3, (mlum - l0) / max(mlum, 0.04));\n"
            + "    ss *= 1.0 - feat;\n"
            + "    float l1 = l0 + lift * mix(l0, sqrt(l0) * 0.8, ss);\n"
            + "    float k = mix(1.0, min(sqrt(l1 / max(l0, 0.02)), 1.3), ss);\n"
            + "    c += (c - l0) * (k - 1.0) + (l1 - l0);\n"
            + "  }\n"
            + "  float wp = tone * uWhitePink;\n"
            + "  if (wp > 0.001) {\n"
            + "    if (feat < 0.0) feat = smoothstep(0.12, 0.3, (mlum - luma(c)) / max(mlum, 0.04));\n"
            + "    wp *= 1.0 - feat;\n"
            + "  }\n"
            + "  if (wp > 0.001) {\n"
            + "    float y = luma(c);\n"
            + "    vec2 q = chroma(c);\n"
            + "    float cm = length(q);\n"
            + "    float lt = smoothstep(0.35, 0.7, y);\n"
            + "    vec2 pink = vec2(-0.444, 0.896);\n"
            // The skin's own hue, but only within natural skin hues (angle of -Cb, Cr 40..64 deg): under
            // a phone screen's blue or a tube's green the pull must not saturate the cast.
            + "    vec2 own = cm > 0.002 ? q / cm : pink;\n"
            + "    float side = own.x * 0.788 + own.y * 0.616;\n" // cross with the 52 deg middle
            + "    if (dot(own, vec2(-0.616, 0.788)) < 0.978) own = side > 0.0 ? vec2(-0.438, 0.899) : vec2(-0.766, 0.643);\n"
            + "    vec2 dir = normalize(mix(own, pink, lt));\n"
            // Grey or sallow skin (little chroma) is pulled harder: that is where pink-white shows.
            + "    float pull = min(1.0, wp * (2.0 - smoothstep(0.03, 0.06, cm)));\n"
            + "    q = mix(q, dir * clamp(cm, 0.055, mix(0.14, 0.085, lt)), pull);\n"
            + "    c = fromYc(y, q);\n"
            + "  }\n"
            // Glow: the skin's highlights (forehead, nose, cheekbones; from the blurred mean, so
            // soft) bloom toward a faint pink white, the dewy look of live-streaming beauty.
            + "  float gw = tone * uGlow;\n"
            + "  if (gw > 0.001) c += (vec3(1.0, 0.96, 0.97) - c) * (gw * smoothstep(0.4, 0.85, mlum));\n"
            // Rosy; its added red scales with the brightness, so a dim face is not tinted magenta.
            + "  c = mix(c, c * vec3(1.03, 0.95, 0.97) + vec3(0.025, 0.0, 0.01) * min(1.0, luma(c) * 1.6), tone * uRosy);\n"
            // Skin tone (golden, peach, porcelain...) on skin only.
            + "  if (uSkinTint.a > 0.0 && tone > 0.001) {\n"
            + "    c = mix(c, softLight(clamp(c, 0.0, 1.0), uSkinTint.rgb), tone * uSkinTint.a);\n"
            + "  }\n"
            // Tan: multiply by a bronze so skin gets warmer, golden-brown and ~10 % deeper.
            // The skin mask has padded holes for the brows and lips; untanned, their padding shows
            // as a pale outline. Tan also fills thin holes that have skin above and below (a
            // vertical closing of the mask): brow hair and lips barely change under a bronze
            // multiply, the outline goes. The open mouth (m.a) is left alone.
            + "  if (uTan > 0.0) {\n"
            + "    float tt = tone;\n"
            + "    if (m.r < 0.95) {\n"
            + "      vec2 dy = vec2(0.0, 0.03);\n"
            + "      tt = max(tt, min(texture2D(uMask, vUv + dy).r, texture2D(uMask, vUv - dy).r) * (1.0 - m.a));\n"
            + "    }\n"
            + "    if (tt > 0.001) c = mix(c, c * vec3(0.96, 0.83, 0.70), tt * uTan);\n"
            + "  }\n"
            // Highlight: soft screen-like lift on nose bridge, cheekbones, chin.
            + "  c += (1.0 - c) * (rg.b * uRetouch.z * 0.22);\n"
            // Eye whites: brighten and neutralise bright pixels inside the real eye opening.
            + "  float eo = rg.g;\n"
            + "  if (eo * uRetouch.w > 0.002) {\n"
            + "    float l = luma(c);\n"
            + "    c = mix(c, vec3(l) * 1.1 + 0.05, eo * uRetouch.w * smoothstep(0.28, 0.55, l) * 0.6);\n"
            + "  }\n"
            // Coloured lenses: recolour the iris ring (pupil kept), clipped by the eyelids.
            + "  if (uLens.a > 0.0 && eo > 0.01) {\n"
            + "    for (int i = 0; i < MAX_IRIS; i++) {\n"
            + "      if (i >= uIrisCount) break;\n"
            + "      vec4 ir = uIris[i];\n"
            + "      float d = distance(p, ir.xy);\n"
            + "      float wi = (1.0 - smoothstep(ir.z * 0.92, ir.z * 1.05, d)) * smoothstep(ir.z * 0.3, ir.z * 0.42, d);\n"
            + "      if (wi > 0.0) {\n"
            + "        vec3 lc = setLum(uLens.rgb, clamp(luma(c) * 0.9 + luma(uLens.rgb) * 0.55, 0.0, 1.0));\n"
            + "        lc *= 1.0 - 0.45 * smoothstep(ir.z * 0.72, ir.z * 0.98, d);\n" // limbal ring
            + "        c = mix(c, lc, wi * eo * uLens.a * ir.w);\n"
            + "      }\n"
            + "    }\n"
            + "  }\n"
            // 4. Makeup, decided by the frame's own pixels inside soft landmark regions, so it stays
            // on the real lips/lashes/lids when the landmarks are a few px off or a frame late, and
            // it enhances the person's own features instead of painting shapes over them.
            + "  vec4 mk = vec4(0.0);\n"
            + "  if (uBlush.a + uShadow.a + uLiner.a + uLash.a > 0.0) {\n"
            + "    mk = texture2D(uMakeup, vUv) * vec4(uBlush.a, uShadow.a, uLiner.a, uLash.a);\n"
            + "  }\n"
            + "  float lipR = m.g * uLip.a;\n"
            + "  if (mk.r + mk.g + mk.b + mk.a + lipR > 0.002) {\n"
            // The face this pixel belongs to (two at most).
            + "    vec4 fa = uMkFace[0];\n"
            + "    vec4 fl = uMkLip[0];\n"
            + "    vec4 fs = uMkSkin[0];\n"
            + "    float fb = uBodyB[0].x;\n"
            + "    float fi = 0.0;\n"
            + "    for (int i = 1; i < MAX_BODY; i++) {\n"
            + "      if (i >= uBodyCount) break;\n"
            + "      if (distance(p, (uMkLip[i].xy + uMkLip[i].zw) * 0.5 * uSize) < distance(p, (fl.xy + fl.zw) * 0.5 * uSize)) {\n"
            + "        fa = uMkFace[i];\n"
            + "        fl = uMkLip[i];\n"
            + "        fs = uMkSkin[i];\n"
            + "        fb = uBodyB[i].x;\n"
            + "        fi = float(i);\n"
            + "      }\n"
            + "    }\n"
            + "    float l0 = luma(src);\n"
            + "    float ml = luma(mean);\n"
            + "    float inv = 1.0 / max(ml, 0.04);\n"
            // Blush: soft-light tint, low frequency, on skin pixels only (not hair over the cheek).
            + "    if (mk.r > 0.002) {\n"
            + "      c = mix(c, softLight(clamp(c, 0.0, 1.0), uBlush.rgb), mk.r * skinProb(src));\n"
            + "    }\n"
            // Eyeshadow: a wide luminance-kept tint on lid skin only; lashes, brow hairs and the
            // eye opening (not skin, or darker than their surroundings) are left alone. Dark
            // shades deepen the lid a little.
            + "    if (mk.g > 0.002) {\n"
            + "      float a = mk.g * skinProb(src) * (1.0 - smoothstep(0.04, 0.16, (ml - l0) * inv));\n"
            + "      vec3 cs = clamp(c, 0.0, 1.0);\n"
            + "      float ls = max(luma(uShadow.rgb), 0.03);\n"
            + "      float l = luma(cs) * clamp(ls * inv * 1.2, 0.5, 1.05);\n"
            + "      c = mix(c, mix(setLum(cs, l), setLum(uShadow.rgb * (l / ls), l), 0.75), min(1.0, a * 1.35));\n"
            + "    }\n"
            // Liner and lashes: no strokes. What is already dark along the real lash line gets
            // darker (toward the chosen colour) and a little thicker: each pixel takes the darkest
            // of itself and its neighbours (liner: the three below it, so the line grows upward onto
            // the lid; lashes: below and along the lid). Skin, whites and lid stay as they are.
            + "    if (mk.b + mk.a > 0.002) {\n"
            + "      float r = max(1.0, 0.0055 / (0.9 * fb));\n" // ~0.5 % of the face width, px
            + "      vec2 tu = (uInStepX * fa.x + uInStepY * fa.y) * r;\n"
            + "      vec2 ts = (uInStepX * fa.y - uInStepY * fa.x) * r;\n"
            + "      float d1 = luma(texture2D(uInput, inUv - tu).rgb);\n"
            + "      float d2 = luma(texture2D(uInput, inUv - tu * 2.0).rgb);\n"
            + "      float d3 = luma(texture2D(uInput, inUv - tu * 3.0).rgb);\n"
            + "      float s1 = luma(texture2D(uInput, inUv + ts).rgb);\n"
            + "      float s2 = luma(texture2D(uInput, inUv - ts).rgb);\n"
            + "      vec3 cs = clamp(c, 0.0, 1.0);\n"
            + "      float lo = min(min(l0, d1), min(d2, d3));\n"
            // A lash line runs along the lid: just below this pixel it is dark on both sides. A
            // vertical dark edge crossing the band (the hairline at the outer corner, a strand)
            // is dark on one side only, so it is left alone instead of becoming a drawn tick.
            + "      float sl = luma(texture2D(uInput, inUv - tu * 1.5 + ts * 3.0).rgb);\n"
            + "      float sr = luma(texture2D(uInput, inUv - tu * 1.5 - ts * 3.0).rgb);\n"
            + "      float along = 1.0 - smoothstep(0.15, 0.4, (max(sl, sr) - lo) * inv);\n"
            // Right at the lash line a little soft kohl even where the lashes are faint. It ignores the
            // pixels, so it stays faint: stronger, the band's own shape shows as a drawn stroke.
            + "      float core = smoothstep(0.45, 0.9, mk.b / max(uLiner.a, 0.001)) * 0.45;\n"
            + "      float dk = min(1.0, max(smoothstep(0.05, 0.28, (ml - lo) * inv), core) * mk.b * 1.25) * along;\n"
            + "      c = mix(c, setLum(mix(cs, uLiner.rgb, 0.85), min(luma(cs), lo) * 0.42), dk);\n"
            + "      cs = clamp(c, 0.0, 1.0);\n"
            + "      lo = min(min(l0, d1), min(s1, s2));\n"
            + "      dk = min(1.0, smoothstep(0.05, 0.25, (ml - lo) * inv) * mk.a * 1.25) * along;\n"
            + "      c = mix(c, setLum(mix(cs, uLash.rgb, 0.85), min(luma(cs), lo) * 0.35), dk);\n"
            + "    }\n"
            // Lips: the landmark region (m.g, 0.5 on the landmark contour) is only a prior. Each
            // pixel's chroma is placed between the skin around the mouth (0; beside each corner and
            // below the lip, whichever it is most like) and the lips' own colour (1), all measured
            // in this frame; that evidence moves the prior, so the colour follows the real lip edge.
            // Teeth (neutral) fall on the skin side; the dark mouth interior is left out. Where the
            // lips' colour is close to some nearby skin, colour can't tell them apart: trust the
            // landmarks there, with a tighter edge.
            + "    if (lipR > 0.002) {\n"
            + "      vec3 lu = texture2D(uMean, fl.xy).rgb;\n"
            + "      vec3 ll = texture2D(uMean, fl.zw).rgb;\n"
            + "      vec3 lipC = (lu + ll) * 0.5;\n"
            + "      vec2 lc0 = chroma(lu);\n"
            + "      vec2 lc1 = chroma(ll);\n"
            + "      vec2 s1 = chroma(texture2D(uMean, fs.xy).rgb);\n"
            + "      vec2 s2 = chroma(texture2D(uMean, fs.zw).rgb);\n"
            + "      vec2 s3 = chroma(texture2D(uMean, fa.zw).rgb);\n"
            // Lightly smoothed colour: steadier on blurry or noisy frames, edge still within ~1 px.
            // Upper and lower lip are often lit differently: a pixel counts as lip-like when it is
            // like either of them (and unlike every skin reference).
            + "      vec2 q = chroma(mix(src, mean, 0.5));\n"
            + "      float t = max(min(min(lipT(q, lc0, s1), lipT(q, lc0, s2)), lipT(q, lc0, s3)),\n"
            + "                    min(min(lipT(q, lc1, s1), lipT(q, lc1, s2)), lipT(q, lc1, s3)));\n"
            + "      vec2 lcm = chroma(lipC);\n"
            + "      float conf = smoothstep(0.015, 0.035, min(min(distance(lcm, s1), distance(lcm, s2)), distance(lcm, s3)));\n"
            + "      float pr = clamp(mix(smoothstep(0.25, 0.75, m.g), m.g, conf), 0.03, 0.97);\n"
            // The evidence moves the odds at most 20x either way: enough to follow a lip edge a
            // few px from the landmark contour, not enough to grow colour onto lip-tinted skin.
            + "      float odds = pr / (1.0 - pr) * exp(6.0 * (clamp(t, 0.0, 1.0) - 0.5) * conf);\n"
            + "      float lipL = max(luma(lipC), 0.04);\n"
            + "      float a = odds / (1.0 + odds) * smoothstep(0.35, 0.6, l0 / lipL) * uLip.a;\n"
            + "      a *= smoothstep(0.0, 0.03, m.g);\n"
            // Occluders (a hand or a brush over the mouth): this frame's lip references then sit
            // on the occluder, so the test above takes it for lip. The lip memory (LIP_MEMORY_FS)
            // knows how this face's lips differ from its skin from frames where they showed; a
            // pixel with skin-like colour where lip colour is expected (a finger) gets no colour.
            + "#ifdef LIP_MEM\n"
            + "      vec4 mem = texture2D(uLipMem, vec2((fi + 0.5) / float(MAX_BODY + 2), 0.5));\n"
            + "      vec2 dm = (mem.rg - 0.5) * (2.0 * LIP_MEM_RANGE);\n"
            + "      float use = mem.b * smoothstep(0.03, 0.07, length(dm));\n"
            + "      if (use > 0.0 && a > 0.002) {\n"
            + "        vec3 sk = (texture2D(uMean, fs.xy).rgb + texture2D(uMean, fs.zw).rgb + texture2D(uMean, fa.zw).rgb) / 3.0;\n"
            + "        vec2 sc = chroma(sk);\n"
            + "        float tm = lipT(q, sc + dm * max(luma(sk), 0.04), sc);\n"
            + "        a *= mix(1.0, smoothstep(0.15, 0.45, tm), use);\n"
            + "      }\n"
            + "#endif\n"
            // Tint, not paint: the lip's own lightness is scaled partway toward the colour's (so its
            // shading, lines and highlights all stay), and the hue becomes the colour's. Gloss
            // strengthens the lip's own highlights (brighter than the local mean).
            + "      if (a > 0.002) {\n"
            + "        float d = l0 - ml;\n"
            + "        float lt = max(luma(uLip.rgb), 0.03);\n"
            + "        float nl = clamp(l0 * mix(1.0, clamp(lt / lipL, 0.35, 1.5), 0.75), 0.0, 1.0);\n"
            + "        vec3 cs = clamp(c, 0.0, 1.0);\n"
            + "        vec3 lc = mix(setLum(cs, nl), setLum(uLip.rgb * (nl / lt), nl), 0.8);\n"
            + "        lc += max(d, 0.0) * smoothstep(0.01, 0.08, d) * uGloss * 1.5;\n"
            + "        c = mix(c, lc, a);\n"
            + "      }\n"
            + "    }\n"
            + "  }\n"
            // Brows: powder fill, only where this frame shows brow hair (the pixel or its
            // surroundings clearly darker than the forehead skin above the brows), so a late or
            // off landmark never stamps a brow shape onto bare skin; gaps between hairs inside the
            // brow still fill. Pixels lighter than the powder (gaps, skin between hairs) are pulled
            // down to it with their own texture kept; hairs already darker keep their darkness and
            // only take on the colour's hue. The powder never goes darker than ~40 % of the local
            // mean, so a dark colour stays soft on fair skin.
            + "  if (uBrow.a > 0.0) {\n"
            + "    float bd = texture2D(uBrows, vUv).r * uBrow.a;\n"
            + "    if (bd > 0.002) {\n"
            + "      vec4 fb = uMkBrow[0];\n"
            + "      vec2 fp = (uMkLip[0].xy + uMkLip[0].zw) * 0.5 * uSize;\n"
            + "      for (int i = 1; i < MAX_BODY; i++) {\n"
            + "        if (i >= uBodyCount) break;\n"
            + "        vec2 q = (uMkLip[i].xy + uMkLip[i].zw) * 0.5 * uSize;\n"
            + "        if (distance(p, q) < distance(p, fp)) {\n"
            + "          fb = uMkBrow[i];\n"
            + "          fp = q;\n"
            + "        }\n"
            + "      }\n"
            + "      float skinL = max(max(luma(texture2D(uMean, fb.xy).rgb), luma(texture2D(uMean, fb.zw).rgb)), 0.04);\n"
            + "      float ml = luma(mean);\n"
            + "      bd *= smoothstep(0.06, 0.2, 1.0 - min(ml, luma(src) * 1.2) / skinL);\n"
            + "      vec3 cs = clamp(c, 0.0, 1.0);\n"
            + "      float l = luma(cs);\n"
            + "      float lp = max(luma(uBrow.rgb), ml * 0.4);\n"
            + "      float lt = min(l, lp + (l - ml) * 0.6);\n"
            + "      c = mix(c, setLum(mix(cs, uBrow.rgb, 0.6), lt), bd);\n"
            + "    }\n"
            + "  }\n"
            // 5. Teeth: bright, low-red pixels inside the mouth only (tongue/gums untouched).
            + "  float tw = m.a * uTeeth;\n"
            + "  if (tw > 0.002) {\n"
            + "    float l = luma(c);\n"
            + "    float red = c.r - 0.5 * (c.g + c.b);\n"
            + "    tw *= smoothstep(0.3, 0.5, l) * (1.0 - smoothstep(0.06, 0.16, red));\n"
            + "    c = mix(c, vec3(l) * 1.1 + 0.03, tw * 0.85);\n"
            + "  }\n"
            + "  c = clamp(c, 0.0, 1.0);\n"
            // 6. Colour look over the whole frame.
            + "  if (uGrade > 0.0) {\n"
            + "    vec3 dg = (applyLut(c) - c) * uGrade;\n"
            // In a dark room most of the frame is near black, where a look's tinted black point (the
            // pink looks lift black toward navy) would cast the whole frame violet: there the grade
            // keeps its lift but not its tint. Keyed on the scene too, so it also holds when the
            // face is lit (ring light in a dark room) or not found.
            + "    dg -= (dg - luma(dg)) * (max(dim, vScene) * (1.0 - smoothstep(0.1, 0.35, luma(c))));\n"
            + "    c += dg;\n"
            + "  }\n"
            // 7. Image adjustments over the whole frame; none of them clips.
            + "  if (dot(abs(uImage), vec4(1.0)) > 0.0) {\n"
            // Brightness: a gamma curve.
            + "    c = pow(max(c, 0.0), vec3(exp2(-0.6 * uImage.x)));\n"
            // Contrast: S-curve up, flatter toward mid-grey down.
            + "    float k = uImage.y;\n"
            + "    c = k > 0.0 ? mix(c, c * c * (3.0 - 2.0 * c), k * 0.7) : mix(c, 0.5 + (c - 0.5) * 0.7, -k);\n"
            // Saturation: more colour goes mostly to dull pixels and less to skin, so faces
            // never turn orange; less colour is a plain blend toward grey.
            + "    float sat = max(max(c.r, c.g), c.b) - min(min(c.r, c.g), c.b);\n"
            + "    float sv = uImage.z > 0.0 ? uImage.z * (1.0 - sat) * (1.0 - 0.5 * tone) : uImage.z;\n"
            + "    c = mix(vec3(luma(c)), c, 1.0 + sv);\n"
            // Warmth: amber/blue shift on the mid-tones; blacks and whites stay neutral.
            + "    c += uImage.w * vec3(0.07, 0.015, -0.07) * c * (1.0 - c) * 4.0;\n"
            + "    c = clamp(c, 0.0, 1.0);\n"
            + "  }\n"
            + "  gl_FragColor = vec4(c, 1.0);\n"
            + "}\n";

    private Shaders() {
    }
}
