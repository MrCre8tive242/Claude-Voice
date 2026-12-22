package com.cre8tive.claudevoice;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.Spanned;
import android.text.style.CharacterStyle;
import android.text.style.ParagraphStyle;
import android.text.style.SuggestionSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Floating mic bubble that appears whenever a text box is focused, in any app.
 * Hold it to talk and let go to finish, or tap once to start and again to stop.
 * Drag it to move it. Tap it while Claude is working to skip the cleanup and type your raw words.
 * To throw a dictation away, slide your finger off the bubble before letting go, or tap "Discard" on the chip.
 * A small status chip next to it shows what is heard, Claude's streamed text, and an "Undo" after typing.
 * Tap the "×" on the chip to hide the bubble in the current app until you switch apps.
 */
public class BubbleService extends AccessibilityService implements SpeechLoop.Callback {

    private enum State { IDLE, LISTENING, FINISHING, PROCESSING }

    private static final int COLOR_IDLE = 0xFFD97757, COLOR_LISTENING = 0xFFE5484D, COLOR_BUSY = 0xFF6E6E73;
    private static final long HOLD_MS = 200, TAP_GRACE_MS = 300, DEADLINE_MS = 12000, UNDO_MS = 6000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newCachedThreadPool();

    private Prefs prefs;
    private ClaudeClient claude;
    private SpeechEngine speech;
    private WindowManager wm;
    private ImageView bubble;
    private WindowManager.LayoutParams lp;
    private BubbleStatusView chip;
    private WindowManager.LayoutParams chipLp;
    /** The chip is in the window manager. (isAttachedToWindow() only turns true a frame after adding.) */
    private boolean chipShown;
    private final Pulse pulse = new Pulse();
    private volatile boolean destroyed;

    private State state = State.IDLE;
    private AccessibilityNodeInfo target;
    private String selectionAtStart = "";
    private String beforeCursor = "";
    private boolean sensitive;
    /** The microphone is really open (set by the engine, a moment after we ask for it). */
    private boolean micReady;
    /** This dictation in the "Recent dictations" list, or 0. */
    private long historyId;

    // the Claude request in flight (a late result for an older generation is ignored)
    private volatile int gen;
    private String pendRaw = "", pendSelection = "";
    private AccessibilityNodeInfo pendNode;

    // undo of the last insertion
    private AccessibilityNodeInfo undoNode;
    private int undoStart;
    private String undoCleaned = "", undoWith = "";

    // learning: the text we typed is watched for a while, to learn from the user's fixes
    private static final long SETTLE_MS = 2000, WATCH_MS = 60000;
    private DictationWatch watch;
    private AccessibilityNodeInfo watchNode;
    private int lastTextStart;
    private String lastMerged = "";
    private final Runnable watchSettle = () -> { if (!destroyed) onWatchSettled(); };
    private final Runnable watchEnd = () -> { if (!destroyed) finishWatch(); };

    // snooze: hide the bubble for this app until the focused app changes
    private String snoozedPkg, currentPkg, hintPkg;

    // touch handling
    private float downRawX, downRawY;
    private int downX, downY;
    private boolean dragging, holding, startedThisTouch, discardArmed;
    private long holdStartedAt;
    private final Runnable holdStart = () -> {
        holding = true;
        holdStartedAt = SystemClock.uptimeMillis();
        startedThisTouch = startDictation();
    };
    private final Runnable focusCheck = () -> { updateVisibility(); checkWatchFocus(); };
    private final Runnable hideChipRunnable = this::hideChip;
    private final Runnable deadline = () -> {
        if (!destroyed && state == State.PROCESSING)
            abandon(pendSelection.isEmpty() ? "Claude is slow, so your words were typed as spoken" : "Claude is slow, so your text was left unchanged");
    };

    @Override protected void onServiceConnected() {
        prefs = new Prefs(this);
        claude = new ClaudeClient(prefs);
        speech = new SpeechRouter(this, this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        createBubble();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (destroyed) return;
        main.removeCallbacks(focusCheck);
        main.postDelayed(focusCheck, 120);
        if (watch != null && event.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) onWatchedTextChanged(event);
    }

    @Override public void onInterrupt() {}

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // metrics may not be updated yet, so clamp on the next loop turn
        main.post(() -> { if (!destroyed && bubble != null) { loadPosition(); clampBubble(); positionChip(); } });
    }

    @Override public void onDestroy() {
        destroyed = true;
        gen++;
        main.removeCallbacksAndMessages(null);
        watch = null; watchNode = null;
        pulse.stop();
        if (speech != null) speech.destroy();
        if (chipShown) { wm.removeView(chip); chipShown = false; }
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
        loadPosition();
        clampValues();
        wm.addView(bubble, lp);
        refreshBubble();
    }

    private boolean landscape() { int[] sc = screen(); return sc[0] > sc[1]; }

    /** Puts the bubble where the user last left it in this orientation. */
    private void loadPosition() {
        int[] sc = screen();
        boolean land = sc[0] > sc[1];
        lp.x = prefs.bubbleX(land, sc[0] - lp.width - dp(8));
        lp.y = prefs.bubbleY(land, sc[1] / 3);
    }

    /** Current display size in pixels: {width, height}. */
    private int[] screen() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect r = wm.getCurrentWindowMetrics().getBounds();
            return new int[]{r.width(), r.height()};
        }
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    private void clampValues() {
        int[] sc = screen();
        lp.x = Math.max(0, Math.min(lp.x, sc[0] - lp.width));
        lp.y = Math.max(0, Math.min(lp.y, sc[1] - lp.height));
    }

    /** Keeps the bubble on screen (after a drag, a restore, or a rotation / fold). */
    private void clampBubble() {
        if (bubble == null) return;
        clampValues();
        if (bubble.isAttachedToWindow()) wm.updateViewLayout(bubble, lp);
    }

    private void updateVisibility() {
        if (bubble == null || destroyed) return;
        if (state != State.IDLE) { bubble.setVisibility(View.VISIBLE); return; }
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        boolean show = f != null && f.isEditable();
        if (show) {
            String pkg = f.getPackageName() == null ? "" : f.getPackageName().toString();
            currentPkg = pkg;
            if (snoozedPkg != null) {
                if (snoozedPkg.equals(pkg)) show = false; else snoozedPkg = null;   // changed app: wake up again
            }
            if (show && !pkg.equals(hintPkg)) {
                hintPkg = pkg;
                if (undoNode == null) showChip("Hold the mic to talk", 3000, false, null, null, true);
            }
        }
        bubble.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show && snoozedPkg != null) hideChip();
    }

    private void snooze() {
        snoozedPkg = currentPkg == null ? "" : currentPkg;
        clearUndo();
        hideChip();
        updateVisibility();
    }

    private boolean onTouch(MotionEvent e) {
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = e.getRawX(); downRawY = e.getRawY();
                downX = lp.x; downY = lp.y;
                dragging = holding = startedThisTouch = discardArmed = false;
                if (state == State.IDLE) { speech.prepare(); main.postDelayed(holdStart, HOLD_MS); }
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getRawX() - downRawX, dy = e.getRawY() - downRawY;
                if (!holding && !dragging && Math.hypot(dx, dy) > slop) {
                    dragging = true;
                    main.removeCallbacks(holdStart);
                }
                if (holding && startedThisTouch && state == State.LISTENING) {
                    boolean away = Math.hypot(dx, dy) > dp(96);
                    if (away != discardArmed) {
                        discardArmed = away;
                        buzz();
                        showListening();
                    }
                }
                if (dragging) {
                    lp.x = downX + (int) dx;
                    lp.y = downY + (int) dy;
                    clampValues();
                    wm.updateViewLayout(bubble, lp);
                    positionChip();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(holdStart);
                if (dragging) {
                    clampBubble();
                    prefs.setBubblePosition(landscape(), lp.x, lp.y);
                } else if (holding) {
                    holding = false;
                    if (startedThisTouch && discardArmed) discard();
                    else if (startedThisTouch && state == State.LISTENING) {
                        if (SystemClock.uptimeMillis() - holdStartedAt < TAP_GRACE_MS) showListening();   // a slow tap: keep listening
                        else { buzz(); stopListening(); }   // let go = done
                    }
                    discardArmed = false;
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    // quick tap: toggle, or skip Claude while it is working
                    bubble.performClick();
                    if (state == State.IDLE) startDictation();
                    else if (state == State.LISTENING) { buzz(); stopListening(); }
                    else if (state == State.PROCESSING) {
                        buzz();
                        abandon(pendSelection.isEmpty() ? "Skipped Claude, typed your words as spoken" : "Cancelled, your text was left unchanged");
                    }
                }
                return true;
        }
        return false;
    }

    // ---- status chip ----

    private void showChip(String text, long ms, boolean listening, String actionLabel, Runnable action, boolean closable) {
        if (destroyed || wm == null) return;
        main.removeCallbacks(hideChipRunnable);
        if (chip == null) {
            chip = new BubbleStatusView(this);
            chipLp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
        }
        boolean busy = state != State.IDLE;
        boolean editing = busy && !selectionAtStart.isEmpty() && useAi();
        boolean held = holding && state == State.LISTENING;
        chip.setEditing(editing);
        chip.setControls(busy && !held ? this::discard : null,
                state == State.LISTENING && !held && canUseAi() && selectionAtStart.isEmpty() ? (prefs.aiOn() ? "AI on" : "AI off") : null, this::toggleAi,
                held ? (discardArmed ? "Slide back to keep it" : "Slide away to discard") : null);
        chip.setText(text);
        chip.setListening(listening);
        chip.setAction(actionLabel, action);
        chip.setOnClose(closable ? this::snooze : null);
        positionChip();
        if (!chipShown) { wm.addView(chip, chipLp); chipShown = true; }
        if (ms > 0) main.postDelayed(hideChipRunnable, ms);
    }

    /** Puts the chip beside the bubble, on whichever side has more room. */
    private void positionChip() {
        if (chip == null || chipLp == null || bubble == null) return;
        int[] sc = screen();
        int gap = dp(8), margin = dp(8);
        boolean bubbleOnRight = lp.x + lp.width / 2 > sc[0] / 2;
        int room;
        if (bubbleOnRight) {
            chipLp.gravity = Gravity.TOP | Gravity.END;
            chipLp.x = sc[0] - lp.x + gap;
            room = lp.x - gap - margin;
        } else {
            chipLp.gravity = Gravity.TOP | Gravity.START;
            chipLp.x = lp.x + lp.width + gap;
            room = sc[0] - chipLp.x - margin;
        }
        chip.setMaxTextWidth(Math.min(room, dp(260)) - dp(state == State.IDLE ? 80 : 44));   // room for the dot or buttons
        chipLp.y = Math.max(0, Math.min(lp.y, sc[1] - dp(state == State.IDLE ? 72 : 130)));
        if (chipShown) wm.updateViewLayout(chip, chipLp);
    }

    private void hideChip() {
        main.removeCallbacks(hideChipRunnable);
        if (chipShown) { wm.removeView(chip); chipShown = false; }
    }

    private boolean undoActive;
    private int undoToken;

    private void msg(String s) {
        showChip(s, 3000 + Math.min(4000, s.length() * 40L), false, null, null, state == State.IDLE);
    }

    private void showUndo() {
        showChip("Typed", UNDO_MS, false, "Undo", this::doUndo, false);
        undoActive = true;
        final int tok = ++undoToken;
        main.postDelayed(() -> { if (!destroyed && tok == undoToken) clearUndo(); }, UNDO_MS);
    }

    private void clearUndo() { undoNode = null; undoActive = false; undoCleaned = ""; undoWith = ""; }

    private void doUndo() {
        final AccessibilityNodeInfo n = undoNode;
        final int start = undoStart;
        final String cleaned = undoCleaned, with = undoWith;
        clearUndo();
        hideChip();
        cancelWatch();   // the user took our text back out: nothing to learn from it
        if (n == null || destroyed) return;
        if (!n.refresh() || !isInputFocus(n)) { copy(with); msg("Left the text box, so your original words were copied"); return; }
        String cur = currentText(n);
        if (!TextMerge.matchesAt(cur, start, cleaned)) { copy(with); msg("The text changed, so your original words were copied"); return; }
        if (replaceRange(n, cur, start, start + cleaned.length(), with, start + with.length())) msg("Restored your words");
    }

    // ---- dictation ----

    /** @return true if listening started */
    private boolean startDictation() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            msg("Microphone not allowed. Open the Claude Voice app and tap “Allow microphone”.");
            return false;
        }
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null || !f.isEditable()) { msg("Tap into a text box first"); return false; }
        clearUndo();
        finishWatch();
        target = f;
        sensitive = f.isPassword() || TextMerge.sensitiveInputType(f.getInputType());
        String text = currentText(f);
        int s = f.getTextSelectionStart(), e = f.getTextSelectionEnd();
        boolean hasSel = s >= 0 && e >= 0 && s != e && Math.max(s, e) <= text.length();
        selectionAtStart = hasSel ? text.substring(Math.min(s, e), Math.max(s, e)) : "";
        int cur = s < 0 ? text.length() : Math.min(Math.min(s, e), text.length());
        beforeCursor = (sensitive || !prefs.sendContext()) ? "" : text.substring(Math.max(0, cur - 300), cur);

        String err = speech.start();
        if (err != null) { msg(err); return false; }
        state = State.LISTENING;
        micReady = false;
        heard = "";
        historyId = 0;
        refreshBubble();
        showListening();
        if (useAi()) worker.execute(claude::warmUp);
        return true;
    }

    private String heard = "";

    /** What the chip says while listening. */
    private void showListening() {
        boolean editing = !selectionAtStart.isEmpty() && useAi();
        String t;
        if (discardArmed) t = "Let go to discard";
        else if (sensitive || heard.isEmpty()) t = !micReady ? "Starting…" : editing ? "Say how to change the selected text…" : "Listening…";
        else t = editing ? "Change: " + heard : heard;
        showChip(t, 0, micReady && !discardArmed, null, null, false);
    }

    /** The microphone is open: this buzz means "talk now". */
    @Override public void onReady() {
        if (destroyed || state != State.LISTENING) return;
        micReady = true;
        buzz();
        refreshBubble();
        showListening();
    }

    private void stopListening() {
        state = State.FINISHING;   // before stop(), which may deliver the result straight away
        refreshBubble();
        showChip("Finishing…", 0, false, null, null, false);
        speech.stop();
    }

    /** Throws the current dictation away: nothing is typed, copied or kept. */
    private void discard() {
        if (destroyed || state == State.IDLE) return;
        boolean editing = !selectionAtStart.isEmpty();
        speech.cancel();
        gen++;   // ignore a reply that is still on its way
        claude.cancel();
        main.removeCallbacks(deadline);
        if (historyId != 0) prefs.history().delete(historyId);
        historyId = 0;
        discardArmed = holding = false;
        state = State.IDLE;
        refreshBubble();
        buzz();
        msg(editing ? "Discarded, your text was left unchanged" : "Discarded");
    }

    private void toggleAi() {
        prefs.setAiOn(!prefs.aiOn());
        if (state == State.LISTENING) showListening();
    }

    @Override public void onHeard(String soFar) {
        if (destroyed || state != State.LISTENING) return;
        heard = soFar == null ? "" : soFar.trim();
        if (!micReady) { micReady = true; refreshBubble(); }   // this engine never told us it was ready
        showListening();   // never shows what you say into a password or number box
    }

    @Override public void onLevel(float rms) {
        if (destroyed || state != State.LISTENING || chip == null) return;
        chip.setLevel(rms);
    }

    @Override public void onFailed(String message) {
        if (destroyed || (state != State.LISTENING && state != State.FINISHING)) return;
        state = State.IDLE;
        refreshBubble();
        msg(message);
    }

    @Override public void onDone(String raw) {
        if (destroyed || (state != State.LISTENING && state != State.FINISHING)) return;
        if (raw.isEmpty()) { state = State.IDLE; refreshBubble(); msg("Didn't catch that. Try again."); return; }
        final String selection = selectionAtStart;
        final AccessibilityNodeInfo node = target;
        final String app = node.getPackageName() == null ? "" : node.getPackageName().toString();
        historyId = sensitive ? 0 : prefs.history().add(app, raw);   // saved first, so nothing said is lost
        final long myHistory = historyId;
        if (!useAi()) {
            state = State.IDLE; refreshBubble(); hideChip();
            if (insert(node, raw, selection.isEmpty(), null)) sayWhyRaw();
            return;
        }

        state = State.PROCESSING;
        refreshBubble();
        final int myGen = ++gen;
        pendRaw = raw; pendSelection = selection; pendNode = node;
        showChip("Cleaning up…", 0, false, null, null, false);
        main.removeCallbacks(deadline);
        main.postDelayed(deadline, DEADLINE_MS);
        final String before = beforeCursor;
        final ClaudeClient.Listener live = soFar -> main.post(() -> {
            if (destroyed || myGen != gen || state != State.PROCESSING || soFar == null || soFar.trim().isEmpty()) return;
            main.removeCallbacks(deadline);   // Claude is still writing: only give up when it goes quiet
            main.postDelayed(deadline, DEADLINE_MS);
            showChip(soFar, 0, false, null, null, false);
        });
        worker.execute(() -> {
            if (myGen != gen) return;   // discarded before it was sent
            String result = null, error = null;
            try {
                result = selection.isEmpty() ? claude.cleanUp(raw, app, before, live) : claude.edit(selection, raw, app, live);
            } catch (Exception ex) {
                error = ex.getMessage() == null ? "Couldn't reach Claude" : ex.getMessage();
            }
            final String res = result, err = error;
            main.post(() -> {
                if (destroyed || myGen != gen) return;   // abandoned, or the service is gone
                main.removeCallbacks(deadline);
                gen++;
                state = State.IDLE;
                refreshBubble();
                hideChip();
                if (res != null) {
                    prefs.history().setText(myHistory, res);
                    if (insert(node, res, selection.isEmpty(), selection.isEmpty() ? raw : selection)
                            && selection.isEmpty()) startWatch(node, res);
                }
                else if (selection.isEmpty()) { if (insert(node, raw, true, null)) msg(err + " — typed your words as spoken"); }
                else msg(err + " — your text was left unchanged");
            });
        });
    }

    /** Gives up on the Claude request: a late result is ignored, and the raw words are typed (cleanup mode only). */
    private void abandon(String note) {
        gen++;
        claude.cancel();
        main.removeCallbacks(deadline);
        state = State.IDLE;
        refreshBubble();
        hideChip();
        if (pendSelection.isEmpty() && pendRaw != null && !pendRaw.isEmpty()) {
            if (insert(pendNode, pendRaw, true, null)) msg(note);
        } else msg(note);
    }

    // ---- inserting ----

    private boolean isInputFocus(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return n.isFocused() && f != null && n.equals(f);
    }

    /** Text with formatting that SET_TEXT would flatten (bold, links, styled spans). */
    private static boolean isRich(CharSequence t) {
        if (!(t instanceof Spanned)) return false;
        Spanned sp = (Spanned) t;
        for (Object o : sp.getSpans(0, sp.length(), Object.class)) {
            if ((sp.getSpanFlags(o) & 0x100) != 0) continue;   // SPAN_COMPOSING: the keyboard's own underline
            if ((o instanceof CharacterStyle && !(o instanceof SuggestionSpan)) || o instanceof ParagraphStyle) return true;
        }
        return false;
    }

    /**
     * Puts text into the box at the cursor (or over the selection). Uses paste for rich text, set-text otherwise,
     * and falls back to the clipboard. If the user left the box, the text is copied instead.
     * @param undoText what an "Undo" should put back in place of {@code text}, or null for no undo
     * @return true if the text went into the box
     */
    private boolean insert(AccessibilityNodeInfo node, String text, boolean spaceIfNeeded, String undoText) {
        if (node == null || !node.refresh()) { copy(text); msg("The text box closed, so the text was copied. Paste it where you want it."); return false; }
        if (!isInputFocus(node)) { copy(text); msg("You left that text box, so the text was copied instead of typed."); return false; }
        String cur = currentText(node);
        int s = cur.isEmpty() ? -1 : node.getTextSelectionStart(), e = cur.isEmpty() ? -1 : node.getTextSelectionEnd();
        TextMerge m = TextMerge.apply(cur, s, e, text, spaceIfNeeded);
        if (!replaceRange(node, cur, m.replaceStart, m.replaceEnd, m.inserted, m.cursor)) return false;
        lastMerged = m.text; lastTextStart = m.textStart;
        if (undoText != null && !undoText.equals(text)) {
            undoNode = node; undoStart = m.textStart; undoCleaned = text; undoWith = undoText;
            showUndo();
        }
        return true;
    }

    /** Replaces cur[start,end) with repl. Rich text goes by selection + paste so its formatting survives. */
    private boolean replaceRange(AccessibilityNodeInfo node, String cur, int start, int end, String repl, int cursor) {
        boolean rich = isRich(node.getText());
        if (!rich) {
            Bundle set = new Bundle();
            set.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    cur.substring(0, start) + repl + cur.substring(end));
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, set)) {
                select(node, cursor, cursor);
                return true;
            }
        }
        if (!select(node, start, end)) {
            copy(repl);
            msg("Couldn't place the text, so it was copied. Long-press and Paste.");
            return false;
        }
        return pasteText(node, repl);
    }

    private boolean select(AccessibilityNodeInfo node, int start, int end) {
        Bundle sel = new Bundle();
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start);
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end);
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
    }

    /** Pastes via the clipboard, then puts the user's previous clipboard back. */
    private boolean pasteText(AccessibilityNodeInfo node, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData old = null;
        try { old = cm.getPrimaryClip(); } catch (RuntimeException ignored) {}
        copy(text);
        if (!node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
            msg("This app doesn't allow typing from the bubble, so the text was copied. Long-press and Paste.");
            return false;
        }
        if (old != null) {
            final ClipData restore = old;
            main.postDelayed(() -> {
                if (destroyed) return;
                try { cm.setPrimaryClip(restore); } catch (RuntimeException ignored) {}
            }, 700);
        }
        return true;
    }

    // ---- learning from the user's fixes ----

    /** Starts watching the text we just typed (never in password, number or phone boxes). */
    private void startWatch(AccessibilityNodeInfo node, String inserted) {
        cancelWatch();
        if (sensitive || !prefs.learning() || node == null) return;
        String pkg = node.getPackageName() == null ? "" : node.getPackageName().toString();
        DictationWatch w = DictationWatch.create(node.getViewIdResourceName() + "@" + pkg, pkg, lastMerged, lastTextStart, inserted);
        if (w == null) return;
        watch = w;
        watchNode = node;
        main.postDelayed(watchEnd, WATCH_MS);
    }

    private void cancelWatch() {
        main.removeCallbacks(watchSettle);
        main.removeCallbacks(watchEnd);
        watch = null;
        watchNode = null;
    }

    private void onWatchedTextChanged(AccessibilityEvent event) {
        AccessibilityNodeInfo src = event.getSource();
        if (src == null || watchNode == null || !src.equals(watchNode)) return;
        if (watchNode.refresh()) watch.note(currentText(watchNode));
        main.removeCallbacks(watchSettle);
        main.postDelayed(watchSettle, SETTLE_MS);
    }

    /** The text stopped changing: if the user edited it, learn from it. */
    private void onWatchSettled() {
        if (watch == null || watchNode == null) return;
        if (watchNode.refresh() && watch.isBaseline(currentText(watchNode))) return;   // untouched so far: keep watching
        finishWatch();
    }

    /** The user left the box we typed into: wrap up. */
    private void checkWatchFocus() {
        if (watch == null || destroyed) return;
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null || watchNode == null || !f.equals(watchNode)) finishWatch();
    }

    /** Reads what the field holds now and teaches the store (off the main thread). */
    private void finishWatch() {
        final DictationWatch w = watch;
        final AccessibilityNodeInfo n = watchNode;
        cancelWatch();
        if (w == null || destroyed || !prefs.learning()) return;
        String cur = n != null && n.refresh() ? currentText(n) : null;
        final String finalText = w.finalText(cur);
        try {
            worker.execute(() -> prefs.learningStore().recordOutcome(w.app, w.inserted, finalText));
        } catch (RuntimeException ignored) {}
    }

    // ---- helpers ----

    /** AI cleanup is possible here (whether or not it is switched on). */
    private boolean canUseAi() { return !prefs.apiKey().isEmpty() && !sensitive; }

    private boolean useAi() { return prefs.aiOn() && canUseAi(); }

    /** After typing without cleanup: never leave the user guessing why. */
    private void sayWhyRaw() {
        if (sensitive) msg("Typed as spoken. Password, number and phone boxes are never sent to Claude.");
        else if (prefs.apiKey().isEmpty()) msg("Typed as spoken: no API key. Add it in the Claude Voice app.");
        else showChip("Typed as spoken: AI is off", 6000, false, "Turn on", () -> { prefs.setAiOn(true); msg("AI cleanup is on"); }, false);
    }

    private static String currentText(AccessibilityNodeInfo n) {
        return TextMerge.realText(n.getText(), n.getHintText(), n.isShowingHintText(), n.getContentDescription());
    }

    private void refreshBubble() {
        if (bubble == null) return;
        boolean hearing = state == State.LISTENING && micReady;
        int color = hearing ? COLOR_LISTENING : state == State.IDLE ? COLOR_IDLE : COLOR_BUSY;
        bubble.getBackground().mutate().setTint(color);
        bubble.setAlpha(state == State.IDLE ? 0.85f : 1f);
        pulse.set(bubble, hearing ? Pulse.LISTENING : state == State.IDLE ? Pulse.NONE : Pulse.WORKING);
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

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
