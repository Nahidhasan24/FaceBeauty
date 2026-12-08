package com.facebeauty;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The particle pool, its determinism, lifetimes, time steps, and the scene that drives it. */
public class StickerParticlesTest {

    private static final int W = 720;
    private static final int H = 1280;

    private static StickerSpec oneEmitter(float rate, int max, float life) {
        StickerSpec s = new StickerSpec();
        int c = s.cell(64, 64, (b, w, h) -> {
        });
        s.emitter().cells(c).area(0f, 0f, 0.2f, 0.2f).rate(rate, max).velocity(90f, 60f, 0.5f, 1f)
                .physics(0.5f, 0.3f).life(life, life).size(0.1f, 0.2f);
        return s;
    }

    private static float[] face() {
        return SyntheticFace.make(0f, 0f, 0.5f, 0.5f, 0.5f, W, H, false);
    }

    @Test
    public void poolNeverOverflowsAndEmittersRespectTheirCap() {
        StickerParticles p = new StickerParticles(50, 1);
        StickerSpec spec = oneEmitter(0f, 30, 10f);
        p.reset(spec, 2);
        for (int i = 0; i < 100; i++) p.spawn(0, 0, 0f, 0f, 0f, 0f, 10f);
        assertEquals(30, p.count);
        assertEquals(30, p.liveOf(0, 0));
        for (int i = 0; i < 100; i++) p.spawn(0, 1, 0f, 0f, 0f, 0f, 10f);
        assertEquals(50, p.count); // the pool is full before the second face's cap
        assertEquals(20, p.liveOf(0, 1));
    }

    @Test
    public void sameSeedSameParticles() {
        float[][] a = run(7), b = run(7), c = run(8);
        for (int i = 0; i < a.length; i++) assertArrayEquals(a[i], b[i], 0f);
        boolean differs = false;
        for (int i = 0; i < a.length && !differs; i++) differs = a[i].length != c[i].length || a[i][0] != c[i][0];
        assertTrue("another seed gives another sequence", differs);
    }

    private static float[][] run(long seed) {
        StickerParticles p = new StickerParticles(100, seed);
        StickerSpec spec = oneEmitter(0f, 100, 2f);
        p.reset(spec, 1);
        for (int f = 0; f < 60; f++) {
            if (f % 3 == 0) p.spawnDirected(0, 0, 100f, 100f, 50f, 1f, 0f, 0f, 1f);
            p.step(1f / 30f);
        }
        return new float[][]{java.util.Arrays.copyOf(p.x, p.count), java.util.Arrays.copyOf(p.y, p.count),
                java.util.Arrays.copyOf(p.life, p.count)};
    }

    @Test
    public void particlesDieAtTheEndOfTheirLifeAndFreeTheirSlot() {
        StickerParticles p = new StickerParticles(10, 1);
        p.reset(oneEmitter(0f, 10, 1f), 1);
        p.spawn(0, 0, 0f, 0f, 0f, 0f, 10f);
        for (int i = 0; i < 29; i++) p.step(1f / 30f);
        assertEquals(1, p.count);
        p.step(1f / 30f);
        p.step(1f / 30f);
        assertEquals(0, p.count);
        assertEquals(0, p.liveOf(0, 0));
    }

    @Test
    public void longFramesAreClampedAndSubStepped() {
        StickerParticles p = new StickerParticles(10, 1);
        p.reset(oneEmitter(0f, 10, 5f), 1);
        p.spawn(0, 0, 0f, 0f, 0f, 0f, 10f);
        p.step(3f); // a stall: only MAX_DT is simulated
        assertEquals(StickerParticles.MAX_DT, p.age[0], 1e-5f);
        p.step(-1f);
        p.step(Float.NaN);
        assertEquals(StickerParticles.MAX_DT, p.age[0], 1e-5f);
    }

    @Test
    public void motionDoesNotDependOnTheFrameRate() {
        float[] a = fall(30), b = fall(60);
        assertEquals(a[0], b[0], 0.5f);
        assertEquals(a[1], b[1], 1.5f); // pixels after one second of gravity and drag
    }

    private static float[] fall(int fps) {
        StickerParticles p = new StickerParticles(4, 1);
        p.reset(oneEmitter(0f, 4, 5f), 1);
        p.spawn(0, 0, 0f, 0f, 30f, 60f, 100f);
        for (int i = 0; i < fps; i++) p.step(1f / fps);
        return new float[]{p.x[0], p.y[0]};
    }

    @Test
    public void emissionRateIsFrameRateIndependent() {
        assertEquals(count(30), count(60), 1);
    }

    private static int count(int fps) {
        StickerScene scene = new StickerScene();
        scene.reset(oneEmitter(10f, 100, 10f));
        float[][] faces = {face()};
        for (int i = 0; i < 2 * fps; i++) scene.update(faces, 1f, null, null, 0, W, H, 1f / fps, i / (float) fps);
        return scene.particles.count;
    }

    @Test
    public void lostFaceStopsEmissionAndLetsParticlesFinish() {
        StickerScene scene = new StickerScene();
        scene.reset(oneEmitter(20f, 100, 1f));
        float[][] faces = {face()};
        for (int i = 0; i < 30; i++) scene.update(faces, 1f, null, null, 0, W, H, 1f / 30f, i / 30f);
        int before = scene.particles.count;
        assertTrue(before > 10);
        // Fading out (emit 0), then no face at all.
        scene.update(faces, 0f, null, null, 0, W, H, 1f / 30f, 1f);
        assertTrue(scene.particles.count <= before);
        for (int i = 0; i < 40; i++) scene.update(new float[0][], 0f, null, null, 0, W, H, 1f / 30f, 1f + i / 30f);
        assertEquals(0, scene.particles.count);
        assertTrue(!scene.hasParticles());
    }

    @Test
    public void deathBurstsSpawnSparks() {
        StickerSpec s = oneEmitter(0f, 10, 0.5f);
        int c = s.cells.size() - 1;
        s.emitters.get(0).onDeath(1, 4);
        s.emitter().cells(c).rate(0f, 20).life(1f, 1f).velocity(90f, 360f, 1f, 2f);
        StickerParticles p = new StickerParticles(30, 3);
        p.reset(s, 1);
        p.spawn(0, 0, 5f, 5f, 0f, 0f, 10f);
        for (int i = 0; i < 20; i++) p.step(1f / 30f);
        assertEquals(4, p.count);
        assertEquals(4, p.liveOf(1, 0));
        for (int i = 0; i < p.count; i++) assertEquals(1, p.emitter[i]);
    }

    @Test
    public void everyMagicStickerStaysWithinBudgetAndAllocatesNothingPerFrame() {
        float[][] faces = {face()};
        float[] rects = new float[4 * 64];
        for (Stickers.Sticker st : Stickers.all()) {
            StickerSpec spec = st.spec();
            if (spec.isGrid()) continue;
            StickerScene scene = new StickerScene();
            scene.reset(spec);
            float[] verts = null;
            for (int i = 0; i < 300; i++) {
                // Talk and blink now and then so bursts fire too.
                float[] lm = faces[0].clone();
                if (i % 40 < 15) for (int k : new int[]{14, 87, 178, 88, 95, 317, 402, 318, 324, 17, 84, 314}) lm[2 * k + 1] += 0.05f;
                scene.update(new float[][]{lm}, 1f, null, null, 0, W, H, 1f / 30f, i / 30f);
                scene.build(new float[][]{lm}, 1f, null, null, 0, W, H, i / 30f, rects);
                assertTrue(st.id, scene.particles.count <= StickerParticles.PER_FACE);
                if (i == 200) verts = scene.verts;
            }
            if (verts != null && scene.particles.count > 0) assertSame(st.id, verts, scene.verts);
        }
    }

    @Test
    public void lightQuadsAddWithoutCovering() {
        StickerScene scene = new StickerScene();
        StickerSpec spec = Stickers.find(Stickers.FIRE).spec();
        scene.reset(spec);
        float[][] faces = {face()};
        float[] rects = new float[4 * spec.cells.size()];
        for (int i = 0; i < 30; i++) scene.update(faces, 1f, null, null, 0, W, H, 1f / 30f, i / 30f);
        int floats = scene.build(faces, 1f, null, null, 0, W, H, 1f, rects);
        assertTrue(floats > 0);
        for (int v = 0; v < floats; v += StickerScene.STRIDE) {
            assertEquals(0f, scene.verts[v + 7], 0f); // all fire is light: alpha 0
            assertTrue(scene.verts[v + 4] >= 0f);
        }
    }
}
