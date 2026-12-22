package com.zaytwmouneh.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.animation.DecelerateInterpolator;

/**
 * The OS displays the real brand mark while the activity starts. No custom full-screen
 * overlay, bitmap atlas, per-frame mesh, timer before Home, or network dependency.
 */
final class LaunchEntrance {
    static final long EXIT_MS = 160;
    private LaunchEntrance() {}

    static boolean eligible(Context context, Intent intent, boolean restoring) {
        if (restoring || intent == null || !Intent.ACTION_MAIN.equals(intent.getAction())
                || !intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                || intent.hasExtra("pantry_list") || intent.hasExtra("notification_route")) return false;
        return NativeDesign.animationsEnabled(context)
                && Settings.Global.getFloat(context.getContentResolver(),
                    Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) > 0f;
    }

    static void install(Activity activity, Intent intent, boolean restoring) {
        if (Build.VERSION.SDK_INT < 31 || !eligible(activity, intent, restoring)) return;
        activity.getSplashScreen().setOnExitAnimationListener(splash -> {
            // Called by Android only once Home is ready to draw. Fade in-place on the compositor.
            Handler main = new Handler(Looper.getMainLooper());
            Runnable remove = () -> {
                if (splash.isAttachedToWindow()) splash.remove();
            };
            main.postDelayed(remove, EXIT_MS + 100);
            splash.animate().alpha(0f).setDuration(EXIT_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> {main.removeCallbacks(remove);remove.run();}).start();
        });
    }
}
