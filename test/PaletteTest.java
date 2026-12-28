package com.mediakaki;

import java.util.Arrays;

public class PaletteTest {
    public static void main(String[] args) {
        int[] grey = new int[100];
        Arrays.fill(grey, 0xFF808080);
        check(Arrays.equals(Palette.of(grey, 1, 2), new int[] {1, 2}), "grey keeps the defaults");

        int[] red = new int[100];
        Arrays.fill(red, 0xFFC01010);
        int[] c = Palette.of(red, 1, 2);
        check((c[0] >> 16 & 255) > (c[0] & 255), "red cover gives red");
        check(c[0] != c[1], "one colour still gives a pair");

        int[] mixed = new int[100];
        Arrays.fill(mixed, 0, 60, 0xFF1020E0);
        Arrays.fill(mixed, 60, 100, 0xFF10C040);
        c = Palette.of(mixed, 1, 2);
        check((c[0] & 255) > (c[0] >> 8 & 255), "blue is the main colour");
        check((c[1] >> 8 & 255) > (c[1] & 255), "green is the second");
        for (int colour : c) {
            check(Palette.luminance(colour >> 16 & 255, colour >> 8 & 255, colour & 255) >= .29f,
                    "light enough under the dark icon");
        }
        System.out.println("PaletteTest passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
