package com.facebeauty;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * A {@link StickerBrush} that draws nothing and records the device-space bounds of everything that
 * would be painted (curves sampled, stroke width and blur radius included). Lets
 * pure JVM tests check that procedural art stays inside its atlas cell.
 */
final class BoundsBrush implements StickerBrush {

    /** Current affine transform: x' = a x + c y + e, y' = b x + d y + f. */
    private float a = 1, b, c, d = 1, e, f;
    private final Deque<float[]> stack = new ArrayDeque<>();
    private float[] pts = new float[256];
    private int n;
    private float blur;
    int draws;
    float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;

    @Override
    public void save() {
        stack.push(new float[]{a, b, c, d, e, f});
    }

    @Override
    public void restore() {
        float[] s = stack.pop();
        a = s[0];
        b = s[1];
        c = s[2];
        d = s[3];
        e = s[4];
        f = s[5];
    }

    @Override
    public void translate(float dx, float dy) {
        concat(1, 0, 0, 1, dx, dy);
    }

    @Override
    public void rotate(float degrees) {
        double r = Math.toRadians(degrees);
        float cs = (float) Math.cos(r), sn = (float) Math.sin(r);
        concat(cs, sn, -sn, cs, 0, 0);
    }

    @Override
    public void scale(float sx, float sy) {
        concat(sx, 0, 0, sy, 0, 0);
    }

    @Override
    public void concat(float a2, float b2, float c2, float d2, float tx, float ty) {
        float na = a * a2 + c * b2, nb = b * a2 + d * b2;
        float nc = a * c2 + c * d2, nd = b * c2 + d * d2;
        float ne = a * tx + c * ty + e, nf = b * tx + d * ty + f;
        a = na;
        b = nb;
        c = nc;
        d = nd;
        e = ne;
        f = nf;
    }

    @Override
    public void clip(float left, float top, float right, float bottom) {
        // Not applied: the point is to find art that a clip would cut.
    }

    @Override
    public void begin() {
        n = 0;
    }

    /** Current point, in local units. */
    private float lx, ly;

    private void add(float x, float y) {
        lx = x;
        ly = y;
        if (n + 2 > pts.length) pts = java.util.Arrays.copyOf(pts, pts.length * 2);
        pts[n++] = a * x + c * y + e;
        pts[n++] = b * x + d * y + f;
    }

    @Override
    public void moveTo(float x, float y) {
        add(x, y);
    }

    @Override
    public void lineTo(float x, float y) {
        add(x, y);
    }

    @Override
    public void quadTo(float x1, float y1, float x2, float y2) {
        // Points on the curve (not the control point), so the bounds are tight.
        float x0 = lx, y0 = ly;
        for (int i = 1; i <= 8; i++) {
            float t = i / 8f, u = 1f - t;
            add(u * u * x0 + 2 * u * t * x1 + t * t * x2, u * u * y0 + 2 * u * t * y1 + t * t * y2);
        }
    }

    @Override
    public void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
        float x0 = lx, y0 = ly;
        for (int i = 1; i <= 12; i++) {
            float t = i / 12f, u = 1f - t;
            float a0 = u * u * u, a1 = 3 * u * u * t, a2 = 3 * u * t * t, a3 = t * t * t;
            add(a0 * x0 + a1 * x1 + a2 * x2 + a3 * x3, a0 * y0 + a1 * y1 + a2 * y2 + a3 * y3);
        }
    }

    @Override
    public void close() {
    }

    @Override
    public void oval(float cx, float cy, float rx, float ry) {
        for (int i = 0; i < 16; i++) {
            double t = i * Math.PI / 8;
            add(cx + rx * (float) Math.cos(t), cy + ry * (float) Math.sin(t));
        }
    }

    @Override
    public void roundRect(float left, float top, float right, float bottom, float radius) {
        add(left, top);
        add(right, top);
        add(left, bottom);
        add(right, bottom);
    }

    @Override
    public void solid(int color) {
    }

    @Override
    public void linear(float x0, float y0, float x1, float y1, int[] colors, float[] stops) {
    }

    @Override
    public void radial(float cx, float cy, float radius, int[] colors, float[] stops) {
    }

    @Override
    public void blur(float radius) {
        blur = radius;
    }

    @Override
    public void fill() {
        record(0f);
    }

    @Override
    public void stroke(float width) {
        record(width * 0.5f);
    }

    private void record(float grow) {
        if (n == 0) return;
        draws++;
        float scale = (float) Math.sqrt(Math.abs(a * d - b * c));
        float g = (grow + blur) * scale;
        for (int i = 0; i < n; i += 2) {
            minX = Math.min(minX, pts[i] - g);
            maxX = Math.max(maxX, pts[i] + g);
            minY = Math.min(minY, pts[i + 1] - g);
            maxY = Math.max(maxY, pts[i + 1] + g);
        }
    }
}
