package com.facebeauty;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class LandmarkInterpolatorTest {

    private static FaceFrame frame(long ts, float... coords) {
        return new FaceFrame(new float[][]{coords}, ts);
    }

    @Test
    public void blendsLinearlyAtFrameTime() {
        LandmarkInterpolator lerp = new LandmarkInterpolator();
        FaceFrame a = frame(1000, 0f, 0f, 1f, 1f);
        FaceFrame b = frame(2000, 1f, 2f, 3f, 5f);
        FaceFrame mid = lerp.interpolate(a, b, 1500);
        assertArrayEquals(new float[]{0.5f, 1f, 2f, 3f}, mid.faces[0], 1e-6f);
        FaceFrame quarter = lerp.interpolate(a, b, 1250);
        assertArrayEquals(new float[]{0.25f, 0.5f, 1.5f, 2f}, quarter.faces[0], 1e-6f);
    }

    @Test
    public void reusesTwoBuffersInsteadOfAllocatingPerFrame() {
        LandmarkInterpolator lerp = new LandmarkInterpolator();
        float[] big = new float[478 * 2];
        FaceFrame a = new FaceFrame(new float[][]{big.clone()}, 0);
        FaceFrame b = new FaceFrame(new float[][]{big.clone()}, 100);
        float[] first = lerp.interpolate(a, b, 10).faces[0];
        float[] second = lerp.interpolate(a, b, 20).faces[0];
        assertNotSame("alternating buffers", first, second);
        for (int i = 0; i < 100; i++) {
            float[] even = lerp.interpolate(a, b, 30 + i).faces[0];
            float[] odd = lerp.interpolate(a, b, 31 + i).faces[0];
            assertSame("no new array after warm-up", first, even);
            assertSame("no new array after warm-up", second, odd);
        }
    }

    @Test
    public void returnsNearestWhenFacesDiffer() {
        LandmarkInterpolator lerp = new LandmarkInterpolator();
        FaceFrame a = frame(0, 0f, 0f);
        FaceFrame twoFaces = new FaceFrame(new float[][]{{1f, 1f}, {2f, 2f}}, 100);
        assertSame(a, lerp.interpolate(a, twoFaces, 40));
        assertSame(twoFaces, lerp.interpolate(a, twoFaces, 60));
        FaceFrame shorter = frame(100, 1f);
        assertSame(a, lerp.interpolate(a, shorter, 10));
    }

    @Test
    public void sameFrameIsReturnedAsIs() {
        LandmarkInterpolator lerp = new LandmarkInterpolator();
        FaceFrame a = frame(5, 1f, 2f);
        assertSame(a, lerp.interpolate(a, a, 5));
        FaceFrame sameTime = frame(5, 3f, 4f);
        assertSame(sameTime, lerp.interpolate(a, sameTime, 5));
    }

    @Test
    public void extrapolatesAlongRecentMotionWithGainAndLimit() {
        LandmarkInterpolator lerp = new LandmarkInterpolator();
        FaceFrame a = frame(0, 0f, 0f);
        FaceFrame b = frame(100, 1f, 2f); // moving +0.01, +0.02 per ns-unit
        // 50 ahead at gain 1: half the last step again.
        assertArrayEquals(new float[]{1.5f, 3f}, lerp.extrapolate(a, b, 150, 1f, 1000, 1000).faces[0], 1e-6f);
        // Gain 0.8 undershoots.
        assertArrayEquals(new float[]{1.4f, 2.8f}, lerp.extrapolate(a, b, 150, 0.8f, 1000, 1000).faces[0], 1e-6f);
        // Never further ahead than maxAhead.
        assertArrayEquals(new float[]{1.5f, 3f}, lerp.extrapolate(a, b, 900, 1f, 50, 1000).faces[0], 1e-6f);
        // The result carries the frame's time.
        assertEquals(150L, lerp.extrapolate(a, b, 150, 1f, 1000, 1000).timestampNs);
    }

    @Test
    public void extrapolationFallsBackToNewestWhenMotionUnknown() {
        LandmarkInterpolator lerp = new LandmarkInterpolator();
        FaceFrame b = frame(100, 1f, 2f);
        assertSame(b, lerp.extrapolate(null, b, 150, 1f, 1000, 1000));
        assertSame("not after newest", b, lerp.extrapolate(frame(0, 0f, 0f), b, 100, 1f, 1000, 1000));
        assertSame("gap too long", b, lerp.extrapolate(frame(0, 0f, 0f), b, 150, 1f, 1000, 50));
        assertSame("faces differ", b, lerp.extrapolate(new FaceFrame(new float[][]{{0f, 0f}, {1f, 1f}}, 0), b, 150, 1f, 1000, 1000));
        assertSame("no face", FaceFrame.EMPTY, lerp.extrapolate(frame(0, 0f, 0f), FaceFrame.EMPTY, 150, 1f, 1000, 1000));
    }
}
