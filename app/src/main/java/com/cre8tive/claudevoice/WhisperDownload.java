package com.cre8tive.claudevoice;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One model download at a time, kept in static state so Settings can close and reopen while it runs.
 * A network failure keeps the partial file so the next tap resumes.
 */
final class WhisperDownload {
    private WhisperDownload() {}

    private static volatile boolean running;
    private static volatile long done, total;
    private static volatile String error = "";
    private static volatile String finishedId = "";
    private static volatile String runningId = "";
    private static volatile boolean verified;
    private static final AtomicBoolean cancel = new AtomicBoolean();

    static boolean running() { return running; }
    static long done() { return done; }
    static long total() { return total; }
    static String runningId() { return runningId; }
    /** Error from the last attempt, or "" (cleared when you read it with takeError). */
    static String takeError() { String e = error; error = ""; return e; }
    /** The model id that just finished and loaded fine, or "". Cleared when read. */
    static String takeFinished() { String f = finishedId; finishedId = ""; return f; }

    static void cancel() { cancel.set(true); }

    static synchronized void start(Prefs prefs, WhisperModels.Spec spec) {
        if (running) return;
        running = true;
        runningId = spec.id;
        done = 0; total = 0; error = ""; finishedId = "";
        cancel.set(false);
        final WhisperModelStore store = prefs.modelStore();
        new Thread(() -> {
            try {
                store.download(spec, spec.url(), (d, t) -> { done = d; total = t; }, cancel);
                // The file has to actually load, or it is useless: check, and delete it if not.
                if (WhisperNative.available() && !WhisperNative.canLoad(store.file(spec).getAbsolutePath())) {
                    store.delete(spec);
                    throw new IOException("The model downloaded but would not load, so it was deleted.");
                }
                SpeechRouter.resetBroken();
                finishedId = spec.id;
            } catch (WhisperModelStore.Cancelled c) {
                error = "Download paused. Tap Download to continue.";
            } catch (IOException e) {
                String m = e.getMessage();
                error = (m == null || m.isEmpty() ? "Download failed" : m) + ". Tap Download to retry.";
            } finally {
                running = false;
            }
        }, "whisper-download").start();
    }
}
