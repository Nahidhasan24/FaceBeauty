package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Springs, reactions and new animations of the scene (pure JVM). */
public class StickerSceneTest {

    private static final int W = 720;
    private static final int H = 1280;
    private static final float DT = 1f / 30f;

    /** Image x of the top of the first part (an ear) after a run of frames. */
    private static float[] earTop(StickerScene scene, float[][] faces, float t) {
        float[] rects = new float[4 * scene.spec().cells.size()];
        scene.build(faces, 1f, null, null, 0, W, H, t, rects);
        // First quad of the parts (no particles in the cat): vertex 0 = TL, vertex 2 = TR.
        float[] v = scene.verts;
        return new float[]{(v[0] + v[2 * StickerScene.STRIDE]) * 0.5f * W, (v[1] + v[2 * StickerScene.STRIDE + 1]) * 0.5f * H};
    }

    @Test
    public void earsLagBehindAMovingHeadAndSettleBack() {
        StickerSpec spec = new StickerSpec();
        int c = spec.cell(64, 64, (b, w, h) -> {
        });
        spec.part(c).anchor(FaceRegions.FOREHEAD).at(0.5f, 0.3f, 0f).width(0.6f).pivot(0.5f, 0.95f)
                .spring(2.5f, 0.3f, 30f, 0f);
        StickerScene scene = new StickerScene();
        scene.reset(spec);
        float[][] left = {SyntheticFace.make(0f, 0f, 0.4f, 0.4f, 0.5f, W, H, false)};
        for (int i = 0; i < 60; i++) scene.update(left, 1f, null, null, 0, W, H, DT, i * DT);
        float[] rest = earTop(scene, left, 2f);
        // The head jumps right: the ear's tip stays behind (to the left of where it rests).
        float[][] right = {SyntheticFace.make(0f, 0f, 0.4f, 0.6f, 0.5f, W, H, false)};
        scene.update(right, 1f, null, null, 0, W, H, DT, 2f);
        float[] lag = earTop(scene, right, 2f);
        for (int i = 0; i < 150; i++) scene.update(right, 1f, null, null, 0, W, H, DT, 2f + i * DT);
        float[] settled = earTop(scene, right, 7f);
        float moved = 0.2f * W;
        assertEquals(rest[0] + moved, settled[0], 0.5f);
        assertEquals(rest[1], settled[1], 0.5f);
        assertTrue("tip lags: " + lag[0] + " vs " + settled[0], lag[0] < settled[0] - 5f);
    }

    @Test
    public void squeakSquashesOnTheMouthOpeningAndDecays() {
        StickerSpec spec = new StickerSpec();
        int c = spec.cell(64, 64, (b, w, h) -> {
        });
        spec.part(c).anchor(StickerMath.NOSE_TIP).width(0.5f).react(StickerSpec.TRIG_MOUTH, StickerSpec.REACT_SQUEAK, 0.3f);
        StickerScene scene = new StickerScene();
        scene.reset(spec);
        float[] closed = SyntheticFace.make(0f, 0f, 0.5f, 0.5f, 0.5f, W, H, false);
        float[] open = closed.clone();
        for (int k : new int[]{14, 87, 178, 88, 95, 317, 402, 318, 324, 17, 84, 314}) open[2 * k + 1] += 0.05f;
        float[] rects = new float[4];
        for (int i = 0; i < 10; i++) scene.update(new float[][]{closed}, 1f, null, null, 0, W, H, DT, i * DT);
        scene.build(new float[][]{closed}, 1f, null, null, 0, W, H, 0f, rects);
        float w0 = width(scene);
        // The mouth trigger is debounced: a frame or two until it fires.
        int frames = 0;
        do {
            scene.update(new float[][]{open}, 1f, null, null, 0, W, H, DT, 1f);
        } while (!scene.slots[0].triggers.event(StickerSpec.TRIG_MOUTH) && ++frames < 5);
        assertTrue(frames < 5);
        scene.build(new float[][]{open}, 1f, null, null, 0, W, H, 1f, rects);
        assertTrue(width(scene) > w0 * 1.2f);
        for (int i = 0; i < 60; i++) scene.update(new float[][]{open}, 1f, null, null, 0, W, H, DT, 1f + i * DT);
        scene.build(new float[][]{open}, 1f, null, null, 0, W, H, 3f, rects);
        assertEquals(w0, width(scene), w0 * 0.01f);
    }

    private static float width(StickerScene s) {
        float[] v = s.verts;
        return Math.abs(v[2 * StickerScene.STRIDE] - v[0]) * W;
    }

    @Test
    public void flipBookPlaysOncePerPeriod() {
        StickerSpec.Part p = new StickerSpec.Part(0).anim(StickerSpec.ANIM_FLIPBOOK, 0f, 10f, 0f).frames(5).period(2f);
        assertEquals(0, StickerMath.frame(p, 0.01f));
        assertEquals(4, StickerMath.frame(p, 0.45f));
        assertEquals(-1, StickerMath.frame(p, 0.6f));
        assertEquals(2, StickerMath.frame(p, 2.25f));
        StickerSpec.Part loop = new StickerSpec.Part(0).anim(StickerSpec.ANIM_FLIPBOOK, 0f, 10f, 0f).frames(4);
        assertEquals(1, StickerMath.frame(loop, 0.55f));
    }

    @Test
    public void orbitGoesBehindTheHeadDimmer() {
        StickerMath.Pose p = new StickerMath.Pose();
        p.scale = 100f;
        p.exX = 1f;
        p.eyY = 1f;
        StickerSpec.Part part = new StickerSpec.Part(0).anim(StickerSpec.ANIM_ORBIT, 1f, 0.25f, 0f).amp2(0.2f);
        float[] c = new float[8];
        float front = StickerMath.place(p, 0f, 0f, part, 0.25f / 0.25f, c); // sin = 1: in front
        float back = StickerMath.place(p, 0f, 0f, part, 0.75f / 0.25f, c);
        assertTrue(front > 0.9f);
        assertTrue(back < 0.5f);
    }

    @Test
    public void stillPicturesArePrewarmedAndRepeatable() {
        StickerSpec spec = Stickers.find(Stickers.SNOW).spec();
        float[][] faces = {SyntheticFace.make(0f, 0f, 0.5f, 0.5f, 0.5f, W, H, false)};
        StickerScene a = new StickerScene(), b = new StickerScene();
        a.reset(spec);
        b.reset(spec);
        a.prewarm(faces, null, null, 0, W, H, 1f);
        b.prewarm(faces, null, null, 0, W, H, 1f);
        assertTrue(a.particles.count > 20);
        assertEquals(a.particles.count, b.particles.count);
        for (int i = 0; i < a.particles.count; i++) assertEquals(a.particles.x[i], b.particles.x[i], 0f);
    }
}
