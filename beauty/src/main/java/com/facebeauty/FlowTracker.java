package com.facebeauty;

/**
 * Carries landmarks from the newest detection forward to every newer camera frame with optical
 * flow, so the live preview can be drawn about one frame behind the camera instead of waiting
 * for the (slower) landmark model.
 *
 * <p>Per camera frame ({@link #onFrame}, a small luma image): a few dozen face points ({@link
 * #POINTS}: lips, lids, brows, nose, outline, cheeks) are tracked from the previous frame with
 * {@link PyramidalLk}; a forward-backward check rejects bad tracks, and so does a robust fit of
 * the head motion: a track that moves unlike the head ({@link #OUTLIER}, e.g. on a hand passing
 * over the face) is an outlier. The motion of rejected tracks is taken from the face around
 * them. Each point's motion is accumulated per frame.
 *
 * <p>Per detection ({@link #onDetection}, for an older frame k): the tracked points are re-seeded
 * on the detected landmarks moved by the motion accumulated since k, so tracking never drifts
 * for longer than one detection interval. The landmarks for a frame m are then that detection
 * moved by the flow from k to m ({@link FlowField}: all 478 points from the tracked ones). Shown
 * landmarks follow them through a complementary filter: last frame's landmarks moved by this
 * frame's flow, pulled {@link #GAIN} of the way toward the detection-anchored estimate. Flow
 * gives the motion without lag; detections remove drift. A new detection therefore never makes
 * the landmarks jump while the correction is small: it is spread over a few frames, while
 * motion is followed at once. A large correction is made at once ({@link #SNAP_LO}).
 *
 * <p>Robustness: each frame gets a {@link #confidence} (share of good tracks, and how far flow
 * and detections disagree) that effects fade with, since misplaced makeup looks worse than none
 * for a moment. When most tracks fail ({@link #LOST_INLIERS}: very fast motion, blur, a cut) the
 * face counts as lost until the next detection; a detection that misses a well-tracked face is
 * treated as a dropout for up to {@link #HOLD_NS}.
 *
 * <p>Single thread (see {@link FlowWorker}); allocation-free per frame once sized.
 */
final class FlowTracker {

    /** Tracked landmark indices (MediaPipe face mesh). */
    static final int[] POINTS = buildPoints();
    /** Frames of history: must cover the landmark latency (a detection is for an older frame). */
    static final int HISTORY = 16;
    static final int LEVELS = 3;
    static final int WINDOW = 11;
    private static final int ITERATIONS = 10;
    private static final float EPSILON = 0.03f;
    /** Forward-backward disagreement (luma px) above which a track is rejected. */
    static final float FB_MAX = 0.5f;
    /**
     * Share of the gap to the detection-anchored estimate closed per frame. Simulated on three
     * clips (see CHANGELOG): 0.4-0.6 all beat the delayed preview; lower is steadier, higher
     * follows the detector more closely.
     */
    static final float GAIN = 0.5f;
    /**
     * A track whose motion this frame differs from the fitted head motion by more than this
     * (face widths) is an outlier: usually a hand or object passing over the face, sometimes a
     * bad match. Its motion is then taken from the face around it, so landmarks are not dragged
     * along with the hand. Lips and lids move less than this per frame even when talking fast.
     */
    static final float OUTLIER = 0.03f;
    /**
     * The correction toward a new detection-anchored estimate is spread over frames ({@link #GAIN})
     * while it is small; a gap above {@link #SNAP_LO} face widths is closed faster, and one of
     * {@link #SNAP_HI} or more at once: the landmarks are then visibly off and sliding them back
     * over several frames shows makeup in the wrong place for longer than one jump would.
     */
    static final float SNAP_LO = 0.03f;
    static final float SNAP_HI = 0.10f;
    /**
     * Below this share of good tracks in a frame the face is lost (a very fast turn, motion
     * blur, the camera covered, a cut): tracking stops until the next detection and the frame
     * reports no face, so effects disappear instead of staying where the face was.
     */
    static final float LOST_INLIERS = 0.25f;
    /** With fewer tracked points inside the image than this, their share is not judged. */
    private static final int MIN_VISIBLE = 8;
    /**
     * Confidence ({@link #confidence}) falls from 1 to 0 as the share of good tracks falls from
     * {@link #CONF_INL_HI} to {@link #CONF_INL_LO}, and as the gap between the flow-moved
     * landmarks and the detection-anchored estimate grows from {@link #CONF_GAP_LO} to
     * {@link #CONF_GAP_HI} face widths. Simulated on 26 clips: a gap of 0.03 face widths or a
     * good-track share under 0.5 comes with lips or brows visibly off in about half the frames.
     */
    static final float CONF_INL_LO = 0.3f;
    static final float CONF_INL_HI = 0.5f;
    static final float CONF_GAP_LO = 0.025f;
    static final float CONF_GAP_HI = 0.06f;
    /**
     * A detection that finds no face while tracking is healthy, at most this long after the last
     * detection that did, is taken as a dropout (dark frame, motion blur, a hand) and ignored:
     * tracking holds instead of effects flickering off.
     */
    static final long HOLD_NS = 300_000_000L;
    /** Without a detection for this long, tracking stops (flow alone would drift). */
    static final long MAX_ANCHOR_AGE_NS = 1_000_000_000L;

    private final int maxFaces;
    private final float gain;
    private final PyramidalLk lk = new PyramidalLk(WINDOW, ITERATIONS, EPSILON);
    private final FlowField[] fields;
    private PyramidalLk.Pyramid prev;
    private PyramidalLk.Pyramid cur;
    private boolean hasPrev;
    private int lw;
    private int lh;

    // Ring of recent frames (newest at head).
    private final long[] ringTs = new long[HISTORY];
    private final int[] ringSession = new int[HISTORY];
    private final float[][][] ringCum;
    private final float[][][] ringX;
    private final boolean[] ringHasX = new boolean[HISTORY];
    /** Per frame and face: share of tracks that followed the head (1 = all). */
    private final float[][] ringInliers;
    private final float[] ringConf = new float[HISTORY];
    /** Frames known to show no (trackable) face: {@link #get} reports 0 faces for them. */
    private final boolean[] ringLost = new boolean[HISTORY];
    /** No face since the last detection without one or since tracking was lost. */
    private boolean lost;
    /** Per frame (face 0): gap to the anchored estimate before the filter, face widths. */
    private final float[] ringGap = new float[HISTORY];
    private int head = -1;
    private int filled;

    // Tracking session: one per run of detections with the same number of faces.
    private int session;
    private int faces;
    private final float[][] pos;
    private final float[][] anchor;
    /** Accumulated motion at the anchor's frame (copied: the ring slot may be overwritten). */
    private final float[][] anchorCum;
    private boolean anchored;
    private long anchorTs = Long.MIN_VALUE;
    private FaceFrame pending;

    // Scratch.
    private final int n = POINTS.length;
    private final float[] fwd;
    private final float[] back;
    private final boolean[] okF;
    private final boolean[] okB;
    private final boolean[] valid;
    private final float[] disp;
    private final float[] fill;
    private float[] denseA = new float[0];
    private float[] denseS = new float[0];

    /** Statistics since the last {@link #takeTrackedRatio}. */
    private int tracked;
    private int attempted;

    FlowTracker(int maxFaces) {
        this(maxFaces, GAIN);
    }

    FlowTracker(int maxFaces, float gain) {
        this.maxFaces = Math.max(1, maxFaces);
        this.gain = gain;
        fields = new FlowField[this.maxFaces];
        pos = new float[this.maxFaces][2 * n];
        anchor = new float[this.maxFaces][];
        anchorCum = new float[this.maxFaces][2 * n];
        for (int f = 0; f < this.maxFaces; f++) fields[f] = new FlowField();
        ringCum = new float[HISTORY][this.maxFaces][2 * n];
        ringX = new float[HISTORY][this.maxFaces][];
        ringInliers = new float[HISTORY][this.maxFaces];
        fwd = new float[2 * n];
        back = new float[2 * n];
        okF = new boolean[n];
        okB = new boolean[n];
        valid = new boolean[n];
        disp = new float[2 * n];
        fill = new float[2 * n];
    }

    /** Forgets all frames and detections (e.g. the stream restarted). */
    void reset() {
        head = -1;
        filled = 0;
        hasPrev = false;
        faces = 0;
        session++;
        anchored = false;
        anchorTs = Long.MIN_VALUE;
        pending = null;
        lost = false;
        for (int i = 0; i < HISTORY; i++) {
            ringHasX[i] = false;
            ringLost[i] = false;
        }
    }

    int lumaWidth() {
        return lw;
    }

    int lumaHeight() {
        return lh;
    }

    /**
     * A new camera frame, as 8-bit luma rows top-down (row stride = width). Frames must come in
     * capture order.
     */
    void onFrame(long timestampNs, byte[] luma, int width, int height) {
        if (width != lw || height != lh || prev == null) {
            lw = width;
            lh = height;
            prev = new PyramidalLk.Pyramid(width, height, LEVELS);
            cur = new PyramidalLk.Pyramid(width, height, LEVELS);
            reset();
        }
        if (head >= 0 && timestampNs <= ringTs[head]) return; // out of order or repeated
        cur.build(luma, width);
        cur.timestampNs = timestampNs;
        int last = head;
        head = (head + 1) % HISTORY;
        if (filled < HISTORY) filled++;
        ringTs[head] = timestampNs;
        ringHasX[head] = false;
        boolean active = faces > 0 && anchored && last >= 0 && ringSession[last] == session && hasPrev
                && timestampNs - anchorTs <= MAX_ANCHOR_AGE_NS;
        ringSession[head] = active ? session : -1;
        if (active) {
            float worst = 1f;
            for (int f = 0; f < faces; f++) {
                ringInliers[head][f] = step(f, ringCum[last][f], ringCum[head][f]);
                worst = Math.min(worst, ringInliers[head][f]);
            }
            if (worst < LOST_INLIERS) {
                loseFace();
                active = false;
            }
        } else if (faces > 0) {
            // Lost continuity or no detection for too long: wait for the next one.
            loseFace();
        }
        ringLost[head] = lost;
        PyramidalLk.Pyramid t = prev;
        prev = cur;
        cur = t;
        hasPrev = true;
        if (pending != null && pending.timestampNs <= timestampNs) {
            FaceFrame p = pending;
            pending = null;
            onDetection(p);
        } else if (active) {
            computeX(head);
        }
    }

    /**
     * Tracks face {@code f}'s points from the previous frame (now {@code prev}) into {@code cur}.
     *
     * @return share of the points whose track passed every check
     */
    private float step(int f, float[] cumPrev, float[] cumOut) {
        float[] p = pos[f];
        lk.track(prev, cur, p, null, fwd, okF, n);
        lk.track(cur, prev, fwd, null, back, okB, n);
        int good = 0;
        for (int i = 0; i < n; i++) {
            float ex = back[2 * i] - p[2 * i], ey = back[2 * i + 1] - p[2 * i + 1];
            valid[i] = okF[i] && okB[i] && ex * ex + ey * ey < FB_MAX * FB_MAX;
            disp[2 * i] = fwd[2 * i] - p[2 * i];
            disp[2 * i + 1] = fwd[2 * i + 1] - p[2 * i + 1];
        }
        // Tracks that moved unlike the head (fitted robustly on all of them) are outliers.
        FlowField field = fields[f];
        field.fitRigid(disp, valid);
        float maxResid = OUTLIER * field.faceWidth();
        int visible = 0;
        for (int i = 0; i < n; i++) {
            if (valid[i] && field.rigidResidual(disp, i) > maxResid) valid[i] = false;
            if (valid[i]) good++;
            // Points outside the image cannot be tracked; that says nothing about the others.
            float x = p[2 * i], y = p[2 * i + 1];
            if (x >= 0 && y >= 0 && x <= lw - 1 && y <= lh - 1) visible++;
        }
        tracked += good;
        attempted += n;
        if (good < n) {
            if (good >= 3) {
                fields[f].apply(disp, valid, fill, POINTS);
            } else {
                for (int i = 0; i < 2 * n; i++) fill[i] = 0f; // nothing usable: assume still
            }
            for (int i = 0; i < n; i++) {
                if (valid[i]) continue;
                disp[2 * i] = fill[2 * i];
                disp[2 * i + 1] = fill[2 * i + 1];
            }
        }
        for (int i = 0; i < 2 * n; i++) {
            p[i] += disp[i];
            cumOut[i] = cumPrev[i] + disp[i];
        }
        return visible < MIN_VISIBLE ? 1f : Math.min(1f, good / (float) visible);
    }

    /**
     * Landmarks detected for an earlier frame (normalized coordinates, as published by
     * {@link FaceTracker}). Kept until its frame has arrived if it is newer than every frame seen.
     */
    void onDetection(FaceFrame det) {
        if (det == null || det.timestampNs < anchorTs) return;
        if (head < 0 || det.timestampNs > ringTs[head]) {
            pending = det;
            return;
        }
        int count = Math.min(det.faces.length, maxFaces);
        for (int f = 0; f < count; f++) {
            if (det.faces[f] == null || det.faces[f].length < FaceRegions.MIN_LANDMARKS * 2) count = 0;
        }
        if (count == 0) {
            if (holdThroughDropout(det.timestampNs)) return;
            loseFace();
            anchorTs = det.timestampNs;
            // The frames since the detection's own are known to have no face (the newest one is
            // about to be drawn; older ones are on screen already).
            for (int i = 0, j = head; i < filled; i++, j = (j - 1 + HISTORY) % HISTORY) {
                if (ringTs[j] < det.timestampNs) break;
                ringLost[j] = true;
                ringHasX[j] = false;
            }
            return;
        }
        lost = false;
        int k = find(det.timestampNs);
        boolean continuing = faces == count && k >= 0 && ringSession[k] == session
                && ringSession[head] == session;
        if (!continuing) {
            // New session. The motion between the detection's frame and the newest one was not
            // tracked: take it as none (once, when a face appears). Those frames join the session
            // so that the next detection, for one of them, continues it.
            session++;
            faces = count;
            for (int i = 0, j = head; i < filled; i++, j = (j - 1 + HISTORY) % HISTORY) {
                if (ringTs[j] < det.timestampNs && i > 0) break;
                ringSession[j] = session;
                ringHasX[j] = false;
                ringLost[j] = false;
                for (int f = 0; f < count; f++) ringInliers[j][f] = 1f;
                for (int f = 0; f < faces; f++) {
                    float[] c = ringCum[j][f];
                    for (int q = 0; q < c.length; q++) c[q] = 0f;
                }
            }
            k = head;
        }
        for (int f = 0; f < faces; f++) {
            float[] src = det.faces[f];
            float[] a = anchor[f];
            if (a == null || a.length != src.length) {
                a = new float[src.length];
                anchor[f] = a;
            }
            for (int i = 0; i < src.length; i += 2) {
                a[i] = src[i] * lw - 0.5f;
                a[i + 1] = src[i + 1] * lh - 0.5f;
            }
            fields[f].prepare(a, POINTS, faceWidth(a));
            // Re-seed the tracked points on the detection, moved along the flow since then.
            float[] ck = ringCum[k][f], cn = ringCum[head][f], p = pos[f];
            System.arraycopy(ck, 0, anchorCum[f], 0, 2 * n);
            for (int s = 0; s < n; s++) {
                p[2 * s] = a[2 * POINTS[s]] + cn[2 * s] - ck[2 * s];
                p[2 * s + 1] = a[2 * POINTS[s] + 1] + cn[2 * s + 1] - ck[2 * s + 1];
            }
        }
        anchored = true;
        anchorTs = det.timestampNs;
        // The newest frame's landmarks change with the new anchor. The preview draws a frame
        // right before the next frame's luma reaches this thread, so the newest frame is the one
        // about to be drawn; older ones are on screen already and keep their landmarks.
        computeX(head);
    }

    private void loseFace() {
        faces = 0;
        anchored = false;
        lost = true;
    }

    /** True if a no-face detection should be ignored (see {@link #HOLD_NS}). */
    private boolean holdThroughDropout(long ts) {
        if (faces == 0 || !anchored || head < 0 || ringSession[head] != session) return false;
        if (ts - anchorTs > HOLD_NS) return false;
        for (int f = 0; f < faces; f++) if (ringInliers[head][f] < CONF_INL_HI) return false;
        return true;
    }

    /** Landmarks for ring slot {@code j}: complementary filter of flow and the anchored estimate. */
    private void computeX(int j) {
        if (!anchored || faces == 0 || ringSession[j] != session) return;
        int before = (j - 1 + HISTORY) % HISTORY;
        boolean chain = filled > 1 && ringHasX[before] && ringSession[before] == session
                && ringTs[before] < ringTs[j];
        float conf = 1f;
        for (int f = 0; f < faces; f++) {
            float[] a = anchor[f];
            int len = a.length;
            if (denseA.length != len) {
                denseA = new float[len];
                denseS = new float[len];
            }
            float[] x = ringX[j][f];
            if (x == null || x.length != len) {
                x = new float[len];
                ringX[j][f] = x;
            }
            float[] cj = ringCum[j][f], ck = anchorCum[f];
            for (int i = 0; i < 2 * n; i++) disp[i] = cj[i] - ck[i];
            fields[f].apply(disp, null, denseA, null);
            float[] xb = chain ? ringX[before][f] : null;
            if (xb == null || xb.length != len) {
                for (int i = 0; i < len; i++) x[i] = a[i] + denseA[i];
                if (f == 0) ringGap[j] = 0f;
                conf = Math.min(conf, confidenceFor(ringInliers[j][f], 0f));
                continue;
            }
            float[] cb = ringCum[before][f];
            for (int i = 0; i < 2 * n; i++) disp[i] = cj[i] - cb[i];
            fields[f].apply(disp, null, denseS, null);
            // How far the flow-moved landmarks are from the detection-anchored estimate.
            double gap = 0;
            for (int i = 0; i < len; i += 2) {
                float ex = a[i] + denseA[i] - xb[i] - denseS[i];
                float ey = a[i + 1] + denseA[i + 1] - xb[i + 1] - denseS[i + 1];
                gap += Math.sqrt(ex * ex + ey * ey);
            }
            float gapW = (float) (gap / (len / 2) / fields[f].faceWidth());
            if (f == 0) ringGap[j] = gapW;
            float g = gainFor(gapW);
            conf = Math.min(conf, confidenceFor(ringInliers[j][f], gapW));
            for (int i = 0; i < len; i++) {
                float moved = xb[i] + denseS[i];
                x[i] = moved + g * (a[i] + denseA[i] - moved);
            }
        }
        ringHasX[j] = true;
        ringConf[j] = conf;
    }

    /** Confidence from a frame's good-track share and gap (face widths); see {@link #CONF_GAP_LO}. */
    static float confidenceFor(float inliers, float gap) {
        float a = smoothstep(CONF_INL_LO, CONF_INL_HI, inliers);
        float b = 1f - smoothstep(CONF_GAP_LO, CONF_GAP_HI, gap);
        return Math.min(a, b);
    }

    private static float smoothstep(float lo, float hi, float x) {
        float t = Math.max(0f, Math.min(1f, (x - lo) / (hi - lo)));
        return t * t * (3f - 2f * t);
    }

    /** Share of the gap to the anchored estimate closed this frame (see {@link #SNAP_LO}). */
    float gainFor(float gapFaceWidths) {
        if (gapFaceWidths <= SNAP_LO) return gain;
        if (gapFaceWidths >= SNAP_HI) return 1f;
        return gain + (1f - gain) * (gapFaceWidths - SNAP_LO) / (SNAP_HI - SNAP_LO);
    }

    /**
     * Landmarks for the frame captured at {@code timestampNs}, normalized, into {@code out} (one
     * array per face, resized as needed).
     *
     * @return number of faces written (0 if the frame is known to show no face), or -1 if the
     *         frame is unknown or not tracked
     */
    int get(long timestampNs, float[][] out) {
        int j = find(timestampNs);
        if (j >= 0 && ringLost[j]) return 0;
        if (j < 0 || !ringHasX[j] || ringSession[j] != session || faces == 0) return -1;
        int count = Math.min(faces, out.length);
        for (int f = 0; f < count; f++) {
            float[] x = ringX[j][f];
            float[] o = out[f];
            if (o == null || o.length != x.length) {
                o = new float[x.length];
                out[f] = o;
            }
            for (int i = 0; i < x.length; i += 2) {
                o[i] = (x[i] + 0.5f) / lw;
                o[i + 1] = (x[i + 1] + 0.5f) / lh;
            }
        }
        return count;
    }

    /**
     * How much the landmarks of a frame can be trusted, 0-1 (1 for frames not tracked; 0 for
     * frames without a face). Effects should fade with it: landmarks that are probably off are
     * better not drawn at all.
     */
    float confidence(long timestampNs) {
        int j = find(timestampNs);
        if (j < 0) return 1f;
        if (ringLost[j]) return 0f;
        return ringHasX[j] && ringSession[j] == session ? ringConf[j] : 1f;
    }

    /** Diagnostics of face 0 for a frame: {inlier share, gap (face widths)}, or null. */
    float[] stats(long timestampNs) {
        int j = find(timestampNs);
        if (j < 0 || !ringHasX[j] || ringSession[j] != session || faces == 0) return null;
        return new float[]{ringInliers[j][0], ringGap[j]};
    }

    /** Capture time of the frame {@code back} frames before the newest, or Long.MIN_VALUE. */
    long recentTimestamp(int back) {
        if (head < 0 || back >= filled) return Long.MIN_VALUE;
        return ringTs[(head - back + HISTORY) % HISTORY];
    }

    /** Fraction of point tracks that passed the checks since the last call (NaN if none). */
    float takeTrackedRatio() {
        float r = attempted > 0 ? tracked / (float) attempted : Float.NaN;
        tracked = attempted = 0;
        return r;
    }

    private int find(long ts) {
        for (int i = 0, j = head; i < filled && j >= 0; i++, j = (j - 1 + HISTORY) % HISTORY) {
            if (ringTs[j] == ts) return j;
            if (ringTs[j] < ts) return -1;
        }
        return -1;
    }

    private static float faceWidth(float[] a) {
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i : FaceRegions.FACE_OVAL) {
            lo = Math.min(lo, a[2 * i]);
            hi = Math.max(hi, a[2 * i]);
        }
        return Math.max(1f, hi - lo);
    }

    private static int[] buildPoints() {
        int[][] groups = {
                every(FaceRegions.LIPS_OUTER, 2), every(FaceRegions.LIPS_INNER, 2),
                every(FaceRegions.RIGHT_EYE, 2), every(FaceRegions.LEFT_EYE, 2),
                every(new int[]{70, 63, 105, 66, 107, 46, 53, 52, 65, 55, 300, 293, 334, 296, 336,
                        276, 283, 282, 295, 285}, 2),
                every(new int[]{1, 4, 5, 195, 197, 6, 168, 98, 327, 2, 94, 19, 64, 294, 48, 278,
                        115, 344}, 2),
                every(FaceRegions.FACE_OVAL, 3),
                every(new int[]{50, 280, 101, 330, 205, 425, 187, 411, 123, 352, 117, 346, 151, 9,
                        108, 337, 69, 299, 199, 175, 32, 262}, 2)};
        int[] tmp = new int[478];
        boolean[] seen = new boolean[478];
        int count = 0;
        for (int[] g : groups) {
            for (int i : g) {
                if (seen[i]) continue;
                seen[i] = true;
                tmp[count++] = i;
            }
        }
        int[] out = new int[count];
        System.arraycopy(tmp, 0, out, 0, count);
        return out;
    }

    private static int[] every(int[] src, int step) {
        int[] out = new int[(src.length + step - 1) / step];
        for (int i = 0, k = 0; i < src.length; i += step) out[k++] = src[i];
        return out;
    }
}
