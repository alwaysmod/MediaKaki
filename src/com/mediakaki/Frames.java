package com.mediakaki;

import android.view.animation.AnimationUtils;

/**
 * Holds the animations to 30 frames a second. They share it so that they all move on the same
 * screen frames: any one of them on the others would have the screen redrawn that much more often.
 */
final class Frames {
    private static final long GAP_MS = 25;  // Every other frame at 60 Hz.
    private static long last;

    /** Whether to move on this frame. Call only from a frame callback. */
    static boolean due() {
        long frame = AnimationUtils.currentAnimationTimeMillis();
        if (frame != last && frame - last < GAP_MS) return false;
        last = frame;
        return true;
    }
}
