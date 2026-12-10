package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FlowTrackerTest {

    private static final int W = 144;
    private static final int H = 256;
    private static final long PERIOD = 33_333_333L;
    private static final FlowTestImages TEX = new FlowTestImages(11, 3f, 500);
    /** Face landmarks (normalized) on the unmoved texture. */
    private static final float[] FACE = SyntheticFace.make(0f, 0f, 0.6f, 0.5f, 0.5f, W, H, false);

    private static long ts(int frame) {
        return 1_000_000_000L + frame * PERIOD;
    }

    /** Frame {@code f} with the texture shifted by (vx, vy) px per frame. */
    private static byte[] frame(int f, float vx, float vy) {
        return TEX.render(W, H, vx * f, vy * f, 0f, 1f);
    }

    /** The face as it is in frame {@code f}, shifted by {@code biasPx} luma px to the right. */
    private static FaceFrame detection(int f, float vx, float vy, float biasPx) {
        float[] lm = FACE.clone();
        for (int i = 0; i < lm.length; i += 2) {
            lm[i] += (vx * f + biasPx) / W;
            lm[i + 1] += vy * f / H;
        }
        return new FaceFrame(new float[][]{lm}, ts(f));
    }

    /** Largest distance, in luma px, between landmarks and the true face of frame f. */
    private static float maxError(float[] lm, int f, float vx, float vy) {
        float worst = 0f;
        for (int i = 0; i < 468; i++) {
            float dx = (lm[2 * i] - FACE[2 * i]) * W - vx * f;
            float dy = (lm[2 * i + 1] - FACE[2 * i + 1]) * H - vy * f;
            worst = Math.max(worst, (float) Math.hypot(dx, dy));
        }
        return worst;
    }

    @Test
    public void tracksMovingFaceFromLateDetections() {
        float vx = 1.6f, vy = -0.9f; // luma px per frame: about 8 px/frame at 720p
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        int latency = 3; // a detection for frame k arrives when frame k + 3 is drawn
        float worst = 0f;
        for (int f = 0; f < 40; f++) {
            if (f >= latency && (f - latency) % 2 == 0) t.onDetection(detection(f - latency, vx, vy, 0f));
            if (f >= 8) {
                // The preview draws frame f - 1 now.
                assertEquals(1, t.get(ts(f - 1), out));
                worst = Math.max(worst, maxError(out[0], f - 1, vx, vy));
            }
            t.onFrame(ts(f), frame(f, vx, vy), W, H);
        }
        // Holding the newest detection instead would be 3-4 frames x 1.8 px = 6-7 px off.
        assertTrue("max error " + worst, worst < 0.6f);
    }

    @Test
    public void newDetectionIsBlendedInWithoutAJump() {
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        t.onFrame(ts(0), frame(0, 0, 0), W, H);
        t.onDetection(detection(0, 0, 0, 0f));
        for (int f = 1; f <= 8; f++) t.onFrame(ts(f), frame(f, 0, 0), W, H);
        assertEquals(1, t.get(ts(8), out));
        float before = meanShiftX(out[0]);
        assertEquals(0f, before, 0.05f);
        // A detection for frame 5 that sits 2 px to the right of the tracked landmarks.
        t.onDetection(detection(5, 0, 0, 2f));
        float[] shown = new float[8];
        t.get(ts(8), out);
        shown[0] = meanShiftX(out[0]);
        for (int k = 1; k < shown.length; k++) {
            t.onFrame(ts(8 + k), frame(8 + k, 0, 0), W, H);
            t.get(ts(8 + k), out);
            shown[k] = meanShiftX(out[0]);
        }
        // GAIN of the gap is closed per frame: 1, 1.5, 1.75 ... px, never more than half at once.
        float g = FlowTracker.GAIN;
        float expected = 0f;
        for (int k = 0; k < shown.length; k++) {
            expected += g * (2f - expected);
            assertEquals("frame " + k, expected, shown[k], 0.1f);
        }
        assertEquals(2f, shown[shown.length - 1], 0.05f);
    }

    /** Mean distance, luma px, of the given landmarks from the unmoved face. */
    private static float meanError(float[] lm, int[] idx) {
        double s = 0;
        for (int i : idx) s += Math.hypot((lm[2 * i] - FACE[2 * i]) * W, (lm[2 * i + 1] - FACE[2 * i + 1]) * H);
        return (float) (s / idx.length);
    }

    /** Mean x offset of the landmarks from the true (unmoved) face, luma px. */
    private static float meanShiftX(float[] lm) {
        double s = 0;
        for (int i = 0; i < 468; i++) s += (lm[2 * i] - FACE[2 * i]) * W;
        return (float) (s / 468);
    }

    /** A textured "hand" (another texture) covering {@code rect} {x0, y0, x1, y1}, shifted by dx. */
    private static final FlowTestImages HAND = new FlowTestImages(99, 3f, 500);

    private static byte[] withHand(byte[] img, float[] rect, float dx) {
        byte[] hand = HAND.render(W, H, dx, 0f, 0f, 1f);
        byte[] out = img.clone();
        for (int y = (int) rect[1]; y < (int) rect[3]; y++) {
            for (int x = (int) (rect[0] + dx); x < (int) (rect[2] + dx); x++) {
                if (x >= 0 && x < W) out[y * W + x] = hand[y * W + x];
            }
        }
        return out;
    }

    @Test
    public void handPassingOverTheFaceDoesNotDragTheLandmarks() {
        // The face holds still; a hand covering the lower-left third of it sweeps right at
        // 6 luma px per frame (30 px at 720p: a quick gesture). Detections come every other
        // frame, 2 frames late, and are exact (the landmark model is not fooled by the hand).
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        float x0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y0 = Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (int i = 0; i < 468; i++) {
            x0 = Math.min(x0, FACE[2 * i] * W);
            x1 = Math.max(x1, FACE[2 * i] * W);
            y0 = Math.min(y0, FACE[2 * i + 1] * H);
            y1 = Math.max(y1, FACE[2 * i + 1] * H);
        }
        float[] hand = {x0 - 20, y0 + 0.55f * (y1 - y0), x0 + 0.35f * (x1 - x0), y1 + 5};
        float worst = 0f;
        for (int f = 0; f < 24; f++) {
            if (f >= 2 && f % 2 == 0) t.onDetection(detection(f - 2, 0, 0, 0f));
            if (f >= 6) {
                assertEquals(1, t.get(ts(f - 1), out));
                worst = Math.max(worst, meanError(out[0], FaceRegions.LIPS_OUTER));
            }
            byte[] img = frame(f, 0, 0);
            t.onFrame(ts(f), f >= 4 ? withHand(img, hand, 6f * (f - 4)) : img, W, H);
        }
        // Without outlier rejection the lips follow the hand: up to 9 px off between detections.
        assertTrue("lip error " + worst, worst < 0.5f);
    }

    @Test
    public void lostFaceReportsNoFaceUntilTheNextDetection() {
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        t.onFrame(ts(0), frame(0, 0, 0), W, H);
        t.onDetection(detection(0, 0, 0, 0f));
        for (int f = 1; f <= 3; f++) t.onFrame(ts(f), frame(f, 0, 0), W, H);
        assertEquals(1, t.get(ts(3), out));
        assertEquals(1f, t.confidence(ts(3)), 1e-3f);
        // A cut (an unrelated image): nearly every track fails.
        FlowTestImages other = new FlowTestImages(5, 3f, 500);
        t.onFrame(ts(4), other.render(W, H, 0, 0, 0, 1), W, H);
        assertEquals(0, t.get(ts(4), out));
        assertEquals(0f, t.confidence(ts(4)), 0f);
        t.onFrame(ts(5), other.render(W, H, 0, 0, 0, 1), W, H);
        assertEquals(0, t.get(ts(5), out));
        // The next detection brings the face back.
        t.onDetection(detection(5, 0, 0, 0f));
        assertEquals(1, t.get(ts(5), out));
        assertTrue(t.confidence(ts(5)) > 0.99f);
    }

    @Test
    public void briefDetectorDropoutIsHeld() {
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        t.onFrame(ts(0), frame(0, 0.5f, 0), W, H);
        t.onDetection(detection(0, 0.5f, 0, 0f));
        for (int f = 1; f <= 4; f++) t.onFrame(ts(f), frame(f, 0.5f, 0), W, H);
        // The model misses the (well-tracked) face once: tracking goes on.
        t.onDetection(new FaceFrame(new float[0][], ts(3)));
        assertEquals(1, t.get(ts(4), out));
        assertTrue(maxError(out[0], 4, 0.5f, 0) < 0.5f);
        // Still no face well after the last real detection: it is gone.
        int late = (int) (FlowTracker.HOLD_NS / PERIOD) + 2;
        for (int f = 5; f <= late; f++) t.onFrame(ts(f), frame(f, 0.5f, 0), W, H);
        t.onDetection(new FaceFrame(new float[0][], ts(late)));
        assertEquals(0, t.get(ts(late), out));
        assertEquals(0f, t.confidence(ts(late)), 0f);
    }

    @Test
    public void largeDisagreementIsCorrectedAtOnceAndLowersConfidence() {
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        t.onFrame(ts(0), frame(0, 0, 0), W, H);
        t.onDetection(detection(0, 0, 0, 0f));
        for (int f = 1; f <= 6; f++) t.onFrame(ts(f), frame(f, 0, 0), W, H);
        // A detection 15 luma px (well over SNAP_HI face widths) from the tracked face.
        t.onFrame(ts(7), frame(7, 0, 0), W, H);
        t.onDetection(detection(5, 0, 0, 15f));
        t.get(ts(7), out);
        assertEquals(15f, meanShiftX(out[0]), 0.2f);
        // The landmarks drawn just before (frame 6) were that far off: not trusted.
        t.onFrame(ts(8), frame(8, 0, 0), W, H);
        assertTrue(t.confidence(ts(8)) > 0.99f);
        assertTrue(FlowTracker.confidenceFor(1f, 0.1f) < 0.01f);
        assertTrue(FlowTracker.confidenceFor(0.2f, 0f) < 0.01f);
        assertEquals(1f, FlowTracker.confidenceFor(0.9f, 0.01f), 1e-6f);
    }

    @Test
    public void bookkeepingByTimestamp() {
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        // Nothing tracked before the first detection.
        t.onFrame(ts(0), frame(0, 0, 0), W, H);
        assertEquals(-1, t.get(ts(0), out));
        // A detection for a frame that has not arrived yet waits for it.
        t.onDetection(detection(1, 0, 0, 0f));
        assertEquals(-1, t.get(ts(0), out));
        t.onFrame(ts(1), frame(1, 0, 0), W, H);
        assertEquals(1, t.get(ts(1), out));
        // Unknown timestamps, repeated and out-of-order frames.
        assertEquals(-1, t.get(ts(1) + 1, out));
        t.onFrame(ts(1), frame(1, 0, 0), W, H);
        t.onFrame(ts(0), frame(0, 0, 0), W, H);
        assertEquals(ts(1), t.recentTimestamp(0));
        assertEquals(ts(0), t.recentTimestamp(1));
        assertEquals(Long.MIN_VALUE, t.recentTimestamp(2));
        for (int f = 2; f < 2 + FlowTracker.HISTORY; f++) t.onFrame(ts(f), frame(f, 0, 0), W, H);
        // Frames older than the history are gone; the newest are tracked.
        assertEquals(-1, t.get(ts(1), out));
        assertEquals(1, t.get(ts(1 + FlowTracker.HISTORY), out));
        // A detection older than the anchor is ignored; no face (long after the last detection,
        // so not a dropout) ends tracking: the frame is known to show no face.
        t.onDetection(detection(0, 0, 0, 5f));
        assertEquals(1, t.get(ts(1 + FlowTracker.HISTORY), out));
        t.onDetection(new FaceFrame(new float[0][], ts(1 + FlowTracker.HISTORY)));
        assertEquals(0, t.get(ts(1 + FlowTracker.HISTORY), out));
    }

    @Test
    public void stopsWithoutDetections() {
        FlowTracker t = new FlowTracker(1);
        float[][] out = new float[1][];
        t.onFrame(ts(0), frame(0, 0, 0), W, H);
        t.onDetection(detection(0, 0, 0, 0f));
        int frames = (int) (FlowTracker.MAX_ANCHOR_AGE_NS / PERIOD) + 2;
        for (int f = 1; f <= frames; f++) t.onFrame(ts(f), frame(f, 0, 0), W, H);
        assertEquals(0, t.get(ts(frames), out));
        // The next detection starts over.
        t.onDetection(detection(frames, 0, 0, 0f));
        assertEquals(1, t.get(ts(frames), out));
    }

    @Test
    public void tracksTwoFacesIndependently() {
        FlowTracker t = new FlowTracker(2);
        float[][] out = new float[2][];
        float[] left = SyntheticFace.make(0f, 0f, 0.3f, 0.3f, 0.3f, W, H, false);
        float[] right = SyntheticFace.make(0f, 10f, 0.3f, 0.7f, 0.7f, W, H, false);
        float v = 1.2f;
        for (int f = 0; f < 12; f++) {
            if (f == 3) {
                float[] a = left.clone(), b = right.clone();
                for (int i = 0; i < a.length; i += 2) {
                    a[i] += v * f / W;
                    b[i] += v * f / W;
                }
                t.onDetection(new FaceFrame(new float[][]{a, b}, ts(f)));
            }
            t.onFrame(ts(f), frame(f, v, 0), W, H);
        }
        assertEquals(2, t.get(ts(11), out));
        assertNotNull(out[1]);
        for (int i = 0; i < 468; i++) {
            assertEquals(left[2 * i] * W + v * 11, out[0][2 * i] * W, 0.5f);
            assertEquals(right[2 * i] * W + v * 11, out[1][2 * i] * W, 0.5f);
        }
    }

    @Test
    public void flowFieldIsExactForSimilarityMotion() {
        float[] shape = FACE.clone();
        for (int i = 0; i < shape.length; i += 2) {
            shape[i] *= W;
            shape[i + 1] *= H;
        }
        FlowField field = new FlowField();
        field.prepare(shape, FlowTracker.POINTS, 80f);
        // Rotate 3 degrees about (70, 130), scale 1.02, shift (1.5, -2).
        int n = FlowTracker.POINTS.length;
        float[] disp = new float[2 * n];
        float[] want = new float[shape.length];
        double a = Math.toRadians(3);
        for (int p = 0; p < shape.length / 2; p++) {
            float x = shape[2 * p] - 70, y = shape[2 * p + 1] - 130;
            want[2 * p] = (float) (1.02 * (Math.cos(a) * x - Math.sin(a) * y)) + 70 + 1.5f - shape[2 * p];
            want[2 * p + 1] = (float) (1.02 * (Math.sin(a) * x + Math.cos(a) * y)) + 130 - 2f - shape[2 * p + 1];
        }
        for (int s = 0; s < n; s++) {
            disp[2 * s] = want[2 * FlowTracker.POINTS[s]];
            disp[2 * s + 1] = want[2 * FlowTracker.POINTS[s] + 1];
        }
        boolean[] valid = new boolean[n];
        java.util.Arrays.fill(valid, true);
        float[] out = new float[shape.length];
        field.apply(disp, valid, out, null);
        for (int i = 0; i < out.length; i++) assertEquals(want[i], out[i], 1e-3f);
        // One wild track and one rejected one: the robust fit and damping keep it local.
        disp[0] += 10f;
        valid[1] = false;
        disp[2] = 1000f; // ignored: not valid
        field.apply(disp, valid, out, null);
        float far = 0f;
        float x0 = shape[2 * FlowTracker.POINTS[0]], y0 = shape[2 * FlowTracker.POINTS[0] + 1];
        for (int p = 0; p < shape.length / 2; p++) {
            float d = (float) Math.hypot(shape[2 * p] - x0, shape[2 * p + 1] - y0);
            if (d > 30f) far = Math.max(far, Math.abs(out[2 * p] - want[2 * p]));
        }
        assertTrue("far points moved by " + far, far < 0.2f);
    }

    @Test
    public void flowFieldFitIgnoresAMovingMinority() {
        float[] shape = FACE.clone();
        for (int i = 0; i < shape.length; i += 2) {
            shape[i] *= W;
            shape[i + 1] *= H;
        }
        FlowField field = new FlowField();
        field.prepare(shape, FlowTracker.POINTS, 80f);
        int n = FlowTracker.POINTS.length;
        float[] disp = new float[2 * n];
        boolean[] valid = new boolean[n];
        java.util.Arrays.fill(valid, true);
        // The head shifts by (1, 0.5); a third of the points (an occluder) move by (6, 0).
        int moved = 0;
        for (int s = 0; s < n; s++) {
            boolean hand = s % 3 == 0;
            disp[2 * s] = hand ? 6f : 1f;
            disp[2 * s + 1] = hand ? 0f : 0.5f;
            if (hand) moved++;
        }
        field.fitRigid(disp, valid);
        int outliers = 0;
        for (int s = 0; s < n; s++) {
            float r = field.rigidResidual(disp, s);
            if (s % 3 != 0) assertTrue("face point " + s + " residual " + r, r < 0.05f);
            if (r > FlowTracker.OUTLIER * field.faceWidth()) outliers++;
        }
        assertEquals(moved, outliers);
    }

    @Test
    public void workerPublishesByTimestamp() throws Exception {
        FlowWorker w = new FlowWorker(1);
        try {
            assertNull(w.estimate(ts(0)));
            for (int f = 0; f < 6; f++) {
                if (f == 1) w.onDetection(detection(0, 0, 0, 0f));
                FlowWorker.Luma l = null;
                for (int i = 0; i < 200 && l == null; i++) {
                    l = w.obtain();
                    if (l == null) Thread.sleep(5);
                }
                assertNotNull(l);
                l.ensure(W, H);
                System.arraycopy(frame(f, 0.5f, 0), 0, l.data, 0, W * H);
                l.timestampNs = ts(f);
                w.submit(l);
            }
            FaceFrame got = null;
            for (int i = 0; i < 400 && got == null; i++) {
                got = w.estimate(ts(5));
                if (got == null) Thread.sleep(5);
            }
            assertNotNull("no estimate for the newest frame", got);
            assertEquals(ts(5), got.timestampNs);
            assertTrue(maxError(got.faces[0], 5, 0.5f, 0f) < 0.5f);
            // Results come in two alternating buffers.
            FaceFrame again = w.estimate(ts(5));
            assertTrue(again.faces[0] != got.faces[0]);
            assertTrue(w.getTrackMs() > 0f);
            assertEquals(1f, w.estimateConfidence(), 1e-3f);
        } finally {
            w.release();
        }
    }

    @Test
    public void smootherOffPassesLandmarksThrough() {
        LandmarkSmoother s = new LandmarkSmoother(LandmarkSmoother.OFF, 0f);
        s.filter(new float[]{0.1f, 0.2f}, 0L);
        float[] out = s.filter(new float[]{0.4f, 0.9f}, PERIOD);
        assertEquals(0.4f, out[0], 0f);
        assertEquals(0.9f, out[1], 0f);
    }
}
