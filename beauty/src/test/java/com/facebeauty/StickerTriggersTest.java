package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** Gesture detectors: hysteresis, and each gesture on synthetic landmarks. */
public class StickerTriggersTest {

    private static final int W = 720;
    private static final int H = 1280;
    private static final float DT = 1f / 30f;
    private static final int[] LOWER_LIP = {14, 87, 178, 88, 95, 317, 402, 318, 324, 17, 84, 314};

    @Test
    public void hysteresisNeedsBothThresholdsAndRespectsTheRefractoryTime() {
        StickerTriggers.Hysteresis h = new StickerTriggers.Hysteresis(0.5f, 0.3f, 0.2f);
        assertFalse(h.update(0.45f, DT));
        assertTrue(h.update(0.55f, DT));
        assertFalse(h.update(0.6f, DT)); // still on: no second event
        assertFalse(h.update(0.35f, DT)); // between the thresholds: stays on
        assertTrue(h.state);
        h.update(0.2f, DT);
        assertFalse(h.state);
        // Back up within the refractory time: no event yet.
        assertFalse(h.update(0.6f, DT));
        int frames = 0;
        while (!h.update(0.6f, DT)) frames++;
        assertTrue(frames > 0 && frames < 10);
    }

    @Test
    public void fallingDetectorFiresBelowItsOnThreshold() {
        StickerTriggers.Hysteresis h = new StickerTriggers.Hysteresis(0.5f, 0.7f, 0f);
        assertFalse(h.update(0.8f, DT));
        assertTrue(h.update(0.4f, DT));
        h.update(0.6f, DT);
        assertTrue(h.state);
        h.update(0.75f, DT);
        assertFalse(h.state);
    }

    private static float[] face(float yaw) {
        return SyntheticFace.make(yaw, 0f, 0.5f, 0.5f, 0.5f, W, H, false);
    }

    private static int feed(StickerTriggers t, float[] lm, int frames, int trigger) {
        StickerMath.Pose pose = new StickerMath.Pose();
        int events = 0;
        for (int i = 0; i < frames; i++) {
            StickerMath.pose(lm, W, H, pose);
            t.update(lm, W, H, pose, DT);
            if (t.event(trigger)) events++;
        }
        return events;
    }

    @Test
    public void mouthOpenFiresOnceAndHoldsWhileOpen() {
        StickerTriggers t = new StickerTriggers();
        float[] closed = face(0f);
        float[] open = closed.clone();
        for (int k : LOWER_LIP) open[2 * k + 1] += 0.05f;
        assertEquals(0, feed(t, closed, 20, StickerSpec.TRIG_MOUTH));
        assertEquals(1, feed(t, open, 20, StickerSpec.TRIG_MOUTH));
        assertTrue(t.state(StickerSpec.TRIG_MOUTH));
        feed(t, closed, 5, StickerSpec.TRIG_MOUTH);
        assertFalse(t.state(StickerSpec.TRIG_MOUTH));
    }

    @Test
    public void blinkFiresWhenBothEyesClose() {
        StickerTriggers t = new StickerTriggers();
        float[] open = face(0f);
        float[] shut = open.clone();
        // Upper lids down onto the lower lids.
        int[][] lids = {{159, 145}, {386, 374}, {158, 153}, {160, 144}, {385, 380}, {387, 373}};
        for (int[] l : lids) shut[2 * l[0] + 1] = shut[2 * l[1] + 1] - 0.001f;
        assertEquals(0, feed(t, open, 45, StickerSpec.TRIG_BLINK));
        assertEquals(1, feed(t, shut, 4, StickerSpec.TRIG_BLINK));
        feed(t, open, 10, StickerSpec.TRIG_BLINK);
        assertFalse(t.state(StickerSpec.TRIG_BLINK));
        // A second blink later is seen again.
        assertEquals(1, feed(t, shut, 4, StickerSpec.TRIG_BLINK));
    }

    @Test
    public void smileFiresWhenTheMouthWidensOverItsNeutralWidth() {
        StickerTriggers t = new StickerTriggers();
        float[] neutral = face(0f);
        float[] smile = neutral.clone();
        float cx = 0.5f * (smile[2 * 61] + smile[2 * 291]);
        for (int k : new int[]{61, 291}) smile[2 * k] = cx + (smile[2 * k] - cx) * 1.3f;
        assertEquals(0, feed(t, neutral, 60, StickerSpec.TRIG_SMILE));
        assertEquals(1, feed(t, smile, 15, StickerSpec.TRIG_SMILE));
        assertTrue(t.state(StickerSpec.TRIG_SMILE));
    }

    @Test
    public void headTurnFiresPastTheThresholdEitherWay() {
        StickerTriggers t = new StickerTriggers();
        assertEquals(0, feed(t, face(0f), 10, StickerSpec.TRIG_TURN));
        assertEquals(1, feed(t, face(0.75f), 10, StickerSpec.TRIG_TURN));
        feed(t, face(0f), 30, StickerSpec.TRIG_TURN);
        assertFalse(t.state(StickerSpec.TRIG_TURN));
        assertEquals(1, feed(t, face(-0.75f), 10, StickerSpec.TRIG_TURN));
    }

    @Test
    public void quickNodFires() {
        StickerTriggers t = new StickerTriggers();
        float[] rest = face(0f);
        float[] down = rest.clone();
        // The nose tip drops toward the mouth for a moment (the head pitches down).
        down[2 * 1 + 1] += 0.025f;
        assertEquals(0, feed(t, rest, 30, StickerSpec.TRIG_NOD));
        int ev = feed(t, down, 4, StickerSpec.TRIG_NOD) + feed(t, rest, 10, StickerSpec.TRIG_NOD);
        assertEquals(1, ev);
    }

    @Test
    public void aStillJitteryFaceTriggersNothing() {
        StickerTriggers t = new StickerTriggers();
        StickerMath.Pose pose = new StickerMath.Pose();
        float[] base = face(0.1f);
        Random r = new Random(5);
        int events = 0;
        for (int i = 0; i < 300; i++) {
            float[] lm = base.clone();
            for (int k = 0; k < lm.length; k++) lm[k] += (float) r.nextGaussian() * 0.0006f;
            StickerMath.pose(lm, W, H, pose);
            t.update(lm, W, H, pose, DT);
            for (int g = StickerSpec.TRIG_MOUTH; g <= StickerSpec.TRIG_TURN; g++) if (t.event(g)) events++;
        }
        assertEquals(0, events);
    }
}
