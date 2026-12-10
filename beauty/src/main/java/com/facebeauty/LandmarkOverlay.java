package com.facebeauty;

import android.opengl.GLES20;

import java.nio.FloatBuffer;

/**
 * Debugging aid: draws the landmarks a frame was rendered with as dots on top of it, in the same
 * draw, so any gap between the dots and the real lips/eyes/brows is exactly the misalignment the
 * effects get. Lips red, eyes cyan, brows yellow, irises magenta, everything else small white.
 * The dots ignore reshape warps (turn reshape off to judge alignment). GL thread only.
 */
final class LandmarkOverlay {

    private static final String VS = ""
            + "attribute vec2 aPos;\n"
            + "attribute float aVal;\n"
            + "uniform vec4 uPosXform;\n"
            + "uniform vec4 uPosRot;\n"
            + "uniform float uScale;\n"
            + "varying float vKind;\n"
            + "void main() {\n"
            + "  vKind = aVal;\n"
            + "  vec2 p = (aPos * 2.0 - 1.0) * uPosXform.xy + uPosXform.zw;\n"
            + "  gl_Position = vec4(mat2(uPosRot.xy, uPosRot.zw) * p, 0.0, 1.0);\n"
            + "  gl_PointSize = (aVal < 0.5 ? 3.0 : 5.0) * uScale;\n"
            + "}\n";

    private static final String FS = ""
            + "precision mediump float;\n"
            + "varying float vKind;\n"
            + "void main() {\n"
            + "  vec2 d = gl_PointCoord - 0.5;\n"
            + "  if (dot(d, d) > 0.25) discard;\n"
            + "  vec4 c = vec4(1.0, 1.0, 1.0, 0.6);\n"
            + "  if (vKind > 0.5) c = vec4(1.0, 0.15, 0.2, 1.0);\n"   // lips
            + "  if (vKind > 1.5) c = vec4(0.1, 0.9, 1.0, 1.0);\n"    // eyes
            + "  if (vKind > 2.5) c = vec4(1.0, 0.9, 0.1, 1.0);\n"    // brows
            + "  if (vKind > 3.5) c = vec4(1.0, 0.2, 1.0, 1.0);\n"    // irises
            + "  gl_FragColor = vec4(c.rgb * c.a, c.a);\n"
            + "}\n";

    private static final float[] KIND = new float[FaceMesh.VERTEX_COUNT + 10];

    static {
        mark(FaceRegions.LIPS_OUTER, 1f);
        mark(FaceRegions.LIPS_INNER, 1f);
        mark(FaceRegions.LEFT_EYE, 2f);
        mark(FaceRegions.RIGHT_EYE, 2f);
        mark(FaceRegions.LEFT_BROW_UPPER, 3f);
        mark(FaceRegions.LEFT_BROW_LOWER, 3f);
        mark(FaceRegions.RIGHT_BROW_UPPER, 3f);
        mark(FaceRegions.RIGHT_BROW_LOWER, 3f);
        mark(FaceRegions.IRIS_CENTERS, 4f);
    }

    private static void mark(int[] idx, float kind) {
        for (int i : idx) if (i < KIND.length) KIND[i] = kind;
    }

    private GlProgram prog;
    private FloatBuffer buf;
    private final float[] place = new float[8];

    /** Draws every face's landmarks (x right, y down, 0..1 of the upright input) into {@code out}. */
    void draw(float[][] faces, int inW, int inH, BeautyRenderer.Target out, int vpX, int vpY) {
        if (faces == null || faces.length == 0) return;
        if (prog == null) prog = new GlProgram(VS, FS);
        int maxPts = KIND.length;
        if (buf == null) buf = GlUtil.floatBuffer(maxPts * 3);
        BeautyRenderer.placement(inW, inH, out.width, out.height, out.scaleType, out.mirror, out.flipY,
                out.rotation, place);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, out.framebuffer);
        GLES20.glViewport(vpX, vpY, out.width, out.height);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        prog.use();
        prog.set4f("uPosXform", place[0], place[1], place[2], place[3]);
        prog.set4f("uPosRot", place[4], place[5], place[6], place[7]);
        prog.set1f("uScale", Math.max(1f, Math.min(out.width, out.height) / 720f));
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_POS);
        GLES20.glEnableVertexAttribArray(GlUtil.ATTR_VAL);
        for (float[] lm : faces) {
            if (lm == null) continue;
            int n = Math.min(lm.length / 2, maxPts);
            buf.clear();
            for (int i = 0; i < n; i++) buf.put(lm[2 * i]).put(1f - lm[2 * i + 1]).put(KIND[i]);
            buf.position(0);
            GLES20.glVertexAttribPointer(GlUtil.ATTR_POS, 2, GLES20.GL_FLOAT, false, 12, buf);
            buf.position(2);
            GLES20.glVertexAttribPointer(GlUtil.ATTR_VAL, 1, GLES20.GL_FLOAT, false, 12, buf);
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, n);
        }
        GLES20.glDisableVertexAttribArray(GlUtil.ATTR_VAL);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    void release() {
        if (prog != null) prog.release();
        prog = null;
    }
}
