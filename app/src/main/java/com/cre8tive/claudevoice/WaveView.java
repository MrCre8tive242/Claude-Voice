package com.cre8tive.claudevoice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** The last second or so of microphone level, as bars. Flat and grey until the microphone is really open. */
final class WaveView extends View {
    private static final int STEP_MS = 70, OFF = 0xFF756E6B;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final float[] past = new float[64];   // newest at head
    private int head, color = 0xFFD97757;
    private float target, level;
    private long lastStep;
    private boolean live;

    WaveView(Context c) { super(c); dp = getResources().getDisplayMetrics().density; }

    void setColor(int c) { if (c != color) { color = c; invalidate(); } }

    void setLive(boolean on) {
        if (on == live) return;
        live = on;
        if (!on) { target = level = 0; java.util.Arrays.fill(past, 0); }
        invalidate();
    }

    /** rms is the recognizer's level (about -2 to 10). */
    void setLevel(float rms) { target = Math.max(0f, Math.min(1f, (rms + 2f) / 12f)); }

    @Override protected void onDraw(Canvas cv) {
        long now = SystemClock.uptimeMillis();
        if (live && now - lastStep >= STEP_MS) {
            lastStep = now;
            level += (target - level) * 0.6f;
            head = (head + 1) % past.length;
            past[head] = level;
        }
        float bar = 4 * dp, step = 7 * dp;
        int n = Math.min(past.length, (int) ((getWidth() + step - bar) / step));
        float x = (getWidth() - (n * step - (step - bar))) / 2, mid = getHeight() / 2f;
        p.setColor(live ? color : OFF);
        for (int i = 0; i < n; i++, x += step) {
            float v = past[(head - (n - 1 - i) + 2 * past.length) % past.length];
            float h = (4 + 26 * v) * dp / 2;
            cv.drawRoundRect(x, mid - h, x + bar, mid + h, bar / 2, bar / 2, p);
        }
        if (live) postInvalidateOnAnimation();
    }
}
