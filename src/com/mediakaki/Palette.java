package com.mediakaki;

/** Two bright accent colours taken from a cover. Plain Java, so it is tested on the host. */
final class Palette {
    private static final int BINS = 12;
    private static final float LIGHT_ENOUGH = .3f;  // The play button's icon is dark.

    /**
     * The main and second colour of these ARGB pixels, or the given ones when the cover is
     * practically grey. A cover of one colour gets a neighbouring hue as its second.
     */
    static int[] of(int[] pixels, int first, int second) {
        float[] weight = new float[BINS], x = new float[BINS], y = new float[BINS];
        float[] saturation = new float[BINS];
        for (int p : pixels) {
            int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
            int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
            if ((p >>> 24) < 128 || max < 50 || max - min < max / 4) continue;  // Dark or grey.
            float d = max - min;
            float hue = max == r ? (g - b) / d : max == g ? 2 + (b - r) / d : 4 + (r - g) / d;
            hue = (hue * 60 + 360) % 360;
            float s = d / max, w = s * max / 255;
            int bin = (int) (hue / (360 / BINS)) % BINS;
            weight[bin] += w;
            x[bin] += w * (float) Math.cos(Math.toRadians(hue));
            y[bin] += w * (float) Math.sin(Math.toRadians(hue));
            saturation[bin] += w * s;
        }
        int main = strongest(weight, -1);
        if (main < 0 || weight[main] < pixels.length * .02f) return new int[] {first, second};
        int other = strongest(weight, main);
        if (other >= 0 && weight[other] < weight[main] * .15f) other = -1;
        float hue = hue(x, y, main);
        return new int[] {
                bright(hue, saturation[main] / weight[main]),
                other < 0 ? bright((hue + 40) % 360, saturation[main] / weight[main])
                        : bright(hue(x, y, other), saturation[other] / weight[other])};
    }

    /** The heaviest bin, leaving out one bin and its neighbours. -1 if all are empty. */
    private static int strongest(float[] weight, int not) {
        int best = -1;
        for (int i = 0; i < BINS; i++) {
            if (not >= 0 && Math.min((i - not + BINS) % BINS, (not - i + BINS) % BINS) <= 1) {
                continue;
            }
            if (weight[i] > 0 && (best < 0 || weight[i] > weight[best])) best = i;
        }
        return best;
    }

    private static float hue(float[] x, float[] y, int bin) {
        return (float) (Math.toDegrees(Math.atan2(y[bin], x[bin])) + 360) % 360;
    }

    /** Full brightness, paled until it is light enough (deep blues would be too dark). */
    private static int bright(float hue, float saturation) {
        float s = Math.max(.55f, Math.min(.8f, saturation));
        while (true) {
            int r = channel(hue, s, 5), g = channel(hue, s, 3), b = channel(hue, s, 1);
            if (luminance(r, g, b) >= LIGHT_ENOUGH || s <= 0) {
                return 0xFF000000 | r << 16 | g << 8 | b;
            }
            s -= .05f;
        }
    }

    private static int channel(float hue, float s, int n) {
        float k = (n + hue / 60) % 6;
        return Math.round(255 * (1 - s * Math.max(0, Math.min(1, Math.min(k, 4 - k)))));
    }

    static float luminance(int r, int g, int b) {
        return .2126f * linear(r) + .7152f * linear(g) + .0722f * linear(b);
    }

    private static float linear(int c) {
        return (float) Math.pow(c / 255.0, 2.2);
    }
}
