package com.facebeauty.livekit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FrameGeometryTest {

    private static int[] out(int w, int h, int rot, boolean preserve) {
        int[] dst = new int[3];
        FrameGeometry.output(w, h, rot, preserve, dst);
        return dst;
    }

    @Test
    public void preservedOutputEqualsCameraBufferForEveryRotation() {
        for (int rot : new int[]{0, 90, 180, 270}) {
            assertArrayEquals(new int[]{1280, 720, rot}, out(1280, 720, rot, true));
            assertArrayEquals(new int[]{960, 540, rot}, out(960, 540, rot, true));
        }
    }

    @Test
    public void legacyOutputIsUprightWithRotationZero() {
        assertArrayEquals(new int[]{720, 1280, 0}, out(1280, 720, 90, false));
        assertArrayEquals(new int[]{720, 1280, 0}, out(1280, 720, 270, false));
        assertArrayEquals(new int[]{1280, 720, 0}, out(1280, 720, 180, false));
        assertArrayEquals(new int[]{1280, 720, 0}, out(1280, 720, 0, false));
    }

    @Test
    public void normalizesRotation() {
        assertEquals(270, FrameGeometry.normalizeRotation(-90));
        assertEquals(90, FrameGeometry.normalizeRotation(450));
        assertEquals(0, FrameGeometry.normalizeRotation(45));
        assertEquals(180, FrameGeometry.normalizeRotation(180));
    }

    /**
     * Regression for the Ra Live corruption report: with the effect on, encoder layer widths must
     * be what they are with the effect off (pass-through). Simulcast layers are fixed scale-downs
     * of the publish size; with legacy pre-rotated output a 1280x720 camera at rotation 270 gave
     * 720/360/180-wide layers (not multiples of 16), preserved output keeps 1280/640/320.
     */
    @Test
    public void effectOnKeepsPassThroughEncoderGeometry() {
        double[] scales = {1.0, 2.0, 4.0}; // LiveKit 720p tier with H360 + H180 layers
        int[] passThrough = {1280, 720};
        for (int rot : new int[]{90, 270}) {
            int[] on = out(1280, 720, rot, true);
            int[] legacy = out(1280, 720, rot, false);
            for (double s : scales) {
                int wOff = (int) (passThrough[0] / s);
                int wOn = (int) (on[0] / s);
                int wLegacy = (int) (legacy[0] / s);
                assertEquals("preserved width == pass-through width", wOff, wOn);
                assertEquals("preserved width is 16-aligned", 0, wOn % 16);
                if (s > 1.0) {
                    assertEquals("legacy width was not 16-aligned (the bug)", true, wLegacy % 16 != 0);
                }
            }
        }
    }

    @Test
    public void rotationLogMatchesExactTimestamp() {
        FrameGeometry.RotationLog log = new FrameGeometry.RotationLog(4);
        log.record(100, 270);
        log.record(133, 270);
        log.record(166, 90); // camera switched
        assertEquals(270, log.lookup(100));
        assertEquals(270, log.lookup(133));
        assertEquals(90, log.lookup(166));
    }

    @Test
    public void rotationLogFallsBackToLatestForUnknownTimestamp() {
        FrameGeometry.RotationLog log = new FrameGeometry.RotationLog(4);
        assertEquals(0, log.lookup(1));
        log.record(100, 270);
        log.record(200, 90);
        assertEquals(90, log.lookup(150));
    }

    @Test
    public void rotationLogKeepsOnlyCapacityEntries() {
        FrameGeometry.RotationLog log = new FrameGeometry.RotationLog(3);
        log.record(1, 90);
        log.record(2, 90);
        log.record(3, 180);
        log.record(4, 270); // evicts ts=1
        assertEquals(270, log.lookup(1)); // evicted -> latest
        assertEquals(90, log.lookup(2));
        assertEquals(180, log.lookup(3));
        log.clear();
        assertEquals(0, log.lookup(4));
    }
}
