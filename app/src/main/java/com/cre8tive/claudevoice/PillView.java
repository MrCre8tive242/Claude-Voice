package com.cre8tive.claudevoice;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collections;

/**
 * The bubble. One view that changes shape with what is going on:
 * a sliver on the edge (keyboard closed), a mic dot (ready), a wide pill with your newest words, a waveform, ✕ and ✓
 * (listening), a short pill with a spinner (finishing), and a short pill with a message and one action (done, notices).
 * The round button is always at the screen edge, so the thumb never has to move: tap to start, tap again to finish.
 */
final class PillView extends LinearLayout {

    interface Host {
        /** A touch the pill doesn't handle itself. {@code onDot} is true when it began on the round button. */
        void onPillTouch(MotionEvent e, boolean onDot);
        /** The round button was activated without touch (TalkBack, a switch). */
        void onDotClick();
    }

    static final int SLIVER = 0, DOT = 1, LISTENING = 2, WORKING = 3, NOTICE = 4;
    static final int DOT_DP = 52;
    private static final int BG = 0xFF232123, BG_EDIT = 0xFF7A3420, EDGE = 0x33FFFFFF;
    private static final int CLAY = 0xFFD97757, CLAY_LIGHT = 0xFFF0A288, MUTED = 0xFFC9C1BE, STOP = 0xFFC93A3F, GREY = 0xFF474345;
    private static final int WIDE_DP = 272, NOTICE_DP = 304, MAX_LINES = 3;

    private final Host host;
    private final GradientDrawable bg = new GradientDrawable(), crossBg = new GradientDrawable();
    private final TextView words, hint, label, action, ai;
    private final ImageView cross;
    private final WaveView wave;
    private final DotView dot;
    private final LinearLayout row;
    private final FrameLayout sliver;
    private final int slop;
    private int shape = -1;
    private boolean onRight = true, editing, touchOnDot;
    private float downX, downY;

    PillView(Context c, Host host) {
        super(c);
        this.host = host;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        bg.setStroke(Math.max(1, dp(1)), EDGE);   // keeps the charcoal visible on dark screens

        words = text(c, 15, Color.WHITE);
        words.setMaxLines(MAX_LINES);
        words.setPadding(dp(10), dp(8), dp(10), 0);
        addView(words, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        hint = text(c, 13, MUTED);
        hint.setPadding(dp(10), dp(2), dp(10), 0);
        addView(hint, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        cross = new ImageView(c);
        cross.setImageResource(R.drawable.ic_close);
        crossBg.setShape(GradientDrawable.OVAL);
        cross.setBackground(new android.graphics.drawable.InsetDrawable(crossBg, dp(2)));
        cross.setPadding(dp(11), dp(11), dp(11), dp(11));
        row.addView(cross, new LayoutParams(dp(44), dp(44)));

        action = text(c, 15, CLAY_LIGHT);
        button(action);
        row.addView(action);

        wave = new WaveView(c);
        LayoutParams wlp = new LayoutParams(0, dp(34), 1f);
        wlp.leftMargin = wlp.rightMargin = dp(10);
        row.addView(wave, wlp);

        label = text(c, 15, Color.WHITE);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setPadding(dp(10), dp(4), dp(10), dp(4));
        row.addView(label, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f));

        ai = text(c, 14, CLAY_LIGHT);
        button(ai);
        row.addView(ai);

        dot = new DotView(c);
        dot.setOnClickListener(v -> host.onDotClick());   // fingers go through onTouchEvent below
        row.addView(dot, new LayoutParams(dp(44), dp(44)));

        sliver = new FrameLayout(c);
        View bar = new View(c);
        GradientDrawable b = new GradientDrawable();
        b.setColor(CLAY);
        b.setCornerRadius(dp(4));
        b.setStroke(Math.max(1, dp(1)), 0x66232123);
        bar.setBackground(b);
        sliver.addView(bar, new FrameLayout.LayoutParams(dp(8), dp(44)));
        sliver.setContentDescription("Claude Voice: hold to talk");
        sliver.setOnClickListener(v -> host.onDotClick());
        addView(sliver, new LayoutParams(dp(28), dp(DOT_DP)));
    }

    // ---- the shapes ----

    void showSliver() { become(SLIVER); }

    void showDot() {
        dot.setMode(DotView.MIC);
        dot.setContentDescription("Claude Voice: hold to talk, or tap to start");
        become(DOT);
    }

    /**
     * @param said      what to show above the waveform; {@code spoken} when these are the user's own words
     * @param held      a finger is on the mic, so ✕ is a direction to slide rather than a button
     * @param armed     letting go now throws it away
     * @param aiLabel   text of the AI switch, or null when there is nothing to switch
     */
    void showListening(String said, boolean spoken, String hintText, boolean live, boolean editing, boolean held, boolean armed,
                       String aiLabel, Runnable onAi, Runnable onCross) {
        this.editing = editing;
        words.setTextColor(spoken || armed ? Color.WHITE : MUTED);
        words.setText(fit(words, said, wide() - 2 * dp(7) - 2 * dp(10), MAX_LINES));
        hint.setText(hintText);
        hint.setVisibility(hintText == null ? GONE : VISIBLE);
        wave.setColor(editing ? CLAY_LIGHT : CLAY);
        wave.setLive(live && !armed);
        crossBg.setColor(armed ? STOP : editing ? 0x40000000 : GREY);
        click(cross, held ? null : onCross);
        cross.setVisibility(VISIBLE);
        cross.setContentDescription("Discard this dictation");
        if (aiLabel != null) ai.setText(aiLabel);
        click(ai, onAi);
        ai.setVisibility(aiLabel == null ? GONE : VISIBLE);
        dot.setMode(held ? DotView.MIC : DotView.TICK);
        dot.setAlpha(armed ? 0.4f : 1f);
        dot.setContentDescription("Finish");
        become(LISTENING);
    }

    /** @param canSkip tapping the spinner types the raw words instead of waiting for Claude */
    void showWorking(String text, boolean editing, boolean canSkip, Runnable onCross) {
        this.editing = editing;
        label.setText(text);
        crossBg.setColor(editing ? 0x40000000 : GREY);
        click(cross, onCross);
        cross.setVisibility(VISIBLE);
        cross.setContentDescription("Discard this dictation");
        dot.setMode(DotView.SPIN);
        dot.setContentDescription(canSkip ? "Skip Claude" : text);
        become(WORKING);
    }

    /** @param onHide shows a ✕ that hides the bubble in this app, or null */
    void showNotice(String text, boolean tick, boolean withDot, String actionLabel, Runnable onAction, Runnable onHide) {
        editing = false;
        label.setText(text);
        if (actionLabel != null) action.setText(actionLabel);
        click(action, onAction);
        action.setVisibility(actionLabel == null ? GONE : VISIBLE);
        crossBg.setColor(Color.TRANSPARENT);
        click(cross, onHide);
        cross.setVisibility(onHide == null ? GONE : VISIBLE);
        cross.setContentDescription("Hide the bubble in this app");
        dot.setMode(tick ? DotView.TICK : DotView.MIC);
        dot.setContentDescription("Claude Voice: hold to talk, or tap to start");
        dot.setVisibility(withDot ? VISIBLE : GONE);
        become(NOTICE);
    }

    void setLevel(float rms) { wave.setLevel(rms); }

    int shape() { return shape; }

    private void become(int s) {
        boolean small = s == SLIVER || s == DOT;
        words.setVisibility(s == LISTENING ? VISIBLE : GONE);
        if (s != LISTENING) { hint.setVisibility(GONE); ai.setVisibility(GONE); wave.setLive(false); dot.setAlpha(1f); }
        wave.setVisibility(s == LISTENING ? VISIBLE : GONE);
        label.setVisibility(s == WORKING || s == NOTICE ? VISIBLE : GONE);
        if (small) cross.setVisibility(GONE);
        if (s != NOTICE) { action.setVisibility(GONE); dot.setVisibility(VISIBLE); }
        row.setVisibility(s == SLIVER ? GONE : VISIBLE);
        sliver.setVisibility(s == SLIVER ? VISIBLE : GONE);
        ((LayoutParams) row.getLayoutParams()).width = s == LISTENING ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
        int pad = s == SLIVER ? 0 : dp(s == DOT ? 4 : 7);
        setPadding(pad, pad, pad, pad);
        bg.setColor(editing && !small && s != NOTICE ? BG_EDIT : BG);
        bg.setCornerRadius(dp(s == DOT ? DOT_DP / 2 : 29));
        setBackground(s == SLIVER ? null : bg);
        setElevation(s == SLIVER ? 0 : dp(6));
        if (s != shape) {
            boolean first = shape < 0;
            shape = s;
            if (!first && !small) grow();
        }
    }

    /** A new shape swells out of the mic instead of blinking into place. */
    private void grow() {
        animate().cancel();
        int[] size = sizeFor(room);
        setPivotX(onRight ? size[0] : 0);
        setPivotY(size[1]);
        setScaleX(0.86f); setScaleY(0.86f); setAlpha(0.5f);
        animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(150).setInterpolator(new DecelerateInterpolator()).start();
    }

    private int room = 100000;

    private int wide() { return Math.min(Math.max(dp(160), room), dp(WIDE_DP)); }

    /** @return {width, height} this shape needs when {@code availableWidth} pixels are free */
    int[] sizeFor(int availableWidth) {
        room = availableWidth;
        int w = shape == LISTENING ? MeasureSpec.makeMeasureSpec(wide(), MeasureSpec.EXACTLY)
                : MeasureSpec.makeMeasureSpec(Math.min(Math.max(dp(160), room), dp(NOTICE_DP)), MeasureSpec.AT_MOST);
        measure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return new int[]{getMeasuredWidth(), getMeasuredHeight()};
    }

    /** Puts the round button at the edge the pill sits against. */
    void setSide(boolean right) {
        if (right != onRight) {   // the mirror image: ✓ must be where the mic was, or a second tap would hit ✕
            for (int i = row.getChildCount() - 2; i >= 0; i--) {
                View v = row.getChildAt(i);
                row.removeViewAt(i);
                row.addView(v);
            }
        }
        onRight = right;
        FrameLayout.LayoutParams b = (FrameLayout.LayoutParams) sliver.getChildAt(0).getLayoutParams();
        b.gravity = Gravity.CENTER_VERTICAL | (right ? Gravity.RIGHT : Gravity.LEFT);
        sliver.getChildAt(0).setLayoutParams(b);
    }

    // ---- touch: buttons get taps; the mic, the words and every drag go to the host ----

    private final Rect hit = new Rect();

    private boolean onDot(MotionEvent e) {
        if (shape == SLIVER || shape == DOT) return true;
        if (dot.getVisibility() != VISIBLE) return false;
        dot.getHitRect(hit);
        hit.offset(row.getLeft(), row.getTop());
        hit.inset(-dp(7), -dp(7));
        return hit.contains((int) e.getX(), (int) e.getY());
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX(); downY = e.getRawY();
                touchOnDot = onDot(e);
                if (!touchOnDot) host.onPillTouch(e, false);
                return touchOnDot;
            case MotionEvent.ACTION_MOVE:
                return Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > slop;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN || touchOnDot) host.onPillTouch(e, touchOnDot);
        return true;
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // Dragging the pill off the edge must not count as Android's "back" swipe.
        if (Build.VERSION.SDK_INT >= 29) setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, r - l, b - t)));
    }

    // ---- small helpers ----

    private TextView text(Context c, int sp, int color) {
        TextView t = new TextView(c);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        return t;
    }

    private void button(TextView t) {
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(44));
        t.setMinHeight(dp(44));
        t.setPadding(dp(8), 0, dp(8), 0);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }

    private static void click(View v, Runnable r) {
        v.setOnClickListener(r == null ? null : x -> r.run());
        v.setClickable(r != null);
    }

    /** {@code s}, or as much of its end as fits, so the newest words are never the ones cut off. */
    static String fit(TextView t, String s, int width, int lines) {
        if (width <= 0 || width > 100000) return s;   // not laid out yet
        return TextMerge.fitTail(TextMerge.tail(s, 400), x -> StaticLayout.Builder.obtain(x, 0, x.length(), t.getPaint(), width)
                .setBreakStrategy(t.getBreakStrategy()).setHyphenationFrequency(t.getHyphenationFrequency())
                .setLineSpacing(t.getLineSpacingExtra(), t.getLineSpacingMultiplier())
                .setIncludePad(t.getIncludeFontPadding()).build().getLineCount() <= lines);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
