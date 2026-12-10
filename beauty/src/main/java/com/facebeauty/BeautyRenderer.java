package com.facebeauty;

import android.graphics.Color;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.SystemClock;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * GPU beauty pipeline. All methods except {@link #setParams} / {@link #setFaces} must run on the
 * thread that owns the GL context.
 *
 * <p>Per frame:
 * <ol>
 * <li>(when the tracker is idle) copy the frame into a small buffer for the landmark model,
 *     read back asynchronously through a PBO on GLES3;</li>
 * <li>rasterize feathered face-region masks from the landmarks (no blur passes needed);</li>
 * <li>low-res Gaussian mean + local deviation of the frame (4 tiny passes);</li>
 * <li>one full-res pass on a warped mesh that does smoothing, whitening, sharpening, lipstick,
 *     teeth/eyes and geometry together.</li>
 * </ol>
 */
public final class BeautyRenderer {

    public enum ScaleType { FILL, FIT }

    /** Where and how to draw the result. */
    public static final class Target {
        /** Framebuffer id, 0 for the window surface. */
        public int framebuffer;
        public int width;
        public int height;
        public boolean mirror;
        /** Draw upside down, so glReadPixels returns rows top-down. */
        public boolean flipY;
        public ScaleType scaleType = ScaleType.FILL;
        /**
         * Clockwise rotation (0, 90, 180 or 270) a consumer will apply to this target to show it
         * upright, as in WebRTC's {@code VideoFrame#getRotation()}. The upright result is written
         * rotated by the inverse, so {@link #width} x {@link #height} are the buffer (sensor) size,
         * not the upright size. 0 draws upright, exactly as before.
         */
        public int rotation;
    }

    private static final float FADE_IN_S = 0.12f;
    private static final float FADE_OUT_S = 0.3f;
    /**
     * Fade when the tracker reports its landmarks as unreliable (see
     * {@link #setSyncedFaces(FaceFrame, float)}): two frames, so that effects are not drawn
     * where the face probably is not.
     */
    private static final float FADE_DOWN_S = 0.067f;
    private static final long STALE_NS = 1_000_000_000L;
    private static final float MAX_PREDICT_S = 0.15f;
    private static final float PREDICT_GAIN = 0.9f;
    private static final int MAX_OPS = Shaders.MAX_OPS;
    private static final int MAX_FACES = Shaders.MAX_BODY;
    private static final int MAX_CMDS = 16 * MAX_FACES;
    private static final int MODE_ADD = 0;
    private static final int MODE_CUT = 1;

    private final BeautyConfig config;
    private final FaceTracker tracker;
    private volatile BeautyParams params = BeautyParams.natural();
    private volatile FaceFrame fixedFaces;
    /** Per-frame landmarks from {@link SyncedBeautyRenderer} (GL thread only). */
    private FaceFrame syncedFaces;
    private float syncedConfidence = 1f;

    private boolean glReady;
    private boolean es3;
    private final GlProgram[] copyProg = new GlProgram[2];
    private final GlProgram[] blurInProg = new GlProgram[2];
    private final GlProgram[] devProg = new GlProgram[2];
    private final GlProgram[] compProg = new GlProgram[2];
    private GlProgram blurProg;
    private GlProgram maskProg;
    private GlProgram makeupProg;
    private GlProgram presentProg;
    private final Fbo makeup = new Fbo();
    private int makeupTex;
    private int regionTex;
    private final Fbo regions = new Fbo();
    private boolean regionsDrawn;
    private final float[] iris = new float[MAX_FACES * 2 * 4];
    private int irisCount;
    private int meshIbo;
    private FloatBuffer meshVerts;
    private boolean makeupDrawn;
    private int lutTex;
    private Object lutKey;
    private final float[] lutP = new float[4];
    private final Fbo tmp = new Fbo();
    private final Fbo mean = new Fbo();
    private final Fbo dev = new Fbo();
    private final Fbo mask = new Fbo();
    private final Fbo detect = new Fbo();
    /**
     * Frame memory ({@link Shaders#LIP_MEMORY_FS}), ping-pong: lips per face, the light. It takes
     * the composite's eighth texture unit (unit 7), the last one GLES2 guarantees.
     */
    private final Fbo[] lipMem = {new Fbo(), new Fbo()};
    private int lipMemCur;
    private boolean lipMemStale = true;
    /** The light texel must start over (no face or no cast correction last frame). */
    private boolean lightStale = true;
    /** The frame memory was drawn this frame (bind it, else texture 0: nothing remembered). */
    private boolean frameMemReady;
    private long lastMemNs;
    private GlProgram lipMemProg;
    private int lipMemUnits = -1;
    private final float[] lipMemState = new float[MAX_FACES * 4];
    private static final int MEM_WIDTH = MAX_FACES + 2;
    private static final int LIP_MEM_UNIT = 7;
    private FloatBuffer quad;
    private int gridVbo;
    private int gridIbo;
    private int gridIndexCount;
    private int gridInW;
    private int gridInH;

    // Detection readback.
    private ByteBuffer readBuf;
    private int pbo;
    private int pboSize;
    private boolean readPending;
    /** GPU fence after the async readback (GLES3); 0 if none. */
    private long readFence;
    private int readW;
    private int readH;
    private long readTimeNs;

    // Colour look. The LUT is baked off the GL thread for live pipelines (asyncLut).
    private static final ExecutorService LUT_BAKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "BeautyLut");
        t.setDaemon(true);
        return t;
    });
    boolean asyncLut;
    private BeautyParams lutParams;
    private Object lutWanted;
    private Object lutRequested;
    private boolean lutShown;
    private volatile Object lutBakeTarget;
    /** {key, Bitmap} handed from the baker thread to the GL thread. */
    private final AtomicReference<Object[]> lutBaked = new AtomicReference<>();

    private GpuPassTimer passTimer;

    // Face state.
    private float[][] faces = new float[0][];
    private float[][] predicted = new float[0][];
    /** Face present (0-1, fade state): skin smoothing, whitening, the neck and dim-room lift. */
    private float presence;
    /**
     * How far the landmarks can be trusted (0-1, fade state; flow tracking's confidence, else 1).
     * Only effects that show where the landmarks are wrong (makeup, lip and eye masks,
     * reshape, iris, stickers) fade with it: a feathered skin mask a little off is invisible,
     * while switching smoothing off and on would make the face flicker in dim rooms.
     */
    private float trust = 1f;
    /** presence x trust: visibility of the landmark-exact effects. */
    private float precise;
    private long lastFrameNs;
    private float maxFaceWidthPx;
    /** Blur spread of this frame's statistics pass (low-res px), for the wider smoothing base. */
    private float statSpread = 1f;
    private final float[] look = new float[LOOK_SIZE];

    // Per-frame uniforms.
    private final float[] opA = new float[MAX_OPS * 4];
    private final float[] opB = new float[MAX_OPS * 4];
    private int opCount;
    private final float[] bodyA = new float[MAX_FACES * 4];
    private final float[] bodyB = new float[MAX_FACES * 4];
    /** Per face: the bindi zone the blemish removal never touches (segment ends, px). */
    private final float[] bindi = new float[MAX_FACES * 4];
    /**
     * Per face, for pixel-guided makeup: up axis (unit, px, v up), then the upright uv of the
     * skin below the lower lip (a third skin reference for the lips, see {@link #mkSkin}).
     */
    private final float[] mkFace = new float[MAX_FACES * 4];
    /**
     * Per face, upright uv of two points each (their local means are the colour references the
     * lip classifier compares every pixel with): the middles of the upper and lower lip, and the
     * skin just beside the mouth corners.
     */
    private final float[] mkLip = new float[MAX_FACES * 4];
    private final float[] mkSkin = new float[MAX_FACES * 4];
    /** Per face: upright uv of the forehead skin above each brow (a skin colour reference). */
    private final float[] mkBrow = new float[MAX_FACES * 4];
    /**
     * Per brow (right, left of each face): the zone where pixels clearly darker than the forehead
     * above it count as brow hair, kept from smoothing and whitening: a segment (px, v up), then
     * the forehead's uv, the zone radius (px) and the presence. See {@link #browZone}.
     */
    private final float[] brow = new float[MAX_FACES * 8];
    private final float[] browK = new float[MAX_FACES * 8];
    /**
     * Skin reference points of the first face for the per-frame light statistics
     * of the composite vertex shader (upright uv): cheeks; forehead above each brow; below the
     * lower lip, then w = face presence (0 = no face, statistics off). See {@link #skinReferences}.
     */
    private final float[] faceRef = new float[12];
    /** Whether vertex shaders can sample textures (-1 = not asked yet). */
    private int vertexTextures = -1;
    private int bodyCount;

    // Mask geometry: x, y, value per vertex, drawn as a list of commands.
    private float[] maskVerts = new float[4096];
    private int maskFloats;
    private final int[] cmdStart = new int[MAX_CMDS];
    private final int[] cmdCount = new int[MAX_CMDS];
    private final int[] cmdMode = new int[MAX_CMDS];
    private final float[] cmdColor = new float[MAX_CMDS * 4];
    private int cmdTotal;
    private FloatBuffer maskBuffer;
    private final float[] pts = new float[80];
    private final float[] scratchIn = new float[80];
    private final float[] scratchOut = new float[80];
    /** Lip prior margin: each side of the landmark contour, as a fraction of the mouth width. */
    static final float LIP_FEATHER = 0.10f;
    /** Skin reference beside each mouth corner, this fraction of the mouth width outward. */
    static final float SKIN_REF_OUT = 0.22f;

    private final float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

    // AR stickers (see drawOutput).
    private final StickerRenderer stickers = new StickerRenderer();
    /** Debugging: dots on the landmarks each frame is drawn with (see {@link LandmarkOverlay}). */
    volatile boolean debugLandmarks;
    private final LandmarkOverlay overlay = new LandmarkOverlay();
    private final Target tile = new Target();
    private int[] tileRects = new int[4 * 9];
    /** Viewport origin of the composite pass (non-zero only for grid tiles). */
    private int vpX;
    private int vpY;

    /**
     * @param tracker live landmark source, or null when faces are supplied via {@link #setFaces}.
     */
    public BeautyRenderer(BeautyConfig config, FaceTracker tracker) {
        this.config = config;
        this.tracker = tracker;
        // Live preview: never stall a frame on baking a colour look. Stills bake inline.
        this.asyncLut = tracker != null;
    }

    /** Diagnostics: per-pass GPU timing (GLES3 contexts), or null. GL thread. */
    public void setPassTimer(GpuPassTimer timer) {
        passTimer = timer;
    }

    /** Thread-safe; the params are copied. */
    public void setParams(BeautyParams p) {
        params = p.copy();
    }

    /** Use these landmarks instead of the tracker (still images). Pass null to go back. */
    public void setFaces(FaceFrame frame) {
        fixedFaces = frame;
    }

    /**
     * How visible the landmark-exact effects (makeup, reshape) were on the last
     * {@link #render} (0-1, fade state). GL thread.
     */
    float effectPresence() {
        return precise;
    }

    /** Landmarks for the next {@link #render} call; enables fade but no prediction. */
    void setSyncedFaces(FaceFrame frame) {
        setSyncedFaces(frame, 1f);
    }

    /**
     * Like {@link #setSyncedFaces(FaceFrame)}, with how much the landmarks can be trusted (0-1):
     * the landmark-exact effects fade quickly toward it (and back in at the usual rate), skin
     * effects stay; 0 with no faces means the face is known to be gone and all effects
     * disappear within two frames.
     */
    void setSyncedFaces(FaceFrame frame, float confidence) {
        syncedFaces = frame;
        syncedConfidence = Math.max(0f, Math.min(1f, confidence));
    }

    /** Copies the input into {@code dst} upright (identity texture matrix afterwards). */
    void copyFrame(int texture, boolean oes, float[] texMatrix, Fbo dst) {
        int v = oes ? 1 : 0;
        int target = oes ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        dst.bind();
        GlProgram prog = program(copyProg, v, Shaders.QUAD_VS, Shaders.COPY_FS);
        prog.use();
        prog.setMat4("uTexMatrix", texMatrix);
        prog.set1f("uFlipY", 1f);
        bindTexture(0, target, texture);
        prog.set1i("uInput", 0);
        drawQuad();
        GLES20.glBindTexture(target, 0);
    }

    /**
     * Feeds the landmark model from an arbitrary texture (used by the synced pipeline). On GLES3
     * the pixels come back asynchronously; {@link #pollReadback} hands them to the model.
     */
    void feedTracker(FaceTracker t, int texture, boolean oes, float[] texMatrix, int inW, int inH, long timeNs) {
        int target = oes ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        feedTracker(t, texture, target, oes ? 1 : 0, texMatrix, inW, inH, timeNs, false);
        GLES20.glBindTexture(target, 0);
    }

    /**
     * Completes an async detection readback once the GPU has finished it (never blocks).
     *
     * @return true while a readback is still in flight
     */
    boolean pollReadback(FaceTracker t) {
        if (!readPending) return false;
        if (readFence != 0) {
            int r = GLES30.glClientWaitSync(readFence, 0, 0);
            if (r == GLES30.GL_TIMEOUT_EXPIRED) return true;
            GLES30.glDeleteSync(readFence);
            readFence = 0;
        }
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo);
        Buffer mapped = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, readW * readH * 4,
                GLES30.GL_MAP_READ_BIT);
        boolean ok = mapped instanceof ByteBuffer;
        if (ok) {
            readBuf.clear();
            readBuf.put((ByteBuffer) mapped);
            readBuf.flip();
        }
        GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER);
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
        readPending = false;
        if (ok) t.submit(readBuf, readW, readH, readTimeNs);
        return false;
    }

    /** True while an async detection readback waits for the GPU ({@link #pollReadback}). */
    boolean isReadbackPending() {
        return readPending;
    }

    /** Creates GL objects. Call once the context is current (again after a context loss). */
    public void init() {
        glReady = false;
        es3 = GlUtil.isEs3Context();
        for (int i = 0; i < 2; i++) {
            copyProg[i] = blurInProg[i] = devProg[i] = compProg[i] = null;
        }
        blurProg = new GlProgram(Shaders.QUAD_VS, Shaders.FRAG_PRECISION + Shaders.BLUR_FS);
        maskProg = new GlProgram(Shaders.MASK_VS, Shaders.MASK_FS);
        makeupProg = new GlProgram(Shaders.MAKEUP_VS, Shaders.MAKEUP_FS);
        presentProg = new GlProgram(Shaders.PRESENT_VS, Shaders.PRESENT_FS);
        lipMemProg = new GlProgram(Shaders.QUAD_VS, Shaders.LIP_MEMORY_FS);
        lipMem[0].framebuffer = lipMem[1].framebuffer = 0;
        lightStale = true;
        lastMemNs = 0;
        lipMemStale = true;
        quad = GlUtil.floatBuffer(new float[]{0, 0, 1, 0, 0, 1, 1, 1});
        tmp.framebuffer = mean.framebuffer = dev.framebuffer = mask.framebuffer = detect.framebuffer = 0;
        makeup.framebuffer = 0;
        regions.framebuffer = 0;
        makeupTex = regionTex = meshIbo = lutTex = 0;
        lutKey = null;
        lutParams = null;
        lutRequested = null;
        lutShown = false;
        gridVbo = gridIbo = 0;
        gridInW = gridInH = 0;
        stickers.reset();
        pbo = 0;
        readFence = 0;
        readPending = false;
        glReady = true;
    }

    /**
     * Renders one frame.
     *
     * @param texture   input texture (camera OES texture or a GL_TEXTURE_2D)
     * @param oes       true for GL_TEXTURE_EXTERNAL_OES
     * @param texMatrix maps upright uv to the texture (SurfaceTexture#getTransformMatrix)
     * @param inW       upright input width in px
     * @param inH       upright input height in px
     */
    public void render(int texture, boolean oes, float[] texMatrix, int inW, int inH, Target out) {
        if (!glReady || inW <= 0 || inH <= 0) return;
        BeautyParams p = params;
        int v = oes ? 1 : 0;
        int target = oes ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        long now = SystemClock.elapsedRealtimeNanos();

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);

        ensureBuffers(inW, inH);
        if (tracker != null && fixedFaces == null) {
            feedTracker(tracker, texture, target, v, texMatrix, inW, inH, now, false);
        }
        updateFaces(now);
        buildFaceGeometry(p, inW, inH);
        GpuPassTimer timer = passTimer;
        if (timer != null) timer.mark("mask");
        drawMask();
        if (timer != null) timer.mark("makeup");
        makeupDrawn = drawMakeup(p, inW, inH);
        if (timer != null) timer.mark("regions");
        regionsDrawn = drawRegions(p, inW, inH);
        updateLut(p);

        float spread = maxFaceWidthPx > 0f
                ? clamp(0.03f * maxFaceWidthPx / config.processDownscale / 3.23f, 0.7f, 4f) : 1f;
        statSpread = spread;
        if (timer != null) timer.mark("stats");
        drawStatistics(texture, target, v, texMatrix, spread, p.smoothing > 0f);
        updateFrameMemory(p, now);
        if (timer != null) timer.mark("output");
        drawOutput(texture, target, v, texMatrix, inW, inH, p, out, now);
        if (timer != null) timer.end();

        GLES20.glBindTexture(target, 0);
        lastFrameNs = now;
    }

    // ---------------------------------------------------------------- setup

    private GlProgram program(GlProgram[] cache, int v, String vs, String fsBody) {
        if (cache[v] == null) cache[v] = new GlProgram(vs, Shaders.inputHeader(v == 1) + fsBody);
        return cache[v];
    }

    private void ensureBuffers(int inW, int inH) {
        int lw = Math.max(16, Math.round(inW / config.processDownscale));
        int lh = Math.max(16, Math.round(inH / config.processDownscale));
        tmp.ensure(lw, lh);
        mean.ensure(lw, lh);
        dev.ensure(lw, lh);
        // Masks never need to be coarser than half resolution; they are cheap geometry.
        float md = Math.min(config.processDownscale, 2f);
        mask.ensure(Math.max(16, Math.round(inW / md)), Math.max(16, Math.round(inH / md)));
        if (inW != gridInW || inH != gridInH) buildGrid(inW, inH);
    }

    private void buildGrid(int inW, int inH) {
        int cols = Math.max(16, Math.min(160, Math.round(inW / (float) config.warpCellPx)));
        int rows = Math.max(16, Math.min(160, Math.round(inH / (float) config.warpCellPx)));
        float[] verts = new float[(cols + 1) * (rows + 1) * 2];
        int k = 0;
        for (int y = 0; y <= rows; y++) {
            for (int x = 0; x <= cols; x++) {
                verts[k++] = x / (float) cols;
                verts[k++] = y / (float) rows;
            }
        }
        short[] idx = new short[cols * rows * 6];
        k = 0;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                int a = y * (cols + 1) + x;
                int b = a + cols + 1;
                idx[k++] = (short) a;
                idx[k++] = (short) (a + 1);
                idx[k++] = (short) b;
                idx[k++] = (short) b;
                idx[k++] = (short) (a + 1);
                idx[k++] = (short) (b + 1);
            }
        }
        if (gridVbo == 0) {
            int[] ids = new int[2];
            GLES20.glGenBuffers(2, ids, 0);
            gridVbo = ids[0];
            gridIbo = ids[1];
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, gridVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, verts.length * 4, GlUtil.floatBuffer(verts), GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, gridIbo);
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, idx.length * 2, GlUtil.shortBuffer(idx), GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        gridIndexCount = idx.length;
        gridInW = inW;
        gridInH = inH;
    }

    // ---------------------------------------------------------------- detection feed

    private void feedTracker(FaceTracker t, int texture, int target, int v, float[] texMatrix, int inW, int inH, long now,
                             boolean syncRead) {
        if (readPending) {
            // Finish the earlier async readback once the GPU is done with it (fence-checked).
            pollReadback(t);
            return;
        }
        if (!t.isIdle()) return;

        int size = config.detectionSize;
        int dw, dh;
        if (inW >= inH) {
            dw = Math.min(size, inW);
            dh = Math.round(dw * inH / (float) inW);
        } else {
            dh = Math.min(size, inH);
            dw = Math.round(dh * inW / (float) inH);
        }
        dw = Math.max(2, dw & ~1);
        dh = Math.max(2, dh & ~1);
        detect.ensure(dw, dh);
        detect.bind();
        GlProgram prog = program(copyProg, v, Shaders.QUAD_VS, Shaders.COPY_FS);
        prog.use();
        prog.setMat4("uTexMatrix", texMatrix);
        prog.set1f("uFlipY", -1f);
        bindTexture(0, target, texture);
        prog.set1i("uInput", 0);
        drawQuad();

        int bytes = dw * dh * 4;
        if (readBuf == null || readBuf.capacity() < bytes) {
            readBuf = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        }
        readBuf.clear();
        readBuf.limit(bytes);
        GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1);
        if (es3 && !syncRead) {
            if (pbo == 0) {
                int[] ids = new int[1];
                GLES30.glGenBuffers(1, ids, 0);
                pbo = ids[0];
                pboSize = 0;
            }
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo);
            if (pboSize != bytes) {
                GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, bytes, null, GLES30.GL_STREAM_READ);
                pboSize = bytes;
            }
            GLES30.glReadPixels(0, 0, dw, dh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, 0);
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
            // Kick the GPU now so the copy is usually finished by the end of this frame.
            readFence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            GLES20.glFlush();
            readPending = true;
            readW = dw;
            readH = dh;
            readTimeNs = now;
        } else {
            GLES20.glReadPixels(0, 0, dw, dh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, readBuf);
            t.submit(readBuf, dw, dh, now);
        }
    }

    private void updateFaces(long now) {
        updatePresence(now);
        precise = presence * trust;
    }

    private void updatePresence(long now) {
        FaceFrame fixed = fixedFaces;
        if (fixed != null) {
            faces = fixed.faces;
            presence = 1f;
            trust = 1f;
            return;
        }
        float dt = lastFrameNs == 0 ? 0f : Math.min(0.1f, (now - lastFrameNs) / 1e9f);
        FaceFrame s = syncedFaces;
        if (s != null) {
            // Landmarks computed for exactly this frame: no prediction or staleness needed.
            float c = syncedConfidence;
            if (s.faces.length > 0) {
                faces = s.faces;
                presence = Math.min(1f, presence + dt / FADE_IN_S);
                if (trust > c) trust = Math.max(c, trust - dt / FADE_DOWN_S);
                else trust = Math.min(c, trust + dt / FADE_IN_S);
            } else {
                presence = Math.max(0f, presence - dt / (c <= 0f ? FADE_DOWN_S : FADE_OUT_S));
                if (presence == 0f) faces = FaceFrame.EMPTY.faces;
            }
            return;
        }
        trust = 1f;
        FaceFrame f = tracker != null ? tracker.getLatest() : FaceFrame.EMPTY;
        // Landmarks older than this no longer match the image; fade out rather than mis-draw.
        boolean fresh = now - f.timestampNs < STALE_NS;
        if (f.faces.length > 0 && fresh) {
            faces = predict(f, now);
            presence = Math.min(1f, presence + dt / FADE_IN_S);
        } else {
            // Keep the last landmarks while fading out so a dropped detection never pops.
            presence = Math.max(0f, presence - dt / FADE_OUT_S);
            if (presence == 0f) faces = FaceFrame.EMPTY.faces;
        }
    }

    /**
     * Landmarks arrive 50-150 ms after their frame on low-end phones. Extrapolating along the
     * smoothed velocity keeps masks and warps on a moving face instead of trailing behind it.
     */
    private float[][] predict(FaceFrame f, long now) {
        if (f.velocities == null) return f.faces;
        float ahead = Math.min(MAX_PREDICT_S, Math.max(0f, (now - f.timestampNs) / 1e9f)) * PREDICT_GAIN;
        if (predicted.length != f.faces.length) predicted = new float[f.faces.length][];
        for (int i = 0; i < f.faces.length; i++) {
            float[] src = f.faces[i];
            float[] vel = f.velocities[i];
            if (predicted[i] == null || predicted[i].length != src.length) predicted[i] = new float[src.length];
            float[] dst = predicted[i];
            for (int j = 0; j < src.length; j++) dst[j] = src[j] + vel[j] * ahead;
        }
        return predicted;
    }

    // ---------------------------------------------------------------- geometry

    private void buildFaceGeometry(BeautyParams p, int w, int h) {
        opCount = 0;
        bodyCount = 0;
        faceRef[11] = 0f;
        irisCount = 0;
        cmdTotal = 0;
        maskFloats = 0;
        maxFaceWidthPx = 0f;
        if (presence <= 0f) return;

        float eye = clamp01(p.eyeEnlarge) * precise;
        float slim = clamp01(p.faceSlim) * precise;
        float chin = clamp01(p.chinSlim) * precise;
        float nose = clamp01(p.noseSlim) * precise;

        for (float[] lm : faces) {
            if (bodyCount >= MAX_FACES) break;
            if (lm == null || lm.length < FaceRegions.MIN_LANDMARKS * 2) continue;

            // Pixel space, v up (same space the warp shader works in).
            float faceW = dist(lm, FaceRegions.RIGHT_CHEEK, FaceRegions.LEFT_CHEEK, w, h);
            float faceH = dist(lm, FaceRegions.FOREHEAD, FaceRegions.CHIN, w, h);
            if (faceW < 8f || faceH < 8f) continue;
            maxFaceWidthPx = Math.max(maxFaceWidthPx, faceW);
            float chinX = px(lm, FaceRegions.CHIN, w), chinY = py(lm, FaceRegions.CHIN, h);
            float upX = (px(lm, FaceRegions.FOREHEAD, w) - chinX) / faceH;
            float upY = (py(lm, FaceRegions.FOREHEAD, h) - chinY) / faceH;
            float axX = px(lm, FaceRegions.LEFT_EYE_OUTER, w) - px(lm, FaceRegions.RIGHT_EYE_OUTER, w);
            float axY = py(lm, FaceRegions.LEFT_EYE_OUTER, h) - py(lm, FaceRegions.RIGHT_EYE_OUTER, h);
            float axLen = (float) Math.hypot(axX, axY);
            if (axLen < 1e-3f) continue;
            axX /= axLen;
            axY /= axLen;

            // Neck/ears region: ellipse centred a bit below the face centre.
            int b = bodyCount * 4;
            float cx = (px(lm, FaceRegions.FOREHEAD, w) + chinX) * 0.5f - upX * 0.35f * faceH;
            float cy = (py(lm, FaceRegions.FOREHEAD, h) + chinY) * 0.5f - upY * 0.35f * faceH;
            bodyA[b] = cx;
            bodyA[b + 1] = cy;
            bodyA[b + 2] = axX;
            bodyA[b + 3] = axY;
            bodyB[b] = 1f / (0.9f * faceW);
            bodyB[b + 1] = 1f / (1.05f * faceH);
            bodyB[b + 2] = presence;
            // Bindi zone (kept by blemish removal): between the brows up the forehead centre.
            bodyB[b + 3] = 0.045f * faceW;
            bindi[b] = px(lm, FaceRegions.BINDI_LOW, w);
            bindi[b + 1] = py(lm, FaceRegions.BINDI_LOW, h);
            bindi[b + 2] = px(lm, FaceRegions.BINDI_HIGH, w);
            bindi[b + 3] = py(lm, FaceRegions.BINDI_HIGH, h);
            mkFace[b] = upX;
            mkFace[b + 1] = upY;
            makeupReferences(lm, b, mkLip, mkSkin, mkFace, mkBrow);
            for (int k = 0; k < 2; k++) {
                int at = 2 * b + 4 * k;
                browK[at] = mkBrow[b + 2 * k];
                browK[at + 1] = mkBrow[b + 2 * k + 1];
                browK[at + 2] = browZone(lm, k == 0 ? FaceRegions.RIGHT_BROW_UPPER : FaceRegions.LEFT_BROW_UPPER,
                        k == 0 ? FaceRegions.RIGHT_BROW_LOWER : FaceRegions.LEFT_BROW_LOWER, w, h, brow, at);
                browK[at + 3] = presence;
            }
            if (bodyCount == 0) {
                skinReferences(lm, mkFace, mkBrow, faceRef);
                faceRef[11] = presence;
            }
            bodyCount++;

            if (eye > 0f) {
                addEyeOp(lm, FaceRegions.RIGHT_EYE, FaceRegions.RIGHT_EYE_OUTER, FaceRegions.RIGHT_EYE_INNER, eye, w, h);
                addEyeOp(lm, FaceRegions.LEFT_EYE, FaceRegions.LEFT_EYE_OUTER, FaceRegions.LEFT_EYE_INNER, eye, w, h);
            }
            if (chin > 0f) {
                // Shorter chin: lift the chin tip; narrower chin: pull its sides to the midline.
                addMoveOp(chinX, chinY, upX * chin * 0.07f * faceH, upY * chin * 0.07f * faceH, 0.38f * faceW);
                for (int idx : FaceRegions.CHIN_SIDES) {
                    addInwardOp(lm, idx, chinX, chinY, upX, upY, chin * 0.04f * faceW, 0.25f * faceW, w, h);
                }
            }
            if (slim > 0f) {
                for (int i = 0; i < FaceRegions.JAW_PAIRS.length; i++) {
                    float amount = slim * 0.055f * faceW * FaceRegions.JAW_WEIGHTS[i];
                    for (int idx : FaceRegions.JAW_PAIRS[i]) {
                        addInwardOp(lm, idx, chinX, chinY, upX, upY, amount, 0.35f * faceW, w, h);
                    }
                }
            }
            if (nose > 0f) {
                float rx = px(lm, FaceRegions.RIGHT_NOSE_WING, w), ry = py(lm, FaceRegions.RIGHT_NOSE_WING, h);
                float lx = px(lm, FaceRegions.LEFT_NOSE_WING, w), ly = py(lm, FaceRegions.LEFT_NOSE_WING, h);
                float noseW = (float) Math.hypot(lx - rx, ly - ry);
                float mx = (lx + rx) * 0.5f, my = (ly + ry) * 0.5f;
                float k = nose * 0.12f;
                addMoveOp(rx, ry, (mx - rx) * k, (my - ry) * k, noseW * 0.55f);
                addMoveOp(lx, ly, (mx - lx) * k, (my - ly) * k, noseW * 0.55f);
            }
            addReshapeOps(p, lm, faceW, faceH, chinX, chinY, upX, upY, axX, axY, w, h);
            addIris(lm, w, h);

            buildMasks(lm, upX, upY, w, h);
        }
    }

    /**
     * Colour reference points for pixel-guided makeup, all in upright uv (pure; unit-tested):
     * {@code lip} = middles of the upper and lower lip, {@code skin} = beside each mouth corner
     * ({@link #SKIN_REF_OUT} of the mouth width outward), {@code chin[b + 2..3]} = below the lower
     * lip (as far below its edge as the lower lip is thick), {@code brow} = the forehead above the
     * middle of each brow (1.2 brow heights above its top edge). Writes 4 floats at {@code b}.
     */
    static void makeupReferences(float[] lm, int b, float[] lip, float[] skin, float[] chin, float[] brow) {
        lip[b] = (lm[2 * FaceRegions.LIP_TOP] + lm[2 * FaceRegions.UPPER_LIP]) * 0.5f;
        lip[b + 1] = 1f - (lm[2 * FaceRegions.LIP_TOP + 1] + lm[2 * FaceRegions.UPPER_LIP + 1]) * 0.5f;
        lip[b + 2] = (lm[2 * FaceRegions.LIP_BOTTOM] + lm[2 * FaceRegions.LOWER_LIP]) * 0.5f;
        lip[b + 3] = 1f - (lm[2 * FaceRegions.LIP_BOTTOM + 1] + lm[2 * FaceRegions.LOWER_LIP + 1]) * 0.5f;
        int r = FaceRegions.MOUTH_RIGHT, l = FaceRegions.MOUTH_LEFT;
        float dx = lm[2 * l] - lm[2 * r], dy = lm[2 * l + 1] - lm[2 * r + 1];
        skin[b] = lm[2 * r] - dx * SKIN_REF_OUT;
        skin[b + 1] = 1f - (lm[2 * r + 1] - dy * SKIN_REF_OUT);
        skin[b + 2] = lm[2 * l] + dx * SKIN_REF_OUT;
        skin[b + 3] = 1f - (lm[2 * l + 1] + dy * SKIN_REF_OUT);
        int lo = FaceRegions.LIP_BOTTOM, in = FaceRegions.LOWER_LIP;
        chin[b + 2] = 2f * lm[2 * lo] - lm[2 * in];
        chin[b + 3] = 1f - (2f * lm[2 * lo + 1] - lm[2 * in + 1]);
        foreheadAbove(lm, FaceRegions.RIGHT_BROW_UPPER, FaceRegions.RIGHT_BROW_LOWER, brow, b);
        foreheadAbove(lm, FaceRegions.LEFT_BROW_UPPER, FaceRegions.LEFT_BROW_LOWER, brow, b + 2);
    }

    /** Cheek centre: midway between a cheekbone point and the cheek below it. */
    static final int[][] CHEEK_REFS = {{50, 205}, {280, 425}};

    /**
     * Skin colour / brightness references of one face for the composite vertex shader (pure;
     * unit-tested), upright uv: {@code out[0..3]} the two cheek centres, {@code out[4..7]} the
     * forehead above each brow and {@code out[8..9]} the skin below the lower lip (both taken from
     * {@link #makeupReferences}' output for face 0). Leaves {@code out[10..11]} alone.
     */
    static void skinReferences(float[] lm, float[] chin, float[] brow, float[] out) {
        for (int i = 0; i < 2; i++) {
            int a = CHEEK_REFS[i][0], b = CHEEK_REFS[i][1];
            out[2 * i] = (lm[2 * a] + lm[2 * b]) * 0.5f;
            out[2 * i + 1] = 1f - (lm[2 * a + 1] + lm[2 * b + 1]) * 0.5f;
        }
        System.arraycopy(brow, 0, out, 4, 4);
        out[8] = chin[2];
        out[9] = chin[3];
    }

    /**
     * The zone around one brow where hair is looked for (pure; unit-tested): writes the segment
     * (px, v up) between the brow's ends, moved half way up toward its arch, at {@code out[at..at+3]}
     * and returns the zone radius (px), which reaches past the brow's edges and its arch. Wide on
     * purpose: inside it only pixels clearly darker than the forehead count, so a zone a little
     * off still finds the hairs and never the skin.
     */
    static float browZone(float[] lm, int[] upper, int[] lower, int w, int h, float[] out, int at) {
        int n = upper.length - 1, m = n / 2;
        float ox = (px(lm, upper[0], w) + px(lm, lower[0], w)) * 0.5f;
        float oy = (py(lm, upper[0], h) + py(lm, lower[0], h)) * 0.5f;
        float ix = (px(lm, upper[n], w) + px(lm, lower[n], w)) * 0.5f;
        float iy = (py(lm, upper[n], h) + py(lm, lower[n], h)) * 0.5f;
        float mx = (px(lm, upper[m], w) + px(lm, lower[m], w)) * 0.5f;
        float my = (py(lm, upper[m], h) + py(lm, lower[m], h)) * 0.5f;
        float ax = (mx - (ox + ix) * 0.5f) * 0.5f, ay = (my - (oy + iy) * 0.5f) * 0.5f;
        out[at] = ox + ax;
        out[at + 1] = oy + ay;
        out[at + 2] = ix + ax;
        out[at + 3] = iy + ay;
        float thick = (float) Math.hypot(px(lm, upper[m], w) - px(lm, lower[m], w),
                py(lm, upper[m], h) - py(lm, lower[m], h));
        float len = (float) Math.hypot(ix - ox, iy - oy);
        return Math.max(thick, 0.12f * len) * 1.4f + (float) Math.hypot(ax, ay);
    }

    private static void foreheadAbove(float[] lm, int[] upper, int[] lower, float[] out, int at) {
        int u = upper[upper.length / 2], l = lower[lower.length / 2];
        out[at] = lm[2 * u] + (lm[2 * u] - lm[2 * l]) * 1.2f;
        out[at + 1] = 1f - (lm[2 * u + 1] + (lm[2 * u + 1] - lm[2 * l + 1]) * 1.2f);
    }

    /** Small face, cheekbones, chin length, forehead, nose length, mouth size, eye distance. */
    private void addReshapeOps(BeautyParams p, float[] lm, float faceW, float faceH, float chinX, float chinY,
                               float upX, float upY, float axX, float axY, int w, int h) {
        float pr = precise;
        float small = clamp01(p.faceSmall) * pr;
        if (small > 0f) {
            // Shrink everything inside a big soft circle around the face centre.
            float cx = (px(lm, FaceRegions.FOREHEAD, w) + chinX) * 0.5f;
            float cy = (py(lm, FaceRegions.FOREHEAD, h) + chinY) * 0.5f;
            addOp(cx, cy, faceH * 0.9f, -small * 0.12f, 0f, 0f);
        }
        float cheek = clamp01(p.cheekbone) * pr;
        if (cheek > 0f) {
            addInwardOp(lm, FaceRegions.RIGHT_CHEEK, chinX, chinY, upX, upY, cheek * 0.05f * faceW, 0.3f * faceW, w, h);
            addInwardOp(lm, FaceRegions.LEFT_CHEEK, chinX, chinY, upX, upY, cheek * 0.05f * faceW, 0.3f * faceW, w, h);
        }
        float chinLen = clamp(p.chinLength, -1f, 1f) * pr;
        if (chinLen != 0f) {
            // Longer = move the chin away from the forehead.
            float d = -chinLen * 0.07f * faceH;
            addMoveOp(chinX, chinY, upX * d, upY * d, 0.4f * faceW);
        }
        float fore = clamp(p.forehead, -1f, 1f) * pr;
        if (fore != 0f) {
            float d = fore * 0.07f * faceH;
            addMoveOp(px(lm, FaceRegions.FOREHEAD, w), py(lm, FaceRegions.FOREHEAD, h), upX * d, upY * d, 0.45f * faceW);
        }
        float noseLen = clamp(p.noseLength, -1f, 1f) * pr;
        if (noseLen != 0f) {
            float noseW = dist(lm, FaceRegions.RIGHT_NOSE_WING, FaceRegions.LEFT_NOSE_WING, w, h);
            float d = -noseLen * 0.25f * noseW;
            addMoveOp(px(lm, FaceRegions.NOSE_TIP, w), py(lm, FaceRegions.NOSE_TIP, h), upX * d, upY * d, noseW * 1.2f);
        }
        float mouth = clamp(p.mouthSize, -1f, 1f) * pr;
        if (mouth != 0f) {
            float mx = (px(lm, FaceRegions.UPPER_LIP, w) + px(lm, FaceRegions.LOWER_LIP, w)) * 0.5f;
            float my = (py(lm, FaceRegions.UPPER_LIP, h) + py(lm, FaceRegions.LOWER_LIP, h)) * 0.5f;
            float mouthW = dist(lm, FaceRegions.MOUTH_RIGHT, FaceRegions.MOUTH_LEFT, w, h);
            addOp(mx, my, mouthW * 0.9f, mouth * 0.18f, 0f, 0f);
        }
        float eyeDist = clamp(p.eyeDistance, -1f, 1f) * pr;
        if (eyeDist != 0f) {
            // The eye axis points from the right eye to the left eye; wider = each eye outward.
            float eyeW = dist(lm, FaceRegions.RIGHT_EYE_OUTER, FaceRegions.RIGHT_EYE_INNER, w, h);
            float d = eyeDist * 0.1f * eyeW;
            float rcx = centroidX(lm, FaceRegions.RIGHT_EYE, w), rcy = centroidY(lm, FaceRegions.RIGHT_EYE, h);
            float lcx = centroidX(lm, FaceRegions.LEFT_EYE, w), lcy = centroidY(lm, FaceRegions.LEFT_EYE, h);
            addMoveOp(rcx, rcy, -axX * d, -axY * d, eyeW * 1.1f);
            addMoveOp(lcx, lcy, axX * d, axY * d, eyeW * 1.1f);
        }
        float lift = clamp(p.browLift, -1f, 1f) * pr;
        if (lift != 0f) {
            addBrowLiftOps(lm, FaceRegions.RIGHT_BROW_UPPER, FaceRegions.RIGHT_BROW_LOWER, lift, upX, upY, w, h);
            addBrowLiftOps(lm, FaceRegions.LEFT_BROW_UPPER, FaceRegions.LEFT_BROW_LOWER, lift, upX, upY, w, h);
        }
    }

    /**
     * Raises (lift > 0) or lowers one brow along the face's up axis: two bumps along the brow so
     * the whole brow moves evenly. Their centres sit a little above the brow and their radius is
     * under half the brow width, so the eye below barely moves (under 1 %); only the skin between
     * brow and lid stretches. The move is at most a quarter of the radius, so two overlapping
     * bumps still cannot fold the mesh.
     */
    private void addBrowLiftOps(float[] lm, int[] upper, int[] lower, float lift, float upX, float upY, int w, int h) {
        int n = upper.length;
        float browW = (float) Math.hypot(
                (px(lm, upper[0], w) + px(lm, lower[0], w)) - (px(lm, upper[n - 1], w) + px(lm, lower[n - 1], w)),
                (py(lm, upper[0], h) + py(lm, lower[0], h)) - (py(lm, upper[n - 1], h) + py(lm, lower[n - 1], h))) * 0.5f;
        if (browW < 4f) return;
        float r = 0.45f * browW;
        float d = clamp(lift * 0.11f * browW, -0.25f * r, 0.25f * r);
        for (int k = 0; k < 2; k++) {
            int i = k == 0 ? 1 : n - 2; // a quarter in from each end
            float cx = (px(lm, upper[i], w) + px(lm, lower[i], w)) * 0.5f + upX * 0.1f * browW;
            float cy = (py(lm, upper[i], h) + py(lm, lower[i], h)) * 0.5f + upY * 0.1f * browW;
            addMoveOp(cx, cy, upX * d, upY * d, r);
        }
    }

    /** Iris circles (needs the 478-point model): centre and radius in pixel space. */
    private void addIris(float[] lm, int w, int h) {
        if (lm.length < FaceRegions.IRIS_LANDMARKS * 2 || irisCount >= MAX_FACES * 2) return;
        for (int c : FaceRegions.IRIS_CENTERS) {
            float cx = px(lm, c, w), cy = py(lm, c, h);
            float r = 0f;
            for (int k = 1; k <= 4; k++) r += (float) Math.hypot(px(lm, c + k, w) - cx, py(lm, c + k, h) - cy);
            // Fade the lens out as the eye closes (blinks, laughing) so no colour line is left
            // on the lid. Openness = lid gap / eye width of the eye this iris belongs to.
            float dr = Math.abs(cx - centroidX(lm, FaceRegions.RIGHT_EYE, w));
            float dl = Math.abs(cx - centroidX(lm, FaceRegions.LEFT_EYE, w));
            float open = dr < dl
                    ? dist(lm, FaceRegions.RIGHT_UPPER_LID, FaceRegions.RIGHT_LOWER_LID, w, h)
                    / Math.max(1f, dist(lm, FaceRegions.RIGHT_EYE_OUTER, FaceRegions.RIGHT_EYE_INNER, w, h))
                    : dist(lm, FaceRegions.LEFT_UPPER_LID, FaceRegions.LEFT_LOWER_LID, w, h)
                    / Math.max(1f, dist(lm, FaceRegions.LEFT_EYE_OUTER, FaceRegions.LEFT_EYE_INNER, w, h));
            float openFade = clamp01((open - 0.12f) / 0.1f);
            int i = irisCount * 4;
            iris[i] = cx;
            iris[i + 1] = cy;
            iris[i + 2] = r / 4f;
            iris[i + 3] = precise * openFade;
            irisCount++;
        }
    }

    private static float centroidX(float[] lm, int[] idx, int w) {
        float s = 0f;
        for (int i : idx) s += px(lm, i, w);
        return s / idx.length;
    }

    private static float centroidY(float[] lm, int[] idx, int h) {
        float s = 0f;
        for (int i : idx) s += py(lm, i, h);
        return s / idx.length;
    }

    private void addEyeOp(float[] lm, int[] contour, int outer, int inner, float amount, int w, int h) {
        float cx = 0f, cy = 0f;
        for (int i : contour) {
            cx += px(lm, i, w);
            cy += py(lm, i, h);
        }
        cx /= contour.length;
        cy /= contour.length;
        float eyeW = dist(lm, outer, inner, w, h);
        addOp(cx, cy, eyeW * 1.0f, amount * 0.2f, 0f, 0f);
    }

    /** Moves landmark {@code idx} toward the face's vertical midline (and slightly up). */
    private void addInwardOp(float[] lm, int idx, float ax, float ay, float upX, float upY,
                             float amount, float radius, int w, int h) {
        float x = px(lm, idx, w), y = py(lm, idx, h);
        float t = (x - ax) * upX + (y - ay) * upY;
        float dx = ax + upX * t - x;
        float dy = ay + upY * t - y;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-3f) return;
        dx = dx / len + upX * 0.2f;
        dy = dy / len + upY * 0.2f;
        addMoveOp(x, y, dx * amount, dy * amount, radius);
    }

    private void addMoveOp(float x, float y, float dx, float dy, float radius) {
        // Keep the displacement well inside the bump so the mesh can never fold over.
        float len = (float) Math.hypot(dx, dy);
        float max = radius * 0.4f;
        if (len > max) {
            dx *= max / len;
            dy *= max / len;
        }
        if (len > 0.05f) addOp(x, y, radius, 0f, dx, dy);
    }

    private void addOp(float x, float y, float radius, float scale, float dx, float dy) {
        if (opCount >= MAX_OPS || radius < 1f) return;
        int i = opCount * 4;
        opA[i] = x;
        opA[i + 1] = y;
        opA[i + 2] = 1f / (radius * radius);
        opA[i + 3] = scale;
        opB[i] = dx;
        opB[i + 1] = dy;
        opB[i + 2] = 0f;
        opB[i + 3] = 0f;
        opCount++;
    }

    /** Builds the feathered region polygons for one face (mask space = upright uv). */
    private void buildMasks(float[] lm, float upX, float upY, int w, int h) {
        float pr = precise;

        // Skin: the face oval, with the forehead pushed up toward the hairline (the mesh stops
        // mid-forehead; without this smoothing/whitening ends in a visible line).
        int n = gather(lm, FaceRegions.FACE_OVAL, pts);
        float cx = 0f, cy = 0f;
        for (int i = 0; i < n; i++) {
            cx += pts[2 * i];
            cy += pts[2 * i + 1];
        }
        cx /= n;
        cy /= n;
        for (int i = 0; i < n; i++) {
            float dx = pts[2 * i] - cx, dy = pts[2 * i + 1] - cy;
            float len = (float) Math.hypot(dx, dy);
            if (len < 1e-6f) continue;
            // up vector is in pixel space; in uv space only its direction matters here.
            float up = (dx * upX + dy * upY) / len;
            if (up > 0f) {
                float s = 1f + 0.22f * up;
                pts[2 * i] = cx + dx * s;
                pts[2 * i + 1] = cy + dy * s;
            }
        }
        beginCmd(MODE_ADD, presence, 0f, 0f, 0f);
        emitPolygon(pts, n, 0.97f, 0.1f);
        endCmd();

        // Holes in skin: eyes (tight, so no unwhitened ring shows around them) and lips. Not the
        // brows: a landmark band there showed as an unsmoothed, unwhitened patch above the eyes.
        // The composite keeps only the brow hairs themselves, by pixel (see browZone). With
        // untrusted landmarks the holes would sit off the features as unsmoothed patches, so they
        // fade with trust.
        beginCmd(MODE_CUT, trust, 0f, 0f, 0f);
        emitPolygon(pts, gather(lm, FaceRegions.RIGHT_EYE, pts), 1.1f, 0.15f);
        emitPolygon(pts, gather(lm, FaceRegions.LEFT_EYE, pts), 1.1f, 0.15f);
        emitPolygon(pts, gather(lm, FaceRegions.LIPS_OUTER, pts), 1.08f, 0.12f);
        endCmd();

        // Lips (G) = where lip colour may go: a soft prior, 0.5 on the landmark contour and fading
        // over LIP_FEATHER of the mouth width each way, minus the open mouth. The composite pass
        // decides from the pixels themselves which of it is lip, so the colour follows the real
        // lip edge even when the landmarks are a few pixels off or a frame late.
        float mouthW = dist(lm, FaceRegions.MOUTH_RIGHT, FaceRegions.MOUTH_LEFT, w, h);
        beginCmd(MODE_ADD, 0f, pr, 0f, 0f);
        emitPolygonPx(pts, gather(lm, FaceRegions.LIPS_OUTER, pts), 0f, LIP_FEATHER * mouthW, w, h);
        endCmd();
        beginCmd(MODE_CUT, 0f, 1f, 0f, 0f);
        emitPolygon(pts, gather(lm, FaceRegions.LIPS_INNER, pts), 1.0f, 0.12f);
        endCmd();

        // Eyes (B): brightening, plus the tone fill for the skin hole cut above.
        beginCmd(MODE_ADD, 0f, 0f, pr, 0f);
        emitPolygon(pts, gather(lm, FaceRegions.RIGHT_EYE, pts), 1.15f, 0.25f);
        emitPolygon(pts, gather(lm, FaceRegions.LEFT_EYE, pts), 1.15f, 0.25f);
        endCmd();
        beginCmd(MODE_ADD, 0f, 0f, 0f, pr);
        emitPolygon(pts, gather(lm, FaceRegions.LIPS_INNER, pts), 0.95f, 0.15f);
        endCmd();
    }

    private int gather(float[] lm, int[] idx, float[] out) {
        for (int i = 0; i < idx.length; i++) {
            out[2 * i] = lm[2 * idx[i]];
            out[2 * i + 1] = 1f - lm[2 * idx[i] + 1];
        }
        return idx.length;
    }

    private void beginCmd(int mode, float r, float g, float b, float a) {
        if (cmdTotal >= MAX_CMDS) return;
        cmdStart[cmdTotal] = maskFloats / 3;
        cmdMode[cmdTotal] = mode;
        int c = cmdTotal * 4;
        cmdColor[c] = r;
        cmdColor[c + 1] = g;
        cmdColor[c + 2] = b;
        cmdColor[c + 3] = a;
    }

    private void endCmd() {
        if (cmdTotal >= MAX_CMDS) return;
        cmdCount[cmdTotal] = maskFloats / 3 - cmdStart[cmdTotal];
        if (cmdCount[cmdTotal] > 0) cmdTotal++;
    }

    /**
     * Fan from the centroid (value 1) to an inner ring, then a feather band fading to 0. Works
     * for the star-shaped contours used here (oval, eyes, lips).
     */
    private void emitPolygon(float[] p, int n, float scale, float feather) {
        if (n < 3) return;
        float cx = 0f, cy = 0f;
        for (int i = 0; i < n; i++) {
            cx += p[2 * i];
            cy += p[2 * i + 1];
        }
        cx /= n;
        cy /= n;
        float si = Math.max(0f, scale - feather);
        float so = scale + feather;
        ensureMaskCapacity(n * 9 * 3);
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ax = p[2 * i] - cx, ay = p[2 * i + 1] - cy;
            float bx = p[2 * j] - cx, by = p[2 * j + 1] - cy;
            float aix = cx + ax * si, aiy = cy + ay * si, aox = cx + ax * so, aoy = cy + ay * so;
            float bix = cx + bx * si, biy = cy + by * si, box = cx + bx * so, boy = cy + by * so;
            vert(cx, cy, 1f);
            vert(aix, aiy, 1f);
            vert(bix, biy, 1f);
            vert(aix, aiy, 1f);
            vert(aox, aoy, 0f);
            vert(bix, biy, 1f);
            vert(bix, biy, 1f);
            vert(aox, aoy, 0f);
            vert(box, boy, 0f);
        }
    }

    /**
     * Like {@link #emitPolygon}, with the grow and the feather in pixels instead of a fraction of
     * the radius, so a thin shape (closed lips) gets the same soft margin as a round one. Value 1
     * up to {@code grow - feather} from the contour, 0.5 at {@code grow}, 0 at {@code grow +
     * feather} (radially from the centroid; the inner ring never goes past 40 % of the radius).
     */
    private void emitPolygonPx(float[] p, int n, float grow, float feather, int w, int h) {
        if (n < 3) return;
        float cx = 0f, cy = 0f;
        for (int i = 0; i < n; i++) {
            cx += p[2 * i];
            cy += p[2 * i + 1];
        }
        cx /= n;
        cy /= n;
        ensureMaskCapacity(n * 9 * 3);
        float[] in = scratchIn, out = scratchOut;
        for (int i = 0; i < n; i++) {
            float dx = (p[2 * i] - cx) * w, dy = (p[2 * i + 1] - cy) * h;
            float r = (float) Math.hypot(dx, dy);
            float si = r > 1e-3f ? Math.max(0.4f, (r + grow - feather) / r) : 0f;
            float so = r > 1e-3f ? (r + grow + feather) / r : 0f;
            in[2 * i] = cx + (p[2 * i] - cx) * si;
            in[2 * i + 1] = cy + (p[2 * i + 1] - cy) * si;
            out[2 * i] = cx + (p[2 * i] - cx) * so;
            out[2 * i + 1] = cy + (p[2 * i + 1] - cy) * so;
        }
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            vert(cx, cy, 1f);
            vert(in[2 * i], in[2 * i + 1], 1f);
            vert(in[2 * j], in[2 * j + 1], 1f);
            vert(in[2 * i], in[2 * i + 1], 1f);
            vert(out[2 * i], out[2 * i + 1], 0f);
            vert(in[2 * j], in[2 * j + 1], 1f);
            vert(in[2 * j], in[2 * j + 1], 1f);
            vert(out[2 * i], out[2 * i + 1], 0f);
            vert(out[2 * j], out[2 * j + 1], 0f);
        }
    }

    private void vert(float x, float y, float val) {
        maskVerts[maskFloats++] = x;
        maskVerts[maskFloats++] = y;
        maskVerts[maskFloats++] = val;
    }

    private void ensureMaskCapacity(int extra) {
        if (maskFloats + extra <= maskVerts.length) return;
        float[] bigger = new float[Math.max(maskVerts.length * 2, maskFloats + extra)];
        System.arraycopy(maskVerts, 0, bigger, 0, maskFloats);
        maskVerts = bigger;
    }

    // ---------------------------------------------------------------- passes

    private void drawMask() {
        mask.bind();
        GLES20.glClearColor(0f, 0f, 0f, 0f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (cmdTotal == 0) return;

        if (maskBuffer == null || maskBuffer.capacity() < maskFloats) {
            maskBuffer = GlUtil.floatBuffer(maskVerts.length);
        }
        maskBuffer.clear();
        maskBuffer.put(maskVerts, 0, maskFloats).position(0);

        maskProg.use();
        GLES20.glEnable(GLES20.GL_BLEND);
        maskBuffer.position(0);
        GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, 12, maskBuffer);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
        maskBuffer.position(2);
        GLES20.glVertexAttribPointer(GlUtil.ATTR_VAL, 1, GLES20.GL_FLOAT, false, 12, maskBuffer);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_VAL);
        int colorLoc = maskProg.loc("uColor");
        for (int i = 0; i < cmdTotal; i++) {
            if (cmdMode[i] == MODE_ADD) {
                // Union: dst = src + dst * (1 - src)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_COLOR);
            } else {
                // Cut: dst = dst * (1 - src)
                GLES20.glBlendFunc(GLES20.GL_ZERO, GLES20.GL_ONE_MINUS_SRC_COLOR);
            }
            int c = i * 4;
            GLES20.glUniform4f(colorLoc, cmdColor[c], cmdColor[c + 1], cmdColor[c + 2], cmdColor[c + 3]);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, cmdStart[i], cmdCount[i]);
        }
        GLES20.glDisableVertexAttribArray(GlUtil.ATTR_VAL);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    /** Low-res Gaussian mean of the frame and (optionally) its local deviation. */
    private void drawStatistics(int texture, int target, int v, float[] m, float spread, boolean withDev) {
        float sx = spread / tmp.width;
        float sy = spread / tmp.height;
        // Step vectors mapped into input-texture space (handles camera rotation).
        float hx = m[0] * sx, hy = m[1] * sx;

        // Mean, horizontal (reads the full-res input directly: downsample + blur in one pass).
        tmp.bind();
        GlProgram prog = program(blurInProg, v, Shaders.QUAD_VS, Shaders.BLUR_INPUT_FS);
        prog.use();
        prog.setMat4("uTexMatrix", m);
        prog.set1f("uFlipY", 1f);
        prog.set2f("uStepIn", hx, hy);
        bindTexture(0, target, texture);
        prog.set1i("uInput", 0);
        drawQuad();

        // Mean, vertical.
        mean.bind();
        blur(tmp.texture, 0f, sy);

        if (!withDev) return;
        // Deviation, horizontal.
        tmp.bind();
        prog = program(devProg, v, Shaders.QUAD_VS, Shaders.DEV_FS);
        prog.use();
        prog.setMat4("uTexMatrix", m);
        prog.set1f("uFlipY", 1f);
        prog.set2f("uStepIn", hx, hy);
        prog.set2f("uStep", sx, 0f);
        bindTexture(0, target, texture);
        prog.set1i("uInput", 0);
        bindTexture(1, GLES20.GL_TEXTURE_2D, mean.texture);
        prog.set1i("uMean", 1);
        drawQuad();

        // Deviation, vertical.
        dev.bind();
        blur(tmp.texture, 0f, sy);
    }

    /** Whether this GPU has the texture unit the frame memory uses (every GLES2 one; GL thread). */
    private boolean lipMemSupported() {
        if (lipMemUnits < 0) {
            int[] n = new int[2];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_IMAGE_UNITS, n, 0);
            GLES20.glGetIntegerv(GLES20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS, n, 1);
            lipMemUnits = Math.min(n[0], n[1]);
        }
        return lipMemUnits > LIP_MEM_UNIT;
    }

    /**
     * One step of the frame memory (after the statistics pass, which it reads): the lip memory
     * while lipstick is on and a face is there, the light memory while the warm-light correction
     * is on (without a face it follows the scene and keeps the skin's last warmth, so a briefly
     * lost face does not switch the correction off and on). A frame without lipstick or a face
     * makes the lip memory start over, so it never carries one person's lips to the next face.
     */
    private void updateFrameMemory(BeautyParams p, long now) {
        frameMemReady = false;
        if (!lipMemSupported()) return;
        boolean lips = clamp01(p.lipstick) > 0f;
        boolean cast = skinLook(p, look)[LOOK_CAST] > 0f;
        float dt = lastMemNs == 0 ? 0f : Math.min(1f, (now - lastMemNs) / 1e9f);
        lastMemNs = now;
        boolean face = presence > 0f && bodyCount > 0;
        if (!face) lipMemStale = true;
        if (!cast) lightStale = true;
        if (!(lips && face) && !cast) return;
        if (!lips) lipMemStale = true;
        for (int i = 0; i < MAX_FACES; i++) {
            lipMemState[4 * i] = i < bodyCount ? precise : 0f;
            lipMemState[4 * i + 1] = !lips || !face || lipMemStale || i >= bodyCount ? 1f : 0f;
        }
        Fbo src = lipMem[lipMemCur], dst = lipMem[lipMemCur ^ 1];
        src.ensure(MEM_WIDTH, 1);
        dst.ensure(MEM_WIDTH, 1);
        dst.bind();
        lipMemProg.use();
        lipMemProg.setMat4("uTexMatrix", identity);
        lipMemProg.set1f("uFlipY", 1f);
        bindTexture(0, GLES20.GL_TEXTURE_2D, src.texture);
        lipMemProg.set1i("uPrev", 0);
        bindTexture(1, GLES20.GL_TEXTURE_2D, mean.texture);
        lipMemProg.set1i("uMean", 1);
        lipMemProg.set4fv("uMkFace[0]", mkFace, MAX_FACES);
        lipMemProg.set4fv("uMkLip[0]", mkLip, MAX_FACES);
        lipMemProg.set4fv("uMkSkin[0]", mkSkin, MAX_FACES);
        lipMemProg.set4fv("uState[0]", lipMemState, MAX_FACES);
        lipMemProg.set4fv("uRef[0]", faceRef, 3);
        lipMemProg.set4f("uLight", lightRate(dt, Shaders.LIGHT_TAU_S), lightStale ? 1f : 0f, face ? 1f : 0f,
                lightRate(dt, Shaders.SKIN_TAU_S));
        lipMemProg.set1f("uForget", dt / Shaders.NATURAL_FORGET_S);
        drawQuad();
        lipMemCur ^= 1;
        lipMemStale = !(lips && face);
        lightStale = !cast;
        frameMemReady = true;
    }

    /** Share of the way the light memory moves toward this frame's light in {@code dtSeconds}. */
    static float lightRate(float dtSeconds, float tauSeconds) {
        return 1f - (float) Math.exp(-Math.max(0f, dtSeconds) / tauSeconds);
    }

    private void blur(int texture, float sx, float sy) {
        blurProg.use();
        blurProg.setMat4("uTexMatrix", identity);
        blurProg.set1f("uFlipY", 1f);
        blurProg.set2f("uStep", sx, sy);
        bindTexture(0, GLES20.GL_TEXTURE_2D, texture);
        blurProg.set1i("uTex", 0);
        drawQuad();
    }

    /** Output placement: centre-crop or letterbox, mirror, flip, output rotation. */
    private void setPlacement(GlProgram prog, int inW, int inH, Target out) {
        placement(inW, inH, out.width, out.height, out.scaleType, out.mirror, out.flipY, out.rotation,
                placementScratch);
        float[] p = placementScratch;
        prog.set4f("uPosXform", p[0], p[1], p[2], p[3]);
        prog.set4f("uPosRot", p[4], p[5], p[6], p[7]);
    }

    private final float[] placementScratch = new float[8];

    /**
     * Pure placement math (unit-tested): writes {@code uPosXform} (scale x/y, offset x/y) into
     * {@code dst[0..3]} and the column-major 2x2 {@code uPosRot} into {@code dst[4..7]}.
     *
     * <p>Aspect fitting is done in the upright frame: for 90/270 the target is {@code outW x outH}
     * in buffer orientation, i.e. {@code outH x outW} once the consumer rotates it. The rotation
     * maps an upright clip-space point p to R(rotation) * p, the same transform WebRTC applies from
     * upright texture coordinates to buffer coordinates (VideoFrameDrawer / Matrix#preRotate), so
     * a consumer that rotates the buffer by {@code rotation} clockwise sees the image upright.
     */
    static void placement(int inW, int inH, int outW, int outH, ScaleType scaleType, boolean mirror,
                          boolean flipY, int rotation, float[] dst) {
        int rot = ((rotation % 360) + 360) % 360;
        boolean swap = rot == 90 || rot == 270;
        float inAspect = inW / (float) inH;
        float outAspect = swap ? outH / (float) outW : outW / (float) outH;
        float scaleX = 1f, scaleY = 1f;
        if ((inAspect > outAspect) == (scaleType == ScaleType.FILL)) {
            scaleX = inAspect / outAspect;
        } else {
            scaleY = outAspect / inAspect;
        }
        if (mirror) scaleX = -scaleX;
        if (flipY) scaleY = -scaleY;
        dst[0] = scaleX;
        dst[1] = scaleY;
        dst[2] = 0f;
        dst[3] = 0f;
        // Exact values for multiples of 90 (no float noise from Math.cos/sin).
        float c, s;
        switch (rot) {
            case 90: c = 0f; s = 1f; break;
            case 180: c = -1f; s = 0f; break;
            case 270: c = 0f; s = -1f; break;
            default: c = 1f; s = 0f; break;
        }
        // mat2(col0, col1) with col0 = (c, s), col1 = (-s, c)  =>  [c -s; s c].
        dst[4] = c;
        dst[5] = s;
        dst[6] = -s;
        dst[7] = c;
    }

    /** Draws an already-finished upright frame (2D texture) into {@code out}. */
    void present(int texture, int w, int h, Target out) {
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, out.framebuffer);
        GLES20.glViewport(0, 0, out.width, out.height);
        if (out.scaleType == ScaleType.FIT) {
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        }
        presentProg.use();
        setPlacement(presentProg, w, h, out);
        bindTexture(0, GLES20.GL_TEXTURE_2D, texture);
        presentProg.set1i("uTex", 0);
        drawQuad();
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    /**
     * The composite pass, then the {@link BeautyParams#sticker sticker} on top in the same target;
     * a grid sticker instead repeats the composite once per tile (each tile pays only for its own
     * pixels, so a 3x3 grid costs about the same as one full frame).
     */
    private void drawOutput(int texture, int target, int v, float[] m, int inW, int inH,
                            BeautyParams p, Target out, long now) {
        Stickers.Sticker st = Stickers.find(p.sticker);
        StickerSpec spec = st != null ? st.spec() : null;
        boolean low = config.tier == BeautyConfig.Tier.LOW;
        boolean art = stickers.prepare(st, low, asyncLut);
        if (spec == null || !spec.isGrid()) {
            drawComposite(texture, target, v, m, inW, inH, p, out);
            if (art) {
                // Stills (no live source) pre-run the particles so the one frame shows them.
                stickers.draw(spec, faces, precise, opA, opB, opCount, inW, inH, out, 0, 0, now, low, !asyncLut);
            }
            if (debugLandmarks && presence > 0f) overlay.draw(faces, inW, inH, out, 0, 0);
            return;
        }
        if (tileRects.length < 4 * spec.gridCols * spec.gridRows) tileRects = new int[4 * spec.gridCols * spec.gridRows];
        int n = StickerMath.gridRects(spec.gridCols, spec.gridRows, out.width, out.height, out.rotation, tileRects);
        tile.framebuffer = out.framebuffer;
        tile.flipY = out.flipY;
        tile.scaleType = out.scaleType;
        tile.rotation = out.rotation;
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
        for (int i = 0; i < n; i++) {
            vpX = tileRects[4 * i];
            vpY = tileRects[4 * i + 1];
            tile.width = tileRects[4 * i + 2];
            tile.height = tileRects[4 * i + 3];
            tile.mirror = out.mirror ^ (spec.gridMirror && i % 2 == 1);
            GLES20.glScissor(vpX, vpY, tile.width, tile.height);
            drawComposite(texture, target, v, m, inW, inH, p, tile);
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        vpX = vpY = 0;
        if (debugLandmarks && presence > 0f) overlay.draw(faces, inW, inH, out, 0, 0);
    }

    private void drawComposite(int texture, int target, int v, float[] m, int inW, int inH,
                               BeautyParams p, Target out) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, out.framebuffer);
        GLES20.glViewport(vpX, vpY, out.width, out.height);
        if (out.scaleType == ScaleType.FIT) {
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        }

        if (vertexTextures < 0) {
            int[] n = new int[1];
            GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS, n, 0);
            vertexTextures = n[0] > 0 ? 1 : 0;
        }
        GlProgram prog = program(compProg, v,
                vertexTextures == 0 ? "#define NO_VTF\n" + Shaders.COMPOSITE_VS
                        : lipMemSupported() ? "#define LIP_MEM\n" + Shaders.COMPOSITE_VS : Shaders.COMPOSITE_VS,
                lipMemSupported()
                        ? "#define LIP_MEM\n#define LIP_MEM_RANGE " + Shaders.LIP_MEM_RANGE + "\n" + Shaders.COMPOSITE_FS
                        : Shaders.COMPOSITE_FS);
        prog.use();

        setPlacement(prog, inW, inH, out);
        prog.set2f("uWarpSize", inW, inH);
        prog.set1i("uOpCount", opCount);
        prog.set4fv("uOpA[0]", opA, opCount);
        prog.set4fv("uOpB[0]", opB, opCount);

        bindTexture(0, target, texture);
        prog.set1i("uInput", 0);
        bindTexture(1, GLES20.GL_TEXTURE_2D, mean.texture);
        prog.set1i("uMean", 1);
        bindTexture(2, GLES20.GL_TEXTURE_2D, dev.texture);
        prog.set1i("uDev", 2);
        bindTexture(3, GLES20.GL_TEXTURE_2D, mask.texture);
        prog.set1i("uMask", 3);

        prog.setMat4("uTexMatrix", m);
        prog.set2f("uInStepX", m[0] / inW, m[1] / inW);
        prog.set2f("uInStepY", m[4] / inH, m[5] / inH);
        prog.set2f("uSize", inW, inH);

        float[] lk = skinLook(p, look);
        prog.set1f("uSmoothMix", lk[LOOK_SMOOTH_MIX]);
        prog.set1f("uEps", lk[LOOK_EPS]);
        prog.set1f("uGrain", lk[LOOK_GRAIN]);
        // Wider base taps: 1.5 blur spreads out on the low-res mean (its texel = 1 / mean size).
        prog.set4f("uWide", 1.5f * statSpread / mean.width, 1.5f * statSpread / mean.height,
                lk[LOOK_WIDE], lk[LOOK_CHROMA]);
        prog.set4fv("uRef[0]", faceRef, 3);
        // The warm-light correction needs the light memory (settled warmth): without it, off.
        prog.set4f("uLow", lk[LOOK_LOW_LIFT], lipMemSupported() ? lk[LOOK_CAST] : 0f, 0f, 0f);
        prog.set1f("uSharpen", clamp01(p.sharpen));
        prog.set1f("uFaceClarity", lk[LOOK_CLARITY]);
        prog.set1f("uWhiteLift", lk[LOOK_LIFT]);
        prog.set1f("uWhitePink", lk[LOOK_PINK]);
        prog.set1f("uWhiteAll", clamp01(p.whiteningOverall));
        prog.set1f("uGlow", lk[LOOK_GLOW]);
        prog.set1f("uRosy", clamp01(p.rosy));
        prog.set1f("uTan", clamp01(p.tan));
        prog.set4f("uImage", clamp11(p.brightness), clamp11(p.contrast), clamp11(p.saturation),
                clamp11(p.warmth));
        int lc = p.lipColor;
        prog.set4f("uLip", Color.red(lc) / 255f, Color.green(lc) / 255f, Color.blue(lc) / 255f,
                clamp01(p.lipstick));
        prog.set1f("uGloss", clamp01(p.lipGloss));
        prog.set1f("uTeeth", clamp01(p.teethWhiten));
        prog.set1f("uEyeBright", clamp01(p.eyeBrighten));
        prog.set1f("uBodySkin", clamp01(p.bodySkin));
        prog.set1i("uBodyCount", bodyCount);
        prog.set4fv("uBodyA[0]", bodyA, bodyCount);
        prog.set4fv("uBodyB[0]", bodyB, bodyCount);
        prog.set4fv("uBindi[0]", bindi, bodyCount);
        prog.set4fv("uBrow[0]", brow, bodyCount * 2);
        prog.set4fv("uBrowK[0]", browK, bodyCount * 2);
        prog.set4fv("uMkFace[0]", mkFace, bodyCount);
        prog.set4fv("uMkLip[0]", mkLip, bodyCount);
        prog.set4fv("uMkSkin[0]", mkSkin, bodyCount);
        if (lipMemSupported()) {
            bindTexture(LIP_MEM_UNIT, GLES20.GL_TEXTURE_2D, frameMemReady ? lipMem[lipMemCur].texture : 0);
            prog.set1i("uLipMem", LIP_MEM_UNIT);
        }
        float blemish = clamp01(p.blemish);
        prog.set1f("uBlemish", maxFaceWidthPx > 0f ? blemish : 0f);
        // Spot-size ring: ~1 % of the face width, growing with strength so bigger spots go too.
        prog.set1f("uBlemishR", Math.max(2f, maxFaceWidthPx * (0.010f + 0.012f * blemish)));

        bindTexture(4, GLES20.GL_TEXTURE_2D, makeupDrawn ? makeup.texture : 0);
        prog.set1i("uMakeup", 4);
        setColor(prog, "uBlush", p.blushColor, makeupDrawn ? clamp01(p.blush) : 0f);
        setColor(prog, "uShadow", p.eyeshadowColor, makeupDrawn ? clamp01(p.eyeshadow) : 0f);
        setColor(prog, "uLiner", p.eyelinerColor, makeupDrawn ? clamp01(p.eyeliner) : 0f);
        setColor(prog, "uLash", p.eyelashColor, makeupDrawn ? clamp01(p.eyelashes) : 0f);
        bindTexture(6, GLES20.GL_TEXTURE_2D, regionsDrawn ? regions.texture : 0);
        prog.set1i("uRegions", 6);
        if (regionsDrawn) {
            prog.set4f("uRetouch", clamp01(p.darkCircles), clamp01(p.smileLines), clamp01(p.highlight),
                    clamp01(p.eyeBrighten));
        } else {
            prog.set4f("uRetouch", 0f, 0f, 0f, 0f);
        }
        setColor(prog, "uSkinTint", p.skinTint, clamp01(p.skinTintAmount));
        setColor(prog, "uLens", p.lensColor, regionsDrawn ? clamp01(p.lens) : 0f);
        prog.set1i("uIrisCount", irisCount);
        prog.set4fv("uIris[0]", iris, irisCount);
        bindTexture(5, GLES20.GL_TEXTURE_2D, lutTex);
        prog.set1i("uLut", 5);
        prog.set4f("uLutP", lutP[0], lutP[1], lutP[2], lutP[3]);
        prog.set1f("uGrade", lutShown ? clamp01(p.gradeStrength) : 0f);

        if (opCount > 0) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, gridVbo);
            GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, 0, 0);
            GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, gridIbo);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, gridIndexCount, GLES20.GL_UNSIGNED_SHORT, 0);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        } else {
            drawQuad();
        }
        for (int i = 7; i >= 1; i--) bindTexture(i, GLES20.GL_TEXTURE_2D, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    }

    static final int LOOK_SMOOTH_MIX = 0;
    static final int LOOK_EPS = 1;
    static final int LOOK_GRAIN = 2;
    static final int LOOK_WIDE = 3;
    static final int LOOK_CLARITY = 4;
    static final int LOOK_LIFT = 5;
    static final int LOOK_PINK = 6;
    static final int LOOK_GLOW = 7;
    static final int LOOK_CHROMA = 8;
    static final int LOOK_LOW_LIFT = 9;
    static final int LOOK_CAST = 10;
    static final int LOOK_SIZE = 11;

    /**
     * Skin look uniforms from the params (pure; unit-tested). Smoothing: blend toward the guided
     * filter (full from about 0.55 up), its edge threshold, the fine texture put back, the wider
     * base, and the clarity the features (eyes, brows, lips, hair) get so a smoother skin keeps a
     * crisp face. Whitening: the mid-tone lift, the pull toward pink-white, the highlight glow.
     */
    static float[] skinLook(BeautyParams p, float[] out) {
        float smooth = clamp01(p.smoothing);
        float white = clamp01(p.whitening);
        out[LOOK_SMOOTH_MIX] = Math.min(1f, smooth * 1.8f);
        out[LOOK_EPS] = 0.0005f + 0.012f * smooth * smooth;
        out[LOOK_GRAIN] = 0.45f - 0.25f * smooth;
        out[LOOK_WIDE] = Math.min(1f, smooth * 1.5f);
        out[LOOK_CLARITY] = 0.5f * smooth;
        out[LOOK_LIFT] = 0.7f * white;
        out[LOOK_PINK] = Math.min(0.5f, 1.6f * white);
        out[LOOK_GLOW] = 0.5f * white;
        // Share of the skin's chroma taken from the smooth base (the shader adds more in a dim room).
        out[LOOK_CHROMA] = 0.5f * smooth;
        // Dim-room face lift rides on whitening, full from 25 % of it.
        out[LOOK_LOW_LIFT] = Math.min(1f, white * 4f);
        // Warm-light white balance: on with the beauty look (whitening or smoothing).
        out[LOOK_CAST] = Math.min(1f, Math.max(white, smooth) * 4f);
        return out;
    }

    private static void setColor(GlProgram prog, String name, int color, float amount) {
        prog.set4f(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, amount);
    }

    /**
     * Draws the canonical face mesh, textured with the UV-space makeup regions
     * ({@link MakeupTexture}), into the makeup map (input space, like the region masks, so it
     * follows the warp). Back-facing triangles are culled so the far cheek never shows through
     * the nose when the head turns. The regions are soft (the pixels decide the detail), so half
     * resolution is enough on every tier.
     */
    private boolean drawMakeup(BeautyParams p, int inW, int inH) {
        if (!p.hasMakeup() || precise <= 0f || faces.length == 0) return false;
        if (makeupTex == 0) makeupTex = GlUtil.createMipmappedTexture(MakeupTexture.create(), MakeupTexture.SIZE);
        return drawMeshMap(makeupTex, makeup, Math.max(16, inW / 2), Math.max(16, inH / 2));
    }

    /** Retouch regions (under-eye, eye openings, highlight, folds) on the tracked mesh. */
    private boolean drawRegions(BeautyParams p, int inW, int inH) {
        if (!p.hasRegions() || precise <= 0f || faces.length == 0) return false;
        if (regionTex == 0) regionTex = GlUtil.createMipmappedTexture(RegionTexture.create(), RegionTexture.SIZE);
        // Eye openings clip the lenses: keep them sharp except on low-tier devices.
        int div = config.tier == BeautyConfig.Tier.LOW ? 2 : 1;
        return drawMeshMap(regionTex, regions, Math.max(16, inW / div), Math.max(16, inH / div));
    }

    private boolean drawMeshMap(int texture, Fbo fbo, int w, int h) {
        if (meshIbo == 0) {
            int[] ids = new int[1];
            GLES20.glGenBuffers(1, ids, 0);
            meshIbo = ids[0];
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, meshIbo);
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, FaceMesh.TRIANGLES.length * 2,
                    GlUtil.shortBuffer(FaceMesh.TRIANGLES), GLES20.GL_STATIC_DRAW);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
            meshVerts = GlUtil.floatBuffer(FaceMesh.VERTEX_COUNT * 4);
        }
        fbo.ensure(w, h);
        fbo.bind();
        GLES20.glClearColor(0f, 0f, 0f, 0f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        makeupProg.use();
        bindTexture(0, GLES20.GL_TEXTURE_2D, texture);
        makeupProg.set1i("uTex", 0);
        makeupProg.set1f("uFade", precise);
        GLES20.glEnable(GLES20.GL_CULL_FACE);
        GLES20.glCullFace(GLES20.GL_BACK);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, meshIbo);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_VAL);
        boolean drawn = false;
        for (float[] lm : faces) {
            if (lm == null || lm.length < FaceMesh.VERTEX_COUNT * 2) continue;
            meshVerts.clear();
            for (int i = 0; i < FaceMesh.VERTEX_COUNT; i++) {
                meshVerts.put(lm[2 * i]).put(1f - lm[2 * i + 1])
                        .put(FaceMesh.UV[2 * i]).put(FaceMesh.UV[2 * i + 1]);
            }
            // Mesh triangles all wind clockwise-negative in UV space; whether the screen keeps or
            // flips that depends on the image (mirrored or not), so compare one big triangle.
            float screen = area(lm[2 * FaceRegions.FOREHEAD], 1f - lm[2 * FaceRegions.FOREHEAD + 1],
                    lm[2 * FaceRegions.RIGHT_CHEEK], 1f - lm[2 * FaceRegions.RIGHT_CHEEK + 1],
                    lm[2 * FaceRegions.LEFT_CHEEK], 1f - lm[2 * FaceRegions.LEFT_CHEEK + 1]);
            float uv = area(FaceMesh.UV[2 * FaceRegions.FOREHEAD], FaceMesh.UV[2 * FaceRegions.FOREHEAD + 1],
                    FaceMesh.UV[2 * FaceRegions.RIGHT_CHEEK], FaceMesh.UV[2 * FaceRegions.RIGHT_CHEEK + 1],
                    FaceMesh.UV[2 * FaceRegions.LEFT_CHEEK], FaceMesh.UV[2 * FaceRegions.LEFT_CHEEK + 1]);
            boolean frontIsCcw = (screen * uv) < 0f; // UV triangles are negative
            GLES20.glFrontFace(frontIsCcw ? GLES20.GL_CCW : GLES20.GL_CW);
            meshVerts.position(0);
            GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, 16, meshVerts);
            meshVerts.position(2);
            GLES20.glVertexAttribPointer(GlUtil.ATTR_VAL, 2, GLES20.GL_FLOAT, false, 16, meshVerts);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, FaceMesh.TRIANGLES.length, GLES20.GL_UNSIGNED_SHORT, 0);
            drawn = true;
        }
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES20.glDisableVertexAttribArray(GlUtil.ATTR_VAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glFrontFace(GLES20.GL_CCW);
        return drawn;
    }

    private static float area(float ax, float ay, float bx, float by, float cx, float cy) {
        return (bx - ax) * (cy - ay) - (cx - ax) * (by - ay);
    }

    /**
     * Keeps the colour look in sync with the params: a custom LUT bitmap, or a baked
     * {@link ColorGrade}. The params object is immutable (copied in setParams), so the key is only
     * recomputed when it changes. With {@link #asyncLut} a new grade is baked on a worker thread
     * while the previous look stays on screen, so dragging a slider never stalls rendering.
     */
    private void updateLut(BeautyParams p) {
        if (p != lutParams) {
            lutParams = p;
            lutWanted = p.lut != null ? p.lut : (p.grade != null ? p.grade.key() : null);
            lutBakeTarget = lutWanted;
        }
        Object key = lutWanted;
        if (key == null) {
            lutShown = false;
            lutRequested = null;
            return;
        }
        if (key.equals(lutKey)) {
            lutShown = true;
            return;
        }
        if (p.lut != null || !asyncLut) {
            android.graphics.Bitmap bmp = p.lut != null ? p.lut : p.grade.bake();
            uploadLut(bmp, key);
            if (bmp != p.lut) bmp.recycle();
            return;
        }
        Object[] baked = lutBaked.getAndSet(null);
        if (baked != null) {
            android.graphics.Bitmap bmp = (android.graphics.Bitmap) baked[1];
            if (key.equals(baked[0])) {
                uploadLut(bmp, key);
                bmp.recycle();
                return;
            }
            bmp.recycle();
        }
        if (!key.equals(lutRequested)) {
            lutRequested = key;
            ColorGrade grade = p.grade;
            LUT_BAKER.execute(() -> {
                if (!key.equals(lutBakeTarget)) return; // superseded while queued
                Object[] prev = lutBaked.getAndSet(new Object[]{key, grade.bake()});
                if (prev != null) ((android.graphics.Bitmap) prev[1]).recycle();
            });
        }
        // Until the bake lands the previous look (if any) stays on screen.
    }

    private void uploadLut(android.graphics.Bitmap bmp, Object key) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int n = Math.round((float) Math.cbrt((double) w * h));
        if (n < 2 || n * n * n != w * h || w % n != 0) {
            android.util.Log.w("BeautyRenderer", "Unsupported LUT size " + w + "x" + h);
            lutShown = false;
            return;
        }
        GlUtil.deleteTexture(lutTex);
        lutTex = GlUtil.createTexture(bmp);
        lutP[0] = n;
        lutP[1] = w / n;
        lutP[2] = 1f / w;
        lutP[3] = 1f / h;
        lutKey = key;
        lutShown = true;
    }

    private void drawQuad() {
        quad.position(0);
        GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static void bindTexture(int unit, int target, int texture) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(target, texture);
    }

    /** Frees GL objects; call on the GL thread while the context is still current. */
    public void release() {
        if (!glReady) return;
        glReady = false;
        for (int i = 0; i < 2; i++) {
            if (copyProg[i] != null) copyProg[i].release();
            if (blurInProg[i] != null) blurInProg[i].release();
            if (devProg[i] != null) devProg[i].release();
            if (compProg[i] != null) compProg[i].release();
            copyProg[i] = blurInProg[i] = devProg[i] = compProg[i] = null;
        }
        blurProg.release();
        maskProg.release();
        makeupProg.release();
        presentProg.release();
        lipMemProg.release();
        lipMem[0].release();
        lipMem[1].release();
        overlay.release();
        makeup.release();
        regions.release();
        GlUtil.deleteTexture(regionTex);
        GlUtil.deleteTexture(makeupTex);
        GlUtil.deleteTexture(lutTex);
        stickers.release();
        if (meshIbo != 0) GLES20.glDeleteBuffers(1, new int[]{meshIbo}, 0);
        makeupTex = regionTex = lutTex = meshIbo = 0;
        lutKey = null;
        lutParams = null;
        lutRequested = null;
        lutShown = false;
        lutBakeTarget = null;
        Object[] baked = lutBaked.getAndSet(null);
        if (baked != null) ((android.graphics.Bitmap) baked[1]).recycle();
        if (readFence != 0) GLES30.glDeleteSync(readFence);
        readFence = 0;
        readPending = false;
        tmp.release();
        mean.release();
        dev.release();
        mask.release();
        detect.release();
        if (gridVbo != 0) GLES20.glDeleteBuffers(2, new int[]{gridVbo, gridIbo}, 0);
        if (pbo != 0) GLES20.glDeleteBuffers(1, new int[]{pbo}, 0);
        gridVbo = gridIbo = pbo = 0;
        gridInW = gridInH = 0;
    }

    // ---------------------------------------------------------------- math

    private static float px(float[] lm, int i, int w) {
        return lm[2 * i] * w;
    }

    private static float py(float[] lm, int i, int h) {
        return (1f - lm[2 * i + 1]) * h;
    }

    private static float dist(float[] lm, int a, int b, int w, int h) {
        return (float) Math.hypot(px(lm, a, w) - px(lm, b, w), py(lm, a, h) - py(lm, b, h));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float clamp11(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    private static float clamp01(float v) {
        return clamp(v, 0f, 1f);
    }
}
