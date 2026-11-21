package com.cre8tive.claudevoice;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/** A calm, even "breathing" pulse for the mic: slow while listening, slower while Claude works. */
final class Pulse {
    static final int NONE = 0, LISTENING = 1, WORKING = 2;

    private ObjectAnimator anim;
    private int mode = NONE;
    private View view;

    void set(View v, int newMode) {
        if (v == view && newMode == mode) return;   // already doing this: don't restart (that caused flicker)
        stop();
        view = v;
        mode = newMode;
        if (v == null || newMode == NONE) return;
        float to = newMode == LISTENING ? 1.12f : 1.05f;
        anim = ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, to),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, to));
        anim.setDuration(newMode == LISTENING ? 750 : 1100);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        anim.start();
    }

    void stop() {
        if (anim != null) anim.cancel();
        anim = null;
        if (view != null) { view.setScaleX(1f); view.setScaleY(1f); }
        mode = NONE;
    }
}
