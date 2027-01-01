package com.mediakaki;

public final class LyricsTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    /** Every character 10 px wide. */
    private static final Lyrics.Widths TENS = chars -> chars * 10;

    private static float lit(Lyrics l, int line, long at) {
        return l.lit(line, at, TENS);
    }

    private static void words() throws Exception {
        String krc = "\ufeff[ar:X]\r\n[offset:0]\r\n[language:eyJ9]\r\n"
                + "[213,205]<0,0,0>X <0,52,0>- <52,51,0>Song\r\n"
                + "[3221,175]<0,0,0>Lyrics <0,0,0>by\uff1aSomeone\r\n"
                + "[3439,179]<0,0,0>\u5409\u4ed6\uff1a<0,27,0>Someone\r\n"
                + "[10000,3000]<0,500,0>ab <1000,1000,0>cd <2500,500,0>ef \r\n"
                + "[20000,1000]<0,1000,0>gh\r\n";
        Lyrics l = Lyrics.parse(krc);
        check(l.size() == 2, "title and credit lines dropped: " + l.size());
        check(l.hasWords(), "has word times");
        check(l.text(0).equals("ab cd ef") && l.time(0) == 10000, "the line and its start");
        check(lit(l, 0, 9000) == 0 && lit(l, 0, 10000) == 0, "nothing lit before the words");
        check(lit(l, 0, 10250) == 15, "halfway through the first word and its space");
        check(lit(l, 0, 10700) == 30, "waits in the pause between words");
        check(lit(l, 0, 11500) == 45, "halfway through the second");
        check(lit(l, 0, 13000) == 80 && lit(l, 0, 19000) == 80, "all lit with the last word");
        check(Lyrics.parse("[offset:500]\n[2000,100]<0,100,0>a").time(0) == 1500, "offset");
        check(Lyrics.parse("[0,900]<0,900,0>X - Song\n") == null, "a title alone is no lyrics");
        check(!Lyrics.parse("[00:01.00]a").hasWords(), "plain lines have none");

        byte[] plain = krc.getBytes("UTF-8");
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
        try (java.util.zip.DeflaterOutputStream out = new java.util.zip.DeflaterOutputStream(all)) {
            out.write(plain);
        }
        int[] key = {64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105};
        byte[] z = all.toByteArray(), file = new byte[z.length + 4];
        System.arraycopy("krc1".getBytes("UTF-8"), 0, file, 0, 4);
        for (int i = 0; i < z.length; i++) file[i + 4] = (byte) (z[i] ^ key[i % 16]);
        check(krc.equals(Lyrics.unpack(file)), "a KuGou word file is unpacked");
        check(Lyrics.unpack("[00:01.00]a".getBytes("UTF-8")) == null, "anything else is not one");
        check(Lyrics.unpack("krc1junk".getBytes("UTF-8")) == null, "nor is a broken one");
    }

    /** A word-timed copy with a line every ten seconds, from the given time. */
    private static String krc(int from, String... lines) {
        StringBuilder out = new StringBuilder("[offset:0]\n");
        for (int i = 0; i < lines.length; i++) {
            out.append('[').append(from + i * 10000).append(",1000]<0,1000,0>")
                    .append(lines[i]).append('\n');
        }
        return out.toString();
    }

    private static long start(String krc, Lyrics... others) {
        return Lyrics.parse(Lyrics.aligned(krc, java.util.Arrays.asList(others))).time(0);
    }

    private static void aligning() {
        String late = krc(21200, "one two", "three", "four, five!", "six", "seven");
        Lyrics right = Lyrics.parse("[00:20.00]One two\n[00:30.00]three\n[00:40.00]four five\n"
                + "[00:50.00]six\n[01:00.00]seven");
        check(start(late, right) == 20000, "moved to where the other copy has its lines");
        check(start(late) == 21200, "nothing to go by");
        Lyrics split = Lyrics.parse("[00:20.00]one\n[00:30.00]three\n[00:40.00]four\n"
                + "[00:50.00]six");
        check(start(late, split) == 20000, "a line broken in two still matches by its start");
        Lyrics three = Lyrics.parse("[00:20.00]one two\n[00:30.00]three\n[00:40.00]four five");
        check(start(late, three) == 21200, "too few lines to trust");
        Lyrics astray = Lyrics.parse("[00:20.00]one two\n[00:32.90]three\n[00:38.00]four five\n"
                + "[00:52.50]six\n[00:57.90]seven");
        check(start(late, astray) == 21200, "a copy that disagrees with itself is not followed");
        check(start(late, Lyrics.parse("[00:01.00]one two\n[00:02.00]three\n[00:03.00]four five\n"
                + "[00:04.00]six")) == 21200, "the same words far off are another place");
        String twice = Lyrics.aligned(late, java.util.Arrays.asList(right));
        check(Lyrics.parse(Lyrics.aligned(twice, java.util.Arrays.asList(right))).time(0) == 20000,
                "aligning again changes nothing");
    }

    private static void pace() {
        // Four letters every two seconds, then a long break.
        Lyrics l = Lyrics.parse("[00:00.00]abcd\n[00:02.00]abcd\n[00:04.00]abcd\n"
                + "[00:06.00]ab, cd!\n[00:30.00]abcdefgh");
        check(lit(l, 0, 1000) == 40 * .55f, "a line with no break is sung over its time");
        check(lit(l, 3, 7000) == 70 * .55f, "the break after a line does not slow it");
        check(lit(l, 3, 8000) == 70, "lit well before the break ends");
        check(lit(l, 4, 32000) == 80 * .55f, "the last line at the song's pace");
        Lyrics one = Lyrics.parse("[00:00.00]abcd");
        check(lit(one, 0, 4000) == 40 * .55f, "no pace to go by: eight seconds");
    }

    public static void main(String[] args) throws Exception {
        Lyrics l = Lyrics.parse("[ti:x]\n[00:10.50]second\r\n[00:02.00]first\n[00:20]third\n"
                + "[00:30.000]\n[01:00.00][00:40.00]chorus\nplain words\n");
        check(l.size() == 5, "timed lines with words only: " + l.size());
        check(l.text(0).equals("first") && l.text(1).equals("second"), "in time order");
        check(l.time(1) == 10500 && l.time(2) == 20000, "times");
        check(l.text(3).equals("chorus") && l.text(4).equals("chorus"), "a repeated line");
        check(l.index(0) == -1, "before the first line");
        check(l.index(2000) == 0 && l.index(10499) == 0 && l.index(10500) == 1, "the line at");
        check(l.index(999_999) == 4, "after the last");
        check(Lyrics.parse("[offset:500]\n[00:02.00]a").time(0) == 1500, "offset");
        check(Lyrics.parse("just words\n[ar:someone]") == null, "no timing is no lyrics");
        check(Lyrics.parse(null) == null, "nothing");

        check(Lyrics.parse("[00:01.00] <00:01.00>Hi <00:01.50> you<01:02>").text(0)
                .equals("Hi you"), "word times are not words");

        // The credits some services put in the first lines are not sung.
        Lyrics credits = Lyrics.parse("[00:00.00]作词 : A\n[00:01.00]作曲：B\n[00:02.00]编曲 : C\n"
                + "[00:09.00]words");
        check(credits.size() == 1 && credits.text(0).equals("words"), "credits dropped");
        check(Lyrics.parse("[00:00.00]纯音乐，请欣赏") == null, "an instrumental has none");

        check(Lyrics.same("Small Town", "Dominic Fike", "small town", "DOMINIC FIKE"), "case");
        check(Lyrics.same("Song (Official Video)", "A & B", "Song", "B"), "brackets, one of two");
        check(Lyrics.same("Song feat. Someone", "A", "Song", "A、C"), "feat and list marks");
        check(Lyrics.same("晴天", "周杰伦", "晴天", "周杰伦"), "Chinese");
        check(!Lyrics.same("Song", "A", "Song Two", "A"), "another song");
        check(!Lyrics.same("Song", "A", "Song", "B"), "another artist");
        check(!Lyrics.same("Song", "", "Song", "A"), "no artist to compare");
        check(!Lyrics.same("(Intro)", "A", "(Outro)", "A"), "nothing left to compare");

        check(Lyrics.near(170_000, 172.9) && !Lyrics.near(170_000, 174), "within 3 s");

        check(Lyrics.plain("Song (feat. X) [Live]").equals("Song"), "plain title");
        check(Lyrics.plain("(Intro)").equals("(Intro)"), "never empty");
        check(Lyrics.first("A, B & C").equals("A"), "first artist");

        check(Lyrics.order("晴天")[0].equals("KuGou"), "Chinese asks KuGou first");
        check(String.join(" ", Lyrics.order("Small Town")).equals("KuGou LRCLIB NetEase"),
                "others ask KuGou for word times, then LRCLIB");
        check(Lyrics.chinese("晴天") && !Lyrics.chinese("Small Town"), "Chinese titles");
        check(Lyrics.order("晴天").length == 3 && Lyrics.order("x").length == 3, "all three");

        check(String.join("|", Lyrics.searches("Song (Live)", "A, B")).equals("Song A, B|Song"),
                "KuGou is asked again by title alone");

        Lyrics intro = Lyrics.parse("[00:30.00]a\n[00:40.00]b");
        check(intro.dot(0, 0) == 0 && intro.dot(2, 0) == 0, "no dot lit as the song starts");
        check(intro.dot(0, 5000) == .5f && intro.dot(1, 5000) == 0, "half the first dot");
        check(intro.dot(0, 15000) == 1 && intro.dot(1, 15000) == .5f && intro.dot(2, 15000) == 0,
                "a third of the intro each");
        check(intro.dot(2, 30000) == 1 && intro.dot(2, 99000) == 1, "all lit at the first words");
        check(Lyrics.parse("[00:00.00]a").dot(0, 0) == 1, "no intro");

        Lyrics at = Lyrics.parse("[00:00.06]a\n[00:05.00]b");
        check(at.index(0) == 0, "too little intro to count down: the first line from the start");
        check(Lyrics.parse("[00:01.99]a").index(0) == 0, "just under two seconds");

        words();
        pace();
        aligning();

        java.io.ByteArrayOutputStream packed = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream out = new java.util.zip.GZIPOutputStream(packed)) {
            out.write("晴天 line".getBytes("UTF-8"));
        }
        check(Http.read(new java.io.ByteArrayInputStream(packed.toByteArray()), "gzip")
                .equals("晴天 line"), "gzip");
        check(Http.read(new java.io.ByteArrayInputStream("plain".getBytes("UTF-8")), null)
                .equals("plain"), "uncompressed");

        System.out.println("LyricsTest: " + checks + " checks passed");
    }
}
