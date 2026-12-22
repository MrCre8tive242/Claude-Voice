package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HistoryStoreTest {
    private String json = "";
    private boolean on = true;
    private long now = 1000;
    private final HistoryStore store = new HistoryStore(new LearningStore.Storage() {
        @Override public String load() { return json; }
        @Override public void save(String s) { json = s; }
    }, () -> on, () -> now++);

    @Test public void keepsRawWordsThenTheCleanedText() {
        long id = store.add("com.whatsapp", " um see you at four ");
        assertEquals("um see you at four", store.list().get(0).text);
        store.setText(id, "See you at 4.");
        HistoryStore.Entry e = store.list().get(0);
        assertEquals("See you at 4.", e.text);
        assertEquals("um see you at four", e.raw);
        assertEquals("com.whatsapp", e.app);
    }

    @Test public void newestFirstAndCapped() {
        for (int i = 0; i < HistoryStore.MAX + 5; i++) store.add("a", "n" + i);
        assertEquals(HistoryStore.MAX, store.list().size());
        assertEquals("n" + (HistoryStore.MAX + 4), store.list().get(0).text);
    }

    @Test public void discardedEntryStaysGoneWhenALateReplyArrives() {
        long keep = store.add("a", "keep"), drop = store.add("a", "drop");
        store.delete(drop);
        store.setText(drop, "Dropped text.");
        assertEquals(1, store.list().size());
        assertEquals(keep, store.list().get(0).id);
    }

    @Test public void savesNothingWhenOffButCanStillClear() {
        store.add("a", "old");
        on = false;
        assertEquals(0, store.add("a", "new"));
        assertEquals(1, store.list().size());
        store.clear();
        assertTrue(store.list().isEmpty());
    }

    @Test public void damagedDataStartsFresh() {
        json = "[{bad";
        assertTrue(store.list().isEmpty());
        store.add("a", "ok");
        assertEquals(1, store.list().size());
    }
}
