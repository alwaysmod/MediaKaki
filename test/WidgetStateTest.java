package com.mediakaki;

import java.util.Arrays;
import java.util.Collections;

public final class WidgetStateTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static WidgetState.Session s(String app, String track, boolean playing) {
        return new WidgetState.Session(app, track, playing);
    }

    public static void main(String[] args) {
        WidgetState w = new WidgetState();
        check(w.update(Collections.emptyList(), 0) == null && !w.visible(0), "nothing loaded");
        check(w.update(Arrays.asList(s("spotify", "a", false)), 0) == null,
                "a paused session that never played stays hidden");

        check(w.update(Arrays.asList(s("spotify", "a", true)), 1000).app.equals("spotify"), "play");
        check(w.visible(1000) && w.nextChange(1000) == -1, "shown while playing");

        w.update(Arrays.asList(s("spotify", "a", false)), 2000);
        check(w.visible(61_999) && !w.visible(62_000), "hides a minute after pausing");
        check(w.nextChange(2000) == 60_000, "wakes to hide");
        w.update(Arrays.asList(s("spotify", "a", false)), 30_000);
        check(!w.visible(62_000), "repeat updates do not restart the pause timer");

        w.update(Arrays.asList(s("spotify", "a", true)), 70_000);
        check(w.visible(70_000), "back on play");

        check(w.update(Arrays.asList(s("radio", "x", true), s("spotify", "a", true)), 120_000)
                .app.equals("spotify"), "stays with the shown app when two play");
        check(w.update(Arrays.asList(s("radio", "x", true), s("spotify", "b", false)), 121_000)
                .app.equals("radio"), "the playing one wins");
        check(w.update(Arrays.asList(s("spotify", "b", false), s("radio", "x", false)), 122_000)
                .app.equals("radio"), "after pausing, the last one that played");
        check(w.update(Arrays.asList(s("spotify", "b", false)), 123_000) == null,
                "gone when that session closes");

        System.out.println("WidgetStateTest: " + checks + " checks passed");
    }
}
