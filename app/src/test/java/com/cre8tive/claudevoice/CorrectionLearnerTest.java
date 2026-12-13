package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class CorrectionLearnerTest {
    private static List<CorrectionLearner.Pair> x(String a, String b) { return CorrectionLearner.extract(a, b); }

    @Test public void singleWordFix() {
        List<CorrectionLearner.Pair> p = x("We flew to Nasaw yesterday.", "We flew to Nassau yesterday.");
        assertEquals(1, p.size());
        assertEquals("nasaw", p.get(0).heard);
        assertEquals("Nassau", p.get(0).meant);
    }

    @Test public void nameFixWithPunctuationAround() {
        List<CorrectionLearner.Pair> p = x("Tell jev, thanks.", "Tell Jeff, thanks.");
        assertEquals(1, p.size());
        assertEquals("jev", p.get(0).heard);
        assertEquals("Jeff", p.get(0).meant);
    }

    @Test public void oneToTwoWordFix() {
        List<CorrectionLearner.Pair> p = x("I stayed at the Bahamar resort last week.", "I stayed at the Baha Mar resort last week.");
        assertEquals(1, p.size());
        assertEquals("bahamar", p.get(0).heard);
        assertEquals("Baha Mar", p.get(0).meant);
    }

    @Test public void twoWordFix() {
        List<CorrectionLearner.Pair> p = x("I met Jeff Smyth yesterday at lunch", "I met Geoff Smith yesterday at lunch");
        assertEquals(1, p.size());
        assertEquals("jeff smyth", p.get(0).heard);
        assertEquals("Geoff Smith", p.get(0).meant);
    }

    @Test public void caseOnlyAtSentenceStartIgnored() {
        assertTrue(x("hello there. how are you", "Hello there. How are you").isEmpty());
        assertTrue(x("first line\nsecond line", "First line\nSecond line").isEmpty());
    }

    @Test public void caseOnlyMidSentenceLearned() {
        List<CorrectionLearner.Pair> p = x("we went to nassau today", "we went to Nassau today");
        assertEquals(1, p.size());
        assertEquals("nassau", p.get(0).heard);
        assertEquals("Nassau", p.get(0).meant);
    }

    @Test public void punctuationOnlyIgnored() {
        assertTrue(x("hello there how are you", "hello, there. how are you?").isEmpty());
    }

    @Test public void bigRewriteIgnored() {
        assertTrue(x("meet me at the dock tomorrow", "see you later at the beach").isEmpty());
        assertTrue(x("the cat sat down", "a dog stood up").isEmpty());
    }

    @Test public void deletionAndInsertionIgnored() {
        assertTrue(x("I will call you later. Thanks for waiting so long today.", "I will call you later.").isEmpty());
        assertTrue(x("I will call you later.", "I will call you later. Thanks for waiting.").isEmpty());
        assertTrue(x("see you at the very big party tonight", "see you at the party tonight").isEmpty());
    }

    @Test public void longChangesIgnored() {
        assertTrue(x("we will go to alpha beta gamma delta epsilon soon friends now ok",
                "we will go to alphb betb gamm delt epsil soon friends now ok").isEmpty());
    }

    @Test public void differentThoughtIgnored() {
        assertTrue(x("send it to Marcus tomorrow morning please", "send it to Elizabeth tomorrow morning please").isEmpty());
    }

    @Test public void tooShortWordsIgnored() {
        assertTrue(x("we went to see him now friend", "we went to see her now friend").isEmpty());
    }

    @Test public void identicalOrEmptyGivesNothing() {
        assertTrue(x("same text here", "same text here").isEmpty());
        assertTrue(x("", "abc").isEmpty());
        assertTrue(x("abc", "").isEmpty());
        assertTrue(x(null, null).isEmpty());
    }

    @Test public void singleWordMessageCanBeFixed() {
        List<CorrectionLearner.Pair> p = x("Nasaw", "Nassau");
        assertEquals(1, p.size());
    }

    @Test public void curlyApostropheTreatedAsSame() {
        assertTrue(x("don't go", "don’t go").isEmpty());
    }
}
