package com.facebeauty;

/**
 * Every sticker's art, drawn in code with {@link StickerBrush} (paths, gradients, outlines, soft
 * shadows): no image files, no third-party artwork. Cell painters work in a box 100 units wide
 * (height = 100 x the cell's aspect); face-paint painters work in canonical face UV units (0..1,
 * see {@link FaceMesh}).
 *
 * <p>Layout convention: parts are authored for an unmirrored picture, where the subject's right
 * (landmarks 33, 50, 234...) is on the image left, i.e. at negative x.
 */
final class StickerArt {

    private StickerArt() {
    }

    // ================================================================ specs

    static StickerSpec spec(String id) {
        StickerSpec s = new StickerSpec();
        switch (id) {
            case Stickers.CAT: cat(s); break;
            case Stickers.BUNNY: bunny(s); break;
            case Stickers.BEAR: bear(s); break;
            case Stickers.FLOWERS: flowerCrown(s); break;
            case Stickers.HEARTS: hearts(s); break;
            case Stickers.STARS: starCrown(s); break;
            case Stickers.GLASSES: glasses(s); break;
            case Stickers.MUSTACHE: mustache(s); break;
            case Stickers.CLOWN: clown(s); break;
            case Stickers.PIG: pig(s); break;
            case Stickers.DOG: dog(s); break;
            case Stickers.LOVE_BURST: loveBurst(s); break;
            case Stickers.ANGEL: angel(s); break;
            case Stickers.SNOW: snow(s); break;
            case Stickers.SAKURA: sakura(s); break;
            case Stickers.BUTTERFLIES: butterflies(s); break;
            case Stickers.PARTY: party(s); break;
            case Stickers.NEON: neon(s); break;
            case Stickers.FIRE: fire(s); break;
            case Stickers.FRECKLES: s.paint = StickerArt::freckles; break;
            case Stickers.GLITTER: glitterPaint(s); break;
            case Stickers.BINDI: bindiPaint(s); break;
            case Stickers.FLAG: flagPaint(s); break;
            case Stickers.WHISKERS: s.paint = StickerArt::whiskerPaint; break;
            case Stickers.GRID_2X2: grid(s, 2, 2, false); break;
            case Stickers.GRID_3X3: grid(s, 3, 3, false); break;
            case Stickers.MIRROR: grid(s, 2, 1, true); break;
            default: throw new IllegalArgumentException("Unknown sticker " + id);
        }
        return s;
    }

    private static void grid(StickerSpec s, int cols, int rows, boolean mirror) {
        s.gridCols = cols;
        s.gridRows = rows;
        s.gridMirror = mirror;
    }

    /** Top-of-head pair: anchored on the forehead top, behind it, mirrored on the other side. */
    private static StickerSpec.Part headPair(StickerSpec s, int cell, float ox, float oy, float depth, float width,
                                             float pivotY, float rotation) {
        StickerSpec.Part p = s.part(cell).anchor(FaceRegions.FOREHEAD).at(ox, oy, depth).width(width)
                .pivot(0.5f, pivotY).rotation(rotation);
        return p;
    }

    // Shared particle looks.
    private static final int[] GOLD = {0xFFFFE9A8, 0xFFFFD45E, 0xFFFFFFFF};
    private static final int[] PINKS = {0xFFFFFFFF, 0xFFFFD0E2, 0xFFFFB3CF};

    /** Tiny light sparks (additive glints) that pop out of something: hearts, noses, halos. */
    private static StickerSpec.Emitter sparks(StickerSpec s, int glint, int[] colors) {
        return s.emitter().cells(glint).velocity(90f, 360f, 0.5f, 1.3f).physics(0.3f, 3.5f)
                .life(0.3f, 0.55f).size(0.06f, 0.12f).sizeOverLife(0.4f, 0.2f, 0.2f).fade(0.05f, 0.5f)
                .spin(90f, 240f, 90f).colors(colors).additive().rate(0f, 40);
    }

    private static void cat(StickerSpec s) {
        int ear = s.cell(256, 256, StickerArt::catEar);
        int nose = s.cell(512, 256, StickerArt::catNose);
        // Right-hand ear (image right) leans outward = clockwise = negative. Ears spring with head
        // movement and twitch now and then.
        StickerSpec.Part e = headPair(s, ear, 0.52f, 0.28f, -0.35f, 0.68f, 0.92f, -14f)
                .spring(3.2f, 0.28f, 26f, 0f).twitch(4.5f);
        s.mirror(e);
        s.part(nose).anchor(StickerMath.NOSE_TIP).at(0f, 0.02f, 0f).width(1.75f).pivot(0.5f, 0.36f)
                .anim(StickerSpec.ANIM_WIGGLE, 0.035f, 1f, 0.2f).period(3.2f)
                .react(StickerSpec.TRIG_MOUTH, StickerSpec.REACT_SQUEAK, 0.08f);
    }

    private static void bunny(StickerSpec s) {
        int ear = s.cell(256, 512, StickerArt::bunnyEar);
        int nose = s.cell(128, 128, StickerArt::bunnyNose);
        StickerSpec.Part p = s.part(ear).anchor(FaceRegions.FOREHEAD).at(0.27f, 0.28f, -0.35f).width(0.52f)
                .pivot(0.5f, 0.95f).rotation(-9f).anim(StickerSpec.ANIM_SWAY, 3f, 0.45f, 0f)
                .spring(1.7f, 0.2f, 34f, 0f).twitch(5.5f);
        p.springMaxDeg = 30f;
        StickerSpec.Part q = s.mirror(p);
        q.phase = 0.3f;
        // The nose never stops twitching.
        s.part(nose).anchor(StickerMath.NOSE_TIP).at(0f, 0.02f, 0.02f).width(0.17f)
                .anim(StickerSpec.ANIM_WIGGLE, 0.09f, 1f, 0f).period(1.3f);
    }

    private static void bear(StickerSpec s) {
        int ear = s.cell(256, 256, StickerArt::bearEar);
        int nose = s.cell(256, 192, StickerArt::bearNose);
        StickerSpec.Part e = headPair(s, ear, 0.62f, 0.20f, -0.35f, 0.74f, 0.86f, -18f)
                .spring(3.8f, 0.3f, 18f, 0.05f).twitch(7f);
        s.mirror(e);
        s.part(nose).anchor(StickerMath.NOSE_TIP).at(0f, 0.01f, 0.03f).width(0.33f).pivot(0.5f, 0.45f)
                .react(StickerSpec.TRIG_MOUTH, StickerSpec.REACT_SQUEAK, 0.14f);
    }

    private static void flowerCrown(StickerSpec s) {
        int crown = s.cell(1024, 384, StickerArt::flowerCrownArt);
        int petal = s.cell(64, 80, StickerArt::petal);
        int petalW = s.cell(64, 80, StickerArt::petalWhite);
        int glint = s.cell(128, 128, StickerArt::glint);
        s.part(crown).anchor(FaceRegions.FOREHEAD).at(0f, 0.20f, -0.25f).width(2.15f).pivot(0.5f, 0.55f)
                .spring(2.6f, 0.35f, 4f, 0.12f);
        // Dew glints on the flowers, one at a time.
        float[][] g = {{-0.62f, 0.27f}, {-0.2f, 0.36f}, {0.3f, 0.34f}, {0.7f, 0.25f}, {0.02f, 0.40f}};
        for (int i = 0; i < g.length; i++) {
            s.part(glint).anchor(FaceRegions.FOREHEAD).at(g[i][0], g[i][1], -0.2f).width(0.24f).squash(0.6f)
                    .anim(StickerSpec.ANIM_FLASH, 0.55f, 1f, i * 0.2f).period(2.6f).additive();
        }
        // A few petals drift down from the crown.
        s.emitter().cells(petal, petal, petalW).area(0f, 0.25f, 1.0f, 0.08f).rate(1.4f, 8)
                .velocity(270f, 70f, 0.1f, 0.3f).physics(0.55f, 0.9f).life(2.4f, 3.4f).size(0.11f, 0.16f)
                .fade(0.08f, 0.25f).spin(30f, 90f, 360f).wobble(0.14f, 0.7f).flutter(0.8f).shade(0.12f);
    }

    private static void hearts(StickerSpec s) {
        int cheek = s.cell(256, 256, StickerArt::heartCheek);
        int heart = s.cell(128, 128, StickerArt::floatingHeart);
        int glint = s.cell(128, 128, StickerArt::glint);
        StickerSpec.Part c = s.part(cheek).anchor(50, 205).at(-0.02f, 0.03f, 0f).width(0.62f)
                .facing(-0.6f).anim(StickerSpec.ANIM_PULSE, 0.06f, 1.2f, 0f)
                .react(StickerSpec.TRIG_SMILE, StickerSpec.REACT_SQUEAK, 0.25f);
        s.mirror(c);
        // Hearts float up from the cheeks and pop into sparks; a smile or an open mouth sends more.
        int pop = s.emitters.size() + 2;
        for (int side = 0; side < 2; side++) {
            float ox = side == 0 ? -0.55f : 0.55f;
            s.emitter().cells(heart).area(ox, -0.1f, 0.12f, 0.06f).rate(0.9f, 10)
                    .burst(StickerSpec.TRIG_SMILE, 3)
                    .velocity(90f + (side == 0 ? 18f : -18f), 40f, 0.45f, 0.7f).physics(-0.12f, 0.35f)
                    .life(1.5f, 2.2f).size(0.14f, 0.24f).sizeOverLife(0.2f, 0.18f, 1.05f).fade(0.1f, 0.1f)
                    .spin(5f, 25f, 30f).wobble(0.07f, 0.9f).pop().onDeath(pop, 5);
        }
        sparks(s, glint, PINKS);
        mouthHearts(s, heart, pop, 3, 0f);
    }

    /** Hearts that fly out of both mouth corners on an open mouth (sideways, then up). */
    private static void mouthHearts(StickerSpec s, int heart, int pop, int burst, float stream) {
        for (int side = 0; side < 2; side++) {
            StickerSpec.Emitter e = s.emitter().cells(heart).anchor(side == 0 ? 61 : 291).area(0f, 0f, 0.04f, 0.04f)
                    .burst(StickerSpec.TRIG_MOUTH, burst).velocity(side == 0 ? 165f : 15f, 45f, 1.6f, 2.6f)
                    .physics(-0.9f, 1.3f).life(1.2f, 1.7f).size(0.16f, 0.28f).sizeOverLife(0.15f, 0.15f, 1.1f)
                    .fade(0.03f, 0.1f).spin(20f, 60f, 40f).wobble(0.05f, 1.2f).pop().onDeath(pop, 4).rate(0f, 15);
            if (stream > 0f) e.rateWhile(StickerSpec.TRIG_MOUTH).rate(stream, 15);
        }
    }

    private static void starCrown(StickerSpec s) {
        int star = s.cell(128, 128, StickerArt::goldStar);
        int sparkle = s.cell(128, 128, StickerArt::sparkle);
        int halo = s.cell(128, 128, glow(0xFFFFD36B));
        int glint = s.cell(128, 128, StickerArt::glint);
        // An arc of stars and sparkles over the head, each twinkling on its own beat, with a soft
        // glow behind the stars.
        int n = 9;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < n; i++) {
                float a = (i - (n - 1) / 2f) / ((n - 1) / 2f); // -1..1
                double ang = a * Math.toRadians(74);
                float ox = 0.80f * (float) Math.sin(ang);
                float oy = 0.06f + 0.36f * (float) Math.cos(ang);
                boolean big = i % 2 == 0;
                float w = big ? (i == n / 2 ? 0.52f : 0.40f - 0.06f * Math.abs(a)) : 0.30f;
                if (pass == 0) {
                    if (!big) continue;
                    s.part(halo).anchor(FaceRegions.FOREHEAD).at(ox, oy, -0.25f).width(w * 1.9f).squash(0.6f)
                            .anim(StickerSpec.ANIM_GLOW, 0.55f, 0.7f, i * 0.37f).additive();
                    continue;
                }
                s.part(big ? star : sparkle).anchor(FaceRegions.FOREHEAD).at(ox, oy, -0.25f).width(w)
                        .rotation(big ? -a * 18f : 0f).squash(0.6f)
                        .anim(StickerSpec.ANIM_TWINKLE, big ? 0.07f : 0.16f, big ? 0.7f : 1.3f, i * 0.37f)
                        .spring(3f, 0.3f, 0f, 0.08f);
            }
        }
        // Sparkles keep popping around the arc; a smile or a blink makes a shower.
        s.emitter().cells(glint).anchor(FaceRegions.FOREHEAD).area(0f, 0.32f, 0.85f, 0.22f).rate(6f, 26)
                .burst(StickerSpec.TRIG_SMILE, 12).burst(StickerSpec.TRIG_BLINK, 8)
                .velocity(90f, 360f, 0.02f, 0.12f).physics(-0.05f, 1f).life(0.45f, 0.85f).size(0.09f, 0.17f)
                .sizeOverLife(0.1f, 0.4f, 0.1f).fade(0.1f, 0.3f).spin(60f, 180f, 90f).colors(GOLD).additive();
    }

    private static void glasses(StickerSpec s) {
        int g = s.cell(512, 256, StickerArt::bigGlasses);
        int glint = s.frames(8, 256, 128, StickerArt::lensGlint);
        // Glasses bounce on the nose, shake on a nod, and a glint sweeps across the lenses.
        s.part(g).anchor(33, 133, 362, 263).at(0f, 0.0f, 0.15f).width(1.62f).pivot(0.5f, 0.5f)
                .spring(4.5f, 0.25f, 0f, 0.22f).react(StickerSpec.TRIG_NOD, StickerSpec.REACT_SHAKE, 7f);
        s.part(glint).anchor(33, 133, 362, 263).at(0f, 0.0f, 0.16f).width(1.62f).pivot(0.5f, 0.5f)
                .anim(StickerSpec.ANIM_FLIPBOOK, 0f, 18f, 0f).frames(8).period(2.8f).additive()
                .spring(4.5f, 0.25f, 0f, 0.22f).react(StickerSpec.TRIG_NOD, StickerSpec.REACT_SHAKE, 7f);
    }

    private static void mustache(StickerSpec s) {
        int m = s.cell(512, 192, StickerArt::mustacheArt);
        int glint = s.cell(128, 128, StickerArt::glint);
        s.part(m).anchor(164, 0).at(0f, 0.01f, 0.06f).width(1.0f).pivot(0.5f, 0.35f)
                .react(StickerSpec.TRIG_MOUTH, StickerSpec.REACT_SQUEAK, 0.22f)
                .anim(StickerSpec.ANIM_WIGGLE, 0.05f, 1f, 0.5f).period(4f);
        // A gleam on the waxed tip now and then.
        s.part(glint).anchor(164, 0).at(0.44f, 0.06f, 0.06f).width(0.2f)
                .anim(StickerSpec.ANIM_FLASH, 0.5f, 1f, 0.3f).period(3.4f).additive();
    }

    private static void clown(StickerSpec s) {
        int nose = s.cell(128, 128, StickerArt::clownNose);
        int hair = s.cell(256, 256, StickerArt::clownHair);
        int glint = s.cell(128, 128, StickerArt::glint);
        int conf = s.cell(32, 64, confetti(0xFFFF4D6D));
        int conf2 = s.cell(32, 64, confetti(0xFFFFD60A));
        int conf3 = s.cell(32, 64, confetti(0xFF3A86FF));
        int conf4 = s.cell(32, 64, confetti(0xFF4CC96B));
        StickerSpec.Part h = s.part(hair).anchor(FaceRegions.FOREHEAD).at(0.80f, -0.12f, -0.55f).width(0.95f)
                .pivot(0.35f, 0.55f).rotation(-8f).spring(2.4f, 0.25f, 14f, 0.2f);
        s.mirror(h);
        // Honk: the nose squeaks (squash and stretch) when the mouth opens, with a pop of confetti.
        s.part(nose).anchor(StickerMath.NOSE_TIP).at(0f, 0.0f, 0.10f).width(0.48f)
                .react(StickerSpec.TRIG_MOUTH, StickerSpec.REACT_SQUEAK, 0.32f);
        s.emitter().cells(conf, conf2, conf3, conf4).anchor(StickerMath.NOSE_TIP).area(0f, 0f, 0.1f, 0.1f)
                .burst(StickerSpec.TRIG_MOUTH, 16).rate(0f, 32).velocity(90f, 200f, 1.2f, 2.2f)
                .physics(1.6f, 2.2f).life(0.9f, 1.4f).size(0.06f, 0.09f).fade(0.02f, 0.3f)
                .spin(200f, 500f, 360f).flutter(2f);
        s.emitter().cells(glint).anchor(StickerMath.NOSE_TIP).area(0f, 0f, 0.15f, 0.15f)
                .burst(StickerSpec.TRIG_MOUTH, 6).rate(0f, 12).velocity(90f, 360f, 0.5f, 1f)
                .physics(0f, 3f).life(0.3f, 0.5f).size(0.12f, 0.2f).sizeOverLife(0.3f, 0.3f, 0.2f)
                .spin(60f, 200f, 90f).colors(GOLD).additive();
    }

    private static void pig(StickerSpec s) {
        int ear = s.cell(256, 256, StickerArt::pigEar);
        int snout = s.cell(256, 192, StickerArt::pigSnout);
        StickerSpec.Part e = headPair(s, ear, 0.60f, 0.20f, -0.35f, 0.58f, 0.88f, -28f)
                .spring(2.4f, 0.22f, 30f, 0f).twitch(5f);
        s.mirror(e);
        s.part(snout).anchor(StickerMath.NOSE_TIP).at(0f, -0.03f, 0.12f).width(0.56f)
                .anim(StickerSpec.ANIM_WIGGLE, 0.06f, 1f, 0f).period(2.2f)
                .react(StickerSpec.TRIG_MOUTH, StickerSpec.REACT_SQUEAK, 0.22f);
    }

    private static void dog(StickerSpec s) {
        int ear = s.cell(256, 512, StickerArt::dogEar);
        int nose = s.cell(256, 192, StickerArt::dogNose);
        int tongue = s.cell(256, 256, StickerArt::dogTongue);
        // Long ears hang from the top and swing like pendulums.
        StickerSpec.Part e = s.part(ear).anchor(FaceRegions.FOREHEAD).at(0.70f, 0.14f, -0.45f).width(0.64f)
                .pivot(0.45f, 0.06f).rotation(12f).anim(StickerSpec.ANIM_SWAY, 2.5f, 0.4f, 0f)
                .spring(1.5f, 0.18f, 36f, 0f).twitch(6f);
        e.springMaxDeg = 32f;
        s.mirror(e);
        s.part(nose).anchor(StickerMath.NOSE_TIP).at(0f, 0.0f, 0.08f).width(0.50f).pivot(0.5f, 0.45f)
                .anim(StickerSpec.ANIM_WIGGLE, 0.06f, 1f, 0.4f).period(2.6f);
        // The tongue pops out with a bounce while the mouth is open, and pants.
        s.part(tongue).anchor(StickerMath.LOWER_LIP).at(0f, 0.02f, 0.02f).width(0.40f).pivot(0.5f, 0.12f)
                .showWhile(StickerSpec.TRIG_MOUTH).anim(StickerSpec.ANIM_SWAY, 5f, 2.2f, 0f);
    }

    // ================================================================ magic (particles + glow)

    private static void loveBurst(StickerSpec s) {
        int heart = s.cell(128, 128, StickerArt::floatingHeart);
        int glowPink = s.cell(128, 128, glow(0xFFFF5C9A));
        int blush = s.cell(128, 128, glow(0xFFFF6F9F, 0.45f));
        int glint = s.cell(128, 128, StickerArt::glint);
        // A rosy glow on both cheeks, breathing.
        StickerSpec.Part c = s.part(blush).anchor(50, 205).at(-0.05f, 0.02f, 0f).width(0.7f).facing(-0.6f)
                .anim(StickerSpec.ANIM_GLOW, 0.4f, 0.8f, 0f).additive();
        s.mirror(c);
        int pop = 2;
        // 0: hearts drift down over the whole picture.
        s.emitter().cells(heart).screenTop().rate(1.6f, 14).velocity(270f, 25f, 0.5f, 0.9f)
                .physics(0.15f, 0.3f).life(5f, 7f).size(0.3f, 0.55f).fade(0.05f, 0.15f)
                .spin(10f, 40f, 50f).wobble(0.35f, 0.4f).back();
        // 1: soft pink bokeh behind them.
        s.emitter().cells(glowPink).screenTop().rate(0.8f, 8).velocity(270f, 30f, 0.25f, 0.5f)
                .life(6f, 8f).size(0.5f, 1.0f).fade(0.2f, 0.3f).wobble(0.4f, 0.2f).colors(0x99FFFFFF)
                .additive().back();
        // 2: the sparks hearts pop into.
        sparks(s, glint, PINKS).rate(0f, 60);
        // 3, 4: open the mouth: hearts stream out of both corners and pop.
        mouthHearts(s, heart, pop, 5, 3.5f);
    }

    private static void angel(StickerSpec s) {
        int ring = s.cell(512, 192, StickerArt::haloRing);
        int haloGlow = s.cell(512, 192, glow(0xFFFFE08A));
        int wing = s.cell(256, 256, StickerArt::angelWing);
        int dust = s.cell(64, 64, glow(0xFFFFE6A0));
        int glint = s.cell(128, 128, StickerArt::glint);
        StickerSpec.Part w = s.part(wing).anchor(FaceRegions.LEFT_CHEEK).at(0.1f, 0.3f, -0.6f).width(1.15f)
                .pivot(0.1f, 0.62f).rotation(4f).squash(0.5f).facing(0.55f).anim(StickerSpec.ANIM_SWAY, 6f, 0.45f, 0f)
                .spring(2f, 0.3f, 10f, 0f);
        s.mirror(w);
        s.part(haloGlow).anchor(FaceRegions.FOREHEAD).at(0f, 0.62f, -0.1f).width(1.9f).squash(0.3f)
                .anim(StickerSpec.ANIM_GLOW, 0.45f, 0.6f, 0f).additive().spring(2.2f, 0.3f, 0f, 0.35f);
        s.part(ring).anchor(FaceRegions.FOREHEAD).at(0f, 0.62f, -0.1f).width(1.45f).squash(0.3f)
                .anim(StickerSpec.ANIM_BOB, 0.035f, 0.6f, 0f).additive().spring(2.2f, 0.3f, 0f, 0.35f)
                .react(StickerSpec.TRIG_BLINK, StickerSpec.REACT_FLASH, 0.8f);
        // Golden dust rising around the head; glints dancing on the halo.
        s.emitter().cells(dust).contour(-0.3f, 0.12f).rate(12f, 40).velocity(90f, 50f, 0.12f, 0.3f)
                .screenDir().physics(-0.12f, 0.6f).life(1.4f, 2.4f).size(0.05f, 0.11f).fade(0.2f, 0.4f)
                .wobble(0.05f, 0.8f).colors(GOLD).additive();
        s.emitter().cells(glint).anchor(FaceRegions.FOREHEAD).ring(0f, 0.62f, 0.68f, 0.12f).rate(3.5f, 14)
                .burst(StickerSpec.TRIG_BLINK, 8).velocity(90f, 360f, 0f, 0.1f).life(0.45f, 0.8f)
                .size(0.12f, 0.2f).sizeOverLife(0.1f, 0.4f, 0.1f).fade(0.1f, 0.3f).spin(60f, 160f, 90f)
                .colors(GOLD).additive();
    }

    private static void snow(StickerSpec s) {
        int flake = s.cell(128, 128, StickerArt::snowflake);
        int dot = s.cell(64, 64, glow(0xFFFFFFFF));
        int frost = s.cell(128, 128, glow(0xFFDDF0FF));
        int halo = s.cell(128, 128, glow(0xFFBFE3FF));
        // A tiara of ice crystals, glinting.
        int n = 5;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < n; i++) {
                float a = (i - (n - 1) / 2f) / ((n - 1) / 2f);
                double ang = a * Math.toRadians(62);
                float ox = 0.66f * (float) Math.sin(ang);
                float oy = 0.12f + 0.3f * (float) Math.cos(ang);
                float w = (i == n / 2 ? 0.42f : 0.3f) - 0.04f * Math.abs(a);
                if (pass == 0) {
                    s.part(halo).anchor(FaceRegions.FOREHEAD).at(ox, oy, -0.25f).width(w * 2f).squash(0.6f)
                            .anim(StickerSpec.ANIM_GLOW, 0.6f, 0.5f, i * 0.31f).additive();
                } else {
                    s.part(flake).anchor(FaceRegions.FOREHEAD).at(ox, oy, -0.25f).width(w).squash(0.6f)
                            .rotation(-a * 15f).anim(StickerSpec.ANIM_SPIN, a >= 0 ? 12f : -12f, 1f, 0f);
                }
            }
        }
        // Near flakes (big, fast, few) and far snow (small, slow, many) over the whole picture.
        s.emitter().cells(flake).screenTop().rate(2.2f, 18).velocity(270f, 25f, 1.5f, 2.1f)
                .life(6f, 8f).size(0.22f, 0.38f).fade(0.03f, 0.1f).spin(15f, 50f, 360f).wobble(0.35f, 0.3f);
        s.emitter().cells(dot, dot, flake).screenTop().rate(9f, 80).velocity(270f, 20f, 0.8f, 1.3f)
                .life(8f, 11f).size(0.06f, 0.14f).fade(0.05f, 0.1f).spin(10f, 30f, 360f).wobble(0.2f, 0.45f)
                .colors(0xDDFFFFFF, 0xAAFFFFFF).back();
        // Frosty breath while the mouth is open.
        s.emitter().cells(frost).anchor(13, 14).area(0f, -0.05f, 0.08f, 0.04f).rateWhile(StickerSpec.TRIG_MOUTH)
                .rate(12f, 24).burst(StickerSpec.TRIG_MOUTH, 4).velocity(270f, 80f, 0.5f, 0.9f).physics(-0.15f, 1.8f)
                .life(0.9f, 1.4f).size(0.25f, 0.4f).sizeOverLife(0.3f, 0.6f, 2.2f).fade(0.15f, 0.6f)
                .spin(10f, 40f, 360f).colors(0x88FFFFFF).prewarm(0f);
    }

    private static void sakura(StickerSpec s) {
        int petal = s.cell(64, 80, StickerArt::petal);
        int petal2 = s.cell(64, 80, StickerArt::petalWhite);
        int bokeh = s.cell(128, 128, glow(0xFFFF9EC4));
        int clip = s.cell(256, 192, StickerArt::sakuraClip);
        StickerSpec.Part c = s.part(clip).anchor(FaceRegions.FOREHEAD).at(0.62f, 0.12f, -0.4f).width(0.72f)
                .rotation(-24f).spring(3f, 0.3f, 8f, 0.06f);
        s.mirror(c);
        // Petals tumble down through the picture and off the hair clips.
        s.emitter().cells(petal, petal, petal2).screenTop().rate(4.5f, 40).velocity(270f, 40f, 0.6f, 1.1f)
                .physics(0.35f, 0.6f).life(6f, 8f).size(0.14f, 0.26f).fade(0.03f, 0.12f).spin(40f, 140f, 360f)
                .wobble(0.4f, 0.35f).flutter(0.7f).shade(0.15f);
        s.emitter().cells(petal, petal2).anchor(FaceRegions.FOREHEAD).area(0f, 0.3f, 0.95f, 0.1f).rate(1.6f, 10)
                .velocity(270f, 60f, 0.1f, 0.3f).physics(0.5f, 0.9f).life(2.5f, 3.5f).size(0.1f, 0.15f)
                .fade(0.1f, 0.25f).spin(40f, 120f, 360f).wobble(0.12f, 0.7f).flutter(0.9f).shade(0.12f);
        s.emitter().cells(bokeh).screenTop().rate(0.9f, 9).velocity(270f, 30f, 0.25f, 0.5f).life(7f, 9f)
                .size(0.45f, 0.9f).fade(0.25f, 0.3f).wobble(0.3f, 0.2f).colors(0x88FFFFFF).additive().back();
    }

    private static void butterflies(StickerSpec s) {
        int[][] wings = {{0xFF7FE3FF, 0xFF1F6FEA}, {0xFFFFC2E0, 0xFFE8459A}, {0xFFFFF0A0, 0xFFFF9A1C}};
        int[] glows = {0xFFB5ECFF, 0xFFFFC7E3, 0xFFFFE2A6};
        float[][] orbit = {{1.2f, 0.28f, 0.16f, 0f, 0.42f}, {1.05f, 0.22f, 0.19f, 0.36f, 0.55f},
                {1.32f, 0.32f, 0.14f, 0.7f, 0.3f}};
        for (int i = 0; i < wings.length; i++) {
            int b = s.cell(128, 128, butterfly(wings[i][0], wings[i][1]));
            int dust = s.cell(64, 64, glow(glows[i]));
            int part = s.nextPart();
            float dir = i == 1 ? -1f : 1f; // one flies the other way round
            s.part(b).anchor(FaceRegions.FOREHEAD).at(0f, orbit[i][4] - 0.25f, -0.3f).width(0.5f - 0.04f * i)
                    .squash(0.3f).anim(StickerSpec.ANIM_ORBIT, dir * orbit[i][0], orbit[i][2], orbit[i][3])
                    .amp2(orbit[i][1]).flap(0.7f, 6f + i);
            s.emitter().cells(dust).fromPart(part, 0.06f).rate(18f, 30).velocity(270f, 120f, 0.05f, 0.2f)
                    .physics(0.25f, 1.5f).life(0.6f, 1.1f).size(0.05f, 0.11f).sizeOverLife(1f, 0f, 0.2f)
                    .fade(0.05f, 0.6f).colors(0xFFFFFFFF, 0xDDFFFFFF).additive().back();
        }
    }

    private static void party(StickerSpec s) {
        int hat = s.cell(256, 320, StickerArt::partyHat);
        int[] cols = {0xFFFFD23F, 0xFFFF5D8F, 0xFF3BCEAC, 0xFF7B6CF6, 0xFFFF8C42};
        int[] conf = new int[cols.length + 1];
        for (int i = 0; i < cols.length; i++) conf[i] = s.cell(32, 64, confetti(cols[i]));
        conf[cols.length] = s.cell(32, 64, confetti(0xFFE8B84A)); // gold
        int glint = s.cell(128, 128, StickerArt::glint);
        s.part(hat).anchor(FaceRegions.FOREHEAD).at(0.28f, 0.22f, -0.2f).width(0.78f).pivot(0.5f, 0.9f)
                .rotation(-16f).spring(2.4f, 0.22f, 22f, 0f).react(StickerSpec.TRIG_MOUTH, StickerSpec.REACT_SQUEAK, 0.12f);
        s.emitter().cells(conf).screenTop().rate(7f, 60).velocity(270f, 30f, 0.6f, 1.2f).physics(1.4f, 1.3f)
                .life(6f, 8f).size(0.12f, 0.18f).fade(0.02f, 0.08f).spin(120f, 360f, 360f).wobble(0.15f, 0.8f)
                .flutter(1.8f).shade(0.1f);
        s.emitter().cells(glint).screenTop().rate(2.5f, 16).velocity(270f, 30f, 0.5f, 1f).physics(1f, 1.2f)
                .life(6f, 8f).size(0.08f, 0.14f).fade(0.05f, 0.1f).spin(90f, 200f, 90f).flutter(1.1f)
                .colors(GOLD).additive();
        // Open the mouth: confetti cannons from both cheeks.
        for (int side = 0; side < 2; side++) {
            s.emitter().cells(conf).anchor(side == 0 ? 234 : 454).area(0f, -0.1f, 0.05f, 0.05f)
                    .burst(StickerSpec.TRIG_MOUTH, 22).rate(0f, 26)
                    .velocity(side == 0 ? 115f : 65f, 35f, 3.0f, 5.0f).physics(2.6f, 1.6f).life(1.8f, 2.6f)
                    .size(0.1f, 0.16f).fade(0.01f, 0.2f).spin(200f, 600f, 360f).flutter(2.4f).shade(0.1f);
        }
    }

    private static void neon(StickerSpec s) {
        int lens = s.cell(512, 256, StickerArt::neonLens);
        int frame = s.cell(512, 256, StickerArt::neonGlasses);
        int glint = s.cell(128, 128, StickerArt::glint);
        int pinkGlow = s.cell(64, 64, glow(0xFFFF4FB8));
        int cyanGlow = s.cell(64, 64, glow(0xFF4FE6FF));
        s.part(lens).anchor(33, 133, 362, 263).at(0f, 0.02f, 0.15f).width(1.7f).spring(4.5f, 0.25f, 0f, 0.2f);
        s.part(frame).anchor(33, 133, 362, 263).at(0f, 0.02f, 0.16f).width(1.7f).spring(4.5f, 0.25f, 0f, 0.2f)
                .anim(StickerSpec.ANIM_GLOW, 0.3f, 1.1f, 0f).additive()
                .react(StickerSpec.TRIG_BLINK, StickerSpec.REACT_FLASH, 1.3f);
        // Neon sparks crackle off the frames; a blink fires a burst.
        s.emitter().cells(pinkGlow, cyanGlow).anchor(33, 133, 362, 263).ring(0f, 0.02f, 0.85f, 0.32f)
                .rate(9f, 30).burst(StickerSpec.TRIG_BLINK, 14).velocity(90f, 360f, 0.15f, 0.5f)
                .physics(0.2f, 1.5f).life(0.4f, 0.8f).size(0.08f, 0.15f).sizeOverLife(1f, 0f, 0.2f)
                .fade(0.05f, 0.5f).additive();
        s.emitter().cells(glint).anchor(33, 133, 362, 263).ring(0f, 0.02f, 0.8f, 0.3f).rate(1.5f, 6)
                .life(0.4f, 0.6f).size(0.16f, 0.24f).sizeOverLife(0.1f, 0.4f, 0.1f).fade(0.1f, 0.3f)
                .spin(80f, 160f, 90f).colors(0xFFFFE0F4, 0xFFE0FBFF).additive();
    }

    private static void fire(StickerSpec s) {
        int flame = s.cell(64, 128, StickerArt::flame);
        int flame2 = s.cell(64, 128, StickerArt::flameHot);
        int ember = s.cell(64, 64, glow(0xFFFFB347));
        int heat = s.cell(256, 128, glow(0xFFFF7A1E, 0.35f));
        // Heat haze behind the flames, flickering.
        s.part(heat).anchor(FaceRegions.FOREHEAD).at(0f, 0.3f, -0.2f).width(3.0f).squash(0.4f)
                .anim(StickerSpec.ANIM_GLOW, 0.35f, 2.7f, 0f).additive();
        // Many small tongues lick up from the top of the head's outline (they live in the picture,
        // so they trail when the head moves), yellow-white when born, deep red as they die.
        s.emitter().cells(flame, flame, flame2).contour(0.15f, 0.42f).rate(120f, 112)
                .velocity(90f, 24f, 0.8f, 1.4f).screenDir().physics(-1.4f, 1.2f).life(0.35f, 0.65f)
                .size(0.26f, 0.44f).sizeOverLife(0.45f, 0.3f, 0.15f).fade(0.15f, 0.6f).spin(0f, 30f, 14f)
                .wobble(0.035f, 2.6f).colors(0x80FFFFFF, 0x70FFF0D0).colorEnd(0x60FF2A0A).additive().back();
        s.emitter().cells(ember).contour(0.1f, 0.5f).rate(10f, 30).velocity(90f, 50f, 0.8f, 1.6f).screenDir()
                .physics(-0.3f, 0.8f).life(0.8f, 1.5f).size(0.035f, 0.07f).fade(0.1f, 0.4f)
                .wobble(0.06f, 3f).colorEnd(0x80FF4020).additive();
    }

    // ================================================================ shared helpers

    /** Draws the current path as a soft drop shadow (call before the fill). */
    private static void shadow(StickerBrush b, float dx, float dy, float blur, int color) {
        b.save();
        b.translate(dx, dy);
        b.blur(blur);
        b.solid(color);
        b.fill();
        b.blur(0f);
        b.restore();
    }

    private static void heartPath(StickerBrush b, float cx, float cy, float s) {
        b.begin();
        b.moveTo(cx, cy + 0.42f * s);
        b.cubicTo(cx - 0.14f * s, cy + 0.30f * s, cx - 0.5f * s, cy + 0.08f * s, cx - 0.5f * s, cy - 0.16f * s);
        b.cubicTo(cx - 0.5f * s, cy - 0.40f * s, cx - 0.22f * s, cy - 0.52f * s, cx, cy - 0.29f * s);
        b.cubicTo(cx + 0.22f * s, cy - 0.52f * s, cx + 0.5f * s, cy - 0.40f * s, cx + 0.5f * s, cy - 0.16f * s);
        b.cubicTo(cx + 0.5f * s, cy + 0.08f * s, cx + 0.14f * s, cy + 0.30f * s, cx, cy + 0.42f * s);
        b.close();
    }

    /** n-pointed star with rounded tips. */
    private static void starPath(StickerBrush b, float cx, float cy, float rOut, float rIn, int n, float round) {
        b.begin();
        int m = 2 * n;
        for (int i = 0; i <= m; i++) {
            int k = i % m;
            double a = -Math.PI / 2 + k * Math.PI / n;
            float r = (k % 2 == 0) ? rOut : rIn;
            float x = cx + r * (float) Math.cos(a), y = cy + r * (float) Math.sin(a);
            if (k % 2 == 0) {
                // Round the tip: approach along both edges and curve through the point.
                double aPrev = a - Math.PI / n, aNext = a + Math.PI / n;
                float px = cx + rIn * (float) Math.cos(aPrev), py = cy + rIn * (float) Math.sin(aPrev);
                float nx = cx + rIn * (float) Math.cos(aNext), ny = cy + rIn * (float) Math.sin(aNext);
                float ax = x + (px - x) * round, ay = y + (py - y) * round;
                float bx = x + (nx - x) * round, by = y + (ny - y) * round;
                if (i == 0) b.moveTo(ax, ay);
                else b.lineTo(ax, ay);
                b.quadTo(x, y, bx, by);
            } else {
                b.lineTo(x, y);
            }
        }
        b.close();
    }

    /** Four-point twinkle with concave sides. */
    private static void sparklePath(StickerBrush b, float cx, float cy, float r, float waist) {
        float w = r * waist;
        b.begin();
        b.moveTo(cx, cy - r);
        b.quadTo(cx + w, cy - w, cx + r, cy);
        b.quadTo(cx + w, cy + w, cx, cy + r);
        b.quadTo(cx - w, cy + w, cx - r, cy);
        b.quadTo(cx - w, cy - w, cx, cy - r);
        b.close();
    }

    /** Glossy highlight: a soft white ellipse. */
    private static void gloss(StickerBrush b, float cx, float cy, float rx, float ry, float rotDeg, int alpha) {
        b.save();
        b.translate(cx, cy);
        b.rotate(rotDeg);
        b.begin();
        b.oval(0f, 0f, rx, ry);
        b.radial(0f, 0f, Math.max(rx, ry), new int[]{(alpha << 24) | 0xFFFFFF, 0x00FFFFFF}, null);
        b.fill();
        b.restore();
    }

    // ================================================================ cute

    private static void catEarPath(StickerBrush b, float inset) {
        float i = inset;
        b.begin();
        b.moveTo(10 + i * 1.1f, 94 - i * 0.5f);
        b.cubicTo(13 + i, 62, 28 + i * 0.6f, 22 + i * 1.3f, 45, 9 + i * 1.6f);
        b.quadTo(50, 5 + i * 1.6f, 55, 9 + i * 1.6f);
        b.cubicTo(72 - i * 0.6f, 22 + i * 1.3f, 87 - i, 62, 90 - i * 1.1f, 94 - i * 0.5f);
        b.quadTo(50, 101 - i * 0.6f, 10 + i * 1.1f, 94 - i * 0.5f);
        b.close();
    }

    static void catEar(StickerBrush b, float w, float h) {
        catEarPath(b, 0f);
        shadow(b, 1.5f, 2.5f, 3f, 0x55000000);
        b.linear(0, 5, 0, 100, new int[]{0xFF4A3F3B, 0xFF2E2725}, null);
        b.fill();
        // Inner ear: pink, darker at the base, with a soft inner shadow line.
        catEarPath(b, 13f);
        b.radial(50, 92, 70, new int[]{0xFFF59AB4, 0xFFFFC4D3, 0xFFFFD9E2}, new float[]{0f, 0.6f, 1f});
        b.fill();
        b.solid(0x40000000);
        b.stroke(1.2f);
        // Fur tufts from the inner base.
        b.begin();
        for (int k = 0; k < 5; k++) {
            float x = 32 + k * 9f, lean = (k - 2f) * 3.5f;
            float top = 66 - (k == 2 ? 12 : (k == 1 || k == 3 ? 7 : 0));
            b.moveTo(x - 1.6f, 93);
            b.quadTo(x - 1f + lean * 0.3f, 80, x + lean, top);
            b.quadTo(x + 1f + lean * 0.4f, 80, x + 1.6f, 93);
            b.close();
        }
        b.blur(0.4f);
        b.solidFill(0xEFFFFFFF);
        b.blur(0f);
        // Rim light along the outer edge.
        b.begin();
        b.moveTo(16, 84);
        b.cubicTo(19, 60, 30, 28, 45, 13);
        b.solidStroke(0x55FFFFFF, 2f);
        catEarPath(b, 0f);
        b.solidStroke(0xFF1C1716, 1.6f);
    }

    static void catNose(StickerBrush b, float w, float h) {
        // Whiskers first, with a light halo so they read on dark skin too.
        float[][] wh = {{-1f, 15f, 4f}, {-1f, 22f, 0f}, {-1f, 29f, -4.5f}};
        for (int pass = 0; pass < 2; pass++) {
            b.begin();
            for (float[] k : wh) {
                for (int side = -1; side <= 1; side += 2) {
                    float y0 = k[1] + 3f, y1 = k[1] - k[2] * 1.4f;
                    b.moveTo(50 + side * 11f, y0);
                    b.quadTo(50 + side * 30f, (y0 + y1) * 0.5f - 2.5f, 50 + side * 47f, y1);
                }
            }
            if (pass == 0) b.solidStroke(0x70FFFFFF, 2.6f);
            else b.solidStroke(0xFF2B2224, 1.1f);
        }
        // Whisker pads: three dots each side.
        b.begin();
        for (int side = -1; side <= 1; side += 2) {
            b.circle(50 + side * 8f, 22.5f, 0.9f);
            b.circle(50 + side * 11.5f, 21f, 0.9f);
            b.circle(50 + side * 10f, 25.5f, 0.9f);
        }
        b.solidFill(0xCC3A2C2E);
        // Nose: soft pink rounded triangle.
        b.begin();
        b.moveTo(43, 13.5f);
        b.quadTo(50, 10.5f, 57, 13.5f);
        b.quadTo(60.5f, 15.5f, 56, 20.5f);
        b.quadTo(51.5f, 25f, 50, 25f);
        b.quadTo(48.5f, 25f, 44, 20.5f);
        b.quadTo(39.5f, 15.5f, 43, 13.5f);
        b.close();
        shadow(b, 0.4f, 0.8f, 1.2f, 0x50000000);
        b.radial(48, 14, 13, new int[]{0xFFFFC2D1, 0xFFF28BA8, 0xFFD45C7F}, new float[]{0f, 0.55f, 1f});
        b.fill();
        b.solidStroke(0xFF8A3550, 0.8f);
        gloss(b, 47.5f, 15f, 3.2f, 1.6f, -10f, 0xD0);
        // Little mouth below the nose.
        b.begin();
        b.moveTo(50, 25);
        b.lineTo(50, 28);
        b.moveTo(44.5f, 29.5f);
        b.quadTo(47.5f, 32f, 50, 28);
        b.quadTo(52.5f, 32f, 55.5f, 29.5f);
        b.solidStroke(0xCC6B3141, 0.9f);
    }

    private static void bunnyEarPath(StickerBrush b, float i) {
        b.begin();
        b.moveTo(35 + i * 0.6f, 191);
        b.cubicTo(20 + i, 150, 7 + i, 72, 21 + i, 30 + i * 0.6f);
        b.cubicTo(30 + i * 0.6f, 5 + i * 1.4f, 70 - i * 0.6f, 5 + i * 1.4f, 79 - i, 30 + i * 0.6f);
        b.cubicTo(93 - i, 72, 80 - i, 150, 65 - i * 0.6f, 191);
        b.quadTo(50, 194, 35 + i * 0.6f, 191);
        b.close();
    }

    static void bunnyEar(StickerBrush b, float w, float h) {
        bunnyEarPath(b, 0f);
        shadow(b, 1.5f, 3f, 3.5f, 0x50000000);
        b.radial(38, 70, 120, new int[]{0xFFFFFFFF, 0xFFF4EFF0, 0xFFD9CFD2}, new float[]{0f, 0.6f, 1f});
        b.fill();
        bunnyEarPath(b, 15f);
        b.linear(0, 20, 0, 200, new int[]{0xFFFFD3DE, 0xFFF7A9BE, 0xFFEE8EA9}, new float[]{0f, 0.55f, 1f});
        b.fill();
        b.blur(1.5f);
        b.solidStroke(0x30A0405A, 2.5f);
        b.blur(0f);
        // Vein-like soft centre line.
        b.begin();
        b.moveTo(50, 185);
        b.cubicTo(47, 140, 46, 90, 50, 40);
        b.blur(2f);
        b.solidStroke(0x40FFFFFF, 3f);
        b.blur(0f);
        bunnyEarPath(b, 0f);
        b.solidStroke(0xFF9E8F94, 1.4f);
    }

    static void bunnyNose(StickerBrush b, float w, float h) {
        b.begin();
        b.moveTo(18, 30);
        b.quadTo(50, 10, 82, 30);
        b.quadTo(92, 46, 66, 70);
        b.quadTo(50, 84, 34, 70);
        b.quadTo(8, 46, 18, 30);
        b.close();
        shadow(b, 1.5f, 3f, 4f, 0x50000000);
        b.radial(42, 34, 56, new int[]{0xFFFFD0DC, 0xFFF59AB2, 0xFFDB6F8F}, new float[]{0f, 0.55f, 1f});
        b.fill();
        b.solidStroke(0xFFA54766, 2.6f);
        gloss(b, 40, 34, 15, 7, -10f, 0xD0);
    }

    static void bearEar(StickerBrush b, float w, float h) {
        b.begin();
        b.circle(50, 52, 42);
        shadow(b, 1.5f, 2.5f, 3f, 0x55000000);
        b.radial(40, 38, 60, new int[]{0xFFB98257, 0xFF8E5A35, 0xFF5E3A20}, new float[]{0f, 0.6f, 1f});
        b.fill();
        b.solidStroke(0xFF3E2513, 1.8f);
        b.begin();
        b.oval(50, 58, 24, 22);
        b.radial(50, 64, 28, new int[]{0xFFF1C9A5, 0xFFDDA57C, 0xFFB97C55}, new float[]{0f, 0.6f, 1f});
        b.fill();
        b.blur(1.5f);
        b.solidStroke(0x60402010, 2f);
        b.blur(0f);
        // Fur rim light.
        b.begin();
        b.moveTo(18, 44);
        b.cubicTo(22, 24, 40, 14, 58, 14);
        b.blur(1.2f);
        b.solidStroke(0x60FFE8D0, 3f);
        b.blur(0f);
    }

    static void bearNose(StickerBrush b, float w, float h) {
        // Box 100 x 75.
        b.save();
        b.translate(50, 36);
        b.scale(1.3f, 1.3f);
        b.translate(-50, -36);
        b.begin();
        b.moveTo(26, 22);
        b.cubicTo(36, 10, 64, 10, 74, 22);
        b.cubicTo(82, 32, 66, 52, 50, 56);
        b.cubicTo(34, 52, 18, 32, 26, 22);
        b.close();
        shadow(b, 1f, 2.5f, 3f, 0x60000000);
        b.radial(44, 22, 40, new int[]{0xFF6B4A3A, 0xFF35221A, 0xFF1A0F0B}, new float[]{0f, 0.5f, 1f});
        b.fill();
        b.solidStroke(0xFF0E0806, 1.2f);
        gloss(b, 42, 22, 11, 4.5f, -8f, 0xC0);
        gloss(b, 60, 26, 3.5f, 2f, 0f, 0x80);
        b.restore();
    }

    private static void flower(StickerBrush b, float cx, float cy, float r, int light, int dark, float rot) {
        b.save();
        b.translate(cx, cy);
        b.rotate(rot);
        // Soft shadow under the whole flower.
        b.begin();
        b.circle(0.6f, 1.2f, r * 0.98f);
        shadow(b, 0f, 0f, r * 0.25f, 0x45000000);
        for (int i = 0; i < 5; i++) {
            b.save();
            b.rotate(i * 72f);
            b.begin();
            b.oval(0f, -r * 0.52f, r * 0.42f, r * 0.55f);
            b.radial(0f, -r * 0.05f, r * 1.05f, new int[]{dark, light, light}, new float[]{0f, 0.55f, 1f});
            b.fill();
            b.solidStroke(darken(dark, 0.8f), r * 0.035f);
            // Petal vein.
            b.begin();
            b.moveTo(0f, -r * 0.2f);
            b.lineTo(0f, -r * 0.75f);
            b.solidStroke(0x40FFFFFF, r * 0.05f);
            b.restore();
        }
        b.begin();
        b.circle(0f, 0f, r * 0.26f);
        b.radial(-r * 0.08f, -r * 0.08f, r * 0.3f, new int[]{0xFFFFF2A8, 0xFFF7C744, 0xFFD9921C},
                new float[]{0f, 0.6f, 1f});
        b.fill();
        b.begin();
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3 + 0.4;
            b.circle(r * 0.13f * (float) Math.cos(a), r * 0.13f * (float) Math.sin(a), r * 0.035f);
        }
        b.solidFill(0xAA9A5A10);
        b.restore();
    }

    private static void leaf(StickerBrush b, float cx, float cy, float len, float rot) {
        b.save();
        b.translate(cx, cy);
        b.rotate(rot);
        b.begin();
        b.moveTo(0f, 0f);
        b.quadTo(len * 0.5f, -len * 0.32f, len, 0f);
        b.quadTo(len * 0.5f, len * 0.32f, 0f, 0f);
        b.close();
        b.linear(0f, -len * 0.3f, 0f, len * 0.3f, new int[]{0xFF8BC96A, 0xFF4E9A3E, 0xFF2F6E2A}, null);
        b.fill();
        b.solidStroke(0xFF2A5A22, len * 0.03f);
        b.begin();
        b.moveTo(len * 0.08f, 0f);
        b.quadTo(len * 0.5f, -len * 0.03f, len * 0.9f, 0f);
        b.solidStroke(0x70E8FFD8, len * 0.035f);
        b.restore();
    }

    static void flowerCrownArt(StickerBrush b, float w, float h) {
        // Box 100 x 37.5; the band follows the top of the head (higher in the middle).
        float[] fx = {10, 23, 36.5f, 50, 63.5f, 77, 90};
        // Leaves behind the flowers, fanning outward.
        for (int i = 0; i < fx.length - 1; i++) {
            float x = (fx[i] + fx[i + 1]) * 0.5f;
            float y = crownY(x);
            float dir = x < 50 ? -1f : 1f;
            leaf(b, x, y + 1.5f, 11f, dir < 0 ? 200f + (50 - x) * 0.4f : -20f - (x - 50) * 0.4f);
            leaf(b, x, y + 1f, 9f, dir < 0 ? 150f : 30f);
        }
        // Baby's breath.
        b.begin();
        for (int i = 0; i < 26; i++) {
            float x = 6 + i * 3.4f + (i % 3) * 0.8f;
            float y = crownY(x) - 4.5f - (i % 4) * 1.4f + ((i * 7) % 5) * 0.9f;
            b.circle(x, y, 0.75f + (i % 3) * 0.25f);
        }
        b.solidFill(0xF2FFFFFF);
        int[][] cols = {{0xFFFFD6E4, 0xFFE9709A}, {0xFFFFE4CF, 0xFFF59A6A}, {0xFFFFFFFF, 0xFFF2C4D4},
                {0xFFFFC9D9, 0xFFE24E7E}, {0xFFFFFFFF, 0xFFF2C4D4}, {0xFFE9DDFF, 0xFFA07BE0},
                {0xFFFFD6E4, 0xFFE9709A}};
        float[] size = {7.6f, 8.8f, 9.8f, 11.2f, 9.8f, 8.8f, 7.6f};
        for (int i = 0; i < fx.length; i++) {
            flower(b, fx[i], crownY(fx[i]), size[i], cols[i][0], cols[i][1], i * 23f);
        }
    }

    private static float crownY(float x) {
        float d = (x - 50f) / 50f;
        return 16f + 10f * d * d;
    }

    static void heartCheek(StickerBrush b, float w, float h) {
        b.begin();
        b.circle(50, 54, 46);
        b.radial(50, 54, 46, new int[]{0x99FF6F9C, 0x55FF7FA6, 0x00FF8FB0}, new float[]{0f, 0.5f, 1f});
        b.fill();
        heartPath(b, 50, 52, 40);
        shadow(b, 0.8f, 1.6f, 2f, 0x45000000);
        b.radial(44, 42, 34, new int[]{0xFFFF9AB8, 0xFFFF4F7E, 0xFFD81E55}, new float[]{0f, 0.55f, 1f});
        b.fill();
        b.solidStroke(0xFFFFFFFF, 2.6f);
        gloss(b, 40, 43, 6.5f, 3.5f, -35f, 0xE0);
        b.begin();
        b.circle(61, 41, 1.8f);
        b.solidFill(0xCCFFFFFF);
    }

    static void floatingHeart(StickerBrush b, float w, float h) {
        heartPath(b, 50, 52, 76);
        shadow(b, 1.5f, 3f, 4f, 0x40000000);
        b.radial(40, 34, 66, new int[]{0xFFFFA3C0, 0xFFFF4D7D, 0xFFCC1A4D}, new float[]{0f, 0.55f, 1f});
        b.fill();
        b.solidStroke(0xFFFFFFFF, 3.5f);
        gloss(b, 33, 36, 12, 6.5f, -35f, 0xE6);
    }

    static void goldStar(StickerBrush b, float w, float h) {
        b.begin();
        b.circle(50, 50, 48);
        b.radial(50, 50, 48, new int[]{0x90FFF3B0, 0x30FFE680, 0x00FFE680}, new float[]{0f, 0.45f, 1f});
        b.fill();
        starPath(b, 50, 52, 36, 16, 5, 0.18f);
        shadow(b, 0.8f, 1.6f, 2f, 0x50000000);
        b.radial(44, 40, 44, new int[]{0xFFFFF9D2, 0xFFFFD84A, 0xFFE09A12}, new float[]{0f, 0.5f, 1f});
        b.fill();
        b.solidStroke(0xFFFFFFFF, 2.4f);
        gloss(b, 44, 40, 7, 3.5f, -30f, 0xD0);
    }

    static void sparkle(StickerBrush b, float w, float h) {
        b.begin();
        b.circle(50, 50, 46);
        b.radial(50, 50, 46, new int[]{0xB0FFFFFF, 0x40FFF0C0, 0x00FFF0C0}, new float[]{0f, 0.3f, 1f});
        b.fill();
        sparklePath(b, 50, 50, 44, 0.12f);
        b.radial(50, 50, 44, new int[]{0xFFFFFFFF, 0xFFFFF6C8, 0xFFFFE07A}, new float[]{0f, 0.4f, 1f});
        b.fill();
    }

    // ================================================================ funny

    static void bigGlasses(StickerBrush b, float w, float h) {
        // Box 100 x 50. Lenses: tinted, with a diagonal reflection.
        float[] cx = {27, 73};
        float cy = 25, r = 20.5f;
        for (float x : cx) {
            b.begin();
            b.circle(x, cy, r);
            b.radial(x - 6, cy - 7, r * 1.3f, new int[]{0x30C8E6FF, 0x40A5C8F0, 0x5590B4E0}, new float[]{0f, 0.6f, 1f});
            b.fill();
            b.save();
            b.translate(x, cy);
            b.rotate(-35f);
            b.begin();
            b.roundRect(-r * 0.75f, -r * 0.55f, r * 0.75f, -r * 0.32f, r * 0.1f);
            b.roundRect(-r * 0.6f, -r * 0.2f, r * 0.6f, -r * 0.12f, r * 0.04f);
            b.blur(0.6f);
            b.solidFill(0x55FFFFFF);
            b.blur(0f);
            b.restore();
        }
        // Frame: rims, bridge and temple stubs in one path.
        b.begin();
        for (float x : cx) b.circle(x, cy, r);
        b.moveTo(46.5f, 21.5f);
        b.quadTo(50, 17.5f, 53.5f, 21.5f);
        b.moveTo(6.8f, 21f);
        b.lineTo(1.5f, 18.5f);
        b.moveTo(93.2f, 21f);
        b.lineTo(98.5f, 18.5f);
        b.save();
        b.translate(0.6f, 1.4f);
        b.blur(1.4f);
        b.solidStroke(0x60000000, 5.2f);
        b.blur(0f);
        b.restore();
        b.solidStroke(0xFF151515, 5.2f);
        // Glossy edge on the frame.
        b.begin();
        for (float x : cx) {
            b.moveTo(x - r * 0.87f, cy - r * 0.5f);
            b.quadTo(x - r * 0.62f, cy - r * 0.95f, x - r * 0.05f, cy - r * 1.0f);
        }
        b.solidStroke(0x99FFFFFF, 1.2f);
        b.begin();
        for (float x : cx) {
            b.moveTo(x + r * 0.95f, cy + r * 0.3f);
            b.quadTo(x + r * 0.75f, cy + r * 0.8f, x + r * 0.3f, cy + r * 0.95f);
        }
        b.solidStroke(0x55FFFFFF, 1f);
    }

    private static void mustacheHalf(StickerBrush b) {
        // Right half in the 100 x 37.5 box, from the centre groove out to a curled tip.
        b.moveTo(50, 9.5f);
        b.cubicTo(56, 4.5f, 66, 5.5f, 73, 12);
        b.cubicTo(79, 17.5f, 85, 18.5f, 89, 14.5f);
        b.cubicTo(92, 11.5f, 91.5f, 7f, 88, 6.5f);
        b.cubicTo(92.5f, 5f, 97.5f, 9f, 96.5f, 15f);
        b.cubicTo(95, 23.5f, 84, 28.5f, 73, 26.5f);
        b.cubicTo(64, 25f, 57, 22f, 50, 23.5f);
    }

    static void mustacheArt(StickerBrush b, float w, float h) {
        drawMustacheHalf(b, false);
        drawMustacheHalf(b, true);
    }

    private static void drawMustacheHalf(StickerBrush b, boolean mirror) {
        b.save();
        if (mirror) {
            b.translate(100, 0);
            b.scale(-1f, 1f);
        }
        b.begin();
        mustacheHalf(b);
        b.close();
        shadow(b, 0.6f, 1.4f, 1.6f, 0x60000000);
        b.linear(0, 5, 0, 27, new int[]{0xFF5A3A28, 0xFF2E1B12, 0xFF1A0F0A}, new float[]{0f, 0.5f, 1f});
        b.fill();
        b.solidStroke(0xFF120A06, 0.7f);
        // Hair strands for texture.
        b.begin();
        for (int k = 0; k < 7; k++) {
            float t = k / 6f;
            float x0 = 52 + t * 28, y0 = 21 - t * 4;
            b.moveTo(x0, y0);
            b.quadTo(x0 + 6, y0 - 6 + t * 2, x0 + 11, y0 - 5 + t * 3);
        }
        b.solidStroke(0x40C89878, 0.6f);
        b.begin();
        b.moveTo(55, 9);
        b.cubicTo(62, 6.5f, 69, 8.5f, 74, 13.5f);
        b.solidStroke(0x70FFFFFF, 0.9f);
        b.restore();
    }

    static void clownNose(StickerBrush b, float w, float h) {
        b.begin();
        b.circle(50, 50, 42);
        shadow(b, 2f, 4f, 5f, 0x60000000);
        b.radial(38, 34, 62, new int[]{0xFFFF8A8A, 0xFFF0202E, 0xFFB00818, 0xFF6E0410},
                new float[]{0f, 0.35f, 0.75f, 1f});
        b.fill();
        gloss(b, 36, 31, 13, 8, -35f, 0xF0);
        b.begin();
        b.circle(64, 68, 4.5f);
        b.blur(1.5f);
        b.solidFill(0x50FFFFFF);
        b.blur(0f);
    }

    static void clownHair(StickerBrush b, float w, float h) {
        // A puff of rainbow curls (image-right side of the head).
        int[] colors = {0xFFFF4D6D, 0xFFFF9F1C, 0xFFFFD60A, 0xFF4CC96B, 0xFF3A86FF, 0xFF9B5DE5};
        float[][] curls = {
                {30, 30, 16, 0}, {50, 22, 17, 1}, {70, 32, 16, 2}, {40, 50, 18, 3}, {64, 54, 17, 4},
                {82, 50, 14, 5}, {50, 74, 16, 0}, {74, 74, 15, 1}, {30, 70, 14, 2}, {86, 30, 12, 3},
                {22, 50, 13, 4}};
        for (float[] c : curls) {
            b.begin();
            b.circle(c[0], c[1], c[2]);
            shadow(b, 1f, 2f, 2.5f, 0x40000000);
        }
        for (float[] c : curls) {
            int col = colors[(int) c[3]];
            b.begin();
            b.circle(c[0], c[1], c[2]);
            b.radial(c[0] - c[2] * 0.35f, c[1] - c[2] * 0.4f, c[2] * 1.4f,
                    new int[]{lighten(col, 0.45f), col, darken(col, 0.6f)}, new float[]{0f, 0.5f, 1f});
            b.fill();
            b.solidStroke(darken(col, 0.5f), 0.9f);
            // Curl swirl.
            b.begin();
            b.moveTo(c[0] - c[2] * 0.45f, c[1] + c[2] * 0.1f);
            b.cubicTo(c[0] - c[2] * 0.4f, c[1] - c[2] * 0.5f, c[0] + c[2] * 0.45f, c[1] - c[2] * 0.45f,
                    c[0] + c[2] * 0.35f, c[1] + c[2] * 0.15f);
            b.quadTo(c[0] + c[2] * 0.1f, c[1] + c[2] * 0.4f, c[0] - c[2] * 0.08f, c[1] + c[2] * 0.05f);
            b.solidStroke(0x55FFFFFF, c[2] * 0.12f);
        }
    }

    private static void pigEarPath(StickerBrush b, float i) {
        b.begin();
        b.moveTo(14 + i, 92 - i * 0.4f);
        b.cubicTo(10 + i, 60, 22 + i * 0.6f, 26 + i, 52, 8 + i * 1.5f);
        b.cubicTo(58, 30 + i * 0.6f, 88 - i, 58, 86 - i, 92 - i * 0.4f);
        b.quadTo(50, 100 - i * 0.6f, 14 + i, 92 - i * 0.4f);
        b.close();
    }

    static void pigEar(StickerBrush b, float w, float h) {
        pigEarPath(b, 0f);
        shadow(b, 1.5f, 2.5f, 3f, 0x50000000);
        b.radial(40, 50, 60, new int[]{0xFFFFC9D4, 0xFFF7A3B6, 0xFFE07D96}, new float[]{0f, 0.6f, 1f});
        b.fill();
        pigEarPath(b, 13f);
        b.radial(50, 80, 55, new int[]{0xFFE7738F, 0xFFF59DB1, 0xFFF9B6C5}, new float[]{0f, 0.6f, 1f});
        b.fill();
        b.blur(1.5f);
        b.solidStroke(0x40902040, 2f);
        b.blur(0f);
        pigEarPath(b, 0f);
        b.solidStroke(0xFFB4566F, 1.5f);
    }

    static void pigSnout(StickerBrush b, float w, float h) {
        // Box 100 x 75.
        b.begin();
        b.oval(50, 38, 40, 30);
        shadow(b, 1.5f, 3f, 4f, 0x55000000);
        b.radial(42, 26, 52, new int[]{0xFFFFD7E0, 0xFFF7A9BB, 0xFFE07F98}, new float[]{0f, 0.55f, 1f});
        b.fill();
        b.solidStroke(0xFFB45670, 1.8f);
        b.begin();
        b.oval(50, 39, 33, 23);
        b.blur(2f);
        b.solidStroke(0x35FFFFFF, 2.5f);
        b.blur(0f);
        for (int side = -1; side <= 1; side += 2) {
            b.save();
            b.translate(50 + side * 13.5f, 40);
            b.rotate(side * -12f);
            b.begin();
            b.oval(0, 0, 6.5f, 10.5f);
            b.radial(0, 3, 12, new int[]{0xFF4A1424, 0xFF7A2F45, 0xFFB45670}, new float[]{0f, 0.6f, 1f});
            b.fill();
            b.restore();
        }
        gloss(b, 40, 20, 13, 5, -8f, 0xC0);
    }

    private static void dogEarPath(StickerBrush b) {
        // Box 100 x 200: attached at the top, hanging down into a broad, rounded lobe.
        b.begin();
        b.moveTo(30, 8);
        b.cubicTo(52, 0, 80, 4, 86, 26);
        b.cubicTo(96, 62, 98, 118, 92, 150);
        b.cubicTo(86, 186, 52, 198, 32, 182);
        b.cubicTo(14, 168, 9, 130, 13, 96);
        b.cubicTo(16, 60, 13, 26, 30, 8);
        b.close();
    }

    static void dogEar(StickerBrush b, float w, float h) {
        dogEarPath(b);
        shadow(b, 2f, 3f, 4f, 0x55000000);
        b.linear(0, 4, 0, 196, new int[]{0xFF6E4427, 0xFFA87348, 0xFF95633C, 0xFF5A3620},
                new float[]{0f, 0.3f, 0.7f, 1f});
        b.fill();
        b.save();
        b.clip(0, 0, 100, 200);
        // Shading: darker inner edge (toward the face), lighter outer edge.
        b.begin();
        b.moveTo(18, 40);
        b.cubicTo(13, 90, 16, 150, 36, 180);
        b.blur(5f);
        b.solidStroke(0x704A2812, 12f);
        b.begin();
        b.moveTo(84, 34);
        b.cubicTo(93, 70, 94, 120, 88, 150);
        b.blur(3f);
        b.solidStroke(0x50FFE2C0, 6f);
        b.blur(0f);
        // Fur: long soft strands following the ear.
        b.begin();
        for (int k = 0; k < 11; k++) {
            float x = 22 + k * 6.2f;
            float y0 = 40 + (k % 3) * 14, y1 = 168 - Math.abs(k - 5) * 7 + (k % 2) * 6;
            b.moveTo(x, y0);
            b.cubicTo(x - 3, y0 + (y1 - y0) * 0.35f, x + 3, y0 + (y1 - y0) * 0.7f, x + (k - 5) * 0.6f, y1);
        }
        b.solidStroke(0x30FFE6C8, 1.3f);
        b.begin();
        for (int k = 0; k < 10; k++) {
            float x = 25 + k * 6.5f;
            float y0 = 60 + (k % 4) * 10;
            b.moveTo(x, y0);
            b.cubicTo(x + 2, y0 + 30, x - 2, y0 + 60, x + 1, y0 + 88 - (k % 3) * 8);
        }
        b.solidStroke(0x283A2010, 1.2f);
        // The fold where the ear joins the head.
        b.begin();
        b.moveTo(28, 14);
        b.quadTo(56, 22, 84, 22);
        b.blur(3f);
        b.solidStroke(0x704A2812, 7f);
        b.blur(0f);
        b.restore();
        dogEarPath(b);
        b.solidStroke(0xFF3B2414, 1.6f);
    }

    static void dogNose(StickerBrush b, float w, float h) {
        // Box 100 x 75.
        b.begin();
        b.moveTo(20, 26);
        b.cubicTo(24, 8, 76, 8, 80, 26);
        b.cubicTo(84, 42, 64, 56, 50, 60);
        b.cubicTo(36, 56, 16, 42, 20, 26);
        b.close();
        shadow(b, 1f, 3f, 3.5f, 0x60000000);
        b.radial(42, 20, 50, new int[]{0xFF5A5452, 0xFF262222, 0xFF0C0A0A}, new float[]{0f, 0.45f, 1f});
        b.fill();
        for (int side = -1; side <= 1; side += 2) {
            b.save();
            b.translate(50 + side * 13f, 38);
            b.rotate(side * 25f);
            b.begin();
            b.oval(0, 0, 7.5f, 4f);
            b.solidFill(0xFF000000);
            b.restore();
        }
        b.begin();
        b.moveTo(50, 44);
        b.lineTo(50, 58);
        b.solidStroke(0xFF000000, 1.4f);
        gloss(b, 40, 19, 13, 5, -6f, 0xC8);
        gloss(b, 64, 22, 4, 2.5f, 0f, 0x90);
    }

    static void dogTongue(StickerBrush b, float w, float h) {
        b.begin();
        b.moveTo(22, 10);
        b.cubicTo(20, 50, 24, 86, 50, 90);
        b.cubicTo(76, 86, 80, 50, 78, 10);
        b.quadTo(50, 4, 22, 10);
        b.close();
        shadow(b, 1f, 2.5f, 3f, 0x50000000);
        b.linear(0, 8, 0, 90, new int[]{0xFFD9466A, 0xFFF77598, 0xFFFF93AE}, new float[]{0f, 0.35f, 1f});
        b.fill();
        b.solidStroke(0xFFA82A4C, 1.6f);
        b.begin();
        b.moveTo(50, 16);
        b.quadTo(48.5f, 50, 50, 74);
        b.blur(1f);
        b.solidStroke(0x90A82A4C, 2.4f);
        b.blur(0f);
        gloss(b, 37, 56, 6, 12, 10f, 0x90);
    }

    // ================================================================ particles and glow

    /** A soft radial glow of {@code color} (elliptic if the cell is), for additive light. */
    static StickerSpec.Painter glow(int color) {
        return glow(color, 1f);
    }

    /** {@link #glow(int)} at {@code strength} (0..1) of the full light. */
    static StickerSpec.Painter glow(int color, float strength) {
        int rgb = color & 0xFFFFFF;
        int[] alphas = {0xFF, 0xC0, 0x58, 0x1C, 0x00};
        int[] cols = new int[5];
        for (int i = 0; i < 5; i++) {
            cols[i] = (Math.round(alphas[i] * strength) << 24) | (i == 0 ? lightenRgb(rgb, 0.6f * strength) : rgb);
        }
        return (b, w, h) -> {
            b.save();
            b.translate(50f, h * 0.5f);
            b.scale(1f, h / w);
            b.begin();
            b.circle(0f, 0f, 49.5f);
            b.radial(0f, 0f, 49.5f, cols, new float[]{0f, 0.12f, 0.35f, 0.65f, 1f});
            b.fill();
            b.restore();
        };
    }

    private static int lightenRgb(int rgb, float k) {
        return lighten(0xFF000000 | rgb, k) & 0xFFFFFF;
    }

    /** A star-shaped glint: bright core, long thin rays, a softer diagonal cross. */
    static void glint(StickerBrush b, float w, float h) {
        b.begin();
        b.circle(50, 50, 30);
        b.radial(50, 50, 30, new int[]{0xFFFFFFFF, 0x80FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.25f, 1f});
        b.fill();
        b.save();
        b.translate(50, 50);
        b.rotate(45f);
        sparklePath(b, 0f, 0f, 30f, 0.1f);
        b.radial(0f, 0f, 30f, new int[]{0xC0FFFFFF, 0x00FFFFFF}, null);
        b.fill();
        b.restore();
        sparklePath(b, 50, 50, 49, 0.07f);
        b.radial(50, 50, 49, new int[]{0xFFFFFFFF, 0xB0FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.4f, 1f});
        b.fill();
    }

    private static void petalPath(StickerBrush b) {
        // Box 100 x 125: a cherry-blossom petal, notched at the top, narrowing to its base.
        b.begin();
        b.moveTo(50, 120);
        b.cubicTo(24, 104, 4, 62, 14, 32);
        b.quadTo(22, 8, 42, 8);
        b.quadTo(47, 9, 50, 20);
        b.quadTo(53, 9, 58, 8);
        b.quadTo(78, 8, 86, 32);
        b.cubicTo(96, 62, 76, 104, 50, 120);
        b.close();
    }

    private static void petalArt(StickerBrush b, int base, int tip) {
        petalPath(b);
        b.radial(50, 116, 112, new int[]{base, lighten(base, 0.45f), tip}, new float[]{0f, 0.45f, 1f});
        b.fill();
        b.solidStroke((darken(base, 0.75f) & 0xFFFFFF) | 0x55000000, 1.6f);
        b.begin();
        b.moveTo(50, 112);
        b.quadTo(48, 70, 50, 30);
        b.moveTo(50, 104);
        b.quadTo(36, 70, 30, 34);
        b.moveTo(50, 104);
        b.quadTo(64, 70, 70, 34);
        b.solidStroke(0x30FFFFFF, 1.6f);
        gloss(b, 36, 40, 12, 22, 20f, 0x70);
    }

    static void petal(StickerBrush b, float w, float h) {
        petalArt(b, 0xFFF06292, 0xFFFFE6EF);
    }

    static void petalWhite(StickerBrush b, float w, float h) {
        petalArt(b, 0xFFF8A5C2, 0xFFFFFAFC);
    }

    static void snowflake(StickerBrush b, float w, float h) {
        b.begin();
        for (int k = 0; k < 6; k++) {
            double a = Math.toRadians(k * 60 - 90);
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            float nx = -dy, ny = dx;
            b.moveTo(50, 50);
            b.lineTo(50 + dx * 42, 50 + dy * 42);
            for (float[] br : new float[][]{{17, 10}, {29, 8}}) {
                float bx = 50 + dx * br[0], by = 50 + dy * br[0];
                for (int sd = -1; sd <= 1; sd += 2) {
                    b.moveTo(bx, by);
                    b.lineTo(bx + (dx * 0.8f + nx * sd) * br[1], by + (dy * 0.8f + ny * sd) * br[1]);
                }
            }
        }
        b.blur(3f);
        b.solidStroke(0xA0BFE4FF, 7f);
        b.blur(0f);
        b.solidStroke(0xFFFFFFFF, 3.4f);
        b.begin();
        b.circle(50, 50, 7);
        b.radial(50, 50, 7, new int[]{0xFFFFFFFF, 0xFFDDF0FF}, null);
        b.fill();
    }

    /** A strip of metallic-looking confetti in {@code color}. */
    static StickerSpec.Painter confetti(int color) {
        return (b, w, h) -> {
            b.begin();
            b.roundRect(10, 6, 90, h - 6, 12);
            b.linear(10, 0, 90, 0, new int[]{lighten(color, 0.45f), color, darken(color, 0.72f)},
                    new float[]{0f, 0.45f, 1f});
            b.fill();
            b.begin();
            b.roundRect(24, 14, 40, h - 14, 8);
            b.solidFill(0x55FFFFFF);
        };
    }

    /** A butterfly seen from above, wings spread ({@code inner} near the body, {@code outer} at the edges). */
    static StickerSpec.Painter butterfly(int inner, int outer) {
        return (b, w, h) -> {
            for (int side = -1; side <= 1; side += 2) {
                b.save();
                if (side < 0) {
                    b.translate(100, 0);
                    b.scale(-1f, 1f);
                }
                // Upper wing.
                b.begin();
                b.moveTo(52, 46);
                b.cubicTo(58, 18, 84, 2, 96, 14);
                b.cubicTo(102, 26, 94, 46, 72, 54);
                b.quadTo(60, 56, 52, 52);
                b.close();
                b.radial(52, 52, 52, new int[]{inner, outer, darken(outer, 0.55f)}, new float[]{0.1f, 0.7f, 1f});
                b.fill();
                b.solidStroke(0xFF1A1020, 2.2f);
                // Lower wing.
                b.begin();
                b.moveTo(52, 55);
                b.cubicTo(70, 54, 92, 62, 88, 80);
                b.cubicTo(84, 96, 64, 94, 56, 76);
                b.quadTo(52, 66, 52, 57);
                b.close();
                b.radial(52, 56, 44, new int[]{inner, outer, darken(outer, 0.55f)}, new float[]{0.1f, 0.7f, 1f});
                b.fill();
                b.solidStroke(0xFF1A1020, 2.2f);
                // Wing spots and veins.
                b.begin();
                b.circle(86, 18, 3.2f);
                b.circle(90, 28, 2.4f);
                b.circle(80, 84, 2.6f);
                b.solidFill(0xEEFFFFFF);
                b.begin();
                b.moveTo(54, 50);
                b.quadTo(70, 30, 88, 16);
                b.moveTo(54, 50);
                b.quadTo(74, 44, 92, 34);
                b.moveTo(54, 58);
                b.quadTo(70, 66, 82, 82);
                b.solidStroke(0x50000000, 1f);
                gloss(b, 70, 26, 10, 5, -35f, 0x70);
                b.restore();
            }
            // Body, head and antennae.
            b.begin();
            b.oval(50, 56, 3.4f, 20);
            b.linear(46, 0, 54, 0, new int[]{0xFF4A3A30, 0xFF1A1210}, null);
            b.fill();
            b.begin();
            b.circle(50, 34, 4.4f);
            b.solidFill(0xFF1A1210);
            b.begin();
            b.moveTo(49, 31);
            b.quadTo(44, 18, 38, 10);
            b.moveTo(51, 31);
            b.quadTo(56, 18, 62, 10);
            b.solidStroke(0xFF1A1210, 1.4f);
            b.begin();
            b.circle(38, 10, 2.2f);
            b.circle(62, 10, 2.2f);
            b.solidFill(0xFF1A1210);
        };
    }

    static void haloRing(StickerBrush b, float w, float h) {
        // Box 100 x 37.5: a golden ring seen from slightly above, glowing.
        float cy = h * 0.5f;
        b.begin();
        b.oval(50, cy, 40, 10.5f);
        b.blur(4f);
        b.solidStroke(0x90FFC93C, 8f);
        b.blur(1.2f);
        b.solidStroke(0xE0FFE27A, 4f);
        b.blur(0f);
        b.solidStroke(0xFFFFFCEB, 1.6f);
        // Brighter on the near (lower) side.
        b.begin();
        b.moveTo(18, cy + 6);
        b.quadTo(50, cy + 15.5f, 82, cy + 6);
        b.blur(1f);
        b.solidStroke(0xD0FFFFFF, 2.2f);
        b.blur(0f);
    }

    static void angelWing(StickerBrush b, float w, float h) {
        // Box 100 x 100: a feathered wing rooted at (12, 62), fanning up and out to the right.
        // Rows: long primaries at the back, then secondaries, then short coverts on top.
        float rx = 12, ry = 62;
        float[][] rows = {{6, -42, 18, 80, 62, 8f}, {5, -36, 14, 58, 46, 7.5f}, {5, -30, 10, 36, 28, 7f}};
        for (int r = 0; r < rows.length; r++) {
            int n = (int) rows[r][0];
            for (int k = 0; k < n; k++) {
                float t = k / (float) (n - 1);
                float ang = rows[r][1] + (rows[r][2] - rows[r][1]) * t;
                float l = rows[r][3] + (rows[r][4] - rows[r][3]) * t;
                float fw = rows[r][5];
                b.save();
                b.translate(rx, ry);
                b.rotate(ang);
                b.begin();
                b.moveTo(0, 0);
                b.cubicTo(l * 0.3f, -fw, l * 0.8f, -fw * 0.95f, l, 0);
                b.cubicTo(l * 0.8f, fw * 0.6f, l * 0.3f, fw * 0.7f, 0, 0);
                b.close();
                if (r == 0) shadow(b, 0.6f, 1.2f, 1.5f, 0x28304060);
                b.linear(0, 0, l, 0, new int[]{0xFFDCE6F4, 0xFFFFFFFF, 0xFFF2F7FF}, new float[]{0f, 0.55f, 1f});
                b.fill();
                b.solidStroke(0x80A0B2CC, 0.9f);
                b.begin();
                b.moveTo(l * 0.08f, 0);
                b.lineTo(l * 0.9f, 0);
                b.solidStroke(0x38A0B0C8, 0.7f);
                b.restore();
            }
        }
        b.begin();
        b.oval(rx + 5, ry - 1, 9, 7);
        b.radial(rx + 5, ry - 1, 9, new int[]{0xFFFFFFFF, 0xFFE4ECF8}, null);
        b.fill();
    }

    /** Glint frames for {@link #bigGlasses}: a bright band sweeping diagonally across both lenses. */
    static void lensGlint(StickerBrush b, float w, float h, int k, int n) {
        float[] cx = {27, 73};
        float cy = 25, r = 19f;
        float d = -r * 1.1f + 2.2f * r * k / (n - 1);
        for (float x : cx) {
            b.save();
            b.translate(x, cy);
            b.rotate(-35f);
            for (float[] band : new float[][]{{0f, 3.4f, 0xB0}, {r * 0.42f, 1.3f, 0x80}}) {
                float off = d + band[0];
                float half = (float) Math.sqrt(Math.max(0f, r * r - (Math.abs(off) + band[1]) * (Math.abs(off) + band[1])));
                if (half < 2f) continue;
                b.begin();
                b.moveTo(off, -half + band[1]);
                b.lineTo(off, half - band[1]);
                b.blur(1.2f);
                b.solidStroke(((int) band[2] << 24) | 0xFFFFFF, band[1] * 2f);
                b.blur(0f);
            }
            b.restore();
        }
    }

    private static void neonHearts(StickerBrush b) {
        b.begin();
        heartPathInto(b, 28, 27, 40);
        heartPathInto(b, 72, 27, 40);
        b.moveTo(45.5f, 21);
        b.quadTo(50, 16.5f, 54.5f, 21);
        b.moveTo(8.5f, 18);
        b.lineTo(3.5f, 15.5f);
        b.moveTo(91.5f, 18);
        b.lineTo(96.5f, 15.5f);
    }

    static void neonGlasses(StickerBrush b, float w, float h) {
        // Box 100 x 50: heart-shaped neon tubes.
        neonHearts(b);
        b.blur(3.2f);
        b.solidStroke(0xB0FF2E9A, 6f);
        b.blur(0.8f);
        b.solidStroke(0xFFFF5CB8, 2.8f);
        b.blur(0f);
        b.solidStroke(0xFFFFE6F4, 1.1f);
    }

    static void neonLens(StickerBrush b, float w, float h) {
        for (float x : new float[]{28, 72}) {
            heartPath(b, x, 27, 38);
            b.radial(x - 6, 20, 26, new int[]{0x50FF9AD5, 0x70D8287F, 0x90901860}, new float[]{0f, 0.6f, 1f});
            b.fill();
            gloss(b, x - 8, 19, 6, 3, -30f, 0x90);
        }
        // Keep the cell's bounds (temple stubs, invisible).
        b.begin();
        b.moveTo(3.5f, 15.5f);
        b.lineTo(96.5f, 15.5f);
        b.solidStroke(0x01FFFFFF, 0.5f);
    }

    /** Adds a heart to the current path (no begin). */
    private static void heartPathInto(StickerBrush b, float cx, float cy, float s) {
        b.moveTo(cx, cy + 0.42f * s);
        b.cubicTo(cx - 0.14f * s, cy + 0.30f * s, cx - 0.5f * s, cy + 0.08f * s, cx - 0.5f * s, cy - 0.16f * s);
        b.cubicTo(cx - 0.5f * s, cy - 0.40f * s, cx - 0.22f * s, cy - 0.52f * s, cx, cy - 0.29f * s);
        b.cubicTo(cx + 0.22f * s, cy - 0.52f * s, cx + 0.5f * s, cy - 0.40f * s, cx + 0.5f * s, cy - 0.16f * s);
        b.cubicTo(cx + 0.5f * s, cy + 0.08f * s, cx + 0.14f * s, cy + 0.30f * s, cx, cy + 0.42f * s);
        b.close();
    }

    private static void flamePath(StickerBrush b) {
        // Box 100 x 200: a slim tongue of flame, tip up, a little crooked.
        b.begin();
        b.moveTo(54, 8);
        b.cubicTo(60, 50, 84, 96, 80, 142);
        b.cubicTo(77, 178, 64, 192, 50, 192);
        b.cubicTo(36, 192, 23, 178, 20, 142);
        b.cubicTo(17, 100, 44, 70, 54, 8);
        b.close();
    }

    static void flame(StickerBrush b, float w, float h) {
        flamePath(b);
        b.blur(5f);
        b.radial(50, 150, 118, new int[]{0xFFFFF3B0, 0xFFFFB52E, 0xFFFF5A14, 0xB0D02A10, 0x00A01008},
                new float[]{0f, 0.25f, 0.5f, 0.75f, 1f});
        b.fill();
        b.blur(0f);
    }

    static void flameHot(StickerBrush b, float w, float h) {
        flamePath(b);
        b.blur(5f);
        b.radial(50, 156, 112, new int[]{0xFFFFFFFF, 0xFFFFE07A, 0xFFFF9A2E, 0x90E8401A, 0x00B01A08},
                new float[]{0f, 0.2f, 0.45f, 0.75f, 1f});
        b.fill();
        b.blur(0f);
    }

    static void partyHat(StickerBrush b, float w, float h) {
        // Box 100 x 125: a striped cone with a pompom and a fluffy brim.
        float tipY = 16, baseY = 110, half = 36;
        b.begin();
        b.moveTo(50, tipY);
        b.lineTo(50 + half, baseY);
        b.quadTo(50, baseY + 8, 50 - half, baseY);
        b.close();
        shadow(b, 1.5f, 2.5f, 3f, 0x50000000);
        b.linear(14, 0, 86, 0, new int[]{0xFFFF7EB6, 0xFFE0408A, 0xFFA02870}, new float[]{0f, 0.55f, 1f});
        b.fill();
        int[] stripe = {0xFFFFD84A, 0xFF4FD6C8};
        for (int i = 0; i < 4; i++) {
            float y0 = tipY + 16 + i * 22, y1 = y0 + 9;
            float h0 = half * (y0 - tipY) / (baseY - tipY), h1 = half * (y1 - tipY) / (baseY - tipY);
            b.begin();
            b.moveTo(50 - h0, y0);
            b.quadTo(50, y0 + 5, 50 + h0, y0);
            b.lineTo(50 + h1, y1);
            b.quadTo(50, y1 + 5, 50 - h1, y1);
            b.close();
            b.solidFill(stripe[i % 2]);
        }
        b.begin();
        b.moveTo(50 - 6, tipY + 20);
        b.lineTo(50 - half * 0.75f, baseY - 6);
        b.solidStroke(0x40FFFFFF, 4f);
        // Brim.
        b.begin();
        for (int i = 0; i < 7; i++) b.circle(50 - half + 4 + i * (2 * half - 8) / 6f, baseY + 1, 7.5f);
        b.radial(46, baseY - 4, 44, new int[]{0xFFFFFFFF, 0xFFE8E8F0}, null);
        b.fill();
        // Pompom.
        b.begin();
        b.circle(50, tipY - 3, 10);
        b.radial(46, tipY - 7, 13, new int[]{0xFFFFFFFF, 0xFFFFF2A0, 0xFFF0C030}, new float[]{0f, 0.5f, 1f});
        b.fill();
    }

    static void sakuraClip(StickerBrush b, float w, float h) {
        // Box 100 x 75: three blossoms and leaves.
        leaf(b, 30, 44, 22, 160f);
        leaf(b, 70, 46, 20, 20f);
        flower(b, 30, 40, 16, 0xFFFFF0F5, 0xFFF48FB1, 10f);
        flower(b, 70, 42, 14, 0xFFFFFFFF, 0xFFF8BBD0, 40f);
        flower(b, 50, 30, 20, 0xFFFFE4EE, 0xFFEC407A, 0f);
    }

    // ================================================================ face paint shimmer

    private static void glitterPaint(StickerSpec s) {
        s.paint = (b, w, h) -> glitter(b, false);
        s.paintFx = (b, w, h) -> glitter(b, true);
        s.fxSpeed = 4.5f;
        s.fxGain = 1.1f;
        int glint = s.cell(128, 128, StickerArt::glint);
        // Star glints popping on the glitter, one after another.
        float[][] at = {{-0.12f, 0.02f}, {0.05f, -0.12f}, {-0.02f, -0.24f}};
        for (int i = 0; i < at.length; i++) {
            StickerSpec.Part p = s.part(glint).anchor(117).at(at[i][0], at[i][1], 0f).width(0.2f - i * 0.02f)
                    .facing(-0.6f).anim(StickerSpec.ANIM_FLASH, 0.5f, 1f, i * 0.33f).period(1.9f).additive();
            StickerSpec.Part m = s.mirror(p);
            m.phase += 0.17f;
        }
    }

    private static void bindiPaint(StickerSpec s) {
        s.paint = StickerArt::bindi;
        s.paintFx = StickerArt::bindiFx;
        s.fxSpeed = 3.2f;
        s.fxGain = 0.9f;
        int glint = s.cell(128, 128, StickerArt::glint);
        s.part(glint).anchor(9).at(-0.03f, 0.05f, 0.02f).width(0.14f)
                .anim(StickerSpec.ANIM_FLASH, 0.6f, 1f, 0f).period(3.1f).additive();
    }

    private static void flagPaint(StickerSpec s) {
        s.paint = StickerArt::flagCheeks;
        s.paintFx = StickerArt::flagFx;
        s.fxSpeed = 2.2f;
        s.fxGain = 0.65f;
    }

    // ================================================================ face paint (UV space)

    private static float ux(int lm) {
        return FaceMesh.UV[2 * lm];
    }

    private static float uy(int lm) {
        return FaceMesh.UV[2 * lm + 1];
    }

    /**
     * Canonical UV is a cylindrical unwrap: horizontally it is stretched toward the sides of the
     * face. Shapes painted at {@code u} are widened by this so they look round on the face.
     */
    static float stretchAt(float u) {
        return 1f / (float) Math.cos(Math.min(1.2f, Math.abs(u - 0.5f) / 0.3135f));
    }

    /** Small deterministic random generator so the paint looks the same on every device. */
    private static final class Rng {
        private long s;

        Rng(long seed) {
            s = seed;
        }

        float next() {
            s = (s * 6364136223846793005L + 1442695040888963407L);
            return ((s >>> 40) & 0xFFFFFF) / (float) 0x1000000;
        }
    }

    static void freckles(StickerBrush b, float w, float h) {
        Rng r = new Rng(7);
        // Clusters over the nose bridge and the upper cheeks.
        float[][] zones = {{0.5f, 0.465f, 0.075f, 0.03f, 34}, {0.335f, 0.475f, 0.085f, 0.045f, 48},
                {0.665f, 0.475f, 0.085f, 0.045f, 48}};
        for (float[] z : zones) {
            for (int i = 0; i < (int) z[4]; i++) {
                // Denser toward the middle of each cluster.
                float a = r.next() * 6.2832f, d = 0.15f + 0.85f * r.next();
                float u = z[0] + (float) Math.cos(a) * d * z[2];
                float v = z[1] + (float) Math.sin(a) * d * z[3];
                float rad = 0.0032f + 0.0042f * r.next() * r.next();
                int alpha = 0x60 + (int) (r.next() * 0x50 * (1.2f - d));
                b.begin();
                b.oval(u, v, rad * stretchAt(u), rad * (0.8f + 0.3f * r.next()));
                b.blur(0.0012f);
                b.solidFill((Math.min(0xD0, alpha) << 24) | 0x7A4630);
            }
        }
        b.blur(0f);
    }

    static void glitter(StickerBrush b, float w, float h) {
        glitter(b, false);
    }

    /**
     * Glitter flakes along both cheekbones. With {@code fx} it paints the shimmer mask instead:
     * the same flakes (same random sequence), opaque, each with a random phase in its red.
     */
    static void glitter(StickerBrush b, boolean fx) {
        Rng r = new Rng(11);
        Rng ph = new Rng(99);
        int[] cols = {0xFFFFD86B, 0xFFFFFFFF, 0xFFFF9AD5, 0xFF9AD9FF, 0xFFE2B5FF, 0xFFFFC46B};
        for (int side = 0; side < 2; side++) {
            // Sweep from the outer eye corner down and out along the cheekbone.
            for (int i = 0; i < 110; i++) {
                float t = r.next();
                float spread = (r.next() - 0.5f) * 0.06f * (1.2f - 0.6f * t);
                float u0 = 0.315f - 0.16f * t + spread * 0.35f;
                float v0 = 0.43f + 0.06f * t + spread;
                float u = side == 0 ? u0 : 1f - u0;
                float rad = (0.0038f + 0.0075f * r.next() * r.next()) * (1.15f - 0.45f * t);
                int c = cols[(int) (r.next() * cols.length) % cols.length];
                float sx = stretchAt(u);
                b.begin();
                b.oval(u, v0, rad * sx, rad);
                if (fx) {
                    b.solidFill(phaseColor(ph.next(), 0xFF));
                    continue;
                }
                b.radial(u - rad * 0.3f * sx, v0 - rad * 0.3f, rad * 1.2f * sx,
                        new int[]{0xFFFFFFFF, c, darken(c, 0.7f)}, new float[]{0f, 0.45f, 1f});
                b.fill();
            }
            // A few bigger sparkles.
            for (int i = 0; i < 4; i++) {
                float t = 0.1f + i * 0.24f;
                float u0 = 0.315f - 0.16f * t + (i % 2 == 0 ? 0.006f : -0.006f);
                float v0 = 0.43f + 0.06f * t + (i % 2 == 0 ? -0.016f : 0.016f);
                float u = side == 0 ? u0 : 1f - u0;
                b.save();
                b.translate(u, v0);
                b.scale(stretchAt(u), 1f);
                sparklePath(b, 0f, 0f, 0.02f - i * 0.002f, 0.14f);
                b.solidFill(fx ? phaseColor(ph.next(), 0xFF) : 0xF2FFFFFF);
                b.restore();
            }
        }
    }

    /** Shimmer-mask colour: opacity {@code alpha} (how much it sparkles), phase 0..1 in red. */
    static int phaseColor(float phase, int alpha) {
        int red = Math.max(0, Math.min(255, Math.round(phase * 255f)));
        return (alpha << 24) | (red << 16);
    }

    /** Bindi shimmer: the gold sparkles in a wave that runs along the brows. */
    static void bindiFx(StickerBrush b, float w, float h) {
        float cu = 0.5f, cv = uy(9) - 0.012f;
        float rd = 0.0105f;
        b.begin();
        b.circle(cu, cv, rd * 1.55f);
        b.solidFill(phaseColor(0.5f, 0xC0));
        float[] drop = {2.6f, 3.7f, 4.5f};
        float[] dropR = {0.42f, 0.30f, 0.22f};
        for (int i = 0; i < 3; i++) {
            b.begin();
            b.circle(cu, cv - rd * drop[i], rd * dropR[i] * 1.2f);
            b.solidFill(phaseColor(0.5f + 0.08f * (i + 1), 0xFF));
        }
        for (int side = 0; side < 2; side++) {
            int[] brow = side == 0 ? FaceRegions.RIGHT_BROW_UPPER : FaceRegions.LEFT_BROW_UPPER;
            for (int k = 0; k < brow.length; k++) {
                float u = ux(brow[k]), v = uy(brow[k]) - 0.022f;
                float rr = (0.0042f - 0.0006f * Math.abs(k - 2)) * 1.2f;
                b.begin();
                b.oval(u, v, rr * stretchAt(u), rr);
                // Phase grows outward from the bindi: the sparkle runs out along both brows.
                b.solidFill(phaseColor(0.5f - Math.abs(u - 0.5f) * 2.2f, 0xFF));
            }
        }
    }

    /** Flag shimmer: a satin sheen sweeping across each flag (phase grows along its length). */
    static void flagFx(StickerBrush b, float w, float h) {
        float v = uy(50) + 0.005f;
        flagSheen(b, ux(50) + 0.01f, v, 0.12f, true);
        flagSheen(b, ux(280) - 0.01f, v, 0.12f, false);
    }

    private static void flagSheen(StickerBrush b, float cu, float cv, float len, boolean hoistLeft) {
        float hgt = len * 0.6f;
        b.save();
        b.translate(cu, cv);
        b.scale(stretchAt(cu), 1f);
        b.rotate(hoistLeft ? -8f : 8f);
        float l = -len / 2, r = len / 2;
        b.begin();
        b.roundRect(l, -hgt / 2, r, hgt / 2, len * 0.03f);
        // The phase grows across the flag, so the sheen sweeps over it.
        b.linear(l, -hgt / 2, r, hgt / 2, new int[]{0xB0000000, 0xB0FF0000}, null);
        b.fill();
        b.restore();
    }

    static void bindi(StickerBrush b, float w, float h) {
        // The dot sits between the brows, a little above the brow line.
        float cu = 0.5f, cv = uy(9) - 0.012f;
        float rd = 0.0105f;
        b.begin();
        b.circle(cu, cv, rd * 1.55f);
        b.radial(cu, cv, rd * 1.55f, new int[]{0xFFFFF0B0, 0xFFE8B23A, 0xFFB07A12}, new float[]{0.55f, 0.8f, 1f});
        b.fill();
        b.begin();
        b.circle(cu, cv, rd);
        b.radial(cu - rd * 0.3f, cv - rd * 0.35f, rd * 1.3f, new int[]{0xFFFF5A5A, 0xFFD3122A, 0xFF8E0716},
                new float[]{0f, 0.55f, 1f});
        b.fill();
        gloss(b, cu - rd * 0.3f, cv - rd * 0.35f, rd * 0.35f, rd * 0.2f, -30f, 0xC0);
        // Gold dots: a small drop above the bindi and an arc over each brow.
        b.begin();
        b.circle(cu, cv - rd * 2.6f, rd * 0.42f);
        b.circle(cu, cv - rd * 3.7f, rd * 0.30f);
        b.circle(cu, cv - rd * 4.5f, rd * 0.22f);
        for (int side = 0; side < 2; side++) {
            int[] brow = side == 0 ? FaceRegions.RIGHT_BROW_UPPER : FaceRegions.LEFT_BROW_UPPER;
            for (int k = 0; k < brow.length; k++) {
                float u = ux(brow[k]), v = uy(brow[k]) - 0.022f;
                float rr = 0.0042f - 0.0006f * Math.abs(k - 2);
                b.oval(u, v, rr * stretchAt(u), rr);
            }
        }
        b.radial(0.5f, 0.2f, 0.25f, new int[]{0xFFFFF4C2, 0xFFE9B949, 0xFFC08A1E}, new float[]{0f, 0.5f, 1f});
        b.fill();
        b.solidStroke(0x90805010, 0.0009f);
        // White micro-dots between the gold ones (bridal style).
        b.begin();
        for (int side = 0; side < 2; side++) {
            for (int k = 0; k + 1 < 5; k++) {
                int a = side == 0 ? FaceRegions.RIGHT_BROW_UPPER[k] : FaceRegions.LEFT_BROW_UPPER[k];
                int c = side == 0 ? FaceRegions.RIGHT_BROW_UPPER[k + 1] : FaceRegions.LEFT_BROW_UPPER[k + 1];
                float u = (ux(a) + ux(c)) * 0.5f, v = (uy(a) + uy(c)) * 0.5f - 0.03f;
                b.oval(u, v, 0.0022f * stretchAt(u), 0.0022f);
            }
        }
        b.solidFill(0xF0FFFFFF);
    }

    /** Bangladesh flag (green field, red disc toward the hoist), gently waving. */
    private static void flag(StickerBrush b, float cu, float cv, float len, boolean hoistLeft) {
        float hgt = len * 0.6f;
        float sx = stretchAt(cu);
        b.save();
        b.translate(cu, cv);
        b.scale(sx, 1f);
        b.rotate(hoistLeft ? -8f : 8f);
        float l = -len / 2, r = len / 2, t = -hgt / 2, btm = hgt / 2;
        float wv = hgt * 0.08f;
        b.begin();
        b.moveTo(l, t);
        b.cubicTo(l + len * 0.33f, t - wv, l + len * 0.66f, t + wv, r, t);
        b.lineTo(r, btm);
        b.cubicTo(l + len * 0.66f, btm + wv, l + len * 0.33f, btm - wv, l, btm);
        b.close();
        b.blur(len * 0.02f);
        b.linear(l, 0, r, 0, new int[]{0xE6006A4E, 0xE6007F5C, 0xE6005C43, 0xE6007553},
                new float[]{0f, 0.35f, 0.7f, 1f});
        b.fill();
        b.blur(0f);
        float dx = hoistLeft ? -len * 0.05f : len * 0.05f; // disc at 9/20 of the length from the hoist
        b.begin();
        b.circle(dx, 0f, len * 0.2f);
        b.blur(len * 0.015f);
        b.radial(dx - len * 0.05f, -len * 0.05f, len * 0.26f, new int[]{0xF2FF5560, 0xF2F42A41, 0xF2C81830},
                new float[]{0f, 0.5f, 1f});
        b.fill();
        b.blur(0f);
        b.restore();
    }

    static void flagCheeks(StickerBrush b, float w, float h) {
        float v = uy(50) + 0.005f;
        flag(b, ux(50) + 0.01f, v, 0.12f, true);
        flag(b, ux(280) - 0.01f, v, 0.12f, false);
    }

    static void whiskerPaint(StickerBrush b, float w, float h) {
        // Painted nose tip: a dark rounded triangle over the tip, and the philtrum line.
        float nu = 0.5f, nv = uy(4) + 0.004f;
        b.begin();
        b.moveTo(nu - 0.042f, nv - 0.016f);
        b.quadTo(nu, nv - 0.03f, nu + 0.042f, nv - 0.016f);
        b.quadTo(nu + 0.05f, nv - 0.004f, nu + 0.012f, nv + 0.03f);
        b.quadTo(nu, nv + 0.038f, nu - 0.012f, nv + 0.03f);
        b.quadTo(nu - 0.05f, nv - 0.004f, nu - 0.042f, nv - 0.016f);
        b.close();
        b.blur(0.002f);
        b.radial(nu, nv - 0.01f, 0.05f, new int[]{0xF0302428, 0xF0181214}, null);
        b.fill();
        b.blur(0f);
        b.begin();
        b.moveTo(nu, uy(2));
        b.lineTo(nu, uy(0) - 0.004f);
        b.blur(0.0012f);
        b.solidStroke(0xD0181214, 0.006f);
        // Whiskers: three tapered strokes per cheek, from beside the nostrils outward.
        for (int side = -1; side <= 1; side += 2) {
            for (int k = 0; k < 3; k++) {
                float u0 = 0.5f + side * 0.105f, v0 = 0.585f + k * 0.022f;
                float u1 = 0.5f + side * (0.30f + 0.01f * (k == 1 ? 1 : 0)), v1 = 0.55f + k * 0.045f;
                float mu = (u0 + u1) * 0.5f, mv = (v0 + v1) * 0.5f - 0.012f;
                // Taper: a thin closed shape, wide at the root.
                float tw = 0.0045f;
                b.begin();
                b.moveTo(u0, v0 - tw);
                b.quadTo(mu, mv - tw * 0.6f, u1, v1);
                b.quadTo(mu, mv + tw * 0.6f, u0, v0 + tw);
                b.close();
                b.blur(0.0012f);
                b.solidFill(0xE0181214);
            }
            // Freckle dots on the whisker pad.
            b.begin();
            b.circle(0.5f + side * 0.085f, 0.605f, 0.0032f);
            b.circle(0.5f + side * 0.098f, 0.628f, 0.0032f);
            b.circle(0.5f + side * 0.072f, 0.628f, 0.0032f);
            b.solidFill(0xD0181214);
        }
        b.blur(0f);
    }

    // ================================================================ colour helpers

    static int darken(int c, float k) {
        int a = c >>> 24;
        int r = Math.round(((c >> 16) & 0xFF) * k), g = Math.round(((c >> 8) & 0xFF) * k), bl = Math.round((c & 0xFF) * k);
        return (a << 24) | (r << 16) | (g << 8) | bl;
    }

    static int lighten(int c, float k) {
        int a = c >>> 24;
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, bl = c & 0xFF;
        r += Math.round((255 - r) * k);
        g += Math.round((255 - g) * k);
        bl += Math.round((255 - bl) * k);
        return (a << 24) | (r << 16) | (g << 8) | bl;
    }
}
