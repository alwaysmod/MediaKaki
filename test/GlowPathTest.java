package com.mediakaki;

public class GlowPathTest {
    public static void main(String[] args) {
        float[] last = {GlowPath.white(0)[0], GlowPath.colour(0)[0]};
        for (float t = .5f; t <= 2 * 163; t += .5f) {
            float[][] now = {GlowPath.white(t), GlowPath.colour(t)};
            for (int i = 0; i < 2; i++) {
                // Forwards only, and in small steps, also where the loop starts again.
                float step = (now[i][0] - last[i] + 1) % 1;
                check(step < .05f || step > .999f, "streak " + i + " jumped at " + t + ": " + step);
                check(now[i][1] > 0 && now[i][2] > 0 && now[i][2] <= 1, "size at " + t);
                last[i] = now[i][0];
            }
        }
        System.out.println("GlowPathTest passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
