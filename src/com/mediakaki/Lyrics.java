package com.mediakaki;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A song's timed lines, how much of one has been sung, and the rules for telling whether a copy is for this song. */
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
    private static final long LONGEST_LINE_MS = 8000;  // Longer than that to the next is a break.
    private static final long NEAR_LINE_MS = 4000;  // Further apart is not the same line.
    // KuGou's word-timed files: a line's start and length, then each word's within it.
    private static final Pattern WORD_LINE =
            Pattern.compile("^\\[(\\d+),(\\d+)\\](<.*)$", Pattern.MULTILINE);
    private static final Pattern WORD = Pattern.compile("<(\\d+),(\\d+),-?\\d+>([^<\r\n]*)");
    private static final int[] KEY =
            {64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105};

    /** How wide the first characters of a line are drawn. */
    interface Widths {
        float upTo(int chars);
    }

    private final long[] times;
    private final String[] texts;
    /** For each word its start and length within the line, and where its text ends; or null. */
    private final int[][] words;
    private final float pace;  // Milliseconds to sing a letter, typically; 0 if unknown.

    private Lyrics(List<long[]> order, List<String> lines, List<int[]> timed) {
        times = new long[order.size()];
        texts = new String[order.size()];
        words = new int[order.size()][];
        for (int i = 0; i < times.length; i++) {
            times[i] = order.get(i)[0];
            texts[i] = lines.get((int) order.get(i)[1]);
            if (timed != null) words[i] = timed.get((int) order.get(i)[1]);
        }
        pace = pace();
    }

    /** From LRC text, or KuGou's word-timed kind. Null when it has no timed lines to show. */
    static Lyrics parse(String lrc) {
        if (lrc == null || lrc.contains("纯音乐，请欣赏")) return null;  // "Instrumental".
        Matcher shift = OFFSET.matcher(lrc);
        long offset = shift.find() ? Long.parseLong(shift.group(1)) : 0;
        if (WORD_LINE.matcher(lrc).find()) return parseWords(lrc, offset);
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
        return order.isEmpty() ? null : new Lyrics(order, lines, null);
    }

    private static Lyrics parseWords(String krc, long offset) {
        List<long[]> order = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        List<int[]> timed = new ArrayList<>();
        Matcher line = WORD_LINE.matcher(krc);
        while (line.find()) {
            long start = Long.parseLong(line.group(1));
            StringBuilder text = new StringBuilder();
            List<int[]> parts = new ArrayList<>();
            Matcher word = WORD.matcher(line.group(3));
            while (word.find()) {
                text.append(word.group(3));
                parts.add(new int[] {Integer.parseInt(word.group(1)),
                        Integer.parseInt(word.group(2)), text.length()});
            }
            String all = text.toString(), sung = all.trim();
            // The first lines name the song and its makers, which nobody sings.
            boolean header = order.isEmpty()
                    && (sung.indexOf('\uff1a') >= 0 || start < 1000 && sung.contains(" - "));
            if (header || sung.isEmpty() || CREDIT.matcher(sung).matches()) continue;
            int lead = all.indexOf(sung);
            int[] triples = new int[parts.size() * 3];
            for (int i = 0; i < parts.size(); i++) {
                int[] part = parts.get(i);
                triples[3 * i] = part[0];
                triples[3 * i + 1] = part[1];
                triples[3 * i + 2] = Math.max(0, Math.min(sung.length(), part[2] - lead));
            }
            order.add(new long[] {Math.max(0, start - offset), lines.size()});
            lines.add(sung);
            timed.add(triples);
        }
        order.sort((a, b) -> Long.compare(a[0], b[0]));
        return order.isEmpty() ? null : new Lyrics(order, lines, timed);
    }

    /**
     * KuGou's word-timed copy moved to where the other copies have their lines, as it often runs
     * a second late. Unchanged unless enough lines are found in them, and they agree on how far.
     */
    static String aligned(String krc, List<Lyrics> others) {
        Lyrics mine = parse(krc);
        // Once each: working these out is slow, and every line is compared with every other.
        String[] keys = new String[mine.size()];
        for (int j = 0; j < keys.length; j++) keys[j] = key(mine.text(j));
        long[] apart = new long[0];
        int count = 0;
        for (Lyrics other : others) {
            apart = Arrays.copyOf(apart, count + other.size());
            for (int i = 0; i < other.size(); i++) {
                String theirs = key(other.text(i));
                long nearest = NEAR_LINE_MS + 1;
                for (int j = 0; j < mine.size(); j++) {
                    String ours = keys[j];
                    long by = mine.time(j) - other.time(i);
                    if (Math.abs(by) < Math.abs(nearest) && !theirs.isEmpty() && !ours.isEmpty()
                            && (ours.startsWith(theirs) || theirs.startsWith(ours))) {
                        nearest = by;
                    }
                }
                if (nearest <= NEAR_LINE_MS) apart[count++] = nearest;
            }
        }
        if (count < 4) return krc;
        Arrays.sort(apart, 0, count);
        long late = apart[count / 2];
        int agree = 0;
        for (int i = 0; i < count; i++) {
            if (Math.abs(apart[i] - late) <= 500) agree++;
        }
        if (agree * 2 < count) return krc;
        Matcher shift = OFFSET.matcher(krc);
        long offset = late + (shift.find() ? Long.parseLong(shift.group(1)) : 0);
        return "[offset:" + offset + "]\n" + krc;  // The first one counts.
    }

    /** The text of a KuGou word-timed file, which is packed and scrambled; null if not one. */
    static String unpack(byte[] file) {
        if (file.length < 4 || file[0] != 'k' || file[1] != 'r' || file[2] != 'c'
                || file[3] != '1') {
            return null;
        }
        byte[] packed = new byte[file.length - 4];
        for (int i = 0; i < packed.length; i++) {
            packed[i] = (byte) (file[i + 4] ^ KEY[i % KEY.length]);
        }
        try {
            return Http.read(new ByteArrayInputStream(packed), "deflate");
        } catch (IOException e) {
            return null;
        }
    }

    boolean hasWords() {
        return words[0] != null;
    }

    /** How much of a line has been sung at this time, as a width from its left. */
    float lit(int line, long position, Widths widths) {
        long since = position - times[line];
        int[] parts = words[line];
        if (since <= 0) return 0;
        if (parts == null) {
            // A little before the guess: late looks worse than early.
            float done = Math.min(1, since * 1.1f / Math.max(1, guess(line)));
            return widths.upTo(texts[line].length()) * done;
        }
        int sung = 0;
        for (int i = 0; i < parts.length; i += 3) {
            if (since < parts[i]) break;
            if (since < parts[i] + parts[i + 1]) {
                float from = widths.upTo(sung), to = widths.upTo(parts[i + 2]);
                return from + (to - from) * (since - parts[i]) / parts[i + 1];
            }
            sung = parts[i + 2];
        }
        return widths.upTo(sung);
    }

    /** How long a line without word times takes: its letters at the song's pace, if that fits. */
    private float guess(int line) {
        float room = line + 1 < times.length
                ? Math.min(times[line + 1] - times[line], LONGEST_LINE_MS) : LONGEST_LINE_MS;
        return pace == 0 ? room : Math.min(room, letters(texts[line]) * pace);
    }

    /** The middle one of the lines' speeds, which the ones followed by a break do not sway. */
    private float pace() {
        float[] all = new float[times.length];
        int count = 0;
        for (int i = 0; i + 1 < times.length; i++) {
            long gap = times[i + 1] - times[i];
            int letters = letters(texts[i]);
            if (gap > 0 && gap <= LONGEST_LINE_MS && letters > 0) all[count++] = gap / (float) letters;
        }
        Arrays.sort(all, 0, count);
        return count == 0 ? 0 : all[count / 2];
    }

    /** A Chinese or Japanese character takes about as long to sing as three letters. */
    private static int letters(String text) {
        return text.codePoints().filter(Character::isLetterOrDigit)
                .map(c -> Character.isIdeographic(c) ? 3 : 1).sum();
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

    /**
     * What to search KuGou for, in turn. Uploads named after the song and singer can crowd the
     * real one out of the first search.
     */
    static String[] searches(String title, String artist) {
        return new String[] {plain(title) + ' ' + artist, plain(title)};
    }

    static boolean chinese(String title) {
        return title.codePoints()
                .anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
    }

    /** Which services to ask, in turn. KuGou comes first, as it has word times. */
    static String[] order(String title) {
        return chinese(title) ? new String[] {"KuGou", "NetEase", "LRCLIB"}
                : new String[] {"KuGou", "LRCLIB", "NetEase"};
    }
}
