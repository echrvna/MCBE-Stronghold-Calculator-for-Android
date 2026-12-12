package com.stronghold.triangulator;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The floating window over Minecraft. Three states, all movable:
 *  - icon:  just the app logo. Tap it to open the panel.
 *  - panel: a see-through window with the options, the top 5 guesses, the six throw slots and a Paste button.
 *           The logo in its top-left corner manages the window: tap once = minimize, tap quickly three times = close,
 *           hold = open the app. The eye button in the top-right corner starts focus.
 *  - focus: a tiny bar with [exit focus] [starter coordinates] [nether coordinates] for one chosen guess.
 *           Only the exit button drags it, so a stray touch cannot move it.
 *
 * Paste reads the clipboard. Android only lets the app with input focus do that, so the panel becomes focusable
 * for a moment, reads once it has focus, then gives focus back to Minecraft.
 *
 * Look (opacity, text opacity, size, icon size, colors) comes from the settings in the app, see Slots.
 */
public class BubbleService extends Service {

    static volatile boolean running;

    private static final String CHANNEL = "bubble";
    private static final String ACTION_STOP = "com.stronghold.triangulator.STOP";
    private static final String LABELS = "ABCDEF";
    private static final int ROWS = 5;

    private static final int WARN = 0xFFF5B642;
    private static final int OK = 0xFF0F766E;
    private static final int BAD = 0xFFB42318;

    private static final long LONG_PRESS_MS = 450;
    private static final long TAP_WINDOW_MS = 450;   // taps on the logo this close together count as one burst
    private static final long DOUBLE_TAP_MS = 350;

    private static final int PASSIVE_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;

    private enum State { ICON, PANEL, FOCUS }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;

    // look, read from the settings
    private float scale = 1f;       // window size, 1 = 100 percent
    private float iconScale = 1f;   // minimized icon size
    private float opacity = 0.6f;   // window background
    private float textAlpha = 1f;   // table text
    private float iconAlpha = 0.85f; // minimized icon
    private boolean tips = true;
    private int bg, accent;         // opaque ARGB
    private int text, muted, onAccent;

    private State state = State.ICON;
    private int posX, posY;         // top-left of whichever window is showing

    private View icon;
    private WindowManager.LayoutParams iconLp;

    private LinearLayout panel;
    private WindowManager.LayoutParams panelLp;
    private TextView status, pasteBtn, versionChip, rankedChip, villageChip;
    private final TextView[] chips = new TextView[Slots.COUNT];
    private final ResultRow[] rows = new ResultRow[ROWS];
    private final TextView[] colTitles = new TextView[5];
    private GradientDrawable pasteBg;

    private LinearLayout focusBar;
    private WindowManager.LayoutParams focusLp;
    private TextView focusStart, focusNether;

    private boolean picking;        // waiting for the user to tap a row
    private int focusX, focusZ;     // stairs of the guess being followed
    private long lastLogoTap, lastEyeTap;
    private int logoTaps;
    private boolean capturing;
    private Bitmap logoBitmap;      // decoded once, shared by the icon and the panel header
    private String solveKey;        // the last calculation, so showing a window again costs nothing
    private Calculator.Result solveCache;

    private final Runnable refreshRunnable = this::refresh;
    private final Runnable rebuildRunnable = this::rebuild;
    private final Runnable captureTimeout = this::finishCapture;
    private final ViewTreeObserver.OnWindowFocusChangeListener focusListener =
            new ViewTreeObserver.OnWindowFocusChangeListener() {
                @Override
                public void onWindowFocusChanged(boolean hasFocus) {
                    if (hasFocus) finishCapture();
                }
            };

    // Kept in a field because SharedPreferences only holds listeners weakly.
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences p, String key) {
                    if (key == null) return;
                    if (isLookKey(key)) {
                        handler.removeCallbacks(rebuildRunnable);
                        handler.postDelayed(rebuildRunnable, 60);
                    } else if (Slots.KEY.equals(key) || Slots.isSettingKey(key)) {
                        handler.removeCallbacks(refreshRunnable);
                        handler.post(refreshRunnable);
                    }
                }
            };

    private static boolean isLookKey(String key) {
        return Slots.KEY_OPACITY.equals(key) || Slots.KEY_TEXTOP.equals(key) || Slots.KEY_SIZE.equals(key)
                || Slots.KEY_ICON.equals(key) || Slots.KEY_ICONOP.equals(key) || Slots.KEY_BG.equals(key) || Slots.KEY_ACCENT.equals(key);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        // Must be called promptly after startForegroundService(), even if we stop right after.
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, 0x40000000); // FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            startForeground(1, n);
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        readLook();
        logoBitmap = BitmapFactory.decodeResource(getResources(), R.drawable.window_logo);
        int dx = Slots.posX(this), dy = Slots.posY(this);
        posX = dx >= 0 ? dx : dp(8);
        posY = dy >= 0 ? dy : dp(200);
        showIcon();
        Slots.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener);
        running = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        Slots.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener);
        if (wm != null) {
            removeIcon();
            removePanel();
            removeFocusBar();
        }
        super.onDestroy();
    }

    // ---- notification --------------------------------------------------------

    private void createChannel() {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Floating window", NotificationManager.IMPORTANCE_LOW);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, BubbleService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle("Stronghold window is running")
                .setContentText("Tap the logo to open it.")
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi)
                .build();
    }

    // ---- look: size, opacity, colors, screen ---------------------------------------

    private static float luminance(int rgb) {
        return (0.299f * ((rgb >> 16) & 0xFF) + 0.587f * ((rgb >> 8) & 0xFF) + 0.114f * (rgb & 0xFF)) / 255f;
    }

    private static int mix(int from, int to, float t) {
        int r = Math.round(((from >> 16) & 0xFF) * (1 - t) + ((to >> 16) & 0xFF) * t);
        int g = Math.round(((from >> 8) & 0xFF) * (1 - t) + ((to >> 8) & 0xFF) * t);
        int b = Math.round((from & 0xFF) * (1 - t) + (to & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void readLook() {
        scale = Slots.size(this) / 100f;
        iconScale = Slots.iconSize(this) / 100f;
        opacity = Slots.opacity(this) / 100f;
        textAlpha = Slots.textOpacity(this) / 100f;
        iconAlpha = Slots.iconOpacity(this) / 100f;
        tips = Slots.tips(this);
        bg = 0xFF000000 | Slots.bgColor(this);
        accent = 0xFF000000 | Slots.accentColor(this);
        text = luminance(bg) > 0.55f ? 0xFF0F172A : 0xFFE6EDF3;
        muted = mix(text, bg, 0.42f);
        onAccent = luminance(accent) > 0.55f ? 0xFF0B1217 : 0xFFFFFFFF;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density * scale);
    }

    /** Size of the minimized icon: it follows its own setting, not the window size. */
    private int iconPx(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density * iconScale);
    }

    private static int withAlpha(int rgb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** A table text color with the text opacity setting applied. */
    private int tableText(int color) {
        return withAlpha(color, textAlpha);
    }

    /** A background, button or bar fill. It fades out completely as the window opacity goes to 0. */
    private int fill(int rgb, float base) {
        return withAlpha(rgb, base * opacity);
    }

    /** Fill for filled buttons and the filled throw boxes: the accent at the window opacity. */
    private int solidAccent() {
        return fill(accent, 1f);
    }

    /** Text on a filled accent button: dark or light on the fill, or the accent itself once the fill is faint. */
    private int solidText() {
        return opacity >= 0.5f ? onAccent : accent;
    }

    /** Outline opacity: follows the window opacity but never drops below 10 percent, so the window stays visible. */
    private float outline(float base) {
        return Math.max(0.1f, base * (0.1f + 0.9f * opacity));
    }

    /** Text on buttons and chips: fades with the window opacity but keeps 10 percent, like the outlines. */
    private int ctl(int color) {
        return withAlpha(color, Math.max(0.1f, opacity));
    }

    /** Real size of the screen right now (follows rotation; Minecraft is usually landscape). */
    @SuppressWarnings("deprecation")
    private DisplayMetrics screen() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    private int clampX(int x, int viewWidth) {
        return Math.max(0, Math.min(x, screen().widthPixels - viewWidth));
    }

    private int clampY(int y, int viewHeight) {
        return Math.max(0, Math.min(y, screen().heightPixels - viewHeight));
    }

    private WindowManager.LayoutParams newParams(int width) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, PASSIVE_FLAGS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = posX;
        lp.y = posY;
        lp.windowAnimations = R.style.NoWindowAnimation;
        Refresh.max(wm.getDefaultDisplay(), lp);
        return lp;
    }

    /** Drops and rebuilds the visible window after a look setting changed. */
    private void rebuild() {
        if (wm == null) return;
        readLook();
        State was = state;
        cancelCapture();
        removeIcon();
        removePanel();
        removeFocusBar();
        if (was == State.PANEL) showPanel();
        else if (was == State.FOCUS) showFocusBar();
        else showIcon();
    }

    /** Redraws whatever is showing from the current slots and options. */
    private void refresh() {
        if (state == State.PANEL) refreshPanel();
        else if (state == State.FOCUS) refreshFocus();
    }

    // ---- icon: just the logo ---------------------------------------------------------

    private void showIcon() {
        state = State.ICON;
        picking = false;
        ImageView img = new ImageView(this);
        img.setImageBitmap(logoBitmap);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setAlpha(iconAlpha);
        int d = iconPx(52);
        icon = img;
        iconLp = newParams(d);
        iconLp.height = d;
        img.setOnTouchListener(new DragTouch(img, iconLp, this::iconTapped));
        try {
            wm.addView(img, iconLp);
        } catch (Exception e) {
            icon = null;
        }
    }

    private void removeIcon() {
        if (icon != null) {
            try {
                wm.removeView(icon);
            } catch (Exception ignored) {
                // already gone
            }
            icon = null;
        }
    }

    /** Counts quick taps across the icon and the panel logo, so three in a row close the window. */
    private int countLogoTap() {
        long now = System.currentTimeMillis();
        logoTaps = now - lastLogoTap <= TAP_WINDOW_MS ? logoTaps + 1 : 1;
        lastLogoTap = now;
        return logoTaps;
    }

    private void iconTapped() {
        if (countLogoTap() >= 3) stopSelf();
        else expand();
    }

    private void expand() {
        if (state != State.ICON) return;
        View old = icon;
        icon = null;
        showPanel();
        removeQuietly(old);
    }

    private void collapse() {
        if (state != State.PANEL) return;
        cancelCapture();
        View old = panel;
        panel = null;
        showIcon();
        removeQuietly(old);
    }

    /** Takes a window away after its replacement is already showing, so there is never a gap. */
    private void removeQuietly(View v) {
        if (v == null) return;
        try {
            wm.removeView(v);
        } catch (Exception ignored) {
            // already gone
        }
    }

    // ---- panel ----------------------------------------------------------------------

    private TextView label(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp * scale);
        v.setTextColor(color);
        v.setSingleLine(true);
        if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return v;
    }

    private TextView button(String t, boolean filled) {
        TextView v = label(t, 12, ctl(filled ? solidText() : text), true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable b = new GradientDrawable();
        b.setCornerRadius(dp(9));
        if (filled) {
            b.setColor(solidAccent());
        } else {
            b.setColor(fill(text, 0.08f));
            b.setStroke(Math.max(1, dp(1)), withAlpha(accent, outline(0.5f)));
        }
        v.setBackground(b);
        return v;
    }

    /** A small tap-to-toggle chip in the header: quiet pill, the active state shows in the text color. */
    private TextView optionChip(final Runnable onTap) {
        TextView v = label("", 10, text, false);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(8), dp(4), dp(8), dp(4));
        v.setOnClickListener(x -> onTap.run());
        return v;
    }

    private void styleOption(TextView v, String t, boolean active, boolean dim) {
        v.setText(t);
        GradientDrawable b = new GradientDrawable();
        b.setCornerRadius(dp(10));
        b.setColor(fill(text, 0.10f));
        v.setBackground(b);
        v.setTextColor(ctl(active ? accent : text));
        v.setTypeface(active ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        v.setAlpha(dim ? 0.55f : 1f);
    }

    private static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w);
    }

    private static final float[] COL = {0.55f, 2.5f, 1.25f, 1.3f, 2.0f};

    private GradientDrawable windowBackground(float radiusDp) {
        GradientDrawable b = new GradientDrawable();
        b.setCornerRadius(dp(radiusDp));
        b.setColor(withAlpha(bg, opacity));
        b.setStroke(Math.max(1, dp(1)), withAlpha(accent, outline(1f)));
        return b;
    }

    private void showPanel() {
        state = State.PANEL;
        DisplayMetrics dm = screen();
        int width = Math.min(dp(310), dm.widthPixels - dp(16));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), dp(8), dp(10), dp(10));
        panel.setBackground(windowBackground(16));

        // header: the logo manages the window (left), the options in the middle, the focus eye (right).
        // Empty header space drags too.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageBitmap(logoBitmap);
        logo.setAlpha(Math.max(0.1f, opacity));
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        header.addView(logo, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.HORIZONTAL);
        options.setGravity(Gravity.CENTER);
        versionChip = optionChip(() -> Slots.setV116(this, !Slots.v116(this)));
        rankedChip = optionChip(() -> Slots.setRanked(this, !Slots.ranked(this)));
        villageChip = optionChip(this::toggleVillage);
        for (TextView chip : new TextView[]{versionChip, rankedChip, villageChip}) {
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cl.setMargins(dp(2), 0, dp(2), 0);
            options.addView(chip, cl);
        }
        header.addView(options, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        EyeView eye = new EyeView(this, false);
        eye.setPadding(dp(6), dp(6), dp(6), dp(6));
        eye.setOnClickListener(v -> eyeTapped());
        header.addView(eye, new LinearLayout.LayoutParams(dp(40), dp(34)));
        panel.addView(header);

        // column titles
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        cols.setPadding(dp(6), dp(6), dp(6), dp(2));
        String[] names = {"#", "Stairs", "Chance", "Dist", "Nether"};
        for (int i = 0; i < names.length; i++) {
            colTitles[i] = label(names[i], 9.5f, tableText(muted), false);
            cols.addView(colTitles[i], weight(COL[i]));
        }
        panel.addView(cols);

        // the top 5 guesses
        for (int i = 0; i < ROWS; i++) {
            rows[i] = new ResultRow(this);
            panel.addView(rows[i]);
        }

        status = label("", 10.5f, muted, false);
        status.setSingleLine(false);
        status.setPadding(dp(6), dp(6), dp(6), dp(4));
        panel.addView(status);

        // the six throw slots
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(2), 0, dp(2), dp(6));
        for (int i = 0; i < Slots.COUNT; i++) {
            TextView c = label(String.valueOf(LABELS.charAt(i)), 11, text, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(0, dp(3), 0, dp(3));
            LinearLayout.LayoutParams lp = weight(1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            chipRow.addView(c, lp);
            chips[i] = c;
        }
        panel.addView(chipRow);

        // buttons
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        pasteBtn = button("Paste", true);
        pasteBg = (GradientDrawable) pasteBtn.getBackground();
        pasteBtn.setOnClickListener(v -> capture());
        LinearLayout.LayoutParams plp = weight(2.4f);
        plp.setMargins(0, 0, dp(6), 0);
        buttons.addView(pasteBtn, plp);
        TextView undo = button("Undo", false);
        undo.setOnClickListener(v -> undoLast());
        LinearLayout.LayoutParams ulp = weight(1f);
        ulp.setMargins(0, 0, dp(6), 0);
        buttons.addView(undo, ulp);
        TextView reset = button("Reset", false);
        reset.setOnClickListener(v -> resetAll());
        buttons.addView(reset, weight(1f));
        panel.addView(buttons);

        panelLp = newParams(width);
        logo.setOnTouchListener(new LogoTouch(panel, panelLp));
        options.setOnTouchListener(new DragTouch(panel, panelLp, null));
        try {
            wm.addView(panel, panelLp);
        } catch (Exception e) {
            panel = null;
            showIcon();
            return;
        }
        refreshPanel();
        // keep it on screen once it has a height
        panel.post(() -> {
            if (panel == null) return;
            posX = clampX(posX, panel.getWidth());
            posY = clampY(posY, panel.getHeight());
            panelLp.x = posX;
            panelLp.y = posY;
            try {
                wm.updateViewLayout(panel, panelLp);
            } catch (Exception ignored) {
                // window went away
            }
        });
    }

    private void removePanel() {
        if (panel != null) {
            try {
                wm.removeView(panel);
            } catch (Exception ignored) {
                // already gone
            }
            panel = null;
        }
    }

    private void toggleVillage() {
        if (Slots.ranked(this)) {
            hint("Ranked always uses the village grid.");
            return;
        }
        Slots.setGrid(this, !Slots.grid(this));
    }

    /** Shows a short message in the status line, then goes back to the normal text. */
    private void hint(String message) {
        if (status == null) return;
        status.setText(message);
        status.setTextColor(WARN);
        status.setVisibility(View.VISIBLE);
        handler.removeCallbacks(refreshRunnable);
        handler.postDelayed(refreshRunnable, 1400);
    }

    /** One row of the table. The bar behind the text is the chance. */
    private final class ResultRow extends LinearLayout {
        private float share;
        private boolean best, pick;
        private Calculator.Candidate candidate;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextView[] cells = new TextView[5];

        ResultRow(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setWillNotDraw(false);
            setPadding(dp(6), dp(5), dp(6), dp(5));
            for (int i = 0; i < cells.length; i++) {
                cells[i] = label("", 12, tableText(text), false);
                addView(cells[i], weight(COL[i]));
            }
            setVisibility(View.GONE);
        }

        void bind(int rank, Calculator.Candidate c, double dist) {
            candidate = c;
            share = (float) c.share;
            best = rank == 0;
            cells[0].setText(String.valueOf(rank + 1));
            cells[1].setText(c.stairX + ", " + c.stairZ);
            cells[2].setText(Math.max(1, Math.round(c.share * 100)) + "%");
            cells[3].setText(String.valueOf(Math.round(dist)));
            cells[4].setText(Math.round(c.stairX / 8.0) + ", " + Math.round(c.stairZ / 8.0));
            for (int i = 0; i < cells.length; i++) {
                cells[i].setTextColor(tableText(best ? accent : text));
                cells[i].setTypeface(best ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
            }
            cells[0].setTextColor(tableText(best ? accent : muted));
            setVisibility(View.VISIBLE);
            invalidate();
        }

        /** In pick mode a row can be tapped to choose it. */
        void setPick(boolean on) {
            pick = on;
            if (on) {
                setOnClickListener(v -> {
                    if (candidate != null) startFocus(candidate.stairX, candidate.stairZ);
                });
            } else {
                setOnClickListener(null);
                setClickable(false);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (share > 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(best ? fill(accent, 0.28f) : fill(text, 0.12f));
                canvas.drawRoundRect(0, 0, getWidth() * share, getHeight(), dp(6), dp(6), paint);
            }
            if (pick) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1, dp(1.5f)));
                paint.setColor(withAlpha(accent, Math.max(0.5f, outline(0.95f))));  // stays visible while picking
                canvas.drawRoundRect(1, 1, getWidth() - 1, getHeight() - 1, dp(6), dp(6), paint);
            }
        }
    }

    /** The focus eye: an almond with a pupil, optionally crossed out (the exit button). */
    private final class EyeView extends View {
        private final boolean slashed;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path almond = new Path();

        EyeView(Context c, boolean slashed) {
            super(c);
            this.slashed = slashed;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth() - getPaddingLeft() - getPaddingRight();
            float h = getHeight() - getPaddingTop() - getPaddingBottom();
            float cx = getPaddingLeft() + w / 2f, cy = getPaddingTop() + h / 2f;
            float rx = Math.min(w / 2f, h * 0.95f), ry = rx * 0.55f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, dp(2f)));
            paint.setStrokeCap(Paint.Cap.ROUND);
            int eyeColor = withAlpha(accent, Math.max(0.1f, opacity));
            paint.setColor(eyeColor);
            almond.reset();
            almond.moveTo(cx - rx, cy);
            almond.quadTo(cx, cy - ry * 2f, cx + rx, cy);
            almond.quadTo(cx, cy + ry * 2f, cx - rx, cy);
            canvas.drawPath(almond, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, ry * 0.8f, paint);
            if (slashed) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f, dp(2.6f)));
                paint.setColor(withAlpha(bg, opacity)); // a gap under the slash so it reads on the eye
                canvas.drawLine(cx - rx * 0.7f, cy + ry * 1.5f + dp(1.5f), cx + rx * 0.7f + dp(1.5f), cy - ry * 1.5f, paint);
                paint.setStrokeWidth(Math.max(1.5f, dp(2f)));
                paint.setColor(eyeColor);
                canvas.drawLine(cx - rx * 0.7f, cy + ry * 1.5f, cx + rx * 0.7f, cy - ry * 1.5f, paint);
            }
        }
    }

    // ---- focus ----------------------------------------------------------------------

    /** One tap on the eye starts or cancels picking a guess; a quick second tap follows the top guess at once. */
    private void eyeTapped() {
        long now = System.currentTimeMillis();
        boolean twice = now - lastEyeTap <= DOUBLE_TAP_MS;
        lastEyeTap = now;
        if (twice) {
            lastEyeTap = 0;
            focusTop();
        } else {
            picking = !picking;
            refreshPanel();
        }
    }

    private void focusTop() {
        Calculator.Result r = solveNow();
        picking = false;
        if (r.status == Calculator.Status.OK && !r.candidates.isEmpty()) {
            Calculator.Candidate top = r.candidates.get(0);
            startFocus(top.stairX, top.stairZ);
        } else {
            refreshPanel();
            hint("Nothing to focus on yet. Add a throw first.");
        }
    }

    private void startFocus(int stairX, int stairZ) {
        focusX = stairX;
        focusZ = stairZ;
        picking = false;
        cancelCapture();
        View old = panel;
        panel = null;
        showFocusBar();
        removeQuietly(old);
    }

    private void showFocusBar() {
        state = State.FOCUS;
        focusBar = new LinearLayout(this);
        focusBar.setOrientation(LinearLayout.HORIZONTAL);
        focusBar.setGravity(Gravity.CENTER_VERTICAL);
        focusBar.setPadding(dp(6), dp(4), dp(10), dp(4));
        focusBar.setBackground(windowBackground(14));

        EyeView exit = new EyeView(this, true);
        exit.setPadding(dp(5), dp(5), dp(5), dp(5));
        focusBar.addView(exit, new LinearLayout.LayoutParams(dp(38), dp(32)));

        focusStart = new TextView(this);
        focusNether = new TextView(this);
        focusBar.addView(focusColumn("Starter", focusStart));
        focusBar.addView(focusColumn("Nether", focusNether));

        focusLp = newParams(WindowManager.LayoutParams.WRAP_CONTENT);
        exit.setOnTouchListener(new DragTouch(focusBar, focusLp, this::exitFocus));
        try {
            wm.addView(focusBar, focusLp);
        } catch (Exception e) {
            focusBar = null;
            showIcon();
            return;
        }
        refreshFocus();
        focusBar.post(() -> {
            if (focusBar == null) return;
            posX = clampX(posX, focusBar.getWidth());
            posY = clampY(posY, focusBar.getHeight());
            focusLp.x = posX;
            focusLp.y = posY;
            try {
                wm.updateViewLayout(focusBar, focusLp);
            } catch (Exception ignored) {
                // window went away
            }
        });
    }

    private LinearLayout focusColumn(String caption, TextView value) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), 0, dp(4), 0);
        TextView cap = label(caption, 8.5f, tableText(muted), false);
        col.addView(cap);
        value.setTextSize(13 * scale);
        value.setTextColor(tableText(text));
        value.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        value.setSingleLine(true);
        col.addView(value);
        return col;
    }

    private void removeFocusBar() {
        if (focusBar != null) {
            try {
                wm.removeView(focusBar);
            } catch (Exception ignored) {
                // already gone
            }
            focusBar = null;
        }
    }

    private void exitFocus() {
        if (state != State.FOCUS) return;
        View old = focusBar;
        focusBar = null;
        showPanel();
        removeQuietly(old);
    }

    /** Follows the guess nearest to the one chosen, since the list changes as throws are added. */
    private void refreshFocus() {
        if (focusBar == null || state != State.FOCUS) return;
        Calculator.Result r = solveNow();
        if (r.status == Calculator.Status.OK && !r.candidates.isEmpty()) {
            Calculator.Candidate best = null;
            double bestD = Double.MAX_VALUE;
            int n = Math.min(ROWS, r.candidates.size());
            for (int i = 0; i < n; i++) {
                Calculator.Candidate c = r.candidates.get(i);
                double d = Math.hypot(c.stairX - focusX, c.stairZ - focusZ);
                if (d < bestD) {
                    bestD = d;
                    best = c;
                }
            }
            if (best != null) {
                focusX = best.stairX;
                focusZ = best.stairZ;
            }
        }
        focusStart.setText(focusX + ", " + focusZ);
        focusNether.setText(Math.round(focusX / 8.0) + ", " + Math.round(focusZ / 8.0));
    }

    // ---- drag and gestures -----------------------------------------------------------

    /** Drags a window. A touch that does not move runs onTap, if there is one. */
    private final class DragTouch implements View.OnTouchListener {
        private final View target;
        private final WindowManager.LayoutParams lp;
        private final Runnable onTap;
        private int startX, startY;
        private float downX, downY;
        private boolean moved;

        DragTouch(View target, WindowManager.LayoutParams lp, Runnable onTap) {
            this.target = target;
            this.lp = lp;
            this.onTap = onTap;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = lp.x;
                    startY = lp.y;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (!moved && Math.hypot(dx, dy) > dp(8)) moved = true;
                    if (moved) moveTo(target, lp, startX + (int) dx, startY + (int) dy);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moved) {
                        Slots.savePos(BubbleService.this, posX, posY);
                    } else if (onTap != null) {
                        onTap.run();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    return true;
                default:
                    return false;
            }
        }
    }

    private void moveTo(View target, WindowManager.LayoutParams lp, int x, int y) {
        lp.x = clampX(x, target.getWidth());
        lp.y = clampY(y, target.getHeight());
        posX = lp.x;
        posY = lp.y;
        try {
            wm.updateViewLayout(target, lp);
        } catch (Exception ignored) {
            // window went away
        }
    }

    /**
     * The logo in the panel header: tap = minimize right away, three quick taps in a row = close (the icon counts
     * the same taps), hold = open the app, drag = move the window.
     */
    private final class LogoTouch implements View.OnTouchListener {
        private final View target;
        private final WindowManager.LayoutParams lp;
        private int startX, startY;
        private float downX, downY;
        private boolean moved, longFired;

        private final Runnable longPress = () -> {
            if (moved) return;
            longFired = true;
            buzz(true);
            openApp();
        };

        LogoTouch(View target, WindowManager.LayoutParams lp) {
            this.target = target;
            this.lp = lp;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = lp.x;
                    startY = lp.y;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    moved = false;
                    longFired = false;
                    handler.postDelayed(longPress, LONG_PRESS_MS);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (!moved && Math.hypot(dx, dy) > dp(8)) {
                        moved = true;
                        handler.removeCallbacks(longPress);
                    }
                    if (moved) moveTo(target, lp, startX + (int) dx, startY + (int) dy);
                    return true;
                case MotionEvent.ACTION_UP:
                    handler.removeCallbacks(longPress);
                    if (moved) {
                        Slots.savePos(BubbleService.this, posX, posY);
                    } else if (!longFired) {
                        if (countLogoTap() >= 3) stopSelf();
                        else collapse();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPress);
                    return true;
                default:
                    return false;
            }
        }
    }

    // ---- capture -------------------------------------------------------------

    private void capture() {
        if (capturing || panel == null) return;
        String[] slots = Slots.load(this);
        if (Slots.nextEmpty(slots) < 0) {
            flash(false, "All six are filled. Undo or Reset first.");
            return;
        }
        capturing = true;
        panel.getViewTreeObserver().addOnWindowFocusChangeListener(focusListener);
        panelLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try {
            wm.updateViewLayout(panel, panelLp);
        } catch (Exception e) {
            capturing = false;
            return;
        }
        handler.postDelayed(captureTimeout, 500);
    }

    private void cancelCapture() {
        if (!capturing) return;
        capturing = false;
        handler.removeCallbacks(captureTimeout);
        if (panel != null && panel.getViewTreeObserver().isAlive()) {
            panel.getViewTreeObserver().removeOnWindowFocusChangeListener(focusListener);
        }
    }

    private void finishCapture() {
        if (!capturing) return;
        capturing = false;
        handler.removeCallbacks(captureTimeout);
        if (panel == null) return;
        if (panel.getViewTreeObserver().isAlive()) {
            panel.getViewTreeObserver().removeOnWindowFocusChangeListener(focusListener);
        }
        String clip = readClipboard();
        panelLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try {
            wm.updateViewLayout(panel, panelLp);
        } catch (Exception ignored) {
            // window went away
        }
        handleClipboard(clip);
    }

    private String readClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return null;
            ClipData data = cm.getPrimaryClip();
            if (data == null || data.getItemCount() == 0) return null;
            CharSequence t = data.getItemAt(0).coerceToText(this);
            return t == null ? null : t.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private void handleClipboard(String clip) {
        if (clip == null || clip.trim().isEmpty()) {
            flash(false, "Clipboard empty or blocked.");
            return;
        }
        Optional<String> coord = Calculator.normalizeCoordinate(clip);
        if (!coord.isPresent()) {
            flash(false, "That is not a coordinate (x y z).");
            return;
        }
        String[] slots = Slots.load(this);
        int idx = Slots.nextEmpty(slots);
        if (idx < 0) {
            flash(false, "All six are filled. Undo or Reset first.");
            return;
        }
        if (idx > 0 && coord.get().equals(slots[idx - 1])) {
            flash(false, "Same as the last one.");
            return;
        }
        slots[idx] = coord.get();
        Slots.save(this, slots);
        buzz(true);
        refreshPanel();
        if (pasteBg != null) pasteBg.setColor(OK); // green until the delayed refresh restores the button
        handler.removeCallbacks(refreshRunnable);
        handler.postDelayed(refreshRunnable, 900);
    }

    private void flash(boolean ok, String message) {
        buzz(ok);
        if (pasteBg != null) pasteBg.setColor(ok ? OK : BAD);
        if (status != null) {
            status.setText(message);
            status.setTextColor(ok ? muted : WARN);
            status.setVisibility(View.VISIBLE);
        }
        handler.removeCallbacks(refreshRunnable);
        handler.postDelayed(refreshRunnable, 1600);
    }

    @SuppressWarnings("deprecation")
    private void buzz(boolean ok) {
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            long[] pattern = ok ? new long[]{0, 40} : new long[]{0, 60, 70, 60};
            v.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } catch (Exception ignored) {
            // vibration is a nice-to-have
        }
    }

    // ---- display -------------------------------------------------------------

    /** The calculation for the current slots and options. Repeated calls with the same input reuse the last result. */
    private Calculator.Result solveNow() {
        String[] slots = Slots.load(this);
        Calculator.Options o = Slots.options(this);
        String key = String.join("\u0001", slots) + "#" + o.v116 + o.ranked + o.village + "#" + o.spawn;
        if (key.equals(solveKey) && solveCache != null) return solveCache;
        List<String[]> pairs = new ArrayList<>();
        for (int i = 0; i + 1 < slots.length; i += 2) pairs.add(new String[]{slots[i], slots[i + 1]});
        solveCache = Calculator.solve(pairs, o);
        solveKey = key;
        return solveCache;
    }

    private void refreshPanel() {
        if (panel == null || state != State.PANEL) return;
        String[] slots = Slots.load(this);
        boolean v116 = Slots.v116(this), ranked = Slots.ranked(this);
        boolean village = Slots.grid(this) || ranked;

        styleOption(versionChip, v116 ? "1.16" : "1.21", false, false);
        styleOption(rankedChip, ranked ? "Ranked" : "Normal", ranked, false);
        styleOption(villageChip, village ? "Village" : "Random", village, ranked);

        for (int i = 0; i < Slots.COUNT; i++) {
            boolean filled = !slots[i].trim().isEmpty();
            GradientDrawable cb = new GradientDrawable();
            cb.setCornerRadius(dp(7));
            if (filled) {
                cb.setColor(solidAccent());
                chips[i].setTextColor(ctl(solidText()));
            } else {
                cb.setColor(fill(text, 0.06f));
                cb.setStroke(Math.max(1, dp(1)), withAlpha(text, outline(0.25f)));
                chips[i].setTextColor(ctl(muted));
            }
            chips[i].setBackground(cb);
        }

        int next = Slots.nextEmpty(slots);
        pasteBtn.setText(next < 0 ? "All six filled"
                : "Paste " + LABELS.charAt(next) + (next % 2 == 0 ? " (throw)" : " (eye)"));
        pasteBg.setColor(solidAccent());

        Calculator.Result r = solveNow();

        for (ResultRow row : rows) {
            row.setVisibility(View.GONE);
            row.setPick(false);
        }
        // tips can be turned off in the app; warnings always show
        String tip = "", warn = "";
        int tipColor = muted;
        if (r.status == Calculator.Status.OK) {
            Calculator.Line last = r.lines.get(r.lines.size() - 1);
            int n = Math.min(ROWS, r.candidates.size());
            for (int i = 0; i < n; i++) {
                Calculator.Candidate c = r.candidates.get(i);
                rows[i].bind(i, c, Math.hypot(c.stairX - last.x, c.stairZ - last.z));
            }
            if (n == 0) { // no model place fits, the calculator fell back to the raw crossing
                Calculator.Candidate raw = new Calculator.Candidate(r.snap.chunkX, r.snap.chunkZ, 1, 0, false, true);
                rows[0].bind(0, raw, r.distance);
                n = 1;
            }
            if (picking) {
                for (int i = 0; i < n; i++) rows[i].setPick(true);
            }
            if (r.behind) {
                warn = "The estimate is behind one of your throws. Check the entries.";
            } else if (r.single()) {
                tip = "One throw: about ±" + Math.round(r.spread) + " blocks along the line. "
                        + "Walk toward #1, then throw again from the side.";
                tipColor = WARN;
            } else if (r.uncertain()) {
                warn = "Uncertain, about ±" + Math.round(r.errorBlocks) + " blocks. Walk closer and throw again.";
            } else {
                tip = "Expected error about ±" + Math.round(r.errorBlocks) + " blocks.";
            }
            if (!r.notes.isEmpty()) warn = (warn.isEmpty() ? "" : warn + " ") + r.notes.get(0);
        } else if (r.status == Calculator.Status.NO_MATCH) {
            warn = "No place a stronghold can generate lines up with this. Check the coordinates.";
        } else if (!r.notes.isEmpty()) {
            warn = r.notes.get(0);
        } else {
            tip = "Throw an eye and copy where you stood (A), then copy where you stand under the eye (B).";
        }
        if (picking) {
            boolean any = false;
            for (ResultRow row : rows) if (row.getVisibility() == View.VISIBLE) any = true;
            if (any) {
                tip = "Tap the coordinates you want to focus on.";
                tipColor = accent;
            } else {
                warn = "Nothing to focus on yet. Add a throw first.";
            }
        }
        String msg = (tips ? tip : "");
        int color = tips ? tipColor : muted;
        if (!warn.isEmpty()) {
            msg = msg.isEmpty() ? warn : (picking ? tip + " " : "") + warn;
            color = WARN;
        }
        status.setText(msg);
        status.setTextColor(color);
        status.setVisibility(msg.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void undoLast() {
        String[] slots = Slots.load(this);
        int i = Slots.lastFilled(slots);
        if (i >= 0) {
            slots[i] = "";
            Slots.save(this, slots);
        }
        refreshPanel();
    }

    private void resetAll() {
        Slots.save(this, new String[Slots.COUNT]);
        refreshPanel();
    }

    private void openApp() {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra(MainActivity.EXTRA_SHOW_UI, true);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
    }
}
