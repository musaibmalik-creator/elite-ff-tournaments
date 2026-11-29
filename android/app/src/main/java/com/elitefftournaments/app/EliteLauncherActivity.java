package com.elitefftournaments.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.browser.customtabs.CustomTabsCallback;
import com.google.androidbrowserhelper.trusted.LauncherActivity;

/**
 * Launches the Elite FF Trusted Web Activity and requests Android's
 * native notification permission on the first app launch (Android 13+).
 */
public class EliteLauncherActivity extends LauncherActivity {
    private static final int NOTIFICATION_PERMISSION_REQUEST = 7301;
    private static final String PREFS_NAME = "elite_ff_permissions";
    private static final String PREF_PROMPT_SHOWN = "notification_prompt_shown";

    @Override
    protected CustomTabsCallback getCustomTabsCallback() {
        return new CustomTabsCallback();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestNativeNotificationPermissionOnce();
    }

    private void requestNativeNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;

        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        if (prefs.getBoolean(PREF_PROMPT_SHOWN, false)) return;

        // Let the TWA launch first, then show Android's real system permission dialog.
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED) return;

            prefs.edit().putBoolean(PREF_PROMPT_SHOWN, true).apply();
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    NOTIFICATION_PERMISSION_REQUEST
            );
        }, 900);
    }
}
