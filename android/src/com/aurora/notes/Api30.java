package com.aurora.notes;

import android.annotation.TargetApi;
import android.graphics.Insets;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

/** 只在 Android 11+ 加载，避免老机器验证到新 API。 */
@TargetApi(30)
final class Api30 {
    private Api30() {
    }

    static void edgeToEdge(Window w) {
        w.setDecorFitsSystemWindows(false);
    }

    static void hideBars(Window w) {
        w.getDecorView();
        WindowInsetsController c = w.getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    static int[] cutout(WindowInsets in) {
        Insets cut = in.getInsets(WindowInsets.Type.displayCutout());
        Insets bars = in.getInsets(WindowInsets.Type.statusBars());
        return new int[]{Math.max(cut.top, bars.top), cut.bottom};
    }
}
