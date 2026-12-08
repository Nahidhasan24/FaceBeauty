package com.facebeauty;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.FloatBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Draws the selected {@link Stickers sticker} over the finished frame, in the same output target
 * and with the same placement / rotation as the composite pass, so it lines up in every pipeline.
 *
 * <ul>
 * <li>Face stickers and particles: one batch of textured quads built by {@link StickerScene}
 *     (parts placed by {@link StickerMath}, springs, gesture reactions, particles), drawn with a
 *     single draw call. Each vertex carries a premultiplied colour whose alpha is 0 for light
 *     (glows, neon, sparkles), so normal and additive art share the blend
 *     {@code ONE, ONE_MINUS_SRC_ALPHA}. Anchors are un-warped on the CPU so the art stays on a
 *     reshaped (slimmer, smaller) face.</li>
 * <li>Face paint: the canonical face mesh textured with a UV-space paint texture, drawn straight
 *     into the output with back-face culling; the vertex shader inverts the reshape warp per
 *     vertex, so the paint follows a slimmed face exactly like the composite's makeup. An
 *     optional shimmer mask adds twinkling light (glitter) in the same pass.</li>
 * </ul>
 *
 * The art is painted into a texture atlas off the GL thread (live pipelines) or inline (stills),
 * once per sticker selection; GL textures are created lazily and freed on release or when the
 * sticker is cleared. GL thread only.
 */
final class StickerRenderer {

    private static final int MAX_OPS = Shaders.MAX_OPS;
    private static final int STRIDE = StickerScene.STRIDE;

    /**
     * Quads: positions in upright uv, then the same output placement as the composite. aCol is a
     * premultiplied colour; its alpha is 0 for additive light.
     */
    static final String QUAD_VS = ""
            + "attribute vec2 aPos;\n" // upright uv (v up)
            + "attribute vec2 aUv;\n"
            + "attribute vec4 aCol;\n"
            + "uniform vec4 uPosXform;\n"
            + "uniform vec4 uPosRot;\n"
            + "varying vec2 vTex;\n"
            + "varying vec2 vFrame;\n"
            + "varying vec4 vCol;\n"
            + "void main() {\n"
            + "  vTex = aUv;\n"
            + "  vFrame = aPos;\n"
            + "  vCol = aCol;\n"
            + "  vec2 p = (aPos * 2.0 - 1.0) * uPosXform.xy + uPosXform.zw;\n"
            + "  gl_Position = vec4(mat2(uPosRot.xy, uPosRot.zw) * p, 0.0, 1.0);\n"
            + "}\n";

    /** Premultiplied texture times colour; clipped to the picture so FIT letterbox bars stay clean. */
    static final String QUAD_FS = Shaders.FRAG_PRECISION
            + "uniform sampler2D uTex;\n"
            + "varying vec2 vTex;\n"
            + "varying vec2 vFrame;\n"
            + "varying vec4 vCol;\n"
            + "void main() {\n"
            + "  vec2 inside = step(vec2(0.0), vFrame) * step(vFrame, vec2(1.0));\n"
            + "  gl_FragColor = texture2D(uTex, vTex) * vCol * (inside.x * inside.y);\n"
            + "}\n";

    /**
     * Face mesh in output space. Each vertex (a landmark, upright uv) is moved through the inverse
     * of the composite's warp: the ops (uploaded in reverse order) are undone one at a time by
     * fixed-point iteration, q = x + w(q) * (scale * (q - c) + move). Same as
     * {@link StickerMath#unwarp}.
     */
    static final String PAINT_VS = ""
            + "#define MAX_OPS " + MAX_OPS + "\n"
            + "attribute vec2 aPos;\n"
            + "attribute vec2 aUv;\n"
            + "uniform vec4 uPosXform;\n"
            + "uniform vec4 uPosRot;\n"
            + "uniform vec2 uWarpSize;\n"
            + "uniform int uOpCount;\n"
            + "uniform int uIter;\n"
            + "uniform vec4 uOpA[MAX_OPS];\n" // reversed: center.xy, 1/r^2, scale
            + "uniform vec4 uOpB[MAX_OPS];\n" // reversed: move.xy
            + "varying vec2 vTex;\n"
            + "varying vec2 vFrame;\n"
            + "void main() {\n"
            + "  vec2 x = aPos * uWarpSize;\n"
            + "  for (int i = 0; i < MAX_OPS; i++) {\n"
            + "    if (i >= uOpCount) break;\n"
            + "    vec4 a = uOpA[i];\n"
            + "    vec2 m = uOpB[i].xy;\n"
            + "    vec2 q = x;\n"
            + "    for (int k = 0; k < 6; k++) {\n"
            + "      if (k >= uIter) break;\n"
            + "      vec2 d = q - a.xy;\n"
            + "      float t = max(0.0, 1.0 - dot(d, d) * a.z);\n"
            + "      q = x + (t * t) * (a.w * d + m);\n"
            + "    }\n"
            + "    x = q;\n"
            + "  }\n"
            + "  vec2 uv = x / uWarpSize;\n"
            + "  vTex = aUv;\n"
            + "  vFrame = uv;\n"
            + "  vec2 p = (uv * 2.0 - 1.0) * uPosXform.xy + uPosXform.zw;\n"
            + "  gl_Position = vec4(mat2(uPosRot.xy, uPosRot.zw) * p, 0.0, 1.0);\n"
            + "}\n";

    static final String PAINT_FS = Shaders.FRAG_PRECISION
            + "uniform sampler2D uTex;\n"
            + "uniform float uFade;\n"
            + "varying vec2 vTex;\n"
            + "varying vec2 vFrame;\n"
            + "void main() {\n"
            + "  vec2 inside = step(vec2(0.0), vFrame) * step(vFrame, vec2(1.0));\n"
            + "  gl_FragColor = texture2D(uTex, vTex) * (uFade * inside.x * inside.y);\n"
            + "}\n";

    /**
     * Face paint with shimmer: the mask's alpha says where it sparkles, its red / alpha the phase.
     * The light is added (premultiplied: rgb up, alpha unchanged). uPhase wraps on the CPU, so
     * mediump never loses precision over a long stream.
     */
    static final String PAINT_FX_FS = Shaders.FRAG_PRECISION
            + "uniform sampler2D uTex;\n"
            + "uniform sampler2D uFx;\n"
            + "uniform float uFade;\n"
            + "uniform float uPhase;\n"
            + "uniform float uGain;\n"
            + "varying vec2 vTex;\n"
            + "varying vec2 vFrame;\n"
            + "void main() {\n"
            + "  vec2 inside = step(vec2(0.0), vFrame) * step(vFrame, vec2(1.0));\n"
            + "  vec4 c = texture2D(uTex, vTex);\n"
            + "  vec4 fx = texture2D(uFx, vTex);\n"
            + "  float ph = fx.r / max(fx.a, 0.004);\n"
            + "  float tw = 0.5 + 0.5 * sin(uPhase + ph * 6.2832);\n"
            + "  tw *= tw; tw *= tw; tw *= tw;\n" // ^8: short, bright twinkles
            + "  c.rgb += vec3(1.0, 0.97, 0.9) * (fx.a * tw * uGain);\n"
            + "  gl_FragColor = c * (uFade * inside.x * inside.y);\n"
            + "}\n";

    private static final ExecutorService BAKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "BeautyStickers");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.setDaemon(true);
        return t;
    });

    /** Painted art for one sticker, handed from the baker thread to the GL thread. */
    private static final class Baked {
        final String key;
        Bitmap atlas;
        /** u0, v0, u1, v1 per cell. */
        float[] rects;
        Bitmap paint;
        Bitmap paintFx;

        Baked(String key) {
            this.key = key;
        }

        void recycle() {
            if (atlas != null) atlas.recycle();
            if (paint != null) paint.recycle();
            if (paintFx != null) paintFx.recycle();
        }
    }

    private GlProgram quadProg;
    private GlProgram paintProg;
    private GlProgram paintFxProg;
    private int colorAttr = -1;
    private int atlasTex;
    private int paintTex;
    private int paintFxTex;
    private int meshIbo;
    private float[] rects;
    /** Key of what the textures hold (sticker id + resolution), or null. */
    private String loadedKey;
    private String requestedKey;
    private volatile String wantedKey;
    private final AtomicReference<Baked> baked = new AtomicReference<>();

    private FloatBuffer quadBuf;
    private FloatBuffer meshBuf;
    private final float[] place = new float[8];
    /** Animation, springs, triggers and particles of the face stickers. */
    private final StickerScene scene = new StickerScene();
    private long lastNs;
    private float lastPresence;
    private final float[] revA = new float[MAX_OPS * 4];
    private final float[] revB = new float[MAX_OPS * 4];

    /** Forgets GL objects without deleting them (the context was lost and recreated). */
    void reset() {
        quadProg = paintProg = paintFxProg = null;
        colorAttr = -1;
        atlasTex = paintTex = paintFxTex = meshIbo = 0;
        loadedKey = null;
        requestedKey = null;
    }

    /**
     * Makes sure the art of {@code sticker} is on the GPU. Live pipelines paint it on a worker
     * thread and draw nothing until it is ready (no frame stalls); stills paint it inline.
     *
     * @return true when it can be drawn this frame
     */
    boolean prepare(Stickers.Sticker sticker, boolean lowTier, boolean async) {
        StickerSpec spec = sticker != null ? sticker.spec() : null;
        if (spec == null || spec.isGrid() || (spec.parts.isEmpty() && spec.paint == null && spec.emitters.isEmpty())) {
            wantedKey = null;
            if (loadedKey != null) freeTextures();
            requestedKey = null;
            return false;
        }
        String key = sticker.id + (lowTier ? "@low" : "@full");
        wantedKey = key;
        if (key.equals(loadedKey)) return true;
        Baked b = baked.getAndSet(null);
        if (b != null) {
            if (key.equals(b.key)) {
                upload(b);
                b.recycle();
                return true;
            }
            b.recycle();
        }
        if (!async) {
            Baked now = bake(key, spec, lowTier);
            upload(now);
            now.recycle();
            return true;
        }
        if (!key.equals(requestedKey)) {
            requestedKey = key;
            BAKER.execute(() -> {
                if (!key.equals(wantedKey)) return; // superseded while queued
                Baked prev = baked.getAndSet(bake(key, spec, lowTier));
                if (prev != null) prev.recycle();
            });
        }
        return false;
    }

    /** Paints the atlas (and the face paint) into bitmaps. Any thread. */
    private static Baked bake(String key, StickerSpec spec, boolean lowTier) {
        Baked out = new Baked(key);
        float res = lowTier ? 0.5f : 1f;
        int n = spec.cells.size();
        if (n > 0) {
            int[] w = new int[n], h = new int[n], xy = new int[2 * n];
            for (int i = 0; i < n; i++) {
                w[i] = Math.max(8, Math.round(spec.cells.get(i).w * res));
                h[i] = Math.max(8, Math.round(spec.cells.get(i).h * res));
            }
            int maxW = lowTier ? 512 : 1024;
            for (int i = 0; i < n; i++) maxW = Math.max(maxW, w[i] + 8);
            int pad = 4;
            int used = StickerMath.pack(w, h, maxW, pad, xy);
            int aw = StickerMath.nextPow2(maxW), ah = StickerMath.nextPow2(used);
            Bitmap atlas = Bitmap.createBitmap(aw, ah, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(atlas);
            CanvasBrush brush = new CanvasBrush(c);
            float[] rects = new float[4 * n];
            for (int i = 0; i < n; i++) {
                StickerSpec.Cell cell = spec.cells.get(i);
                int x = xy[2 * i], y = xy[2 * i + 1];
                c.save();
                c.translate(x, y);
                c.clipRect(0, 0, w[i], h[i]);
                float k = w[i] / 100f;
                c.scale(k, k);
                cell.painter.paint(brush, 100f, 100f * h[i] / w[i]);
                c.restore();
                // Half a texel in, so bilinear filtering never reads the neighbour cell.
                rects[4 * i] = (x + 0.5f) / aw;
                rects[4 * i + 1] = (y + 0.5f) / ah;
                rects[4 * i + 2] = (x + w[i] - 0.5f) / aw;
                rects[4 * i + 3] = (y + h[i] - 0.5f) / ah;
            }
            out.atlas = atlas;
            out.rects = rects;
        }
        if (spec.paint != null) {
            int size = lowTier ? 512 : 1024;
            Bitmap paint = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(paint);
            c.scale(size, size);
            spec.paint.paint(new CanvasBrush(c), 1f, 1f);
            out.paint = paint;
        }
        if (spec.paint != null && spec.paintFx != null) {
            int size = lowTier ? 256 : 512;
            Bitmap fx = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(fx);
            c.scale(size, size);
            spec.paintFx.paint(new CanvasBrush(c), 1f, 1f);
            out.paintFx = fx;
        }
        return out;
    }

    private void upload(Baked b) {
        freeTextures();
        if (b.atlas != null) atlasTex = mipmapped(b.atlas);
        if (b.paint != null) paintTex = mipmapped(b.paint);
        if (b.paintFx != null) paintFxTex = mipmapped(b.paintFx);
        rects = b.rects;
        loadedKey = b.key;
    }

    /** Premultiplied (GLUtils uploads Bitmaps premultiplied) power-of-two texture with mipmaps. */
    private static int mipmapped(Bitmap bmp) {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        return t[0];
    }

    private void freeTextures() {
        GlUtil.deleteTexture(atlasTex);
        GlUtil.deleteTexture(paintTex);
        GlUtil.deleteTexture(paintFxTex);
        atlasTex = paintTex = paintFxTex = 0;
        rects = null;
        loadedKey = null;
    }

    /**
     * Advances the sticker's animation and particles and draws it on every face into the bound
     * framebuffer. Particles outlive the face: after tracking is lost they stop being emitted and
     * the live ones finish (the caller keeps calling while {@link #busy} is true).
     *
     * @param tile  output target (a grid tile or the whole target); viewport at (vpX, vpY)
     * @param nowNs frame time; steps are clamped to {@link StickerParticles#MAX_DT}
     * @param still a single picture: the scene restarts and is pre-run so particles show
     */
    void draw(StickerSpec spec, float[][] faces, float presence, float[] opA, float[] opB, int opCount,
              int inW, int inH, BeautyRenderer.Target tile, int vpX, int vpY, long nowNs, boolean lowTier,
              boolean still) {
        float timeS = ((nowNs / 1_000_000L) % 3_600_000L) / 1000f;
        boolean animated = !spec.parts.isEmpty() || !spec.emitters.isEmpty();
        if (animated) {
            if (scene.spec() != spec || still) {
                scene.reset(spec);
                lastNs = 0L;
            }
            float dt = lastNs == 0L ? 0f : Math.max(0f, (nowNs - lastNs) / 1e9f);
            lastNs = nowNs;
            // Emit only while the face is tracked (presence steady or rising), never while fading out.
            float emit = presence >= lastPresence || presence >= 1f ? presence : 0f;
            lastPresence = presence;
            if (still) scene.prewarm(faces, opA, opB, opCount, inW, inH, timeS);
            else scene.update(faces, emit, opA, opB, opCount, inW, inH, dt, timeS);
        }
        if ((presence <= 0f || faces.length == 0) && !scene.hasParticles()) return;
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, tile.framebuffer);
        GLES20.glViewport(vpX, vpY, tile.width, tile.height);
        BeautyRenderer.placement(inW, inH, tile.width, tile.height, tile.scaleType, tile.mirror, tile.flipY,
                tile.rotation, place);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        if (paintTex != 0 && presence > 0f) drawPaint(spec, faces, presence, opA, opB, opCount, inW, inH, lowTier, timeS);
        if (atlasTex != 0 && animated) {
            int floats = scene.build(faces, presence, opA, opB, opCount, inW, inH, timeS, rects);
            if (floats > 0) drawBatch(scene.verts, floats);
        }
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    /** True while particles are still alive (draw again even without a face). */
    boolean busy() {
        return scene.hasParticles();
    }

    private void drawBatch(float[] data, int floats) {
        if (quadBuf == null || quadBuf.capacity() < floats) quadBuf = GlUtil.floatBuffer(data.length);
        quadBuf.clear();
        quadBuf.put(data, 0, floats).position(0);

        if (quadProg == null) {
            quadProg = new GlProgram(QUAD_VS, QUAD_FS);
            colorAttr = GLES20.glGetAttribLocation(quadProg.id, "aCol");
        }
        quadProg.use();
        quadProg.set4f("uPosXform", place[0], place[1], place[2], place[3]);
        quadProg.set4f("uPosRot", place[4], place[5], place[6], place[7]);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTex);
        quadProg.set1i("uTex", 0);
        quadBuf.position(0);
        GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, STRIDE * 4, quadBuf);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
        quadBuf.position(2);
        GLES20.glVertexAttribPointer(GlUtil.ATTR_VAL, 2, GLES20.GL_FLOAT, false, STRIDE * 4, quadBuf);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_VAL);
        if (colorAttr >= 0) {
            quadBuf.position(4);
            GLES20.glVertexAttribPointer(colorAttr, 4, GLES20.GL_FLOAT, false, STRIDE * 4, quadBuf);
            GLES20.glEnableVertexAttribArray(colorAttr);
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, floats / STRIDE);
        if (colorAttr >= 0) GLES20.glDisableVertexAttribArray(colorAttr);
        GLES20.glDisableVertexAttribArray(GlUtil.ATTR_VAL);
    }

    private void drawPaint(StickerSpec spec, float[][] faces, float presence, float[] opA, float[] opB,
                           int opCount, int inW, int inH, boolean lowTier, float timeS) {
        if (meshIbo == 0) {
            int[] ids = new int[1];
            GLES20.glGenBuffers(1, ids, 0);
            meshIbo = ids[0];
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, meshIbo);
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, FaceMesh.TRIANGLES.length * 2,
                    GlUtil.shortBuffer(FaceMesh.TRIANGLES), GLES20.GL_STATIC_DRAW);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        }
        if (meshBuf == null) meshBuf = GlUtil.floatBuffer(FaceMesh.VERTEX_COUNT * 4);
        boolean fx = paintFxTex != 0;
        if (fx && paintFxProg == null) paintFxProg = new GlProgram(PAINT_VS, PAINT_FX_FS);
        if (!fx && paintProg == null) paintProg = new GlProgram(PAINT_VS, PAINT_FS);
        GlProgram prog = fx ? paintFxProg : paintProg;
        int n = Math.min(opCount, MAX_OPS);
        // Reversed, so the shader undoes the last op first with a plain loop index.
        for (int i = 0; i < n; i++) {
            System.arraycopy(opA, 4 * (n - 1 - i), revA, 4 * i, 4);
            System.arraycopy(opB, 4 * (n - 1 - i), revB, 4 * i, 4);
        }
        prog.use();
        prog.set4f("uPosXform", place[0], place[1], place[2], place[3]);
        prog.set4f("uPosRot", place[4], place[5], place[6], place[7]);
        prog.set2f("uWarpSize", inW, inH);
        prog.set1i("uOpCount", n);
        prog.set1i("uIter", lowTier ? 3 : 6);
        prog.set4fv("uOpA[0]", revA, n);
        prog.set4fv("uOpB[0]", revB, n);
        prog.set1f("uFade", presence);
        if (fx) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, paintFxTex);
            prog.set1i("uFx", 1);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            double ph = (timeS * (double) spec.fxSpeed) % (2.0 * Math.PI);
            prog.set1f("uPhase", (float) ph);
            prog.set1f("uGain", spec.fxGain);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, paintTex);
        prog.set1i("uTex", 0);

        // Mesh triangles wind one way in UV space; on screen that depends on the picture (mirrored
        // or not) and on the output placement (a mirror or a flip reverses it, rotation does not).
        boolean placementFlips = place[0] * place[1] < 0f;
        GLES20.glEnable(GLES20.GL_CULL_FACE);
        GLES20.glCullFace(GLES20.GL_BACK);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, meshIbo);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_VAL);
        for (float[] lm : faces) {
            if (lm == null || lm.length < FaceMesh.VERTEX_COUNT * 2) continue;
            meshBuf.clear();
            for (int i = 0; i < FaceMesh.VERTEX_COUNT; i++) {
                meshBuf.put(lm[2 * i]).put(1f - lm[2 * i + 1])
                        .put(FaceMesh.UV[2 * i]).put(FaceMesh.UV[2 * i + 1]);
            }
            float screen = area(lm, FaceRegions.FOREHEAD, FaceRegions.RIGHT_CHEEK, FaceRegions.LEFT_CHEEK);
            float uv = uvArea(FaceRegions.FOREHEAD, FaceRegions.RIGHT_CHEEK, FaceRegions.LEFT_CHEEK);
            boolean frontIsCcw = ((screen * uv) < 0f) != placementFlips;
            GLES20.glFrontFace(frontIsCcw ? GLES20.GL_CCW : GLES20.GL_CW);
            meshBuf.position(0);
            GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, 16, meshBuf);
            meshBuf.position(2);
            GLES20.glVertexAttribPointer(GlUtil.ATTR_VAL, 2, GLES20.GL_FLOAT, false, 16, meshBuf);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, FaceMesh.TRIANGLES.length, GLES20.GL_UNSIGNED_SHORT, 0);
        }
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES20.glDisableVertexAttribArray(GlUtil.ATTR_VAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glFrontFace(GLES20.GL_CCW);
        if (fx) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        }
    }

    /** Signed area in upright uv (v up), like the makeup pass. */
    private static float area(float[] lm, int a, int b, int c) {
        float ax = lm[2 * a], ay = 1f - lm[2 * a + 1];
        float bx = lm[2 * b], by = 1f - lm[2 * b + 1];
        float cx = lm[2 * c], cy = 1f - lm[2 * c + 1];
        return (bx - ax) * (cy - ay) - (cx - ax) * (by - ay);
    }

    private static float uvArea(int a, int b, int c) {
        float[] uv = FaceMesh.UV;
        return (uv[2 * b] - uv[2 * a]) * (uv[2 * c + 1] - uv[2 * a + 1])
                - (uv[2 * c] - uv[2 * a]) * (uv[2 * b + 1] - uv[2 * a + 1]);
    }

    /** Frees GL objects; GL thread with the context current. */
    void release() {
        if (quadProg != null) quadProg.release();
        if (paintProg != null) paintProg.release();
        if (paintFxProg != null) paintFxProg.release();
        freeTextures();
        if (meshIbo != 0) GLES20.glDeleteBuffers(1, new int[]{meshIbo}, 0);
        reset();
        scene.reset(null);
        wantedKey = null;
        Baked b = baked.getAndSet(null);
        if (b != null) b.recycle();
    }
}
