package com.facebeauty;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * Off-device preview of the procedural sticker art: draws the library's own art code with java.awt
 * (see {@link AwtBrush}) and writes PNGs: every atlas cell, every picker thumbnail, each face
 * sticker on a cartoon face turned -35 / 0 / +35 degrees and rolled 15 degrees (same placement
 * math as the renderer), and each face paint wrapped onto a face. Run with tools/sticker-preview/run.sh.
 */
public final class StickerPreviewTool {

    private static File out;

    public static void main(String[] args) throws IOException {
        System.setProperty("java.awt.headless", "true");
        out = new File(args.length > 0 ? args[0] : "sticker-preview");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        String only = args.length > 1 ? args[1] : null;
        for (Stickers.Sticker s : Stickers.all()) {
            if (only != null && !s.id.equals(only)) continue;
            StickerSpec spec = s.spec();
            for (int i = 0; i < spec.cells.size(); i++) {
                StickerSpec.Cell cell = spec.cells.get(i);
                BufferedImage img = new BufferedImage(cell.w, cell.h, BufferedImage.TYPE_INT_ARGB);
                AwtBrush b = new AwtBrush(img);
                b.scale(cell.w / 100f, cell.w / 100f);
                cell.painter.paint(b, 100f, 100f * cell.h / cell.w);
                b.dispose();
                write(onChecker(img), "cell_" + s.id + "_" + i);
            }
            if (spec.paint != null) {
                int size = 1024;
                BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                AwtBrush b = new AwtBrush(img);
                b.scale(size, size);
                spec.paint.paint(b, 1f, 1f);
                b.dispose();
                write(paintOnFace(img), "paint_face_" + s.id);
            }
            BufferedImage thumb = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
            AwtBrush tb = new AwtBrush(thumb);
            StickerPreview.drawThumbnail(tb, s, 160);
            tb.dispose();
            write(thumb, "thumb_" + s.id);
            if (!spec.parts.isEmpty()) poses(s, spec);
        }
        System.out.println("Wrote previews to " + out.getAbsolutePath());
    }

    private static void poses(Stickers.Sticker s, StickerSpec spec) throws IOException {
        float[][] poses = {{-35f, 0f, 0f}, {0f, 0f, 0f}, {35f, 0f, 0f}, {0f, 15f, 1f}};
        int w = 360, h = 420;
        BufferedImage sheet = new BufferedImage(w * poses.length, h, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < poses.length; i++) {
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            float[] lm = SyntheticFace.make((float) Math.toRadians(poses[i][0]), poses[i][1], 0.5f,
                    0.5f, 0.6f, w, h, false);
            if (poses[i][2] > 0f) {
                // Mouth open (for mouth-triggered parts): drop the lower-lip landmarks.
                for (int k : new int[]{14, 87, 178, 88, 95, 317, 402, 318, 324, 17, 84, 314}) lm[2 * k + 1] += 0.035f;
            }
            AwtBrush b = new AwtBrush(img);
            b.begin();
            b.roundRect(0, 0, w, h, 0);
            b.linear(0, 0, 0, h, new int[]{0xFF9FC3E6, 0xFFEEDFD0}, null);
            b.fill();
            b.save();
            b.scale(w / 1000f, h / 1000f);
            StickerPreview.drawFace(b, lm, 1000f);
            b.restore();
            StickerPreview.drawParts(b, spec, lm, w, h, 0.2f);
            b.dispose();
            sheet.getGraphics().drawImage(img, i * w, 0, null);
        }
        write(sheet, "pose_" + s.id);
    }

    /** Face paint (UV texture) wrapped onto the frontal cartoon face via the cylinder. */
    private static BufferedImage paintOnFace(BufferedImage uvTex) {
        int size = 640;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        AwtBrush b = new AwtBrush(img);
        b.begin();
        b.roundRect(0, 0, size, size, 0);
        b.solid(0xFF9FC3E6);
        b.fill();
        b.save();
        b.scale(size / 1000f, size / 1000f);
        StickerPreview.drawFace(b, StickerPreview.frontalLandmarks(), 1000f);
        b.restore();
        b.dispose();
        float r = StickerPreview.CYLINDER_R;
        int tw = uvTex.getWidth();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float fx = (x + 0.5f) / size - 0.5f;
                if (Math.abs(fx) >= r) continue;
                float u = 0.5f + r * (float) Math.asin(fx / r);
                float v = (y + 0.5f) / size;
                int c = uvTex.getRGB(Math.min(tw - 1, (int) (u * tw)), Math.min(tw - 1, (int) (v * tw)));
                if ((c >>> 24) == 0) continue;
                img.setRGB(x, y, over(c, img.getRGB(x, y)));
            }
        }
        return img;
    }

    private static BufferedImage onChecker(BufferedImage src) {
        int w = src.getWidth(), h = src.getHeight();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int bg = ((x / 16 + y / 16) % 2 == 0) ? 0xFF8A8A8A : 0xFF6A6A6A;
                img.setRGB(x, y, over(src.getRGB(x, y), bg));
            }
        }
        return img;
    }

    private static int over(int s, int d) {
        float a = (s >>> 24) / 255f;
        int r = Math.round(((s >> 16) & 0xFF) * a + ((d >> 16) & 0xFF) * (1 - a));
        int g = Math.round(((s >> 8) & 0xFF) * a + ((d >> 8) & 0xFF) * (1 - a));
        int bl = Math.round((s & 0xFF) * a + (d & 0xFF) * (1 - a));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static void write(BufferedImage img, String name) throws IOException {
        ImageIO.write(img, "png", new File(out, name + ".png"));
    }
}
