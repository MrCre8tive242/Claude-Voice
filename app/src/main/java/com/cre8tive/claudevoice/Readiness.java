package com.cre8tive.claudevoice;

/** The status card on the home screen: the first thing that is broken, in plain words, and the one button that fixes it. */
final class Readiness {
    enum Fix { NONE, MIC, BUBBLE, SPEECH, KEY }

    final Fix fix;
    final String title, detail, button;

    private Readiness(Fix fix, String title, String detail, String button) {
        this.fix = fix; this.title = title; this.detail = detail; this.button = button;
    }

    /** Problems with the Claude account that the user has to fix, remembered from the last request. */
    static final String KEY_REJECTED = "key", NO_CREDIT = "credit";

    /** @return KEY_REJECTED, NO_CREDIT, or "" for anything that may pass on its own (offline, busy, slow) */
    static String accountProblem(String error) {
        if (error == null) return "";
        if (error.startsWith("Claude error 401")) return KEY_REJECTED;
        return error.toLowerCase(java.util.Locale.ROOT).contains("credit balance") ? NO_CREDIT : "";
    }

    static Readiness of(boolean mic, boolean bubble, boolean speech, boolean aiOn, boolean hasKey, String problem) {
        if (!mic) return new Readiness(Fix.MIC, "Microphone is off", "Claude Voice can't hear you until you allow it.", "Allow microphone");
        if (!bubble) return new Readiness(Fix.BUBBLE, "Bubble is off", "Turn it on to get the mic in every text box.", "Turn on the bubble");
        if (!speech) return new Readiness(Fix.SPEECH, "No speech engine", "This phone has no speech service. Download Whisper to use instead.", "Get Whisper");
        if (!aiOn) return new Readiness(Fix.NONE, "Ready to dictate", "Claude cleanup is off, so your words are typed exactly as spoken.", null);
        if (!hasKey) return new Readiness(Fix.KEY, "No API key", "Your words are typed as spoken until you add one.", "Add API key");
        if (KEY_REJECTED.equals(problem)) return new Readiness(Fix.KEY, "API key not accepted", "Claude refused your key last time. Check it or paste a new one.", "Check API key");
        if (NO_CREDIT.equals(problem)) return new Readiness(Fix.KEY, "Out of Claude credit", "Add credit in your Anthropic account, then test your key.", "Test API key");
        return new Readiness(Fix.NONE, "Ready to dictate", "Microphone, bubble and API key are all set.", null);
    }
}
