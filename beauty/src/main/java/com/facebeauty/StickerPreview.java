package com.facebeauty;

/**
 * Draws stickers without GL through a {@link StickerBrush}: picker thumbnails (a small cartoon
 * face wearing the sticker) and, in tests, previews of the real layout on a given set of
 * landmarks. Uses exactly the placement math the renderer uses ({@link StickerMath}).
 */
final class StickerPreview {

    /** Animation time of thumbnails (every flash and flip-book is chosen to show at it). */
    static final float THUMB_TIME = 0.12f;

    /** Radius of the cylinder that turns canonical UV (an unwrap) into a frontal projection. */
    static final float CYLINDER_R = 0.3135f;
    /** Horizontal UV squeeze used to lay face paint over the cartoon face. */
    private static final float PAINT_SQUEEZE = 0.85f;

    private StickerPreview() {
    }

    /**
     * A frontal face as 478 normalized landmarks (top-left origin, y down), made from the canonical
     * UV layout by wrapping it back onto a cylinder.
     */
    static float[] frontalLandmarks() {
        float[] lm = new float[478 * 2];
        for (int i = 0; i < FaceMesh.VERTEX_COUNT; i++) {
            float u = FaceMesh.UV[2 * i], v = FaceMesh.UV[2 * i + 1];
            lm[2 * i] = 0.5f + CYLINDER_R * (float) Math.sin((u - 0.5f) / CYLINDER_R);
            lm[2 * i + 1] = v;
        }
        // Irises: eye centres.
        for (int k = 0; k < 5; k++) {
            setCentroid(lm, 468 + k, FaceRegions.RIGHT_EYE);
            setCentroid(lm, 473 + k, FaceRegions.LEFT_EYE);
        }
        return lm;
    }

    private static void setCentroid(float[] lm, int dst, int[] idx) {
        float x = 0f, y = 0f;
        for (int i : idx) {
            x += lm[2 * i];
            y += lm[2 * i + 1];
        }
        lm[2 * dst] = x / idx.length;
        lm[2 * dst + 1] = y / idx.length;
    }

    // ------------------------------------------------------------ thumbnails

    /** Thumbnail of {@code sticker} (null = just the face) into a {@code size} square. */
    static void drawThumbnail(StickerBrush b, Stickers.Sticker sticker, float size) {
        b.begin();
        b.roundRect(0f, 0f, size, size, size * 0.16f);
        b.radial(size * 0.5f, size * 0.3f, size * 0.85f, new int[]{0xFF4A4C55, 0xFF2C2D33}, null);
        b.fill();
        StickerSpec spec = sticker != null ? sticker.spec() : null;
        float[] lm = frontalLandmarks();
        b.save();
        b.clip(0f, 0f, size, size);
        if (spec != null && spec.isGrid()) {
            drawGrid(b, spec, lm, size);
            b.restore();
            return;
        }
        // Fit the face plus everything the sticker adds around it.
        final float u = 1000f;
        float[] box = {0.12f * u, (lm[2 * FaceRegions.FOREHEAD + 1] - 0.2f) * u, 0.88f * u, 1.0f * u};
        if (spec != null) partsBounds(spec, lm, u, box);
        float bw = box[2] - box[0], bh = box[3] - box[1];
        float k = size * 0.88f / Math.max(bw, bh);
        b.translate(size * 0.5f - k * (box[0] + bw * 0.5f), size * 0.5f - k * (box[1] + bh * 0.5f));
        b.scale(k, k);
        drawFace(b, lm, u);
        if (spec != null && spec.paint != null) drawPaintFlat(b, spec.paint, u);
        StickerScene scene = null;
        if (spec != null && !spec.emitters.isEmpty()) {
            // A moment of the particles, as a still picture shows them.
            scene = new StickerScene();
            scene.reset(spec);
            scene.prewarm(new float[][]{lm}, null, null, 0, (int) u, (int) u, THUMB_TIME);
            drawParticles(b, scene, u, false);
        }
        if (spec != null) drawParts(b, spec, lm, u, u, THUMB_TIME);
        if (scene != null) drawParticles(b, scene, u, true);
        b.restore();
    }

    private static void drawGrid(StickerBrush b, StickerSpec spec, float[] lm, float size) {
        int cols = spec.gridCols, rows = spec.gridRows;
        float pad = size * 0.06f, gap = size * 0.03f;
        float tw = (size - 2 * pad - gap * (cols - 1)) / cols;
        float th = (size - 2 * pad - gap * (rows - 1)) / rows;
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                float x = pad + i * (tw + gap), y = pad + j * (th + gap);
                b.save();
                b.clip(x, y, x + tw, y + th);
                b.begin();
                b.roundRect(x, y, x + tw, y + th, size * 0.04f);
                b.linear(0f, y, 0f, y + th, new int[]{0xFFB9D3F0, 0xFFF1E3D3}, null);
                b.fill();
                float s = Math.max(tw, th) * 1.05f / 1000f;
                b.translate(x + tw * 0.5f, y + th * 0.56f);
                if (spec.gridMirror && i % 2 == 1) b.scale(-1f, 1f);
                b.scale(s, s);
                b.translate(-500f, -560f);
                drawFace(b, lm, 1000f);
                b.restore();
            }
        }
    }

    private static void partsBounds(StickerSpec spec, float[] lm, float u, float[] box) {
        StickerMath.Pose pose = new StickerMath.Pose();
        if (!StickerMath.pose(lm, (int) u, (int) u, pose)) return;
        float[] a = new float[2], c = new float[8];
        for (StickerSpec.Part p : spec.parts) {
            if (p.mouthOpen || p.showWhile != 0) continue;
            StickerMath.anchor(lm, p.anchor, (int) u, (int) u, a);
            if (StickerMath.place(pose, a[0], a[1], p, THUMB_TIME, c) <= 0f) continue;
            for (int k = 0; k < 4; k++) {
                float x = c[2 * k], y = u - c[2 * k + 1];
                box[0] = Math.min(box[0], x);
                box[1] = Math.min(box[1], y);
                box[2] = Math.max(box[2], x);
                box[3] = Math.max(box[3], y);
            }
        }
    }

    /**
     * Draws the sticker's parts placed on {@code lm} (normalized, y down) in a {@code w x h} pixel
     * space with y down, the way the renderer places them.
     */
    static void drawParts(StickerBrush b, StickerSpec spec, float[] lm, float w, float h, float timeS) {
        StickerMath.Pose pose = new StickerMath.Pose();
        if (!StickerMath.pose(lm, (int) w, (int) h, pose)) return;
        float[] a = new float[2], c = new float[8];
        for (StickerSpec.Part p : spec.parts) {
            if (p.showWhile != 0 && pose.mouthOpen < StickerTriggers.MOUTH_ON) continue;
            int frame = StickerMath.frame(p, timeS);
            if (frame < 0) continue;
            StickerMath.anchor(lm, p.anchor, (int) w, (int) h, a);
            if (StickerMath.place(pose, a[0], a[1], p, timeS, c) <= 0.02f) continue;
            StickerSpec.Cell cell = spec.cells.get(Math.min(spec.cells.size() - 1, p.cell + frame));
            float ch = 100f * cell.h / cell.w;
            float tlx = c[0], tly = h - c[1], trx = c[2], try_ = h - c[3], blx = c[4], bly = h - c[5];
            b.save();
            b.concat((trx - tlx) / 100f, (try_ - tly) / 100f, (blx - tlx) / ch, (bly - tly) / ch, tlx, tly);
            if (p.flipX) b.concat(-1f, 0f, 0f, 1f, 100f, 0f);
            b.clip(0f, 0f, 100f, ch);
            cell.painter.paint(b, 100f, ch);
            b.restore();
        }
    }

    /**
     * Draws the live particles of {@code scene} (pixel space y up, {@code h} high) with the brush,
     * front or back layer. Thumbnails only: no tint, faint particles skipped.
     */
    static void drawParticles(StickerBrush b, StickerScene scene, float h, boolean front) {
        StickerSpec spec = scene.spec();
        StickerParticles ps = scene.particles;
        float[] c = new float[8];
        for (int i = 0; i < ps.count; i++) {
            StickerSpec.Emitter em = spec.emitters.get(ps.emitter[i]);
            if (em.front != front) continue;
            if (scene.particleCorners(i, c) < 0.35f) continue;
            StickerSpec.Cell cell = spec.cells.get(ps.cell[i]);
            float ch = 100f * cell.h / cell.w;
            float tlx = c[0], tly = h - c[1], trx = c[2], try_ = h - c[3], blx = c[4], bly = h - c[5];
            b.save();
            b.concat((trx - tlx) / 100f, (try_ - tly) / 100f, (blx - tlx) / ch, (bly - tly) / ch, tlx, tly);
            b.clip(0f, 0f, 100f, ch);
            cell.painter.paint(b, 100f, ch);
            b.restore();
        }
    }

    /** Face paint laid flat over the cartoon face (a thumbnail approximation of the mesh). */
    private static void drawPaintFlat(StickerBrush b, StickerSpec.Painter paint, float u) {
        b.save();
        b.translate(u * 0.5f * (1f - PAINT_SQUEEZE), 0f);
        b.scale(u * PAINT_SQUEEZE, u);
        paint.paint(b, 1f, 1f);
        b.restore();
    }

    /** A friendly cartoon face on the landmarks (y down, {@code u} px per unit). */
    static void drawFace(StickerBrush b, float[] lm, float u) {
        float topY = lm[2 * FaceRegions.FOREHEAD + 1] * u;
        float chinY = lm[2 * FaceRegions.CHIN + 1] * u;
        // Hair behind the head.
        b.begin();
        b.oval(0.5f * u, topY + 0.2f * u, 0.37f * u, 0.37f * u);
        b.radial(0.45f * u, topY + 0.05f * u, 0.5f * u, new int[]{0xFF5A3A2A, 0xFF2E1D15}, null);
        b.fill();
        // Neck.
        b.begin();
        b.roundRect(0.40f * u, chinY - 0.15f * u, 0.60f * u, chinY + 0.2f * u, 0.04f * u);
        b.solidFill(0xFFD9A487);
        // Face oval, smoothed through the edge midpoints.
        int[] oval = FaceRegions.FACE_OVAL;
        int n = oval.length;
        b.begin();
        for (int i = 0; i <= n; i++) {
            int a = oval[i % n], c = oval[(i + 1) % n];
            float ax = lm[2 * a] * u, ay = lm[2 * a + 1] * u;
            float mx = (ax + lm[2 * c] * u) * 0.5f, my = (ay + lm[2 * c + 1] * u) * 0.5f;
            if (i == 0) b.moveTo(mx, my);
            else b.quadTo(ax, ay, mx, my);
        }
        b.close();
        b.radial(0.47f * u, 0.42f * u, 0.5f * u, new int[]{0xFFFBDCC8, 0xFFF0BFA2, 0xFFD99F80},
                new float[]{0f, 0.6f, 1f});
        b.fill();
        // Fringe over the forehead.
        b.begin();
        b.moveTo(0.17f * u, topY + 0.24f * u);
        b.cubicTo(0.15f * u, topY - 0.14f * u, 0.85f * u, topY - 0.14f * u, 0.83f * u, topY + 0.24f * u);
        b.quadTo(0.74f * u, topY + 0.05f * u, 0.58f * u, topY + 0.07f * u);
        b.quadTo(0.46f * u, topY + 0.02f * u, 0.32f * u, topY + 0.09f * u);
        b.quadTo(0.21f * u, topY + 0.13f * u, 0.17f * u, topY + 0.24f * u);
        b.close();
        b.radial(0.45f * u, topY - 0.02f * u, 0.4f * u, new int[]{0xFF6A4632, 0xFF3A251A}, null);
        b.fill();
        // Blush.
        for (int side : new int[]{50, 280}) {
            b.begin();
            b.oval(lm[2 * side] * u, lm[2 * side + 1] * u + 0.01f * u, 0.06f * u, 0.035f * u);
            b.radial(lm[2 * side] * u, lm[2 * side + 1] * u + 0.01f * u, 0.06f * u,
                    new int[]{0x66FF7F8F, 0x00FF7F8F}, null);
            b.fill();
        }
        // Eyes with a catch light, and brows.
        for (int[] eye : new int[][]{FaceRegions.RIGHT_EYE, FaceRegions.LEFT_EYE}) {
            float x = 0f, y = 0f;
            for (int i : eye) {
                x += lm[2 * i];
                y += lm[2 * i + 1];
            }
            x = x / eye.length * u;
            y = y / eye.length * u;
            b.begin();
            b.oval(x, y, 0.026f * u, 0.032f * u);
            b.solidFill(0xFF2A1E1A);
            b.begin();
            b.circle(x - 0.008f * u, y - 0.012f * u, 0.009f * u);
            b.solidFill(0xFFFFFFFF);
        }
        for (int[] brow : new int[][]{FaceRegions.RIGHT_BROW_UPPER, FaceRegions.LEFT_BROW_UPPER}) {
            b.begin();
            b.moveTo(lm[2 * brow[0]] * u, lm[2 * brow[0] + 1] * u + 0.01f * u);
            b.quadTo(lm[2 * brow[2]] * u, lm[2 * brow[2] + 1] * u, lm[2 * brow[4]] * u, lm[2 * brow[4] + 1] * u + 0.01f * u);
            b.solidStroke(0xFF4A3024, 0.012f * u);
        }
        // Nose shadow and smile.
        float nx = lm[2] * u, ny = lm[3] * u;
        b.begin();
        b.moveTo(nx - 0.02f * u, ny + 0.012f * u);
        b.quadTo(nx, ny + 0.03f * u, nx + 0.02f * u, ny + 0.012f * u);
        b.solidStroke(0x55A0604A, 0.008f * u);
        float mlx = lm[2 * 61] * u, mrx = lm[2 * 291] * u, my = lm[2 * 61 + 1] * u;
        b.begin();
        b.moveTo(mlx, my - 0.005f * u);
        b.quadTo((mlx + mrx) * 0.5f, my + 0.075f * u, mrx, my - 0.005f * u);
        b.quadTo((mlx + mrx) * 0.5f, my + 0.02f * u, mlx, my - 0.005f * u);
        b.close();
        b.solidFill(0xFFC8505E);
    }
}
