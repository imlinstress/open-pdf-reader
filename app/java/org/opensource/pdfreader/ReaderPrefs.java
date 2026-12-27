package org.opensource.pdfreader;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Small private preference store for theme, night mode and per-document bookmarks. */
final class ReaderPrefs {
    private static final String FILE = "pdf_reader_prefs";
    private static final String KEY_THEME = "theme_mode";
    private static final String KEY_NIGHT = "night_mode";
    private static final String KEY_BOOKMARK_PREFIX = "bookmarks_";

    private ReaderPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static String themeMode(Context ctx) {
        String m = prefs(ctx).getString(KEY_THEME, "system");
        return "system".equals(m) || "light".equals(m) || "dark".equals(m) ? m : "system";
    }

    static void setThemeMode(Context ctx, String mode) {
        prefs(ctx).edit().putString(KEY_THEME, mode).apply();
    }

    static boolean nightMode(Context ctx) {
        return prefs(ctx).getBoolean(KEY_NIGHT, false);
    }

    static void setNightMode(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_NIGHT, on).apply();
    }

    private static String docKey(String uriString) {
        return KEY_BOOKMARK_PREFIX + Integer.toHexString(uriString.hashCode());
    }

    static Set<Integer> bookmarks(Context ctx, String uriString) {
        Set<String> raw = prefs(ctx).getStringSet(docKey(uriString), new HashSet<String>());
        Set<Integer> pages = new HashSet<Integer>();
        if (raw != null) {
            for (String s : raw) {
                try {
                    pages.add(Integer.parseInt(s));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return pages;
    }

    static boolean isBookmarked(Context ctx, String uriString, int pageIndex) {
        return bookmarks(ctx, uriString).contains(pageIndex);
    }

    static void setBookmarked(Context ctx, String uriString, int pageIndex, boolean on) {
        Set<Integer> pages = bookmarks(ctx, uriString);
        if (on) {
            pages.add(pageIndex);
        } else {
            pages.remove(pageIndex);
        }
        Set<String> raw = new HashSet<String>();
        for (Integer p : pages) raw.add(String.valueOf(p));
        prefs(ctx).edit().putStringSet(docKey(uriString), raw).apply();
    }
}
