package com.facebeauty;

import android.opengl.GLES30;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Diagnostics: GPU time of each pass of {@link BeautyRenderer#render}, measured with
 * {@code GL_EXT_disjoint_timer_query} (GLES 3 contexts only; does nothing elsewhere). Attach with
 * {@link BeautyRenderer#setPassTimer}, render, call {@link #collect()} after {@code glFinish()}.
 * Costs a little GPU time itself: use for benchmarks, not in production.
 */
public final class GpuPassTimer {

    private static final int GL_TIME_ELAPSED_EXT = 0x88BF;
    private static final int MAX = 16;

    private final int[] queries = new int[MAX];
    private final String[] names = new String[MAX];
    private int used;
    private boolean open;
    private final Map<String, double[]> totals = new LinkedHashMap<>();
    private int frames;

    /** Ends the previous pass (if any) and starts timing {@code pass}. GL thread. */
    void mark(String pass) {
        end();
        if (used == MAX) return;
        if (queries[used] == 0) GLES30.glGenQueries(1, queries, used);
        GLES30.glBeginQuery(GL_TIME_ELAPSED_EXT, queries[used]);
        names[used++] = pass;
        open = true;
    }

    /** Ends the current pass. */
    void end() {
        if (!open) return;
        GLES30.glEndQuery(GL_TIME_ELAPSED_EXT);
        open = false;
    }

    /** Reads this frame's results (blocks until the GPU has them) and adds them to the totals. */
    public void collect() {
        end();
        int[] v = new int[1];
        for (int i = 0; i < used; i++) {
            GLES30.glGetQueryObjectuiv(queries[i], GLES30.GL_QUERY_RESULT, v, 0);
            double[] t = totals.get(names[i]);
            if (t == null) totals.put(names[i], t = new double[1]);
            t[0] += (v[0] & 0xffffffffL) / 1e6;
        }
        used = 0;
        frames++;
    }

    /** Mean ms per frame for each pass, e.g. "mask 0.31 stats 1.20 composite 6.80". */
    public String summary() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, double[]> e : totals.entrySet()) {
            sb.append(e.getKey()).append(' ')
                    .append(String.format(java.util.Locale.US, "%.2f", e.getValue()[0] / Math.max(1, frames)))
                    .append("  ");
        }
        return sb.toString().trim();
    }

    public void reset() {
        totals.clear();
        frames = 0;
    }

    public void release() {
        for (int i = 0; i < MAX; i++) {
            if (queries[i] != 0) GLES30.glDeleteQueries(1, queries, i);
            queries[i] = 0;
        }
    }
}
