package com.cre8tive.claudevoice;

/** What BubbleService and VoiceImeService need from a speech-to-text engine. Main thread only. */
interface SpeechEngine {
    boolean active();
    /** Get ready (create the recognizer, load the model) because the user is about to talk. Optional. */
    default void prepare() {}
    /** @return an error message, or null if listening started. */
    String start();
    /** Stop listening and deliver the transcript through the callback's onDone. */
    void stop();
    /** Stop and drop everything; no callback follows. */
    void cancel();
    void destroy();
}
