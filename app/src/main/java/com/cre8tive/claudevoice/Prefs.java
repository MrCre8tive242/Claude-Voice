package com.cre8tive.claudevoice;

import android.content.Context;
import android.content.SharedPreferences;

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

    int bubbleX(int def) { return sp.getInt("bubbleX", def); }
    int bubbleY(int def) { return sp.getInt("bubbleY", def); }
    void setBubblePosition(int x, int y) { sp.edit().putInt("bubbleX", x).putInt("bubbleY", y).apply(); }

    void setAiOn(boolean on) { sp.edit().putBoolean("aiOn", on).apply(); }

    void save(String key, String model, String style, String dictionary, boolean autoStart) {
        sp.edit().putString("apiKey", key.trim()).putString("model", model)
                .putString("style", style).putString("dictionary", dictionary)
                .putBoolean("autoStart", autoStart).apply();
    }

    void save(String key, String model, String style, String dictionary, boolean autoStart,
              boolean sendContext, String language) {
        save(key, model, style, dictionary, autoStart);
        sp.edit().putBoolean("sendContext", sendContext)
                .putString("language", language == null ? "" : language.trim()).apply();
    }
}
