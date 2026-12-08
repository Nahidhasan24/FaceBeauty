package com.facebeauty;

/**
 * Everything a face sticker does per frame, in pure Java (no GL; unit-tested and used by the
 * off-device preview): head pose, gesture triggers, spring physics of dangling parts, trigger
 * reactions, particle emission and simulation, and finally one batch of textured quads (parts
 * and particles) that {@link StickerRenderer} uploads and draws with a single draw call.
 *
 * <p>Vertex format ({@link #STRIDE} floats): x, y in upright input uv (0..1, v up), u, v in the
 * atlas, then a premultiplied colour r, g, b, a that multiplies the premultiplied texel. Light
 * (additive) quads carry a = 0: with the blend ONE, ONE_MINUS_SRC_ALPHA they add their light and
 * hide nothing, so normal and glowing art share one draw call.
 *
 * <p>Cost: nothing for stickers without emitters, springs or triggers beyond the old per-part
 * placement; otherwise O(parts + live particles) per frame, no allocation once warmed up.
 */
final class StickerScene {

    static final int STRIDE = 8;
    /** Faces that get their own springs, triggers and particle budget. */
    static final int FACE_SLOTS = 2;
    /** Spring integration step. */
    private static final float SPRING_STEP = 1f / 120f;
    /** Size of the particle field for screen emitters (fraction of the picture's short side). */
    static final float SCREEN_UNIT = 0.16f;

    /** Per-face state. */
    static final class Face {
        final StickerMath.Pose pose = new StickerMath.Pose();
        final StickerTriggers triggers = new StickerTriggers();
        boolean valid;
        /** Spring tips per part: x, y (px), vx, vy (px / s); NaN x = not started. */
        float[] spring = new float[0];
        /** Seconds since each part's reaction trigger fired (large = idle). */
        float[] reactT = new float[0];
        /** Pop-in value and its velocity per part ({@link StickerSpec.Part#showWhile}). */
        float[] show = new float[0];
        float[] twitchIn = new float[0];
        /** Emission carry per emitter (fractional particles). */
        float[] carry = new float[0];
        /** Centre of each part this frame (px), for trails. */
        float[] partXY = new float[0];
        /** Rest position of each spring tip this frame (px). */
        float[] target = new float[0];

        void bind(StickerSpec spec) {
            int n = spec.parts.size();
            spring = new float[4 * n];
            for (int i = 0; i < n; i++) spring[4 * i] = Float.NaN;
            reactT = new float[n];
            java.util.Arrays.fill(reactT, 1e3f);
            show = new float[2 * n];
            twitchIn = new float[n];
            carry = new float[spec.emitters.size()];
            partXY = new float[2 * n];
            target = new float[2 * n];
            triggers.reset();
            valid = false;
        }
    }

    final Face[] slots = new Face[FACE_SLOTS];
    final StickerParticles particles = new StickerParticles(StickerParticles.PER_FACE * FACE_SLOTS, 0x5EED);
    private StickerSpec spec;
    private float screenCarry;

    float[] verts = new float[256 * 6 * STRIDE];
    int floats;

    private final StickerMath.Dyn dyn = new StickerMath.Dyn();
    private final float[] anchor = new float[2];
    private final float[] corners = new float[8];
    private final float[] p2 = new float[2];

    StickerScene() {
        for (int i = 0; i < FACE_SLOTS; i++) slots[i] = new Face();
    }

    StickerSpec spec() {
        return spec;
    }

    /** Starts over for {@code s} (a new sticker selection, or a new still picture). */
    void reset(StickerSpec s) {
        spec = s;
        particles.reset(s, FACE_SLOTS);
        if (s != null) for (Face f : slots) f.bind(s);
        screenCarry = 0f;
    }

    boolean hasParticles() {
        return particles.count > 0;
    }

    /**
     * Advances the scene by {@code dt} seconds: poses, triggers, springs, emission (only while
     * {@code emit} &gt; 0, i.e. the face is tracked) and the particle simulation.
     *
     * @param faces landmarks per face (normalized, y down); may be empty while particles finish
     * @param emit  0..1 emission strength (0 when the face is lost: particles only finish)
     */
    void update(float[][] faces, float emit, float[] opA, float[] opB, int opCount, int inW, int inH,
                float dt, float timeS) {
        if (spec == null) return;
        dt = Math.max(0f, Math.min(dt, StickerParticles.MAX_DT));
        int nFaces = Math.min(faces.length, FACE_SLOTS);
        for (int fi = 0; fi < FACE_SLOTS; fi++) {
            Face f = slots[fi];
            boolean ok = fi < nFaces && StickerMath.pose(faces[fi], inW, inH, f.pose);
            if (!ok) {
                f.valid = false;
                continue;
            }
            if (!f.valid) {
                // A face (re)appears: springs start at rest.
                for (int i = 0; i < f.spring.length; i += 4) f.spring[i] = Float.NaN;
            }
            f.valid = true;
            f.triggers.update(faces[fi], inW, inH, f.pose, dt);
            updateParts(f, faces[fi], opA, opB, opCount, inW, inH, dt, timeS);
        }
        // Emission, then the simulation.
        if (emit > 0f && !spec.emitters.isEmpty()) {
            for (int fi = 0; fi < nFaces; fi++) {
                Face f = slots[fi];
                if (f.valid) emitFace(fi, f, faces[fi], emit, opA, opB, opCount, inW, inH, dt);
            }
            if (nFaces > 0) emitScreen(emit, inW, inH, dt);
        }
        particles.step(dt);
    }

    // ------------------------------------------------------------ parts: springs and reactions

    private void updateParts(Face f, float[] lm, float[] opA, float[] opB, int opCount, int inW, int inH,
                             float dt, float timeS) {
        StickerMath.Pose pose = f.pose;
        float sgn = pose.mirrored ? -1f : 1f;
        for (int i = 0; i < spec.parts.size(); i++) {
            StickerSpec.Part part = spec.parts.get(i);
            // Reactions to gesture events.
            if (part.react != 0) {
                f.reactT[i] += dt;
                if (f.triggers.event(part.reactTrigger)) f.reactT[i] = 0f;
            }
            if (part.showWhile != 0) {
                // A bouncy spring toward shown (1) or hidden (0).
                float target = f.triggers.state(part.showWhile) ? 1f : 0f;
                float v = f.show[2 * i], vel = f.show[2 * i + 1];
                for (float t = 0f; t < dt; t += SPRING_STEP) {
                    float h = Math.min(SPRING_STEP, dt - t);
                    vel += (180f * (target - v) - 12f * vel) * h;
                    v += vel * h;
                }
                if (target == 0f && v < 0.02f) {
                    v = 0f;
                    vel = 0f;
                }
                f.show[2 * i] = v;
                f.show[2 * i + 1] = vel;
            }
            if (part.springHz <= 0f) continue;
            // The spring's rest tip: one face unit from the pivot, along the part's axis.
            StickerMath.anchor(lm, part.anchor, inW, inH, anchor);
            if (opCount > 0) StickerMath.unwarp(anchor[0], anchor[1], opA, opB, opCount, 8, anchor);
            float S = pose.scale;
            float lateral = sgn * part.ox * (float) Math.cos(pose.yaw) + part.depth * (float) Math.sin(pose.yaw);
            float px = anchor[0] + (pose.exX * lateral + pose.eyX * part.oy) * S;
            float py = anchor[1] + (pose.exY * lateral + pose.eyY * part.oy) * S;
            restDir(pose, part, sgn, p2);
            float tx = px + p2[0] * S, ty = py + p2[1] * S;
            f.target[2 * i] = tx;
            f.target[2 * i + 1] = ty;
            int k = 4 * i;
            if (Float.isNaN(f.spring[k])) {
                f.spring[k] = tx;
                f.spring[k + 1] = ty;
                f.spring[k + 2] = f.spring[k + 3] = 0f;
                f.twitchIn[i] = part.twitchEvery * (0.3f + particles.random());
            }
            if (part.twitchEvery > 0f) {
                f.twitchIn[i] -= dt;
                if (f.twitchIn[i] <= 0f) {
                    // A flick sideways (perpendicular to the part), random side and strength.
                    float kick = (particles.random() < 0.5f ? -1f : 1f) * (2.2f + 1.6f * particles.random()) * S;
                    f.spring[k + 2] += -p2[1] * kick;
                    f.spring[k + 3] += p2[0] * kick;
                    f.twitchIn[i] = part.twitchEvery * (0.5f + particles.random());
                }
            }
            float w = (float) (2.0 * Math.PI * part.springHz);
            float stiff = w * w, damp = 2f * part.springDamping * w;
            float x = f.spring[k], y = f.spring[k + 1], vx = f.spring[k + 2], vy = f.spring[k + 3];
            for (float t = 0f; t < dt; t += SPRING_STEP) {
                float h = Math.min(SPRING_STEP, dt - t);
                vx += (stiff * (tx - x) - damp * vx) * h;
                vy += (stiff * (ty - y) - damp * vy) * h;
                x += vx * h;
                y += vy * h;
            }
            // Never let a lost frame or a jump in tracking fling the tip away.
            float lim = 1.2f * S;
            float ddx = x - tx, ddy = y - ty;
            float d = (float) Math.hypot(ddx, ddy);
            if (d > lim) {
                x = tx + ddx * lim / d;
                y = ty + ddy * lim / d;
            }
            f.spring[k] = x;
            f.spring[k + 1] = y;
            f.spring[k + 2] = vx;
            f.spring[k + 3] = vy;
        }
    }

    /** Unit vector (screen, y up) from a part's pivot toward its body, at rest. */
    private static void restDir(StickerMath.Pose pose, StickerSpec.Part part, float sgn, float[] out) {
        double a = Math.toRadians(sgn * part.rotation);
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        float hang = part.pivotY < 0.5f ? -1f : 1f; // pivot at the top: the part hangs down
        // Face up axis turned by the part's rotation.
        float ux = -s, uy = c;
        out[0] = hang * (pose.exX * ux + pose.eyX * uy);
        out[1] = hang * (pose.exY * ux + pose.eyY * uy);
    }

    /** This frame's spring / reaction extras of part {@code i} on face {@code f}. */
    private void dynamics(Face f, int i, StickerSpec.Part part, StickerMath.Dyn d) {
        d.clear();
        if (part.springHz > 0f && !Float.isNaN(f.spring[4 * i])) {
            StickerMath.Pose pose = f.pose;
            float S = pose.scale;
            restDir(pose, part, pose.mirrored ? -1f : 1f, p2);
            float tx = p2[0], ty = p2[1];
            // Lag of the tip behind its rest point, face units.
            float lx = (f.spring[4 * i] - f.target[2 * i]) / S;
            float ly = (f.spring[4 * i + 1] - f.target[2 * i + 1]) / S;
            float swing = part.springSwing * (tx * ly - ty * lx);
            d.rot = StickerMath.clamp(swing, -part.springMaxDeg, part.springMaxDeg);
            d.dx = lx * part.springMove;
            d.dy = ly * part.springMove;
        }
        if (part.react != 0) {
            float t = f.reactT[i];
            if (t < 2f) {
                float env = (float) Math.exp(-5.0 * t);
                switch (part.react) {
                    case StickerSpec.REACT_SQUEAK: {
                        float w = env * (float) Math.cos(2.0 * Math.PI * 4.5 * t) * part.reactAmp;
                        d.sx *= 1f + w;
                        d.sy *= 1f - 0.8f * w;
                        break;
                    }
                    case StickerSpec.REACT_FLASH:
                        d.bright *= 1f + part.reactAmp * env;
                        break;
                    case StickerSpec.REACT_SHAKE:
                        d.rot += part.reactAmp * env * (float) Math.sin(2.0 * Math.PI * 6.0 * t);
                        break;
                    default:
                        break;
                }
            }
        }
        if (part.showWhile != 0) {
            float v = f.show[2 * i];
            d.sx *= Math.max(0f, v);
            d.sy *= Math.max(0f, v);
            d.alpha *= StickerMath.clamp(v * 2f, 0f, 1f);
        }
    }

    // ------------------------------------------------------------ emission

    private void emitFace(int fi, Face f, float[] lm, float emit, float[] opA, float[] opB, int opCount,
                          int inW, int inH, float dt) {
        StickerMath.Pose pose = f.pose;
        float sgn = pose.mirrored ? -1f : 1f;
        float S = pose.scale;
        // Face axes with authored-for-unmirrored x.
        float axX = sgn * pose.exX, axY = sgn * pose.exY;
        for (int e = 0; e < spec.emitters.size(); e++) {
            StickerSpec.Emitter em = spec.emitters.get(e);
            if (em.shape == StickerSpec.SCREEN_TOP) continue;
            int n = 0;
            if (em.rate > 0f && (em.rateWhile == 0 || f.triggers.state(em.rateWhile))) {
                f.carry[e] += em.rate * dt * emit;
                n = (int) f.carry[e];
                f.carry[e] -= n;
            }
            if (em.burstOn != 0 && f.triggers.event(em.burstOn)) n += em.burst;
            if (em.burstOn2 != 0 && f.triggers.event(em.burstOn2)) n += em.burst2;
            for (int k = 0; k < n; k++) {
                if (!spawnPoint(em, f, lm, opA, opB, opCount, inW, inH, p2)) continue;
                float vax = em.screenDir ? 1f : axX, vay = em.screenDir ? 0f : axY;
                float vux = em.screenDir ? 0f : pose.eyX, vuy = em.screenDir ? 1f : pose.eyY;
                if (!particles.spawnDirected(e, fi, p2[0], p2[1], S, vax, vay, vux, vuy)) break;
            }
        }
    }

    private void emitScreen(float emit, int inW, int inH, float dt) {
        float unit = SCREEN_UNIT * Math.min(inW, inH);
        for (int e = 0; e < spec.emitters.size(); e++) {
            StickerSpec.Emitter em = spec.emitters.get(e);
            if (em.shape != StickerSpec.SCREEN_TOP) continue;
            screenCarry += em.rate * dt * emit;
            int n = (int) screenCarry;
            screenCarry -= n;
            for (int k = 0; k < n; k++) {
                float x = particles.random() * inW;
                float y = inH + em.sizeMax * unit * 0.6f;
                if (!particles.spawnDirected(e, 0, x, y, unit, 1f, 0f, 0f, 1f)) break;
            }
        }
    }

    /** A birth position (px, y up) for one particle of {@code em} on face {@code f}. */
    private boolean spawnPoint(StickerSpec.Emitter em, Face f, float[] lm, float[] opA, float[] opB,
                               int opCount, int inW, int inH, float[] out) {
        StickerMath.Pose pose = f.pose;
        float sgn = pose.mirrored ? -1f : 1f;
        float S = pose.scale;
        float axX = sgn * pose.exX, axY = sgn * pose.exY;
        switch (em.shape) {
            case StickerSpec.SHAPE_PART: {
                if (em.part < 0 || em.part >= spec.parts.size()) return false;
                float a = particles.random() * 6.2832f, r = (float) Math.sqrt(particles.random());
                out[0] = f.partXY[2 * em.part] + (float) Math.cos(a) * r * em.rx * S;
                out[1] = f.partXY[2 * em.part + 1] + (float) Math.sin(a) * r * em.ry * S;
                return true;
            }
            case StickerSpec.SHAPE_CONTOUR: {
                int[] oval = FaceRegions.FACE_OVAL;
                float nx = StickerMath.px(lm, FaceRegions.NOSE_TIP, inW), ny = StickerMath.py(lm, FaceRegions.NOSE_TIP, inH);
                for (int attempt = 0; attempt < 8; attempt++) {
                    int i = (int) (particles.random() * oval.length) % oval.length;
                    int j = (i + 1) % oval.length;
                    float t = particles.random();
                    float x = StickerMath.px(lm, oval[i], inW) * (1f - t) + StickerMath.px(lm, oval[j], inW) * t;
                    float y = StickerMath.py(lm, oval[i], inH) * (1f - t) + StickerMath.py(lm, oval[j], inH) * t;
                    float up = ((x - nx) * pose.eyX + (y - ny) * pose.eyY) / S;
                    if (up < em.oy) continue;
                    float dx = x - nx, dy = y - ny;
                    float d = (float) Math.hypot(dx, dy);
                    if (d > 1e-3f) {
                        float push = em.rx * S * (0.7f + 0.3f * particles.random());
                        x += dx / d * push;
                        y += dy / d * push;
                    }
                    if (opCount > 0) {
                        StickerMath.unwarp(x, y, opA, opB, opCount, 6, out);
                    } else {
                        out[0] = x;
                        out[1] = y;
                    }
                    return true;
                }
                return false;
            }
            default: {
                StickerMath.anchor(lm, em.anchor, inW, inH, anchor);
                if (opCount > 0) StickerMath.unwarp(anchor[0], anchor[1], opA, opB, opCount, 6, anchor);
                float a = particles.random() * 6.2832f;
                float r = em.shape == StickerSpec.SHAPE_RING ? 1f : (float) Math.sqrt(particles.random());
                float lx = em.ox + (float) Math.cos(a) * r * em.rx;
                float ly = em.oy + (float) Math.sin(a) * r * em.ry;
                lx *= (float) Math.cos(pose.yaw);
                out[0] = anchor[0] + (axX * lx + pose.eyX * ly) * S;
                out[1] = anchor[1] + (axY * lx + pose.eyY * ly) * S;
                return true;
            }
        }
    }

    // ------------------------------------------------------------ quads

    /**
     * Builds this frame's quads into {@link #verts} ({@link #floats} used): back particles, the
     * parts of every face, front particles.
     *
     * @param rects atlas rectangle per cell (u0, v0, u1, v1)
     * @param presence face tracking fade (parts); particles keep their own life
     */
    int build(float[][] faces, float presence, float[] opA, float[] opB, int opCount, int inW, int inH,
              float timeS, float[] rects) {
        floats = 0;
        if (spec == null || rects == null) return 0;
        int nParts = spec.parts.size();
        particleQuads(false, inW, inH, rects);
        if (presence > 0f && nParts > 0) {
            for (int fi = 0; fi < faces.length; fi++) {
                Face f = fi < FACE_SLOTS ? slots[fi] : null;
                StickerMath.Pose pose;
                if (f != null && f.valid) {
                    pose = f.pose;
                } else {
                    pose = scratchPose;
                    if (!StickerMath.pose(faces[fi], inW, inH, pose)) continue;
                }
                partQuads(f != null && f.valid ? f : null, fi, faces[fi], pose, presence, opA, opB, opCount,
                        inW, inH, timeS, rects);
            }
        }
        particleQuads(true, inW, inH, rects);
        return floats;
    }

    private final StickerMath.Pose scratchPose = new StickerMath.Pose();

    private void partQuads(Face f, int fi, float[] lm, StickerMath.Pose pose, float presence, float[] opA,
                           float[] opB, int opCount, int inW, int inH, float timeS, float[] rects) {
        float sgn = pose.mirrored ? -1f : 1f;
        int nParts = spec.parts.size();
        for (int i = 0; i < nParts; i++) {
            StickerSpec.Part part = spec.parts.get(i);
            StickerMath.anchor(lm, part.anchor, inW, inH, anchor);
            // Stickers sit where the (reshaped) face is shown, not where it was captured.
            if (opCount > 0) StickerMath.unwarp(anchor[0], anchor[1], opA, opB, opCount, 8, anchor);
            if (f != null) dynamics(f, i, part, dyn);
            else dyn.clear();
            if (part.showWhile != 0 && f == null) continue;
            int frame = StickerMath.frame(part, timeS);
            if (frame < 0) continue;
            float a = StickerMath.place(pose, anchor[0], anchor[1], part, timeS, dyn, corners) * presence;
            if (f != null) {
                f.partXY[2 * i] = 0.5f * (corners[0] + corners[6]);
                f.partXY[2 * i + 1] = 0.5f * (corners[1] + corners[7]);
            }
            if (a <= 0.004f) continue;
            int cell = Math.min(part.cell + frame, spec.cells.size() - 1);
            float bright = Math.min(part.additive > 0f ? 3f : 1f, dyn.bright);
            quad(corners, cell, part.flipX, a * bright, a * (1f - part.additive), 0xFFFFFFFF, inW, inH, rects);
        }
    }

    private void particleQuads(boolean front, int inW, int inH, float[] rects) {
        StickerParticles ps = particles;
        for (int i = 0; i < ps.count; i++) {
            StickerSpec.Emitter em = spec.emitters.get(ps.emitter[i]);
            if (em.front != front) continue;
            float a = particleCorners(i, corners);
            if (a <= 0.004f) continue;
            int tint = ps.color[i];
            if (em.colorEnd != 0) tint = lerpColor(tint, em.colorEnd, ps.age[i] / ps.life[i]);
            quad(corners, ps.cell[i], false, a, a * (1f - em.additive), tint, inW, inH, rects);
        }
    }

    static int lerpColor(int c0, int c1, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int out = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            float a = (c0 >>> sh) & 0xFF, b = (c1 >>> sh) & 0xFF;
            out |= Math.round(a + (b - a) * t) << sh;
        }
        return out;
    }

    /**
     * Corners (TL, TR, BL, BR of the cell; px, y up) of live particle {@code i} now: size over
     * life, wobble, spin and flutter applied.
     *
     * @return its opacity over life
     */
    float particleCorners(int i, float[] out) {
        StickerParticles ps = particles;
        StickerSpec.Emitter em = spec.emitters.get(ps.emitter[i]);
        float t = ps.age[i] / ps.life[i];
        float a = StickerParticles.alphaAt(em, t);
        float sz = ps.size[i] * StickerParticles.sizeAt(em, t);
        StickerSpec.Cell cell = spec.cells.get(ps.cell[i]);
        float hw = 0.5f * sz, hh = hw * cell.h / cell.w;
        float cx = ps.x[i], cy = ps.y[i];
        if (em.wobble > 0f) {
            cx += em.wobble * ps.unit[i] * (float) Math.sin(2.0 * Math.PI * (em.wobbleHz * ps.age[i] + ps.seed[i]));
        }
        if (em.flutterHz > 0f) {
            float fl = (float) Math.cos(2.0 * Math.PI * (em.flutterHz * ps.age[i] + ps.seed[i]));
            hw *= Math.abs(fl) < 0.12f ? Math.copySign(0.12f, fl) : fl;
        }
        double r = Math.toRadians(ps.angle[i]);
        float c = (float) Math.cos(r), s = (float) Math.sin(r);
        for (int k = 0; k < 4; k++) {
            float lx = (k & 1) == 0 ? -hw : hw;
            float ly = (k >> 1) == 0 ? hh : -hh;
            out[2 * k] = cx + lx * c - ly * s;
            out[2 * k + 1] = cy + lx * s + ly * c;
        }
        return a;
    }

    private static final int[] TRI = {0, 2, 1, 1, 2, 3};

    /**
     * One quad (two triangles). {@code light} scales the colour, {@code cover} is the alpha (how
     * much it hides what is behind: 0 for additive light).
     */
    private void quad(float[] c, int cell, boolean flipX, float light, float cover, int tint, int inW, int inH,
                      float[] rects) {
        if (floats + 6 * STRIDE > verts.length) {
            float[] bigger = new float[verts.length * 2];
            System.arraycopy(verts, 0, bigger, 0, floats);
            verts = bigger;
        }
        int q = cell * 4;
        float u0 = rects[q], v0 = rects[q + 1], u1 = rects[q + 2], v1 = rects[q + 3];
        if (flipX) {
            float t = u0;
            u0 = u1;
            u1 = t;
        }
        float ta = (tint >>> 24) / 255f;
        float r = ((tint >> 16) & 0xFF) / 255f * light * ta;
        float g = ((tint >> 8) & 0xFF) / 255f * light * ta;
        float b = (tint & 0xFF) / 255f * light * ta;
        float al = cover * ta;
        for (int k : TRI) {
            verts[floats++] = c[2 * k] / inW;
            verts[floats++] = c[2 * k + 1] / inH;
            verts[floats++] = (k & 1) == 0 ? u0 : u1;
            verts[floats++] = (k >> 1) == 0 ? v0 : v1;
            verts[floats++] = r;
            verts[floats++] = g;
            verts[floats++] = b;
            verts[floats++] = al;
        }
    }

    /**
     * For a still picture: runs the scene for a few seconds on the same faces so the particles
     * are already flowing in the single frame that is drawn. Deterministic.
     */
    void prewarm(float[][] faces, float[] opA, float[] opB, int opCount, int inW, int inH, float timeS) {
        if (spec == null || spec.emitters.isEmpty()) {
            update(faces, 1f, opA, opB, opCount, inW, inH, 0f, timeS);
            return;
        }
        float secs = 0f;
        for (StickerSpec.Emitter e : spec.emitters) {
            secs = Math.max(secs, e.prewarm >= 0f ? e.prewarm : e.lifeMax * 0.9f);
        }
        secs = Math.min(4f, secs);
        float dt = 1f / 30f;
        int steps = Math.max(1, (int) (secs / dt));
        for (int k = 0; k < steps; k++) {
            update(faces, 1f, opA, opB, opCount, inW, inH, dt, timeS - (steps - k) * dt);
        }
    }
}
