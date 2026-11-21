package com.cre8tive.claudevoice;

import android.Manifest;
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
import android.view.KeyEvent;
import android.view.View;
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
 * after pauses), tap again, and the cleaned-up text is typed into the field.
 */
public class VoiceImeService extends InputMethodService implements RecognitionListener {

    private enum State { IDLE, LISTENING, STOPPING, PROCESSING }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private Prefs prefs;
    private ClaudeClient claude;
    private SpeechRecognizer recognizer;

    private State state = State.IDLE;
    private final StringBuilder transcript = new StringBuilder();
    private String partial = "";
    private String selectionAtStart = "";

    private TextView status;
    private ImageButton mic;
    private Button mode;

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

        mic.setOnClickListener(x -> onMicTap());
        mode.setOnClickListener(x -> { prefs.setAiOn(!prefs.aiOn()); refreshMode(); });
        v.findViewById(R.id.btnSwitch).setOnClickListener(x -> switchKeyboard());
        v.findViewById(R.id.btnDelete).setOnClickListener(x -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL));
        v.findViewById(R.id.btnSpace).setOnClickListener(x -> commit(" "));
        v.findViewById(R.id.btnEnter).setOnClickListener(x -> pressEnter());
        refreshMode();
        return v;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        refreshMode();
        if (state == State.IDLE) setStatus(prefs.apiKey().isEmpty() && prefs.aiOn()
                ? "Open the Claude Voice app to add your API key" : "Tap the mic and talk");
    }

    @Override public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        if (state == State.LISTENING) cancelListening();
    }

    @Override public void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---- mic / speech ----

    private void onMicTap() {
        switch (state) {
            case IDLE: startDictation(); break;
            case LISTENING: stopDictation(); break;
            default: break; // busy
        }
    }

    private void startDictation() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus("Microphone not allowed. Open the Claude Voice app and tap “Allow microphone”.");
            Intent i = new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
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
        InputConnection ic = getCurrentInputConnection();
        CharSequence sel = ic == null ? null : ic.getSelectedText(0);
        selectionAtStart = sel == null ? "" : sel.toString();
        transcript.setLength(0);
        partial = "";
        state = State.LISTENING;
        mic.setAlpha(0.6f);
        setStatus(selectionAtStart.isEmpty() ? "Listening… tap to finish" : "Say how to change the selected text…");
        listen();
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
        state = State.STOPPING;
        setStatus("Finishing…");
        recognizer.stopListening();
        // Some recognizers never send a final result after stop; don't hang.
        main.postDelayed(() -> { if (state == State.STOPPING) finishDictation(); }, 2500);
    }

    private void cancelListening() {
        if (recognizer != null) recognizer.cancel();
        state = State.IDLE;
        mic.setAlpha(1f);
        setStatus("Tap the mic and talk");
    }

    @Override public void onPartialResults(Bundle b) {
        String p = best(b);
        if (p != null) {
            partial = p;
            setStatus(joined(partial));
        }
    }

    @Override public void onResults(Bundle b) {
        String r = best(b);
        if (r != null && !r.isEmpty()) {
            if (transcript.length() > 0) transcript.append(' ');
            transcript.append(r);
        }
        partial = "";
        if (state == State.LISTENING) listen();          // keep going through pauses
        else if (state == State.STOPPING) finishDictation();
    }

    @Override public void onError(int error) {
        boolean quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
        if (state == State.LISTENING && quiet) { listen(); return; }
        if (state == State.LISTENING || state == State.STOPPING) {
            if (transcript.length() > 0 || !partial.isEmpty()) { finishDictation(); return; }
            state = State.IDLE;
            mic.setAlpha(1f);
            setStatus(quiet ? "Didn't catch that. Tap the mic and try again." : "Speech error " + error + ". Try again.");
        }
    }

    private void finishDictation() {
        if (state == State.PROCESSING || state == State.IDLE) return;
        if (!partial.isEmpty()) { if (transcript.length() > 0) transcript.append(' '); transcript.append(partial); partial = ""; }
        if (recognizer != null) recognizer.cancel();
        mic.setAlpha(1f);
        final String raw = transcript.toString().trim();
        if (raw.isEmpty()) { state = State.IDLE; setStatus("Didn't catch that. Tap the mic and try again."); return; }

        final String selection = selectionAtStart;
        if (!prefs.aiOn()) { state = State.IDLE; insert(raw, selection.isEmpty()); setStatus("Typed (AI off)"); return; }

        state = State.PROCESSING;
        setStatus("Claude is cleaning it up…");
        final String app = getCurrentInputEditorInfo() == null ? "" : getCurrentInputEditorInfo().packageName;
        worker.execute(() -> {
            String result; String note;
            try {
                result = selection.isEmpty() ? claude.cleanUp(raw, app) : claude.edit(selection, raw, app);
                note = "Done";
            } catch (Exception e) {
                // Never lose what you said: fall back to the raw words.
                result = selection.isEmpty() ? raw : selection;
                note = e.getMessage();
                if (!selection.isEmpty()) note += " (selection left unchanged)";
                else note += " — typed raw text";
            }
            final String text = result, msg = note;
            main.post(() -> { state = State.IDLE; insert(text, selection.isEmpty()); setStatus(msg); });
        });
    }

    // ---- typing ----

    private void insert(String text, boolean addSpace) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (addSpace) {
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            if (before != null && before.length() > 0 && !Character.isWhitespace(before.charAt(0))) text = " " + text;
        }
        ic.commitText(text, 1);
    }

    private void commit(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }

    private void pressEnter() {
        EditorInfo ei = getCurrentInputEditorInfo();
        int action = ei == null ? EditorInfo.IME_ACTION_NONE : ei.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiLine = ei != null && (ei.inputType & EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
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

    @Override public void onReadyForSpeech(Bundle b) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float rms) {
        if (state == State.LISTENING && mic != null) mic.setScaleX(1f + Math.max(0, rms) / 40f);
        if (mic != null) mic.setScaleY(mic.getScaleX());
    }
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onEvent(int type, Bundle b) {}
}
