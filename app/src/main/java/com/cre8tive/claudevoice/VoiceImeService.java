package com.cre8tive.claudevoice;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The keyboard. Tap mic, talk as long as you want (recognition restarts itself
 * after pauses), tap again, and the cleaned-up text streams into the field.
 */
public class VoiceImeService extends InputMethodService {

    private enum State { IDLE, LISTENING, STOPPING, PROCESSING }

    private static final int COLOR_IDLE = 0xFFD97757, COLOR_LISTENING = 0xFFE5484D, COLOR_BUSY = 0xFF6E6E73;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private Prefs prefs;
    private ClaudeClient claude;
    private SpeechEngine speech;
    private boolean destroyed, userStopped, sensitiveAtStart;
    private String dictationField = "";
    /** Bumped whenever the target field may have changed. */
    private int inputGeneration;

    private State state = State.IDLE;
    private String selectionAtStart = "", appAtStart = "";
    /** Bumped when a dictation is discarded, so a late reply is ignored. */
    private volatile int gen;
    /** Claude's text is in the field as composing text right now. */
    private boolean streamed;
    /** This dictation in the "Recent dictations" list, or 0. */
    private long historyId;

    // Undo: the text we last typed, and what to put back instead.
    private String undoInserted, undoOriginal;

    // learning: the text we typed is watched for a while, to learn from the user's fixes
    private static final long SETTLE_MS = 2000, WATCH_MS = 60000;
    private DictationWatch watch;
    private final Runnable watchSettle = () -> { if (!destroyed) onWatchSettled(); };
    private final Runnable watchEnd = () -> { if (!destroyed) endWatch(); };

    private TextView status;
    private ImageButton mic;
    private Button mode;
    private final Pulse pulse = new Pulse();

    private final Runnable deleteRepeat = new Runnable() {
        @Override public void run() {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            main.postDelayed(this, 50);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
        claude = new ClaudeClient(prefs);
        speech = new SpeechRouter(this, speechCb);
    }

    @Override public View onCreateInputView() {
        View v = getLayoutInflater().inflate(R.layout.keyboard, null);
        status = v.findViewById(R.id.status);
        mic = v.findViewById(R.id.btnMic);
        mode = v.findViewById(R.id.btnMode);

        mic.setOnClickListener(x -> { x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onMicTap(); });
        mode.setOnClickListener(x -> {
            if (state != State.IDLE) { discard(); return; }
            prefs.setAiOn(!prefs.aiOn());
            refreshMode();
        });
        status.setOnClickListener(x -> undo());
        v.findViewById(R.id.btnSwitch).setOnClickListener(x -> switchKeyboard());
        v.findViewById(R.id.btnSpace).setOnClickListener(x -> type(" "));
        v.findViewById(R.id.btnEnter).setOnClickListener(x -> pressEnter());

        ViewGroup punct = v.findViewById(R.id.punctRow);
        for (int i = 0; i < punct.getChildCount(); i++) {
            Button b = (Button) punct.getChildAt(i);
            b.setOnClickListener(x -> type(b.getText().toString()));
        }

        // Backspace repeats while held.
        v.findViewById(R.id.btnDelete).setOnTouchListener((x, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                if (state == State.PROCESSING) return true;
                clearUndo();
                x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                main.postDelayed(deleteRepeat, 400);
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                main.removeCallbacks(deleteRepeat);
                x.performClick();
            }
            return true;
        });

        refreshMode();
        refreshMic();
        return v;
    }

    @Override public void onStartInput(EditorInfo attribute, boolean restarting) {
        if (!restarting) endWatch();   // a different field: wrap up the old one first
        super.onStartInput(attribute, restarting);
        if (!restarting) inputGeneration++;
    }

    @Override public void onFinishInput() {
        endWatch();
        super.onFinishInput();
        inputGeneration++;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (!restarting) inputGeneration++;
        refreshMode();
        if (state != State.IDLE) return;
        if (prefs.apiKey().isEmpty() && prefs.aiOn()) setStatus("Open the Claude Voice app to add your API key");
        else setStatus("Tap the mic and talk");
        if (prefs.autoStart() && !restarting && !isPasswordField()) startDictation();
    }

    @Override public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        main.removeCallbacks(deleteRepeat);
        // Don't throw words away: stop and let the result be typed or copied.
        if (state == State.LISTENING) stopDictation();
    }

    @Override public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if (watch == null || destroyed || state == State.PROCESSING) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || !watch.fieldId.equals(fieldKey())) return;
        watch.note(fullText(ic));
        main.removeCallbacks(watchSettle);
        main.postDelayed(watchSettle, SETTLE_MS);
    }

    @Override public void onDestroy() {
        destroyed = true;
        watch = null;
        main.removeCallbacksAndMessages(null);
        pulse.stop();
        speech.destroy();
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---- mic / speech ----

    private final SpeechLoop.Callback speechCb = new SpeechLoop.Callback() {
        @Override public void onReady() {
            if (destroyed || state != State.LISTENING) return;
            if (mic != null) mic.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            setStatus(selectionAtStart.isEmpty() || !useAi() ? "Listening… tap to finish" : "Say how to change the selected text…");
        }
        @Override public void onHeard(String soFar) {
            if (!destroyed && (state == State.LISTENING || state == State.STOPPING)) setStatus(isSensitiveField() ? "Listening… tap to finish" : soFar);
        }
        @Override public void onLevel(float rms) {}
        @Override public void onDone(String transcript) {
            if (!destroyed && (state == State.LISTENING || state == State.STOPPING)) finishDictation(transcript);
        }
        @Override public void onFailed(String message) {
            if (destroyed || (state != State.LISTENING && state != State.STOPPING)) return;
            setState(State.IDLE);
            setStatus(message);
        }
    };

    private void onMicTap() {
        if (state == State.IDLE) startDictation();
        else if (state == State.LISTENING) stopDictation();
    }

    private void startDictation() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus("Microphone not allowed. Open the Claude Voice app and tap “Allow microphone”.");
            startActivity(new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        clearUndo();
        endWatch();
        InputConnection ic = getCurrentInputConnection();
        CharSequence sel = ic == null ? null : ic.getSelectedText(0);
        selectionAtStart = sel == null ? "" : sel.toString();
        String err = speech.start();
        if (err != null) { setStatus(err); return; }
        dictationField = fieldKey();
        sensitiveAtStart = isSensitiveField();
        EditorInfo ei = getCurrentInputEditorInfo();
        appAtStart = ei == null || ei.packageName == null ? "" : ei.packageName;
        userStopped = false;
        historyId = 0;
        setState(State.LISTENING);
        setStatus("Starting…");   // onReady says when to talk
        // Open the connection to Claude while the user is still talking.
        if (useAi()) worker.execute(claude::warmUp);
    }

    private void stopDictation() {
        userStopped = true;
        setState(State.STOPPING);
        setStatus("Finishing…");
        speech.stop();
    }

    /** Throws the current dictation away: nothing is typed, copied or kept. */
    private void discard() {
        if (state == State.IDLE) return;
        speech.cancel();
        gen++;
        claude.cancel();
        InputConnection ic = getCurrentInputConnection();
        if (streamed && ic != null && dictationField.equals(fieldKey())) {   // take back what was already shown
            ic.setComposingText(selectionAtStart, 1);
            ic.finishComposingText();
        }
        streamed = false;
        if (historyId != 0) prefs.history().delete(historyId);
        historyId = 0;
        setState(State.IDLE);
        setStatus(selectionAtStart.isEmpty() ? "Discarded" : "Discarded, your text was left unchanged");
    }

    private void finishDictation(String rawText) {
        final String raw = rawText == null ? "" : rawText.trim();
        if (raw.isEmpty()) {
            setState(State.IDLE);
            setStatus(userStopped ? "Didn't catch that. Tap the mic and try again."
                    : "Stopped listening. Tap the mic to start again.");
            return;
        }

        final String selection = selectionAtStart;
        final String field = dictationField;
        final InputConnection ic0 = getCurrentInputConnection();
        final String pkg = appAtStart;
        // Saved first, so nothing said is lost. Never from password, number or phone fields.
        historyId = sensitiveAtStart ? 0 : prefs.history().add(pkg, raw);
        final long myHistory = historyId;

        // Keyboard closed or the user moved elsewhere while we were finishing.
        if (ic0 == null || !field.equals(fieldKey())) {
            setState(State.IDLE);
            copyToClipboard(raw);
            toast("Keyboard closed, so your text was copied. Paste it where you want it.");
            setStatus("Copied to clipboard. Paste it where you want it.");
            return;
        }

        final String prefix = selection.isEmpty() ? spacePrefix(ic0) : "";

        if (!useAi()) {
            setState(State.IDLE);
            ic0.commitText(prefix + raw, 1);
            setStatus(isPasswordField() ? "Typed as spoken (password field, AI skipped)"
                    : isSensitiveField() ? "Typed as spoken (number field, AI skipped)"
                    : prefs.apiKey().isEmpty() ? "Typed as spoken: no API key. Add it in the Claude Voice app."
                    : "Typed as spoken (AI off)");
            return;
        }

        setState(State.PROCESSING);
        setStatus("Claude is cleaning it up…");
        final boolean ctx = prefs.sendContext();
        final String app = ctx ? pkg : "";
        CharSequence b = ctx && selection.isEmpty() ? ic0.getTextBeforeCursor(300, 0) : null;
        final String before = b == null ? "" : b.toString();
        final int myGen = ++gen;
        streamed = false;

        // Show Claude's text in the field as it arrives.
        final ClaudeClient.Listener live = soFar -> main.post(() -> {
            InputConnection ic = getCurrentInputConnection();
            if (destroyed || myGen != gen || state != State.PROCESSING || ic == null || !field.equals(fieldKey())) return;
            ic.setComposingText(prefix + soFar, 1);
            streamed = true;
        });

        worker.execute(() -> {
            if (myGen != gen) return;   // discarded before it was sent
            String result = null, error = null;
            try {
                result = selection.isEmpty() ? claude.cleanUp(raw, app, before, live) : claude.edit(selection, raw, app, live);
            } catch (Exception e) {
                error = e.getMessage() == null ? "Couldn't reach Claude" : e.getMessage();
            }
            final String res = result, err = error;
            prefs.noteClaudeResult(err);
            main.post(() -> {
                if (destroyed || myGen != gen) return;   // discarded, or the service is gone
                if (res != null) prefs.history().setText(myHistory, res);
                finishProcessing(field, prefix, raw, selection, res, err, streamed);
            });
        });
    }

    private void finishProcessing(String field, String prefix, String raw, String selection,
                                  String result, String error, boolean streamed) {
        setState(State.IDLE);
        InputConnection ic = getCurrentInputConnection();
        boolean editMode = !selection.isEmpty();

        // The user moved to another field or app while Claude was working: don't type into the wrong place.
        if (ic == null || !field.equals(fieldKey())) {
            if (result != null || !editMode) {
                copyToClipboard(result != null ? result : raw);
                toast("You switched fields, so the text was copied.");
                setStatus("You switched fields, so the text was copied. Paste it where you want it.");
            }
            return;
        }

        if (result == null && editMode) {          // edit failed: put the selection back untouched
            if (streamed) { ic.setComposingText(selection, 1); ic.finishComposingText(); }
            setStatus(error + " — your text was left unchanged");
            return;
        }

        // Never lose what was said: on failure, type the raw words.
        String text = prefix + (result != null ? result : raw);
        ic.setComposingText(text, 1);
        ic.finishComposingText();

        if (result == null) { setStatus(error + " — typed your words as spoken"); return; }
        if (!editMode) startWatch(ic, field, text.substring(prefix.length()));
        String original = editMode ? selection : prefix + raw;
        if (!text.equals(original)) {
            undoInserted = text;
            undoOriginal = original;
            setStatus(editMode ? "Done · tap here to undo" : "Done · tap here for your exact words");
        } else {
            setStatus("Done");
        }
    }

    /** Swaps the last result back to what was there (or what was said). */
    private void undo() {
        if (state != State.IDLE || undoInserted == null) return;
        watch = null;   // the user took our text back out: nothing to learn from it
        main.removeCallbacks(watchSettle);
        main.removeCallbacks(watchEnd);
        InputConnection ic = getCurrentInputConnection();
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(undoInserted.length(), 0);
        if (before != null && undoInserted.contentEquals(before)) {
            ic.beginBatchEdit();
            ic.deleteSurroundingText(undoInserted.length(), 0);
            ic.commitText(undoOriginal, 1);
            ic.endBatchEdit();
            setStatus("Undone");
        } else {
            setStatus("Can't undo: the text has changed");
        }
        clearUndo();
    }

    private void clearUndo() { undoInserted = null; undoOriginal = null; }

    // ---- learning from the user's fixes ----

    /** The whole text of the field (as far as the editor will tell us). */
    private static String fullText(InputConnection ic) {
        try {
            android.view.inputmethod.ExtractedText et = ic.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(), 0);
            if (et != null && et.text != null) return et.text.toString();
        } catch (RuntimeException ignored) {}
        CharSequence b = ic.getTextBeforeCursor(4000, 0), a = ic.getTextAfterCursor(4000, 0);
        return (b == null ? "" : b.toString()) + (a == null ? "" : a.toString());
    }

    /** Starts watching the text we just typed (never in password, number or phone fields). */
    private void startWatch(InputConnection ic, String field, String inserted) {
        endWatch();
        if (!prefs.learning() || isSensitiveField() || ic == null || inserted.trim().isEmpty()) return;
        CharSequence b = ic.getTextBeforeCursor(4000, 0);
        String full = fullText(ic);
        int start = b == null ? -1 : b.length() - inserted.length();
        if (start < 0 || !full.startsWith(inserted, start)) {   // cursor-based guess missed: find the text itself
            start = full.lastIndexOf(inserted);
            if (start < 0) return;
        }
        EditorInfo ei = getCurrentInputEditorInfo();
        watch = DictationWatch.create(field, ei == null || ei.packageName == null ? "" : ei.packageName, full, start, inserted);
        if (watch != null) main.postDelayed(watchEnd, WATCH_MS);
    }

    private void onWatchSettled() {
        if (watch == null) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && watch.fieldId.equals(fieldKey()) && watch.isBaseline(fullText(ic))) return;   // untouched so far
        endWatch();
    }

    /** Wraps up: learns from what the field holds now (or the last version seen if it is gone). */
    private void endWatch() {
        final DictationWatch w = watch;
        watch = null;
        main.removeCallbacks(watchSettle);
        main.removeCallbacks(watchEnd);
        if (w == null || destroyed || !prefs.learning()) return;
        InputConnection ic = getCurrentInputConnection();
        String cur = ic != null && w.fieldId.equals(fieldKey()) ? fullText(ic) : null;
        final String finalText = w.finalText(cur);
        try {
            worker.execute(() -> prefs.learningStore().recordOutcome(w.app, w.inserted, finalText));
        } catch (RuntimeException ignored) {}
    }

    // ---- typing ----

    private void type(String s) {
        if (state == State.PROCESSING) return;
        clearUndo();
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }

    private void pressEnter() {
        if (state == State.PROCESSING) return;
        clearUndo();
        EditorInfo ei = getCurrentInputEditorInfo();
        int action = ei == null ? EditorInfo.IME_ACTION_NONE : ei.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiLine = ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if (!multiLine && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
                && (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) ic.performEditorAction(action);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
    }

    private void switchKeyboard() {
        if (Build.VERSION.SDK_INT >= 28 && switchToPreviousInputMethod()) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.showInputMethodPicker();
    }

    // ---- helpers ----

    private boolean useAi() { return prefs.aiOn() && !prefs.apiKey().isEmpty() && !isSensitiveField(); }

    /** A space if the text before the cursor doesn't already end with whitespace. */
    private static String spacePrefix(InputConnection ic) {
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(1, 0);
        return before != null && before.length() > 0 && !Character.isWhitespace(before.charAt(0)) ? " " : "";
    }

    /** Identifies the field being typed into, to notice if the user leaves it mid-request. */
    private String fieldKey() {
        EditorInfo ei = getCurrentInputEditorInfo();
        return ei == null ? "" : ei.packageName + ":" + ei.fieldId + ":" + inputGeneration;
    }

    /** Password fields are typed as spoken and never sent to Claude. */
    private boolean isPasswordField() {
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei == null) return false;
        int cls = ei.inputType & InputType.TYPE_MASK_CLASS, var = ei.inputType & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_TEXT) return var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        return cls == InputType.TYPE_CLASS_NUMBER && var == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }

    /** Password, number and phone fields are typed as spoken and never sent to Claude. */
    private boolean isSensitiveField() {
        if (isPasswordField()) return true;
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei == null) return false;
        int cls = ei.inputType & InputType.TYPE_MASK_CLASS;
        return cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Claude Voice", text));
    }

    private void setState(State s) { state = s; refreshMic(); refreshMode(); }

    private void refreshMic() {
        if (mic == null) return;
        int color = state == State.LISTENING ? COLOR_LISTENING : state == State.IDLE ? COLOR_IDLE : COLOR_BUSY;
        mic.getBackground().mutate().setTint(color);
        pulse.set(mic, state == State.LISTENING ? Pulse.LISTENING : state == State.IDLE ? Pulse.NONE : Pulse.WORKING);
    }

    private void refreshMode() {
        if (mode == null) return;
        if (state != State.IDLE) {   // while busy this key throws the dictation away
            mode.setText("✕");
            mode.setContentDescription("Discard this dictation");
            mode.setAlpha(1f);
            return;
        }
        boolean on = prefs.aiOn();
        mode.setContentDescription(on ? "AI cleanup is on" : "AI cleanup is off");
        mode.setText(on ? "AI ✓" : "AI ✗");
        mode.setAlpha(on ? 1f : 0.5f);
    }

    /** Long text is cut at the start, so the newest words always show. */
    private void setStatus(String s) {
        if (status == null) return;
        int width = status.getWidth() - status.getPaddingLeft() - status.getPaddingRight();
        status.setText(PillView.fit(status, s == null ? "" : s, width, 3));
    }
}
