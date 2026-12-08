package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Sticker catalog, specs, procedural art bounds and the params plumbing (pure JVM). */
public class StickersTest {

    @Test
    public void idsAreUniqueAndEveryCategoryIsFilled() {
        Set<String> ids = new HashSet<>();
        for (Stickers.Sticker s : Stickers.all()) {
            assertTrue("duplicate id " + s.id, ids.add(s.id));
            assertFalse(s.label.isEmpty());
            assertEquals(s, Stickers.find(s.id));
        }
        assertEquals(6, Stickers.of(Stickers.Category.CUTE).size());
        assertEquals(5, Stickers.of(Stickers.Category.FUNNY).size());
        assertEquals(8, Stickers.of(Stickers.Category.MAGIC).size());
        assertEquals(5, Stickers.of(Stickers.Category.MAKEUP).size());
        assertEquals(3, Stickers.of(Stickers.Category.GRID).size());
        assertNull(Stickers.find(null));
        assertNull(Stickers.find("no-such-sticker"));
    }

    @Test
    public void specsMatchTheirCategory() {
        for (Stickers.Sticker s : Stickers.all()) {
            StickerSpec spec = s.spec();
            switch (s.category) {
                case GRID:
                    assertTrue(s.id, spec.isGrid());
                    assertTrue(s.id, spec.parts.isEmpty() && spec.paint == null && spec.emitters.isEmpty());
                    break;
                case MAKEUP:
                    assertNotNull(s.id + " has no face paint", spec.paint);
                    assertFalse(spec.isGrid());
                    break;
                case MAGIC:
                    assertFalse(s.id + " has no particles", spec.emitters.isEmpty());
                    assertNull(spec.paint);
                    break;
                default:
                    assertFalse(s.id + " has no parts", spec.parts.isEmpty());
                    assertNull(spec.paint);
                    break;
            }
            if (spec.paintFx != null) assertNotNull(s.id, spec.paint);
            for (StickerSpec.Part p : spec.parts) {
                assertTrue(s.id, p.cell >= 0 && p.cell + p.frames - 1 < spec.cells.size());
                assertTrue(s.id, p.width > 0f);
                for (int lm : p.anchor) assertTrue(lm >= 0 && lm < FaceRegions.IRIS_LANDMARKS);
                assertTrue(s.id, p.springHz >= 0f && p.springHz < 20f);
                if (p.anim == StickerSpec.ANIM_FLIPBOOK) assertTrue(s.id, p.frames > 1 && p.freq > 0f);
            }
        }
    }

    /** Emitters point at real cells, parts and emitters, and fit the per-face particle budget. */
    @Test
    public void emittersAreValidAndWithinTheParticleBudget() {
        for (Stickers.Sticker s : Stickers.all()) {
            StickerSpec spec = s.spec();
            int budget = 0;
            for (StickerSpec.Emitter e : spec.emitters) {
                assertNotNull(s.id, e.cells);
                assertTrue(s.id, e.cells.length > 0);
                for (int c : e.cells) assertTrue(s.id, c >= 0 && c < spec.cells.size());
                for (int lm : e.anchor) assertTrue(s.id, lm >= 0 && lm < FaceRegions.IRIS_LANDMARKS);
                assertTrue(s.id, e.max > 0);
                assertTrue(s.id, e.rate > 0f || e.burst > 0 || isDeathTarget(spec, e));
                assertTrue(s.id, e.lifeMin > 0f && e.lifeMin <= e.lifeMax);
                assertTrue(s.id, e.sizeMin > 0f && e.sizeMin <= e.sizeMax);
                assertTrue(s.id, e.speedMin <= e.speedMax);
                if (e.shape == StickerSpec.SHAPE_PART) assertTrue(s.id, e.part >= 0 && e.part < spec.parts.size());
                if (e.deathEmitter >= 0) {
                    assertTrue(s.id, e.deathEmitter < spec.emitters.size());
                    assertTrue(s.id, spec.emitters.get(e.deathEmitter).deathEmitter < 0); // no chains
                }
                budget += e.max;
            }
            assertTrue(s.id + " wants " + budget + " particles", budget <= StickerParticles.PER_FACE);
        }
    }

    private static boolean isDeathTarget(StickerSpec spec, StickerSpec.Emitter target) {
        for (StickerSpec.Emitter e : spec.emitters) {
            if (e.deathEmitter >= 0 && spec.emitters.get(e.deathEmitter) == target) return true;
        }
        return false;
    }

    @Test
    public void everyStickerLeftOfGridsAndPaintIsAnimated() {
        for (Stickers.Sticker s : Stickers.all()) {
            if (s.category == Stickers.Category.GRID) continue;
            if (Stickers.FRECKLES.equals(s.id) || Stickers.WHISKERS.equals(s.id)) continue; // plain paint
            StickerSpec spec = s.spec();
            boolean alive = !spec.emitters.isEmpty() || spec.paintFx != null;
            for (StickerSpec.Part p : spec.parts) {
                alive |= p.anim != StickerSpec.ANIM_NONE || p.springHz > 0f || p.react != 0 || p.showWhile != 0;
            }
            assertTrue(s.id + " does not move", alive);
        }
    }

    @Test
    public void mirroredLandmarkPairsAreSymmetricInTheCanonicalLayout() {
        for (int i = 0; i < FaceMesh.VERTEX_COUNT; i++) {
            int m = StickerSpec.mirrorLandmark(i);
            if (m == i || m >= FaceMesh.VERTEX_COUNT) continue;
            assertEquals("u of " + i + "/" + m, 1f - FaceMesh.UV[2 * i], FaceMesh.UV[2 * m], 0.01f);
            assertEquals("v of " + i + "/" + m, FaceMesh.UV[2 * i + 1], FaceMesh.UV[2 * m + 1], 0.01f);
        }
    }

    @Test
    public void mirroredPartIsTheMirrorImage() {
        StickerSpec.Part p = new StickerSpec.Part(0).anchor(50).at(0.3f, 0.2f, -0.1f).pivot(0.2f, 0.9f)
                .rotation(12f).facing(-0.5f).anim(StickerSpec.ANIM_SWAY, 4f, 1f, 0.25f);
        StickerSpec.Part m = p.mirrored();
        assertEquals(280, m.anchor[0]);
        assertEquals(-0.3f, m.ox, 0f);
        assertEquals(0.2f, m.oy, 0f);
        assertEquals(0.8f, m.pivotX, 1e-6f);
        assertEquals(-12f, m.rotation, 0f);
        assertEquals(0.5f, m.facing, 0f);
        assertEquals(-4f, m.amp, 0f);
        assertTrue(m.flipX);
    }

    @Test
    public void everyCellPaintsInsideItsAtlasCell() {
        StringBuilder problems = new StringBuilder();
        for (Stickers.Sticker s : Stickers.all()) {
            List<StickerSpec.Cell> cells = s.spec().cells;
            for (int i = 0; i < cells.size(); i++) {
                StickerSpec.Cell cell = cells.get(i);
                float h = 100f * cell.h / cell.w;
                BoundsBrush b = new BoundsBrush();
                cell.painter.paint(b, 100f, h);
                String what = "\n" + s.id + " cell " + i + ": ";
                if (cell.sparse && b.draws == 0) continue; // an empty flip-book frame
                if (b.draws == 0) problems.append(what).append("draws nothing");
                // Shadows and blur may fade out just past the edge; anything more is cut off.
                float slack = 3f;
                if (b.minX < -slack || b.minY < -slack || b.maxX > 100f + slack || b.maxY > h + slack) {
                    problems.append(what).append(String.format(java.util.Locale.US,
                            "outside its cell: %.1f %.1f %.1f %.1f (box 100 x %.1f)", b.minX, b.minY, b.maxX, b.maxY, h));
                }
                // And it uses its cell (no small art in a big texture).
                float used = (b.maxX - b.minX) * (b.maxY - b.minY) / (100f * h);
                if (used < 0.4f && !cell.sparse) problems.append(what).append("uses only ").append(used).append(" of its cell");
            }
        }
        assertTrue(problems.toString(), problems.length() == 0);
    }

    @Test
    public void facePaintStaysInsideTheUvSquare() {
        for (Stickers.Sticker s : Stickers.of(Stickers.Category.MAKEUP)) {
            BoundsBrush b = new BoundsBrush();
            s.spec().paint.paint(b, 1f, 1f);
            assertTrue(s.id, b.draws > 0);
            assertTrue(s.id, b.minX > 0.05f && b.maxX < 0.95f && b.minY > 0.05f && b.maxY < 0.95f);
            if (s.spec().paintFx != null) {
                BoundsBrush fx = new BoundsBrush();
                s.spec().paintFx.paint(fx, 1f, 1f);
                assertTrue(s.id, fx.draws > 0);
                assertTrue(s.id, fx.minX > 0.05f && fx.maxX < 0.95f && fx.minY > 0.05f && fx.maxY < 0.95f);
            }
        }
    }

    @Test
    public void thumbnailsDrawForEverySticker() {
        for (Stickers.Sticker s : Stickers.all()) {
            BoundsBrush b = new BoundsBrush();
            StickerPreview.drawThumbnail(b, s, 120f);
            assertTrue(s.id, b.draws > 10);
        }
        BoundsBrush none = new BoundsBrush();
        StickerPreview.drawThumbnail(none, null, 120f);
        assertTrue(none.draws > 10);
    }

    // ------------------------------------------------------------ params

    @Test
    public void copyAndSetKeepTheSticker() {
        BeautyParams p = BeautyParams.natural();
        p.sticker = Stickers.CAT;
        assertEquals(Stickers.CAT, p.copy().sticker);
        assertEquals(Stickers.CAT, new BeautyParams(p).sticker);
        BeautyParams q = new BeautyParams();
        q.sticker = Stickers.BUNNY;
        q.set(p);
        assertEquals(Stickers.CAT, q.sticker);
        p.sticker = null;
        q.set(p);
        assertNull(q.sticker);
    }

    @Test
    public void lerpTakesTheNearerSticker() {
        BeautyParams a = BeautyParams.none();
        BeautyParams b = BeautyParams.none();
        a.sticker = Stickers.CAT;
        b.sticker = Stickers.GLASSES;
        assertEquals(Stickers.CAT, BeautyParams.lerp(a, b, 0.2f).sticker);
        assertEquals(Stickers.GLASSES, BeautyParams.lerp(a, b, 0.7f).sticker);
        b.sticker = null;
        assertNull(BeautyParams.lerp(a, b, 1f).sticker);
        assertEquals(Stickers.CAT, a.withIntensity(0.3f).sticker);
    }
}
