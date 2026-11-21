package com.cre8tive.claudevoice;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Floating mic bubble that appears whenever a text box is focused, in any app.
 * Hold it to talk and let go to finish, or tap once to start and again to stop.
 * Drag it to move it.
 */
public class BubbleService extends AccessibilityService implements SpeechLoop.Callback {

    private enum State { IDLE, LISTENING, PROCESSING }

    private static final int COLOR_IDLE = 0xFFD97757, COLOR_LISTENING = 0xFFE5484D, COLOR_BUSY = 0xFF6E6E73;
    private static final long HOLD_MS = 280;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private Prefs prefs;
    private ClaudeClient claude;
    private SpeechLoop speech;
    private WindowManager wm;
    private ImageView bubble;
    private WindowManager.LayoutParams lp;
    private final Pulse pulse = new Pulse();

    private State state = State.IDLE;
    private AccessibilityNodeInfo target;
    private String selectionAtStart = "";
    private String beforeCursor = "";
    private boolean password;

    // touch handling
    private float downRawX, downRawY;
    private int downX, downY;
    private boolean dragging, holding, startedThisTouch;
    private final Runnable holdStart = () -> { holding = true; startedThisTouch = startDictation(); };
    private final Runnable focusCheck = this::updateVisibility;

    @Override protected void onServiceConnected() {
        prefs = new Prefs(this);
        claude = new ClaudeClient(prefs);
        speech = new SpeechLoop(this, this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        createBubble();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        main.removeCallbacks(focusCheck);
        main.postDelayed(focusCheck, 120);
    }

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        pulse.stop();
        if (speech != null) speech.destroy();
        if (bubble != null && bubble.isAttachedToWindow()) wm.removeView(bubble);
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---- bubble view ----

    private void createBubble() {
        int size = dp(56);
        bubble = new ImageView(this);
        bubble.setImageResource(R.drawable.ic_mic_glyph);
        bubble.setBackgroundResource(R.drawable.mic_bg);
        bubble.setPadding(dp(14), dp(14), dp(14), dp(14));
        bubble.setElevation(dp(6));
        bubble.setContentDescription("Claude Voice: hold to talk");
        bubble.setVisibility(View.GONE);
        bubble.setOnTouchListener((v, e) -> onTouch(e));

        lp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        lp.x = prefs.bubbleX(dm.widthPixels - size - dp(8));
        lp.y = prefs.bubbleY(dm.heightPixels / 3);
        wm.addView(bubble, lp);
        refreshBubble();
    }

    private void updateVisibility() {
        if (bubble == null) return;
        if (state != State.IDLE) { bubble.setVisibility(View.VISIBLE); return; }
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        boolean show = f != null && f.isEditable();
        bubble.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private boolean onTouch(MotionEvent e) {
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = e.getRawX(); downRawY = e.getRawY();
                downX = lp.x; downY = lp.y;
                dragging = holding = startedThisTouch = false;
                if (state == State.IDLE) main.postDelayed(holdStart, HOLD_MS);
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getRawX() - downRawX, dy = e.getRawY() - downRawY;
                if (!holding && !dragging && Math.hypot(dx, dy) > slop) {
                    dragging = true;
                    main.removeCallbacks(holdStart);
                }
                if (dragging) {
                    lp.x = downX + (int) dx;
                    lp.y = downY + (int) dy;
                    wm.updateViewLayout(bubble, lp);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(holdStart);
                if (dragging) {
                    prefs.setBubblePosition(lp.x, lp.y);
                } else if (holding) {
                    if (startedThisTouch && state == State.LISTENING) { buzz(); speech.stop(); }   // let go = done
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    // quick tap: toggle
                    bubble.performClick();
                    if (state == State.IDLE) startDictation();
                    else if (state == State.LISTENING) { buzz(); speech.stop(); }
                }
                return true;
        }
        return false;
    }

    // ---- dictation ----

    /** @return true if listening started */
    private boolean startDictation() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Microphone not allowed. Open the Claude Voice app and tap “Allow microphone”.");
            return false;
        }
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null || !f.isEditable()) { toast("Tap into a text box first"); return false; }
        target = f;
        password = f.isPassword();
        String text = currentText(f);
        int s = f.getTextSelectionStart(), e = f.getTextSelectionEnd();
        boolean hasSel = s >= 0 && e >= 0 && s != e && Math.max(s, e) <= text.length();
        selectionAtStart = hasSel ? text.substring(Math.min(s, e), Math.max(s, e)) : "";
        int cur = s < 0 ? text.length() : Math.min(Math.min(s, e), text.length());
        beforeCursor = password ? "" : text.substring(Math.max(0, cur - 300), cur);

        String err = speech.start();
        if (err != null) { toast(err); return false; }
        state = State.LISTENING;
        refreshBubble();
        buzz();
        if (useAi()) worker.execute(claude::warmUp);
        return true;
    }

    @Override public void onHeard(String soFar) {}

    @Override public void onLevel(float rms) {}

    @Override public void onFailed(String message) {
        state = State.IDLE;
        refreshBubble();
        toast(message);
    }

    @Override public void onDone(String raw) {
        if (raw.isEmpty()) { state = State.IDLE; refreshBubble(); toast("Didn't catch that. Try again."); return; }
        final String selection = selectionAtStart;
        final AccessibilityNodeInfo node = target;
        if (!useAi()) { state = State.IDLE; refreshBubble(); insert(node, raw, selection.isEmpty()); return; }

        state = State.PROCESSING;
        refreshBubble();
        final String app = node.getPackageName() == null ? "" : node.getPackageName().toString();
        final String before = beforeCursor;
        worker.execute(() -> {
            String result = null, error = null;
            try {
                result = selection.isEmpty() ? claude.cleanUp(raw, app, before, null) : claude.edit(selection, raw, app, null);
            } catch (Exception ex) {
                error = ex.getMessage() == null ? "Couldn't reach Claude" : ex.getMessage();
            }
            final String res = result, err = error;
            main.post(() -> {
                state = State.IDLE;
                refreshBubble();
                if (res != null) insert(node, res, selection.isEmpty());
                else if (selection.isEmpty()) { insert(node, raw, true); toast(err + " — typed your words as spoken"); }
                else toast(err + " — your text was left unchanged");
            });
        });
    }

    /** Puts text into the box at the cursor (or over the selection). Falls back to paste, then clipboard. */
    private void insert(AccessibilityNodeInfo node, String text, boolean spaceIfNeeded) {
        if (node == null || !node.refresh()) { copy(text); toast("The text box closed, so the text was copied. Paste it where you want it."); return; }
        String cur = currentText(node);
        int s = cur.isEmpty() ? -1 : node.getTextSelectionStart(), e = cur.isEmpty() ? -1 : node.getTextSelectionEnd();
        TextMerge m = TextMerge.apply(cur, s, e, text, spaceIfNeeded);
        Bundle set = new Bundle();
        set.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, m.text);
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, set)) {
            Bundle sel = new Bundle();
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, m.cursor);
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, m.cursor);
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
            return;
        }
        copy(text);
        if (!node.performAction(AccessibilityNodeInfo.ACTION_PASTE))
            toast("This app doesn't allow typing from the bubble, so the text was copied. Long-press and Paste.");
    }

    // ---- helpers ----

    private boolean useAi() { return prefs.aiOn() && !prefs.apiKey().isEmpty() && !password; }

    private static String currentText(AccessibilityNodeInfo n) {
        return TextMerge.realText(n.getText(), n.getHintText(), n.isShowingHintText());
    }

    private void refreshBubble() {
        if (bubble == null) return;
        int color = state == State.LISTENING ? COLOR_LISTENING : state == State.IDLE ? COLOR_IDLE : COLOR_BUSY;
        bubble.getBackground().mutate().setTint(color);
        bubble.setAlpha(state == State.IDLE ? 0.85f : 1f);
        pulse.set(bubble, state == State.LISTENING ? Pulse.LISTENING : state == State.PROCESSING ? Pulse.WORKING : Pulse.NONE);
        if (state == State.IDLE) updateVisibility();
        else bubble.setVisibility(View.VISIBLE);
    }

    private void buzz() {
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private void copy(String text) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Claude Voice", text));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
