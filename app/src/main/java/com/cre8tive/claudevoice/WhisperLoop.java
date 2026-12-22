package com.cre8tive.claudevoice;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * On-device Whisper dictation with the same shape as SpeechLoop. Audio is recorded with AudioRecord; once
 * 8+ seconds are waiting, everything up to a quiet moment is transcribed on a single worker thread while
 * recording continues. stop() transcribes only the tail. Public methods are for the main thread.
 */
final class WhisperLoop implements SpeechEngine {
    /** Told (on the main thread) when Whisper cannot be used at all, so the caller can switch engines. */
    interface Unavailable { void onWhisperUnavailable(String reason); }

    private static final long KEEP_LOADED_MS = 120_000;

    private final Context ctx;
    private final SpeechLoop.Callback cb;
    private final Unavailable unavailable;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "whisper-worker");
        t.setPriority(Thread.NORM_PRIORITY + 1);
        return t;
    });

    // ---- main-thread state ----
    private volatile boolean live;          // recording or waiting for the final transcript
    private volatile int session;           // bumped on start/cancel so late results are dropped
    private boolean unavailableFlag;
    private AudioRecord record;
    private Thread recordThread;
    private volatile boolean recording;

    // ---- shared state (guarded by lock) ----
    private final Object lock = new Object();
    private short[] pcm = new short[WhisperSupport.SAMPLE_RATE * 30];
    private int len;
    private int cut;                        // samples before this are already submitted
    private final StringBuilder transcript = new StringBuilder();
    private ArrayList<String> words = new ArrayList<>();
    private String language = "auto";
    private String modelPath = "";
    private String loadError;

    // ---- worker-thread state ----
    private long handle;                    // whisper context; only touched on the worker
    private volatile long lastUse;

    WhisperLoop(Context ctx, SpeechLoop.Callback cb, Unavailable unavailable) {
        this.ctx = ctx.getApplicationContext();
        this.cb = cb;
        this.unavailable = unavailable;
    }

    /** True if the last start() failed because Whisper itself cannot run here (not a mic problem). */
    boolean wasUnavailable() { return unavailableFlag; }

    @Override public boolean active() { return live; }

    /** Loads the model as soon as the user touches the mic, so it is ready when they talk. */
    @Override public void prepare() {
        if (live || !WhisperNative.available()) return;
        File model = new Prefs(ctx).whisperModelFile();
        if (model == null) return;
        synchronized (lock) { modelPath = model.getAbsolutePath(); }
        final int mySession = session;
        worker.execute(() -> { lastUse = System.currentTimeMillis(); ensureLoaded(mySession); });
        scheduleUnload();
    }

    @Override public String start() {
        unavailableFlag = false;
        if (live) cancel();
        if (!WhisperNative.available()) { unavailableFlag = true; return "Whisper isn't available in this build."; }
        Prefs prefs = new Prefs(ctx);
        File model = prefs.whisperModelFile();
        if (model == null) { unavailableFlag = true; return "The Whisper model isn't downloaded. Open the Claude Voice app to get it."; }

        int minBuf = AudioRecord.getMinBufferSize(WhisperSupport.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return "Microphone problem. Is another app using it?";
        AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, WhisperSupport.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf * 2, WhisperSupport.SAMPLE_RATE));
        } catch (SecurityException e) {
            return "Microphone not allowed. Open the Claude Voice app to allow it.";
        } catch (RuntimeException e) {
            return "Microphone problem. Is another app using it?";
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            return "Microphone problem. Is another app using it?";
        }
        try {
            rec.startRecording();
        } catch (RuntimeException e) {
            rec.release();
            return "Microphone problem. Is another app using it?";
        }
        if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            rec.release();
            return "Microphone problem. Is another app using it?";
        }

        final int mySession = ++session;
        synchronized (lock) {
            len = 0; cut = 0;
            transcript.setLength(0);
            loadError = null;
            words = prefs.biasingWords();
            language = WhisperSupport.languageCode(prefs.language());
            modelPath = model.getAbsolutePath();
        }
        record = rec;
        recording = true;
        live = true;
        main.removeCallbacksAndMessages(null);
        // Load the model while the user is already talking.
        worker.execute(() -> {
            if (mySession != session) return;
            ensureLoaded(mySession);
        });
        recordThread = new Thread(() -> recordLoop(rec, mySession), "whisper-record");
        recordThread.start();
        return null;
    }

    @Override public void stop() {
        if (!live) return;
        recording = false;   // the record thread submits the tail and then the final result follows
    }

    @Override public void cancel() {
        session++;
        recording = false;
        live = false;
        main.removeCallbacksAndMessages(null);
        scheduleUnload();   // a discarded dictation must not keep the model in memory
    }

    @Override public void destroy() {
        cancel();
        worker.execute(() -> { WhisperNative.free(handle); handle = 0; });
        worker.shutdown();
    }

    // ---- recording ----

    private void recordLoop(AudioRecord rec, int mySession) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        short[] buf = new short[WhisperSupport.SAMPLE_RATE / 20];   // 50 ms
        long lastCheck = 0;
        boolean micError = false, ready = false;
        while (recording && mySession == session) {
            int n = rec.read(buf, 0, buf.length);
            if (n < 0) { micError = true; break; }
            if (n == 0) continue;
            if (!ready) {   // sound is really coming in now
                ready = true;
                main.post(() -> { if (mySession == session && live) cb.onReady(); });
            }
            int total;
            synchronized (lock) {
                if (len + n > pcm.length) pcm = Arrays.copyOf(pcm, Math.min(Math.max(pcm.length * 2, len + n), WhisperSupport.MAX_SAMPLES + buf.length));
                System.arraycopy(buf, 0, pcm, len, n);
                len += n;
                total = len;
            }
            final float level = WhisperSupport.levelFor(WhisperSupport.rms(buf, 0, n));
            main.post(() -> { if (mySession == session && live) cb.onLevel(level); });

            long now = System.nanoTime();
            if (now - lastCheck > 250_000_000L) {
                lastCheck = now;
                maybeSubmitChunk(mySession);
            }
            if (total >= WhisperSupport.MAX_SAMPLES) break;   // 5 minute cap: finish as if stopped
        }
        try { rec.stop(); } catch (RuntimeException ignored) {}
        rec.release();
        recording = false;
        if (mySession != session) return;
        if (micError) {
            main.post(() -> {
                if (mySession != session || !live) return;
                session++;
                live = false;
                cb.onFailed("Microphone problem. Is another app using it?");
            });
            return;
        }
        submitFinal(mySession);
    }

    private void maybeSubmitChunk(int mySession) {
        int from, to;
        synchronized (lock) {
            int split = WhisperSupport.findSplit(pcm, cut, len);
            if (split < 0) return;
            from = cut; to = split; cut = split;
        }
        final int f = from, t = to;
        worker.execute(() -> transcribeRange(mySession, f, t, false));
    }

    private void submitFinal(int mySession) {
        int from, to;
        synchronized (lock) { from = cut; to = len; cut = len; }
        final int f = from, t = to;
        worker.execute(() -> transcribeRange(mySession, f, t, true));
    }

    // ---- worker ----

    private boolean ensureLoaded(int mySession) {
        if (handle != 0) return true;
        String path;
        synchronized (lock) { path = modelPath; }
        handle = WhisperNative.init(path);
        if (handle == 0) {
            synchronized (lock) { loadError = "The Whisper model couldn't be loaded."; }
            main.post(() -> {
                if (mySession != session || !live) return;
                // Whisper can't run: stop recording and let the caller switch engines.
                session++;
                recording = false;
                live = false;
                unavailableFlag = true;
                if (unavailable != null) unavailable.onWhisperUnavailable("The Whisper model couldn't be loaded.");
                else cb.onFailed("The Whisper model couldn't be loaded.");
            });
            return false;
        }
        return true;
    }

    private void transcribeRange(int mySession, int from, int to, boolean last) {
        if (mySession != session) return;
        String text = "";
        boolean failed = false;
        float[] audio = null;
        String lang, prompt;
        synchronized (lock) {
            if (!WhisperSupport.isSilent(pcm, from, to)) audio = WhisperSupport.toFloats(pcm, from, to);
            lang = language;
            prompt = WhisperSupport.buildPrompt(words, transcript.toString());
        }
        if (audio != null) {
            if (!ensureLoaded(mySession)) return;
            int threads = Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors()));
            String out = WhisperNative.transcribe(handle, audio, lang, prompt, threads);
            if (out == null) failed = true; else text = WhisperSupport.cleanText(out);
        }
        lastUse = System.currentTimeMillis();
        if (mySession != session) return;
        final String piece = text;
        final boolean err = failed;
        final String soFar;
        synchronized (lock) {
            if (!piece.isEmpty()) {
                String joined = WhisperSupport.join(transcript.toString(), piece);
                transcript.setLength(0);
                transcript.append(joined);
            }
            soFar = transcript.toString();
        }
        main.post(() -> {
            if (mySession != session || !live) return;
            if (!piece.isEmpty()) cb.onHeard(soFar);
            if (last) {
                live = false;
                session++;
                if (err && soFar.isEmpty()) cb.onFailed("Whisper had a problem with that recording. Try again.");
                else cb.onDone(soFar.trim());
                scheduleUnload();
            }
        });
    }

    /** Frees the model's memory a couple of minutes after the last dictation. */
    private void scheduleUnload() {
        main.postDelayed(() -> {
            if (live) return;
            try {
                worker.execute(() -> {
                    if (handle == 0) return;
                    if (System.currentTimeMillis() - lastUse >= KEEP_LOADED_MS - 1000) {
                        WhisperNative.free(handle);
                        handle = 0;
                    } else main.post(this::scheduleUnload);   // used since: check again later
                });
            } catch (RuntimeException ignored) {}   // already shut down
        }, KEEP_LOADED_MS);
    }
}
