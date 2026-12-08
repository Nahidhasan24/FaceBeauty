package com.facebeauty;

/**
 * The few vector-drawing calls the sticker art needs (paths, solid and gradient fills, strokes,
 * soft blur, transforms). The art is written once against this interface: the library draws it
 * with {@link android.graphics.Canvas} ({@link CanvasBrush}); a JVM test can draw the very same art
 * with java.awt to preview it off-device. No image files are involved anywhere.
 *
 * <p>Usage: build a path ({@link #begin}, moveTo/lineTo/..., or the shape helpers), choose a paint
 * ({@link #solid}, {@link #linear}, {@link #radial}, optionally {@link #blur}), then
 * {@link #fill} and/or {@link #stroke}. The path stays until the next {@link #begin}. Colours are
 * 0xAARRGGBB; y grows downward.
 */
interface StickerBrush {

    void save();

    void restore();

    void translate(float dx, float dy);

    /** Degrees, clockwise (y down). */
    void rotate(float degrees);

    void scale(float sx, float sy);

    /** Pre-multiplies the affine transform (x, y) -> (a x + c y + tx, b x + d y + ty). */
    void concat(float a, float b, float c, float d, float tx, float ty);

    /** Clips to the rectangle (until the matching {@link #restore}). */
    void clip(float left, float top, float right, float bottom);

    /** Starts a new, empty path. */
    void begin();

    void moveTo(float x, float y);

    void lineTo(float x, float y);

    void quadTo(float x1, float y1, float x2, float y2);

    void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3);

    void close();

    /** Adds a closed ellipse to the path. */
    void oval(float cx, float cy, float rx, float ry);

    /** Adds a closed rounded rectangle to the path. */
    void roundRect(float left, float top, float right, float bottom, float radius);

    /** Plain colour paint. */
    void solid(int color);

    /** Linear gradient from (x0, y0) to (x1, y1), clamped. {@code stops} may be null (even). */
    void linear(float x0, float y0, float x1, float y1, int[] colors, float[] stops);

    /** Radial gradient, clamped. {@code stops} may be null (even). */
    void radial(float cx, float cy, float radius, int[] colors, float[] stops);

    /** Gaussian-like softening of the next fills/strokes, in current units (0 = sharp). */
    void blur(float radius);

    void fill();

    /** Strokes the path with round caps and joins. */
    void stroke(float width);

    // ------------------------------------------------------------ helpers built on the above

    default void circle(float cx, float cy, float r) {
        oval(cx, cy, r, r);
    }

    default void solidFill(int color) {
        solid(color);
        fill();
    }

    default void solidStroke(int color, float width) {
        solid(color);
        stroke(width);
    }
}
