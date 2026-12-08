package com.facebeauty;

/**
 * The particle simulation of the AR stickers: pure Java (no GL, unit-tested), a fixed-size pool
 * allocated once (nothing is allocated per frame), deterministic for a given seed and frame-rate
 * independent (time steps from timestamps, clamped and sub-stepped).
 *
 * <p>Space: input pixels with y up (the space of {@link StickerMath}). Particles are spawned by
 * {@link StickerScene} at face positions and then move on their own in this space, so trails stay
 * behind a moving head. Lengths that come from the face (size, speed, gravity, wobble) are stored
 * in pixels per face unit at birth ({@link #unit}).
 */
final class StickerParticles {

    /** Live particles per face the stickers are designed for. */
    static final int PER_FACE = 150;
    /** Longest step simulated at once; longer frames are split. */
    static final float MAX_STEP = 1f / 30f;
    /** Longest frame time honoured (a stall or a pause does not fling particles away). */
    static final float MAX_DT = 0.1f;

    final int capacity;
    int count;

    // Structure of arrays, packed: live particles are 0 .. count-1, in birth order.
    final float[] x;
    final float[] y;
    final float[] vx;
    final float[] vy;
    final float[] age;
    final float[] life;
    final float[] size;
    final float[] angle;
    final float[] spin;
    /** Pixels per face unit at birth. */
    final float[] unit;
    /** Random 0..1 per particle (wobble / flutter phase). */
    final float[] seed;
    final int[] color;
    final int[] cell;
    final int[] emitter;
    final int[] face;

    /** Live particles per emitter and face slot: {@code live[e * faces + f]}. */
    private int[] live = new int[0];
    private int faces = 1;
    private StickerSpec.Emitter[] emitters = new StickerSpec.Emitter[0];
    private float[] damp = new float[0];
    private long rng;
    private final long seed0;

    StickerParticles(int capacity, long seed) {
        this.capacity = capacity;
        x = new float[capacity];
        y = new float[capacity];
        vx = new float[capacity];
        vy = new float[capacity];
        age = new float[capacity];
        life = new float[capacity];
        size = new float[capacity];
        angle = new float[capacity];
        spin = new float[capacity];
        unit = new float[capacity];
        this.seed = new float[capacity];
        color = new int[capacity];
        cell = new int[capacity];
        emitter = new int[capacity];
        face = new int[capacity];
        seed0 = seed;
        rng = seed;
    }

    /** Clears everything and binds to {@code spec}'s emitters for up to {@code faceSlots} faces. */
    void reset(StickerSpec spec, int faceSlots) {
        count = 0;
        rng = seed0;
        faces = Math.max(1, faceSlots);
        int n = spec != null ? spec.emitters.size() : 0;
        if (emitters.length != n) {
            emitters = new StickerSpec.Emitter[n];
            damp = new float[n];
        }
        for (int i = 0; i < n; i++) emitters[i] = spec.emitters.get(i);
        if (live.length != n * faces) live = new int[n * faces];
        else java.util.Arrays.fill(live, 0);
    }

    int liveOf(int emitterIndex, int faceSlot) {
        return live[emitterIndex * faces + faceSlot];
    }

    /** Uniform 0..1 (deterministic). */
    float random() {
        rng = rng * 6364136223846793005L + 1442695040888963407L;
        return ((rng >>> 40) & 0xFFFFFF) / (float) 0x1000000;
    }

    float random(float lo, float hi) {
        return lo + (hi - lo) * random();
    }

    /**
     * Spawns one particle of emitter {@code e} for face slot {@code f} at (px, py) with velocity
     * (dvx, dvy) in pixels / s.
     *
     * @return false if the emitter's per-face cap or the pool is full
     */
    boolean spawn(int e, int f, float px, float py, float dvx, float dvy, float unitPx) {
        StickerSpec.Emitter em = emitters[e];
        int k = e * faces + Math.min(f, faces - 1);
        if (count >= capacity || live[k] >= em.max) return false;
        int i = count++;
        live[k]++;
        x[i] = px;
        y[i] = py;
        vx[i] = dvx;
        vy[i] = dvy;
        age[i] = 0f;
        life[i] = Math.max(0.05f, random(em.lifeMin, em.lifeMax));
        size[i] = random(em.sizeMin, em.sizeMax) * unitPx;
        float sp = random(em.spinMin, em.spinMax);
        spin[i] = random() < 0.5f ? -sp : sp;
        angle[i] = (random() - 0.5f) * em.angleVar;
        unit[i] = unitPx;
        seed[i] = random();
        int c = em.colors != null && em.colors.length > 0
                ? em.colors[Math.min(em.colors.length - 1, (int) (random() * em.colors.length))] : 0xFFFFFFFF;
        if (em.shade > 0f) c = StickerArt.darken(c, 1f - em.shade * random());
        color[i] = c;
        cell[i] = em.cells[Math.min(em.cells.length - 1, (int) (random() * em.cells.length))];
        emitter[i] = e;
        face[i] = Math.min(f, faces - 1);
        return true;
    }

    /** Spawns with a launch direction (degrees, 90 = up in the given axes) and speed range in face units. */
    boolean spawnDirected(int e, int f, float px, float py, float unitPx, float axX, float axY, float upX, float upY) {
        StickerSpec.Emitter em = emitters[e];
        double a = Math.toRadians(em.dir + (random() - 0.5f) * em.spread);
        float speed = random(em.speedMin, em.speedMax) * unitPx;
        float lx = (float) Math.cos(a) * speed, ly = (float) Math.sin(a) * speed;
        return spawn(e, f, px, py, axX * lx + upX * ly, axY * lx + upY * ly, unitPx);
    }

    /**
     * Advances all particles by {@code dt} seconds (clamped to {@link #MAX_DT}, sub-stepped by
     * {@link #MAX_STEP}). Dead particles are removed (keeping birth order) and may burst into
     * particles of another emitter.
     */
    void step(float dt) {
        if (!(dt > 0f)) return;
        dt = Math.min(dt, MAX_DT);
        int steps = (int) Math.ceil(dt / MAX_STEP);
        float h = dt / steps;
        for (int e = 0; e < emitters.length; e++) damp[e] = (float) Math.exp(-emitters[e].drag * h);
        for (int s = 0; s < steps; s++) {
            int n = count;
            for (int i = 0; i < n; i++) {
                StickerSpec.Emitter em = emitters[emitter[i]];
                float d = damp[emitter[i]];
                vx[i] *= d;
                vy[i] = vy[i] * d - em.gravity * unit[i] * h;
                x[i] += vx[i] * h;
                y[i] += vy[i] * h;
                angle[i] += spin[i] * h;
                age[i] += h;
            }
            compact();
        }
    }

    private void compact() {
        int n = count, w = 0;
        for (int i = 0; i < n; i++) {
            if (age[i] < life[i]) {
                if (w != i) move(i, w);
                w++;
                continue;
            }
            int e = emitter[i];
            live[e * faces + face[i]]--;
            StickerSpec.Emitter em = emitters[e];
            if (em.deathEmitter >= 0 && em.deathEmitter < emitters.length) {
                // Burst at the end of the pool; they are visited by the next step.
                float px = x[i], py = y[i], u = unit[i];
                int f = face[i];
                // Free this slot first, so the burst can reuse the room.
                for (int k = 0; k < em.deathCount; k++) {
                    if (count >= capacity) break;
                    spawnDirected(em.deathEmitter, f, px, py, u, 1f, 0f, 0f, 1f);
                }
            }
        }
        // Particles born during the loop (death bursts) sit after n: slide them down.
        for (int i = n; i < count; i++) move(i, w++);
        count = w;
    }

    private void move(int from, int to) {
        x[to] = x[from];
        y[to] = y[from];
        vx[to] = vx[from];
        vy[to] = vy[from];
        age[to] = age[from];
        life[to] = life[from];
        size[to] = size[from];
        angle[to] = angle[from];
        spin[to] = spin[from];
        unit[to] = unit[from];
        seed[to] = seed[from];
        color[to] = color[from];
        cell[to] = cell[from];
        emitter[to] = emitter[from];
        face[to] = face[from];
    }

    /** Size multiplier over life: grows from sizeStart, holds, eases to sizeEnd; pops at the end. */
    static float sizeAt(StickerSpec.Emitter em, float t) {
        float s;
        if (t < em.grow && em.grow > 0f) {
            float k = t / em.grow;
            k = 1f - (1f - k) * (1f - k);
            s = em.sizeStart + (1f - em.sizeStart) * k;
        } else {
            float k = em.grow < 1f ? (t - em.grow) / (1f - em.grow) : 1f;
            s = 1f + (em.sizeEnd - 1f) * k;
        }
        if (em.pop && t > 0.86f) s *= 1f + 3.5f * (t - 0.86f);
        return s;
    }

    /** Opacity over life (0..1). */
    static float alphaAt(StickerSpec.Emitter em, float t) {
        float a = 1f;
        if (em.fadeIn > 0f && t < em.fadeIn) a = t / em.fadeIn;
        if (em.fadeOut > 0f && t > 1f - em.fadeOut) a = Math.min(a, (1f - t) / em.fadeOut);
        if (em.pop && t > 0.86f) a = Math.min(a, (1f - t) / 0.14f);
        a = Math.max(0f, Math.min(1f, a));
        return a * a * (3f - 2f * a);
    }
}
