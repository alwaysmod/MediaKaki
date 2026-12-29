package com.mediakaki;

/**
 * Where the two streaks of the edge light are during its loop. Plain Java, so it is tested on the
 * host. Positions are in turns round the disc, clockwise from the top; lengths are in turns too.
 */
final class GlowPath {
    static final float SECONDS = 163 / 30f;
    private static final float END = 163;

    /** Moment (thirtieths of a second), position, length, strength. */
    private static final float[][] WHITE = {
            {0, 0, .14f, 1}, {14, .02f, .14f, 1}, {22, .06f, .16f, 1}, {30, .25f, .20f, 1},
            {36, .41f, .22f, 1}, {44, .51f, .16f, 1}, {50, .59f, .14f, 1}, {57, .84f, .18f, 1},
            {62, .98f, .17f, 1}, {68, 1.02f, .18f, 1}, {74, 1.19f, .26f, 1}, {80, 1.44f, .17f, 1},
            {88, 1.56f, .16f, 1}, {94, 1.70f, .18f, 1}, {100, 1.90f, .26f, 1},
            {108, 1.97f, .17f, 1}, {124, 1.99f, .14f, 1}};
    private static final float[][] COLOUR = {
            {0, .27f, .23f, .75f}, {12, .31f, .26f, .8f}, {24, .40f, .24f, .8f},
            {34, .52f, .12f, .55f}, {44, .64f, .12f, .55f}, {52, .80f, .14f, .55f},
            {60, 1.02f, .06f, .4f}, {68, 1.16f, .09f, .5f}, {76, 1.47f, .10f, .6f},
            {86, 1.64f, .05f, .5f}, {92, 1.76f, .06f, .5f}, {96, 1.94f, .20f, .4f},
            {102, 2.07f, .04f, .3f}, {138, 2.08f, .04f, .35f}, {150, 2.15f, .12f, .45f}};
    // Each streak ends the loop this many turns on from where it began.
    private static final int TURNS = 2;

    static float[] white(float moment) {
        return at(WHITE, moment);
    }

    static float[] colour(float moment) {
        return at(COLOUR, moment);
    }

    /** Position, length and strength, running smoothly through the keys and round the end. */
    private static float[] at(float[][] keys, float moment) {
        float t = (moment % END + END) % END;
        int i = 0;
        while (i + 1 < keys.length && keys[i + 1][0] <= t) i++;
        float[] a = key(keys, i), b = key(keys, i + 1);
        float span = b[0] - a[0], u = (t - a[0]) / span;
        float[] before = key(keys, i - 1), after = key(keys, i + 2);
        float u2 = u * u, u3 = u2 * u;
        // A monotone Hermite curve: the streak never overshoots and runs backwards.
        float from = slope(before, a, b), to = slope(a, b, after);
        float position = (2 * u3 - 3 * u2 + 1) * a[1] + (u3 - 2 * u2 + u) * span * from
                + (-2 * u3 + 3 * u2) * b[1] + (u3 - u2) * span * to;
        return new float[] {position % 1, a[2] + (b[2] - a[2]) * u, a[3] + (b[3] - a[3]) * u};
    }

    private static float[] key(float[][] keys, int i) {
        int loops = Math.floorDiv(i, keys.length);
        float[] k = keys[Math.floorMod(i, keys.length)];
        return new float[] {k[0] + loops * END, k[1] + loops * TURNS, k[2], k[3]};
    }

    private static float slope(float[] a, float[] b, float[] c) {
        float in = (b[1] - a[1]) / (b[0] - a[0]), out = (c[1] - b[1]) / (c[0] - b[0]);
        return in <= 0 || out <= 0 ? 0 : 2 * in * out / (in + out);
    }
}
