package com.cre8tive.claudevoice;

import android.content.Context;
import android.content.SharedPreferences;

/** Settings stored privately on the phone. */
final class Prefs implements ClaudeClient.Settings {
    static final String HAIKU = ClaudeClient.HAIKU;
    static final String SONNET = ClaudeClient.SONNET;

    private final SharedPreferences sp;

    Prefs(Context c) { sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE); }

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
