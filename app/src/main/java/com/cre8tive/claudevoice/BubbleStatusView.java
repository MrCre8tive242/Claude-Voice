package com.cre8tive.claudevoice;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.StaticLayout;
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

    private static final int BG = 0xEE2B2B2E, BG_EDIT = 0xF27A3420;
    private static final int MAX_LINES = 3;

    private final GradientDrawable bg = new GradientDrawable();
    private final LinearLayout controls;
    private final TextView discard, ai, hint;
    private String full = "";

    BubbleStatusView(Context c) {
        super(c);
        setOrientation(VERTICAL);
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addView(row);
        bg.setColor(BG);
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
        row.addView(dot, dlp);
        dot.setVisibility(GONE);

        message = new TextView(c);
        message.setTextColor(Color.WHITE);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        message.setMaxLines(MAX_LINES);
        message.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(message, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f));

        action = pill(c, 0xFFD97757);
        action.setVisibility(GONE);
        row.addView(action);

        close = pill(c, 0xFFB0B0B5);
        close.setText("×");
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setContentDescription("Hide the bubble in this app");
        close.setVisibility(GONE);
        row.addView(close);

        // Shown while a dictation is running.
        controls = new LinearLayout(c);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        discard = pill(c, Color.WHITE);
        discard.setText("Discard");
        discard.setContentDescription("Discard this dictation");
        discard.setMinHeight(dp(44));
        controls.addView(discard);
        ai = pill(c, 0xFFF0A288);
        ai.setMinHeight(dp(44));
        controls.addView(ai);
        hint = new TextView(c);
        hint.setTextColor(0xFFD0D0D5);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setPadding(0, dp(4), dp(6), dp(4));
        controls.addView(hint);
        addView(controls);
        controls.setVisibility(GONE);
    }

    /** Buttons under the text while a dictation is running. Pass null to hide one. */
    void setControls(Runnable onDiscard, String aiLabel, Runnable onAi, String hintText) {
        button(discard, onDiscard);
        if (aiLabel != null) ai.setText(aiLabel);
        button(ai, aiLabel == null ? null : onAi);
        hint.setText(hintText);
        hint.setVisibility(hintText == null ? GONE : VISIBLE);
        controls.setVisibility(onDiscard == null && aiLabel == null && hintText == null ? GONE : VISIBLE);
    }

    private static void button(TextView t, Runnable r) {
        t.setOnClickListener(r == null ? null : v -> r.run());
        t.setVisibility(r == null ? GONE : VISIBLE);
    }

    /** A different colour while speech is an instruction for the selected text. */
    void setEditing(boolean on) { bg.setColor(on ? BG_EDIT : BG); }

    /** {@code s}, or as much of its end as fits, so the newest words are never the ones cut off. */
    static String fit(TextView t, String s, int width, int lines) {
        if (width <= 0 || width > 100000) return s;   // not laid out yet
        return TextMerge.fitTail(TextMerge.tail(s, 400), x -> StaticLayout.Builder.obtain(x, 0, x.length(), t.getPaint(), width)
                .setBreakStrategy(t.getBreakStrategy()).setHyphenationFrequency(t.getHyphenationFrequency())
                .setLineSpacing(t.getLineSpacingExtra(), t.getLineSpacingMultiplier())
                .setIncludePad(t.getIncludeFontPadding()).build().getLineCount() <= lines);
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

    void setMaxTextWidth(int px) {
        message.setMaxWidth(Math.max(dp(80), px));
        message.setText(fit(message, full, message.getMaxWidth(), MAX_LINES));
    }

    void setText(CharSequence s) {
        full = s == null ? "" : s.toString();
        message.setText(fit(message, full, message.getMaxWidth(), MAX_LINES));
    }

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
