package com.facebeauty;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * Off-device animated previews of the AR stickers. Runs the library's own {@link StickerScene}
 * (pose, triggers, springs, particles) frame by frame and draws its vertex batch with
 * {@link SoftGl}, a software copy of the GL passes; frames are piped to ffmpeg.
 *
 * <pre>
 * synth OUT ids             scripted cartoon face: turn, mouth open, blink, shake, smile
 * real  OUT ids FRAMES LM START COUNT TAG
 *                           real footage: PNG frames (frame_0001.png...) and MediaPipe landmarks
 * bench ids                 CPU time of update + build per frame
 * </pre>
 * ids: comma separated sticker ids, or "all".
 */
public final class StickerAnimTool {

    private static final int FPS = 30;

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        String mode = args[0];
        if (mode.equals("bench")) {
            bench(ids(args[1]));
            return;
        }
        if (mode.equals("trig")) {
            triggerLog(new File(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            return;
        }
        File out = new File(args[1]);
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        List<Stickers.Sticker> list = ids(args[2]);
        if (mode.equals("synth")) {
            for (Stickers.Sticker s : list) clip(s, new Synth(), new File(out, s.id + "_synth.mp4"));
        } else {
            Real src = new Real(new File(args[3]), new File(args[4]), Integer.parseInt(args[5]), Integer.parseInt(args[6]));
            for (Stickers.Sticker s : list) clip(s, src, new File(out, s.id + "_" + args[7] + ".mp4"));
        }
    }

    private static List<Stickers.Sticker> ids(String arg) {
        List<Stickers.Sticker> l = new ArrayList<>();
        for (Stickers.Sticker s : Stickers.all()) {
            if (s.spec().isGrid()) continue;
            if (arg.equals("all") || ("," + arg + ",").contains("," + s.id + ",")) l.add(s);
        }
        return l;
    }

    // ------------------------------------------------------------ sources

    interface Source {
        int frames();

        int width();

        int height();

        /** Background into {@code img}; returns landmarks (normalized, y down) or null. */
        float[] frame(int i, BufferedImage img) throws IOException;

        /** What happens at frame i (overlay). */
        String caption(int i);
    }

    /** A cartoon face acting out a script: turns, mouth, blink, sideways shake, nod, smile. */
    static final class Synth implements Source {
        static final int N = 7 * FPS;
        static final int S = 512;

        public int frames() {
            return N;
        }

        public int width() {
            return S;
        }

        public int height() {
            return S;
        }

        static float ease(float t) {
            t = Math.max(0f, Math.min(1f, t));
            return t * t * (3f - 2f * t);
        }

        static float bump(float t, float a, float b) {
            if (t <= a || t >= b) return 0f;
            return (float) Math.sin(Math.PI * (t - a) / (b - a));
        }

        public String caption(int i) {
            float t = i / (float) FPS;
            if (t < 0.6f) return "still";
            if (t < 2.0f) return "head turn ->";
            if (t < 3.2f) return "head turn <-";
            if (t < 4.3f) return "mouth open";
            if (t < 4.7f) return "blink";
            if (t < 5.4f) return "quick shake";
            if (t < 6.0f) return "nod";
            return "smile";
        }

        public float[] frame(int i, BufferedImage img) {
            float t = i / (float) FPS;
            float yaw = 0.62f * bump(t, 0.6f, 2.0f) - 0.62f * bump(t, 2.0f, 3.2f);
            float dx = 0.03f * bump(t, 0.6f, 2.0f) - 0.03f * bump(t, 2.0f, 3.2f)
                    + 0.11f * (float) Math.sin(2 * Math.PI * Math.max(0f, Math.min(0.7f, t - 4.7f)) / 0.35f)
                    * (t > 4.7f && t < 5.4f ? 1f : 0f);
            float roll = 6f * (float) Math.sin(t * 1.3f);
            float mouth = ease((t - 3.3f) / 0.2f) * (1f - ease((t - 4.1f) / 0.15f));
            float blink = bump(t, 4.4f, 4.6f);
            float nod = bump(t, 5.5f, 5.8f);
            float smile = ease((t - 6.1f) / 0.25f);
            float[] lm = SyntheticFace.make(yaw, roll, 0.40f, 0.5f, 0.60f - 0.012f * nod, S, S, false);
            for (int k : LOWER) lm[2 * k + 1] += 0.07f * mouth;
            lm[2 * 1 + 1] += 0.02f * nod; // the nose drops as the head pitches down
            if (blink > 0f) {
                for (int[] l : LIDS) lm[2 * l[0] + 1] += (lm[2 * l[1] + 1] - lm[2 * l[0] + 1]) * Math.min(1f, blink * 1.4f);
            }
            float mcx = 0.5f * (lm[2 * 61] + lm[2 * 291]);
            for (int k : new int[]{61, 291}) {
                lm[2 * k] = mcx + (lm[2 * k] - mcx) * (1f + 0.28f * smile);
                lm[2 * k + 1] -= 0.012f * smile;
            }
            // Draw the cartoon at the centre and move it like the landmarks move.
            AwtBrush b = new AwtBrush(img);
            b.begin();
            b.roundRect(0, 0, S, S, 0);
            b.linear(0, 0, 0, S, new int[]{0xFF5E7FA6, 0xFFC9B8A6}, null);
            b.fill();
            float[] draw = lm.clone();
            b.save();
            b.translate(dx * S, 0);
            b.scale(S / 1000f, S / 1000f);
            StickerPreview.drawFace(b, draw, 1000f);
            if (mouth > 0.05f) {
                b.begin();
                float mx = 0.5f * (draw[2 * 13] + draw[2 * 14]) * 1000f, my = 0.5f * (draw[2 * 13 + 1] + draw[2 * 14 + 1]) * 1000f;
                b.oval(mx, my, 32f, 6f + 40f * mouth);
                b.solidFill(0xFF5A1E28);
            }
            if (blink > 0.3f) {
                for (int[] eye : new int[][]{FaceRegions.RIGHT_EYE, FaceRegions.LEFT_EYE}) {
                    float x = 0f, y = 0f;
                    for (int e : eye) {
                        x += draw[2 * e];
                        y += draw[2 * e + 1];
                    }
                    x = x / eye.length * 1000f;
                    y = y / eye.length * 1000f;
                    b.begin();
                    b.oval(x, y, 30f, 34f);
                    b.solidFill(0xFFF0C4A8);
                    b.begin();
                    b.moveTo(x - 26f, y);
                    b.quadTo(x, y + 12f, x + 26f, y);
                    b.solidStroke(0xFF2A1E1A, 5f);
                }
            }
            b.restore();
            b.dispose();
            for (int k = 0; k < lm.length; k += 2) lm[k] += dx;
            return lm;
        }

        private static final int[] LOWER = {14, 87, 178, 88, 95, 317, 402, 318, 324, 17, 84, 314, 15, 16, 85, 86, 315, 316,
                181, 91, 146, 405, 321, 375};
        private static final int[][] LIDS = {{159, 145}, {158, 153}, {160, 144}, {386, 374}, {385, 380}, {387, 373},
                {161, 163}, {157, 154}, {388, 390}, {384, 381}};
    }

    /** Real footage: PNG frames plus landmarks from MediaPipe (landmarks.py). */
    static final class Real implements Source {
        final File dir;
        final float[][] lm;
        final int start;
        final int count;
        int w;
        int h;

        Real(File dir, File lmFile, int start, int count) throws IOException {
            this(dir, lmFile, start, count, false);
        }

        Real(File dir, File lmFile, int start, int count, boolean landmarksOnly) throws IOException {
            this.dir = dir;
            this.start = start;
            this.count = count;
            try (DataInputStream in = new DataInputStream(new FileInputStream(lmFile))) {
                byte[] all = in.readAllBytes();
                ByteBuffer bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
                int n = bb.getInt(), p = bb.getInt();
                lm = new float[n][];
                for (int i = 0; i < n; i++) {
                    int found = bb.getInt();
                    float[] a = new float[p * 2];
                    for (int k = 0; k < a.length; k++) a[k] = bb.getFloat();
                    lm[i] = found != 0 ? a : null;
                }
            }
            if (landmarksOnly) return;
            BufferedImage first = ImageIO.read(new File(dir, String.format("frame_%04d.png", 1)));
            w = first.getWidth();
            h = first.getHeight();
        }

        public int frames() {
            return count;
        }

        public int width() {
            return w;
        }

        public int height() {
            return h;
        }

        public String caption(int i) {
            return "real footage";
        }

        public float[] frame(int i, BufferedImage img) throws IOException {
            BufferedImage f = ImageIO.read(new File(dir, String.format("frame_%04d.png", i + 1)));
            img.getGraphics().drawImage(f, 0, 0, null);
            int k = start + i;
            return k < lm.length && lm[k] != null ? lm[k].clone() : null;
        }
    }

    // ------------------------------------------------------------ art

    /** The atlas as the renderer bakes it (full tier), with its cell rectangles. */
    static final class Atlas {
        SoftGl.Tex tex;
        float[] rects;
    }

    static Atlas atlas(StickerSpec spec) {
        int n = spec.cells.size();
        Atlas a = new Atlas();
        if (n == 0) return a;
        int[] w = new int[n], h = new int[n], xy = new int[2 * n];
        for (int i = 0; i < n; i++) {
            w[i] = Math.max(8, spec.cells.get(i).w);
            h[i] = Math.max(8, spec.cells.get(i).h);
        }
        int maxW = 1024;
        for (int i = 0; i < n; i++) maxW = Math.max(maxW, w[i] + 8);
        int used = StickerMath.pack(w, h, maxW, 4, xy);
        int aw = StickerMath.nextPow2(maxW), ah = StickerMath.nextPow2(used);
        BufferedImage img = new BufferedImage(aw, ah, BufferedImage.TYPE_INT_ARGB);
        float[] rects = new float[4 * n];
        for (int i = 0; i < n; i++) {
            AwtBrush b = new AwtBrush(img);
            int x = xy[2 * i], y = xy[2 * i + 1];
            b.translate(x, y);
            b.clip(0, 0, w[i], h[i]);
            float k = w[i] / 100f;
            b.scale(k, k);
            spec.cells.get(i).painter.paint(b, 100f, 100f * h[i] / w[i]);
            b.dispose();
            rects[4 * i] = (x + 0.5f) / aw;
            rects[4 * i + 1] = (y + 0.5f) / ah;
            rects[4 * i + 2] = (x + w[i] - 0.5f) / aw;
            rects[4 * i + 3] = (y + h[i] - 0.5f) / ah;
        }
        a.tex = new SoftGl.Tex(img, true);
        a.rects = rects;
        return a;
    }

    static SoftGl.Tex uvTexture(StickerSpec.Painter p, int size, boolean premultiply) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        AwtBrush b = new AwtBrush(img);
        b.scale(size, size);
        p.paint(b, 1f, 1f);
        b.dispose();
        return new SoftGl.Tex(img, premultiply);
    }

    // ------------------------------------------------------------ clips

    static void clip(Stickers.Sticker st, Source src, File out) throws Exception {
        StickerSpec spec = st.spec();
        Atlas atlas = atlas(spec);
        SoftGl.Tex paint = spec.paint != null ? uvTexture(spec.paint, 1024, true) : null;
        SoftGl.Tex fx = spec.paintFx != null ? uvTexture(spec.paintFx, 512, false) : null;
        int w = src.width(), h = src.height();
        SoftGl gl = new SoftGl(w, h);
        StickerScene scene = new StickerScene();
        scene.reset(spec);
        LandmarkSmoother smoother = new LandmarkSmoother(LandmarkSmoother.DEFAULT_MIN_CUTOFF, LandmarkSmoother.DEFAULT_BETA);
        Process ff = new ProcessBuilder("ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24",
                "-s", w + "x" + h, "-r", String.valueOf(FPS), "-i", "-", "-c:v", "libx264", "-preset", "medium",
                "-crf", "20", "-pix_fmt", "yuv420p", out.getAbsolutePath()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        OutputStream os = ff.getOutputStream();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        byte[] bytes = new byte[w * h * 3];
        float presence = 0f, last = 0f;
        float[] lastLm = null;
        String[] flash = new String[5];
        int[] flashT = new int[5];
        for (int i = 0; i < src.frames(); i++) {
            float t = i / (float) FPS;
            float[] lm = src.frame(i, img);
            if (lm != null) {
                lm = smoother.filter(lm, (long) (i * 1e9 / FPS));
                lastLm = lm;
            }
            presence = lm != null ? Math.min(1f, presence + (1f / FPS) / 0.15f) : Math.max(0f, presence - (1f / FPS) / 0.3f);
            float emit = presence >= last || presence >= 1f ? presence : 0f;
            last = presence;
            float[][] faces = presence > 0f && lastLm != null ? new float[][]{lastLm} : new float[0][];
            scene.update(faces, emit, null, null, 0, w, h, i == 0 ? 0f : 1f / FPS, t);
            gl.load(img);
            if (paint != null && faces.length > 0) {
                double ph = (t * (double) spec.fxSpeed) % (2.0 * Math.PI);
                gl.drawPaint(faces[0], paint, fx, presence, (float) ph, spec.fxGain);
            }
            if (atlas.tex != null) {
                int floats = scene.build(faces, presence, null, null, 0, w, h, t, atlas.rects);
                gl.drawBatch(scene.verts, floats, atlas.tex);
            }
            BufferedImage frame = gl.toImage();
            caption(frame, st, src.caption(i), scene, flash, flashT, i);
            int[] px = frame.getRGB(0, 0, w, h, null, 0, w);
            for (int k = 0; k < px.length; k++) {
                bytes[3 * k] = (byte) (px[k] >> 16);
                bytes[3 * k + 1] = (byte) (px[k] >> 8);
                bytes[3 * k + 2] = (byte) px[k];
            }
            os.write(bytes);
        }
        os.close();
        ff.waitFor();
        System.out.println("wrote " + out.getName());
    }

    private static final String[] GESTURES = {"MOUTH", "BLINK", "SMILE", "NOD", "TURN"};

    private static void caption(BufferedImage img, Stickers.Sticker st, String what, StickerScene scene,
                                String[] flash, int[] flashT, int frame) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRect(0, 0, img.getWidth(), 22);
        g.setColor(Color.WHITE);
        g.drawString(st.label + "  |  " + what + "  |  particles " + scene.particles.count, 6, 16);
        StickerTriggers tr = scene.slots[0].triggers;
        int x = 6;
        for (int k = 0; k < 5; k++) {
            int trig = k + 1;
            if (scene.slots[0].valid && tr.event(trig)) flashT[k] = frame;
            boolean on = scene.slots[0].valid && (tr.state(trig) || frame - flashT[k] < 8 && flashT[k] > 0);
            g.setColor(on ? new Color(255, 220, 60) : new Color(255, 255, 255, 90));
            g.drawString(GESTURES[k], x, img.getHeight() - 8);
            x += g.getFontMetrics().stringWidth(GESTURES[k]) + 10;
        }
        g.dispose();
    }

    /** Prints every gesture event over a landmark file (720 x 1280 footage), for tuning. */
    static void triggerLog(File lmFile, int w, int h) throws IOException {
        File dummy = new File(System.getProperty("java.io.tmpdir"));
        Real r = new Real(dummy, lmFile, 0, 0, true);
        StickerTriggers t = new StickerTriggers();
        StickerMath.Pose pose = new StickerMath.Pose();
        LandmarkSmoother sm = new LandmarkSmoother(LandmarkSmoother.DEFAULT_MIN_CUTOFF, LandmarkSmoother.DEFAULT_BETA);
        int[] count = new int[5];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < r.lm.length; i++) {
            if (r.lm[i] == null) continue;
            float[] lm = sm.filter(r.lm[i], (long) (i * 1e9 / FPS));
            if (!StickerMath.pose(lm, w, h, pose)) continue;
            t.update(lm, w, h, pose, 1f / FPS);
            for (int k = 0; k < 5; k++) {
                if (t.event(k + 1)) {
                    count[k]++;
                    sb.append(String.format("%s@%d(%.1fs) ", GESTURES[k], i, i / (float) FPS));
                }
            }
        }
        System.out.println(sb);
        for (int k = 0; k < 5; k++) System.out.println(GESTURES[k] + " " + count[k]);
    }

    // ------------------------------------------------------------ cost

    static void bench(List<Stickers.Sticker> list) {
        int w = 720, h = 1280;
        Synth synth = new Synth();
        BufferedImage dummy = new BufferedImage(Synth.S, Synth.S, BufferedImage.TYPE_INT_ARGB);
        float[][] lms = new float[Synth.N][];
        for (int i = 0; i < Synth.N; i++) lms[i] = synth.frame(i, dummy);
        System.out.printf("%-16s %9s %9s %9s %7s %7s%n", "sticker", "avg us", "p95 us", "max us", "maxPart", "quads");
        for (Stickers.Sticker st : list) {
            StickerSpec spec = st.spec();
            float[] rects = new float[4 * Math.max(1, spec.cells.size())];
            StickerScene scene = new StickerScene();
            long[] times = new long[Synth.N * 4];
            int maxP = 0, maxQ = 0, n = 0;
            for (int rep = 0; rep < 5; rep++) {
                scene.reset(spec);
                for (int i = 0; i < Synth.N; i++) {
                    float[][] faces = {lms[i]};
                    long t0 = System.nanoTime();
                    scene.update(faces, 1f, null, null, 0, w, h, 1f / FPS, i / (float) FPS);
                    int floats = scene.build(faces, 1f, null, null, 0, w, h, i / (float) FPS, rects);
                    long dt = System.nanoTime() - t0;
                    if (rep > 0) times[n++] = dt; // the first run warms up the JIT
                    maxP = Math.max(maxP, scene.particles.count);
                    maxQ = Math.max(maxQ, floats / (6 * StickerScene.STRIDE));
                }
            }
            long[] s = java.util.Arrays.copyOf(times, n);
            java.util.Arrays.sort(s);
            long sum = 0;
            for (long v : s) sum += v;
            System.out.printf("%-16s %9.1f %9.1f %9.1f %7d %7d%n", st.id, sum / (double) n / 1000.0,
                    s[(int) (n * 0.95)] / 1000.0, s[n - 1] / 1000.0, maxP, maxQ);
        }
    }
}
