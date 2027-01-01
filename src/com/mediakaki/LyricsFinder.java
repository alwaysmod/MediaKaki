package com.mediakaki;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
    private static final long RETRY_MS = 60_000;  // After a service could not be reached.
    private static final int KEPT = 500;
    private static final String NETEASE = "https://music.163.com/";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final LyricsStore store;
    private final Runnable found;
    private volatile String wanted;
    private String asking;

    LyricsFinder(Context context, Runnable found) {
        // A new folder: what 1.14 and before kept has no word times.
        store = new LyricsStore(new File(context.getFilesDir(), "timed"), KEPT);
        File old = new File(context.getFilesDir(), "lyrics");
        network.execute(() -> {
            File[] all = old.listFiles();
            if (all != null) for (File file : all) file.delete();
            old.delete();
        });
        this.found = found;
    }

    /** Null while looking; {@code found} runs when the answer is in. */
    LyricsStore.Found get(String title, String artist, long duration) {
        String song = title + '\n' + artist + '\n' + duration / 1000;
        boolean another = !song.equals(wanted);
        wanted = song;
        LyricsStore.Found e = store.known(song, SystemClock.elapsedRealtime());
        if (e != null) {
            // Played again: reading from the device dates it, so memory has to as well.
            if (another && e.lyrics != null) network.execute(() -> store.used(song));
            return e;
        }
        if (song.equals(asking)) return null;
        asking = song;
        network.execute(() -> {
            // Skipped past before its turn came: not worth asking about.
            LyricsStore.Found answer =
                    song.equals(wanted) ? find(song, title, artist, duration) : null;
            main.post(() -> {
                if (song.equals(asking)) asking = null;
                if (answer == null) return;
                store.remember(song, answer);
                found.run();
                // A service could not be reached, and nothing else may ask again.
                if (answer.lyrics == null && answer.until - SystemClock.elapsedRealtime()
                        <= RETRY_MS) {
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

    private LyricsStore.Found find(String song, String title, String artist, long duration) {
        LyricsStore.Found kept =
                store.read(song, System.currentTimeMillis(), SystemClock.elapsedRealtime());
        if (kept != null) return kept;
        boolean failed = false;
        String spare = null;  // KuGou's, when it has no word times and another may be better.
        for (String source : Lyrics.order(title)) {
            // NetEase comes after LRCLIB, and after KuGou's spare too.
            if (source.equals("NetEase") && spare != null && !Lyrics.chinese(title)) break;
            try {
                String lrc = source.equals("LRCLIB") ? first(lrclib(title, artist, duration))
                        : source.equals("KuGou") ? kugou(title, artist, duration)
                        : netease(title, artist, duration);
                Lyrics lyrics = Lyrics.parse(lrc);
                if (lyrics == null) continue;
                if (source.equals("KuGou") && lyrics.hasWords()) {
                    try {
                        lrc = Lyrics.aligned(lrc, others(title, artist, duration));
                        lyrics = Lyrics.parse(lrc);
                    } catch (IOException | JSONException e) {
                        Log.w("MediaKaki", "Could not check the timing: " + e);
                        failed = true;  // So that it is not kept, and is checked another time.
                    }
                }
                if (source.equals("KuGou") && !lyrics.hasWords() && !Lyrics.chinese(title)) {
                    spare = lrc;
                    continue;
                }
                // Not kept if a service was out of reach: it may have had better.
                if (!failed) keep(song, source + '\n' + lrc);
                return new LyricsStore.Found(lyrics, source, Long.MAX_VALUE);
            } catch (IOException | JSONException | IllegalArgumentException e) {
                Log.w("MediaKaki", source + " gave no lyrics: " + e);
                failed = true;
            }
        }
        if (spare != null) {
            if (!failed) keep(song, "KuGou\n" + spare);
            return new LyricsStore.Found(Lyrics.parse(spare), "KuGou", Long.MAX_VALUE);
        }
        if (!failed) keep(song, "");
        return new LyricsStore.Found(null, null,
                SystemClock.elapsedRealtime() + (failed ? RETRY_MS : LyricsStore.DAY_MS));
    }

    private void keep(String song, String text) {
        try {
            store.write(song, text);
        } catch (IOException e) {
            Log.w("MediaKaki", "Could not keep the lyrics", e);
        }
    }

    // The services

    private static String encode(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String first(List<String> copies) {
        return copies.isEmpty() ? null : copies.get(0);
    }

    /** LRCLIB's copies, to check KuGou's timing against. */
    private static List<Lyrics> others(String title, String artist, long duration)
            throws IOException, JSONException {
        List<Lyrics> all = new ArrayList<>();
        for (String lrc : lrclib(title, artist, duration)) {
            Lyrics lyrics = Lyrics.parse(lrc);
            if (lyrics != null) all.add(lyrics);
        }
        return all;
    }

    private static List<String> lrclib(String title, String artist, long duration)
            throws IOException, JSONException {
        List<String> found = lrclib("track_name=" + encode(Lyrics.plain(title))
                + "&artist_name=" + encode(Lyrics.first(artist)), title, artist, duration);
        return !found.isEmpty() ? found
                : lrclib("q=" + encode(artist + ' ' + Lyrics.plain(title)), title, artist, duration);
    }

    private static List<String> lrclib(String query, String title, String artist, long duration)
            throws IOException, JSONException {
        JSONArray all = new JSONArray(Http.get("https://lrclib.net/api/search?" + query, null));
        List<String> found = new ArrayList<>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject r = all.getJSONObject(i);
            if (!r.isNull("syncedLyrics")
                    && Lyrics.same(title, artist, r.optString("trackName"), r.optString("artistName"))
                    && Lyrics.near(duration, r.optDouble("duration"))) {
                found.add(r.getString("syncedLyrics"));
            }
        }
        return found;
    }

    private static String kugou(String title, String artist, long duration)
            throws IOException, JSONException {
        for (String query : Lyrics.searches(title, artist)) {
            String lrc = kugou(query, title, artist, duration);
            if (lrc != null) return lrc;
        }
        return null;
    }

    private static String kugou(String query, String title, String artist, long duration)
            throws IOException, JSONException {
        JSONObject answer = new JSONObject(Http.get(
                "https://msearch.kugou.com/api/v3/search/song?format=json&page=1&pagesize=10"
                        + "&keyword=" + encode(query), null));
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
            String id = "&id=" + encode(copy.getString("id"))
                    + "&accesskey=" + encode(copy.getString("accesskey"));
            String words = Lyrics.unpack(download("krc", id));
            return words != null && Lyrics.parse(words) != null ? words
                    : new String(download("lrc", id), StandardCharsets.UTF_8);
        }
        return null;
    }

    private static byte[] download(String format, String id) throws IOException, JSONException {
        JSONObject file = new JSONObject(Http.get(
                "https://krcs.kugou.com/download?ver=1&client=pc&charset=utf8&fmt=" + format + id,
                null));
        return Base64.decode(file.getString("content"), Base64.DEFAULT);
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
}
