package com.cre8tive.claudevoice;

import android.content.Context;
import android.widget.Toast;

/**
 * Picks the speech engine for each dictation (Whisper on the phone, or Google's recognizer) and falls back to
 * Google if Whisper can't run. Main thread only.
 */
final class SpeechRouter implements SpeechEngine, WhisperLoop.Unavailable {
    private static volatile boolean whisperBroken;
    private static boolean toldUser;

    static boolean whisperBroken() { return whisperBroken; }
    /** Call after a model is (re)downloaded so Whisper gets another chance. */
    static void resetBroken() { whisperBroken = false; toldUser = false; }

    private final Context ctx;
    private final SpeechLoop.Callback cb;
    private final SpeechLoop google;
    private WhisperLoop whisper;
    private SpeechEngine current;
    private boolean userStopped;

    SpeechRouter(Context ctx, SpeechLoop.Callback cb) {
        this.ctx = ctx;
        this.cb = cb;
        this.google = new SpeechLoop(ctx, cb);
    }

    @Override public boolean active() { return current != null && current.active(); }

    @Override public void prepare() {
        if (active()) return;
        if (WhisperSupport.ENGINE_WHISPER.equals(new Prefs(ctx).speechEngine())) {
            if (whisper == null) whisper = new WhisperLoop(ctx, cb, this);
            whisper.prepare();
        } else google.prepare();
    }

    @Override public String start() {
        userStopped = false;
        if (current != null && current.active()) current.cancel();
        current = null;
        if (WhisperSupport.ENGINE_WHISPER.equals(new Prefs(ctx).speechEngine())) {
            if (whisper == null) whisper = new WhisperLoop(ctx, cb, this);
            String err = whisper.start();
            if (err == null) { current = whisper; return null; }
            if (!whisper.wasUnavailable()) return err;   // e.g. mic busy: Google would fail the same way
            markBroken(err);
        }
        current = google;
        return google.start();
    }

    @Override public void stop() {
        userStopped = true;
        if (current != null) current.stop();
    }

    @Override public void cancel() {
        if (current != null) current.cancel();
    }

    @Override public void destroy() {
        google.destroy();
        if (whisper != null) whisper.destroy();
        current = null;
    }

    /** Whisper failed after starting (model wouldn't load): carry on with Google if the user is still talking. */
    @Override public void onWhisperUnavailable(String reason) {
        markBroken(reason);
        if (userStopped) {
            cb.onFailed("Whisper couldn't start, so Google speech will be used from now on. Please try again.");
            return;
        }
        current = google;
        String err = google.start();
        if (err != null) cb.onFailed(err);
    }

    private void markBroken(String reason) {
        whisperBroken = true;
        if (!toldUser) {
            toldUser = true;
            try {
                Toast.makeText(ctx, "Whisper isn't working (" + reason + ") Using Google speech instead.", Toast.LENGTH_LONG).show();
            } catch (RuntimeException ignored) {}
        }
    }
}
