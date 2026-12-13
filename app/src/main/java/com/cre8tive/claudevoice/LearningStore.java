package com.cre8tive.claudevoice;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * What the app has learned about the user: word fixes ("heard -> meant") and recent writing
 * examples. Everything lives in one small JSON string behind {@link Storage}, which on the
 * phone is a private SharedPreferences file. Plain Java so it can be unit tested with a
 * string in memory. Nothing is learned or returned for sending while learning is off.
 */
final class LearningStore {
    /** Where the JSON lives. */
    interface Storage {
        String load();
        void save(String json);
    }

    static final int LEARNED_AT = 2;
    static final int MAX_PAIRS = 200;
    static final int MAX_EXAMPLES = 30;
    static final int MAX_PER_APP = 10;
    static final int EXAMPLE_CHARS = 400;
    static final int PROMPT_EXAMPLES = 5;
    static final int PROMPT_WORDS = 50;
    static final int PROMPT_CORRECTIONS = 40;
    static final int BIAS_WORDS = 100;

    static final class Correction {
        final String heard, meant;
        int count;
        long last;
        Correction(String heard, String meant, int count, long last) {
            this.heard = heard; this.meant = meant; this.count = count; this.last = last;
        }
        boolean learned() { return count >= LEARNED_AT; }
    }

    static final class Example {
        final long id;
        final String app, text;
        final long time;
        Example(long id, String app, String text, long time) { this.id = id; this.app = app; this.text = text; this.time = time; }
    }

    private static final Object LOCK = new Object();

    private final Storage storage;
    private final BooleanSupplier enabled;
    private final LongSupplier clock;

    LearningStore(Storage storage, BooleanSupplier enabled, LongSupplier clock) {
        this.storage = storage; this.enabled = enabled; this.clock = clock;
    }

    boolean enabled() { return enabled.getAsBoolean(); }

    // ---- storage ----

    private static final class Data {
        final List<Correction> pairs = new ArrayList<>();
        final List<Example> examples = new ArrayList<>();
    }

    private Data load() {
        Data d = new Data();
        try {
            String s = storage.load();
            if (s == null || s.isEmpty()) return d;
            JSONObject o = new JSONObject(s);
            JSONArray p = o.optJSONArray("pairs");
            for (int i = 0; p != null && i < p.length(); i++) {
                JSONObject c = p.getJSONObject(i);
                d.pairs.add(new Correction(c.getString("h"), c.getString("m"), c.optInt("n", 1), c.optLong("t")));
            }
            JSONArray e = o.optJSONArray("examples");
            for (int i = 0; e != null && i < e.length(); i++) {
                JSONObject x = e.getJSONObject(i);
                d.examples.add(new Example(x.getLong("id"), x.optString("app"), x.getString("text"), x.optLong("t")));
            }
        } catch (Exception ignored) {
            return new Data();   // damaged data: start fresh rather than crash
        }
        return d;
    }

    private void save(Data d) {
        try {
            JSONArray p = new JSONArray();
            for (Correction c : d.pairs)
                p.put(new JSONObject().put("h", c.heard).put("m", c.meant).put("n", c.count).put("t", c.last));
            JSONArray e = new JSONArray();
            for (Example x : d.examples)
                e.put(new JSONObject().put("id", x.id).put("app", x.app).put("text", x.text).put("t", x.time));
            storage.save(new JSONObject().put("pairs", p).put("examples", e).toString());
        } catch (Exception ignored) {}
    }

    // ---- learning (no-ops while learning is off) ----

    /** Counts one more sighting of this fix. */
    void addCorrection(String heard, String meant) {
        if (!enabled()) return;
        synchronized (LOCK) { Data d = load(); addCorrection(d, heard, meant); save(d); }
    }

    private void addCorrection(Data d, String heard, String meant) {
        if (heard == null || meant == null) return;
        String h = heard.trim().toLowerCase(Locale.ROOT), m = meant.trim();
        if (h.isEmpty() || m.isEmpty() || h.equals(m)) return;
        Correction hit = null;
        for (Correction c : d.pairs) if (c.heard.equals(h) && c.meant.equals(m)) hit = c;
        long now = clock.getAsLong();
        if (hit != null) { hit.count++; hit.last = now; }
        else { hit = new Correction(h, m, 1, now); d.pairs.add(hit); }
        while (d.pairs.size() > MAX_PAIRS) {
            Correction worst = null;
            for (Correction c : d.pairs) {
                if (c == hit) continue;
                if (worst == null || c.count < worst.count || (c.count == worst.count && c.last < worst.last)) worst = c;
            }
            if (worst == null) break;
            d.pairs.remove(worst);
        }
    }

    /** Saves the user's final version of a dictated message. */
    void addExample(String app, String text) {
        if (!enabled()) return;
        synchronized (LOCK) { Data d = load(); addExample(d, app, text); save(d); }
    }

    private void addExample(Data d, String app, String text) {
        String t = clip(text);
        if (t.isEmpty()) return;
        String a = app == null ? "" : app;
        for (int i = d.examples.size() - 1; i >= 0; i--) if (d.examples.get(i).text.equals(t)) d.examples.remove(i);
        long id = 1;
        for (Example x : d.examples) id = Math.max(id, x.id + 1);
        d.examples.add(new Example(id, a, t, clock.getAsLong()));
        while (countApp(d, a) > MAX_PER_APP) removeOldest(d, a);
        while (d.examples.size() > MAX_EXAMPLES) removeOldest(d, null);
    }

    private static int countApp(Data d, String app) {
        int n = 0;
        for (Example x : d.examples) if (x.app.equals(app)) n++;
        return n;
    }

    private static void removeOldest(Data d, String app) {
        Example oldest = null;
        for (Example x : d.examples)
            if ((app == null || x.app.equals(app)) && (oldest == null || x.time < oldest.time
                    || (x.time == oldest.time && x.id < oldest.id))) oldest = x;
        if (oldest != null) d.examples.remove(oldest);
    }

    /** Trims, and cuts to EXAMPLE_CHARS at a word break. */
    static String clip(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.length() <= EXAMPLE_CHARS) return t;
        String cut = t.substring(0, EXAMPLE_CHARS);
        int sp = cut.lastIndexOf(' ');
        if (sp > EXAMPLE_CHARS / 2) cut = cut.substring(0, sp);
        return cut.trim();
    }

    /**
     * Called when the user has finished editing a message we typed. Learns word fixes from
     * the changes and keeps the final text as a writing example.
     */
    void recordOutcome(String app, String inserted, String finalText) {
        if (!enabled() || inserted == null || finalText == null) return;
        if (finalText.trim().isEmpty()) return;
        synchronized (LOCK) {
            Data d = load();
            for (CorrectionLearner.Pair p : CorrectionLearner.extract(inserted, finalText)) addCorrection(d, p.heard, p.meant);
            // If the box grew far beyond what we typed, the user kept writing: not a clean example.
            if (finalText.trim().length() <= inserted.length() * 2 + 40) addExample(d, app, finalText);
            save(d);
        }
    }

    // ---- reading for sending to Claude / the recognizer (empty while learning is off) ----

    /** Fixes seen at least LEARNED_AT times, most used first. */
    List<Correction> learnedCorrections(int max) {
        List<Correction> out = new ArrayList<>();
        if (!enabled()) return out;
        for (Correction c : corrections()) {
            if (!c.learned()) continue;
            out.add(c);
            if (out.size() >= max) break;
        }
        return out;
    }

    /** The corrected words from learned fixes, without repeats. */
    List<String> learnedWords(int max) {
        Map<String, String> words = new LinkedHashMap<>();
        for (Correction c : learnedCorrections(Integer.MAX_VALUE)) {
            words.putIfAbsent(c.meant.toLowerCase(Locale.ROOT), c.meant);
            if (words.size() >= max) break;
        }
        return new ArrayList<>(words.values());
    }

    /** Up to {@code max} examples: same app first (newest first), then others. */
    List<Example> examplesFor(String app, int max) {
        List<Example> out = new ArrayList<>();
        if (!enabled()) return out;
        List<Example> all = examples();   // newest first
        String a = app == null ? "" : app;
        if (!a.isEmpty()) for (Example x : all) if (x.app.equals(a) && out.size() < max) out.add(x);
        for (Example x : all) if (out.size() < max && !out.contains(x)) out.add(x);
        return out;
    }

    /** Words to hint the speech recognizer with: the user's dictionary, then learned words. */
    List<String> biasingWords(String dictionary, int max) {
        List<String> out = new ArrayList<>();
        if (!enabled()) return out;
        Map<String, String> seen = new LinkedHashMap<>();
        for (String w : splitDictionary(dictionary)) seen.putIfAbsent(w.toLowerCase(Locale.ROOT), w);
        for (String w : learnedWords(max)) seen.putIfAbsent(w.toLowerCase(Locale.ROOT), w);
        for (String w : seen.values()) { if (out.size() >= max) break; out.add(w); }
        return out;
    }

    /** The user's free-text dictionary split on commas and new lines. */
    static List<String> splitDictionary(String dictionary) {
        List<String> out = new ArrayList<>();
        if (dictionary == null) return out;
        for (String part : dictionary.split("[,\\n\\r]+")) {
            String w = part.trim();
            if (!w.isEmpty()) out.add(w);
        }
        return out;
    }

    // ---- showing and deleting (works whether or not learning is on) ----

    /** All stored fixes, most used first. */
    List<Correction> corrections() {
        List<Correction> l;
        synchronized (LOCK) { l = load().pairs; }
        Collections.sort(l, new Comparator<Correction>() {
            @Override public int compare(Correction a, Correction b) {
                if (a.count != b.count) return b.count - a.count;
                return Long.compare(b.last, a.last);
            }
        });
        return l;
    }

    /** All stored examples, newest first. */
    List<Example> examples() {
        List<Example> l;
        synchronized (LOCK) { l = load().examples; }
        Collections.sort(l, new Comparator<Example>() {
            @Override public int compare(Example a, Example b) {
                if (a.time != b.time) return Long.compare(b.time, a.time);
                return Long.compare(b.id, a.id);
            }
        });
        return l;
    }

    void deleteCorrection(String heard, String meant) {
        synchronized (LOCK) {
            Data d = load();
            for (int i = d.pairs.size() - 1; i >= 0; i--)
                if (d.pairs.get(i).heard.equals(heard) && d.pairs.get(i).meant.equals(meant)) d.pairs.remove(i);
            save(d);
        }
    }

    void deleteExample(long id) {
        synchronized (LOCK) {
            Data d = load();
            for (int i = d.examples.size() - 1; i >= 0; i--) if (d.examples.get(i).id == id) d.examples.remove(i);
            save(d);
        }
    }

    void forgetAll() {
        synchronized (LOCK) { save(new Data()); }
    }
}
