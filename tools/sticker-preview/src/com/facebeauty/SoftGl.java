package com.facebeauty;

import java.awt.image.BufferedImage;

/**
 * A tiny software stand-in for the sticker GL passes, so animations can be previewed off-device
 * from the very vertex batch {@link StickerScene} builds for the GPU: textured triangles with
 * trilinear mip-mapped sampling of a premultiplied atlas, per-vertex premultiplied colour, and
 * the blend ONE, ONE_MINUS_SRC_ALPHA (alpha 0 = additive light); plus the face-paint mesh with
 * back-face culling and the shimmer term of StickerRenderer.PAINT_FX_FS.
 */
final class SoftGl {

    final int w;
    final int h;
    /** Target colour, 0..1, row-major from the top. */
    final float[] rgb;

    SoftGl(int w, int h) {
        this.w = w;
        this.h = h;
        rgb = new float[w * h * 3];
    }

    void load(BufferedImage img) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = img.getRGB(x, y);
                int i = 3 * (y * w + x);
                rgb[i] = ((c >> 16) & 0xFF) / 255f;
                rgb[i + 1] = ((c >> 8) & 0xFF) / 255f;
                rgb[i + 2] = (c & 0xFF) / 255f;
            }
        }
    }

    BufferedImage toImage() {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = 3 * (y * w + x);
                img.setRGB(x, y, (c8(rgb[i]) << 16) | (c8(rgb[i + 1]) << 8) | c8(rgb[i + 2]));
            }
        }
        return img;
    }

    void toRgb24(byte[] out) {
        for (int i = 0; i < w * h * 3; i++) out[i] = (byte) c8(rgb[i]);
    }

    private static int c8(float v) {
        return Math.max(0, Math.min(255, Math.round(v * 255f)));
    }

    /** A premultiplied RGBA texture with a mip chain (box filtered). */
    static final class Tex {
        final int[] ws;
        final int[] hs;
        final float[][] lv;

        Tex(BufferedImage img, boolean premultiply) {
            int n = 1;
            for (int s = Math.max(img.getWidth(), img.getHeight()); s > 1; s >>= 1) n++;
            ws = new int[n];
            hs = new int[n];
            lv = new float[n][];
            int tw = img.getWidth(), th = img.getHeight();
            float[] base = new float[tw * th * 4];
            for (int y = 0; y < th; y++) {
                for (int x = 0; x < tw; x++) {
                    int c = img.getRGB(x, y);
                    float a = (c >>> 24) / 255f;
                    float k = premultiply ? a : 1f;
                    int i = 4 * (y * tw + x);
                    base[i] = ((c >> 16) & 0xFF) / 255f * k;
                    base[i + 1] = ((c >> 8) & 0xFF) / 255f * k;
                    base[i + 2] = (c & 0xFF) / 255f * k;
                    base[i + 3] = a;
                }
            }
            ws[0] = tw;
            hs[0] = th;
            lv[0] = base;
            for (int l = 1; l < n; l++) {
                int pw = ws[l - 1], ph = hs[l - 1];
                int nw = Math.max(1, pw / 2), nh = Math.max(1, ph / 2);
                float[] src = lv[l - 1], dst = new float[nw * nh * 4];
                for (int y = 0; y < nh; y++) {
                    for (int x = 0; x < nw; x++) {
                        for (int c = 0; c < 4; c++) {
                            float s = 0f;
                            for (int dy = 0; dy < 2; dy++) {
                                for (int dx = 0; dx < 2; dx++) {
                                    int sx = Math.min(pw - 1, 2 * x + dx), sy = Math.min(ph - 1, 2 * y + dy);
                                    s += src[4 * (sy * pw + sx) + c];
                                }
                            }
                            dst[4 * (y * nw + x) + c] = s * 0.25f;
                        }
                    }
                }
                ws[l] = nw;
                hs[l] = nh;
                lv[l] = dst;
            }
        }

        /** Trilinear sample at (u, v) (v down, like GL with the bitmap's first row at v = 0). */
        void sample(float u, float v, float lod, float[] out) {
            lod = Math.max(0f, Math.min(lv.length - 1, lod));
            int l0 = (int) lod;
            int l1 = Math.min(lv.length - 1, l0 + 1);
            float f = lod - l0;
            float r0 = 0, g0 = 0, b0 = 0, a0 = 0;
            bilinear(l0, u, v, out);
            r0 = out[0];
            g0 = out[1];
            b0 = out[2];
            a0 = out[3];
            if (f > 0f && l1 != l0) {
                bilinear(l1, u, v, out);
                out[0] = r0 + (out[0] - r0) * f;
                out[1] = g0 + (out[1] - g0) * f;
                out[2] = b0 + (out[2] - b0) * f;
                out[3] = a0 + (out[3] - a0) * f;
            }
        }

        private void bilinear(int l, float u, float v, float[] out) {
            int tw = ws[l], th = hs[l];
            float x = u * tw - 0.5f, y = v * th - 0.5f;
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
            float fx = x - x0, fy = y - y0;
            float[] d = lv[l];
            for (int c = 0; c < 4; c++) out[c] = 0f;
            for (int j = 0; j < 2; j++) {
                for (int i = 0; i < 2; i++) {
                    int sx = Math.max(0, Math.min(tw - 1, x0 + i)), sy = Math.max(0, Math.min(th - 1, y0 + j));
                    float wgt = (i == 0 ? 1 - fx : fx) * (j == 0 ? 1 - fy : fy);
                    int k = 4 * (sy * tw + sx);
                    out[0] += d[k] * wgt;
                    out[1] += d[k + 1] * wgt;
                    out[2] += d[k + 2] * wgt;
                    out[3] += d[k + 3] * wgt;
                }
            }
        }
    }

    private final float[] s = new float[4];
    private final float[] s2 = new float[4];

    /**
     * Draws the sticker batch: {@code floats} of {@link StickerScene#STRIDE} per vertex; positions
     * in upright uv (v up) of a w x h picture shown as is.
     */
    void drawBatch(float[] v, int floats, Tex atlas) {
        int st = StickerScene.STRIDE;
        for (int t = 0; t + 3 * st <= floats; t += 3 * st) {
            float x0 = v[t] * w, y0 = (1f - v[t + 1]) * h;
            float x1 = v[t + st] * w, y1 = (1f - v[t + st + 1]) * h;
            float x2 = v[t + 2 * st] * w, y2 = (1f - v[t + 2 * st + 1]) * h;
            float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
            if (Math.abs(area) < 1e-6f) continue;
            float uvArea = Math.abs((v[t + st + 2] - v[t + 2]) * (v[t + 2 * st + 3] - v[t + 3])
                    - (v[t + 2 * st + 2] - v[t + 2]) * (v[t + st + 3] - v[t + 3])) * atlas.ws[0] * atlas.hs[0];
            float lod = 0.5f * (float) (Math.log(Math.max(1e-9, uvArea / Math.abs(area))) / Math.log(2));
            int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
            int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
            int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
            int maxY = Math.min(h - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
            for (int py = minY; py <= maxY; py++) {
                for (int px = minX; px <= maxX; px++) {
                    float cx = px + 0.5f, cy = py + 0.5f;
                    float b0 = ((x1 - cx) * (y2 - cy) - (x2 - cx) * (y1 - cy)) / area;
                    float b1 = ((x2 - cx) * (y0 - cy) - (x0 - cx) * (y2 - cy)) / area;
                    float b2 = 1f - b0 - b1;
                    if (b0 < 0f || b1 < 0f || b2 < 0f) continue;
                    float u = b0 * v[t + 2] + b1 * v[t + st + 2] + b2 * v[t + 2 * st + 2];
                    float vv = b0 * v[t + 3] + b1 * v[t + st + 3] + b2 * v[t + 2 * st + 3];
                    atlas.sample(u, vv, lod, s);
                    float cr = b0 * v[t + 4] + b1 * v[t + st + 4] + b2 * v[t + 2 * st + 4];
                    float cg = b0 * v[t + 5] + b1 * v[t + st + 5] + b2 * v[t + 2 * st + 5];
                    float cb = b0 * v[t + 6] + b1 * v[t + st + 6] + b2 * v[t + 2 * st + 6];
                    float ca = b0 * v[t + 7] + b1 * v[t + st + 7] + b2 * v[t + 2 * st + 7];
                    blend(px, py, s[0] * cr, s[1] * cg, s[2] * cb, s[3] * ca);
                }
            }
        }
    }

    private void blend(int x, int y, float r, float g, float b, float a) {
        int i = 3 * (y * w + x);
        float k = 1f - a;
        rgb[i] = Math.min(1f, r + rgb[i] * k);
        rgb[i + 1] = Math.min(1f, g + rgb[i + 1] * k);
        rgb[i + 2] = Math.min(1f, b + rgb[i + 2] * k);
    }

    /**
     * The face paint pass: the canonical mesh on {@code lm} (normalized, y down), textured with
     * {@code paint} (premultiplied) and optionally the shimmer mask {@code fx} (straight alpha:
     * red is the phase), front faces only.
     */
    void drawPaint(float[] lm, Tex paint, Tex fx, float fade, float phase, float gain) {
        int[] tri = toInts(FaceMesh.TRIANGLES);
        float[] uv = FaceMesh.UV;
        float ref = sArea(lm, FaceRegions.FOREHEAD, FaceRegions.RIGHT_CHEEK, FaceRegions.LEFT_CHEEK)
                * uvArea(uv, FaceRegions.FOREHEAD, FaceRegions.RIGHT_CHEEK, FaceRegions.LEFT_CHEEK);
        for (int t = 0; t + 2 < tri.length; t += 3) {
            int a = tri[t], b = tri[t + 1], c = tri[t + 2];
            float sa = sArea(lm, a, b, c);
            if (sa * uvArea(uv, a, b, c) * ref <= 0f) continue; // back face
            float x0 = lm[2 * a] * w, y0 = lm[2 * a + 1] * h;
            float x1 = lm[2 * b] * w, y1 = lm[2 * b + 1] * h;
            float x2 = lm[2 * c] * w, y2 = lm[2 * c + 1] * h;
            float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
            if (Math.abs(area) < 1e-6f) continue;
            float tuv = Math.abs(uvArea(uv, a, b, c));
            float lodP = 0.5f * (float) (Math.log(Math.max(1e-12, tuv * paint.ws[0] * paint.hs[0] / Math.abs(area))) / Math.log(2));
            float lodF = fx == null ? 0f : lodP - (float) (Math.log(paint.ws[0] / (float) fx.ws[0]) / Math.log(2));
            int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
            int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
            int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
            int maxY = Math.min(h - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
            for (int py = minY; py <= maxY; py++) {
                for (int px = minX; px <= maxX; px++) {
                    float cx = px + 0.5f, cy = py + 0.5f;
                    float b0 = ((x1 - cx) * (y2 - cy) - (x2 - cx) * (y1 - cy)) / area;
                    float b1 = ((x2 - cx) * (y0 - cy) - (x0 - cx) * (y2 - cy)) / area;
                    float b2 = 1f - b0 - b1;
                    if (b0 < 0f || b1 < 0f || b2 < 0f) continue;
                    float u = b0 * uv[2 * a] + b1 * uv[2 * b] + b2 * uv[2 * c];
                    float v = b0 * uv[2 * a + 1] + b1 * uv[2 * b + 1] + b2 * uv[2 * c + 1];
                    paint.sample(u, v, lodP, s);
                    if (fx != null) {
                        fx.sample(u, v, lodF, s2); // straight alpha: red is the phase
                        float tw = 0.5f + 0.5f * (float) Math.sin(phase + s2[0] * 6.2832f);
                        tw *= tw;
                        tw *= tw;
                        tw *= tw;
                        float add = s2[3] * tw * gain;
                        s[0] += add;
                        s[1] += add * 0.97f;
                        s[2] += add * 0.9f;
                    }
                    blend(px, py, s[0] * fade, s[1] * fade, s[2] * fade, s[3] * fade);
                }
            }
        }
    }

    private static int[] toInts(short[] t) {
        int[] o = new int[t.length];
        for (int i = 0; i < t.length; i++) o[i] = t[i] & 0xFFFF;
        return o;
    }

    private static float sArea(float[] lm, int a, int b, int c) {
        return (lm[2 * b] - lm[2 * a]) * (lm[2 * c + 1] - lm[2 * a + 1]) - (lm[2 * c] - lm[2 * a]) * (lm[2 * b + 1] - lm[2 * a + 1]);
    }

    private static float uvArea(float[] uv, int a, int b, int c) {
        return (uv[2 * b] - uv[2 * a]) * (uv[2 * c + 1] - uv[2 * a + 1]) - (uv[2 * c] - uv[2 * a]) * (uv[2 * b + 1] - uv[2 * a + 1]);
    }
}
