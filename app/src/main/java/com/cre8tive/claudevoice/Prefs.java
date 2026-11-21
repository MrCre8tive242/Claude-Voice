package com.cre8tive.claudevoice;

import android.content.Context;
import android.content.SharedPreferences;

/** Settings stored privately on the phone. */
final class Prefs {
    static final String HAIKU = "claude-haiku-5-5";
    static final String SONNET = "claude-sonnet-5-5";

    private final SharedPreferences sp;

    Prefs(Context c) { sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    String apiKey() { return sp.getString("apiKey", "").trim(); }
    String model() { return sp.getString("model", HAIKU); }
    String style() { return sp.getString("style", ""); }
    String dictionary() { return sp.getString("dictionary", ""); }
    boolean aiOn() { return sp.getBoolean("aiOn", true); }

    void setAiOn(boolean on) { sp.edit().putBoolean("aiOn", on).apply(); }

    void save(String key, String model, String style, String dictionary) {
        sp.edit().putString("apiKey", key.trim()).putString("model", model)
                .putString("style", style).putString("dictionary", dictionary).apply();
    }
}
