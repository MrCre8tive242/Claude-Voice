package com.cre8tive.claudevoice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

/** The round button at the edge end of the pill: a mic, a tick, or a spinner. */
final class DotView extends View {
    static final int MIC = 0, TICK = 1, SPIN = 2;
    private static final int CLAY = 0xFFD97757, INK = 0xFF1F1D1E, TRACK = 0xFF5C5759;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable mic, tick;
    private final float dp;
    private int mode = MIC;

    DotView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        fill.setColor(CLAY);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(4 * dp);
        ring.setStrokeCap(Paint.Cap.ROUND);
        mic = c.getDrawable(R.drawable.ic_mic_glyph).mutate();
        tick = c.getDrawable(R.drawable.ic_check).mutate();
        mic.setTint(INK);
        tick.setTint(INK);
    }

    void setMode(int m) {
        if (m == mode) return;
        mode = m;
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = 20 * dp;
        if (mode == SPIN) {
            r -= 4 * dp;
            ring.setColor(TRACK);
            cv.drawCircle(cx, cy, r, ring);
            ring.setColor(CLAY);
            cv.drawArc(cx - r, cy - r, cx + r, cy + r, SystemClock.uptimeMillis() % 1000 * 0.36f - 90, 90, false, ring);
            postInvalidateOnAnimation();
            return;
        }
        cv.drawCircle(cx, cy, r, fill);
        Drawable g = mode == TICK ? tick : mic;
        int h = Math.round(12 * dp);
        g.setBounds(Math.round(cx) - h, Math.round(cy) - h, Math.round(cx) + h, Math.round(cy) + h);
        g.draw(cv);
    }
}
