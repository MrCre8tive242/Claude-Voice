package com.cre8tive.claudevoice;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Settings stored privately on the phone. */
final class Prefs implements ClaudeClient.Settings {
    static final String HAIKU = ClaudeClient.HAIKU;
    static final String SONNET = ClaudeClient.SONNET;

    private final SharedPreferences sp;
    private final SharedPreferences learnSp;

    Prefs(Context c) {
        appCtx = c.getApplicationContext();
        sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        learnSp = c.getSharedPreferences("learning", Context.MODE_PRIVATE);
    }

    // ---- learning (everything stays on the phone) ----

    /** Learn from fixes and recent messages (default on). */
    @Override public boolean learning() { return sp.getBoolean("learning", true); }
    void setLearning(boolean on) { sp.edit().putBoolean("learning", on).apply(); }

    /** The learned fixes and writing examples, in a private file. */
    LearningStore learningStore() {
        return new LearningStore(new LearningStore.Storage() {
            @Override public String load() { return learnSp.getString("data", ""); }
            @Override public void save(String json) { learnSp.edit().putString("data", json).apply(); }
        }, this::learning, System::currentTimeMillis);
    }

    @Override public List<String> learnedWords() {
        return learning() ? learningStore().learnedWords(LearningStore.PROMPT_WORDS) : Collections.<String>emptyList();
    }

    @Override public List<String[]> knownCorrections() {
        List<String[]> out = new ArrayList<>();
        if (!learning()) return out;
        for (LearningStore.Correction c : learningStore().learnedCorrections(LearningStore.PROMPT_CORRECTIONS))
            out.add(new String[]{c.heard, c.meant});
        return out;
    }

    @Override public List<String> writingExamples(String appPackage) {
        List<String> out = new ArrayList<>();
        if (!learning()) return out;
        for (LearningStore.Example e : learningStore().examplesFor(appPackage, LearningStore.PROMPT_EXAMPLES)) out.add(e.text);
        return out;
    }

    /** Words to hint the speech recognizer with (API 33+). Empty when learning is off. */
    ArrayList<String> biasingWords() {
        return new ArrayList<>(learningStore().biasingWords(dictionary(), LearningStore.BIAS_WORDS));
    }

    @Override public String apiKey() { return sp.getString("apiKey", "").trim(); }
    @Override public String model() { return sp.getString("model", HAIKU); }
    @Override public String style() { return sp.getString("style", ""); }
    @Override public String dictionary() { return sp.getString("dictionary", ""); }
    boolean aiOn() { return sp.getBoolean("aiOn", true); }
    boolean autoStart() { return sp.getBoolean("autoStart", false); }

    /** Whether to send the app name and text before the cursor to Claude (default on). */
    public boolean sendContext() { return sp.getBoolean("sendContext", true); }
    /** BCP-47 tag such as "en-US"; empty means the phone default. */
    public String language() { return sp.getString("language", "").trim(); }
    void setSendContext(boolean on) { sp.edit().putBoolean("sendContext", on).apply(); }
    void setLanguage(String tag) { sp.edit().putString("language", tag == null ? "" : tag.trim()).apply(); }

    // ---- speech engine ----

    /** What the user picked: "whisper", "google", or "" for automatic. */
    String speechEnginePref() { return sp.getString("speechEngine", ""); }
    void setSpeechEngine(String engine) { sp.edit().putString("speechEngine", engine == null ? "" : engine).apply(); }
    String whisperModelId() { return sp.getString("whisperModel", WhisperModels.DEFAULT_ID); }
    void setWhisperModelId(String id) { sp.edit().putString("whisperModel", id).apply(); }

    private final Context appCtx;

    WhisperModelStore modelStore() { return new WhisperModelStore(new File(appCtx.getFilesDir(), "whisper")); }

    /** The model file Whisper would use now, or null if none is downloaded. */
    File whisperModelFile() {
        WhisperModelStore st = modelStore();
        WhisperModels.Spec s = st.resolve(whisperModelId());
        return s == null ? null : st.file(s);
    }

    /** "whisper" or "google": the engine for the next dictation. */
    String speechEngine() {
        return WhisperSupport.chooseEngine(speechEnginePref(), whisperModelFile() != null, SpeechRouter.whisperBroken());
    }

    // The bubble's place is kept separately for portrait and landscape.
    int bubbleX(boolean landscape, int def) { return sp.getInt(landscape ? "bubbleXLand" : "bubbleX", def); }
    int bubbleY(boolean landscape, int def) { return sp.getInt(landscape ? "bubbleYLand" : "bubbleY", def); }
    void setBubblePosition(boolean landscape, int x, int y) {
        sp.edit().putInt(landscape ? "bubbleXLand" : "bubbleX", x).putInt(landscape ? "bubbleYLand" : "bubbleY", y).apply();
    }

    // ---- recent dictations (stay on the phone) ----

    boolean historyOn() { return sp.getBoolean("history", true); }
    void setHistoryOn(boolean on) { sp.edit().putBoolean("history", on).apply(); }

    HistoryStore history() {
        final SharedPreferences h = appCtx.getSharedPreferences("history", Context.MODE_PRIVATE);
        return new HistoryStore(new LearningStore.Storage() {
            @Override public String load() { return h.getString("data", ""); }
            @Override public void save(String json) { h.edit().putString("data", json).apply(); }
        }, this::historyOn, System::currentTimeMillis);
    }

    void setAiOn(boolean on) { sp.edit().putBoolean("aiOn", on).apply(); }

    /** Saves the key as it is typed or pasted. A changed key gets a clean slate. */
    void setApiKey(String key) {
        String k = key.trim();
        if (k.equals(apiKey())) return;
        sp.edit().putString("apiKey", k).remove("claudeProblem").apply();
    }
    void setModel(String model) { sp.edit().putString("model", model).apply(); }
    void setStyle(String s) { sp.edit().putString("style", s).apply(); }
    void setDictionary(String s) { sp.edit().putString("dictionary", s).apply(); }
    void setAutoStart(boolean on) { sp.edit().putBoolean("autoStart", on).apply(); }

    // ---- the home screen ----

    /** The setup guide opens by itself once. After that the status card says what is missing. */
    boolean setupSeen() { return sp.getBoolean("setupSeen", false); }
    void setSetupSeen() { sp.edit().putBoolean("setupSeen", true).apply(); }

    /** See {@link Readiness#accountProblem}. */
    String claudeProblem() { return sp.getString("claudeProblem", ""); }

    /** Remembers a refused key or an empty account until a request works again. {@code error} is null after a success. */
    void noteClaudeResult(String error) {
        String now = Readiness.accountProblem(error), was = claudeProblem();
        if (error != null && now.isEmpty()) return;   // offline or busy says nothing about the key
        if (!now.equals(was)) sp.edit().putString("claudeProblem", now).apply();
    }
}
