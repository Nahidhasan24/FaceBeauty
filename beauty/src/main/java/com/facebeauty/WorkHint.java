package com.facebeauty;

import android.content.Context;
import android.os.Build;
import android.os.PerformanceHintManager;
import android.os.Process;
import android.util.Log;

/**
 * Tells the system how long a recurring piece of work may take (Android 12+ "ADPF"
 * {@link PerformanceHintManager}), so the CPU governor gives the thread doing it enough clock to
 * finish in time instead of guessing from load averages.
 *
 * <p>Why: budget SoCs (MediaTek Helio G85 on a vivo Y17s, measured) run the frame-aware governor
 * (FPSGO) that caps the big cores at about 1 GHz as soon as the app's UI frames are cheap, even
 * while the landmark model on another thread would need 2 GHz to keep up. A hint session with a
 * target duration is the sanctioned way to ask for more for exactly the threads that need it,
 * and only as much as needed (lower clocks when work finishes early: less heat).
 *
 * <p>No-op below Android 12 or when the device has no hint support. Report from one thread.
 */
public final class WorkHint {

    private static final String TAG = "WorkHint";

    private final Object session; // PerformanceHintManager.Session, typed loosely for API < 31
    private long targetNs;

    private WorkHint(Object session, long targetNs) {
        this.session = session;
        this.targetNs = targetNs;
    }

    /** A session for the calling thread, or a no-op hint if unsupported. */
    public static WorkHint forCurrentThread(Context context, long targetNs) {
        return create(context, new int[]{Process.myTid()}, targetNs);
    }

    /** A session for the given threads of this process, or a no-op hint if unsupported. */
    public static WorkHint create(Context context, int[] tids, long targetNs) {
        if (Build.VERSION.SDK_INT < 31 || context == null || targetNs <= 0) return new WorkHint(null, targetNs);
        try {
            PerformanceHintManager m = context.getSystemService(PerformanceHintManager.class);
            if (m == null || m.getPreferredUpdateRateNanos() < 0) return new WorkHint(null, targetNs);
            PerformanceHintManager.Session s = m.createHintSession(tids, targetNs);
            if (s == null) return new WorkHint(null, targetNs);
            return new WorkHint(s, targetNs);
        } catch (RuntimeException e) {
            Log.i(TAG, "No performance hint session", e);
            return new WorkHint(null, targetNs);
        }
    }

    public boolean isActive() {
        return session != null;
    }

    /** How long one unit of work just took (wall time, ns). */
    public void report(long actualNs) {
        if (session == null || actualNs <= 0) return;
        try {
            ((PerformanceHintManager.Session) session).reportActualWorkDuration(actualNs);
        } catch (RuntimeException ignored) {
            // Session closed by the system.
        }
    }

    public void updateTarget(long ns) {
        if (session == null || ns <= 0 || ns == targetNs) return;
        targetNs = ns;
        try {
            ((PerformanceHintManager.Session) session).updateTargetWorkDuration(ns);
        } catch (RuntimeException ignored) {
            // Session closed by the system.
        }
    }

    public void close() {
        if (session == null) return;
        try {
            ((PerformanceHintManager.Session) session).close();
        } catch (RuntimeException ignored) {
            // Already closed.
        }
    }
}
