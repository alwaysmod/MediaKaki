package com.mediakaki;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What the user chose. */
final class Settings {
    static final String SHOW = "show";
    /** Whether the widget moves, apart from long titles; yes unless chosen. */
    static final String ANIMATE = "animate";
    /** Which side of the screen the widget sits on; right unless chosen. */
    static final String LEFT = "left";
    /** Whether lyrics are wanted; no unless chosen, as looking them up names the song. */
    static final String LYRICS = "lyrics";
    /** Where the lyrics showing came from, for the app's screen. */
    static final String LYRICS_CREDIT = "lyrics_credit";
    /** Stopped from the app, until it is next opened. */
    static final String STOPPED = "stopped";

    /** The app that played last, so that it comes back paused after an update or restart. */
    static final String LAST = "last";

    /** On unless switched off. */
    static final List<String> DEFAULT_APPS = Arrays.asList(
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.apple.android.music",
            "com.radiokaki");

    static SharedPreferences of(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static boolean shows(SharedPreferences p, String app) {
        return p.getBoolean("app:" + app, DEFAULT_APPS.contains(app));
    }

    static void setShows(SharedPreferences p, String app, boolean on) {
        p.edit().putBoolean("app:" + app, on).apply();
    }

    /** Apps that have had a media session, so that they can be listed. */
    static Set<String> seen(SharedPreferences p) {
        return p.getStringSet("seen", new HashSet<>());
    }

    static void see(SharedPreferences p, String app) {
        Set<String> seen = seen(p);
        if (seen.contains(app)) return;
        Set<String> more = new HashSet<>(seen);
        more.add(app);
        p.edit().putStringSet("seen", more).apply();
    }

    /** Also drops a dragged place across the screen, keeping the height and size. */
    static void setLeft(SharedPreferences p, boolean left) {
        p.edit().putBoolean(LEFT, left).remove("x").apply();
    }

    static void forgetPosition(SharedPreferences.Editor edit) {
        edit.remove("x").remove("y").remove("width").remove("height");
    }
}
