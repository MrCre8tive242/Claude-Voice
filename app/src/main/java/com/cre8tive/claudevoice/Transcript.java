package com.cre8tive.claudevoice;

/** Builds the transcript from a recognizer's live guesses and final results, without ever dropping words already heard. */
final class Transcript {
    private final StringBuilder done = new StringBuilder();
    private String partial = "";

    void clear() { done.setLength(0); partial = ""; }

    boolean isEmpty() { return done.length() == 0 && partial.isEmpty(); }

    /** The recognizer's current guess for the words being spoken now. */
    void partial(String s) { partial = s == null ? "" : s; }

    /** A final result. Some recognizers end with an empty one: then the last guess is kept instead. */
    void result(String s) {
        if (s == null || s.trim().isEmpty()) { commitPartial(); return; }
        partial = "";
        append(s);
    }

    /** Keeps the current guess as final, so a restart can't overwrite it. */
    void commitPartial() {
        if (!partial.isEmpty()) append(partial);
        partial = "";
    }

    private void append(String s) {
        if (done.length() > 0) done.append(' ');
        done.append(s);
    }

    /** Everything heard so far, including the current guess. */
    String text() {
        if (partial.isEmpty()) return done.toString().trim();
        return (done.length() == 0 ? partial : done + " " + partial).trim();
    }
}
