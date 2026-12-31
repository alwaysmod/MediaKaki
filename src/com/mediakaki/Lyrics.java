package com.mediakaki;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A song's timed lines, and the rules for telling whether a copy is for this song. */
final class Lyrics {
    private static final long SHORTEST_COUNTDOWN_MS = 2000;
    private static final Pattern STAMP = Pattern.compile("\\[(\\d+):(\\d\\d(?:\\.\\d+)?)\\]");
    private static final Pattern WORD_STAMP = Pattern.compile("<\\d+:\\d\\d(?:\\.\\d+)?>");
    private static final Pattern OFFSET = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\]");
    /** Who wrote and arranged it, which some services time like sung lines. */
    private static final Pattern CREDIT = Pattern.compile(
            "^(作词|作曲|编曲|制作人|监制|混音|母带|词|曲|Lyrics by|Composed by|Written by|Produced by)"
                    + "\\s*[:：].*", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKETS = Pattern.compile("[(\\[（【].*?[)\\]）】]");
    private static final Pattern FEATURING =
            Pattern.compile("\\s(feat|ft)\\.?\\s.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARTISTS =
            Pattern.compile("[,&/;、]| feat\\.? | ft\\.? | x ", Pattern.CASE_INSENSITIVE);
    private static final long LENGTH_SLACK_MS = 3000;

    private final long[] times;
    private final String[] texts;

    private Lyrics(List<long[]> order, List<String> lines) {
        times = new long[order.size()];
        texts = new String[order.size()];
        for (int i = 0; i < times.length; i++) {
            times[i] = order.get(i)[0];
            texts[i] = lines.get((int) order.get(i)[1]);
        }
    }

    /** From LRC text. Null when it has no timed lines to show. */
    static Lyrics parse(String lrc) {
        if (lrc == null || lrc.contains("纯音乐，请欣赏")) return null;  // "Instrumental".
        Matcher shift = OFFSET.matcher(lrc);
        long offset = shift.find() ? Long.parseLong(shift.group(1)) : 0;
        List<long[]> order = new ArrayList<>();  // Time, then which line of text.
        List<String> lines = new ArrayList<>();
        for (String line : lrc.split("\r?\n")) {
            Matcher stamp = STAMP.matcher(line);
            List<Long> at = new ArrayList<>();
            int end = 0;
            while (stamp.find() && stamp.start() == end) {
                at.add(Long.parseLong(stamp.group(1)) * 60_000
                        + Math.round(Double.parseDouble(stamp.group(2)) * 1000));
                end = stamp.end();
            }
            String text = WORD_STAMP.matcher(line.substring(end)).replaceAll("")
                    .replaceAll(" {2,}", " ").trim();
            if (at.isEmpty() || text.isEmpty() || CREDIT.matcher(text).matches()) continue;
            for (long time : at) order.add(new long[] {Math.max(0, time - offset), lines.size()});
            lines.add(text);
        }
        order.sort((a, b) -> Long.compare(a[0], b[0]));
        return order.isEmpty() ? null : new Lyrics(order, lines);
    }

    int size() {
        return times.length;
    }

    long time(int line) {
        return times[line];
    }

    String text(int line) {
        return texts[line];
    }

    /** How full a countdown dot is, 0 to 1: the three share the time before the first line. */
    float dot(int dot, long position) {
        if (times[0] == 0) return 1;
        return Math.max(0, Math.min(1, position * 3f / times[0] - dot));
    }

    /** The line being sung at this time; -1 while counting down to the first. */
    int index(long position) {
        if (times[0] < SHORTEST_COUNTDOWN_MS && position < times[0]) return 0;
        int low = 0, high = times.length;
        while (low < high) {
            int middle = (low + high) / 2;
            if (times[middle] <= position) low = middle + 1;
            else high = middle;
        }
        return low - 1;
    }

    // Matching

    private static String key(String s) {
        s = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        s = FEATURING.matcher(BRACKETS.matcher(s).replaceAll(" ")).replaceFirst("");
        StringBuilder out = new StringBuilder();
        s.codePoints().filter(Character::isLetterOrDigit).forEach(out::appendCodePoint);
        return out.toString();
    }

    /** The same title, and at least one artist in common. */
    static boolean same(String title, String artist, String otherTitle, String otherArtist) {
        String name = key(title);
        if (name.isEmpty() || !name.equals(key(otherTitle))) return false;
        for (String a : ARTISTS.split(artist)) {
            String one = key(a);
            if (one.isEmpty()) continue;
            for (String b : ARTISTS.split(otherArtist)) {
                String two = key(b);
                if (!two.isEmpty() && (one.contains(two) || two.contains(one))) return true;
            }
        }
        return false;
    }

    static boolean near(long durationMs, double otherSeconds) {
        return Math.abs(durationMs - otherSeconds * 1000) <= LENGTH_SLACK_MS;
    }

    /** The title without its bracketed notes, for asking the services. */
    static String plain(String title) {
        String plain = FEATURING.matcher(BRACKETS.matcher(title).replaceAll(" ")).replaceFirst("")
                .trim();
        return plain.isEmpty() ? title : plain;
    }

    static String first(String artists) {
        String[] all = ARTISTS.split(artists);
        return all.length == 0 ? artists : all[0].trim();
    }

    /** Which services to ask, best first. */
    static String[] order(String title) {
        boolean chinese = title.codePoints()
                .anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
        return chinese ? new String[] {"KuGou", "NetEase", "LRCLIB"}
                : new String[] {"LRCLIB", "KuGou", "NetEase"};
    }
}
