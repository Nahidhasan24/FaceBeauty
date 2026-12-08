package com.facebeauty;

import java.util.ArrayList;
import java.util.List;

/**
 * How one sticker is built (pure data, no Android types): the pieces of art ("cells", each painted
 * procedurally into a texture atlas), the parts that place those cells on the face, an optional
 * face paint painted in canonical face UV space, or a frame grid.
 *
 * <p>Face units: 1 = the frontal distance between the outer eye corners (see
 * {@link StickerMath.Pose#scale}). Offsets are along the face's own axes (x to the image right,
 * y up), so a part follows head roll; {@link Part#depth} makes it swing correctly with head yaw.
 */
final class StickerSpec {

    /** Paints one piece of art into a {@code w x h} box (y down, origin top-left). */
    interface Painter {
        void paint(StickerBrush b, float w, float h);
    }

    /** One piece of art; its pixel size in the atlas (aspect = h / w). */
    static final class Cell {
        final int w;
        final int h;
        final Painter painter;
        /** A flip-book frame: may be mostly (or wholly) empty. */
        boolean sparse;

        Cell(int w, int h, Painter painter) {
            this.w = w;
            this.h = h;
            this.painter = painter;
        }
    }

    static final int ANIM_NONE = 0;
    /** Up/down by {@code amp} face units. */
    static final int ANIM_BOB = 1;
    /** Rotates by {@code amp} degrees around the pivot. */
    static final int ANIM_SWAY = 2;
    /** Scale by 1 +- {@code amp} and brightness pulse (sparkles). */
    static final int ANIM_TWINKLE = 3;
    /** Scale by 1 +- {@code amp} (a heartbeat). */
    static final int ANIM_PULSE = 4;
    /**
     * Elliptic orbit around the anchor: {@code amp} wide, {@code amp2} high (face units), passing
     * behind the head (smaller, dimmer, shifted with yaw) for half of each turn.
     */
    static final int ANIM_ORBIT = 5;
    /** Brightness breathes between 1 - {@code amp} and 1 (glows, halos, neon). */
    static final int ANIM_GLOW = 6;
    /** Turns {@code amp} degrees per second. */
    static final int ANIM_SPIN = 7;
    /**
     * Flip-book over {@link Part#frames} consecutive cells at {@code freq} frames per second, played
     * once every {@link Part#period} seconds (hidden in between); period 0 = loop.
     */
    static final int ANIM_FLIPBOOK = 8;
    /** Every {@link Part#period} seconds a short, quick wiggle: scale 1 +- {@code amp} (a sniff). */
    static final int ANIM_WIGGLE = 9;
    /**
     * A glint: every {@link Part#period} seconds it flashes up and away for {@code amp} seconds,
     * turning a little (hidden in between).
     */
    static final int ANIM_FLASH = 10;

    // Face triggers (see StickerTriggers). Events fire once on the rising edge; states last while held.
    static final int TRIG_NONE = 0;
    /** State: the mouth is open (with hysteresis). Event: it just opened. */
    static final int TRIG_MOUTH = 1;
    /** Event: both eyes blinked. */
    static final int TRIG_BLINK = 2;
    /** State: smiling. Event: a smile started. */
    static final int TRIG_SMILE = 3;
    /** Event: a quick nod (pitch up/down). */
    static final int TRIG_NOD = 4;
    /** State: head turned more than ~25 degrees. Event: just turned. */
    static final int TRIG_TURN = 5;

    /** Reaction to a trigger event: a springy scale "boing" (clown nose squeak). */
    static final int REACT_SQUEAK = 1;
    /** Reaction: a bright flash that decays (neon, glints). */
    static final int REACT_FLASH = 2;
    /** Reaction: a quick wobble of the rotation (a shake). */
    static final int REACT_SHAKE = 3;

    /** One placed copy of a cell. */
    static final class Part {
        final int cell;
        /** Landmarks whose average is the anchor point. */
        int[] anchor = {FaceRegions.FOREHEAD};
        /** Offset from the anchor in face units (x right, y up), before yaw. */
        float ox;
        float oy;
        /** Distance in front of (+) or behind (-) the anchor, face units; shifts sideways with yaw. */
        float depth;
        /** Width in face units; height follows the cell's aspect. */
        float width = 1f;
        /** Point of the cell (0..1, y down) that sits on the anchor and that rotations turn around. */
        float pivotX = 0.5f;
        float pivotY = 0.5f;
        /** Counter-clockwise degrees in the face plane. */
        float rotation;
        /**
         * Direction the part's surface faces around the vertical axis (radians, + toward image right):
         * 0 for parts facing the camera, about +-0.6 for cheeks. Controls the yaw squash and when
         * the part turns away and fades out.
         */
        float facing;
        /** 1 = full yaw squash (flat art turning with the head), 0 = none. */
        float squash = 1f;
        /** Draw the cell mirrored left-right. */
        boolean flipX;
        int anim = ANIM_NONE;
        float amp;
        /** Cycles per second. */
        float freq = 1f;
        /** Phase offset in cycles. */
        float phase;
        /** Only shown while the mouth is open. */
        boolean mouthOpen;
        /** Cell h / w, filled in by {@link StickerSpec#part}. */
        float aspect = 1f;
        /** Second amplitude (orbit height in face units). */
        float amp2;
        /** Seconds between flip-book plays / wiggles. */
        float period;
        /** Flip-book frame count (cells {@code cell .. cell + frames - 1}). */
        int frames = 1;
        /** Wing flap: horizontal scale swings between 1 and 1 - {@code flapAmount}, {@code flapFreq} Hz. */
        float flapAmount;
        float flapFreq;
        /** 0 = normal (alpha over), 1 = additive light (glows, neon, glints). */
        float additive;
        /**
         * Secondary motion: the part hangs on a spring and lags behind head movement (ears, hair).
         * 0 = rigid. Natural frequency in Hz (lower = floppier).
         */
        float springHz;
        /** Damping ratio of the spring (0.2 = bouncy, 1 = no overshoot). */
        float springDamping = 0.35f;
        /** Degrees of swing per face unit of lag (pivoted parts: ears). */
        float springSwing;
        /** Fraction of the lag shown as movement (dangling parts that bounce: glasses, hair). */
        float springMove;
        /** Largest swing in degrees. */
        float springMaxDeg = 25f;
        /** Mean seconds between spontaneous twitches (0 = never); each kicks the spring. */
        float twitchEvery;
        /** Reaction to {@link #reactTrigger}: REACT_*. */
        int react;
        int reactTrigger;
        float reactAmp;
        /** Shown only while this trigger's state holds (TRIG_*), popping in with a spring. */
        int showWhile;

        Part(int cell) {
            this.cell = cell;
        }

        Part anchor(int... landmarks) {
            anchor = landmarks;
            return this;
        }

        Part at(float ox, float oy, float depth) {
            this.ox = ox;
            this.oy = oy;
            this.depth = depth;
            return this;
        }

        Part width(float w) {
            width = w;
            return this;
        }

        Part pivot(float x, float y) {
            pivotX = x;
            pivotY = y;
            return this;
        }

        Part rotation(float degrees) {
            rotation = degrees;
            return this;
        }

        Part facing(float radians) {
            facing = radians;
            return this;
        }

        Part squash(float amount) {
            squash = amount;
            return this;
        }

        Part anim(int type, float amp, float freq, float phase) {
            this.anim = type;
            this.amp = amp;
            this.freq = freq;
            this.phase = phase;
            return this;
        }

        Part onMouthOpen() {
            mouthOpen = true;
            return this;
        }

        Part amp2(float a) {
            amp2 = a;
            return this;
        }

        Part period(float seconds) {
            period = seconds;
            return this;
        }

        Part frames(int n) {
            frames = n;
            return this;
        }

        Part flap(float amount, float hz) {
            flapAmount = amount;
            flapFreq = hz;
            return this;
        }

        Part additive() {
            additive = 1f;
            return this;
        }

        /** Hangs the part on a spring: swing in degrees per face unit of lag, and movement share. */
        Part spring(float hz, float damping, float swing, float move) {
            springHz = hz;
            springDamping = damping;
            springSwing = swing;
            springMove = move;
            return this;
        }

        Part twitch(float everySeconds) {
            twitchEvery = everySeconds;
            return this;
        }

        Part react(int trigger, int reaction, float amp) {
            reactTrigger = trigger;
            react = reaction;
            reactAmp = amp;
            return this;
        }

        Part showWhile(int trigger) {
            showWhile = trigger;
            return this;
        }

        /** The same part on the other side of the face: mirrored art, offset, facing and turn. */
        Part mirrored() {
            Part m = new Part(cell);
            m.anchor = mirrorAnchor(anchor);
            m.ox = -ox;
            m.oy = oy;
            m.depth = depth;
            m.width = width;
            m.pivotX = 1f - pivotX;
            m.pivotY = pivotY;
            m.rotation = -rotation;
            m.facing = -facing;
            m.squash = squash;
            m.flipX = !flipX;
            m.anim = anim;
            m.amp = anim == ANIM_SWAY ? -amp : amp;
            m.freq = freq;
            m.phase = phase;
            m.mouthOpen = mouthOpen;
            m.aspect = aspect;
            m.amp2 = amp2;
            m.period = period;
            m.frames = frames;
            m.flapAmount = flapAmount;
            m.flapFreq = flapFreq;
            m.additive = additive;
            m.springHz = springHz;
            m.springDamping = springDamping;
            m.springSwing = springSwing;
            m.springMove = springMove;
            m.springMaxDeg = springMaxDeg;
            m.twitchEvery = twitchEvery;
            m.react = react;
            m.reactTrigger = reactTrigger;
            m.reactAmp = reactAmp;
            m.showWhile = showWhile;
            if (anim == ANIM_ORBIT || anim == ANIM_SPIN) m.amp = -amp;
            return m;
        }
    }

    // ------------------------------------------------------------ particles

    /** Spawn at the anchor (+ offset), inside an ellipse {@code rx x ry} face units. */
    static final int SHAPE_AREA = 0;
    /** Spawn on the ellipse's rim. */
    static final int SHAPE_RING = 1;
    /** Spawn along the head's silhouette above {@link Emitter#oy} (face units above the nose tip). */
    static final int SHAPE_CONTOUR = 2;
    /** Spawn just above the top edge of the whole picture (snow, confetti); one per frame, not per face. */
    static final int SCREEN_TOP = 3;
    /** Spawn where part {@link Emitter#part} currently is (trails). */
    static final int SHAPE_PART = 4;

    /**
     * A particle source. Particles are born in face space (they follow the head while spawning)
     * and then live in screen space, so trails stay behind when the head moves. Sizes, speeds and
     * gravity are in face units (scaled by the face size at birth).
     */
    static final class Emitter {
        /** Cells to pick from at random (one per particle). */
        int[] cells;
        int[] anchor = {FaceRegions.FOREHEAD};
        int shape = SHAPE_AREA;
        float ox;
        float oy;
        float rx;
        float ry;
        int part = -1;
        /** Particles per second while active. */
        float rate;
        /** Continuous emission only while this trigger's state holds (TRIG_NONE = always). */
        int rateWhile;
        /** Particles at once on this trigger's event. */
        int burstOn;
        int burst;
        /** A second trigger event that also bursts. */
        int burstOn2;
        int burst2;
        /** Most live particles of this emitter per face. */
        int max = 30;
        /** Launch direction in degrees (90 = up), spread around it, speed range (face units / s). */
        float dir = 90f;
        float spread = 360f;
        float speedMin;
        float speedMax;
        /** The direction is in the picture (true) or turns with the head (false). */
        boolean screenDir;
        /** Face units / s^2 toward the bottom of the picture (negative rises). */
        float gravity;
        /** Velocity damping per second. */
        float drag;
        float lifeMin = 1f;
        float lifeMax = 1f;
        float sizeMin = 0.1f;
        float sizeMax = 0.1f;
        /** Size multiplier at birth (grows to 1 over {@link #grow} of the life) and at death. */
        float sizeStart = 1f;
        float sizeEnd = 1f;
        float grow = 0.15f;
        /** Fade-in and fade-out as fractions of the life. */
        float fadeIn = 0.1f;
        float fadeOut = 0.3f;
        /** Spin range, degrees / s (random sign); random start angle range in degrees. */
        float spinMin;
        float spinMax;
        float angleVar;
        /** Sideways drift: amplitude (face units) and frequency (Hz). */
        float wobble;
        float wobbleHz = 1f;
        /** 3D-ish flip: horizontal scale swings through 0 at this rate (petals, confetti). */
        float flutterHz;
        /** Tint colours (0xAARRGGBB, multiplied with the art), picked at random; null = white. */
        int[] colors;
        /** Random brightness drop 0..x per particle. */
        float shade;
        /** Tint at the end of the life (blended from the birth tint); 0 = keep the birth tint. */
        int colorEnd;
        float additive;
        /** Drawn after (true) or before the parts. */
        boolean front = true;
        /** The particle swells and bursts at the end of its life (a bubble pop). */
        boolean pop;
        /** On death, emit {@code deathCount} particles of emitter {@code deathEmitter} there. */
        int deathEmitter = -1;
        int deathCount;
        /** Seconds simulated before the first frame of a still picture (0 = rate-based default). */
        float prewarm = -1f;

        Emitter cells(int... c) {
            cells = c;
            return this;
        }

        Emitter anchor(int... landmarks) {
            anchor = landmarks;
            return this;
        }

        Emitter area(float ox, float oy, float rx, float ry) {
            shape = SHAPE_AREA;
            this.ox = ox;
            this.oy = oy;
            this.rx = rx;
            this.ry = ry;
            return this;
        }

        Emitter ring(float ox, float oy, float rx, float ry) {
            area(ox, oy, rx, ry);
            shape = SHAPE_RING;
            return this;
        }

        /** Along the head outline above {@code minUp} face units over the nose tip, pushed out by {@code out}. */
        Emitter contour(float minUp, float out) {
            shape = SHAPE_CONTOUR;
            oy = minUp;
            rx = out;
            return this;
        }

        Emitter screenTop() {
            shape = SCREEN_TOP;
            screenDir = true;
            return this;
        }

        Emitter fromPart(int partIndex, float jitter) {
            shape = SHAPE_PART;
            part = partIndex;
            rx = ry = jitter;
            return this;
        }

        Emitter rate(float perSecond, int max) {
            rate = perSecond;
            this.max = max;
            return this;
        }

        Emitter rateWhile(int trigger) {
            rateWhile = trigger;
            return this;
        }

        /** Particles at once on a trigger event; call twice for two triggers. */
        Emitter burst(int trigger, int count) {
            if (burstOn == 0) {
                burstOn = trigger;
                burst = count;
            } else {
                burstOn2 = trigger;
                burst2 = count;
            }
            return this;
        }

        Emitter velocity(float dirDeg, float spreadDeg, float min, float max) {
            dir = dirDeg;
            spread = spreadDeg;
            speedMin = min;
            speedMax = max;
            return this;
        }

        Emitter screenDir() {
            screenDir = true;
            return this;
        }

        Emitter physics(float gravity, float drag) {
            this.gravity = gravity;
            this.drag = drag;
            return this;
        }

        Emitter life(float min, float max) {
            lifeMin = min;
            lifeMax = max;
            return this;
        }

        Emitter size(float min, float max) {
            sizeMin = min;
            sizeMax = max;
            return this;
        }

        Emitter sizeOverLife(float start, float grow, float end) {
            sizeStart = start;
            this.grow = grow;
            sizeEnd = end;
            return this;
        }

        Emitter fade(float in, float out) {
            fadeIn = in;
            fadeOut = out;
            return this;
        }

        Emitter spin(float min, float max, float angleVar) {
            spinMin = min;
            spinMax = max;
            this.angleVar = angleVar;
            return this;
        }

        Emitter wobble(float amp, float hz) {
            wobble = amp;
            wobbleHz = hz;
            return this;
        }

        Emitter flutter(float hz) {
            flutterHz = hz;
            return this;
        }

        Emitter colors(int... argb) {
            colors = argb;
            return this;
        }

        Emitter colorEnd(int argb) {
            colorEnd = argb;
            return this;
        }

        Emitter shade(float s) {
            shade = s;
            return this;
        }

        Emitter additive() {
            additive = 1f;
            return this;
        }

        Emitter back() {
            front = false;
            return this;
        }

        Emitter pop() {
            pop = true;
            return this;
        }

        Emitter onDeath(int emitter, int count) {
            deathEmitter = emitter;
            deathCount = count;
            return this;
        }

        Emitter prewarm(float seconds) {
            prewarm = seconds;
            return this;
        }
    }

    final List<Cell> cells = new ArrayList<>();
    final List<Part> parts = new ArrayList<>();
    /** Face paint in canonical UV space (see {@link FaceMesh}), or null. */
    Painter paint;
    /**
     * Optional shimmer mask for the face paint, same UV space: where it is opaque the paint
     * sparkles with additive light. Its colour (red, 0..1) is the sparkle's phase, so random reds
     * twinkle flake by flake and a red gradient makes a sheen that sweeps across.
     */
    Painter paintFx;
    /** Shimmer speed (radians / s of the phase) and strength (0..1+). */
    float fxSpeed = 3f;
    float fxGain = 0.8f;
    /** Particle sources, in this order. */
    final List<Emitter> emitters = new ArrayList<>();
    /** Frame grid: columns x rows of the whole picture; 0 = none. */
    int gridCols;
    int gridRows;
    /** Grid tiles alternate mirrored (a "mirror split"). */
    boolean gridMirror;

    int cell(int w, int h, Painter painter) {
        cells.add(new Cell(w, h, painter));
        return cells.size() - 1;
    }

    /** {@code n} consecutive flip-book cells; returns the first. */
    int frames(int n, int w, int h, FramePainter painter) {
        int first = cells.size();
        for (int i = 0; i < n; i++) {
            final int k = i;
            Cell c = new Cell(w, h, (b, cw, ch) -> painter.paint(b, cw, ch, k, n));
            c.sparse = true;
            cells.add(c);
        }
        return first;
    }

    /** Paints frame {@code k} of {@code n}. */
    interface FramePainter {
        void paint(StickerBrush b, float w, float h, int k, int n);
    }

    Part part(int cell) {
        Part p = new Part(cell);
        Cell c = cells.get(cell);
        p.aspect = c.h / (float) c.w;
        parts.add(p);
        return p;
    }

    /** Adds the mirrored twin of {@code p} (left/right pairs). */
    Part mirror(Part p) {
        Part m = p.mirrored();
        parts.add(m);
        return m;
    }

    Emitter emitter() {
        Emitter e = new Emitter();
        emitters.add(e);
        return e;
    }

    /** Index of the next part to be added (for {@link Emitter#fromPart}). */
    int nextPart() {
        return parts.size();
    }

    /** Uses face triggers (needs the per-face motion state). */
    boolean isAnimatedByFace() {
        for (Part p : parts) {
            if (p.springHz > 0f || p.react != 0 || p.showWhile != 0) return true;
        }
        for (Emitter e : emitters) if (e.rateWhile != 0 || e.burstOn != 0 || e.burstOn2 != 0) return true;
        return false;
    }

    boolean isGrid() {
        return gridCols > 0 && gridRows > 0;
    }

    /** Right/left landmark pairs swapped, so a mirrored part anchors on the other side. */
    static int[] mirrorAnchor(int[] a) {
        int[] out = new int[a.length];
        for (int i = 0; i < a.length; i++) out[i] = mirrorLandmark(a[i]);
        return out;
    }

    private static final int[][] PAIRS = {
            {33, 263}, {133, 362}, {234, 454}, {50, 280}, {117, 346}, {205, 425}, {98, 327},
            {61, 291}, {105, 334}, {69, 299}, {108, 337}, {127, 356}, {162, 389}, {21, 251},
            {54, 284}, {103, 332}, {67, 297}, {109, 338}, {93, 323}, {132, 361}, {159, 386},
            {145, 374}, {468, 473}, {101, 330}, {36, 266}, {129, 358}, {64, 294}, {116, 345},
            {123, 352}, {147, 376}, {187, 411}, {192, 416}};

    static int mirrorLandmark(int i) {
        for (int[] p : PAIRS) {
            if (p[0] == i) return p[1];
            if (p[1] == i) return p[0];
        }
        return i;
    }
}
