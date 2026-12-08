package com.facebeauty;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The brow powder mask in the canonical face UV layout (see {@link FaceMesh}), drawn on the
 * tracked mesh like the makeup into its own small map, only while {@link BeautyParams#brows} is
 * on. R = powder density; G, B, A are unused.
 *
 * <p>The shape comes from MediaPipe's brow landmarks (upper and lower rows), smoothed, thickened
 * slightly and extended into a tapered tail. Density is not flat: it is strongest along the lower
 * edge (where a real brow is defined), lighter toward the top, soft at the head near the nose and
 * feathered at the tail, so the result reads as powder over real hair, not a stamped shape.
 * Computed analytically (no Bitmap), so it is the same on every device and unit-testable.
 */
final class BrowTexture {

    static final int SIZE = 512;

    // Shape tuning, in UV units (the face is about 1 wide). Prototyped against a real frame.
    /** How far the shape grows past the landmark outline: "thicken slightly". */
    static final float GROW = 0.0025f;
    /** Edge softness: crisp lower edge, softer top, extra-soft head. */
    private static final float FEATHER_LOW = 0.0035f, FEATHER_UP = 0.0075f, FEATHER_HEAD = 0.008f;
    /** Density at the top edge relative to the lower edge. */
    static final float TOP = 0.6f;
    /** Density at the head (near the nose) and at the tail tip, relative to the body. */
    static final float HEAD = 0.35f, TAIL = 0.7f;
    /** Tail tip: between the outer upper/lower points, pushed outward along the brow. */
    private static final float TAIL_MIX = 0.35f, TAIL_EXT = 0.006f;

    private BrowTexture() {
    }

    /** RGBA bytes for {@link GlUtil#createMipmappedTexture}: R = density. */
    static ByteBuffer create() {
        float[] d = density(SIZE);
        ByteBuffer out = ByteBuffer.allocateDirect(d.length * 4).order(ByteOrder.nativeOrder());
        for (float v : d) {
            out.put((byte) Math.round(Math.max(0f, Math.min(1f, v)) * 255f)).put((byte) 0).put((byte) 0).put((byte) 0);
        }
        out.rewind();
        return out;
    }

    /** Density per texel, row-major, row 0 at UV v = 0 (the forehead side), both brows. */
    static float[] density(int size) {
        float[] out = new float[size * size];
        paint(out, size, FaceRegions.RIGHT_BROW_UPPER, FaceRegions.RIGHT_BROW_LOWER);
        paint(out, size, FaceRegions.LEFT_BROW_UPPER, FaceRegions.LEFT_BROW_LOWER);
        return out;
    }

    /** Density at one UV point (both brows); for tests. */
    static float densityAt(float u, float v) {
        return Math.max(new Brow(FaceRegions.RIGHT_BROW_UPPER, FaceRegions.RIGHT_BROW_LOWER).at(u, v),
                new Brow(FaceRegions.LEFT_BROW_UPPER, FaceRegions.LEFT_BROW_LOWER).at(u, v));
    }

    /** FaceRegions lists both brows' rows from the outer end (tail) to the inner end (head). */
    private static void paint(float[] out, int size, int[] upper, int[] lower) {
        Brow b = new Brow(upper, lower);
        float margin = 0.03f;
        int x0 = Math.max(0, (int) ((b.minU - margin) * size)), x1 = Math.min(size - 1, (int) ((b.maxU + margin) * size));
        int y0 = Math.max(0, (int) ((b.minV - margin) * size)), y1 = Math.min(size - 1, (int) ((b.maxV + margin) * size));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float d = b.at((x + 0.5f) / size, (y + 0.5f) / size);
                int i = y * size + x;
                if (d > out[i]) out[i] = d;
            }
        }
    }

    /** One brow's outline: upper and lower curves from the tail tip to the head. */
    private static final class Brow {
        final float[] upper, lower, poly; // x, y pairs
        final float headUx, headUy, headLx, headLy;
        final float hcx, hcy, axx, axy, axLen2;
        float minU = 1f, maxU = 0f, minV = 1f, maxV = 0f;

        Brow(int[] up, int[] lo) {
            int n = up.length;
            float u0x = ux(up[0]), u0y = uy(up[0]), u1x = ux(up[1]), u1y = uy(up[1]);
            float tdx = u0x - u1x, tdy = u0y - u1y;
            float tl = (float) Math.hypot(tdx, tdy);
            float tx = u0x + (ux(lo[0]) - u0x) * TAIL_MIX + tdx / tl * TAIL_EXT;
            float ty = u0y + (uy(lo[0]) - u0y) * TAIL_MIX + tdy / tl * TAIL_EXT;
            upper = smooth(tx, ty, up);
            lower = smooth(tx, ty, lo);
            // Closed outline: tail -> upper -> head -> lower back to (not including) the tail.
            int nu = upper.length / 2, nl = lower.length / 2;
            poly = new float[(nu + nl - 1) * 2];
            System.arraycopy(upper, 0, poly, 0, nu * 2);
            for (int i = nl - 1, k = nu; i >= 1; i--, k++) {
                poly[2 * k] = lower[2 * i];
                poly[2 * k + 1] = lower[2 * i + 1];
            }
            headUx = ux(up[n - 1]);
            headUy = uy(up[n - 1]);
            headLx = ux(lo[n - 1]);
            headLy = uy(lo[n - 1]);
            hcx = (headUx + headLx) * 0.5f;
            hcy = (headUy + headLy) * 0.5f;
            axx = tx - hcx;
            axy = ty - hcy;
            axLen2 = axx * axx + axy * axy;
            for (int i = 0; i < poly.length; i += 2) {
                minU = Math.min(minU, poly[i]);
                maxU = Math.max(maxU, poly[i]);
                minV = Math.min(minV, poly[i + 1]);
                maxV = Math.max(maxV, poly[i + 1]);
            }
        }

        float at(float px, float py) {
            float dU = polylineDist(upper, px, py);
            float dL = polylineDist(lower, px, py);
            float dH = segDist(px, py, headUx, headUy, headLx, headLy);
            float d = Math.min(Math.min(dU, dL), dH);
            float sd = inside(poly, px, py) ? -d : d;
            float v = dL / Math.max(dL + dU, 1e-6f);        // 0 at the lower edge .. 1 at the top
            float s = ((px - hcx) * axx + (py - hcy) * axy) / axLen2; // 0 at the head .. 1 at the tail
            float f = FEATHER_LOW + (FEATHER_UP - FEATHER_LOW) * clamp01(v)
                    + FEATHER_HEAD * (1f - smoothstep(0f, 0.3f, s));
            float edge = 1f - smoothstep(-f, f, sd - GROW);
            if (edge <= 0f) return 0f;
            float cross = 1f - (1f - TOP) * smoothstep(0.15f, 1f, v);
            float along = (HEAD + (1f - HEAD) * smoothstep(-0.02f, 0.35f, s))
                    * (1f - (1f - TAIL) * smoothstep(0.7f, 1.05f, s));
            return edge * cross * along;
        }
    }

    /** Tail point then the landmark row, Catmull-Rom subdivided (4 steps per span). */
    private static float[] smooth(float tx, float ty, int[] row) {
        int n = row.length + 1;
        float[] x = new float[n], y = new float[n];
        x[0] = tx;
        y[0] = ty;
        for (int i = 0; i < row.length; i++) {
            x[i + 1] = ux(row[i]);
            y[i + 1] = uy(row[i]);
        }
        int steps = 4;
        float[] out = new float[((n - 1) * steps + 1) * 2];
        int k = 0;
        for (int i = 0; i < n - 1; i++) {
            int i0 = Math.max(0, i - 1), i3 = Math.min(n - 1, i + 2);
            for (int j = 0; j < steps; j++) {
                float t = j / (float) steps;
                out[k++] = catmull(x[i0], x[i], x[i + 1], x[i3], t);
                out[k++] = catmull(y[i0], y[i], y[i + 1], y[i3], t);
            }
        }
        out[k++] = x[n - 1];
        out[k] = y[n - 1];
        return out;
    }

    private static float catmull(float p0, float p1, float p2, float p3, float t) {
        return 0.5f * (2f * p1 + (p2 - p0) * t + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t * t
                + (3f * p1 - p0 - 3f * p2 + p3) * t * t * t);
    }

    private static float polylineDist(float[] pts, float px, float py) {
        float d = Float.MAX_VALUE;
        for (int i = 0; i + 3 < pts.length; i += 2) {
            d = Math.min(d, segDist(px, py, pts[i], pts[i + 1], pts[i + 2], pts[i + 3]));
        }
        return d;
    }

    private static float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float abx = bx - ax, aby = by - ay;
        float l2 = abx * abx + aby * aby;
        float t = l2 > 0f ? clamp01(((px - ax) * abx + (py - ay) * aby) / l2) : 0f;
        return (float) Math.hypot(px - ax - abx * t, py - ay - aby * t);
    }

    private static boolean inside(float[] poly, float px, float py) {
        boolean c = false;
        int n = poly.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float yi = poly[2 * i + 1], yj = poly[2 * j + 1];
            if ((yi > py) != (yj > py)) {
                float xi = poly[2 * i], xj = poly[2 * j];
                if (px < (xj - xi) * (py - yi) / (yj - yi) + xi) c = !c;
            }
        }
        return c;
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
