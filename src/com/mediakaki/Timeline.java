package com.mediakaki;

/**
 * Where the song is and how long it lasts, as its app reports them. Live radio stops reporting
 * while paused: then the last known place is held. Plain Java, so it is tested on the host.
 */
final class Timeline {
    long position, duration;  // Milliseconds; the duration is 0 while either is unknown.
    private String song = "";

    /** A position below 0 or a duration not above 0 is unknown. */
    void update(String song, boolean playing, long position, long duration) {
        if (position >= 0 && duration > 0) {
            this.position = position;
            this.duration = duration;
        } else if (playing || !song.equals(this.song)) {
            this.position = this.duration = 0;
        }
        this.song = song;
    }

    /** Time until the position shown, in whole seconds, changes; a moment over, to be past it. */
    static long untilNextSecond(long position, float rate) {
        return (long) ((1000 - position % 1000) / rate) + 10;
    }
}
