package com.facebeauty;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.Paint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;

/** {@link StickerBrush} on java.awt, so tests can draw (and preview) the sticker art on the JVM. */
final class AwtBrush implements StickerBrush {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private final BufferedImage image;
    private final Graphics2D g;
    private final Deque<Object[]> stack = new ArrayDeque<>();
    private Path2D.Float path = new Path2D.Float();
    private Paint paint = Color.BLACK;
    private float blur;

    AwtBrush(BufferedImage image) {
        this.image = image;
        g = image.createGraphics();
        hints(g);
    }

    private static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
    }

    @Override
    public void save() {
        stack.push(new Object[]{g.getTransform(), g.getClip()});
    }

    @Override
    public void restore() {
        Object[] s = stack.pop();
        // Clip is stored in user space of the saved transform: restore transform first.
        g.setTransform((AffineTransform) s[0]);
        g.setClip((Shape) s[1]);
    }

    @Override
    public void translate(float dx, float dy) {
        g.translate(dx, dy);
    }

    @Override
    public void rotate(float degrees) {
        g.rotate(Math.toRadians(degrees));
    }

    @Override
    public void scale(float sx, float sy) {
        g.scale(sx, sy);
    }

    @Override
    public void concat(float a, float b, float c, float d, float tx, float ty) {
        g.transform(new AffineTransform(a, b, c, d, tx, ty));
    }

    @Override
    public void clip(float left, float top, float right, float bottom) {
        g.clip(new Rectangle2D.Float(left, top, right - left, bottom - top));
    }

    @Override
    public void begin() {
        path = new Path2D.Float();
    }

    @Override
    public void moveTo(float x, float y) {
        path.moveTo(x, y);
    }

    @Override
    public void lineTo(float x, float y) {
        path.lineTo(x, y);
    }

    @Override
    public void quadTo(float x1, float y1, float x2, float y2) {
        path.quadTo(x1, y1, x2, y2);
    }

    @Override
    public void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
        path.curveTo(x1, y1, x2, y2, x3, y3);
    }

    @Override
    public void close() {
        path.closePath();
    }

    @Override
    public void oval(float cx, float cy, float rx, float ry) {
        path.append(new Ellipse2D.Float(cx - rx, cy - ry, 2 * rx, 2 * ry), false);
    }

    @Override
    public void roundRect(float left, float top, float right, float bottom, float radius) {
        path.append(new RoundRectangle2D.Float(left, top, right - left, bottom - top, 2 * radius, 2 * radius), false);
    }

    @Override
    public void solid(int color) {
        paint = new Color(color, true);
    }

    @Override
    public void linear(float x0, float y0, float x1, float y1, int[] colors, float[] stops) {
        if (x0 == x1 && y0 == y1) y1 += 1e-3f;
        paint = new LinearGradientPaint(new Point2D.Float(x0, y0), new Point2D.Float(x1, y1),
                fractions(colors.length, stops), awt(colors));
    }

    @Override
    public void radial(float cx, float cy, float radius, int[] colors, float[] stops) {
        paint = new RadialGradientPaint(new Point2D.Float(cx, cy), Math.max(1e-4f, radius),
                fractions(colors.length, stops), awt(colors));
    }

    @Override
    public void blur(float radius) {
        blur = radius;
    }

    @Override
    public void fill() {
        draw(path, false, 0f);
    }

    @Override
    public void stroke(float width) {
        draw(path, true, width);
    }

    private void draw(Shape shape, boolean stroke, float width) {
        if (blur <= 0f) {
            g.setPaint(paint);
            if (stroke) {
                g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(shape);
            } else {
                g.fill(shape);
            }
            return;
        }
        // Blur like Android's BlurMaskFilter: draw into a layer around the shape, Gaussian blur
        // it, composite it.
        AffineTransform t = g.getTransform();
        double scale = Math.sqrt(Math.abs(t.getDeterminant()));
        float sigma = (float) (blur * scale * 0.57735 + 0.5);
        int pad = (int) Math.ceil(sigma * 3 + width * scale + 2);
        Rectangle2D dev = t.createTransformedShape(shape).getBounds2D();
        int x0 = Math.max(0, (int) Math.floor(dev.getMinX()) - pad);
        int y0 = Math.max(0, (int) Math.floor(dev.getMinY()) - pad);
        int x1 = Math.min(image.getWidth(), (int) Math.ceil(dev.getMaxX()) + pad);
        int y1 = Math.min(image.getHeight(), (int) Math.ceil(dev.getMaxY()) + pad);
        if (x1 <= x0 || y1 <= y0) return;
        BufferedImage layer = new BufferedImage(x1 - x0, y1 - y0, BufferedImage.TYPE_INT_ARGB);
        Graphics2D lg = layer.createGraphics();
        hints(lg);
        AffineTransform lt = AffineTransform.getTranslateInstance(-x0, -y0);
        lt.concatenate(t);
        lg.setTransform(lt);
        lg.setPaint(paint);
        if (stroke) {
            lg.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            lg.draw(shape);
        } else {
            lg.fill(shape);
        }
        lg.dispose();
        gaussian(layer, sigma);
        g.setTransform(new AffineTransform());
        g.setComposite(AlphaComposite.SrcOver);
        g.drawImage(layer, x0, y0, null);
        g.setTransform(t);
    }

    private static void gaussian(BufferedImage img, float sigma) {
        int w = img.getWidth(), h = img.getHeight();
        int r = Math.max(1, (int) Math.ceil(sigma * 3));
        float[] k = new float[2 * r + 1];
        float sum = 0f;
        for (int i = -r; i <= r; i++) sum += k[i + r] = (float) Math.exp(-i * i / (2.0 * sigma * sigma));
        for (int i = 0; i < k.length; i++) k[i] /= sum;
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        float[][] ch = new float[4][w * h];
        for (int i = 0; i < w * h; i++) {
            int c = px[i];
            float a = (c >>> 24) / 255f;
            ch[0][i] = (c >>> 24);
            ch[1][i] = ((c >> 16) & 0xFF) * a; // premultiply
            ch[2][i] = ((c >> 8) & 0xFF) * a;
            ch[3][i] = (c & 0xFF) * a;
        }
        float[] tmp = new float[w * h];
        for (float[] c : ch) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float s = 0f;
                    for (int i = -r; i <= r; i++) s += c[y * w + Math.min(w - 1, Math.max(0, x + i))] * k[i + r];
                    tmp[y * w + x] = s;
                }
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float s = 0f;
                    for (int i = -r; i <= r; i++) s += tmp[Math.min(h - 1, Math.max(0, y + i)) * w + x] * k[i + r];
                    c[y * w + x] = s;
                }
            }
        }
        for (int i = 0; i < w * h; i++) {
            float a = ch[0][i];
            int ai = Math.round(Math.min(255f, a));
            float inv = a > 0.5f ? 255f / a : 0f;
            int rr = Math.round(Math.min(255f, ch[1][i] * inv));
            int gg = Math.round(Math.min(255f, ch[2][i] * inv));
            int bb = Math.round(Math.min(255f, ch[3][i] * inv));
            px[i] = (ai << 24) | (rr << 16) | (gg << 8) | bb;
        }
        img.setRGB(0, 0, w, h, px, 0, w);
    }

    private static float[] fractions(int n, float[] stops) {
        float[] f = new float[n];
        for (int i = 0; i < n; i++) f[i] = stops != null ? stops[i] : i / (float) (n - 1);
        // AWT needs strictly increasing fractions.
        for (int i = 1; i < n; i++) if (f[i] <= f[i - 1]) f[i] = Math.min(1f, f[i - 1] + 1e-4f);
        return f;
    }

    private static Color[] awt(int[] colors) {
        Color[] c = new Color[colors.length];
        for (int i = 0; i < colors.length; i++) c[i] = new Color(colors[i], true);
        return c;
    }

    void dispose() {
        g.dispose();
    }
}
