package com.facebeauty;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;

/**
 * The live panel's strength slider: thin track, filled in the accent colour up to the thumb (from
 * the centre for two-way effects), and a value bubble above the thumb while it is dragged.
 */
final class LiveSlider extends View {

    interface Listener {
        /** {@code v} is 0..1, or -1..1 when two-way. */
        void onValue(float v);
    }

    static final int ACCENT = 0xFFD21F3C;
    private static final int TRACK = 0x80FFFFFF;
    private static final long BUBBLE_LINGER_MS = 700;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bubble = new Path();
    private final float density;
    private float value;
    private boolean bipolar;
    private boolean dragging;
    private long bubbleUntil;
    private Listener listener;

    LiveSlider(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11, getResources().getDisplayMetrics()));
        text.setTypeface(Typeface.DEFAULT_BOLD);
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** Sets the value without notifying the listener. */
    void setValue(float v, boolean twoWay) {
        bipolar = twoWay;
        value = clamp(v);
        invalidate();
    }

    private float clamp(float v) {
        return Math.max(bipolar ? -1f : 0f, Math.min(1f, v));
    }

    private float left() {
        return getPaddingLeft() + 10 * density;
    }

    private float right() {
        return getWidth() - getPaddingRight() - 10 * density;
    }

    private float trackY() {
        return getHeight() - 14 * density;
    }

    private float xOf(float v) {
        float t = bipolar ? (v + 1f) * 0.5f : v;
        return left() + (right() - left()) * t;
    }

    @Override
    protected void onDraw(Canvas c) {
        float y = trackY();
        float x0 = left(), x1 = right();
        float x = xOf(value);
        float from = bipolar ? xOf(0f) : x0;

        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2f * density);
        paint.setColor(TRACK);
        c.drawLine(x0, y, x1, y, paint);
        paint.setColor(ACCENT);
        c.drawLine(Math.min(from, x), y, Math.max(from, x), y, paint);
        if (bipolar) c.drawCircle(from, y, 2.5f * density, paint);
        c.drawCircle(x, y, 8f * density, paint);

        if (dragging || System.currentTimeMillis() < bubbleUntil) {
            // Teardrop bubble with the value, pointing at the thumb.
            float r = 13f * density;
            float cy = y - 8f * density - 6f * density - r;
            bubble.reset();
            bubble.addCircle(x, cy, r, Path.Direction.CW);
            bubble.moveTo(x - r * 0.55f, cy + r * 0.8f);
            bubble.lineTo(x, cy + r + 6f * density);
            bubble.lineTo(x + r * 0.55f, cy + r * 0.8f);
            bubble.close();
            c.drawPath(bubble, paint);
            String s = String.valueOf(Math.round(value * 100f));
            c.drawText(s, x, cy - (text.descent() + text.ascent()) / 2f, text);
            if (!dragging) postInvalidateDelayed(BUBBLE_LINGER_MS);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Only grab touches near the track, so the preview above stays usable.
                if (e.getY() < trackY() - 24f * density) return false;
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                track(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) track(e.getX());
                return dragging;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                bubbleUntil = System.currentTimeMillis() + BUBBLE_LINGER_MS;
                invalidate();
                return true;
            default:
                return dragging;
        }
    }

    private void track(float px) {
        float t = (px - left()) / Math.max(1f, right() - left());
        t = Math.max(0f, Math.min(1f, t));
        float v = bipolar ? t * 2f - 1f : t;
        v = Math.round(v * 100f) / 100f;
        if (v != value) {
            value = v;
            if (listener != null) listener.onValue(v);
        }
        invalidate();
    }
}
