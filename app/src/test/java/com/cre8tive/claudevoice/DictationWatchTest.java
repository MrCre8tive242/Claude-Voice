package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DictationWatchTest {
    @Test public void findsEditedRegionBetweenAnchors() {
        String full = "Hey Sam. We flew to Nasaw yesterday. Bye!";
        String ins = "We flew to Nasaw yesterday.";
        DictationWatch w = DictationWatch.create("f", "app", full, full.indexOf(ins), ins);
        assertNotNull(w);
        assertTrue(w.isBaseline(full));
        String edited = "Hey Sam. We flew to Nassau yesterday. Bye!";
        assertFalse(w.isBaseline(edited));
        assertEquals("We flew to Nassau yesterday.", w.region(edited));
    }

    @Test public void worksAtTheStartAndEndOfAField() {
        DictationWatch w = DictationWatch.create("f", "a", "hello world", 0, "hello world");
        assertEquals("hello wor", w.region("hello wor"));
    }

    @Test public void lostAnchorsGiveNull() {
        String full = "Hey Sam. We flew home. Bye!";
        DictationWatch w = DictationWatch.create("f", "a", full, 9, "We flew home.");
        assertNull(w.region("something else entirely"));
    }

    @Test public void keepsLastGoodVersionWhenBoxIsCleared() {
        String full = "We flew to Nasaw.";
        DictationWatch w = DictationWatch.create("f", "a", full, 0, full);
        w.note("We flew to Nassau.");
        assertEquals("We flew to Nassau.", w.finalText(""));
        assertEquals("We flew to Nassau.", w.finalText(null));
    }

    @Test public void rejectsBadNumbers() {
        assertNull(DictationWatch.create("f", "a", "abc", 5, "abc"));
        assertNull(DictationWatch.create("f", "a", "abc", 0, "xyz"));
        assertNull(DictationWatch.create("f", "a", "abc", 0, "  "));
    }
}
