package com.mediakaki;

public final class LyricsTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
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
        check(Lyrics.order("Small Town")[0].equals("LRCLIB"), "others ask LRCLIB first");
        check(Lyrics.order("晴天").length == 3 && Lyrics.order("x").length == 3, "all three");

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
