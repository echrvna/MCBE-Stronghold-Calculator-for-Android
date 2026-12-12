package com.stronghold.triangulator;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Hosts the calculator page and the Start/Stop switch for the floating bubble. */
public class MainActivity extends Activity {

    /** Set by the floating window's logo (hold) to open the app screen instead of just starting the bubble. */
    static final String EXTRA_SHOW_UI = "show_ui";

    private WebView web;
    private Button toggle;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Fires when the bubble (or the page) changes the slots, so the page stays in sync.
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (prefs, key) -> {
                if (Slots.KEY.equals(key) || Slots.isSettingKey(key)) {
                    runOnUiThread(this::reloadPage);
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Opening the app starts the floating window and leaves. Opening it again while it runs, or holding the
        // logo, shows the app. Without the overlay permission the app opens so it can be granted.
        if (!getIntent().getBooleanExtra(EXTRA_SHOW_UI, false)
                && !BubbleService.running && Settings.canDrawOverlays(this)) {
            startForegroundService(new Intent(this, BubbleService.class));
            finish();
            overridePendingTransition(0, 0);
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(6), dp(12), dp(6));

        TextView hint = new TextView(this);
        hint.setText("Start the bubble, switch to Minecraft, copy a coordinate, tap the bubble.");
        hint.setTextSize(12);
        toggle = new Button(this);
        toggle.setOnClickListener(v -> onToggle());
        bar.addView(hint, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(toggle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                android.net.Uri u = request.getUrl();
                String scheme = u.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (Exception ignored) {
                        // no browser installed
                    }
                    return true;
                }
                return false;
            }
        });
        web.loadUrl("file:///android_asset/index.html");

        root.addView(bar);
        root.addView(web, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        fastestRefresh();
    }

    @SuppressWarnings("deprecation")
    private void fastestRefresh() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        Refresh.max(getWindowManager().getDefaultDisplay(), lp);
        getWindow().setAttributes(lp);
    }

    @Override
    protected void onStart() {
        super.onStart();
        Slots.prefs(this).registerOnSharedPreferenceChangeListener(prefListener);
    }

    @Override
    protected void onStop() {
        Slots.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateToggle();
        reloadPage();
    }

    private void onToggle() {
        if (BubbleService.running) {
            stopService(new Intent(this, BubbleService.class));
            handler.postDelayed(this::updateToggle, 300);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow \"Display over other apps\", then tap Start again.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        startForegroundService(new Intent(this, BubbleService.class));
        handler.postDelayed(this::updateToggle, 500);
    }

    private void updateToggle() {
        if (toggle == null) return;
        toggle.setText(BubbleService.running ? "Stop bubble" : "Start bubble");
    }

    private void reloadPage() {
        if (web != null) web.evaluateJavascript("window.reloadSlots && window.reloadSlots()", null);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /** Lets the page read and write the shared slots. */
    private final class Bridge {
        @JavascriptInterface
        public String getSlots() {
            return Slots.json(MainActivity.this);
        }

        @JavascriptInterface
        public void setSlots(String json) {
            Slots.saveJson(MainActivity.this, json);
        }

        @JavascriptInterface
        public String getSettings() {
            return Slots.settingsJson(MainActivity.this);
        }

        @JavascriptInterface
        public void setSettings(String json) {
            Slots.saveSettingsJson(MainActivity.this, json);
        }
    }
}
