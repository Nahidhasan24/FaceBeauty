package com.facebeauty;

import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/** {@link StickerBrush} on an {@link android.graphics.Canvas} (software bitmap canvas). */
final class CanvasBrush implements StickerBrush {

    private final Canvas canvas;
    private final Path path = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private final Matrix ctm = new Matrix();
    private final Matrix toDevice = new Matrix();
    private final Path scaled = new Path();
    private final float[] m9 = new float[9];
    /** Blur radius in current units (0 = sharp); applied per draw, see {@link #draw}. */
    private float blur;

    CanvasBrush(Canvas canvas) {
        this.canvas = canvas;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public void save() {
        canvas.save();
    }

    @Override
    public void restore() {
        canvas.restore();
    }

    @Override
    public void translate(float dx, float dy) {
        canvas.translate(dx, dy);
    }

    @Override
    public void rotate(float degrees) {
        canvas.rotate(degrees);
    }

    @Override
    public void scale(float sx, float sy) {
        canvas.scale(sx, sy);
    }

    @Override
    public void concat(float a, float b, float c, float d, float tx, float ty) {
        matrix.setValues(new float[]{a, c, tx, b, d, ty, 0f, 0f, 1f});
        canvas.concat(matrix);
    }

    @Override
    public void clip(float left, float top, float right, float bottom) {
        canvas.clipRect(left, top, right, bottom);
    }

    @Override
    public void begin() {
        path.reset();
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
        path.cubicTo(x1, y1, x2, y2, x3, y3);
    }

    @Override
    public void close() {
        path.close();
    }

    @Override
    public void oval(float cx, float cy, float rx, float ry) {
        rect.set(cx - rx, cy - ry, cx + rx, cy + ry);
        path.addOval(rect, Path.Direction.CW);
    }

    @Override
    public void roundRect(float left, float top, float right, float bottom, float radius) {
        rect.set(left, top, right, bottom);
        path.addRoundRect(rect, radius, radius, Path.Direction.CW);
    }

    @Override
    public void solid(int color) {
        paint.setShader(null);
        paint.setColor(color);
    }

    @Override
    public void linear(float x0, float y0, float x1, float y1, int[] colors, float[] stops) {
        paint.setColor(0xFF000000);
        paint.setShader(new LinearGradient(x0, y0, x1, y1, colors, stops, Shader.TileMode.CLAMP));
    }

    @Override
    public void radial(float cx, float cy, float radius, int[] colors, float[] stops) {
        paint.setColor(0xFF000000);
        paint.setShader(new RadialGradient(cx, cy, Math.max(1e-3f, radius), colors, stops, Shader.TileMode.CLAMP));
    }

    @Override
    public void blur(float radius) {
        blur = Math.max(0f, radius);
    }

    @Override
    public void fill() {
        paint.setStyle(Paint.Style.FILL);
        draw(0f);
    }

    @Override
    public void stroke(float width) {
        paint.setStyle(Paint.Style.STROKE);
        draw(width);
    }

    /**
     * Android turns a BlurMaskFilter radius into sigma = 0.57735 r + 0.5 in the canvas's own
     * units, and only then applies the canvas matrix. The face paint draws in UV units on a canvas
     * scaled by 512-1024, so even a hairline blur became a sigma of 256+ pixels and the mark
     * vanished (freckles, flag, whiskers). Blurred shapes are therefore drawn with the scale taken
     * out of the matrix: the radius is then in pixels (sigma = 0.57735 r k + 0.5 px, the same as
     * the java.awt preview brush) whatever the canvas scale.
     */
    private void draw(float width) {
        if (blur <= 0f) {
            paint.setMaskFilter(null);
            paint.setStrokeWidth(width);
            canvas.drawPath(path, paint);
            return;
        }
        //noinspection deprecation: a software bitmap canvas, where getMatrix is exact
        canvas.getMatrix(ctm);
        ctm.getValues(m9);
        float k = (float) Math.sqrt(Math.abs(m9[Matrix.MSCALE_X] * m9[Matrix.MSCALE_Y]
                - m9[Matrix.MSKEW_X] * m9[Matrix.MSKEW_Y]));
        if (!(k > 0f) || Float.isInfinite(k)) k = 1f;
        toDevice.setScale(k, k);
        path.transform(toDevice, scaled);
        Shader shader = paint.getShader();
        if (shader != null) shader.setLocalMatrix(toDevice);
        paint.setMaskFilter(new BlurMaskFilter(blur * k, BlurMaskFilter.Blur.NORMAL));
        paint.setStrokeWidth(width * k);
        canvas.save();
        canvas.scale(1f / k, 1f / k);
        canvas.drawPath(scaled, paint);
        canvas.restore();
        paint.setMaskFilter(null);
        if (shader != null) shader.setLocalMatrix(null);
    }
}
