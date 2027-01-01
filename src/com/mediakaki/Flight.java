package com.mediakaki;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Carries the title and artist between their place in the card and the top row. */
final class Flight extends View {
    /** Where a line of text is: left edge, middle height, text size, and where it is cut off. */
    static final class Place {
        final float x, middle, size, right, alpha;

        Place(float x, float middle, float size, float right, float alpha) {
            this.x = x;
            this.middle = middle;
            this.size = size;
            this.right = right;
            this.alpha = alpha;
        }
    }

    private static final int MS = 650;

    private final Paint[] paints = new Paint[2];
    private final String[] words = new String[2];
    private final int[] alphas = new int[2];
    private Place[] from, to;
    private boolean up;
    private float t;
    private ValueAnimator moving;

    Flight(Context context, Ui ui) {
        super(context);
        for (int i = 0; i < 2; i++) {
            paints[i] = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG
                    | Paint.LINEAR_TEXT_FLAG);
            paints[i].setTypeface(i == 0 ? ui.display : ui.regular);
            paints[i].setColor(i == 0 ? Ui.INK : Ui.ink(.62f));
            alphas[i] = paints[i].getAlpha();
        }
    }

    void start(String title, String artist, Place[] from, Place[] to, boolean up, Runnable end) {
        cancel();
        words[0] = title;
        words[1] = artist;
        this.from = from;
        this.to = to;
        this.up = up;
        moving = ValueAnimator.ofFloat(0, 1);
        moving.setDuration(MS);
        moving.setInterpolator(new PathInterpolator(.65f, 0, .25f, 1));
        moving.addUpdateListener(a -> {
            t = (float) a.getAnimatedValue();
            invalidate();
        });
        moving.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                moving = null;
                invalidate();
                end.run();
            }
        });
        t = 0;
        moving.start();
    }

    /** Drops the flight without running its end. */
    void cancel() {
        if (moving == null) return;
        moving.removeAllListeners();
        moving.cancel();
        moving = null;
        invalidate();
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (moving == null) return;
        for (int i = 0; i < 2; i++) {
            Place a = from[i], b = to[i];
            float x = mix(a.x, b.x, t), middle = mix(a.middle, b.middle, t);
            if (i == 1) {
                // The artist swings wide, sideways first going up and down first coming back,
                // so that it stays clear of the title.
                float bend = 4 * t * (1 - t) * .35f;
                x += (b.x - a.x) * (up ? bend : -bend);
                middle += (b.middle - a.middle) * (up ? -bend * .6f : bend * .6f);
            }
            Paint p = paints[i];
            p.setTextSize(mix(a.size, b.size, t));
            p.setAlpha(Math.round(alphas[i] * mix(a.alpha, b.alpha, t)));
            // The top row ends before the buttons: nothing may pass under them on the way.
            float top = up ? b.right : a.right, wide = up ? a.right : b.right;
            float nearTop = up ? t : 1 - t;
            float right = mix(wide, top, Math.min(1, nearTop * 2));
            Paint.FontMetrics m = p.getFontMetrics();
            canvas.save();
            canvas.clipRect(0, 0, right, getHeight());
            float baseline = middle - (m.ascent + m.descent) / 2;
            canvas.drawText(words[i], x, baseline, p);
            if (i == 1 && !words[i].isEmpty()) {
                // The dot comes in as the artist nears its place beside the title.
                p.setAlpha(Math.round(p.getAlpha() * Math.max(0, nearTop * 3 - 2)));
                String dot = Ui.Marquee.DOT;
                canvas.drawText(dot, x - p.measureText(dot), baseline, p);
            }
            canvas.restore();
        }
    }
}
