package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public class LearningStoreTest {
    private String json = "";
    private boolean on = true;
    private final AtomicLong clock = new AtomicLong(1000);
    private LearningStore store;

    @Before public void setUp() {
        store = new LearningStore(new LearningStore.Storage() {
            @Override public String load() { return json; }
            @Override public void save(String j) { json = j; }
        }, () -> on, clock::incrementAndGet);
    }

    @Test public void pairBecomesLearnedAtTwo() {
        store.addCorrection("Nasaw", "Nassau");
        assertTrue(store.learnedCorrections(10).isEmpty());
        assertTrue(store.learnedWords(10).isEmpty());
        store.addCorrection("nasaw", "Nassau");
        assertEquals(1, store.learnedCorrections(10).size());
        assertEquals("nasaw", store.learnedCorrections(10).get(0).heard);
        assertEquals(2, store.learnedCorrections(10).get(0).count);
        assertEquals("Nassau", store.learnedWords(10).get(0));
    }

    @Test public void differentMeaningsAreSeparatePairs() {
        store.addCorrection("jev", "Jeff");
        store.addCorrection("jev", "Jeb");
        assertEquals(2, store.corrections().size());
        assertTrue(store.learnedCorrections(10).isEmpty());
    }

    @Test public void pairCapEvictsLeastUsedThenOldest() {
        store.addCorrection("keepme", "Keep Me");
        store.addCorrection("keepme", "Keep Me");   // count 2
        for (int i = 0; i < LearningStore.MAX_PAIRS + 20; i++) store.addCorrection("word" + i, "Word" + i);
        List<LearningStore.Correction> all = store.corrections();
        assertEquals(LearningStore.MAX_PAIRS, all.size());
        assertEquals("keepme", all.get(0).heard);   // used twice: survived
        boolean hasOldest = false, hasNewest = false;
        for (LearningStore.Correction c : all) {
            if (c.heard.equals("word0")) hasOldest = true;
            if (c.heard.equals("word" + (LearningStore.MAX_PAIRS + 19))) hasNewest = true;
        }
        assertFalse(hasOldest);
        assertTrue(hasNewest);
    }

    @Test public void examplesCapOverallAndPerApp() {
        for (int i = 0; i < 12; i++) store.addExample("com.a", "message a " + i);
        long a = store.examples().stream().filter(e -> e.app.equals("com.a")).count();
        assertEquals(LearningStore.MAX_PER_APP, a);
        for (int i = 0; i < 40; i++) store.addExample("com.b" + (i % 6), "message b " + i);
        assertEquals(LearningStore.MAX_EXAMPLES, store.examples().size());
        // newest survive
        assertEquals("message b 39", store.examples().get(0).text);
    }

    @Test public void examplesAreClippedAndDeduped() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 200; i++) b.append("word ");
        store.addExample("x", b.toString());
        assertTrue(store.examples().get(0).text.length() <= LearningStore.EXAMPLE_CHARS);
        store.addExample("x", "same");
        store.addExample("x", "same");
        assertEquals(2, store.examples().size());
        store.addExample("x", "   ");
        assertEquals(2, store.examples().size());
    }

    @Test public void exampleSelectionPrefersSameAppAndCapsAtFive() {
        for (int i = 0; i < 4; i++) store.addExample("com.other", "other " + i);
        store.addExample("com.wa", "wa 0");
        store.addExample("com.wa", "wa 1");
        for (int i = 4; i < 8; i++) store.addExample("com.other", "other " + i);
        List<LearningStore.Example> pick = store.examplesFor("com.wa", 5);
        assertEquals(5, pick.size());
        assertEquals("wa 1", pick.get(0).text);
        assertEquals("wa 0", pick.get(1).text);
        assertEquals("other 7", pick.get(2).text);   // then newest of the rest
        assertEquals(5, store.examplesFor("", 5).size());
        assertEquals(2, store.examplesFor("com.wa", 2).size());
    }

    @Test public void learningOffReturnsAndLearnsNothing() {
        store.addCorrection("a b c", "x");
        store.addCorrection("a b c", "x");
        store.addExample("app", "hello there");
        on = false;
        assertTrue(store.learnedCorrections(10).isEmpty());
        assertTrue(store.learnedWords(10).isEmpty());
        assertTrue(store.examplesFor("app", 5).isEmpty());
        assertTrue(store.biasingWords("Baha Mar", 100).isEmpty());
        int before = json.length();
        store.addCorrection("new", "New word");
        store.addExample("app", "another");
        store.recordOutcome("app", "we flew to Nasaw today", "we flew to Nassau today");
        assertEquals(before, json.length());
        // but the stored data can still be listed and deleted
        assertEquals(1, store.corrections().size());
        assertEquals(1, store.examples().size());
    }

    @Test public void recordOutcomeLearnsFixAndKeepsExample() {
        store.recordOutcome("com.wa", "We flew to Nasaw today.", "We flew to Nassau today.");
        assertEquals(1, store.corrections().size());
        assertEquals("We flew to Nassau today.", store.examples().get(0).text);
        assertEquals("com.wa", store.examples().get(0).app);
        store.recordOutcome("com.wa", "Then Nasaw again.", "Then Nassau again.");
        assertEquals(1, store.learnedCorrections(10).size());
    }

    @Test public void recordOutcomeSkipsEmptyAndRunawayText() {
        store.recordOutcome("a", "hello there", "");
        assertTrue(store.examples().isEmpty());
        StringBuilder big = new StringBuilder("hello there");
        for (int i = 0; i < 50; i++) big.append(" and then more words I kept typing afterwards");
        store.recordOutcome("a", "hello there", big.toString());
        assertTrue(store.examples().isEmpty());
    }

    @Test public void deleteAndForget() {
        store.addCorrection("jev", "Jeff");
        store.addExample("a", "one");
        store.addExample("a", "two");
        long id = store.examples().get(0).id;
        store.deleteExample(id);
        assertEquals(1, store.examples().size());
        store.deleteCorrection("jev", "Jeff");
        assertTrue(store.corrections().isEmpty());
        store.forgetAll();
        assertTrue(store.examples().isEmpty());
    }

    @Test public void biasingWordsCombineDictionaryAndLearned() {
        store.addCorrection("nasaw", "Nassau");
        store.addCorrection("nasaw", "Nassau");
        List<String> w = store.biasingWords("Baha Mar, Hervin\nbaha mar\n, Nassau", 100);
        assertEquals(3, w.size());
        assertEquals("Baha Mar", w.get(0));
        assertEquals("Hervin", w.get(1));
        assertEquals("Nassau", w.get(2));
        assertEquals(2, store.biasingWords("a,b,c", 2).size());
    }

    @Test public void splitDictionaryHandlesCommasAndNewlines() {
        assertEquals(3, LearningStore.splitDictionary(" a , b\nc,, \n").size());
        assertTrue(LearningStore.splitDictionary(null).isEmpty());
    }

    @Test public void damagedJsonStartsFresh() {
        json = "{not json";
        assertTrue(store.corrections().isEmpty());
        store.addCorrection("abc", "Abc");
        assertEquals(1, store.corrections().size());
    }
}
