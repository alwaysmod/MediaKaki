package com.mediakaki;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Follows what other apps are playing and drives the widget. Notification access is what lets an
 * app see their media sessions. The system keeps this service running, also after a restart.
 */
public class MediaListener extends NotificationListenerService implements Overlay.Host {
    private static final String RADIOKAKI = "com.radiokaki";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final WidgetState state = new WidgetState();
    private final Map<MediaController, MediaController.Callback> watched = new HashMap<>();
    private final List<MediaController> controllers = new ArrayList<>();

    private SharedPreferences prefs;
    private Overlay widget;
    private MediaSessionManager sessions;
    private LyricsFinder finder;
    private MediaController current;
    private boolean connected;

    private final MediaSessionManager.OnActiveSessionsChangedListener changed = this::watch;
    private final SharedPreferences.OnSharedPreferenceChangeListener settings = (p, key) -> {
        if (Settings.STOPPED.equals(key) && p.getBoolean(Settings.STOPPED, false)) {
            disconnect();
            requestUnbind();
            return;
        }
        if (Settings.LEFT.equals(key) || "x".equals(key) && !p.contains("x")) {
            widget.settle();
        }
        if (Settings.ANIMATE.equals(key)) {
            widget.setAnimations(p.getBoolean(key, true));
        }
        if (Settings.LYRICS.equals(key)) refresh();
        if (Settings.SHOW.equals(key)) {
            Notice.post(this);
            refresh();
        } else if (key != null && key.startsWith("app:")) {
            refresh();
        }
    };
    private final Runnable later = this::refresh;
    // This service is what is always running, so it looks for updates. The updater itself keeps
    // that to once a day; asking hourly also retries after a failure.
    private final Runnable updates = new Runnable() {
        @Override public void run() {
            Updater.of(MediaListener.this).check(false);
            main.postDelayed(this, 60 * 60 * 1000);
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (current == null || !widget.isShown()) return;
            PlaybackState playback = current.getPlaybackState();
            widget.setProgress(position(current.getMetadata(), playback),
                    duration(current.getMetadata()));
            main.postDelayed(this, 500);
        }
    };

    @Override
    public void onListenerConnected() {
        prefs = Settings.of(this);
        if (prefs.getBoolean(Settings.STOPPED, false)) {  // The system binds again after a restart.
            requestUnbind();
            return;
        }
        connected = true;
        widget = new Overlay(this, this);
        finder = new LyricsFinder(this, this::refresh);
        prefs.registerOnSharedPreferenceChangeListener(settings);
        sessions = getSystemService(MediaSessionManager.class);
        ComponentName me = new ComponentName(this, MediaListener.class);
        sessions.addOnActiveSessionsChangedListener(changed, me, main);
        watch(sessions.getActiveSessions(me));
        Notice.post(this);
        main.postDelayed(updates, 60_000);  // Give the network time after a start.
    }

    @Override
    public void onListenerDisconnected() {
        disconnect();
    }

    @Override
    public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void disconnect() {
        if (!connected) return;
        connected = false;
        sessions.removeOnActiveSessionsChangedListener(changed);
        prefs.unregisterOnSharedPreferenceChangeListener(settings);
        watch(new ArrayList<>());
        main.removeCallbacksAndMessages(null);
        finder.close();
        widget.hideNow();
        Notice.remove(this);
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (connected) widget.settle();
    }

    /** Some apps put the cover only in their notification, which may arrive after the track. */
    @Override
    public void onNotificationPosted(StatusBarNotification posted) {
        if (connected && current != null && posted.getPackageName().equals(current.getPackageName())
                && art(current.getMetadata()) == null) {
            main.post(later);
        }
    }

    private void watch(List<MediaController> active) {
        for (Map.Entry<MediaController, MediaController.Callback> e : watched.entrySet()) {
            e.getKey().unregisterCallback(e.getValue());
        }
        watched.clear();
        controllers.clear();
        if (active != null) controllers.addAll(active);
        for (MediaController c : controllers) {
            MediaController.Callback callback = new MediaController.Callback() {
                @Override public void onPlaybackStateChanged(PlaybackState s) { refresh(); }
                @Override public void onMetadataChanged(MediaMetadata m) { refresh(); }
                @Override public void onSessionDestroyed() { refresh(); }
            };
            c.registerCallback(callback, main);
            watched.put(c, callback);
            Settings.see(prefs, c.getPackageName());
        }
        if (connected) refresh();
    }

    private void refresh() {
        if (!connected) return;
        List<WidgetState.Session> list = new ArrayList<>();
        Map<WidgetState.Session, MediaController> of = new HashMap<>();
        for (MediaController c : controllers) {
            if (!Settings.shows(prefs, c.getPackageName())) continue;
            String title = title(c.getMetadata());
            if (title.isEmpty()) continue;
            WidgetState.Session s = new WidgetState.Session(c.getPackageName(),
                    title + '\n' + artist(c.getMetadata()), playing(c.getPlaybackState()));
            list.add(s);
            of.put(s, c);
        }
        current = of.get(state.update(list));

        main.removeCallbacks(later);
        main.removeCallbacks(tick);

        if (current == null || !prefs.getBoolean(Settings.SHOW, true)
                || !android.provider.Settings.canDrawOverlays(this)) {
            widget.hide();
            return;
        }
        try {
            widget.show();
            widget.update(track(current));
        } catch (RuntimeException e) {
            Log.w("MediaKaki", "Could not show the widget", e);
            return;
        }
        if (playing(current.getPlaybackState())) tick.run();
    }

    // Reading a session

    private static boolean playing(PlaybackState s) {
        if (s == null) return false;
        switch (s.getState()) {
            case PlaybackState.STATE_PLAYING:
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING:
            case PlaybackState.STATE_FAST_FORWARDING:
            case PlaybackState.STATE_REWINDING:
            case PlaybackState.STATE_SKIPPING_TO_NEXT:
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS:
            case PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM:
                return true;
            default:
                return false;
        }
    }

    private static String first(MediaMetadata m, String... keys) {
        if (m == null) return "";
        for (String key : keys) {
            CharSequence value = m.getText(key);
            if (value != null && value.length() > 0) return value.toString();
        }
        return "";
    }

    private static String title(MediaMetadata m) {
        return first(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
    }

    private static String artist(MediaMetadata m) {
        return first(m, MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
    }

    private static Bitmap art(MediaMetadata m) {
        if (m == null) return null;
        for (String key : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART,
                MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(key);
            if (b != null) return b;
        }
        return null;
    }

    /** RadioKaki streams live and reports the song's clock time instead. */
    private static long duration(MediaMetadata m) {
        if (m == null) return 0;
        long d = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        return d > 0 ? d : m.getLong("com.radiokaki.DURATION");
    }

    private static long position(MediaMetadata m, PlaybackState s) {
        long start = m == null ? 0 : m.getLong("com.radiokaki.START");
        if (start > 0) return System.currentTimeMillis() - start;
        if (s == null || s.getPosition() < 0) return 0;
        long position = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0) {
            position += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime())
                    * s.getPlaybackSpeed());
        }
        return position;
    }

    private Overlay.Track track(MediaController c) {
        MediaMetadata m = c.getMetadata();
        PlaybackState s = c.getPlaybackState();
        String app = c.getPackageName();
        Overlay.Track t = new Overlay.Track();
        t.title = title(m);
        t.artist = artist(m);
        t.playing = playing(s);
        t.position = position(m, s);
        t.duration = duration(m);
        // Without a position there is no progress to draw.
        if (s == null || (s.getPosition() < 0 && m.getLong("com.radiokaki.START") <= 0)) {
            t.duration = 0;
        }
        PackageManager packages = getPackageManager();
        try {
            ApplicationInfo info = packages.getApplicationInfo(app, 0);
            t.source = packages.getApplicationLabel(info).toString();
            t.icon = packages.getApplicationIcon(info);
        } catch (PackageManager.NameNotFoundException e) {
            t.source = app;
        }
        if (RADIOKAKI.equals(app)) {
            // The album field carries the station's name.
            String station = first(m, MediaMetadata.METADATA_KEY_ALBUM);
            if (!station.isEmpty()) t.source = station;
            // It sends the station's name and logo until it knows the song.
            t.placeholder = !station.isEmpty() && station.equals(t.title);
        }
        t.lyricsOn = prefs.getBoolean(Settings.LYRICS, false);
        String source = null;
        // Without a length there is no telling which copy fits, nor where the song is.
        if (t.lyricsOn && t.duration > 0 && !t.placeholder) {
            LyricsFinder.Result found = finder.get(t.title, t.artist, t.duration);
            if (found != null) {
                t.lyrics = found.lyrics;
                source = found.source;
            }
        }
        credit(source == null ? null : "Lyrics for \u201c" + t.title + "\u201d via " + source);
        t.art = art(m);
        if (t.art == null) t.art = notificationArt(app);
        if (t.art == null && t.icon != null) t.art = draw(t.icon);
        return t;
    }

    private void credit(String line) {
        if (java.util.Objects.equals(line, prefs.getString(Settings.LYRICS_CREDIT, null))) return;
        prefs.edit().putString(Settings.LYRICS_CREDIT, line).apply();
    }

    private Bitmap notificationArt(String app) {
        try {
            for (StatusBarNotification n : getActiveNotifications()) {
                if (!n.getPackageName().equals(app)) continue;
                Icon large = n.getNotification().getLargeIcon();
                if (large == null || !n.getNotification().extras
                        .containsKey(Notification.EXTRA_MEDIA_SESSION)) {
                    continue;
                }
                Drawable d = large.loadDrawable(this);
                if (d != null) return draw(d);
            }
        } catch (RuntimeException e) {
            Log.w("MediaKaki", "Could not read the notification", e);
        }
        return null;
    }

    private Bitmap lastDrawn;
    private Object lastSource;

    /** Keeps the same bitmap for the same picture, so the disc is not redrawn every update. */
    private Bitmap draw(Drawable d) {
        if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
        Object key = d.getConstantState() != null ? d.getConstantState() : d;
        if (key == lastSource) return lastDrawn;
        Bitmap b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 512, 512);
        d.draw(new Canvas(b));
        lastSource = key;
        lastDrawn = b;
        return b;
    }

    // The widget's controls

    @Override
    public void toggle() {
        if (current == null) return;
        if (playing(current.getPlaybackState())) current.getTransportControls().pause();
        else current.getTransportControls().play();
    }

    @Override
    public void skip(int step) {
        if (current == null) return;
        if (step > 0) current.getTransportControls().skipToNext();
        else current.getTransportControls().skipToPrevious();
    }

    @Override
    public void openApp() {
        if (current == null) return;
        Intent app = getPackageManager().getLaunchIntentForPackage(current.getPackageName());
        if (app == null) return;
        try {
            // Allowed from the background because the app may draw over others.
            startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Log.w("MediaKaki", "Could not open " + current.getPackageName(), e);
        }
    }

    @Override
    public void toggleLyrics() {
        prefs.edit().putBoolean(Settings.LYRICS, !prefs.getBoolean(Settings.LYRICS, false)).apply();
    }

    @Override
    public void close() {
        Toast.makeText(this, "Widget hidden. Show it again from the notification.",
                Toast.LENGTH_LONG).show();
        prefs.edit().putBoolean(Settings.SHOW, false).apply();
    }

    /** Whether the user has granted notification access. */
    static boolean allowed(Context context) {
        String listeners = android.provider.Settings.Secure.getString(
                context.getContentResolver(), "enabled_notification_listeners");
        if (listeners == null) return false;
        ComponentName me = new ComponentName(context, MediaListener.class);
        for (String name : listeners.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(name))) return true;
        }
        return false;
    }
}
