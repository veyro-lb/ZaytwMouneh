package com.zaytwmouneh.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;
import com.google.androidbrowserhelper.trusted.LauncherActivity;

/** Recover from synchronous browser-helper initialization failures. */
public class SafeLauncherActivity extends LauncherActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            super.onCreate(savedInstanceState);
        } catch (RuntimeException failure) {
            Log.e("ZwmLauncher", "Trusted browser startup failed", failure);
            try {
                Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse("https://zaytwmouneh.com/"));
                browser.addCategory(Intent.CATEGORY_BROWSABLE);
                startActivity(browser);
            } catch (RuntimeException unavailable) {
                Log.e("ZwmLauncher", "Browser fallback unavailable", unavailable);
                Toast.makeText(this, "Please open zaytwmouneh.com in your browser.", Toast.LENGTH_LONG).show();
            }
            finish();
        }
    }
}
