package com.cre8tive.claudevoice;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * Listens until told to stop, restarting the recognizer after pauses, and
 * hands back the whole transcript. Must be used on the main thread.
 */
final class SpeechLoop implements RecognitionListener, SpeechEngine {
    interface Callback {
        /** The microphone is open: from now on words are heard. */
        default void onReady() {}
        void onHeard(String soFar);
        void onLevel(float rms);
        /** Called once with everything that was said (may be empty). */
        void onDone(String transcript);
        void onFailed(String message);
    }

    private static final int MAX_SILENT_ROUNDS = 4;

    private final Context ctx;
    private final Callback cb;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;

    private boolean listening, stopping;
    private boolean readySent;
    private final Transcript transcript = new Transcript();
    private int silentRounds;
    /** True while the current round is a segmented session (API 33+). */
    private boolean segmentedRound;
    private int segmentsThisRound;
    /** Set once a segmented session fails; we then use the restart loop. */
    private boolean segmentedBroken;

    private final Runnable listenTask = () -> { if (listening) listen(); };
    private final Runnable stopTimeout = () -> { if (stopping) finish(); };

    SpeechLoop(Context ctx, Callback cb) { this.ctx = ctx; this.cb = cb; }

    @Override public boolean active() { return listening || stopping; }

    @Override public void prepare() {
        if (recognizer != null || !SpeechRecognizer.isRecognitionAvailable(ctx)) return;
        recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
        recognizer.setRecognitionListener(this);
    }

    /** @return an error message, or null if listening started. */
    @Override public String start() {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx))
            return "No speech recognizer on this phone. Install or update the Google app.";
        prepare();
        transcript.clear();
        readySent = false;
        silentRounds = 0;
        segmentedBroken = false;
        listening = true;
        stopping = false;
        listen();
        return null;
    }

    @Override public void stop() {
        if (!listening) return;
        listening = false;
        stopping = true;
        main.removeCallbacks(listenTask);
        if (recognizer != null) recognizer.stopListening();
        main.removeCallbacks(stopTimeout);
        main.postDelayed(stopTimeout, 2000);   // some recognizers never send a final result
    }

    @Override public void cancel() {
        listening = stopping = false;
        main.removeCallbacks(listenTask);
        main.removeCallbacks(stopTimeout);
        if (recognizer != null) recognizer.cancel();
    }

    @Override public void destroy() {
        cancel();
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L);
        Prefs prefs = new Prefs(ctx);
        String lang = prefs.language();
        if (!lang.isEmpty()) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        segmentedRound = false;
        segmentsThisRound = 0;
        if (Build.VERSION.SDK_INT >= 33) {
            i.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
            try {
                // Hint the recognizer with the user's dictionary and learned words (only some recognizers use this).
                ArrayList<String> words = prefs.biasingWords();
                if (!words.isEmpty()) i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, words);
            } catch (Throwable ignored) {}
            if (!segmentedBroken) {
                // One continuous session: no restarts, so no restart beeps.
                i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, true);
                segmentedRound = true;
            }
        }
        recognizer.startListening(i);
    }

    private void finish() {
        if (!listening && !stopping) return;
        listening = stopping = false;
        main.removeCallbacks(listenTask);
        main.removeCallbacks(stopTimeout);
        if (recognizer != null) recognizer.cancel();
        cb.onDone(transcript.text());
    }

    @Override public void onPartialResults(Bundle b) {
        String p = best(b);
        if (p == null || p.isEmpty() || !active()) return;
        transcript.partial(p);
        silentRounds = 0;
        cb.onHeard(transcript.text());
    }

    @Override public void onResults(Bundle b) {
        if (!active()) return;
        String r = best(b);
        // In a segmented session the words already arrived as segments.
        boolean dup = segmentedRound && segmentsThisRound > 0;
        transcript.result(dup ? null : r);
        if (!dup && r != null && !r.isEmpty()) { silentRounds = 0; cb.onHeard(transcript.text()); }
        if (listening) main.postDelayed(listenTask, segmentedRound ? 0 : 60);
        else finish();
    }

    /** API 33+: a chunk of a segmented session is final. */
    @Override public void onSegmentResults(Bundle b) {
        if (!active()) return;
        String r = best(b);
        segmentsThisRound++;
        transcript.result(r);
        if (r != null && !r.isEmpty()) { silentRounds = 0; cb.onHeard(transcript.text()); }
    }

    /** API 33+: the segmented session is over (we stopped it, or it ended on its own). */
    @Override public void onEndOfSegmentedSession() {
        if (!active()) return;
        transcript.commitPartial();
        if (stopping) { finish(); return; }
        if (segmentsThisRound == 0 && ++silentRounds >= MAX_SILENT_ROUNDS) { finish(); return; }
        main.postDelayed(listenTask, 60);
    }

    @Override public void onError(int error) {
        if (!active()) return;
        // Stopped by the user: never turn a late error into a failure.
        if (stopping) { finish(); return; }
        boolean quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
        boolean busy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY;
        if (segmentedRound && !quiet && !busy && transcript.isEmpty()) {
            // Segmented sessions aren't supported here: fall back to the restart loop.
            segmentedBroken = true;
            main.postDelayed(listenTask, 100);
            return;
        }
        if (listening && (quiet || busy) && ++silentRounds < MAX_SILENT_ROUNDS) {
            transcript.commitPartial();   // keep the words from this round before the next one starts
            main.postDelayed(listenTask, busy ? 300 : 60);
            return;
        }
        if (!transcript.isEmpty() || quiet) { finish(); return; }
        cancel();
        cb.onFailed(describe(error));
    }

    static String describe(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "Speech recognition needs internet right now. Check your connection.";
            case SpeechRecognizer.ERROR_AUDIO: return "Microphone problem. Is another app using it?";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Microphone not allowed. Open the Claude Voice app to allow it.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "Speech recognizer is busy. Try again in a moment.";
            case 12: case 13: return "Your speech language isn't downloaded. Check Google voice typing settings.";
            default: return "Speech error " + error + ". Try again.";
        }
    }

    private static String best(Bundle b) {
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() ? null : r.get(0);
    }

    @Override public void onRmsChanged(float rms) { if (listening) cb.onLevel(rms); }
    @Override public void onReadyForSpeech(Bundle b) {
        if (!listening || readySent) return;   // only the first round: later ones are restarts after a pause
        readySent = true;
        cb.onReady();
    }
    @Override public void onBeginningOfSpeech() {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onEvent(int type, Bundle b) {}
}
