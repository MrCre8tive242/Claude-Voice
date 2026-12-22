package com.cre8tive.claudevoice;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * The last dictations, so nothing said is lost when an app closes or Claude fails. Lives only on the phone,
 * in one JSON string behind {@link LearningStore.Storage}. Callers must never add password, number or phone fields.
 */
final class HistoryStore {
    static final int MAX = 50;

    static final class Entry {
        final long id, time;
        /** The app typed into, what was said, and what was typed (same as raw until Claude has cleaned it). */
        final String app, raw, text;
        Entry(long id, String app, String raw, String text, long time) {
            this.id = id; this.app = app; this.raw = raw; this.text = text; this.time = time;
        }
    }

    private static final Object LOCK = new Object();
    private final LearningStore.Storage storage;
    private final BooleanSupplier enabled;
    private final LongSupplier clock;

    HistoryStore(LearningStore.Storage storage, BooleanSupplier enabled, LongSupplier clock) {
        this.storage = storage; this.enabled = enabled; this.clock = clock;
    }

    /** Saves what was said, before anything else can go wrong. @return its id, or 0 if nothing was saved */
    long add(String app, String raw) {
        if (!enabled.getAsBoolean() || raw == null || raw.trim().isEmpty()) return 0;
        synchronized (LOCK) {
            List<Entry> l = load();
            long id = 1;
            for (Entry e : l) id = Math.max(id, e.id + 1);
            String t = raw.trim();
            l.add(new Entry(id, app == null ? "" : app, t, t, clock.getAsLong()));
            while (l.size() > MAX) l.remove(0);
            save(l);
            return id;
        }
    }

    /** Records the cleaned-up text for an entry. Does nothing if the entry was deleted meanwhile. */
    void setText(long id, String text) {
        if (id == 0 || text == null || text.trim().isEmpty()) return;
        synchronized (LOCK) {
            List<Entry> l = load();
            for (int i = 0; i < l.size(); i++) {
                Entry e = l.get(i);
                if (e.id != id) continue;
                l.set(i, new Entry(e.id, e.app, e.raw, text.trim(), e.time));
                save(l);
                return;
            }
        }
    }

    void delete(long id) {
        if (id == 0) return;
        synchronized (LOCK) {
            List<Entry> l = load();
            if (l.removeIf(e -> e.id == id)) save(l);
        }
    }

    void clear() { synchronized (LOCK) { storage.save(""); } }

    /** Newest first. */
    List<Entry> list() {
        List<Entry> l;
        synchronized (LOCK) { l = load(); }
        Collections.reverse(l);
        return l;
    }

    private List<Entry> load() {
        List<Entry> out = new ArrayList<>();
        try {
            String s = storage.load();
            if (s == null || s.isEmpty()) return out;
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String raw = o.getString("raw");
                out.add(new Entry(o.getLong("id"), o.optString("app"), raw, o.optString("text", raw), o.optLong("t")));
            }
        } catch (Exception ignored) {
            return new ArrayList<>();   // damaged data: start fresh rather than crash
        }
        return out;
    }

    private void save(List<Entry> l) {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : l) {
                JSONObject o = new JSONObject().put("id", e.id).put("app", e.app).put("raw", e.raw).put("t", e.time);
                if (!e.text.equals(e.raw)) o.put("text", e.text);
                a.put(o);
            }
            storage.save(a.toString());
        } catch (Exception ignored) {}
    }
}
