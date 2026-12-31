package com.mediakaki;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;
import java.nio.ByteBuffer;

/**
 * A light that travels round the disc's edge while music plays, in the cover's colours. Its
 * streaks are painted once, then only turned and tinted.
 */
final class Glow extends View {
    // The disc's radius measured in the line's own unit: larger makes a finer line.
    private static final float RADIUS = 58;
    private static final float INSIDE = 7, OUTSIDE = 12;  // How far the light reaches.
    private static final float[] LENGTHS = {.06f, .15f, .28f};
    private static final int FADE_MS = 400;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Streaks streaks;
    private final float disc;  // The disc's radius in pixels.
    private int first = Ui.CYAN, second = Ui.VIOLET;
    private boolean playing;
    // Its own animator: the overlay cancels the view's animate() when it resizes the disc.
    private ObjectAnimator fade;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            invalidate();
            // Runs on while fading out after a pause, then stops.
            if (playing || getAlpha() > 0) postOnAnimation(this);
        }
    };

    /** The painted streaks, each cut to what it lights up. */
    private static final class Streaks {
        final float disc;
        final int size;  // The whole ring's width.
        final Bitmap[] pictures = new Bitmap[LENGTHS.length];
        final int[] lefts = new int[LENGTHS.length];  // How far each is in from the ring's left.

        Streaks(float disc) {
            this.disc = disc;
            size = (int) Math.ceil(2 * (disc + OUTSIDE * disc / RADIUS));
            for (int i = 0; i < pictures.length; i++) pictures[i] = paint(i);
        }

        /** Turns; the length is where it has about half faded. */
        private static float spread(float length) {
            return length / 2.5f;
        }

        /**
         * One streak centred on the top of the circle, as transparency only: a bright line on the
         * disc's edge with a soft bloom, both thinning towards the ends.
         */
        private Bitmap paint(int i) {
            float unit = disc / RADIUS, spread = spread(LENGTHS[i]);
            float inner = disc - INSIDE * unit, outer = disc + OUTSIDE * unit;
            double reach = Math.min(.5, 3 * spread) * 2 * Math.PI;
            int height = (int) Math.ceil(outer - inner * Math.cos(reach));
            height = Math.max(1, Math.min(size, height));
            if (reach < Math.PI / 2) {
                lefts[i] = Math.max(0, (int) (size / 2f - outer * Math.sin(reach)) - 1);
            }
            int width = size - 2 * lefts[i];
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
            int stride = bitmap.getRowBytes();
            byte[] pixels = new byte[stride * height];
            for (int row = 0; row < height; row++) {
                for (int column = 0; column < width; column++) {
                    float x = column + lefts[i] + .5f - size / 2f, y = row + .5f - size / 2f;
                    float square = x * x + y * y;  // Most are outside the ring: skip those fast.
                    if (square <= inner * inner || square >= outer * outer) continue;
                    float d = ((float) Math.sqrt(square) - disc) / unit;
                    double turns = Math.atan2(x, -y) / (2 * Math.PI) / spread;
                    double along = Math.exp(-turns * turns / 2);
                    double line = Math.exp(-d * d / (d < 0 ? 2.6 : 3.2));
                    double bloom = Math.exp(-d * d / (d < 0 ? 10 : 30));
                    double edge = Math.min(1, Math.min(d + INSIDE, OUTSIDE - d) / 3);
                    double a = along * (line + .5 * along * bloom) * edge;
                    pixels[row * stride + column] =
                            (byte) Math.round(255 * Math.max(0, Math.min(1, a)));
                }
            }
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels));
            return bitmap;
        }
    }

    private static Streaks last;  // Kept for the next time the widget opens.

    Glow(Context context, float discRadius) {
        super(context);
        disc = discRadius;
        setAlpha(0);
        if (last == null || last.disc != discRadius) last = new Streaks(discRadius);
        streaks = last;
    }

    /** The cover's two colours, made vivid: a thin line of pale colour looks white. */
    void colors(int main, int other) {
        first = vivid(main);
        second = vivid(other);
        invalidate();
    }

    private static int vivid(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.max(hsv[1], .88f);
        hsv[2] = 1;
        return Color.HSVToColor(hsv);
    }

    void setPlaying(boolean value) {
        if (value == playing) return;
        playing = value;
        if (fade != null) fade.cancel();
        fade = ObjectAnimator.ofFloat(this, ALPHA, value ? 1 : 0).setDuration(FADE_MS);
        fade.start();
        removeCallbacks(tick);
        postOnAnimation(tick);
    }

    /** Out at once, with no fade. */
    void stop() {
        if (fade != null) fade.cancel();
        removeCallbacks(tick);
        playing = false;
        setAlpha(0);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        playing = false;
        super.onDetachedFromWindow();
    }

    /** So that the fade does not need a layer of its own. */
    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float seconds = SystemClock.uptimeMillis() % (long) (GlowPath.SECONDS * 1000) / 1000f;
        float[] colour = GlowPath.colour(seconds * 30), white = GlowPath.white(seconds * 30);
        // The colour streak: the second colour, with the main one brightest a little ahead.
        draw(canvas, colour[0], colour[1], second, colour[2]);
        draw(canvas, colour[0] + .025f, colour[1] * .6f, first, colour[2]);
        // The white streak, with the colours showing round its ends.
        draw(canvas, white[0], white[1] * 1.9f, second, .8f);
        draw(canvas, white[0] + .02f, white[1] * 1.3f, first, .5f);
        draw(canvas, white[0], white[1], Color.WHITE, white[2]);
    }

    /** A streak of any length, mixed from the two painted ones nearest to it. */
    private void draw(Canvas canvas, float position, float length, int color, float strength) {
        int i = 0;
        while (i < LENGTHS.length - 2 && length > LENGTHS[i + 1]) i++;
        float longer = Math.max(0, Math.min(1,
                (length - LENGTHS[i]) / (LENGTHS[i + 1] - LENGTHS[i])));
        float middle = getWidth() / 2f;
        int saved = canvas.save();
        canvas.rotate(360 * position, middle, middle);
        for (int k = 0; k < 2; k++) {
            float part = strength * (k == 0 ? 1 - longer : longer);
            if (part <= .01f) continue;
            paint.setColor(color);
            paint.setAlpha(Math.round(255 * part));
            float top = middle - streaks.size / 2f;
            canvas.drawBitmap(streaks.pictures[i + k], top + streaks.lefts[i + k], top, paint);
        }
        canvas.restoreToCount(saved);
    }
}
