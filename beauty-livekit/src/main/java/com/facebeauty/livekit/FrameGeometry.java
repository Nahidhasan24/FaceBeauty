package com.facebeauty.livekit;

/**
 * Output geometry rules of {@link BeautyVideoProcessor} (pure Java, unit-tested).
 *
 * <p>Contract when orientation is preserved (the default): a processed frame has exactly the
 * buffer size and rotation of the camera frame it came from, the same as a pass-through frame.
 * Encoders therefore see one stable geometry whether an effect is on, off or being compared,
 * and the sensor-oriented sizes the publisher configured simulcast layers for are kept.
 */
final class FrameGeometry {

    private FrameGeometry() {
    }

    /** Normalizes to 0, 90, 180 or 270; anything else (not a multiple of 90) becomes 0. */
    static int normalizeRotation(int rotation) {
        int r = ((rotation % 360) + 360) % 360;
        return r % 90 == 0 ? r : 0;
    }

    /** True if a frame with this rotation is shown with width and height swapped. */
    static boolean swapsAxes(int rotation) {
        int r = normalizeRotation(rotation);
        return r == 90 || r == 270;
    }

    /**
     * Output buffer width, height and rotation for one input frame.
     *
     * @param bufferWidth  input buffer width (sensor orientation, {@code Buffer#getWidth()})
     * @param bufferHeight input buffer height
     * @param rotation     input {@code VideoFrame#getRotation()}
     * @param preserve     true: keep the input geometry; false: legacy pre-rotated upright output
     * @param dst          receives {width, height, rotation}
     */
    static void output(int bufferWidth, int bufferHeight, int rotation, boolean preserve, int[] dst) {
        int r = normalizeRotation(rotation);
        if (preserve) {
            dst[0] = bufferWidth;
            dst[1] = bufferHeight;
            dst[2] = r;
        } else {
            boolean swap = swapsAxes(r);
            dst[0] = swap ? bufferHeight : bufferWidth;
            dst[1] = swap ? bufferWidth : bufferHeight;
            dst[2] = 0;
        }
    }

    /**
     * Remembers which rotation each rendered frame was drawn with, keyed by its timestamp, so the
     * frame the output SurfaceTexture delivers later (on another thread, possibly after newer
     * frames were drawn, and with frames dropped in between) is tagged with the right rotation.
     * Thread-safe; fixed size, no allocation after construction.
     */
    static final class RotationLog {
        private final long[] ts;
        private final int[] rot;
        private int head;
        private int size;
        private int latest;

        RotationLog(int capacity) {
            ts = new long[capacity];
            rot = new int[capacity];
        }

        synchronized void record(long timestampNs, int rotation) {
            head = (head + 1) % ts.length;
            ts[head] = timestampNs;
            rot[head] = rotation;
            if (size < ts.length) size++;
            latest = rotation;
        }

        /** Rotation recorded for {@code timestampNs}, else the most recently recorded one. */
        synchronized int lookup(long timestampNs) {
            for (int i = 0, idx = head; i < size; i++, idx = (idx - 1 + ts.length) % ts.length) {
                if (ts[idx] == timestampNs) return rot[idx];
            }
            return latest;
        }

        synchronized void clear() {
            size = 0;
            latest = 0;
        }
    }
}
