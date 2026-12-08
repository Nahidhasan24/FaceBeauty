package com.facebeauty;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AlignmentProbeTest {

    private static FaceFrame face(long ts, float x) {
        return new FaceFrame(new float[][]{{x, 0.5f, x, 0.5f}}, ts);
    }

    @Test
    public void scoresPredictedFramesAgainstTheirOwnLandmarks() {
        AlignmentProbe p = new AlignmentProbe(new int[][]{{1}});
        // Drawn at x=0.50 (predicted) while the newest detection said 0.40; truth is 0.51.
        p.drawn(10, face(10, 0.50f), face(5, 0.40f));
        p.detected(face(11, 0.9f), 100, 100); // another frame's result: ignored
        p.detected(face(10, 0.51f), 100, 100);
        p.drawnExact();
        float[] s = p.take();
        assertEquals(0.5f, s[0], 1e-3f);  // (1 px + 0 px) / 2 frames
        assertEquals(1f, s[1], 1e-3f);    // p95
        assertEquals(11f, s[2], 1e-3f);   // reusing 0.40 would have been 11 px off
        assertEquals(2f, s[3], 0f);
        assertEquals(1f, s[4], 0f);
        assertEquals(0f, s[5], 1e-3f);    // median of {0, 1} (lower) for the key point
        assertEquals(1f, s[6], 1e-3f);    // p90
        // Starts over.
        assertEquals(0f, p.take()[3], 0f);
    }

    @Test
    public void noFaceIsNotScored() {
        AlignmentProbe p = new AlignmentProbe(new int[][]{{0}});
        p.drawn(10, FaceFrame.EMPTY, face(5, 0.4f));
        p.detected(face(10, 0.5f), 100, 100);
        assertEquals(0f, p.take()[3], 0f);
    }
}
