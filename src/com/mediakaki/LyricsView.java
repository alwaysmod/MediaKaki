package com.mediakaki;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * The line being sung, large, with the next one close under it. The current line lights up from
 * the left over its time, and scrolls as it does if it is too wide. Until the first line, three
 * dots fill with colour one after another, counting down to it.
 */
final class LyricsView extends View {
    private static final float ROW = 37, BIG = 31, SMALL = 23, FADE = 28;  // dp
    private static final long MOVE_MS = 450, LONGEST_SWEEP_MS = 8000;
    private static final String WAITING = "\u2022 \u2022 \u2022";  // Before the first words.
    private final Rect dot = new Rect();  // The ink of one of them.

    private final float density;
    private final Paint paint = new Paint(
            Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG);
    private Lyrics lyrics;
    private int first = Ui.CYAN, second = Ui.VIOLET;
    private long position, at, movedAt;
    private float rate;  // How fast the song is moving; 0 while it stands still.
    private boolean animations = true, sweeping;
    private int line = -2;  // Which was current when last drawn.

    LyricsView(Context context, Ui ui) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        paint.setTypeface(ui.display);
    }

    void set(Lyrics value) {
        if (value == lyrics) return;
        lyrics = value;
        line = -2;
        movedAt = 0;
        invalidate();
    }

    void sync(long position, float rate) {
        this.position = position;
        this.rate = rate;
        at = SystemClock.uptimeMillis();
        invalidate();
    }

    void setAnimations(boolean on) {
        animations = on;
        invalidate();
    }

    void colors(int first, int second) {
        this.first = first;
        this.second = second;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (lyrics == null) return;
        long now = position + (long) (Math.max(0, SystemClock.uptimeMillis() - at) * rate);
        int current = lyrics.index(now);
        if (current != line) {
            // Only the step to the next line moves; a seek just shows the new place.
            movedAt = animations && current == line + 1 && line > -2 ? SystemClock.uptimeMillis() : 0;
            line = current;
        }
        float moved = movedAt == 0 ? 1
                : Math.min(1, (SystemClock.uptimeMillis() - movedAt) / (float) MOVE_MS);
        float eased = 1 - (1 - moved) * (1 - moved) * (1 - moved);
        float row = ROW * density, up = (1 - eased) * row;

        if (moved < 1) {  // The line just sung leaves upwards.
            if (current == 0) dots(canvas, lyrics.time(0), up - row, BIG, 1 - eased);
            else small(canvas, words(current - 1), up - row, BIG, Ui.ink(.42f * (1 - eased)));
        }
        boolean over = false;
        sweeping = false;
        if (current < 0) dots(canvas, now, up, BIG, 1);
        else over = draw(canvas, current, now, up, SMALL + (BIG - SMALL) * eased);
        small(canvas, words(current + 1), up + row, SMALL, Ui.ink(.42f));

        if (moved < 1 || rate > 0 && sweeping && (animations || over)) {
            postInvalidateOnAnimation();
        } else if (rate > 0 && current < 0) {
            postInvalidateDelayed(Math.max(16, (long) (untilDotsChange(now) / rate)));
        } else if (rate > 0 && current + 1 < lyrics.size()) {
            // Fully lit: nothing changes until the next line.
            postInvalidateDelayed(Math.max(10, (long) ((lyrics.time(current + 1) - now) / rate)));
        }
    }

    private String words(int index) {
        return index < lyrics.size() ? lyrics.text(index) : "";
    }

    /**
     * The countdown before the first line: grey dots that fill with the cover's colours. Each is
     * one circle with a hard-edged gradient; clipped text lit all three as a fill started.
     */
    private void dots(Canvas canvas, long now, float top, float size, float alpha) {
        paint.setTextSize(size * density);
        paint.getTextBounds(WAITING, 0, 1, dot);
        float baseline = baseline(top), width = paint.measureText(WAITING);
        float radius = dot.width() / 2f, y = baseline + dot.exactCenterY();
        int grey = Ui.ink(.35f * alpha);
        paint.setColor(-1);
        for (int i = 0; i < 3; i++) {
            float x = paint.measureText(WAITING, 0, 2 * i) + dot.exactCenterX();
            float part = lyrics.dot(i, now);
            if (!animations) part = part > 0 ? 1 : 0;
            int from = faded(mix(first, second, (x - radius) / width), alpha);
            int to = faded(mix(first, second, (x + radius) / width), alpha);
            paint.setShader(new LinearGradient(x - radius, 0, x + radius, 0,
                    new int[] {from, to, grey, grey}, new float[] {0, part, part, 1},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, radius, paint);
        }
    }

    private static int mix(int from, int to, float part) {
        return Color.rgb(
                Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * part),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * part),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * part));
    }

    private static int faded(int color, float alpha) {
        return color & 0x00FFFFFF | Math.round(alpha * 255) << 24;
    }

    /** Song time until the dots look different: the next pixel, or without animation the next dot. */
    private float untilDotsChange(long now) {
        float third = lyrics.time(0) / 3f;
        if (animations) return third / Math.max(1, dot.width());
        return ((long) (Math.max(0, now) / third) + 1) * third - now + 1;
    }

    private float baseline(float top) {
        Paint.FontMetrics m = paint.getFontMetrics();
        return top + (ROW * density - m.ascent - m.descent) / 2;
    }

    private void small(Canvas canvas, String text, float top, float size, int color) {
        paint.setTextSize(size * density);
        paint.setShader(null);
        paint.setColor(color);
        float end = getWidth();
        if (paint.measureText(text) > end) {
            paint.setShader(new LinearGradient(end - FADE * density, 0, end, 0,
                    color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        }
        canvas.drawText(text, 0, baseline(top), paint);
    }

    /** The current line. Returns whether it has to scroll. */
    private boolean draw(Canvas canvas, int current, long now, float top, float size) {
        String text = words(current);
        paint.setTextSize(size * density);
        float width = paint.measureText(text), over = width - getWidth();
        long start = lyrics.time(current);
        long length = current + 1 < lyrics.size() ? lyrics.time(current + 1) - start
                : LONGEST_SWEEP_MS;
        float part = Math.min(1, (now - start) * 1.1f
                / Math.max(1, Math.min(length, LONGEST_SWEEP_MS)));
        float scroll = over > 0 ? over * Math.max(0, Math.min(1, (part - .3f) / .55f)) : 0;
        float lit = width * part - scroll, baseline = baseline(top);

        canvas.save();
        canvas.clipRect(lit, 0, getWidth(), getHeight());
        paint.setShader(null);
        paint.setColor(Ui.INK);
        canvas.drawText(text, -scroll, baseline, paint);
        canvas.restore();
        if (lit > 0) {
            canvas.save();
            canvas.clipRect(0, 0, lit, getHeight());
            paint.setColor(-1);
            paint.setShader(new LinearGradient(-scroll, 0, -scroll + width, 0, first, second,
                    Shader.TileMode.CLAMP));
            canvas.drawText(text, -scroll, baseline, paint);
            canvas.restore();
        }
        sweeping = part < 1;
        return over > 0;
    }
}
