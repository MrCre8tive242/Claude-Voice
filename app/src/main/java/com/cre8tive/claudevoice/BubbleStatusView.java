package com.cre8tive.claudevoice;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Small status chip shown next to the bubble: a level dot, a short message (live transcript,
 * Claude's streamed text, a notice), an optional action such as "Undo", and an optional "×" (hide here).
 */
final class BubbleStatusView extends LinearLayout {
    private final View dot;
    private final TextView message, action, close;

    BubbleStatusView(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xEE2B2B2E);
        bg.setCornerRadius(dp(18));
        setBackground(bg);
        setPadding(dp(12), dp(6), dp(6), dp(6));
        setElevation(dp(4));

        dot = new View(c);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0xFFE5484D);
        dot.setBackground(d);
        LayoutParams dlp = new LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(8);
        addView(dot, dlp);
        dot.setVisibility(GONE);

        message = new TextView(c);
        message.setTextColor(Color.WHITE);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        message.setMaxLines(3);
        message.setEllipsize(android.text.TextUtils.TruncateAt.END);
        addView(message, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f));

        action = pill(c, 0xFFD97757);
        action.setVisibility(GONE);
        addView(action);

        close = pill(c, 0xFFB0B0B5);
        close.setText("×");
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setContentDescription("Hide the bubble in this app");
        close.setVisibility(GONE);
        addView(close);
    }

    private TextView pill(Context c, int color) {
        TextView t = new TextView(c);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(36));
        t.setMinHeight(dp(32));
        t.setPadding(dp(8), 0, dp(8), 0);
        return t;
    }

    void setMaxTextWidth(int px) { message.setMaxWidth(Math.max(dp(80), px)); }

    void setText(CharSequence s) { message.setText(s); }

    /** Shows a tappable action (e.g. "Undo"), or removes it when label is null. */
    void setAction(String label, Runnable r) {
        if (label == null) { action.setVisibility(GONE); action.setOnClickListener(null); return; }
        action.setText(label);
        action.setOnClickListener(v -> r.run());
        action.setVisibility(VISIBLE);
    }

    /** Shows the "×" (hide the bubble for this app), or removes it when r is null. */
    void setOnClose(Runnable r) {
        if (r == null) { close.setVisibility(GONE); close.setOnClickListener(null); return; }
        close.setOnClickListener(v -> r.run());
        close.setVisibility(VISIBLE);
    }

    /** Shows or hides the small listening dot. */
    void setListening(boolean on) {
        dot.setVisibility(on ? VISIBLE : GONE);
        if (!on) { dot.setScaleX(1f); dot.setScaleY(1f); dot.setAlpha(1f); }
    }

    /** rms is the recognizer's level (about -2 to 10). */
    void setLevel(float rms) {
        float n = Math.max(0f, Math.min(1f, (rms + 2f) / 12f));
        dot.setScaleX(0.7f + 0.8f * n);
        dot.setScaleY(0.7f + 0.8f * n);
        dot.setAlpha(0.5f + 0.5f * n);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
