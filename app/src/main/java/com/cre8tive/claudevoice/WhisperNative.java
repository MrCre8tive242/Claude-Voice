package com.cre8tive.claudevoice;

import java.nio.charset.StandardCharsets;

/** JNI bridge to whisper.cpp (see app/src/main/cpp). Not thread-safe per handle: use one thread. */
final class WhisperNative {
    private WhisperNative() {}

    private static final boolean LOADED;
    static {
        boolean ok = false;
        try { System.loadLibrary("cvwhisper"); ok = true; } catch (Throwable ignored) {}
        LOADED = ok;
    }

    static boolean available() { return LOADED; }

    private static native long nativeInit(String modelPath);
    private static native byte[] nativeTranscribe(long handle, float[] pcm, int n, byte[] lang, byte[] prompt, int threads);
    private static native void nativeFree(long handle);

    /** @return a handle (non-zero), or 0 if the library or the model could not be loaded. */
    static long init(String modelPath) {
        if (!LOADED) return 0;
        try { return nativeInit(modelPath); } catch (Throwable t) { return 0; }
    }

    /** @return the text, or null if Whisper failed. */
    static String transcribe(long handle, float[] pcm16k, String language, String initialPrompt, int threads) {
        if (!LOADED || handle == 0) return null;
        byte[] lang = (language == null ? "auto" : language).getBytes(StandardCharsets.UTF_8);
        byte[] prompt = (initialPrompt == null ? "" : initialPrompt).getBytes(StandardCharsets.UTF_8);
        try {
            byte[] out = nativeTranscribe(handle, pcm16k, pcm16k.length, lang, prompt, threads);
            return out == null ? null : new String(out, StandardCharsets.UTF_8);
        } catch (Throwable t) { return null; }
    }

    static void free(long handle) {
        if (LOADED && handle != 0) { try { nativeFree(handle); } catch (Throwable ignored) {} }
    }

    /** Loads the model and frees it again: proves the file is usable. */
    static boolean canLoad(String modelPath) {
        long h = init(modelPath);
        if (h == 0) return false;
        free(h);
        return true;
    }
}
