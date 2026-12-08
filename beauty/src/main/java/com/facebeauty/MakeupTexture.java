package com.facebeauty;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Where each kind of eye and cheek makeup may act, in the canonical face UV layout (see
 * {@link FaceMesh}): R = blush, G = eyeshadow (lid), B = eyeliner (lash line), A = lashes. Drawn on
 * the tracked face mesh into the makeup map every frame, like the region masks.
 *
 * <p>These are deliberately soft, generous <em>regions</em>, not painted shapes. The composite
 * shader decides per pixel from the frame itself what changes inside them: liner and lashes only
 * darken (and grow a little) what is already dark along the real lash line, eyeshadow only tints
 * lid skin, blush only tints skin. So a landmark that is a few pixels off or a frame late moves the
 * region, not the makeup, and nothing looks stuck on. Computed analytically (no Bitmap): the same
 * on every device and unit-testable.
 */
final class MakeupTexture {

    /** Soft regions need no more; half-resolution maps sample it on every tier. */
    static final int SIZE = 512;

    /** Upper lid, from the outer corner to the inner corner. */
    static final int[] RIGHT_LID = {33, 246, 161, 160, 159, 158, 157, 173, 133};
    static final int[] LEFT_LID = {263, 466, 388, 387, 386, 385, 384, 398, 362};

    // Region tuning, in UV units (the face is about 1 wide, an eye about 0.14).
    /** Liner band above the lash line: outer corner, inner corner. */
    static final float LINER_UP_OUTER = 0.014f, LINER_UP_INNER = 0.007f;
    /** Lash band above the lash line: outer corner, inner corner. */
    static final float LASH_UP_OUTER = 0.024f, LASH_UP_INNER = 0.012f;
    /** How far below the landmark lid line liner/lashes may still act (landmark slack). */
    static final float BELOW = 0.004f;
    /** The lash line continues this far past the outer corner (no painted wing). */
    static final float OUTER_EXT = 0.012f;
    /** Eyeshadow: full up to this fraction of the way to the brow, gone at the second. */
    static final float SHADOW_FULL = 0.12f, SHADOW_END = 0.8f;
    /** Eyeshadow fades over this distance below the landmark lid line. */
    static final float SHADOW_BELOW = 0.012f;

    private MakeupTexture() {
    }

    /** RGBA bytes for {@link GlUtil#createMipmappedTexture}. */
    static ByteBuffer create() {
        float[][] ch = channels(SIZE);
        int n = SIZE * SIZE;
        ByteBuffer out = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < n; i++) {
            for (int c = 0; c < 4; c++) out.put((byte) Math.round(clamp01(ch[c][i]) * 255f));
        }
        out.rewind();
        return out;
    }

    /** The four regions, row-major, row 0 at UV v = 0 (the forehead side). */
    static float[][] channels(int size) {
        float[][] ch = new float[4][size * size];
        Cheek[] cheeks = {new Cheek(50, 116, 234), new Cheek(280, 345, 454)};
        Eye[] eyes = {new Eye(RIGHT_LID, FaceRegions.RIGHT_BROW_LOWER), new Eye(LEFT_LID, FaceRegions.LEFT_BROW_LOWER)};
        for (int y = 0; y < size; y++) {
            float v = (y + 0.5f) / size;
            for (int x = 0; x < size; x++) {
                float u = (x + 0.5f) / size;
                int i = y * size + x;
                for (Cheek c : cheeks) ch[0][i] = Math.max(ch[0][i], c.at(u, v));
                for (Eye e : eyes) {
                    if (!e.near(u, v)) continue;
                    e.eval(u, v);
                    ch[1][i] = Math.max(ch[1][i], e.shadow);
                    ch[2][i] = Math.max(ch[2][i], e.liner);
                    ch[3][i] = Math.max(ch[3][i], e.lashes);
                }
            }
        }
        return ch;
    }

    /** R, G, B, A at one UV point; for tests. */
    static float[] at(float u, float v) {
        float[] out = new float[4];
        for (Cheek c : new Cheek[]{new Cheek(50, 116, 234), new Cheek(280, 345, 454)}) out[0] = Math.max(out[0], c.at(u, v));
        for (Eye e : new Eye[]{new Eye(RIGHT_LID, FaceRegions.RIGHT_BROW_LOWER), new Eye(LEFT_LID, FaceRegions.LEFT_BROW_LOWER)}) {
            if (!e.near(u, v)) continue;
            e.eval(u, v);
            out[1] = Math.max(out[1], e.shadow);
            out[2] = Math.max(out[2], e.liner);
            out[3] = Math.max(out[3], e.lashes);
        }
        return out;
    }

    /** Soft ellipse on the apple of the cheek, swept up toward the temple (the old blush shape). */
    private static final class Cheek {
        final float cx, cy, rx, ry, cos, sin;

        Cheek(int apple, int cheekbone, int side) {
            float ax = ux(apple), ay = uy(apple);
            cx = ax + (ux(cheekbone) - ax) * 0.35f;
            cy = ay + (uy(cheekbone) - ay) * 0.35f;
            float dx = ux(side) - ax, dy = uy(side) - ay - 0.04f;
            rx = 0.40f * (float) Math.hypot(dx, dy);
            ry = rx * 0.62f;
            float a = (float) Math.atan2(dy, dx);
            cos = (float) Math.cos(a);
            sin = (float) Math.sin(a);
        }

        float at(float u, float v) {
            float du = u - cx, dv = v - cy;
            float a = (du * cos + dv * sin) / rx, b = (-du * sin + dv * cos) / ry;
            float d = (float) Math.sqrt(a * a + b * b);
            if (d >= 1f) return 0f;
            return d < 0.45f ? 1f - (1f - 0.627f) * d / 0.45f : 0.627f * (1f - (d - 0.45f) / 0.55f);
        }
    }

    /** One eye: the upper lid line (extended past the outer corner) and the brow's lower edge. */
    private static final class Eye {
        final float[] lid; // x, y pairs: extension tip, outer corner .. inner corner
        final float[] brow;
        final float minU, maxU, minV, maxV;
        float shadow, liner, lashes;

        Eye(int[] lidIdx, int[] browLower) {
            int n = lidIdx.length;
            lid = new float[(n + 1) * 2];
            for (int i = 0; i < n; i++) {
                lid[2 * i + 2] = ux(lidIdx[i]);
                lid[2 * i + 3] = uy(lidIdx[i]);
            }
            // Continue the last outer segment, lifted slightly, like the natural lash line does.
            float dx = lid[2] - lid[4], dy = lid[3] - lid[5];
            float l = (float) Math.hypot(dx, dy);
            dx /= l;
            dy /= l;
            lid[0] = lid[2] + (dx * 0.9f) * OUTER_EXT;
            lid[1] = lid[3] + (dy * 0.9f - 0.45f) * OUTER_EXT;
            brow = new float[browLower.length * 2];
            for (int i = 0; i < browLower.length; i++) {
                brow[2 * i] = ux(browLower[i]);
                brow[2 * i + 1] = uy(browLower[i]);
            }
            float a = 1f, b = 0f, c = 1f, d = 0f;
            for (float[] pts : new float[][]{lid, brow}) {
                for (int i = 0; i < pts.length; i += 2) {
                    a = Math.min(a, pts[i]);
                    b = Math.max(b, pts[i]);
                    c = Math.min(c, pts[i + 1]);
                    d = Math.max(d, pts[i + 1]);
                }
            }
            minU = a - 0.03f;
            maxU = b + 0.03f;
            minV = c - 0.03f;
            maxV = d + 0.03f;
        }

        boolean near(float u, float v) {
            return u >= minU && u <= maxU && v >= minV && v <= maxV;
        }

        /**
         * Signed distance to the lid line (positive above it, toward the brow), the position
         * along it (0 = extension tip .. 1 = inner corner) and the distance to the brow.
         */
        void eval(float u, float v) {
            shadow = liner = lashes = 0f;
            float best = Float.MAX_VALUE, sign = 1f, along = 0f;
            int segs = lid.length / 2 - 1;
            for (int i = 0; i < segs; i++) {
                float ax = lid[2 * i], ay = lid[2 * i + 1], bx = lid[2 * i + 2], by = lid[2 * i + 3];
                float abx = bx - ax, aby = by - ay;
                float l2 = abx * abx + aby * aby;
                float t = clamp01(((u - ax) * abx + (v - ay) * aby) / l2);
                float px = ax + abx * t - u, py = ay + aby * t - v;
                float d = (float) Math.hypot(px, py);
                if (d < best) {
                    best = d;
                    // v grows downward: "above" (toward the brow) is the side where v is smaller.
                    float cross = abx * (v - ay) - aby * (u - ax);
                    sign = (abx >= 0f ? -cross : cross) >= 0f ? 1f : -1f;
                    along = (i + t) / segs;
                }
            }
            float dl = best * sign;
            // 0 at the extension tip, rising to full at the real outer corner; soft at the inner one.
            float s = along;
            float ends = smoothstep(0f, 1f / segs, s) * (1f - smoothstep(0.88f, 1f, s));
            float outer = 1f - clamp01((s - 1f / segs) / (1f - 1f / segs)); // 1 outer corner .. 0 inner
            float below = 1f - smoothstep(0f, BELOW, -dl);
            // The lid tint fades out softly below the landmark lid line (the eye itself is never
            // skin, so the shader leaves it alone; a hard edge here would show if landmarks slip).
            float shadowBelow = 1f - smoothstep(0f, SHADOW_BELOW, -dl);
            if (dl < 0f && shadowBelow <= 0f) return;
            float linerUp = LINER_UP_INNER + (LINER_UP_OUTER - LINER_UP_INNER) * outer;
            float lashUp = LASH_UP_INNER + (LASH_UP_OUTER - LASH_UP_INNER) * outer;
            float up = Math.max(dl, 0f);
            liner = ends * below * (1f - smoothstep(0f, linerUp, up)) * (0.6f + 0.4f * outer);
            lashes = ends * below * (1f - smoothstep(lashUp * 0.3f, lashUp, up)) * (0.7f + 0.3f * outer);
            float db = Float.MAX_VALUE;
            for (int i = 0; i + 3 < brow.length; i += 2) {
                db = Math.min(db, segDist(u, v, brow[i], brow[i + 1], brow[i + 2], brow[i + 3]));
            }
            float t = up / Math.max(up + db, 1e-6f); // 0 at the lash line .. 1 at the brow
            // Along the eye (0 outer corner .. 1 inner corner): the lid colour fades out just past
            // both corners, whatever the lid line's shape does there.
            float ex = lid[lid.length - 2] - lid[2], ey = lid[lid.length - 1] - lid[3];
            float e = ((u - lid[2]) * ex + (v - lid[3]) * ey) / (ex * ex + ey * ey);
            float spanEnds = smoothstep(-0.15f, 0.05f, e) * (1f - smoothstep(0.92f, 1.1f, e));
            shadow = (dl >= 0f ? 1f - smoothstep(SHADOW_FULL, SHADOW_END, t) : shadowBelow) * spanEnds;
        }
    }

    private static float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float abx = bx - ax, aby = by - ay;
        float l2 = abx * abx + aby * aby;
        float t = l2 > 0f ? clamp01(((px - ax) * abx + (py - ay) * aby) / l2) : 0f;
        return (float) Math.hypot(px - ax - abx * t, py - ay - aby * t);
    }

    private static float smoothstep(float a, float b, float x) {
        float t = clamp01((x - a) / (b - a));
        return t * t * (3f - 2f * t);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float ux(int landmark) {
        return FaceMesh.UV[2 * landmark];
    }

    private static float uy(int landmark) {
        return FaceMesh.UV[2 * landmark + 1];
    }
}
