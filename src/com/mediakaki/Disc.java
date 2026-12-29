package com.mediakaki;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * The round cover, turning once every 12 seconds while music plays. It gets up to speed on play
 * and coasts to a stop on pause.
 */
final class Disc extends View {
    private static final float SPEED = 30, EASE = 2.2f;  // Degrees a second; higher is quicker.

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap image;
    private boolean spinning, running;
    private float speed;
    private long last;

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            if (!Frames.due()) {
                postOnAnimation(this);
                return;
            }
            long now = System.nanoTime();
            float dt = Math.min(.05f, (now - last) / 1e9f);
            last = now;
            float want = spinning ? SPEED : 0;
            speed += (want - speed) * Math.min(1, dt * EASE);
            setRotation((getRotation() + speed * dt) % 360);
            if (!spinning && speed < .5f) {
                running = false;
                speed = 0;
            } else {
                postOnAnimation(this);
            }
        }
    };

    Disc(Context context) {
        super(context);
        // The turning layer is cached, so each frame only rotates it.
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    Bitmap image() {
        return image;
    }

    void setImage(Bitmap value) {
        if (value == image) return;
        image = value;
        shade();
        invalidate();
    }

    void setSpinning(boolean value) {
        spinning = value;
        if (value && !running) {
            running = true;
            last = System.nanoTime();
            postOnAnimation(frame);
        }
    }

    /** At once, for when the widget goes away. */
    void stop() {
        removeCallbacks(frame);
        spinning = running = false;
        speed = 0;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        shade();
    }

    /** Fills the circle with the middle of the cover. */
    private void shade() {
        if (image == null || getWidth() == 0) {
            paint.setShader(null);
            paint.setColor(0xFF151B28);
            return;
        }
        BitmapShader shader = new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = (float) getWidth() / Math.min(image.getWidth(), image.getHeight());
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate((getWidth() - image.getWidth() * scale) / 2,
                (getHeight() - image.getHeight() * scale) / 2);
        shader.setLocalMatrix(m);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(shader);
    }

    /** Only the circle takes taps, not the corners of the square round it. */
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float r = getWidth() / 2f;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN
                && Math.hypot(e.getX() - r, e.getY() - r) > r) {
            return false;
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float r = getWidth() / 2f;
        canvas.drawCircle(r, r, r, paint);
    }
}
