package com.facebeauty;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.opengl.GLES20;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Measurement aid (testing only, slow): how far the landmarks each drawn frame used are from
 * where the face really is in that frame. Every few drawn frames the input frame is read back and
 * an independent full-resolution detection (IMAGE mode, no smoothing, no tracking) is run on it
 * off the render path; per region (lips, brows, eyes, face outline) the mean distance between
 * used and detected landmarks is recorded, in px and as a share of the inter-ocular distance
 * (IOD), so results compare across face sizes. Each row also has how visible the effects were
 * on that frame ({@code presence}, 0-1): a frame drawn with no landmarks still gets a row when
 * the independent detection finds a face (errors NaN, presence 0), so hidden frames can be told
 * apart from frames where makeup sat in the wrong place. Rows are collected with {@link #takeRows}.
 */
final class TruthProbe {

    private static final String TAG = "FaceBeautyTruth";
    static final String HEADER = "ts_ms,iod_px,speed_iod_s,lips,brows,eyes,oval,lips_px,brows_px,eyes_px,oval_px,presence";

    private static final int[] LIPS = concat(FaceRegions.LIPS_OUTER, FaceRegions.LIPS_INNER);
    private static final int[] BROWS = concat(concat(FaceRegions.LEFT_BROW_UPPER, FaceRegions.LEFT_BROW_LOWER),
            concat(FaceRegions.RIGHT_BROW_UPPER, FaceRegions.RIGHT_BROW_LOWER));
    private static final int[] EYES = concat(FaceRegions.LEFT_EYE, FaceRegions.RIGHT_EYE);
    private static final int[] OVAL = FaceRegions.FACE_OVAL;

    private final LandmarkDetector detector;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "FaceTruth"));
    private final int every;
    private volatile boolean busy;
    private int counter;
    private ByteBuffer pixels;
    private final StringBuilder rows = new StringBuilder();
    private float[] lastTruth;
    private long lastTs;

    TruthProbe(Context context, BeautyConfig config, int every) throws java.io.IOException {
        BeautyConfig c = new BeautyConfig();
        c.modelAssetPath = config.modelAssetPath;
        detector = new LandmarkDetector(context.getApplicationContext(), c, false, 1);
        this.every = Math.max(1, every);
    }

    /**
     * GL thread, right after a frame was drawn from {@code framebuffer} (upright, v up), with the
     * landmarks it used ({@code null} or empty when none) and how visible the effects were (0-1).
     */
    void onDrawn(int framebuffer, int w, int h, long timestampNs, FaceFrame used, float presence) {
        if (busy) return;
        if (++counter % every != 0) return;
        boolean hasFace = used != null && used.faces.length > 0 && used.faces[0] != null;
        int bytes = w * h * 4;
        if (pixels == null || pixels.capacity() < bytes) {
            pixels = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        }
        pixels.clear();
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        float[] usedLm = hasFace ? used.faces[0].clone() : null;
        float shown = hasFace ? presence : 0f;
        busy = true;
        worker.execute(() -> {
            try {
                measure(w, h, timestampNs, usedLm, shown);
            } catch (Throwable t) {
                Log.w(TAG, "probe failed", t);
            } finally {
                busy = false;
            }
        });
    }

    private void measure(int w, int h, long ts, float[] used, float presence) {
        Bitmap raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        pixels.rewind();
        raw.copyPixelsFromBuffer(pixels);
        // GL rows come bottom first: flip to top-left origin.
        Bitmap up = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Matrix m = new Matrix();
        m.setScale(1f, -1f, 0f, h / 2f);
        new Canvas(up).drawBitmap(raw, m, null);
        raw.recycle();
        float[][] found = detector.detect(up, 0);
        up.recycle();
        if (found.length == 0 || found[0] == null) return;
        if (used != null && found[0].length < used.length) return;
        float[] t = found[0];
        float iod = dist(center(t, FaceRegions.LEFT_EYE, w, h), center(t, FaceRegions.RIGHT_EYE, w, h));
        if (iod < 8f) return;
        float speed = Float.NaN;
        if (lastTruth != null && ts - lastTs > 0 && ts - lastTs < 700_000_000L) {
            float shift = 0f;
            for (int i = 0; i < OVAL.length; i++) {
                int k = OVAL[i];
                shift += (float) Math.hypot((t[2 * k] - lastTruth[2 * k]) * w, (t[2 * k + 1] - lastTruth[2 * k + 1]) * h);
            }
            speed = shift / OVAL.length / iod / ((ts - lastTs) / 1e9f);
        }
        lastTruth = t;
        lastTs = ts;
        float lips = err(used, t, LIPS, w, h), brows = err(used, t, BROWS, w, h);
        float eyes = err(used, t, EYES, w, h), oval = err(used, t, OVAL, w, h);
        String row = String.format(Locale.US, "%d,%.1f,%.3f,%.4f,%.4f,%.4f,%.4f,%.2f,%.2f,%.2f,%.2f,%.2f",
                ts / 1_000_000L, iod, speed, lips / iod, brows / iod, eyes / iod, oval / iod, lips, brows, eyes, oval,
                presence);
        synchronized (rows) {
            rows.append(row).append('\n');
        }
    }

    /** CSV rows (see {@link #HEADER}) measured since the last call. Any thread. */
    String takeRows() {
        synchronized (rows) {
            String s = rows.toString();
            rows.setLength(0);
            return s;
        }
    }

    void release() {
        worker.execute(detector::close);
        worker.shutdown();
    }

    private static float err(float[] a, float[] b, int[] idx, int w, int h) {
        if (a == null) return Float.NaN;
        float sum = 0f;
        for (int k : idx) sum += (float) Math.hypot((a[2 * k] - b[2 * k]) * w, (a[2 * k + 1] - b[2 * k + 1]) * h);
        return sum / idx.length;
    }

    private static float[] center(float[] lm, int[] idx, int w, int h) {
        float x = 0f, y = 0f;
        for (int k : idx) {
            x += lm[2 * k] * w;
            y += lm[2 * k + 1] * h;
        }
        return new float[]{x / idx.length, y / idx.length};
    }

    private static float dist(float[] a, float[] b) {
        return (float) Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    private static int[] concat(int[] a, int[] b) {
        int[] r = new int[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}
