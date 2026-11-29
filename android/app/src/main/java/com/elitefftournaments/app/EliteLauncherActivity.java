package com.elitefftournaments.app;

import androidx.browser.customtabs.CustomTabsCallback;
import com.google.androidbrowserhelper.trusted.LauncherActivity;

/**
 * Uses a non-crashing callback while the website's Digital Asset Links
 * relationship is being configured and verified.
 */
public class EliteLauncherActivity extends LauncherActivity {
    @Override
    protected CustomTabsCallback getCustomTabsCallback() {
        return new CustomTabsCallback();
    }
}
