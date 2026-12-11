package com.stronghold.triangulator;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.Arrays;

/** The six coordinate slots (A to F), stored as a JSON array so the app, the page and the bubble share them. */
final class Slots {

    static final String KEY = "slots";
    static final int COUNT = 6;
    private static final String PREFS = "stronghold";

    private Slots() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String[] load(Context c) {
        String[] s = new String[COUNT];
        Arrays.fill(s, "");
        try {
            JSONArray a = new JSONArray(prefs(c).getString(KEY, "[]"));
            for (int i = 0; i < COUNT && i < a.length(); i++) s[i] = a.optString(i, "");
        } catch (JSONException ignored) {
            // corrupt value: start empty
        }
        return s;
    }

    static void save(Context c, String[] s) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < COUNT; i++) a.put(i < s.length && s[i] != null ? s[i] : "");
        prefs(c).edit().putString(KEY, a.toString()).apply();
    }

    static String json(Context c) {
        return prefs(c).getString(KEY, "[]");
    }

    static void saveJson(Context c, String json) {
        try {
            new JSONArray(json);
        } catch (JSONException e) {
            return;
        }
        prefs(c).edit().putString(KEY, json).apply();
    }

    // ---- settings: calculator options, floating window look and position ----

    static final String KEY_V116 = "v116";        // true: 1.16 village grid, false: 1.18.30+ grid
    static final String KEY_RANKED = "ranked";    // true: stronghold within 1200 blocks of spawn, village grid forced on
    static final String KEY_GRID = "grid";        // village on/off; false: strongholds can be anywhere
    static final String KEY_SPAWN = "spawn";      // optional "x z" of the world spawn
    static final String KEY_OPACITY = "opacity";  // floating window background, percent
    static final String KEY_TEXTOP = "textop";    // floating window table text, percent
    static final String KEY_SIZE = "size";        // floating window, percent
    static final String KEY_ICONOP = "iconop";    // minimized icon opacity, percent
    static final String KEY_TIPS = "tips";        // show hints in the floating window (warnings always show)
    static final String KEY_ICON = "iconsize";    // minimized icon, percent
    static final String KEY_BG = "bgcolor";       // 0xRRGGBB
    static final String KEY_ACCENT = "accent";    // 0xRRGGBB
    static final String KEY_MODE = "mode";        // old single setting (0 = 1.18+, 1 = 1.16 ranked), only read to migrate
    static final String KEY_POSX = "posx";
    static final String KEY_POSY = "posy";
    static final int OPACITY_MIN = 0, OPACITY_MAX = 100, OPACITY_DEFAULT = 60;
    static final int TEXTOP_MIN = 0, TEXTOP_MAX = 100, TEXTOP_DEFAULT = 100;
    static final int SIZE_MIN = 10, SIZE_MAX = 300, SIZE_DEFAULT = 100;
    static final int ICON_MIN = 10, ICON_MAX = 300, ICON_DEFAULT = 100;
    static final int ICONOP_MIN = 0, ICONOP_MAX = 100, ICONOP_DEFAULT = 85;
    static final int BG_DEFAULT = 0x121A21, ACCENT_DEFAULT = 0x5EEAD4;

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Settings saved by the earlier single "mode" option move over once: mode 1 meant 1.16 and ranked. */
    private static boolean oldRanked(SharedPreferences p) {
        return !p.contains(KEY_RANKED) && p.getInt(KEY_MODE, 0) == 1;
    }

    static boolean v116(Context c) {
        SharedPreferences p = prefs(c);
        if (p.contains(KEY_V116)) return p.getBoolean(KEY_V116, false);
        return p.getInt(KEY_MODE, 0) == 1;
    }

    static boolean ranked(Context c) {
        SharedPreferences p = prefs(c);
        return p.contains(KEY_RANKED) ? p.getBoolean(KEY_RANKED, false) : oldRanked(p);
    }

    static void setV116(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_V116, on).putBoolean(KEY_RANKED, ranked(c)).apply();
    }

    static void setRanked(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_V116, v116(c)).putBoolean(KEY_RANKED, on).apply();
    }

    static void setGrid(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_GRID, on).apply();
    }

    static String spawn(Context c) {
        return prefs(c).getString(KEY_SPAWN, "");
    }

    /** The village option as stored. Ranked always counts as village on, see Calculator.Options. */
    static boolean grid(Context c) {
        return prefs(c).getBoolean(KEY_GRID, true);
    }

    static Calculator.Options options(Context c) {
        return new Calculator.Options(v116(c), ranked(c), grid(c), spawn(c));
    }

    static int opacity(Context c) {
        return clamp(prefs(c).getInt(KEY_OPACITY, OPACITY_DEFAULT), OPACITY_MIN, OPACITY_MAX);
    }

    static int textOpacity(Context c) {
        return clamp(prefs(c).getInt(KEY_TEXTOP, TEXTOP_DEFAULT), TEXTOP_MIN, TEXTOP_MAX);
    }

    static int size(Context c) {
        return clamp(prefs(c).getInt(KEY_SIZE, SIZE_DEFAULT), SIZE_MIN, SIZE_MAX);
    }

    static int iconSize(Context c) {
        return clamp(prefs(c).getInt(KEY_ICON, ICON_DEFAULT), ICON_MIN, ICON_MAX);
    }

    static int iconOpacity(Context c) {
        return clamp(prefs(c).getInt(KEY_ICONOP, ICONOP_DEFAULT), ICONOP_MIN, ICONOP_MAX);
    }

    static boolean tips(Context c) {
        return prefs(c).getBoolean(KEY_TIPS, true);
    }

    static int bgColor(Context c) {
        return prefs(c).getInt(KEY_BG, BG_DEFAULT) & 0xFFFFFF;
    }

    static int accentColor(Context c) {
        return prefs(c).getInt(KEY_ACCENT, ACCENT_DEFAULT) & 0xFFFFFF;
    }

    /** Position of the floating window (top-left, pixels), or -1 when never moved. */
    static int posX(Context c) {
        return prefs(c).getInt(KEY_POSX, -1);
    }

    static int posY(Context c) {
        return prefs(c).getInt(KEY_POSY, -1);
    }

    static void savePos(Context c, int x, int y) {
        prefs(c).edit().putInt(KEY_POSX, x).putInt(KEY_POSY, y).apply();
    }

    /** True for keys the page edits as settings (not the window position). */
    static boolean isSettingKey(String key) {
        return KEY_V116.equals(key) || KEY_RANKED.equals(key) || KEY_GRID.equals(key) || KEY_SPAWN.equals(key)
                || KEY_OPACITY.equals(key) || KEY_TEXTOP.equals(key) || KEY_SIZE.equals(key)
                || KEY_ICON.equals(key) || KEY_ICONOP.equals(key) || KEY_TIPS.equals(key) || KEY_BG.equals(key) || KEY_ACCENT.equals(key);
    }

    private static String hex(int rgb) {
        return String.format(java.util.Locale.US, "#%06x", rgb & 0xFFFFFF);
    }

    /** "#rrggbb" to 0xRRGGBB, or the fallback when the text is not a colour. */
    private static int parseColor(String s, int fallback) {
        if (s == null) return fallback;
        String t = s.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (t.length() != 6) return fallback;
        try {
            return Integer.parseInt(t, 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static String settingsJson(Context c) {
        try {
            return new org.json.JSONObject()
                    .put("v116", v116(c)).put("ranked", ranked(c)).put("village", grid(c)).put("spawn", spawn(c))
                    .put("opacity", opacity(c)).put("textOpacity", textOpacity(c))
                    .put("size", size(c)).put("iconSize", iconSize(c))
                    .put("iconOpacity", iconOpacity(c)).put("tips", tips(c))
                    .put("bg", hex(bgColor(c))).put("accent", hex(accentColor(c))).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    static void saveSettingsJson(Context c, String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            prefs(c).edit()
                    .putBoolean(KEY_V116, o.optBoolean("v116", false))
                    .putBoolean(KEY_RANKED, o.optBoolean("ranked", false))
                    .putBoolean(KEY_GRID, o.optBoolean("village", true))
                    .putString(KEY_SPAWN, o.optString("spawn", ""))
                    .putInt(KEY_OPACITY, clamp(o.optInt("opacity", OPACITY_DEFAULT), OPACITY_MIN, OPACITY_MAX))
                    .putInt(KEY_TEXTOP, clamp(o.optInt("textOpacity", TEXTOP_DEFAULT), TEXTOP_MIN, TEXTOP_MAX))
                    .putInt(KEY_SIZE, clamp(o.optInt("size", SIZE_DEFAULT), SIZE_MIN, SIZE_MAX))
                    .putInt(KEY_ICON, clamp(o.optInt("iconSize", ICON_DEFAULT), ICON_MIN, ICON_MAX))
                    .putInt(KEY_ICONOP, clamp(o.optInt("iconOpacity", ICONOP_DEFAULT), ICONOP_MIN, ICONOP_MAX))
                    .putBoolean(KEY_TIPS, o.optBoolean("tips", true))
                    .putInt(KEY_BG, parseColor(o.optString("bg", ""), BG_DEFAULT))
                    .putInt(KEY_ACCENT, parseColor(o.optString("accent", ""), ACCENT_DEFAULT))
                    .apply();
        } catch (JSONException ignored) {
            // bad value: keep what is stored
        }
    }

    static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }

    static int nextEmpty(String[] s) {
        for (int i = 0; i < s.length; i++) if (isEmpty(s[i])) return i;
        return -1;
    }

    static int lastFilled(String[] s) {
        for (int i = s.length - 1; i >= 0; i--) if (!isEmpty(s[i])) return i;
        return -1;
    }
}
