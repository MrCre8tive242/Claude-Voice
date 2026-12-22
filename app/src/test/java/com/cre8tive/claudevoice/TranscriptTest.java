package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TranscriptTest {
    private final Transcript t = new Transcript();

    @Test public void emptyFinalResultKeepsTheLastGuess() {
        t.partial("meet me at the gate at five");
        t.result("");
        assertEquals("meet me at the gate at five", t.text());
        t.partial("bring the shirts");
        t.result(null);
        assertEquals("meet me at the gate at five bring the shirts", t.text());
    }

    @Test public void realResultReplacesTheGuess() {
        t.partial("meet me at ate");
        t.result("Meet me at eight");
        assertEquals("Meet me at eight", t.text());
        t.result("");   // nothing pending: nothing is repeated
        assertEquals("Meet me at eight", t.text());
    }

    @Test public void clearForgetsEverything() {
        t.result("a"); t.partial("b"); t.clear();
        assertTrue(t.isEmpty());
        assertEquals("", t.text());
    }
}
