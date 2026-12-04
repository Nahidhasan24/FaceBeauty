package com.facebeauty.livekit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;

import androidx.test.platform.app.InstrumentationRegistry;

/**
 * An empty screen that keeps the test process in the foreground while device tests run.
 *
 * <p>A library's test APK has no UI, so its process counts as a background app. Some phones
 * freeze background apps even while an instrumentation runs (vivo's "fast_freezer" logs
 * {@code am_app_frozen ... from fast_freezer}): every thread stops in {@code do_freezer_trap}
 * and the test run hangs about a minute in, with no error. A visible activity prevents that.
 */
public class ForegroundActivity extends Activity {

    /** Shows the screen and waits until it is up; call {@link #finish()} when done. */
    public static Activity start() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Intent intent = new Intent(instrumentation.getTargetContext(), ForegroundActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return instrumentation.startActivitySync(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
    }
}
