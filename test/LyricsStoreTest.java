package com.mediakaki;

import java.io.File;
import java.nio.file.Files;

public final class LyricsStoreTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static final long DAY = 24 * 60 * 60 * 1000L;

    public static void main(String[] args) throws Exception {
        File folder = Files.createTempDirectory("lyrics").toFile();
        LyricsStore store = new LyricsStore(folder, 3);
        long wall = System.currentTimeMillis();

        // None found: remembered for a day, also in memory.
        store.write("none", "");
        LyricsStore.Found none = store.read("none", wall, 1000);
        check(none != null && none.lyrics == null, "none is read back");
        store.remember("none", none);
        check(store.known("none", 1000 + DAY - 60_000) == none, "still known within the day");
        check(store.known("none", 1000 + DAY + 1000) == null, "forgotten after a day");
        LyricsStore.Found late = store.read("none", wall + DAY / 2, 0);
        check(late.until <= DAY / 2 + 5000, "the day counts from when it was looked up");
        check(store.read("none", wall + DAY + 5000, 0) == null, "asked again after a day");

        // Found: kept, and dated by last use.
        store.write("song", "LRCLIB\n[00:01.00]words");
        File file = store.file("song");
        check(file.setLastModified(wall - 9 * DAY), "can date a file");
        LyricsStore.Found song = store.read("song", wall, 0);
        check(song.source.equals("LRCLIB") && song.lyrics.size() == 1, "read back");
        check(file.lastModified() > wall - DAY, "reading it dates it");
        file.setLastModified(wall - 9 * DAY);
        store.used("song");
        check(file.lastModified() > wall - DAY, "using it dates it");
        store.file("none").setLastModified(wall - DAY / 2);
        store.used("none");
        check(store.file("none").lastModified() < wall - DAY / 3, "none is not kept longer by use");

        // Over the limit, the one unused longest goes.
        store.write("b", "LRCLIB\n[00:01.00]b");
        store.file("song").setLastModified(wall - 3 * DAY);
        store.file("b").setLastModified(wall - 5 * DAY);
        store.file("none").setLastModified(wall - DAY / 2);
        store.write("c", "LRCLIB\n[00:01.00]c");
        check(!store.file("b").exists() && store.file("song").exists(), "least recently used");

        // Memory is capped, keeping what was asked for last.
        LyricsStore few = new LyricsStore(folder, 500);
        for (int i = 0; i <= LyricsStore.REMEMBERED; i++) {
            few.remember("s" + i, new LyricsStore.Found(null, null, Long.MAX_VALUE));
            few.known("s0", 0);
        }
        check(few.known("s0", 0) != null && few.known("s1", 0) == null, "capped by use");

        System.out.println("LyricsStoreTest: " + checks + " checks passed");
    }
}
