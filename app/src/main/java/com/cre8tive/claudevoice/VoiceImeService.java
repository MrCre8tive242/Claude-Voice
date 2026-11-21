package com.cre8tive.claudevoice;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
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

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The keyboard. Tap mic, talk as long as you want (recognition restarts itself
 * after pauses), tap again, and the cleaned-up text streams into the field.
 */
public class VoiceImeService extends InputMethodService implements RecognitionListener {

    private enum State { IDLE, LISTENING, STOPPING, PROCESSING }

    private static final int COLOR_IDLE = 0xFFD97757, COLOR_LISTENING = 0xFFE5484D, COLOR_BUSY = 0xFF6E6E73;
    /** Silent listening rounds in a row before we stop on our own. */
    private static final int MAX_SILENT_ROUNDS = 4;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private Prefs prefs;
    private ClaudeClient claude;
    private SpeechRecognizer recognizer;

    private State state = State.IDLE;
    private final StringBuilder transcript = new StringBuilder();
    private String partial = "";
    private String selectionAtStart = "";
    private int silentRounds;

    // Undo: the text we last typed, and what to put back instead.
    private String undoInserted, undoOriginal;

    private TextView status;
    private ImageButton mic;
    private Button mode;

    private final Runnable listenTask = () -> { if (state == State.LISTENING) listen(); };
    private final Runnable stopTimeout = () -> { if (state == State.STOPPING) finishDictation(); };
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
    }

    @Override public View onCreateInputView() {
        View v = getLayoutInflater().inflate(R.layout.keyboard, null);
        status = v.findViewById(R.id.status);
        mic = v.findViewById(R.id.btnMic);
        mode = v.findViewById(R.id.btnMode);

        mic.setOnClickListener(x -> { x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onMicTap(); });
        mode.setOnClickListener(x -> { prefs.setAiOn(!prefs.aiOn()); refreshMode(); });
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

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        refreshMode();
        if (state != State.IDLE) return;
        if (prefs.apiKey().isEmpty() && prefs.aiOn()) setStatus("Open the Claude Voice app to add your API key");
        else setStatus("Tap the mic and talk");
        if (prefs.autoStart() && !restarting && !isPasswordField()) startDictation();
    }

    @Override public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        main.removeCallbacks(deleteRepeat);
        if (state == State.LISTENING) cancelListening("Tap the mic and talk");
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (recognizer != null) recognizer.destroy();
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---- mic / speech ----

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
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("No speech recognizer on this phone. Install or update the Google app.");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(this);
        }
        clearUndo();
        InputConnection ic = getCurrentInputConnection();
        CharSequence sel = ic == null ? null : ic.getSelectedText(0);
        selectionAtStart = sel == null ? "" : sel.toString();
        transcript.setLength(0);
        partial = "";
        silentRounds = 0;
        setState(State.LISTENING);
        setStatus(selectionAtStart.isEmpty() ? "Listening… tap to finish" : "Say how to change the selected text…");
        listen();
        // Open the connection to Claude while the user is still talking.
        if (useAi()) worker.execute(claude::warmUp);
    }

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L);
        if (Build.VERSION.SDK_INT >= 33) i.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING,
                RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
        recognizer.startListening(i);
    }

    private void stopDictation() {
        setState(State.STOPPING);
        setStatus("Finishing…");
        main.removeCallbacks(listenTask);
        recognizer.stopListening();
        // Some recognizers never send a final result after stop; don't hang.
        main.removeCallbacks(stopTimeout);
        main.postDelayed(stopTimeout, 2000);
    }

    private void cancelListening(String message) {
        main.removeCallbacks(listenTask);
        main.removeCallbacks(stopTimeout);
        if (recognizer != null) recognizer.cancel();
        setState(State.IDLE);
        setStatus(message);
    }

    @Override public void onPartialResults(Bundle b) {
        String p = best(b);
        if (p != null && !p.isEmpty() && (state == State.LISTENING || state == State.STOPPING)) {
            partial = p;
            silentRounds = 0;
            setStatus(joined(partial));
        }
    }

    @Override public void onResults(Bundle b) {
        if (state != State.LISTENING && state != State.STOPPING) return;
        String r = best(b);
        if (r != null && !r.isEmpty()) {
            if (transcript.length() > 0) transcript.append(' ');
            transcript.append(r);
            silentRounds = 0;
            setStatus(transcript.toString());
        }
        partial = "";
        if (state == State.LISTENING) main.postDelayed(listenTask, 60);   // keep going through pauses
        else finishDictation();
    }

    @Override public void onError(int error) {
        if (state != State.LISTENING && state != State.STOPPING) return;
        boolean quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
        boolean busy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY;

        if (state == State.LISTENING && (quiet || busy)) {
            if (++silentRounds < MAX_SILENT_ROUNDS) { main.postDelayed(listenTask, busy ? 300 : 60); return; }
            // Long silence: wrap up with what we have instead of listening forever.
            if (hasWords()) finishDictation();
            else cancelListening("Stopped listening. Tap the mic to start again.");
            return;
        }
        if (hasWords()) { finishDictation(); return; }
        cancelListening(quiet ? "Didn't catch that. Tap the mic and try again." : describe(error));
    }

    private void finishDictation() {
        if (state != State.LISTENING && state != State.STOPPING) return;
        main.removeCallbacks(listenTask);
        main.removeCallbacks(stopTimeout);
        if (!partial.isEmpty()) { if (transcript.length() > 0) transcript.append(' '); transcript.append(partial); partial = ""; }
        if (recognizer != null) recognizer.cancel();
        final String raw = transcript.toString().trim();
        if (raw.isEmpty()) { setState(State.IDLE); setStatus("Didn't catch that. Tap the mic and try again."); return; }

        final String selection = selectionAtStart;
        final InputConnection ic0 = getCurrentInputConnection();
        final String prefix = selection.isEmpty() ? spacePrefix(ic0) : "";

        if (!useAi()) {
            setState(State.IDLE);
            if (ic0 != null) ic0.commitText(prefix + raw, 1);
            setStatus(isPasswordField() ? "Typed as spoken (password field, AI skipped)" : "Typed as spoken (AI off)");
            return;
        }

        setState(State.PROCESSING);
        setStatus("Claude is cleaning it up…");
        final String field = fieldKey();
        final EditorInfo ei = getCurrentInputEditorInfo();
        final String app = ei == null || ei.packageName == null ? "" : ei.packageName;
        CharSequence b = selection.isEmpty() && ic0 != null ? ic0.getTextBeforeCursor(300, 0) : null;
        final String before = b == null ? "" : b.toString();
        final boolean[] streamed = {false};   // touched on the main thread only

        // Show Claude's text in the field as it arrives.
        final ClaudeClient.Listener live = soFar -> main.post(() -> {
            InputConnection ic = getCurrentInputConnection();
            if (state != State.PROCESSING || ic == null || !field.equals(fieldKey())) return;
            ic.setComposingText(prefix + soFar, 1);
            streamed[0] = true;
        });

        worker.execute(() -> {
            String result = null, error = null;
            try {
                result = selection.isEmpty() ? claude.cleanUp(raw, app, before, live) : claude.edit(selection, raw, app, live);
            } catch (Exception e) {
                error = e.getMessage() == null ? "Couldn't reach Claude" : e.getMessage();
            }
            final String res = result, err = error;
            main.post(() -> finishProcessing(field, prefix, raw, selection, res, err, streamed[0]));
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

    private boolean useAi() { return prefs.aiOn() && !prefs.apiKey().isEmpty() && !isPasswordField(); }

    private boolean hasWords() { return transcript.length() > 0 || !partial.isEmpty(); }

    /** A space if the text before the cursor doesn't already end with whitespace. */
    private static String spacePrefix(InputConnection ic) {
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(1, 0);
        return before != null && before.length() > 0 && !Character.isWhitespace(before.charAt(0)) ? " " : "";
    }

    /** Identifies the field being typed into, to notice if the user leaves it mid-request. */
    private String fieldKey() {
        EditorInfo ei = getCurrentInputEditorInfo();
        return ei == null ? "" : ei.packageName + ":" + ei.fieldId;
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

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Claude Voice", text));
    }

    private static String describe(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "Speech recognition needs internet right now. Check your connection.";
            case SpeechRecognizer.ERROR_AUDIO: return "Microphone problem. Is another app using it?";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Microphone not allowed. Open the Claude Voice app to allow it.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "Speech recognizer is busy. Try again in a moment.";
            case 12: case 13: return "Your speech language isn't downloaded. Check Google voice typing settings.";
            default: return "Speech error " + error + ". Tap the mic and try again.";
        }
    }

    private void setState(State s) { state = s; refreshMic(); }

    private void refreshMic() {
        if (mic == null) return;
        int color = state == State.LISTENING ? COLOR_LISTENING : state == State.IDLE ? COLOR_IDLE : COLOR_BUSY;
        mic.getBackground().mutate().setTint(color);
        mic.setScaleX(1f);
        mic.setScaleY(1f);
    }

    private void refreshMode() {
        if (mode == null) return;
        boolean on = prefs.aiOn();
        mode.setText(on ? "AI ✓" : "AI ✗");
        mode.setAlpha(on ? 1f : 0.5f);
    }

    private String joined(String p) {
        String t = transcript.toString();
        return t.isEmpty() ? p : t + " " + p;
    }

    private static String best(Bundle b) {
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() ? null : r.get(0);
    }

    private void setStatus(String s) { if (status != null) status.setText(s); }

    @Override public void onRmsChanged(float rms) {
        if (state != State.LISTENING || mic == null) return;
        float scale = 1f + Math.max(0f, Math.min(rms, 10f)) / 40f;   // gentle pulse with your voice
        mic.setScaleX(scale);
        mic.setScaleY(scale);
    }
    @Override public void onReadyForSpeech(Bundle b) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onEvent(int type, Bundle b) {}
}
