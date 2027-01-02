package com.mediakaki;

import java.util.List;

/**
 * Which player the widget follows. Plain Java, so it is tested on the host.
 */
final class WidgetState {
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

    private String lastPlayed;  // The app that played most recently.

    WidgetState() {
        this(null);
    }

    /** With the app that had played last, before a restart. */
    WidgetState(String lastPlayed) {
        this.lastPlayed = lastPlayed;
    }

    String lastPlayed() {
        return lastPlayed;
    }

    /** Call whenever the sessions change. Returns the one to show, playing or paused, or null. */
    Session update(List<Session> sessions) {
        Session chosen = null;
        for (Session s : sessions) {
            if (s.playing) {
                // Stay with the app already shown if it is one of several playing; if it has
                // several itself, the first is the one.
                if (chosen == null || s.app.equals(lastPlayed) && !chosen.app.equals(lastPlayed)) {
                    chosen = s;
                }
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
        if (chosen != null && chosen.playing) lastPlayed = chosen.app;
        return chosen;
    }
}
