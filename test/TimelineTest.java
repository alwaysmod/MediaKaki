package com.mediakaki;

public class TimelineTest {
    private static void check(Timeline t, long position, long duration, String what) {
        if (t.position != position || t.duration != duration) {
            throw new AssertionError(what + ": " + t.position + " of " + t.duration);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Timeline t = new Timeline();
        t.update("a", true, 5_000, 200_000);
        check(t, 5_000, 200_000, "as reported");
        t.update("a", false, -1, 200_000);
        check(t, 5_000, 200_000, "position gone on pause");
        t.update("a", false, -1, -1);
        check(t, 5_000, 200_000, "both gone on pause");
        t.update("a", true, 60_000, 200_000);
        check(t, 60_000, 200_000, "playing again");
        t.update("a", true, -1, 200_000);
        check(t, 0, 0, "no position while playing");
        t.update("a", false, -1, 200_000);
        check(t, 0, 0, "nothing to hold");

        t.update("a", true, 5_000, 200_000);
        t.update("b", false, -1, -1);
        check(t, 0, 0, "another song");
        t.update("a", false, -1, -1);
        check(t, 0, 0, "the old song's place is forgotten");

        t.update("a", true, 5_000, 0);
        check(t, 0, 0, "a stream without a length");
        t.update("a", false, 0, 200_000);
        check(t, 0, 200_000, "paused at the start");
        check(Timeline.untilNextSecond(5_000, 1) == 1010, "a whole second on");
        check(Timeline.untilNextSecond(5_900, 1) == 110, "to the next second");
        check(Timeline.untilNextSecond(5_500, 2) == 260, "at double speed");
        System.out.println("TimelineTest passed");
    }
}
