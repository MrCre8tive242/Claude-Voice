package com.cre8tive.claudevoice;

/** The two downloadable Whisper models. */
final class WhisperModels {
    private WhisperModels() {}

    static final String BASE_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/";

    static final class Spec {
        final String id, label, file;
        final long approxBytes, minBytes;
        Spec(String id, String label, String file, long approxBytes, long minBytes) {
            this.id = id; this.label = label; this.file = file;
            this.approxBytes = approxBytes; this.minBytes = minBytes;
        }
        String url() { return BASE_URL + file; }
        String sizeText() { return "~" + Math.round(approxBytes / 1048576.0) + " MB"; }
    }

    static final Spec FAST = new Spec("fast", "Fast", "ggml-base-q5_1.bin", 59_700_000L, 50_000_000L);
    static final Spec ACCURATE = new Spec("accurate", "Accurate", "ggml-small-q5_1.bin", 190_000_000L, 160_000_000L);
    static final Spec[] ALL = {FAST, ACCURATE};
    static final String DEFAULT_ID = "accurate";

    static Spec byId(String id) { return FAST.id.equals(id) ? FAST : ACCURATE; }
}
