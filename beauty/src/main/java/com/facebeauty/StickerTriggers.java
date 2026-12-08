package com.facebeauty;

/**
 * Face gestures that make AR stickers react: mouth open, blink, smile, nod and head turn. Pure
 * Java (unit-tested), fed once per frame with the landmarks and the frame time. Every detector has
 * hysteresis (separate on and off thresholds) and a refractory time, so jitter never makes an
 * effect stutter; per-person differences (eye shape, mouth width) are handled with slowly adapting
 * baselines instead of fixed numbers.
 *
 * <p>{@link #state(int)} holds while a gesture lasts; {@link #event(int)} is true for exactly
 * one frame when it starts.
 */
final class StickerTriggers {

    /**
     * A two-threshold switch with a minimum time between rising edges and an optional time the
     * value must stay past the on threshold before it switches (a debounce).
     */
    static final class Hysteresis {
        final float on;
        final float off;
        final float refractory;
        final float hold;
        boolean state;
        boolean rose;
        private float sinceRise = 1e9f;
        private float above;

        Hysteresis(float on, float off, float refractory) {
            this(on, off, refractory, 0f);
        }

        Hysteresis(float on, float off, float refractory, float hold) {
            this.on = on;
            this.off = off;
            this.refractory = refractory;
            this.hold = hold;
        }

        /** Rising when {@code v >= on} (or {@code <= on} if on < off, a falling detector). */
        boolean update(float v, float dt) {
            sinceRise += dt;
            rose = false;
            boolean high = on >= off;
            if (!state) {
                boolean past = high ? v >= on : v <= on;
                above = past ? above + dt : 0f;
                if (past && above >= hold && sinceRise >= refractory) {
                    state = true;
                    rose = true;
                    sinceRise = 0f;
                }
            } else if (high ? v < off : v > off) {
                state = false;
                above = 0f;
            }
            return rose;
        }

        void reset() {
            state = false;
            rose = false;
            sinceRise = 1e9f;
            above = 0f;
        }
    }

    // Thresholds in face units (outer-eye-corner distance) or ratios.
    /** Lip gap (face units) that opens / closes the mouth trigger. */
    static final float MOUTH_ON = 0.20f;
    static final float MOUTH_OFF = 0.11f;
    /** Eye opening relative to the person's open-eye baseline. */
    static final float BLINK_ON = 0.55f;
    static final float BLINK_OFF = 0.75f;
    /**
     * Smile score over the neutral baseline (face units): mouth widening plus the lift of the
     * mouth corners above the lips' centre.
     */
    static final float SMILE_ON = 0.09f;
    static final float SMILE_OFF = 0.05f;
    /** Pitch change (fast minus slow average, face units) for a nod. */
    static final float NOD_ON = 0.05f;
    static final float NOD_OFF = 0.02f;
    /** |yaw| in radians for a head turn. */
    static final float TURN_ON = 0.42f;
    static final float TURN_OFF = 0.30f;

    final Hysteresis mouth = new Hysteresis(MOUTH_ON, MOUTH_OFF, 0.25f, 0.04f);
    final Hysteresis blink = new Hysteresis(BLINK_ON, BLINK_OFF, 0.35f);
    final Hysteresis smile = new Hysteresis(SMILE_ON, SMILE_OFF, 1.0f, 0.15f);
    final Hysteresis nod = new Hysteresis(NOD_ON, NOD_OFF, 0.6f);
    final Hysteresis turn = new Hysteresis(TURN_ON, TURN_OFF, 0.5f, 0.06f);

    /** Open-eye baseline (eye height / width), smile baseline (mouth width), pitch averages. */
    float eyeBase;
    float mouthBase;
    float pitchFast;
    float pitchSlow;
    private float noseX;
    private float noseY;
    private boolean primed;

    void reset() {
        mouth.reset();
        blink.reset();
        smile.reset();
        nod.reset();
        turn.reset();
        primed = false;
    }

    /**
     * Updates every detector from one face.
     *
     * @param lm   normalized landmarks (y down)
     * @param pose the face's pose from {@link StickerMath#pose}, same w x h
     * @param dt   seconds since the last update (0 for the first)
     */
    void update(float[] lm, int w, int h, StickerMath.Pose pose, float dt) {
        dt = Math.max(0f, Math.min(dt, StickerParticles.MAX_DT));
        float s = pose.scale;
        float eye = 0.5f * (opening(lm, w, h, 159, 145, 33, 133) + opening(lm, w, h, 386, 374, 362, 263));
        float mw = dist(lm, w, h, FaceRegions.MOUTH_RIGHT, FaceRegions.MOUTH_LEFT) / s
                / Math.max(0.45f, (float) Math.cos(pose.yaw));
        // Corner lift: lips' centre minus the corners, along the face's up axis (+ = corners up).
        float lcx = 0.5f * (StickerMath.px(lm, 13, w) + StickerMath.px(lm, 14, w));
        float lcy = 0.5f * (StickerMath.py(lm, 13, h) + StickerMath.py(lm, 14, h));
        float ccx = 0.5f * (StickerMath.px(lm, 61, w) + StickerMath.px(lm, 291, w));
        float ccy = 0.5f * (StickerMath.py(lm, 61, h) + StickerMath.py(lm, 291, h));
        mw += ((ccx - lcx) * pose.eyX + (ccy - lcy) * pose.eyY) / s;
        // Pitch proxy: how far the nose tip sits below the eye line, along the face's up axis.
        float mx = 0.5f * (StickerMath.px(lm, 33, w) + StickerMath.px(lm, 263, w));
        float my = 0.5f * (StickerMath.py(lm, 33, h) + StickerMath.py(lm, 263, h));
        float pitch = ((mx - StickerMath.px(lm, 1, w)) * pose.eyX + (my - StickerMath.py(lm, 1, h)) * pose.eyY) / s;
        float nx = StickerMath.px(lm, 1, w), ny = StickerMath.py(lm, 1, h);
        // Fast head motion (and the blur and hands that come with it) fakes expressions.
        float speed = primed && dt > 0f ? (float) Math.hypot(nx - noseX, ny - noseY) / s / dt : 0f;
        noseX = nx;
        noseY = ny;
        if (!primed) {
            eyeBase = eye;
            mouthBase = mw;
            pitchFast = pitchSlow = pitch;
            primed = true;
        }

        mouth.update(pose.mouthOpen, dt);

        // Blink: eyes closing well below the open baseline. The baseline follows the eyes up
        // quickly and down slowly, and is frozen while the eyes are shut.
        boolean frontal = Math.abs(pose.yaw) < 0.5f;
        float rel = eyeBase > 1e-4f ? eye / eyeBase : 1f;
        blink.update(frontal ? rel : 1f, dt);
        if (!blink.state) eyeBase += (eye - eyeBase) * Math.min(1f, dt * (eye > eyeBase ? 4f : 0.25f));

        // Smile: the mouth widens over its neutral width (baseline follows down fast, up slowly;
        // frozen while smiling and while talking).
        float wide = mw - mouthBase;
        // Only judged on a roughly frontal face with the mouth not wide open.
        boolean judge = !mouth.state && Math.abs(pose.yaw) < 0.35f && speed < 1.5f;
        smile.update(judge ? wide : Math.min(wide, SMILE_OFF), dt);
        if (!smile.state && !mouth.state) {
            mouthBase += (mw - mouthBase) * Math.min(1f, dt * (mw < mouthBase ? 3f : 0.12f));
        }

        // Nod: the pitch proxy moves quickly away from its slow average.
        pitchFast += (pitch - pitchFast) * Math.min(1f, dt / 0.05f);
        pitchSlow += (pitch - pitchSlow) * Math.min(1f, dt / 0.6f);
        nod.update(Math.abs(pose.yaw) < 0.4f ? Math.abs(pitchFast - pitchSlow) : 0f, dt);

        turn.update(Math.abs(pose.yaw), dt);
    }

    /** True while the gesture lasts (mouth open, smiling, head turned; blink/nod for their frame). */
    boolean state(int trigger) {
        switch (trigger) {
            case StickerSpec.TRIG_MOUTH: return mouth.state;
            case StickerSpec.TRIG_BLINK: return blink.state;
            case StickerSpec.TRIG_SMILE: return smile.state;
            case StickerSpec.TRIG_NOD: return nod.state;
            case StickerSpec.TRIG_TURN: return turn.state;
            default: return true;
        }
    }

    /** True on the frame the gesture starts. */
    boolean event(int trigger) {
        switch (trigger) {
            case StickerSpec.TRIG_MOUTH: return mouth.rose;
            case StickerSpec.TRIG_BLINK: return blink.rose;
            case StickerSpec.TRIG_SMILE: return smile.rose;
            case StickerSpec.TRIG_NOD: return nod.rose;
            case StickerSpec.TRIG_TURN: return turn.rose;
            default: return false;
        }
    }

    /** Eye height / width. */
    static float opening(float[] lm, int w, int h, int upper, int lower, int c0, int c1) {
        float wd = dist(lm, w, h, c0, c1);
        return wd > 1e-3f ? dist(lm, w, h, upper, lower) / wd : 0f;
    }

    static float dist(float[] lm, int w, int h, int a, int b) {
        return (float) Math.hypot(StickerMath.px(lm, a, w) - StickerMath.px(lm, b, w),
                StickerMath.py(lm, a, h) - StickerMath.py(lm, b, h));
    }
}
