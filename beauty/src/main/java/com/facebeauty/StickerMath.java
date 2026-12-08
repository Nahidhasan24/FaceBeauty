package com.facebeauty;

/**
 * Pure placement math for AR stickers (unit-tested, no GL): head pose from 2D landmarks, where
 * each sticker part goes, the inverse of the reshape warp (so stickers stay on a slimmed face) and
 * the grid tiles.
 *
 * <p>Space: input pixels with y up, the same space {@link BeautyRenderer}'s warp ops use
 * ({@code x = lm.x * w}, {@code y = (1 - lm.y) * h}).
 */
final class StickerMath {

    static final int NOSE_TIP = 1;
    static final int UPPER_LIP = 13;
    static final int LOWER_LIP = 14;

    /**
     * yaw = atan(K * r), r = nose-tip offset from the cheek midpoint / half the cheek spread. On a
     * head modelled as a cylinder whose nose tip sits ~1.4x farther from the axis than the face
     * edge, r = 1.4 tan(yaw).
     */
    static final float YAW_K = 0.7f;
    static final float MAX_YAW = 1.2f;
    /** Frontal (eye line to upper lip) / (outer eye corners) is about 0.8: a floor for the scale. */
    static final float VERTICAL_SCALE = 1.2f;

    private StickerMath() {
    }

    /** Head pose of one face. */
    static final class Pose {
        /** Pixels per face unit: the frontal outer-eye-corner distance (yaw-corrected). */
        float scale;
        /** Face x axis (toward the image right when upright), unit length. */
        float exX;
        float exY;
        /** Face up axis, unit length. */
        float eyX;
        float eyY;
        /** Radians; + = nose turned toward +x. */
        float yaw;
        /** Lip gap in face units (about 0 closed, 0.3+ wide open). */
        float mouthOpen;
        /**
         * The input is a mirror image (the subject's right eye is on the image right). Sticker
         * layouts are authored for an unmirrored picture, so they are mirrored too.
         */
        boolean mirrored;
    }

    static float px(float[] lm, int i, int w) {
        return lm[2 * i] * w;
    }

    static float py(float[] lm, int i, int h) {
        return (1f - lm[2 * i + 1]) * h;
    }

    /** @return false if the landmarks are unusable (too few or degenerate) */
    static boolean pose(float[] lm, int w, int h, Pose out) {
        if (lm == null || lm.length < FaceRegions.MIN_LANDMARKS * 2) return false;
        float rx = px(lm, FaceRegions.RIGHT_EYE_OUTER, w), ry = py(lm, FaceRegions.RIGHT_EYE_OUTER, h);
        float lx = px(lm, FaceRegions.LEFT_EYE_OUTER, w), ly = py(lm, FaceRegions.LEFT_EYE_OUTER, h);
        float ex = lx - rx, ey = ly - ry;
        float eyeD = (float) Math.hypot(ex, ey);
        if (eyeD < 2f) return false;
        ex /= eyeD;
        ey /= eyeD;
        float ux = -ey, uy = ex;
        // A mirrored input puts the subject's left eye on the image left: keep "up" toward the forehead.
        float fx = px(lm, FaceRegions.FOREHEAD, w) - px(lm, FaceRegions.CHIN, w);
        float fy = py(lm, FaceRegions.FOREHEAD, h) - py(lm, FaceRegions.CHIN, h);
        out.mirrored = fx * ux + fy * uy < 0f;
        if (out.mirrored) {
            ex = -ex;
            ey = -ey;
            ux = -ey;
            uy = ex;
        }
        out.exX = ex;
        out.exY = ey;
        out.eyX = ux;
        out.eyY = uy;

        // Yaw from where the nose tip sits between the two face edges.
        float ax = px(lm, FaceRegions.RIGHT_CHEEK, w), ay = py(lm, FaceRegions.RIGHT_CHEEK, h);
        float bx = px(lm, FaceRegions.LEFT_CHEEK, w), by = py(lm, FaceRegions.LEFT_CHEEK, h);
        float half = Math.abs((bx - ax) * ex + (by - ay) * ey) * 0.5f;
        float nx = px(lm, NOSE_TIP, w) - (ax + bx) * 0.5f;
        float ny = py(lm, NOSE_TIP, h) - (ay + by) * 0.5f;
        float r = half > 1e-3f ? (nx * ex + ny * ey) / half : 0f;
        out.yaw = clamp((float) Math.atan(YAW_K * r), -MAX_YAW, MAX_YAW);

        // Scale: eye distance undone for yaw, floored by a vertical measure (robust to yaw).
        float sh = eyeD / Math.max(0.45f, (float) Math.cos(out.yaw));
        float mx = (rx + lx) * 0.5f, my = (ry + ly) * 0.5f;
        float vy = Math.abs((px(lm, UPPER_LIP, w) - mx) * ux + (py(lm, UPPER_LIP, h) - my) * uy);
        out.scale = Math.max(sh, VERTICAL_SCALE * vy);
        out.mouthOpen = (float) Math.hypot(px(lm, UPPER_LIP, w) - px(lm, LOWER_LIP, w),
                py(lm, UPPER_LIP, h) - py(lm, LOWER_LIP, h)) / out.scale;
        return true;
    }

    /** Average pixel position of {@code idx} into {@code out[0..1]}. */
    static void anchor(float[] lm, int[] idx, int w, int h, float[] out) {
        float x = 0f, y = 0f;
        for (int i : idx) {
            x += px(lm, i, w);
            y += py(lm, i, h);
        }
        out[0] = x / idx.length;
        out[1] = y / idx.length;
    }

    /**
     * State-driven extras for one part this frame (springs, trigger reactions), from
     * {@link StickerScene}. Neutral by default.
     */
    static final class Dyn {
        /** Extra counter-clockwise degrees as seen on screen. */
        float rot;
        /** Extra offset along the picture's axes, face units. */
        float dx;
        float dy;
        /** Size multipliers along the part's own axes. */
        float sx = 1f;
        float sy = 1f;
        float alpha = 1f;
        /** Light multiplier (additive parts may exceed 1). */
        float bright = 1f;

        void clear() {
            rot = dx = dy = 0f;
            sx = sy = alpha = bright = 1f;
        }
    }

    /**
     * Places one part. Writes its four corners (pixels, y up) into {@code corners} as x, y pairs in
     * the order top-left, top-right, bottom-left, bottom-right of the cell as painted.
     *
     * @param ax, ay anchor in pixels (already un-warped if the picture is reshaped)
     * @return opacity 0..1 (0 = skip: turned away, or waiting for an open mouth)
     */
    static float place(Pose pose, float ax, float ay, StickerSpec.Part part, float timeS, float[] corners) {
        return place(pose, ax, ay, part, timeS, null, corners);
    }

    /** {@link #place} with this frame's springs and reactions ({@code dyn} may be null). */
    static float place(Pose pose, float ax, float ay, StickerSpec.Part part, float timeS, Dyn dyn, float[] corners) {
        // Layouts are authored for an unmirrored picture (subject's right on the image left).
        float sgn = pose.mirrored ? -1f : 1f;
        float facing = sgn * part.facing;
        float facingCos = (float) Math.cos(pose.yaw + facing);
        float vis = smoothstep(0.05f, 0.35f, facingCos);
        if (part.mouthOpen) vis *= smoothstep(0.10f, 0.22f, pose.mouthOpen);
        if (vis <= 0f) return 0f;
        float kx = 1f + (Math.max(0f, facingCos) / (float) Math.cos(facing) - 1f) * part.squash;

        double cyc = 2.0 * Math.PI * (timeS * part.freq + part.phase);
        float s = part.anim == StickerSpec.ANIM_NONE ? 0f : (float) Math.sin(cyc);
        float ox = part.ox;
        float oy = part.oy;
        float depth = part.depth;
        float rot = part.rotation;
        float size = 1f;
        float alpha = vis;
        switch (part.anim) {
            case StickerSpec.ANIM_BOB:
                oy += part.amp * s;
                break;
            case StickerSpec.ANIM_SWAY:
                rot += part.amp * s;
                break;
            case StickerSpec.ANIM_TWINKLE:
                size += part.amp * s;
                alpha *= 0.7f + 0.3f * s;
                break;
            case StickerSpec.ANIM_PULSE:
                size += part.amp * s;
                break;
            case StickerSpec.ANIM_ORBIT: {
                // amp < 0 turns the other way (mirrored twins).
                float c = (float) Math.cos(cyc);
                float sn = part.amp < 0f ? -s : s;
                float r = Math.abs(part.amp);
                ox += r * c;
                depth += r * sn;
                oy -= part.amp2 * sn; // the orbit tilts: high behind the head, low in front
                size *= 1f + 0.22f * sn;
                alpha *= 0.3f + 0.7f * smoothstep(-0.75f, 0.1f, sn);
                // Bank into the direction of travel.
                rot += (part.amp < 0f ? 1f : -1f) * 28f * c * sgn;
                break;
            }
            case StickerSpec.ANIM_GLOW:
                alpha *= 1f - part.amp * (0.5f + 0.5f * s);
                break;
            case StickerSpec.ANIM_SPIN:
                rot += (float) ((part.amp * timeS) % 360.0);
                break;
            case StickerSpec.ANIM_WIGGLE: {
                float per = part.period > 0f ? part.period : 2f;
                float u = (float) (((timeS + part.phase * per) % per + per) % per);
                if (u < 0.5f) size += part.amp * (float) Math.sin(2.0 * Math.PI * 9.0 * u) * (1f - u / 0.5f);
                break;
            }
            case StickerSpec.ANIM_FLASH: {
                float per = part.period > 0f ? part.period : 3f;
                float d = part.amp > 0f ? part.amp : 0.5f;
                float u = (float) (((timeS + part.phase * per) % per + per) % per);
                if (u >= d) return 0f;
                float env = (float) Math.sin(Math.PI * u / d);
                size *= env;
                alpha *= Math.min(1f, env * 1.6f);
                rot += 60f * u / d;
                break;
            }
            default:
                break;
        }
        if (part.flapAmount > 0f) {
            float f = Math.abs((float) Math.sin(Math.PI * (timeS * part.flapFreq + part.phase)));
            kx *= 1f - part.flapAmount * (float) Math.pow(f, 0.7);
        }
        float sx = 1f, sy = 1f;
        if (dyn != null) {
            rot += sgn * dyn.rot;
            sx = dyn.sx;
            sy = dyn.sy;
            alpha *= dyn.alpha;
        }

        float S = pose.scale;
        float lateral = sgn * ox * (float) Math.cos(pose.yaw) + depth * (float) Math.sin(pose.yaw);
        float cx = ax + (pose.exX * lateral + pose.eyX * oy) * S;
        float cy = ay + (pose.exY * lateral + pose.eyY * oy) * S;
        if (dyn != null) {
            cx += dyn.dx * S;
            cy += dyn.dy * S;
        }

        float wpx = part.width * S * size * sx;
        float hpx = part.width * S * size * part.aspect * sy;
        double rad = Math.toRadians(sgn * rot);
        float cr = (float) Math.cos(rad), sr = (float) Math.sin(rad);
        for (int k = 0; k < 4; k++) {
            float u = (k & 1), v = (k >> 1);
            float lx = sgn * (u - part.pivotX) * wpx;
            float ly = (part.pivotY - v) * hpx;
            float qx = (lx * cr - ly * sr) * kx;
            float qy = lx * sr + ly * cr;
            corners[2 * k] = cx + pose.exX * qx + pose.eyX * qy;
            corners[2 * k + 1] = cy + pose.exY * qx + pose.eyY * qy;
        }
        return Math.max(0f, Math.min(1f, alpha));
    }

    /**
     * Flip-book frame of {@code part} at {@code timeS}: 0 for parts without frames, -1 while a
     * periodic flip-book waits between plays.
     */
    static int frame(StickerSpec.Part part, float timeS) {
        if (part.anim != StickerSpec.ANIM_FLIPBOOK || part.frames <= 1) return 0;
        float fps = Math.max(1f, part.freq);
        if (part.period <= 0f) {
            return (int) (((long) Math.floor(timeS * fps + part.phase * part.frames)) % part.frames + part.frames) % part.frames;
        }
        float u = (float) (((timeS + part.phase * part.period) % part.period + part.period) % part.period);
        int f = (int) (u * fps);
        return f < part.frames ? f : -1;
    }

    // ------------------------------------------------------------ reshape warp

    /**
     * The composite pass's warp (Shaders.COMPOSITE_VS): output position q shows the input at
     * warp(q), ops applied in order. Used by tests; the renderer needs the inverse.
     */
    static void warp(float x, float y, float[] opA, float[] opB, int count, float[] out) {
        for (int i = 0; i < count; i++) {
            float dx = x - opA[4 * i], dy = y - opA[4 * i + 1];
            float t = Math.max(0f, 1f - (dx * dx + dy * dy) * opA[4 * i + 2]);
            float t2 = t * t;
            x -= t2 * (opA[4 * i + 3] * dx + opB[4 * i]);
            y -= t2 * (opA[4 * i + 3] * dy + opB[4 * i + 1]);
        }
        out[0] = x;
        out[1] = y;
    }

    /**
     * Where input point (x, y) appears in the output: the inverse of {@link #warp}, one op at a time
     * in reverse order, each by fixed-point iteration (the ops are capped so they never fold, which
     * makes the iteration converge). Same algorithm as the face-paint vertex shader.
     */
    static void unwarp(float x, float y, float[] opA, float[] opB, int count, int iterations, float[] out) {
        for (int i = count - 1; i >= 0; i--) {
            float cx = opA[4 * i], cy = opA[4 * i + 1], inv = opA[4 * i + 2], sc = opA[4 * i + 3];
            float mx = opB[4 * i], my = opB[4 * i + 1];
            float qx = x, qy = y;
            for (int k = 0; k < iterations; k++) {
                float dx = qx - cx, dy = qy - cy;
                float t = Math.max(0f, 1f - (dx * dx + dy * dy) * inv);
                float t2 = t * t;
                qx = x + t2 * (sc * dx + mx);
                qy = y + t2 * (sc * dy + my);
            }
            x = qx;
            y = qy;
        }
        out[0] = x;
        out[1] = y;
    }

    // ------------------------------------------------------------ grid

    /**
     * Viewport rectangles (x, y, w, h in buffer pixels) of a {@code cols x rows} grid as seen
     * upright, for a target that a consumer rotates by {@code rotation} to show it upright.
     * Rounded edges so tiles meet without gaps.
     *
     * @return number of tiles written into {@code rects} (4 ints each)
     */
    static int gridRects(int cols, int rows, int outW, int outH, int rotation, int[] rects) {
        int rot = ((rotation % 360) + 360) % 360;
        boolean swap = rot == 90 || rot == 270;
        int bc = swap ? rows : cols, br = swap ? cols : rows;
        int n = 0;
        for (int j = 0; j < br; j++) {
            for (int i = 0; i < bc; i++) {
                int x0 = Math.round(i * outW / (float) bc), x1 = Math.round((i + 1) * outW / (float) bc);
                int y0 = Math.round(j * outH / (float) br), y1 = Math.round((j + 1) * outH / (float) br);
                rects[4 * n] = x0;
                rects[4 * n + 1] = y0;
                rects[4 * n + 2] = x1 - x0;
                rects[4 * n + 3] = y1 - y0;
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------ atlas

    /**
     * Shelf-packs boxes (tallest first) into rows {@code maxW} wide with {@code pad} pixels around
     * each box. Writes each box's top-left into {@code xy} and returns the height used.
     */
    static int pack(int[] w, int[] h, int maxW, int pad, int[] xy) {
        Integer[] order = new Integer[w.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> h[b] - h[a]);
        int x = 0, y = 0, rowH = 0;
        for (int i : order) {
            int bw = w[i] + 2 * pad, bh = h[i] + 2 * pad;
            if (x > 0 && x + bw > maxW) {
                x = 0;
                y += rowH;
                rowH = 0;
            }
            xy[2 * i] = x + pad;
            xy[2 * i + 1] = y + pad;
            x += bw;
            rowH = Math.max(rowH, bh);
        }
        return y + rowH;
    }

    static int nextPow2(int v) {
        int p = 1;
        while (p < v) p <<= 1;
        return p;
    }

    // ------------------------------------------------------------ helpers

    static float smoothstep(float e0, float e1, float x) {
        float t = clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
