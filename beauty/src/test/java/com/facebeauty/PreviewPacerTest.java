package com.facebeauty;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PreviewPacerTest {

    private static final long MS = 1_000_000L;

    /** Feeds n frames 33 ms apart starting at t (ms); returns the delays chosen. */
    private static int[] frames(PreviewPacer p, long[] t, int n) {
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            t[0] += 33;
            p.onFrame(t[0] * MS);
            out[i] = p.next();
        }
        return out;
    }

    @Test
    public void noDelayUntilLatencyIsKnown() {
        PreviewPacer p = new PreviewPacer(100 * MS);
        int[] d = frames(p, new long[]{0}, 30);
        for (int v : d) assertEquals(0, v);
    }

    @Test
    public void delayCoversLatencyOneStepAtATime() {
        PreviewPacer p = new PreviewPacer(100 * MS);
        long[] t = {0};
        frames(p, t, 10);
        for (int i = 0; i < 20; i++) p.onLatency(95 * MS);
        assertEquals(3, p.wantedDelayFrames());
        int[] d = frames(p, t, 40);
        // Ramps 1 -> 2 -> 3, never jumping by more than one frame between frames.
        for (int i = 1; i < d.length; i++) assertEquals(true, Math.abs(d[i] - d[i - 1]) <= 1);
        assertEquals(1, d[0]);
        assertEquals(3, d[d.length - 1]);
        // Steps are spaced RAMP_FRAMES apart.
        int firstTwo = -1;
        for (int i = 0; i < d.length; i++) if (d[i] == 2 && firstTwo < 0) firstTwo = i;
        assertEquals(PreviewPacer.RAMP_FRAMES, firstTwo);
    }

    @Test
    public void delayIsCappedByConfig() {
        PreviewPacer p = new PreviewPacer(70 * MS); // 2.1 frames: never more than the cap
        long[] t = {0};
        frames(p, t, 10);
        for (int i = 0; i < 20; i++) p.onLatency(300 * MS);
        assertEquals(2, p.maxDelayFrames());
        int[] d = frames(p, t, 60);
        assertEquals(2, d[d.length - 1]);
    }

    @Test
    public void zeroCapNeverWaits() {
        PreviewPacer p = new PreviewPacer(0);
        long[] t = {0};
        for (int i = 0; i < 20; i++) p.onLatency(90 * MS);
        int[] d = frames(p, t, 40);
        for (int v : d) assertEquals(0, v);
    }

    @Test
    public void fasterLandmarksWindDelayDown() {
        PreviewPacer p = new PreviewPacer(150 * MS);
        long[] t = {0};
        for (int i = 0; i < 20; i++) p.onLatency(95 * MS);
        frames(p, t, 40);
        assertEquals(3, p.delayFrames());
        for (int i = 0; i < 40; i++) p.onLatency(20 * MS);
        int[] d = frames(p, t, 40);
        assertEquals(1, d[d.length - 1]);
        for (int i = 1; i < d.length; i++) assertEquals(true, d[i - 1] - d[i] <= 1);
    }

    @Test
    public void followsFramePeriod() {
        PreviewPacer p = new PreviewPacer(100 * MS);
        long t = 0;
        for (int i = 0; i < 100; i++) {
            t += 50;
            p.onFrame(t * MS); // 20 fps
        }
        assertEquals(50f, p.periodMs(), 1f);
        // A pause is not a frame period.
        p.onFrame((t + 2000) * MS);
        assertEquals(50f, p.periodMs(), 1f);
        for (int i = 0; i < 20; i++) p.onLatency(95 * MS);
        assertEquals(2, p.wantedDelayFrames()); // 95 / 50 rounds to 2
    }
}
