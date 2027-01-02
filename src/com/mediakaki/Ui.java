package com.mediakaki;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** RadioKaki's Obsidian design language, cut down to what this app uses. */
final class Ui {
    static final int BASE = 0xFF0A0E16;
    static final int INK = 0xFFF4F7FF;
    static final int CYAN = 0xFF22D3EE;
    static final int VIOLET = 0xFF8B5CF6;
    static final int ON_ACCENT = 0xFF07131F;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Context context;
    private final float density;
    final Typeface display, regular, semibold, heavy;

    Ui(Context context) {
        this.context = context;
        density = context.getResources().getDisplayMetrics().density;
        display = font("space", "'wght' 700");
        regular = font("inter", "'wght' 400");
        semibold = font("inter", "'wght' 600");
        heavy = font("inter", "'wght' 800");
    }

    private Typeface font(String name, String variation) {
        return new Typeface.Builder(context.getAssets(), "fonts/" + name + ".ttf")
                .setFontVariationSettings(variation).build();
    }

    int dp(float value) {
        return Math.round(value * density);
    }

    /** Muted ink, as used for secondary text. */
    static int ink(float alpha) {
        return Color.argb(Math.round(alpha * 255), 226, 234, 255);
    }

    /** One line, sized in dp so that the user's font size does not break fixed layouts. */
    TextView text(Typeface face, float size, int color) {
        TextView t = new TextView(context);
        t.setTypeface(face);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    GradientDrawable fill(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    GradientDrawable box(int color, int stroke, float radius) {
        GradientDrawable d = fill(color, radius);
        d.setStroke(dp(1), stroke);
        return d;
    }

    GradientDrawable gradient(float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {CYAN, VIOLET});
        d.setCornerRadius(dp(radius));
        return d;
    }

    Drawable ripple(Drawable content, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x3322D3EE), content, fill(-1, radius));
    }

    Drawable glass(float radius) {
        return ripple(box(0x0DFFFFFF, 0x17FFFFFF, radius), radius);
    }

    /** Deep charcoal with soft cyan light top left and violet on the right. */
    Drawable backdrop(float reach) {
        return new LayerDrawable(new Drawable[] {
                fill(BASE, 0), glow(0x3822D3EE, 0f, 0f, reach), glow(0x388B5CF6, 1f, .4f, reach)});
    }

    private GradientDrawable glow(int color, float x, float y, float reach) {
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setColors(new int[] {color, color & 0x00FFFFFF});
        g.setGradientCenter(x, y);
        g.setGradientRadius(dp(reach));
        return g;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(context);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams size(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, float left, float top,
            float right, float bottom) {
        p.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return p;
    }

    ImageButton button(int drawable, String label, int color, Drawable background) {
        ImageButton b = new ImageButton(context);
        b.setImageResource(drawable);
        b.setColorFilter(color);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setBackground(background);
        b.setContentDescription(label);
        return b;
    }

    /** A gradient progress line. */
    static final class Progress extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private float fraction;
        private int from = CYAN, to = VIOLET;

        Progress(Context context) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
        }

        void set(float fraction) {
            fraction = Math.max(0, Math.min(1, fraction));
            if (fraction == this.fraction) return;
            this.fraction = fraction;
            invalidate();
        }

        void colors(int from, int to) {
            this.from = from;
            this.to = to;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), y = getHeight() / 2f, half = 2 * density;
            paint.setShader(null);
            paint.setColor(0x1AFFFFFF);
            canvas.drawRoundRect(0, y - half, w, y + half, half, half, paint);
            paint.setColor(-1);
            paint.setShader(new LinearGradient(0, 0, w, 0, from, to, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(0, y - half, w * fraction, y + half, half, half, paint);
        }
    }

    /**
     * One line of text that scrolls round when it does not fit. TextView's own marquee needs
     * window focus, which an overlay does not take.
     */
    /** How tall the capitals are, unrounded. */
    static float capHeight(Paint paint) {
        Paint large = new Paint(paint);
        large.setTextSize(1000);
        Rect ink = new Rect();
        large.getTextBounds("H", 0, 1, ink);
        return ink.height() * paint.getTextSize() / 1000;
    }

    static final class Marquee extends View {
        private static final long HOLD_MS = 2000;
        private static final float SPEED = 60, GAP = 60, FADE = 28;  // dp, dp/s
        static final String DOT = "\u00b7 ";  // Before a second part,
        static final float BEFORE_DOT = 6;  // this far after the first (dp).
        private static final float RAMP_MS = 600;  // To reach full speed, and to stop again.

        // Letters may sit between pixels, or a slow scroll moves in uneven whole-pixel steps.
        private final Paint paint = new Paint(
                Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG);
        private Shader fade;
        private final int color;
        private final float density;
        private String text = "", sub = "";  // A second, quieter part may follow the first.
        private Paint subPaint;
        private Shader subFade;
        private int subColor;
        private float width, subAt, capitals;  // The last: how tall they are.
        private long since;

        Marquee(Context context, Typeface face, float size, int color) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
            paint.setTypeface(face);
            paint.setTextSize(size * density);
            paint.setColor(color);
            this.color = color;
        }

        void second(Typeface face, float size, int color) {
            subPaint = new Paint(paint);
            subPaint.setTypeface(face);
            subPaint.setTextSize(size * density);
            subPaint.setColor(color);
            subColor = color;
            capitals = capHeight(paint);
        }

        void setText(String value) {
            setText(value, "");
        }

        void setText(String value, String more) {
            if (!more.isEmpty()) more = DOT + more;
            if (value.equals(text) && more.equals(sub)) return;
            text = value;
            sub = more;
            subAt = paint.measureText(value) + BEFORE_DOT * density;
            width = more.isEmpty() ? paint.measureText(value) : subAt + subPaint.measureText(more);
            since = SystemClock.uptimeMillis();
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
            // Painted into the letters, which is far cheaper than fading an off-screen layer.
            fade = new LinearGradient(w - FADE * density, 0, w, 0,
                    color, color & 0x00FFFFFF, Shader.TileMode.CLAMP);
            if (subPaint != null) {
                subFade = new LinearGradient(w - FADE * density, 0, w, 0,
                        subColor, subColor & 0x00FFFFFF, Shader.TileMode.CLAMP);
            }
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            Paint.FontMetrics m = paint.getFontMetrics();
            setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                    (int) Math.ceil(m.descent - m.ascent));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float baseline = -paint.getFontMetrics().ascent;
            if (width <= getWidth()) {
                draw(canvas, 0, baseline, false);
                return;
            }
            float loop = width + GAP * density, speed = SPEED * density;
            float run = loop / speed * 1000 + RAMP_MS;
            // The frame's own time, not the clock now, which varies with when this draw runs.
            long t = Math.max(0, getDrawingTime() - since) % (HOLD_MS + (long) run);
            float x = travelled(Math.max(0, t - HOLD_MS), run, loop, speed / 1000);
            draw(canvas, -x, baseline, true);
            draw(canvas, loop - x, baseline, true);
            if (t < HOLD_MS) postInvalidateDelayed(HOLD_MS - t);  // Nothing moves until then.
            else postInvalidateOnAnimation();  // Every frame: 60 fps on the car's screen.
        }

        private void draw(Canvas canvas, float x, float baseline, boolean faded) {
            // With a second part, the capitals are centred and both stand on the same line.
            if (subPaint != null) baseline = getHeight() / 2f + capitals / 2;
            paint.setShader(faded ? fade : null);
            canvas.drawText(text, x, baseline, paint);
            if (sub.isEmpty()) return;
            subPaint.setShader(faded ? subFade : null);
            canvas.drawText(sub, x + subAt, baseline, subPaint);
        }

        /** Distance scrolled at time t of a run that speeds up, cruises and slows to a stop. */
        private static float travelled(float t, float run, float loop, float speed) {
            float left = run - t;
            if (t < RAMP_MS) return speed * t * t / (2 * RAMP_MS);
            if (left < RAMP_MS) return loop - speed * left * left / (2 * RAMP_MS);
            return speed * (t - RAMP_MS / 2);
        }
    }
}
