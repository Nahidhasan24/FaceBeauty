package com.facebeauty;

import android.opengl.GLES20;
import android.opengl.GLES30;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/**
 * Per camera frame, one tiny GPU pass that writes a small luma image (long side
 * {@link #LONG_SIDE} px, rows top-down) for {@link FlowWorker}, read back asynchronously through a
 * ring of pixel-pack buffers (GLES3). Four luma pixels are packed into one RGBA texel, so a
 * 144x256 image is a 36x256 render target and 36 KB per frame. Each luma pixel averages four
 * bilinear taps (about 16 source pixels), enough to avoid aliasing at a 4-8x downscale.
 *
 * <p>GL thread only; needs a GLES3 context (see {@link #isSupported}).
 */
final class LumaReadback {

    static final int LONG_SIDE = 256;
    private static final int SLOTS = 3;

    private static final String VS = ""
            + "attribute vec2 aPos;\n"
            + "void main() {\n"
            + "  gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0);\n"
            + "}\n";

    /** uSize: luma width, height. Texel row r holds image row r from the top. */
    private static final String FS = Shaders.FRAG_PRECISION
            + "uniform sampler2D uInput;\n"
            + "uniform vec2 uSize;\n"
            + "const vec3 W = vec3(0.299, 0.587, 0.114);\n"
            + "float lum(float x, float v, vec2 d) {\n"
            + "  vec2 c = vec2((x + 0.5) / uSize.x, v);\n"
            + "  return 0.25 * (dot(texture2D(uInput, c + vec2(-d.x, -d.y)).rgb, W)\n"
            + "      + dot(texture2D(uInput, c + vec2(d.x, -d.y)).rgb, W)\n"
            + "      + dot(texture2D(uInput, c + vec2(-d.x, d.y)).rgb, W)\n"
            + "      + dot(texture2D(uInput, c + vec2(d.x, d.y)).rgb, W));\n"
            + "}\n"
            + "void main() {\n"
            + "  vec2 t = floor(gl_FragCoord.xy);\n"
            // The source frame is upright with v up: image row r (from the top) is at v = 1 - ...
            + "  float v = 1.0 - (t.y + 0.5) / uSize.y;\n"
            + "  vec2 d = vec2(0.25 / uSize.x, 0.25 / uSize.y);\n"
            + "  float x = 4.0 * t.x;\n"
            + "  gl_FragColor = vec4(lum(x, v, d), lum(x + 1.0, v, d), lum(x + 2.0, v, d), lum(x + 3.0, v, d));\n"
            + "}\n";

    private GlProgram program;
    private FloatBuffer quad;
    private final Fbo target = new Fbo();
    private final int[] pbo = new int[SLOTS];
    private final long[] fence = new long[SLOTS];
    private final long[] slotTs = new long[SLOTS];
    private final boolean[] busy = new boolean[SLOTS];
    private int lw;
    private int lh;
    private int pboBytes;

    /** True if the current context can run this (GLES3: pixel-pack buffers and fences). */
    static boolean isSupported() {
        return GlUtil.isEs3Context();
    }

    /** Luma width for an input of {@code w} x {@code h}: a multiple of 4 (four pixels per texel). */
    static int width(int w, int h) {
        int lw = w >= h ? LONG_SIDE : Math.round(LONG_SIDE * w / (float) h);
        return Math.max(4, Math.round(lw / 4f) * 4);
    }

    /** Luma height for an input of {@code w} x {@code h}. */
    static int height(int w, int h) {
        return w >= h ? Math.max(4, Math.round(LONG_SIDE * h / (float) w)) : LONG_SIDE;
    }

    /**
     * Renders the luma image of {@code texture} (an upright GL_TEXTURE_2D, v up) and starts its
     * readback. Skipped (returns false) if all readback slots are still in flight.
     */
    boolean capture(int texture, int inW, int inH, long timestampNs) {
        if (program == null) {
            program = new GlProgram(VS, FS);
            quad = GlUtil.floatBuffer(new float[]{0, 0, 1, 0, 0, 1, 1, 1});
        }
        int w = width(inW, inH), h = height(inW, inH);
        if (w != lw || h != lh) {
            cancel();
            lw = w;
            lh = h;
        }
        int slot = -1;
        for (int i = 0; i < SLOTS; i++) {
            if (!busy[i]) {
                slot = i;
                break;
            }
        }
        if (slot < 0) return false;
        int bytes = lw * lh;
        if (pbo[0] == 0 || pboBytes != bytes) {
            if (pbo[0] == 0) GLES30.glGenBuffers(SLOTS, pbo, 0);
            for (int i = 0; i < SLOTS; i++) {
                GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[i]);
                GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, bytes, null, GLES30.GL_STREAM_READ);
            }
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
            pboBytes = bytes;
        }
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        target.ensure(lw / 4, lh);
        target.bind();
        program.use();
        program.set2f("uSize", lw, lh);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        program.set1i("uInput", 0);
        quad.position(0);
        GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);

        GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1);
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[slot]);
        GLES30.glReadPixels(0, 0, lw / 4, lh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, 0);
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
        fence[slot] = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        GLES20.glFlush();
        busy[slot] = true;
        slotTs[slot] = timestampNs;
        return true;
    }

    /**
     * Hands every finished readback, oldest first, to {@code sink} (never blocks).
     *
     * @return true while a readback is still in flight
     */
    boolean poll(FlowWorker sink) {
        while (true) {
            int slot = -1;
            for (int i = 0; i < SLOTS; i++) {
                if (busy[i] && (slot < 0 || slotTs[i] < slotTs[slot])) slot = i;
            }
            if (slot < 0) return false;
            int r = GLES30.glClientWaitSync(fence[slot], 0, 0);
            if (r == GLES30.GL_TIMEOUT_EXPIRED) return true;
            GLES30.glDeleteSync(fence[slot]);
            fence[slot] = 0;
            busy[slot] = false;
            FlowWorker.Luma l = sink.obtain();
            if (l == null) continue; // worker behind: drop this frame
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[slot]);
            Buffer mapped = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, lw * lh,
                    GLES30.GL_MAP_READ_BIT);
            boolean ok = mapped instanceof ByteBuffer;
            if (ok) {
                l.ensure(lw, lh);
                ByteBuffer b = (ByteBuffer) mapped;
                b.position(0);
                b.get(l.data, 0, lw * lh);
                l.timestampNs = slotTs[slot];
            }
            GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER);
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
            if (ok) sink.submit(l);
            else sink.recycle(l);
        }
    }

    /** Drops readbacks in flight. */
    private void cancel() {
        for (int i = 0; i < SLOTS; i++) {
            if (fence[i] != 0) GLES30.glDeleteSync(fence[i]);
            fence[i] = 0;
            busy[i] = false;
        }
    }

    /** Forgets GL objects without deleting them (the context is gone). */
    void reset() {
        program = null;
        target.framebuffer = 0;
        target.texture = 0;
        for (int i = 0; i < SLOTS; i++) {
            pbo[i] = 0;
            fence[i] = 0;
            busy[i] = false;
        }
        pboBytes = 0;
        lw = lh = 0;
    }

    /** Deletes GL objects; GL thread with the context current. */
    void release() {
        cancel();
        if (program != null) program.release();
        program = null;
        target.release();
        if (pbo[0] != 0) GLES30.glDeleteBuffers(SLOTS, pbo, 0);
        for (int i = 0; i < SLOTS; i++) pbo[i] = 0;
        pboBytes = 0;
        lw = lh = 0;
    }
}
