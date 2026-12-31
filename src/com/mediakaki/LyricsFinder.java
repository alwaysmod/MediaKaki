package com.mediakaki;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Finds timed lyrics at LRCLIB, KuGou and NetEase, and keeps what it found on the device. Asked
 * and answered on the main thread.
 */
final class LyricsFinder {
    /** What is known about a song: lyrics null when no service has them. */
    static final class Result {
        final Lyrics lyrics;
        final String source;
        private long retryAt = Long.MAX_VALUE;

        Result(Lyrics lyrics, String source) {
            this.lyrics = lyrics;
            this.source = source;
        }
    }

    private static final long DAY_MS = 24 * 60 * 60 * 1000;
    private static final long RETRY_MS = 60_000;  // After a service could not be reached.
    private static final int KEPT = 500;
    private static final String NETEASE = "https://music.163.com/";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Map<String, Result> known = new HashMap<>();
    private final File folder;
    private final Runnable found;
    private volatile String wanted;
    private String asking;

    LyricsFinder(Context context, Runnable found) {
        folder = new File(context.getFilesDir(), "lyrics");
        this.found = found;
    }

    /** Null while looking; {@code found} runs when the answer is in. */
    Result get(String title, String artist, long duration) {
        String song = title + '\n' + artist + '\n' + duration / 1000;
        wanted = song;
        Result r = known.get(song);
        if (r != null && SystemClock.elapsedRealtime() < r.retryAt) return r;
        if (song.equals(asking)) return null;
        asking = song;
        network.execute(() -> {
            // Skipped past before its turn came: not worth asking about.
            Result answer = song.equals(wanted) ? find(song, title, artist, duration) : null;
            main.post(() -> {
                if (song.equals(asking)) asking = null;
                if (answer == null) return;
                known.put(song, answer);
                found.run();
                if (answer.retryAt != Long.MAX_VALUE) {  // Nothing else may ask again.
                    main.removeCallbacks(found);
                    main.postDelayed(found, RETRY_MS);
                }
            });
        });
        return null;
    }

    void close() {
        network.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    private Result find(String song, String title, String artist, long duration) {
        File file = new File(folder, name(song));
        Result kept = read(file);
        if (kept != null) return kept;
        boolean failed = false;
        for (String source : Lyrics.order(title)) {
            try {
                String lrc = source.equals("LRCLIB") ? lrclib(title, artist, duration)
                        : source.equals("KuGou") ? kugou(title, artist, duration)
                        : netease(title, artist, duration);
                Lyrics lyrics = Lyrics.parse(lrc);
                if (lyrics != null) {
                    write(file, source + '\n' + lrc);
                    return new Result(lyrics, source);
                }
            } catch (IOException | JSONException | IllegalArgumentException e) {
                Log.w("MediaKaki", source + " gave no lyrics: " + e);
                failed = true;
            }
        }
        Result none = new Result(null, null);
        if (failed) none.retryAt = SystemClock.elapsedRealtime() + RETRY_MS;
        else write(file, "");
        return none;
    }

    // The services

    private static String encode(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String lrclib(String title, String artist, long duration)
            throws IOException, JSONException {
        String lrc = lrclib("track_name=" + encode(Lyrics.plain(title))
                + "&artist_name=" + encode(Lyrics.first(artist)), title, artist, duration);
        return lrc != null ? lrc
                : lrclib("q=" + encode(artist + ' ' + Lyrics.plain(title)), title, artist, duration);
    }

    private static String lrclib(String query, String title, String artist, long duration)
            throws IOException, JSONException {
        JSONArray all = new JSONArray(Http.get("https://lrclib.net/api/search?" + query, null));
        for (int i = 0; i < all.length(); i++) {
            JSONObject r = all.getJSONObject(i);
            if (!r.isNull("syncedLyrics")
                    && Lyrics.same(title, artist, r.optString("trackName"), r.optString("artistName"))
                    && Lyrics.near(duration, r.optDouble("duration"))) {
                return r.getString("syncedLyrics");
            }
        }
        return null;
    }

    private static String kugou(String title, String artist, long duration)
            throws IOException, JSONException {
        JSONObject answer = new JSONObject(Http.get(
                "https://msearch.kugou.com/api/v3/search/song?format=json&page=1&pagesize=10"
                        + "&keyword=" + encode(Lyrics.plain(title) + ' ' + artist), null));
        JSONArray songs = answer.getJSONObject("data").getJSONArray("info");
        for (int i = 0; i < songs.length(); i++) {
            JSONObject s = songs.getJSONObject(i);
            if (!Lyrics.same(title, artist, s.optString("songname"), s.optString("singername"))
                    || !Lyrics.near(duration, s.optDouble("duration"))) {
                continue;
            }
            JSONArray copies = new JSONObject(Http.get(
                    "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&hash="
                            + encode(s.getString("hash")) + "&duration="
                            + s.getLong("duration") * 1000, null)).getJSONArray("candidates");
            if (copies.length() == 0) continue;
            JSONObject copy = copies.getJSONObject(0);
            JSONObject file = new JSONObject(Http.get(
                    "https://krcs.kugou.com/download?ver=1&client=pc&fmt=lrc&charset=utf8&id="
                            + encode(copy.getString("id")) + "&accesskey="
                            + encode(copy.getString("accesskey")), null));
            return new String(Base64.decode(file.getString("content"), Base64.DEFAULT),
                    StandardCharsets.UTF_8);
        }
        return null;
    }

    private static String netease(String title, String artist, long duration)
            throws IOException, JSONException {
        JSONObject answer = new JSONObject(Http.send(NETEASE + "api/cloudsearch/pc", NETEASE,
                "type=1&limit=10&s=" + encode(Lyrics.plain(title) + ' ' + artist)));
        JSONArray songs = answer.getJSONObject("result").optJSONArray("songs");
        for (int i = 0; songs != null && i < songs.length(); i++) {
            JSONObject s = songs.getJSONObject(i);
            StringBuilder singers = new StringBuilder();
            JSONArray by = s.getJSONArray("ar");
            for (int a = 0; a < by.length(); a++) {
                singers.append(by.getJSONObject(a).optString("name")).append(',');
            }
            if (Lyrics.same(title, artist, s.optString("name"), singers.toString())
                    && Lyrics.near(duration, s.optDouble("dt") / 1000)) {
                JSONObject lrc = new JSONObject(Http.get(
                        NETEASE + "api/song/lyric?lv=-1&id=" + s.getLong("id"), NETEASE))
                        .optJSONObject("lrc");
                return lrc == null ? null : lrc.optString("lyric");
            }
        }
        return null;
    }

    // What was found before

    private static String name(String song) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                    .digest(song.getBytes(StandardCharsets.UTF_8));
            return new BigInteger(1, digest).toString(16);
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);  // Every Android has it.
        }
    }

    /** The source on the first line, then its LRC. An empty file means none, for a day. */
    private static Result read(File file) {
        if (!file.exists()) return null;
        try (InputStream in = new FileInputStream(file)) {
            String text = Http.read(in, null);
            if (text.isEmpty()) {
                return System.currentTimeMillis() - file.lastModified() < DAY_MS
                        ? new Result(null, null) : null;
            }
            int line = text.indexOf('\n');
            Lyrics lyrics = Lyrics.parse(text.substring(line + 1));
            return lyrics == null ? null : new Result(lyrics, text.substring(0, line));
        } catch (IOException e) {
            return null;
        }
    }

    private void write(File file, String text) {
        folder.mkdirs();
        // Under another name until complete, or half a song could be kept for good.
        File part = new File(folder, "part");
        try {
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
            if (!part.renameTo(file)) throw new IOException("Could not rename");
        } catch (IOException e) {
            Log.w("MediaKaki", "Could not keep the lyrics", e);
        }
        File[] all = folder.listFiles();
        if (all == null || all.length <= KEPT) return;
        Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < all.length - KEPT; i++) all[i].delete();
    }
}
