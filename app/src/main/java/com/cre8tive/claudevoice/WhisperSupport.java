package com.cre8tive.claudevoice;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Pure-Java helpers for the Whisper engine (no Android classes, so they are unit-tested). */
final class WhisperSupport {
    private WhisperSupport() {}

    static final int SAMPLE_RATE = 16000;
    /** Start transcribing a chunk once this much audio is waiting. */
    static final int MIN_CHUNK = 8 * SAMPLE_RATE;
    /** Cut a chunk anyway at this length, even without a clear pause. */
    static final int FORCE_CHUNK = 14 * SAMPLE_RATE;
    static final int SEARCH_WINDOW = 3 * SAMPLE_RATE;
    static final int QUIET_WINDOW = SAMPLE_RATE / 5;      // 200 ms
    static final int QUIET_STEP = SAMPLE_RATE / 20;       // 50 ms
    /** Whisper wants at least one second of audio. */
    static final int MIN_SAMPLES = (int) (1.2 * SAMPLE_RATE);
    static final int MAX_SAMPLES = 5 * 60 * SAMPLE_RATE;
    /** Below this RMS (0..1) a chunk is treated as silence and not sent to Whisper. */
    static final double SILENCE_RMS = 0.0015;

    static final String ENGINE_WHISPER = "whisper";
    static final String ENGINE_GOOGLE = "google";

    /** BCP-47 tag from the settings ("en-US") to Whisper's code ("en"); empty means auto-detect. */
    static String languageCode(String tag) {
        if (tag == null) return "auto";
        String t = tag.trim().replace('_', '-');
        if (t.isEmpty()) return "auto";
        int dash = t.indexOf('-');
        String base = (dash < 0 ? t : t.substring(0, dash)).toLowerCase(Locale.ROOT);
        if (base.length() < 2 || base.equals("und")) return "auto";
        switch (base) {
            case "iw": return "he";
            case "in": return "id";
            case "ji": return "yi";
            case "jw": return "jw";
            case "nb": case "nn": return "no";
            default: return base.length() == 2 || base.length() == 3 ? base : "auto";
        }
    }

    /**
     * The speech engine to use. {@code pref} is what the user picked ("" = automatic). Whisper is only
     * possible when a model is on the phone and has not failed to load.
     */
    static String chooseEngine(String pref, boolean modelPresent, boolean whisperBroken) {
        boolean canWhisper = modelPresent && !whisperBroken;
        if (ENGINE_GOOGLE.equals(pref)) return ENGINE_GOOGLE;
        return canWhisper ? ENGINE_WHISPER : ENGINE_GOOGLE;
    }

    static final int PROMPT_WORDS_CHARS = 300;
    static final int PROMPT_PREV_CHARS = 200;

    /**
     * Whisper's initial prompt: the user's names and learned words first, then the end of what was already
     * transcribed in this dictation (closest to the new audio, so it counts most).
     */
    static String buildPrompt(List<String> words, String previousText) {
        StringBuilder sb = new StringBuilder();
        if (words != null && !words.isEmpty()) {
            StringBuilder w = new StringBuilder();
            for (String word : words) {
                if (word == null) continue;
                String x = word.trim();
                if (x.isEmpty()) continue;
                if (w.length() + x.length() + 2 > PROMPT_WORDS_CHARS) break;
                if (w.length() > 0) w.append(", ");
                w.append(x);
            }
            if (w.length() > 0) sb.append("Names and terms: ").append(w).append(".");
        }
        String prev = tailOnWordBoundary(previousText, PROMPT_PREV_CHARS);
        if (!prev.isEmpty()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(prev);
        }
        return sb.toString();
    }

    /** The last {@code max} characters of s, starting at a word boundary when one is nearby. */
    static String tailOnWordBoundary(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() <= max) return t;
        String tail = t.substring(t.length() - max);
        int sp = tail.indexOf(' ');
        if (sp > 0 && sp < 40 && t.charAt(t.length() - max - 1) != ' ') tail = tail.substring(sp + 1);
        return tail.trim();
    }

    private static final Pattern NON_SPEECH = Pattern.compile(
            "(?i)\\[\\s*(blank[_ ]audio|silence|music|noise|applause|laughter|inaudible|no speech)\\s*\\]"
                    + "|\\(\\s*(silence|music|noise|applause|laughter|inaudible)\\s*\\)|[\\u266a\\u266b]");

    /** Removes Whisper's non-speech markers such as [BLANK_AUDIO] and tidies spaces. */
    static String cleanText(String raw) {
        if (raw == null) return "";
        return NON_SPEECH.matcher(raw).replaceAll(" ").replaceAll("\\s+", " ").trim();
    }

    /** Joins two pieces of transcript with a single space. */
    static String join(String a, String b) {
        String x = a == null ? "" : a.trim(), y = b == null ? "" : b.trim();
        if (x.isEmpty()) return y;
        if (y.isEmpty()) return x;
        return x + " " + y;
    }

    static double rms(short[] pcm, int from, int to) {
        if (to <= from) return 0;
        double sum = 0;
        for (int i = from; i < to; i++) { double v = pcm[i] / 32768.0; sum += v * v; }
        return Math.sqrt(sum / (to - from));
    }

    static boolean isSilent(short[] pcm, int from, int to) { return rms(pcm, from, to) < SILENCE_RMS; }

    /**
     * Picks where to cut the audio waiting at [start, end), or -1 to keep recording. Needs at least 8 s;
     * then looks at the last 3 s for the quietest 200 ms and cuts in the middle of it. Without a real pause
     * (the quietest spot is nearly as loud as the rest) it waits, until 14 s forces a cut.
     */
    static int findSplit(short[] pcm, int start, int end) {
        int avail = end - start;
        if (avail < MIN_CHUNK) return -1;
        int from = Math.max(start, end - SEARCH_WINDOW);
        double best = Double.MAX_VALUE;
        int bestPos = -1;
        for (int p = from; p + QUIET_WINDOW <= end; p += QUIET_STEP) {
            double r = rms(pcm, p, p + QUIET_WINDOW);
            if (r <= best) { best = r; bestPos = p; }
        }
        if (bestPos < 0) return -1;
        if (avail < FORCE_CHUNK) {
            double overall = rms(pcm, start, end);
            if (best > 0.5 * overall) return -1;   // no clear pause yet
        }
        return bestPos + QUIET_WINDOW / 2;
    }

    /** Samples to float [-1,1], padded with silence to Whisper's minimum length. */
    static float[] toFloats(short[] pcm, int from, int to) {
        int n = Math.max(0, to - from);
        float[] out = new float[Math.max(n, MIN_SAMPLES)];
        for (int i = 0; i < n; i++) out[i] = pcm[from + i] / 32768f;
        return out;
    }

    /** Maps a linear RMS (0..1) onto the -2..10 scale the status view expects. */
    static float levelFor(double rms) {
        double n = Math.min(1.0, Math.sqrt(rms * 8));
        return (float) (-2 + 12 * n);
    }
}
