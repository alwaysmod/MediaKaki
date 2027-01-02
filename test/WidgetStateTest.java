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
        check(w.update(Collections.emptyList()) == null, "nothing loaded");
        check(w.update(Arrays.asList(s("spotify", "a", false))) == null,
                "a paused session that never played stays hidden");
        check(w.update(Arrays.asList(s("spotify", "a", true))).app.equals("spotify"), "play");
        check(w.update(Arrays.asList(s("spotify", "a", false))).app.equals("spotify"),
                "stays when paused");

        check(w.update(Arrays.asList(s("radio", "x", true), s("spotify", "a", true)))
                .app.equals("spotify"), "stays with the shown app when two play");
        check(w.update(Arrays.asList(s("radio", "x", true), s("spotify", "b", false)))
                .app.equals("radio"), "the playing one wins");
        check(w.update(Arrays.asList(s("spotify", "b", false), s("radio", "x", false)))
                .app.equals("radio"), "after pausing, the last one that played");
        check(w.update(Arrays.asList(s("spotify", "b", false))) == null,
                "gone when that session closes");

        WidgetState two = new WidgetState("radio");
        check(two.update(Arrays.asList(s("radio", "x", true), s("radio", "y", true)))
                .track.equals("x"), "the system's first when one app has two playing");

        check(WidgetState.sideX(false, 1920, 737, 0, 18) == 1165, "right is over the Tesla player");
        check(WidgetState.sideX(true, 1920, 737, 0, 18) == 0, "left edge");
        check(WidgetState.sideX(false, 1080, 1200, 42, 42) == 0, "never off the left edge");

        WidgetState back = new WidgetState("radio");
        check(back.update(Arrays.asList(s("spotify", "b", false), s("radio", "x", false)))
                .app.equals("radio"), "the remembered player returns paused");
        check(back.lastPlayed().equals("radio"), "and stays remembered");
        back.update(Arrays.asList(s("spotify", "b", true)));
        check(back.lastPlayed().equals("spotify"), "until another plays");
        System.out.println("WidgetStateTest: " + checks + " checks passed");
    }
}
