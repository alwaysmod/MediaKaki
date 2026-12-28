package com.mediakaki;

import java.util.List;

/**
 * Which player the widget follows and whether it shows. Plain Java, so it is tested on the host.
 * Times are milliseconds on any clock that only goes forward.
 */
final class WidgetState {
    static final long PAUSE_HIDE_MS = 60_000;

    /** A media session of a chosen app that has a track. Listed in the system's priority order. */
    /** The window's left edge when it sits against a side of the screen. */
    static int sideX(boolean left, int screen, int width, int leftGap, int rightGap) {
        return left ? leftGap : Math.max(0, screen - width - rightGap);
    }

    static final class Session {
        final String app, track;
        final boolean playing;

        Session(String app, String track, boolean playing) {
            this.app = app;
            this.track = track;
            this.playing = playing;
        }
    }

    private Session current;
    private String lastPlayed;  // The app that played most recently.
    private long pausedAt;

    /** Call whenever the sessions change. Returns the one to show, or null. */
    Session update(List<Session> sessions, long now) {
        Session chosen = null;
        for (Session s : sessions) {
            if (s.playing) {
                // Stay with the one already shown if it is one of several playing.
                if (chosen == null || s.app.equals(lastPlayed)) chosen = s;
            }
        }
        if (chosen == null) {
            for (Session s : sessions) {
                if (s.app.equals(lastPlayed)) {
                    chosen = s;
                    break;
                }
            }
        }
        if (chosen != null) {
            boolean same = current != null && current.app.equals(chosen.app);
            if (chosen.playing) {
                lastPlayed = chosen.app;
            } else if (!same || current.playing) {
                pausedAt = now;
            }
        }
        current = chosen;
        return chosen;
    }

    boolean visible(long now) {
        if (current == null) return false;
        return current.playing || now - pausedAt < PAUSE_HIDE_MS;
    }

    /** How long until visible() may change by itself, or -1 if it will not. */
    long nextChange(long now) {
        long next = -1;
        if (current != null && !current.playing) {
            long hide = pausedAt + PAUSE_HIDE_MS - now;
            if (hide > 0) next = hide;
        }
        return next;
    }
}
