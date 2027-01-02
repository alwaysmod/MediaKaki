package com.mediakaki;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;
import java.util.Locale;

/**
 * The floating player. A card the size of the Tesla's media player, with the cover as a disc that
 * hangs slightly outside it. Drag to move, drag the bottom right corner to resize,
 * tap the disc, the title or the source to open its app.
 */
final class Overlay {
    /** The controls the widget drives. */
    interface Host {
        void toggle();
        void skip(int step);
        void openApp();
        void close();
        void toggleLyrics();
    }

    /** What the widget shows. */
    static final class Track {
        String source = "", title = "", artist = "";
        Drawable icon;
        Bitmap art;
        boolean playing;
        boolean placeholder;  // A station's logo and name, while the song is not yet known.
        long position, duration;  // Milliseconds; no progress bar when duration is 0.
        float rate;  // How fast the song is moving; 0 while paused or loading.
        boolean lyricsOn;  // Whether the user wants lyrics.
        Lyrics lyrics;  // Null while looking, or if there are none.
    }

    // The layout is drawn at this height and scaled; all sizes below are in dp of that drawing.
    private static final float PAD = 28;  // Room round the disc for its shadow.
    private static final int HEIGHT = 314;
    private static final float CARD_LEFT = 12.4f, CARD_EDGE = 15;  // The disc's overhang.
    private static final float DISC = 258;
    private static final float NARROWEST = 2.5f, WIDEST = 3.6f, DEFAULT_SHAPE = 737f / 254;

    // On the Screenmate's 1920x1200 split screen the card lands on the Tesla's media player:
    // 704x184 at (1198, 898). The window is that plus the disc's overhang and shadow.
    private static final int CAR_Y = 863, CAR_WIDTH = 737, CAR_HEIGHT = 254;
    // The window's distance from each side there. On the right that puts it at x = 1165; on the
    // left the disc's shadow room already makes the gap.
    private static final int CAR_LEFT_GAP = 0, CAR_RIGHT_GAP = 18;

    private static final float DRAG_ALPHA = .5f;

    // Animation
    private static final int OPEN_MS = 820, CLOSE_MS = 700, TINT_MS = 600;
    // The window ends PAD left of the disc, so a rolling cover shrinks enough to stay inside it.
    private static final float ROLL = 100, ROLLED_SCALE = .4f, PAUSED_SCALE = .95f;

    private final Context service;
    private final Host host;

    private float presence;  // 0 is gone, 1 is fully open.
    private ValueAnimator opening, tinting;
    private boolean closing;
    private FrameLayout card, record, turn, flipper;
    private View shadow, words;
    private Glow glow;
    private Disc leaving;
    private LayerDrawable backdrop;
    private LinearLayout pill;
    private GradientDrawable playFace, pillFace, lyricsFace;
    private int[] tint, goal;
    private Bitmap coloured;  // The cover the colours came from.
    private Track shown;  // What the widget last got.
    private boolean wordsLeaving, flipping;
    private boolean animations;  // Off, everything but long titles changes at once.
    private boolean awake = true;  // Off with the screen.
    private long shownElapsed, shownTotal;  // In seconds; -1 before the first.
    private long rollEnds;
    private int step;  // Which way the last skip on the widget went, and when.
    private long stepAt;

    private Context context;
    private WindowManager windows;
    private Frame frame;
    private WindowManager.LayoutParams params;
    private int screenWidth, screenHeight;  // When the widget was last put in its place.
    private Ui ui;
    private Disc disc;
    private ImageView sourceIcon;
    private TextView source, elapsed, total;
    private Ui.Marquee title, artist;
    private View timing;
    private FrameLayout seat;
    private boolean timed;  // Whether the progress line is, or is on its way to being, shown.
    private AnimatorSet retiming;
    private Ui.Progress progress;
    private ImageButton play, lyricsButton;
    private Ui.Marquee heading;  // Title and artist in the top row, while lyrics show.
    private LyricsView lines;
    private Flight flight;
    private boolean lyricsShown;
    private final Runnable refit = this::fit;
    private final Runnable raise = () -> showLyrics(wantsLyrics(), animations);

    Overlay(Context service, Host host) {
        this.service = service;
        this.host = host;
    }

    boolean isShown() {
        return frame != null && !closing;
    }

    /** Closes the card into the disc, which spins and shrinks away. */
    void hide() {
        if (frame == null || closing) return;
        if (!animations) {
            hideNow();
            return;
        }
        closing = true;
        animatePresence(0, CLOSE_MS);
    }

    /** Without the animation, for when the service stops. */
    void hideNow() {
        if (frame == null) return;
        if (opening != null) {
            opening.removeAllListeners();
            opening.cancel();
        }
        if (tinting != null) tinting.cancel();
        endSwap();
        words.animate().cancel();
        frame.removeCallbacks(raise);
        frame.removeCallbacks(refit);
        flight.cancel();
        lines.animate().cancel();
        disc.stop();
        windows.removeView(frame);
        frame = null;
        closing = false;
    }

    private void animatePresence(float to, int ms) {
        if (opening != null) {
            opening.removeAllListeners();
            opening.cancel();
        }
        opening = ValueAnimator.ofFloat(presence, to);
        opening.setDuration(Math.round(ms * Math.abs(to - presence)));
        opening.setInterpolator(new LinearInterpolator());
        opening.addUpdateListener(a -> setPresence((float) a.getAnimatedValue()));
        if (to == 0) {
            opening.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    hideNow();
                }
            });
        }
        opening.start();
    }

    /** The disc spins up to size first, then the card opens out from behind it. */
    private void setPresence(float value) {
        presence = value;
        float ms = value * OPEN_MS;
        float rolled = easeOut(ms / 560), open = easeOut((ms - 300) / 520);
        // Clockwise, as when playing, both coming and going: so add up the movement either way.
        float moved = Math.abs(rolled - record.getScaleX());
        turn.setRotation((turn.getRotation() + 260 * moved) % 360);
        // Scaled about its own centre: moving it sideways would cut it off at the window's edge.
        record.setScaleX(rolled);
        record.setScaleY(rolled);
        record.setAlpha(rolled);
        card.setAlpha(open);
        card.setTag(open);
        card.invalidateOutline();
    }

    private static float easeOut(float t) {
        float left = 1 - Math.max(0, Math.min(1, t));
        return 1 - left * left * left;
    }

    void show() {
        if (frame != null) {
            if (closing) {  // Wanted again while on its way out.
                closing = false;
                animatePresence(1, OPEN_MS);
            }
            return;
        }
        shown = null;
        tint = goal = null;
        coloured = null;
        wordsLeaving = false;
        presence = 0;
        context = service;
        if (Build.VERSION.SDK_INT >= 30) {
            Display display = service.getSystemService(DisplayManager.class)
                    .getDisplay(Display.DEFAULT_DISPLAY);
            context = service.createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        }
        windows = context.getSystemService(WindowManager.class);
        ui = new Ui(context);
        frame = new Frame(context);
        frame.addView(build());

        SharedPreferences p = Settings.of(service);
        animations = p.getBoolean(Settings.ANIMATE, true);
        params = new WindowManager.LayoutParams(0, 0,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        settle();
        setPresence(animations ? 0 : 1);
        if (!animations) turn.setRotation(0);  // Opening turns the disc; still, it stands upright.
        try {
            windows.addView(frame, params);
        } catch (RuntimeException e) {
            frame = null;  // So that it is tried again.
            throw e;
        }
        if (animations) animatePresence(1, OPEN_MS);
    }

    private static boolean car(DisplayMetrics screen) {
        return screen.widthPixels == 1920 && screen.heightPixels == 1200;
    }

    private int defaultWidth(DisplayMetrics screen) {
        return Math.max(ui.dp(320), Math.min(ui.dp(804), Math.round(screen.widthPixels * .6f)));
    }

    private DisplayMetrics screen() {
        DisplayMetrics m = new DisplayMetrics();
        windows.getDefaultDisplay().getRealMetrics(m);
        return m;
    }

    private void keepOnScreen() {
        DisplayMetrics screen = screen();
        params.width = Math.min(params.width, screen.widthPixels);
        params.x = Math.max(0, Math.min(params.x, screen.widthPixels - params.width));
        params.y = Math.max(0, Math.min(params.y, screen.heightPixels - params.height));
        if (frame != null && frame.isAttachedToWindow()) windows.updateViewLayout(frame, params);
    }

    private int sideX(DisplayMetrics screen, int width) {
        boolean car = car(screen);
        return WidgetState.sideX(Settings.of(service).getBoolean(Settings.LEFT, false),
                screen.widthPixels, width, car ? CAR_LEFT_GAP : ui.dp(16),
                car ? CAR_RIGHT_GAP : ui.dp(16));
    }

    /**
     * Whatever changed about the screen. The new size reaches the widget's window at some moment
     * after the news of it, so look again a little later.
     */
    void screenChanged() {
        if (frame == null) return;
        fit();
        frame.removeCallbacks(refit);
        frame.postDelayed(refit, 700);
    }

    /** Only another size, as after rotating, moves the widget. */
    private void fit() {
        if (frame == null) return;
        DisplayMetrics screen = screen();
        if (screen.widthPixels != screenWidth || screen.heightPixels != screenHeight) settle();
    }

    /**
     * Puts the widget where it was dragged, or at its starting place, at its size: also after the
     * side is chosen or the screen rotates. What does not fit this way round is not remembered, so
     * rotating back brings it back.
     */
    void settle() {
        if (frame == null) return;
        SharedPreferences p = Settings.of(service);
        DisplayMetrics screen = screen();
        screenWidth = screen.widthPixels;
        screenHeight = screen.heightPixels;
        boolean car = car(screen);
        int width = p.getInt("width", car ? CAR_WIDTH : defaultWidth(screen));
        int height = p.getInt("height", car ? CAR_HEIGHT : Math.round(width / DEFAULT_SHAPE));
        if (width > screen.widthPixels) {
            height = Math.round((float) height * screen.widthPixels / width);
            width = screen.widthPixels;
        }
        params.width = width;
        params.height = height;
        params.x = p.getInt("x", sideX(screen, width));
        params.y = p.getInt("y", car ? CAR_Y : screen.heightPixels - height - ui.dp(64));
        keepOnScreen();
    }

    /** Back to the chosen side, at the starting height and size. */
    private void snapBack() {
        SharedPreferences.Editor edit = Settings.of(service).edit();
        Settings.forgetPosition(edit);
        edit.apply();
        settle();
    }

    private void remember(boolean resized) {
        SharedPreferences.Editor edit = Settings.of(service).edit()
                .putInt("x", params.x).putInt("y", params.y);
        // Only then: it may be smaller for now, to fit the screen this way round.
        if (resized) edit.putInt("width", params.width).putInt("height", params.height);
        edit.apply();
    }

    /** After the choice in the app changes. */
    void setAnimations(boolean on) {
        if (frame == null || on == animations) return;
        animations = on;
        if (!on) still();
        if (shown == null) return;
        spin();
        lines.setAnimations(on);
    }

    private void spin() {
        boolean on = animations && awake && shown.playing;
        disc.setSpinning(on);
        glow.setPlaying(on);
    }

    /**
     * While the widget cannot be seen nothing should move. Under the lock screen its window may
     * still be drawn, so the view is hidden too, which ends the scrolling names and lines.
     */
    void setAwake(boolean on) {
        awake = on;
        if (frame == null) return;
        frame.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        if (shown == null) return;
        if (on) {
            spin();
        } else {
            disc.stop();
            glow.stop();
        }
    }

    /** Ends whatever is moving, where it would have ended. */
    private void still() {
        if (closing) {
            hideNow();
            return;
        }
        if (opening != null) opening.cancel();
        setPresence(1);
        endSwap();
        words.animate().cancel();
        words.setAlpha(1);
        words.setTranslationY(0);
        wordsLeaving = false;
        disc.stop();
        disc.setRotation(0);
        turn.setRotation(0);
        glow.stop();
        if (shown == null) return;
        title.setText(shown.title);
        artist.setText(shown.artist);
        heading.setText(shown.title, shown.artist);
        frame.removeCallbacks(raise);
        showLyrics(wantsLyrics(), false);
        disc.setImage(shown.art);
        settle(shown.playing, false);
        if (tinting != null) tinting.cancel();
        goal = null;
        recolour(shown.art, false);
    }

    // Layout

    private View build() {
        FrameLayout root = new FrameLayout(context);
        root.setClipChildren(false);

        card = new FrameLayout(context);
        backdrop = (LayerDrawable) ui.backdrop(360);
        card.setBackground(backdrop);  // Opaque, so nothing underneath shows through.
        card.setForeground(ui.box(Color.TRANSPARENT, 0x1FFFFFFF, 18));
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                Object open = view.getTag();  // How much of the card is out.
                float part = open == null ? 1 : (float) open;
                outline.setRoundRect(0, 0, Math.round(view.getWidth() * part), view.getHeight(),
                        ui.dp(18));
            }
        });
        card.setClipToOutline(true);
        card.addView(body(), new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        lyricsShown = false;
        lines = new LyricsView(context, ui);
        lines.setVisibility(View.INVISIBLE);
        lines.setOnClickListener(v -> host.openApp());
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(Ui.MATCH, ui.dp(74));
        under.setMargins(ui.dp(267), ui.dp(53), ui.dp(22), 0);
        card.addView(lines, under);
        flight = new Flight(context, ui);
        card.addView(flight, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        card.addView(corner(), new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP,
                Gravity.TOP | Gravity.RIGHT));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH);
        at.setMargins(ui.dp(PAD + CARD_LEFT), ui.dp(PAD + CARD_EDGE), 0, ui.dp(PAD + CARD_EDGE));
        root.addView(card, at);

        // Showing and hiding scale the whole record; pausing scales the shadow and the disc's
        // holder; a track change moves the disc inside that.
        record = new FrameLayout(context);
        record.setClipChildren(false);
        root.addView(record,
                new FrameLayout.LayoutParams(ui.dp(DISC + 2 * PAD), ui.dp(DISC + 2 * PAD)));
        shadow = new Shadow(context);
        record.addView(shadow, Ui.MATCH, Ui.MATCH);
        turn = new FrameLayout(context);
        turn.setClipChildren(false);
        flipper = new FrameLayout(context);
        flipper.setClipChildren(false);
        disc = new Disc(context);
        disc.setOnClickListener(v -> {
            press(flipper, 0);
            host.openApp();
        });
        flipper.addView(disc, Ui.MATCH, Ui.MATCH);
        turn.addView(flipper, Ui.MATCH, Ui.MATCH);
        FrameLayout.LayoutParams spot = new FrameLayout.LayoutParams(ui.dp(DISC), ui.dp(DISC));
        spot.setMargins(ui.dp(PAD), ui.dp(PAD), 0, 0);
        record.addView(turn, spot);
        // Above the disc and outside what turns, so that it keeps its own path.
        glow = new Glow(context, ui.dp(DISC) / 2f);
        record.addView(glow, Ui.MATCH, Ui.MATCH);
        return root;
    }

    private View body() {
        LinearLayout body = ui.column();
        // The left padding leaves room for the disc.
        body.setPadding(ui.dp(267), 0, ui.dp(22), ui.dp(12));

        pill = ui.row();
        pillFace = ui.box(0x1F22D3EE, 0x5222D3EE, 99);
        pill.setBackground(pillFace);
        pill.setPadding(ui.dp(4), ui.dp(4), ui.dp(13), ui.dp(4));
        sourceIcon = new ImageView(context);
        pill.addView(sourceIcon, Ui.size(ui.dp(22), ui.dp(22)));
        source = ui.text(ui.heavy, 13, Ui.INK);
        source.setAllCaps(true);
        source.setLetterSpacing(.14f);
        source.setMaxWidth(ui.dp(360));
        pill.addView(source, ui.margins(Ui.size(Ui.WRAP, Ui.WRAP), 8, 0, 0, 0));
        // The space above and below the pill also takes the tap: the pill alone is too small.
        FrameLayout open = new FrameLayout(context);
        open.setPadding(0, ui.dp(12), 0, ui.dp(16));
        open.addView(pill, new FrameLayout.LayoutParams(Ui.WRAP, ui.dp(30)));
        open.setOnClickListener(v -> {
            press(pill, 0);
            host.openApp();
        });
        LinearLayout top = ui.row();
        top.addView(open, Ui.size(Ui.WRAP, Ui.WRAP));
        heading = new Ui.Marquee(context, ui.display, 19, Ui.INK);
        heading.second(ui.regular, 17, Ui.ink(.6f));
        heading.setVisibility(View.INVISIBLE);
        heading.setOnClickListener(v -> host.openApp());
        // Ends short of the three buttons in the corner. The bottom margin puts its middle on the
        // chip's: a centred row moves a view up by the whole margin, and the middle is 2 above.
        top.addView(heading, ui.margins(new LinearLayout.LayoutParams(0, Ui.WRAP, 1),
                12, 0, 158, 2));
        body.addView(top, Ui.size(Ui.MATCH, Ui.WRAP));

        LinearLayout text = ui.column();
        title = new Ui.Marquee(context, ui.display, 32, Ui.INK);
        text.addView(title, Ui.size(Ui.MATCH, Ui.WRAP));
        artist = new Ui.Marquee(context, ui.regular, 18, Ui.ink(.62f));
        text.addView(artist, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 3, 0, 0));
        title.setPivotX(0);
        artist.setPivotX(0);
        text.setOnClickListener(v -> {
            press(title, 0);
            press(artist, 0);
            host.openApp();
        });
        words = text;
        // Raised a little: centred by eye between the source button and the progress line.
        // Moved down as one when there is no progress line. Moving the two names inside their
        // column would have it cut off the artist.
        // Nor is the column cut off at the wrapper's edge as new names slide up into it.
        body.setClipChildren(false);
        seat = new FrameLayout(context);
        seat.addView(text, Ui.MATCH, Ui.WRAP);
        body.addView(seat, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, -5, 0, 0));

        body.addView(new View(context), new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));

        LinearLayout line = ui.row();
        shownElapsed = shownTotal = -1;
        elapsed = ui.text(ui.semibold, 13, Ui.ink(.62f));
        line.addView(elapsed);
        progress = new Ui.Progress(context);
        line.addView(progress, ui.margins(new LinearLayout.LayoutParams(0, ui.dp(16), 1),
                12, 0, 12, 0));
        total = ui.text(ui.semibold, 13, Ui.ink(.62f));
        line.addView(total);
        timing = line;
        timed = true;
        retiming = null;
        body.addView(line);

        LinearLayout controls = ui.row();
        ImageButton previous = control(R.drawable.ic_prev, "Previous", ui.glass(20));
        previous.setOnClickListener(v -> {
            press(previous, -1);
            skip(-1);
        });
        playFace = ui.gradient(20);
        play = control(R.drawable.ic_pause, "Play or pause", ui.ripple(playFace, 20));
        play.setColorFilter(Ui.ON_ACCENT);
        play.setOnClickListener(v -> {
            press(play, 0);
            host.toggle();
        });
        ImageButton next = control(R.drawable.ic_next, "Next", ui.glass(20));
        next.setOnClickListener(v -> {
            press(next, 1);
            skip(1);
        });
        controls.addView(previous, new LinearLayout.LayoutParams(0, ui.dp(54), 165));
        controls.addView(play, ui.margins(new LinearLayout.LayoutParams(0, ui.dp(54), 230),
                23, 0, 23, 0));
        controls.addView(next, new LinearLayout.LayoutParams(0, ui.dp(54), 165));
        body.addView(controls, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 8, 0, 0));
        return body;
    }

    private ImageButton control(int icon, String label, Drawable back) {
        ImageButton b = ui.button(icon, label, Ui.INK, back);
        b.setPadding(0, ui.dp(11), 0, ui.dp(11));
        return b;
    }

    private void skip(int way) {
        step = way;
        stepAt = SystemClock.uptimeMillis();
        host.skip(way);
    }

    /** The button dips and springs back; the skip icons also nudge their way. */
    private void press(View button, int way) {
        if (!animations) return;
        button.setScaleX(.92f);
        button.setScaleY(.92f);
        button.animate().scaleX(1).scaleY(1).setDuration(320)
                .setInterpolator(new OvershootInterpolator(4));
        if (way == 0) return;
        ValueAnimator nudge = ValueAnimator.ofInt(0, -way * ui.dp(12), 0);
        nudge.setDuration(320);
        nudge.addUpdateListener(a -> button.setScrollX((int) a.getAnimatedValue()));
        nudge.start();
    }

    /** Snap back and close: drawn as tall as the source pill, with a larger area to touch. */
    private View corner() {
        LinearLayout row = ui.row();
        row.setPadding(0, ui.dp(3), ui.dp(16), 0);
        lyricsButton = small(R.drawable.ic_lyrics, "Lyrics");
        lyricsButton.setOnClickListener(v -> {
            press(lyricsButton, 0);
            host.toggleLyrics();
        });
        row.addView(lyricsButton, Ui.size(ui.dp(52), ui.dp(48)));
        ImageButton target = small(R.drawable.ic_target, "Back to the starting place");
        target.setOnClickListener(v -> snapBack());
        ImageButton close = small(R.drawable.ic_close, "Hide widget");
        close.setOnClickListener(v -> host.close());
        row.addView(target, Ui.size(ui.dp(52), ui.dp(48)));
        row.addView(close, Ui.size(ui.dp(52), ui.dp(48)));
        return row;
    }

    private void pad(ImageButton b) {
        b.setPadding(ui.dp(17), ui.dp(15), ui.dp(17), ui.dp(15));
    }

    private ImageButton small(int icon, String label) {
        GradientDrawable face = ui.box(0x0DFFFFFF, 0x17FFFFFF, 10);
        ImageButton b = ui.button(icon, label, Ui.ink(.78f), ui.ripple(
                new InsetDrawable(face, ui.dp(6), ui.dp(9), ui.dp(6), ui.dp(9)), 10));
        pad(b);
        return b;
    }

    // State

    void update(Track track) {
        if (!isShown()) return;
        Track before = shown;
        shown = track;
        if (before == null || before.icon != track.icon) sourceIcon.setImageDrawable(track.icon);
        if (before == null || !before.source.equals(track.source)) {
            source.setText(track.source.toUpperCase(Locale.getDefault()));
        }
        boolean newTitle = before != null && !before.title.equals(track.title);
        // The song has been found for the station whose logo is showing.
        boolean found = before != null && before.placeholder && !track.placeholder
                && before.source.equals(track.source);
        if (newTitle && !found && animations) {
            boolean ours = SystemClock.uptimeMillis() - stepAt < 3000;
            roll(ours ? step : 1);
            stepAt = 0;
        } else if (animations && before != null && !flipping && differs(disc.image(), track.art)) {
            flip();  // A better picture for what is already showing.
        }
        if (newTitle && animations) {
            changeWords();
        } else if (!wordsLeaving) {
            title.setText(track.title);
            artist.setText(track.artist);
        }
        lyrics(track, before, newTitle);
        if (!flipping) disc.setImage(track.art);  // Otherwise it changes half way round.
        spin();
        if (before == null || before.playing != track.playing) {
            settle(track.playing, animations && before != null);
        }
        if (!flipping) recolour(track.art, animations && before != null);
        if (before == null || before.playing != track.playing) {
            play.setImageResource(track.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        }
        setProgress(track.position, track.duration, track.rate);
    }

    private boolean wantsLyrics() {
        return shown.lyricsOn && shown.lyrics != null && shown.duration > 0 && !shown.placeholder;
    }

    private void lyrics(Track track, Track before, boolean newTitle) {
        light(track.lyricsOn);
        heading.setText(track.title, track.artist);
        lines.setAnimations(animations);
        if (newTitle) {
            // The new name arrives in the usual place; if its words are ready, it then rises.
            frame.removeCallbacks(raise);
            showLyrics(false, false);
        }
        lines.set(track.lyrics);
        lines.sync(track.position, track.rate);
        if (newTitle && animations) frame.postDelayed(raise, 650);
        else if (!wordsLeaving) showLyrics(wantsLyrics(), animations && before != null);
    }

    /** The button is filled with the cover's colours while lyrics are wanted. */
    private void light(boolean on) {
        if (lyricsButton.isSelected() == on) return;
        lyricsButton.setSelected(on);
        lyricsButton.setColorFilter(on ? Ui.ON_ACCENT : Ui.ink(.78f));
        face(on);
    }

    private void face(boolean on) {
        lyricsFace = on ? ui.gradient(10) : ui.box(0x0DFFFFFF, 0x17FFFFFF, 10);
        if (on && tint != null) lyricsFace.setColors(new int[] {tint[0], tint[1]});
        lyricsButton.setBackground(ui.ripple(
                new InsetDrawable(lyricsFace, ui.dp(6), ui.dp(9), ui.dp(6), ui.dp(9)), 10));
        pad(lyricsButton);  // The new background brought its own, which would enlarge the icon.
    }

    /** Moves the title and artist to the top row and shows the lines, or puts them back. */
    private void showLyrics(boolean on, boolean animate) {
        if (on == lyricsShown && animate) return;
        boolean move = animate && on != lyricsShown && card.getWidth() > 0;
        flight.cancel();
        lines.animate().cancel();
        lyricsShown = on;
        Runnable arrive = () -> {
            words.setVisibility(lyricsShown ? View.INVISIBLE : View.VISIBLE);
            heading.setVisibility(lyricsShown ? View.VISIBLE : View.INVISIBLE);
        };
        lines.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        lines.setAlpha(1);
        if (!move) {
            arrive.run();
            return;
        }
        Flight.Place[] low = {place(title, 32), place(artist, 18)};
        float row = x(heading), end = row + heading.getWidth(), middle = y(heading)
                + heading.getHeight() / 2f;
        float after = row + measure(ui.display, 19, shown.title)
                + ui.dp(Ui.Marquee.BEFORE_DOT);
        float name = after + measure(ui.regular, 17, Ui.Marquee.DOT);
        float base = middle + capHeight(ui.display, 19) / 2;  // Both names stand on it.
        Flight.Place[] high = {
                new Flight.Place(row, landing(ui.display, 19, base), ui.dp(19), end, 1),
                new Flight.Place(Math.min(name, end), landing(ui.regular, 17, base),
                        ui.dp(17), end,
                        after < end ? 1 : 0)};
        words.setVisibility(View.INVISIBLE);
        heading.setVisibility(View.INVISIBLE);
        if (on) {  // In once the title is out of the way.
            lines.setAlpha(0);
            lines.animate().alpha(1).setStartDelay(420).setDuration(300);
        }
        flight.start(shown.title, shown.artist, on ? low : high, on ? high : low, on, arrive);
    }

    private Flight.Place place(View v, float size) {
        float middle = y(v) + v.getHeight() / 2f + drop(shown.duration > 0);
        return new Flight.Place(x(v), middle, ui.dp(size),
                x(v) + v.getWidth(), 1);
    }

    /** Where Flight must end so that the text does not jump as the top row takes over. */
    private float landing(Typeface face, float size, float baseline) {
        Paint.FontMetrics m = paint(face, size).getFontMetrics();
        return baseline + (m.ascent + m.descent) / 2;
    }

    private float capHeight(Typeface face, float size) {
        return Ui.capHeight(paint(face, size));
    }

    private Paint paint(Typeface face, float size) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(face);
        p.setTextSize(ui.dp(size));
        return p;
    }

    /** A view's left edge within the card, as laid out. */
    private float x(View v) {
        float x = 0;
        for (; v != card; v = (View) v.getParent()) x += v.getLeft();
        return x;
    }

    private float y(View v) {
        float y = 0;
        for (; v != card; v = (View) v.getParent()) y += v.getTop();
        return y;
    }

    private float measure(Typeface face, float size, String text) {
        return paint(face, size).measureText(text);
    }

    /** The old cover rolls away to one side as the new one rolls in from the other. */
    private void roll(int way) {
        endSwap();
        rollEnds = SystemClock.uptimeMillis() + 720;
        leaving = new Disc(context);
        leaving.setImage(disc.image());
        leaving.setRotation(disc.getRotation());
        turn.addView(leaving, 0, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        Disc old = leaving;
        old.animate().translationX(-way * ui.dp(ROLL)).rotationBy(-way * 140).alpha(0)
                .scaleX(ROLLED_SCALE).scaleY(ROLLED_SCALE)
                .setDuration(420).setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> turn.removeView(old));

        disc.setTranslationX(way * ui.dp(ROLL));
        disc.setScaleX(ROLLED_SCALE);
        disc.setScaleY(ROLLED_SCALE);
        disc.setAlpha(0);
        disc.animate().translationX(0).scaleX(1).scaleY(1).alpha(1)
                .setStartDelay(120).setDuration(600)
                .setInterpolator(new PathInterpolator(.22f, 1, .36f, 1));
    }

    private static boolean differs(Bitmap a, Bitmap b) {
        return a != null && b != null && a != b && !a.sameAs(b);
    }

    /** Turns the disc over to the new picture, once any roll has brought the old one in. */
    private void flip() {
        flipping = true;
        long wait = Math.max(0, rollEnds - SystemClock.uptimeMillis());
        flipper.animate().rotationY(90).setStartDelay(wait).setDuration(250)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> {
                    flipping = false;
                    disc.setImage(shown.art);
                    recolour(shown.art, true);
                    flipper.setRotationY(-90);
                    flipper.animate().rotationY(0).setStartDelay(0).setDuration(350)
                            .setInterpolator(new PathInterpolator(.22f, 1, .36f, 1));
                });
    }

    private void endSwap() {
        flipper.animate().cancel();
        flipper.setRotationY(0);
        flipping = false;
        rollEnds = 0;
        if (leaving != null) {
            leaving.animate().cancel();
            turn.removeView(leaving);
            leaving = null;
        }
        disc.animate().cancel();
        disc.setTranslationX(0);
        disc.setScaleX(1);
        disc.setScaleY(1);
        disc.setAlpha(1);
    }

    /** The old title and artist slide up and out, the new ones up into place. */
    private void changeWords() {
        wordsLeaving = true;
        words.animate().cancel();
        words.animate().alpha(0).translationY(-ui.dp(14)).setDuration(180).withEndAction(() -> {
            wordsLeaving = false;
            title.setText(shown.title);  // The newest, if it changed again meanwhile.
            artist.setText(shown.artist);
            words.setTranslationY(ui.dp(18));
            words.animate().alpha(1).translationY(0).setDuration(420)
                    .setInterpolator(new DecelerateInterpolator(2));
        });
    }

    /** A paused disc sits a little smaller. */
    private void settle(boolean playing, boolean animate) {
        float scale = playing ? 1 : PAUSED_SCALE;
        for (View v : new View[] {turn, shadow, glow}) {
            v.animate().cancel();
            if (animate) {
                v.animate().scaleX(scale).scaleY(scale).setDuration(500)
                        .setInterpolator(new OvershootInterpolator(3));
            } else {
                v.setScaleX(scale);
                v.setScaleY(scale);
            }
        }
    }

    /** Fades the card's light, the source's pill, the play button and the progress line to the cover. */
    private void recolour(Bitmap art, boolean animate) {
        if (goal != null && art == coloured) return;  // Worked out already.
        coloured = art;
        int[] next = {Ui.CYAN, Ui.VIOLET};
        if (art != null) {
            try {
                Bitmap readable = art.getConfig() == null
                        || art.getConfig() == Bitmap.Config.ARGB_8888
                        ? art : art.copy(Bitmap.Config.ARGB_8888, false);
                Bitmap small = Bitmap.createScaledBitmap(readable, 24, 24, true);
                int[] pixels = new int[24 * 24];
                small.getPixels(pixels, 0, 24, 0, 0, 24, 24);
                next = Palette.of(pixels, Ui.CYAN, Ui.VIOLET);
            } catch (RuntimeException e) {
                Log.w("MediaKaki", "Could not read the cover's colours", e);
            }
        }
        if (Arrays.equals(next, goal)) return;
        goal = next;
        if (tinting != null) tinting.cancel();
        if (!animate || tint == null) {
            paint(next[0], next[1]);
            return;
        }
        int first = tint[0], second = tint[1], toFirst = next[0], toSecond = next[1];
        ArgbEvaluator mix = new ArgbEvaluator();
        tinting = ValueAnimator.ofFloat(0, 1);
        tinting.setDuration(TINT_MS);
        tinting.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            paint((int) mix.evaluate(t, first, toFirst), (int) mix.evaluate(t, second, toSecond));
        });
        tinting.start();
    }

    private void paint(int first, int second) {
        tint = new int[] {first, second};
        glow(1, first);
        glow(2, second);
        pillFace.setColor(alpha(first, 0x1F));
        pillFace.setStroke(ui.dp(1), alpha(first, 0x52));
        playFace.setColors(new int[] {first, second});
        progress.colors(first, second);
        lines.colors(first, second);
        if (lyricsButton.isSelected()) lyricsFace.setColors(new int[] {first, second});
        glow.colors(first, second);
    }

    private void glow(int layer, int color) {
        ((GradientDrawable) backdrop.getDrawable(layer))
                .setColors(new int[] {alpha(color, 0x38), alpha(color, 0)});
    }

    private static int alpha(int color, int alpha) {
        return color & 0x00FFFFFF | alpha << 24;
    }

    void setProgress(long position, long duration, float rate) {
        if (frame == null) return;
        if (shown != null) lines.sync(position, rate);
        showTiming(duration > 0);
        if (duration <= 0) return;
        long at = Math.max(0, Math.min(duration, position));
        progress.set((float) at / duration);
        // Even the same text again would lay the widget out again.
        if (at / 1000 != shownElapsed) elapsed.setText(minutes(shownElapsed = at / 1000));
        if (duration / 1000 != shownTotal) total.setText(minutes(shownTotal = duration / 1000));
    }

    /** How far the title and artist move down when there is no progress line. */
    private float drop(boolean withLine) {
        return withLine ? 0 : ui.dp(14);
    }

    /**
     * Shows or hides the progress line. Without it the title and artist sit midway between the
     * pill and the buttons.
     */
    private void showTiming(boolean on) {
        if (on == timed) return;
        timed = on;
        if (retiming != null) retiming.cancel();
        Animator fade = ObjectAnimator.ofFloat(timing, View.ALPHA, on ? 1 : 0).setDuration(250);
        Animator move = ObjectAnimator.ofFloat(seat, View.TRANSLATION_Y, drop(on));
        move.setDuration(400);
        move.setInterpolator(new DecelerateInterpolator(2));
        // The line is out of the way before the words come down, and they are up before it returns.
        (on ? fade : move).setStartDelay(150);
        retiming = new AnimatorSet();
        retiming.playTogether(fade, move);
        // A player may not know the length for a moment between tracks: wait before hiding.
        if (!on) retiming.setStartDelay(600);
        retiming.start();
        if (!animations || card.getWidth() == 0) retiming.end();
    }

    private static String minutes(long s) {
        return s >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** The disc's drop shadow. It stays still while the disc turns, so it always falls downwards. */
    private final class Shadow extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path hole = new Path();

        Shadow(Context context) {
            super(context);
            paint.setColor(Color.BLACK);
            paint.setShadowLayer(ui.dp(18), 0, ui.dp(5), 0x80000000);
            setLayerType(LAYER_TYPE_SOFTWARE, null);  // Older versions only blur in software.
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float r = getWidth() / 2f, disc = ui.dp(DISC / 2) - 1;
            // Only what falls outside the disc: a rolling cover would show the black circle.
            hole.rewind();
            hole.addCircle(r, r, disc, Path.Direction.CW);
            canvas.clipOutPath(hole);
            canvas.drawCircle(r, r, disc, paint);
        }
    }

    /** Scales the fixed-height layout to the window and handles moving and resizing. */
    private final class Frame extends FrameLayout {
        private final int slop;
        private float downX, downY;
        private int startX, startY, startWidth, startHeight;
        private boolean resizing, moved;

        Frame(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
            setClipChildren(false);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
            float scale = (float) height / ui.dp(HEIGHT);
            View root = getChildAt(0);
            root.measure(MeasureSpec.makeMeasureSpec(Math.round(width / scale), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(ui.dp(HEIGHT), MeasureSpec.EXACTLY));
            root.setPivotX(0);
            root.setPivotY(0);
            root.setScaleX(scale);
            root.setScaleY(scale);
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            View root = getChildAt(0);
            root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
        }

        @Override
        protected void onConfigurationChanged(Configuration config) {
            super.onConfigurationChanged(config);
            post(refit);
        }

        private boolean onHandle(MotionEvent e) {
            int reach = ui.dp(32);
            // The corner must not take touches from the next button, which on a small widget is
            // closer to it than the handle reaches.
            float scale = (float) getHeight() / ui.dp(HEIGHT);
            boolean onNext = e.getX() < getWidth() - ui.dp(22) * scale
                    && e.getY() < getHeight() - ui.dp(PAD + CARD_EDGE + 12) * scale;
            return !onNext && e.getX() > getWidth() - reach && e.getY() > getHeight() - reach;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            if (closing) return true;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                begin(e);
                return resizing;  // The corner is for resizing, not the button under it.
            }
            // A drag that starts on a button moves the widget instead.
            return e.getActionMasked() == MotionEvent.ACTION_MOVE && beyondSlop(e);
        }

        private void begin(MotionEvent e) {
            downX = e.getRawX();
            downY = e.getRawY();
            startX = params.x;
            startY = params.y;
            startWidth = params.width;
            startHeight = params.height;
            resizing = onHandle(e);
            moved = false;
        }

        private boolean beyondSlop(MotionEvent e) {
            return Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > slop;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            // Let go while it closes: it may yet be wanted again, and then not see-through.
            if (closing && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
                return true;
            }
            switch (action) {
                case MotionEvent.ACTION_MOVE:
                    if (!moved && !beyondSlop(e)) return true;
                    moved = true;
                    // Half see-through while being moved, to show what is underneath.
                    if (!resizing) getChildAt(0).setAlpha(DRAG_ALPHA);
                    int dx = Math.round(e.getRawX() - downX), dy = Math.round(e.getRawY() - downY);
                    if (resizing) {
                        int height = Math.max(ui.dp(100), startHeight + dy);
                        int width = Math.max(Math.round(height * NARROWEST),
                                Math.min(Math.round(height * WIDEST), startWidth + dx));
                        width = Math.min(width, screen().widthPixels);
                        params.width = width;
                        params.height = Math.min(height, Math.round(width / NARROWEST));
                    } else {
                        params.x = startX + dx;
                        params.y = startY + dy;
                    }
                    keepOnScreen();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:  // The system may take a drag over, near an edge.
                    getChildAt(0).setAlpha(1);
                    if (moved && isShown()) remember(resizing);
                    return true;
                default:
                    return true;
            }
        }
    }
}
