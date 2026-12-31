package com.mediakaki;

import android.app.KeyguardManager;
import android.app.Notification;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
import android.hardware.display.DisplayManager;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.Display;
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
    private WidgetState state;
    private final Map<MediaSession.Token, Player> watched = new HashMap<>();
    private final List<Player> players = new ArrayList<>();  // In the system's priority order.

    private SharedPreferences prefs;
    private Overlay widget;
    private MediaSessionManager sessions;
    private LyricsFinder finder;
    private Player current;
    private boolean connected;
    private boolean awake = true;  // Whether the widget can be seen: screen on and unlocked.
    private static MediaListener running;

    /**
     * One media session and what it last said. Asking the system each time would copy the cover
     * over from it each time.
     */
    private final class Player extends MediaController.Callback {
        final MediaController controller;
        final String app;
        final Timeline timeline = new Timeline();
        MediaMetadata metadata;
        PlaybackState playback;
        String name;  // The app's, with its icon; read when first shown.
        Drawable icon;
        Bitmap noticeArt;  // The cover in its notification, and whether that has been read.
        boolean noticeRead;

        Player(MediaController controller) {
            this.controller = controller;
            app = controller.getPackageName();
            controller.registerCallback(this, main);
            metadata = controller.getMetadata();
            playback = controller.getPlaybackState();
        }

        @Override public void onPlaybackStateChanged(PlaybackState s) {
            playback = s;
            soon();
        }

        @Override public void onMetadataChanged(MediaMetadata m) {
            metadata = m;
            soon();
        }

        @Override public void onSessionDestroyed() {
            metadata = null;
            playback = null;
            soon();
        }

        String song() {
            return title(metadata) + '\n' + artist(metadata);
        }

        void moveOn() {
            timeline.update(song(), rate(playback) != 0, position(playback), metadata == null ? 0
                    : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));
        }
    }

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
            current.moveOn();
            widget.setProgress(current.timeline.position, current.timeline.duration,
                    rate(current.playback));
            next();
        }
    };

    /** Ticks as the time shown changes: not while it stands still, nor without a progress line. */
    private void next() {
        float rate = rate(current.playback);
        if (awake && rate > 0 && current.timeline.duration > 0) {
            main.postDelayed(tick, Timeline.untilNextSecond(current.timeline.position, rate));
        }
    }

    private final DisplayManager.DisplayListener screen = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { }
        @Override public void onDisplayRemoved(int id) { }
        @Override public void onDisplayChanged(int id) {
            if (id != Display.DEFAULT_DISPLAY) return;
            widget.screenChanged();  // The new size may not be known yet at onConfigurationChanged.
            look();
        }
    };

    /** The lock screen covers the widget; unlocking changes nothing about the display. */
    private final BroadcastReceiver locking = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            look();
        }
    };

    private void look() {
        if (visible() == awake) return;
        awake = !awake;
        widget.setAwake(awake);
        refresh();
    }

    /** An always-on display counts as off: it does not show the widget. */
    private boolean visible() {
        Display d = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        int now = d == null ? Display.STATE_ON : d.getState();
        return now != Display.STATE_OFF && now != Display.STATE_DOZE
                && now != Display.STATE_DOZE_SUSPEND
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    /** Looks again, for when a permission may have been granted. */
    static void nudge() {
        if (running != null) running.refresh();
    }

    @Override
    public void onListenerConnected() {
        prefs = Settings.of(this);
        if (prefs.getBoolean(Settings.STOPPED, false)) {  // The system binds again after a restart.
            requestUnbind();
            return;
        }
        connected = true;
        running = this;
        widget = new Overlay(this, this);
        state = new WidgetState(prefs.getString(Settings.LAST, null));
        awake = visible();
        widget.setAwake(awake);
        IntentFilter locks = new IntentFilter(Intent.ACTION_SCREEN_ON);
        locks.addAction(Intent.ACTION_SCREEN_OFF);
        locks.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(locking, locks);
        getSystemService(DisplayManager.class).registerDisplayListener(screen, main);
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
        running = null;
        getSystemService(DisplayManager.class).unregisterDisplayListener(screen);
        unregisterReceiver(locking);
        sessions.removeOnActiveSessionsChangedListener(changed);
        prefs.unregisterOnSharedPreferenceChangeListener(settings);
        watch(new ArrayList<>());
        main.removeCallbacksAndMessages(null);
        finder.close();
        widget.hideNow();
        credit(null);
        Notice.remove(this);
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (connected) widget.screenChanged();
    }

    /** Some apps put the cover only in their notification, which may arrive after the track. */
    @Override
    public void onNotificationPosted(StatusBarNotification posted) {
        if (!connected) return;
        for (Player p : players) {
            if (p.app.equals(posted.getPackageName())) p.noticeRead = false;
        }
        if (current != null && posted.getPackageName().equals(current.app)
                && art(current.metadata) == null) {
            soon();
        }
    }

    /** Once for changes that come together, such as a new track and its state. */
    private void soon() {
        main.removeCallbacks(later);
        main.post(later);
    }

    private void watch(List<MediaController> active) {
        Map<MediaSession.Token, Player> before = new HashMap<>(watched);
        watched.clear();
        players.clear();
        if (active != null) {
            for (MediaController c : active) {
                Player p = before.remove(c.getSessionToken());
                if (p == null) p = new Player(c);
                watched.put(c.getSessionToken(), p);
                players.add(p);
                Settings.see(prefs, p.app);
            }
        }
        for (Player gone : before.values()) gone.controller.unregisterCallback(gone);
        if (connected) refresh();
    }

    private void refresh() {
        if (!connected) return;
        List<WidgetState.Session> list = new ArrayList<>();
        Map<WidgetState.Session, Player> of = new HashMap<>();
        for (Player p : players) {
            if (!Settings.shows(prefs, p.app) || title(p.metadata).isEmpty()) continue;
            WidgetState.Session session =
                    new WidgetState.Session(p.app, p.song(), playing(p.playback));
            list.add(session);
            of.put(session, p);
        }
        current = of.get(state.update(list));
        String last = state.lastPlayed();
        if (last != null && !last.equals(prefs.getString(Settings.LAST, null))) {
            prefs.edit().putString(Settings.LAST, last).apply();
        }

        main.removeCallbacks(later);
        main.removeCallbacks(tick);
        boolean wanted = current != null && prefs.getBoolean(Settings.SHOW, true)
                && android.provider.Settings.canDrawOverlays(this);
        if (!awake) {
            // Nothing can be seen, so nothing is drawn or looked up until it can. Only the place
            // is noted: live radio stops saying where it was once paused. A widget no longer
            // wanted goes at once, not as a last glimpse on unlocking.
            if (current != null) current.moveOn();
            if (!wanted) {
                widget.hideNow();
                credit(null);
            }
            return;
        }

        if (!wanted) {
            widget.hide();
            credit(null);
            return;
        }
        try {
            widget.show();
            widget.update(track(current));
        } catch (RuntimeException e) {
            Log.w("MediaKaki", "Could not show the widget", e);
            return;
        }
        next();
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

    /** How fast the song is moving: not at all while it is paused or loading. */
    private static float rate(PlaybackState s) {
        return s != null && s.getState() == PlaybackState.STATE_PLAYING ? s.getPlaybackSpeed() : 0;
    }

    /** Below 0 if the app does not say. */
    private static long position(PlaybackState s) {
        if (s == null || s.getPosition() < 0) return -1;
        long position = s.getPosition();
        if (rate(s) != 0 && s.getLastPositionUpdateTime() > 0) {
            position += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime())
                    * s.getPlaybackSpeed());
        }
        return Math.max(0, position);
    }

    private Overlay.Track track(Player p) {
        MediaMetadata m = p.metadata;
        p.moveOn();
        Overlay.Track t = new Overlay.Track();
        t.title = title(m);
        t.artist = artist(m);
        t.playing = playing(p.playback);
        t.position = p.timeline.position;
        t.duration = p.timeline.duration;
        t.rate = rate(p.playback);
        if (p.name == null) describe(p);
        t.source = p.name;
        t.icon = p.icon;
        if (RADIOKAKI.equals(p.app)) {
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
            LyricsStore.Found found = finder.get(t.title, t.artist, t.duration);
            if (found != null) {
                t.lyrics = found.lyrics;
                source = found.source;
            }
        }
        credit(source == null ? null : "Lyrics for \u201c" + t.title + "\u201d via " + source);
        t.art = art(m);
        if (t.art == null) {
            if (!p.noticeRead) {
                p.noticeArt = notificationArt(p.app);
                p.noticeRead = true;
            }
            t.art = p.noticeArt;
        }
        if (t.art == null && t.icon != null) t.art = draw(t.icon);
        return t;
    }

    private void describe(Player p) {
        PackageManager packages = getPackageManager();
        try {
            ApplicationInfo info = packages.getApplicationInfo(p.app, 0);
            p.icon = packages.getApplicationIcon(info);
            p.name = packages.getApplicationLabel(info).toString();
        } catch (PackageManager.NameNotFoundException e) {
            p.name = p.app;
        }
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
        if (playing(current.playback)) current.controller.getTransportControls().pause();
        else current.controller.getTransportControls().play();
    }

    @Override
    public void skip(int step) {
        if (current == null) return;
        if (step > 0) current.controller.getTransportControls().skipToNext();
        else current.controller.getTransportControls().skipToPrevious();
    }

    @Override
    public void openApp() {
        if (current == null) return;
        Intent app = getPackageManager().getLaunchIntentForPackage(current.app);
        if (app == null) return;
        try {
            // Allowed from the background because the app may draw over others.
            startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Log.w("MediaKaki", "Could not open " + current.app, e);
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
