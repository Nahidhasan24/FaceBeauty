package com.facebeauty;

import static org.junit.Assert.assertArrayEquals;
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
}
