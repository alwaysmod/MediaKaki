package com.mediakaki;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The lyrics found before: the latest in memory, more on the device. A song with none is asked
 * about again after a day. Plain Java, so it is tested on the host. Memory is for one thread, and
 * the files for one thread.
 */
final class LyricsStore {
    /** What is known about a song: lyrics null when no service has them. */
    static final class Found {
        final Lyrics lyrics;
        final String source;
        final long until;  // By the caller's clock; MAX_VALUE for good.

        Found(Lyrics lyrics, String source, long until) {
            this.lyrics = lyrics;
            this.source = source;
            this.until = until;
        }
    }

    static final long DAY_MS = 24 * 60 * 60 * 1000;
    static final int REMEMBERED = 100;  // Songs held in memory.

    private final File folder;
    private final int kept;  // Songs kept on the device.
    private final Map<String, Found> known = new LinkedHashMap<String, Found>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Found> eldest) {
            return size() > REMEMBERED;
        }
    };

    LyricsStore(File folder, int kept) {
        this.folder = folder;
        this.kept = kept;
    }

    /** From memory, or null if not there or out of date. */
    Found known(String song, long now) {
        Found e = known.get(song);
        return e != null && now < e.until ? e : null;
    }

    void remember(String song, Found entry) {
        known.put(song, entry);
    }

    File file(String song) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                    .digest(song.getBytes(StandardCharsets.UTF_8));
            return new File(folder, new BigInteger(1, digest).toString(16));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);  // Every Android has it.
        }
    }

    /**
     * From the device, or null. A file has the source on the first line, then its LRC; an empty
     * one means none. {@code wall} dates the files, {@code now} is the clock of {@code until}.
     */
    Found read(String song, long wall, long now) {
        File file = file(song);
        if (!file.exists()) return null;
        try (InputStream in = new FileInputStream(file)) {
            String text = Http.read(in, null);
            if (text.isEmpty()) {
                long left = DAY_MS - (wall - file.lastModified());
                return left > 0 ? new Found(null, null, now + left) : null;
            }
            int line = text.indexOf('\n');
            Lyrics lyrics = Lyrics.parse(text.substring(line + 1));
            if (lyrics == null) return null;
            used(song);
            return new Found(lyrics, text.substring(0, line), Long.MAX_VALUE);
        } catch (IOException e) {
            return null;
        }
    }

    /** Dates a song's lyrics, so that the ones still played are the last to go. */
    void used(String song) {
        File file = file(song);
        // Not an empty one: its date says when to ask again.
        if (file.length() > 0) file.setLastModified(System.currentTimeMillis());
    }

    /** Throws if it could not be kept. */
    void write(String song, String text) throws IOException {
        folder.mkdirs();
        // Under another name until complete, or half a song could be kept for good.
        File part = new File(folder, "part");
        try (OutputStream out = new FileOutputStream(part)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!part.renameTo(file(song))) throw new IOException("Could not rename");
        File[] all = folder.listFiles();
        if (all == null || all.length <= kept) return;
        // Read once: a date changing while they are sorted would upset the sort.
        long[][] dated = new long[all.length][];
        for (int i = 0; i < all.length; i++) dated[i] = new long[] {all[i].lastModified(), i};
        Arrays.sort(dated, (a, b) -> Long.compare(a[0], b[0]));
        for (int i = 0; i < all.length - kept; i++) all[(int) dated[i][1]].delete();
    }
}
