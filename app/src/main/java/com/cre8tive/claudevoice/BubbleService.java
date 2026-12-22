package com.cre8tive.claudevoice;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Insets;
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
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.animation.DecelerateInterpolator;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Floating mic that appears whenever a text box is focused, in any app, and grows into a pill while you talk.
 * Hold it to talk and let go to finish, or tap once to start and again to stop.
 * While holding: slide straight up to lock hands-free, slide away in any other direction to discard.
 * Drag it to move it; it snaps to the nearest edge and stays clear of the keyboard. With the keyboard closed it
 * shrinks to a sliver on the edge. Tap the spinner while Claude is working to skip the cleanup and type your raw words.
 * {@link PillView} draws it; this class decides what it shows.
 */
public class BubbleService extends AccessibilityService implements SpeechLoop.Callback, PillView.Host {

    private enum State { IDLE, LISTENING, FINISHING, PROCESSING }

    private static final long HOLD_MS = 200, TAP_GRACE_MS = 300, DEADLINE_MS = 12000;
    /** A double tap on ✓ must not also skip Claude. */
    private static final long SKIP_GRACE_MS = 600;
    /** Our own typing can reach us as "text changed" events for a moment. */
    private static final long UNDO_SETTLE_MS = 800;
    /** The ✓ after typing turns back into a mic, to show that it is ready for more. */
    private static final long TICK_MS = 1500;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newCachedThreadPool();

    private Prefs prefs;
    private ClaudeClient claude;
    private SpeechEngine speech;
    private WindowManager wm;
    private PillView pill;
    private WindowManager.LayoutParams lp;
    private boolean pillAdded;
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
    /** The whole text box once our typing has settled; any other text means the user went on. Null until then. */
    private String undoBaseline;
    private boolean undoWithKeyboard;
    private final Runnable undoSettled = () -> {
        if (!destroyed && undoNode != null && undoNode.refresh()) undoBaseline = currentText(undoNode);
    };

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

    /** A message, or "Typed" with Undo. Shown on the pill while nothing is being dictated. */
    private static final class Notice {
        final String text, action;
        final Runnable onAction;
        final boolean closable, undo;
        boolean tick;
        Notice(String text, String action, Runnable onAction, boolean closable, boolean undo, boolean tick) {
            this.text = text; this.action = action; this.onAction = onAction;
            this.closable = closable; this.undo = undo; this.tick = tick;
        }
    }
    private Notice notice;
    private final Runnable tickEnd = () -> { if (!destroyed && notice != null && notice.tick) { notice.tick = false; render(); } };
    private final Runnable noticeEnd = () -> { if (!destroyed) { notice = null; render(); } };

    // where the pill is
    private boolean onRight = true, boxFocused, keyboardOpen;
    private int dotY, keyboardTop;
    private ValueAnimator snap;

    // touch handling
    private float downRawX, downRawY;
    private int downX, downY;
    private boolean onDot, dragging, holding, startedThisTouch, discardArmed, lockedThisTouch, justLocked;
    private long holdStartedAt, stoppedAt;
    private final Runnable holdStart = () -> {
        holding = true;
        holdStartedAt = SystemClock.uptimeMillis();
        startedThisTouch = startDictation();
        if (!startedThisTouch) render();
    };
    private final Runnable lockedHintEnd = () -> { justLocked = false; if (!destroyed && state == State.LISTENING) render(); };
    private final Runnable focusCheck = () -> { updateVisibility(); checkWatchFocus(); };
    private final Runnable deadline = () -> {
        if (!destroyed && state == State.PROCESSING)
            abandon(pendSelection.isEmpty() ? "Claude is slow, so your words were typed as spoken" : "Claude is slow, so your text was left unchanged");
    };

    @Override protected void onServiceConnected() {
        prefs = new Prefs(this);
        claude = new ClaudeClient(prefs);
        speech = new SpeechRouter(this, this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        createPill();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (destroyed) return;
        main.removeCallbacks(focusCheck);
        main.postDelayed(focusCheck, 120);
        if (watch != null && event.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) onWatchedTextChanged(event);
        if (undoBaseline != null && event.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) checkUndoText();
    }

    @Override public void onInterrupt() {}

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // metrics may not be updated yet, so clamp on the next loop turn
        main.post(() -> { if (!destroyed && pill != null) { loadPosition(); updateVisibility(); } });
    }

    @Override public void onDestroy() {
        destroyed = true;
        gen++;
        main.removeCallbacksAndMessages(null);
        watch = null; watchNode = null;
        if (snap != null) snap.cancel();
        if (speech != null) speech.destroy();
        if (pillAdded) { wm.removeView(pill); pillAdded = false; }
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---- the pill: what it shows ----

    private void createPill() {
        pill = new PillView(this, this);
        pill.setVisibility(View.GONE);
        lp = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {   // plain screen coordinates, the same ones the keyboard's bounds use
            lp.setFitInsetsTypes(0);
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        loadPosition();
        pill.showDot();
        placePill();
        wm.addView(pill, lp);
        pillAdded = true;
        updateVisibility();
    }

    /** Looks at the focused box and the keyboard, then draws the pill to match. */
    private void updateVisibility() {
        if (pill == null || destroyed) return;
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        boxFocused = f != null && f.isEditable();
        findKeyboard();
        if (state == State.IDLE && boxFocused) {
            String pkg = f.getPackageName() == null ? "" : f.getPackageName().toString();
            currentPkg = pkg;
            if (snoozedPkg != null && !snoozedPkg.equals(pkg)) snoozedPkg = null;   // changed app: wake up again
            if (undoNode != null && !f.equals(undoNode)) clearUndo();   // left the box
            if (snoozedPkg == null && keyboardOpen && !pkg.equals(hintPkg)) {
                hintPkg = pkg;
                if (notice == null) show(new Notice("Hold the mic to talk", null, null, true, false, false), 3000);
            }
        }
        render();
    }

    /** Where the on-screen keyboard is, if it is open. */
    private void findKeyboard() {
        keyboardOpen = false;
        List<AccessibilityWindowInfo> all;
        try { all = getWindows(); } catch (RuntimeException e) { all = null; }
        if (all == null || all.isEmpty()) { keyboardOpen = true; keyboardTop = screen()[1]; return; }   // can't tell: stay usable
        Rect r = new Rect();
        for (AccessibilityWindowInfo w : all) {
            if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
            w.getBoundsInScreen(r);
            if (r.height() < dp(80)) continue;   // only a toolbar, as with a hardware keyboard
            keyboardOpen = true;
            // A small floating keyboard doesn't fill the bottom of the screen, so there is nothing to stay above.
            keyboardTop = r.width() >= screen()[0] * 3 / 4 ? r.top : screen()[1];
        }
    }

    /** Draws the current state. Every state has its own shape. */
    private void render() {
        if (pill == null || destroyed) return;
        boolean show = true;
        if (state == State.LISTENING) renderListening();
        else if (state != State.IDLE)
            pill.showWorking(state == State.FINISHING ? "Finishing" : "Cleaning up", editing(), state == State.PROCESSING, this::discard);
        else {
            boolean mic = boxFocused && snoozedPkg == null;
            Notice n = notice;
            // Undo belongs to its text box: it goes when the box does, and tucks away with the keyboard.
            if (n != null && n.undo && (!mic || (undoWithKeyboard && !keyboardOpen))) n = null;
            if (n != null) pill.showNotice(n.text, n.tick, mic, n.action, n.onAction, n.closable && mic ? this::snooze : null);
            else if (keyboardOpen) pill.showDot();
            else pill.showSliver();
            show = n != null || mic;
        }
        pill.setVisibility(show ? View.VISIBLE : View.GONE);
        placePill();
    }

    private boolean editing() { return !selectionAtStart.isEmpty() && useAi(); }

    private void renderListening() {
        boolean editing = editing(), held = holding && !lockedThisTouch;
        boolean spoken = !sensitive && !heard.isEmpty() && !discardArmed;   // never shows what you say into a password or number box
        String said;
        if (discardArmed) said = "Let go to discard";
        else if (spoken) said = editing ? "Change: " + heard : heard;
        else said = !micReady ? "Starting…" : editing ? "Say how to change the selected text…" : "Listening…";
        String hint = held ? (discardArmed ? "Slide back to keep it" : "Slide up to lock, away to discard")
                : justLocked ? "Locked. Tap ✓ when you're done." : null;
        String ai = !held && canUseAi() && selectionAtStart.isEmpty() ? (prefs.aiOn() ? "AI on" : "AI off") : null;
        pill.showListening(said, spoken, hint, micReady, editing, held, discardArmed, ai, this::toggleAi, this::discard);
    }

    private void show(Notice n, long ms) {
        if (destroyed || pill == null) return;
        main.removeCallbacks(noticeEnd);
        main.removeCallbacks(tickEnd);
        notice = n;
        if (n.tick) main.postDelayed(tickEnd, TICK_MS);
        if (ms > 0) main.postDelayed(noticeEnd, ms);
        render();
    }

    private void hideNotice() {
        main.removeCallbacks(noticeEnd);
        if (notice == null) return;
        notice = null;
        render();
    }

    private void msg(String s) {
        show(new Notice(s, null, null, state == State.IDLE, false, false), 3000 + Math.min(4000, s.length() * 40L));
    }

    private void snooze() {
        snoozedPkg = currentPkg == null ? "" : currentPkg;
        clearUndo();
        hideNotice();
        updateVisibility();
    }

    // ---- the pill: where it is ----

    /** Puts the pill where the user last left it in this orientation. */
    private void loadPosition() {
        int[] sc = screen();
        boolean land = sc[0] > sc[1];
        onRight = PillPlace.snapsRight(prefs.bubbleX(land, sc[0]), dp(PillView.DOT_DP), sc[0]);
        dotY = prefs.bubbleY(land, sc[1] / 3);
        pill.setSide(onRight);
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

    /** The part of the screen the pill may use, clear of the system bars and the keyboard: {left, top, right, bottom}. */
    private int[] usable() {
        int[] sc = screen();
        int l = 0, t = dp(24), r = 0, b = dp(48);
        if (Build.VERSION.SDK_INT >= 30) {
            Insets in = wm.getCurrentWindowMetrics().getWindowInsets()
                    .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            l = in.left; t = in.top; r = in.right; b = in.bottom;
        }
        int bottom = sc[1] - b;
        return new int[]{l, t, sc[0] - r, keyboardOpen ? Math.min(bottom, keyboardTop) : bottom};
    }

    /** Sizes the window to the current shape and puts it in place. During a drag it only keeps its bottom edge still. */
    private void placePill() {
        int[] u = usable();
        int edge = pill.shape() == PillView.SLIVER ? 0 : dp(8);
        int[] size = pill.sizeFor(u[2] - u[0] - 2 * dp(8));
        if (dragging) {
            lp.y += lp.height - size[1];
            if (onRight) lp.x += lp.width - size[0];
        } else if (snap == null || !snap.isRunning()) {
            int[] at = PillPlace.place(u[0], u[2], u[1], u[3], onRight, dotY, dp(PillView.DOT_DP), size[0], size[1], edge, dp(8));
            lp.x = at[0]; lp.y = at[1];
        }
        lp.width = size[0]; lp.height = size[1];
        if (pillAdded) wm.updateViewLayout(pill, lp);
    }

    /** After a drag: remember the place, and slide to the nearest edge. */
    private void snapToEdge() {
        int[] sc = screen(), u = usable();
        int dotSize = dp(PillView.DOT_DP);
        onRight = PillPlace.snapsRight(lp.x, lp.width, sc[0]);
        dotY = Math.max(u[1], Math.min(lp.y + lp.height, u[3] - dp(8)) - dotSize);
        prefs.setBubblePosition(sc[0] > sc[1], onRight ? sc[0] : 0, dotY);
        pill.setSide(onRight);
        final int fromX = lp.x, fromY = lp.y;
        dragging = false;
        if (snap != null) snap.cancel();
        render();   // works out where it belongs
        final int toX = lp.x, toY = lp.y;
        lp.x = fromX; lp.y = fromY;
        wm.updateViewLayout(pill, lp);
        snap = ValueAnimator.ofFloat(0f, 1f);
        snap.setDuration(180);
        snap.setInterpolator(new DecelerateInterpolator());
        snap.addUpdateListener(a -> {
            if (destroyed || !pillAdded || dragging) return;
            float f = (float) a.getAnimatedValue();
            lp.x = Math.round(fromX + (toX - fromX) * f);
            lp.y = Math.round(fromY + (toY - fromY) * f);
            wm.updateViewLayout(pill, lp);
        });
        snap.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { main.post(() -> { if (!destroyed && !dragging) placePill(); }); }
        });
        snap.start();
    }

    // ---- touch ----

    @Override public void onDotClick() { tap(); }

    @Override public void onPillTouch(MotionEvent e, boolean dot) {
        if (destroyed) return;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (snap != null) snap.cancel();
                downRawX = e.getRawX(); downRawY = e.getRawY();
                downX = lp.x; downY = lp.y;
                onDot = dot;
                dragging = holding = startedThisTouch = discardArmed = lockedThisTouch = false;
                main.removeCallbacks(holdStart);
                if (dot && state == State.IDLE) { speech.prepare(); main.postDelayed(holdStart, HOLD_MS); }
                return;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getRawX() - downRawX, dy = e.getRawY() - downRawY;
                if (!holding && !dragging && Math.hypot(dx, dy) > ViewConfiguration.get(this).getScaledTouchSlop()) {
                    dragging = true;
                    main.removeCallbacks(holdStart);
                    downX = lp.x; downY = lp.y;   // the pill may have changed size since the finger went down
                    downRawX = e.getRawX(); downRawY = e.getRawY();
                    return;
                }
                if (holding && startedThisTouch && !lockedThisTouch && state == State.LISTENING) slideWhileHolding(dx, dy);
                if (dragging) {
                    int[] sc = screen();
                    lp.x = Math.max(0, Math.min(downX + (int) dx, sc[0] - lp.width));
                    lp.y = Math.max(0, Math.min(downY + (int) dy, sc[1] - lp.height));
                    wm.updateViewLayout(pill, lp);
                }
                return;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(holdStart);
                if (dragging) snapToEdge();
                else if (holding) letGo();
                else if (onDot && e.getActionMasked() == MotionEvent.ACTION_UP) tap();
        }
    }

    /** Straight up locks hands-free; away in any other direction gets ready to discard. */
    private void slideWhileHolding(float dx, float dy) {
        int g = PillGesture.of(dx, dy, getResources().getDisplayMetrics().density, discardArmed, downRawY);
        if (g == PillGesture.LOCK) {
            lockedThisTouch = justLocked = true;
            buzz();
            main.removeCallbacks(lockedHintEnd);
            main.postDelayed(lockedHintEnd, 2500);
            render();
        } else if (discardArmed != (g == PillGesture.DISCARD)) {
            discardArmed = !discardArmed;
            buzz();
            render();
        }
    }

    private void letGo() {
        boolean armed = discardArmed, locked = lockedThisTouch;
        holding = discardArmed = false;
        if (!startedThisTouch || state != State.LISTENING) return;
        if (armed) discard();
        else if (locked || SystemClock.uptimeMillis() - holdStartedAt < TAP_GRACE_MS) render();   // locked, or a slow tap: keep listening
        else { buzz(); stopListening(); }   // let go = done
    }

    /** A quick tap: start, finish, or skip Claude while it is working. */
    private void tap() {
        if (state == State.IDLE) startDictation();
        else if (state == State.LISTENING) { buzz(); stopListening(); }
        else if (state == State.PROCESSING && SystemClock.uptimeMillis() - stoppedAt > SKIP_GRACE_MS) {
            buzz();
            abandon(pendSelection.isEmpty() ? "Skipped Claude, typed your words as spoken" : "Cancelled, your text was left unchanged");
        }
    }

    // ---- undo ----

    /** "Typed" and Undo, until the user types or leaves the box. */
    private void showUndo() {
        undoBaseline = null;
        undoWithKeyboard = keyboardOpen;
        main.removeCallbacks(undoSettled);
        main.postDelayed(undoSettled, UNDO_SETTLE_MS);
        show(new Notice("Typed", "Undo", this::doUndo, false, true, true), 0);
    }

    private void checkUndoText() {
        if (undoNode == null || !undoNode.refresh() || !undoBaseline.equals(currentText(undoNode))) clearUndo();
    }

    private void clearUndo() {
        main.removeCallbacks(undoSettled);
        undoNode = null; undoBaseline = null; undoCleaned = ""; undoWith = "";
        if (notice != null && notice.undo) hideNotice();
    }

    private void doUndo() {
        final AccessibilityNodeInfo n = undoNode;
        final int start = undoStart;
        final String cleaned = undoCleaned, with = undoWith;
        clearUndo();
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
        justLocked = false;
        main.removeCallbacks(noticeEnd);
        notice = null;
        render();
        if (useAi()) worker.execute(claude::warmUp);
        return true;
    }

    private String heard = "";

    /** The microphone is open: this buzz means "talk now". */
    @Override public void onReady() {
        if (destroyed || state != State.LISTENING) return;
        micReady = true;
        buzz();
        render();
    }

    private void stopListening() {
        state = State.FINISHING;   // before stop(), which may deliver the result straight away
        stoppedAt = SystemClock.uptimeMillis();
        render();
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
        buzz();
        msg(editing ? "Discarded, your text was left unchanged" : "Discarded");
    }

    private void toggleAi() {
        prefs.setAiOn(!prefs.aiOn());
        render();
    }

    @Override public void onHeard(String soFar) {
        if (destroyed || state != State.LISTENING) return;
        heard = soFar == null ? "" : soFar.trim();
        micReady = true;   // in case this engine never told us it was ready
        render();
    }

    @Override public void onLevel(float rms) {
        if (destroyed || state != State.LISTENING || pill == null) return;
        pill.setLevel(rms);
    }

    @Override public void onFailed(String message) {
        if (destroyed || (state != State.LISTENING && state != State.FINISHING)) return;
        state = State.IDLE;
        msg(message);
    }

    @Override public void onDone(String raw) {
        if (destroyed || (state != State.LISTENING && state != State.FINISHING)) return;
        if (raw.isEmpty()) { state = State.IDLE; msg("Didn't catch that. Try again."); return; }
        final String selection = selectionAtStart;
        final AccessibilityNodeInfo node = target;
        final String app = node.getPackageName() == null ? "" : node.getPackageName().toString();
        historyId = sensitive ? 0 : prefs.history().add(app, raw);   // saved first, so nothing said is lost
        final long myHistory = historyId;
        if (!useAi()) {
            state = State.IDLE; updateVisibility();
            if (insert(node, raw, selection.isEmpty(), null)) sayWhyRaw();
            return;
        }

        state = State.PROCESSING;
        render();
        final int myGen = ++gen;
        pendRaw = raw; pendSelection = selection; pendNode = node;
        main.removeCallbacks(deadline);
        main.postDelayed(deadline, DEADLINE_MS);
        final String before = beforeCursor;
        final ClaudeClient.Listener live = soFar -> main.post(() -> {
            if (destroyed || myGen != gen || state != State.PROCESSING || soFar == null || soFar.trim().isEmpty()) return;
            main.removeCallbacks(deadline);   // Claude is still writing: only give up when it goes quiet
            main.postDelayed(deadline, DEADLINE_MS);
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
                updateVisibility();
                prefs.noteClaudeResult(err);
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
        updateVisibility();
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
        } else if (undoText != null) show(new Notice("Typed", null, null, false, false, true), TICK_MS);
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
        else show(new Notice("Typed as spoken: AI is off", "Turn on", () -> { prefs.setAiOn(true); msg("AI cleanup is on"); }, false, false, false), 6000);
    }

    private static String currentText(AccessibilityNodeInfo n) {
        return TextMerge.realText(n.getText(), n.getHintText(), n.isShowingHintText(), n.getContentDescription());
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
