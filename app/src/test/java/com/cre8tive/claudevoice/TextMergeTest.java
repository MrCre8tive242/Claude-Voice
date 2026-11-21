package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TextMergeTest {
    @Test public void insertsAtCursorWithSpace() {
        TextMerge m = TextMerge.apply("Hello world", 5, 5, "there", true);
        assertEquals("Hello there world", m.text);
        assertEquals(11, m.cursor);
    }

    @Test public void noExtraSpaceAfterWhitespace() {
        TextMerge m = TextMerge.apply("Hi ", 3, 3, "Bob", true);
        assertEquals("Hi Bob", m.text);
        assertEquals(6, m.cursor);
    }

    @Test public void emptyBoxGetsNoLeadingSpace() {
        TextMerge m = TextMerge.apply("", 0, 0, "Hello.", true);
        assertEquals("Hello.", m.text);
        assertEquals(6, m.cursor);
    }

    @Test public void unknownCursorAppendsAtEnd() {
        TextMerge m = TextMerge.apply("Note", -1, -1, "two", true);
        assertEquals("Note two", m.text);
        assertEquals(8, m.cursor);
    }

    @Test public void replacesSelectionWithoutSpace() {
        TextMerge m = TextMerge.apply("I said bye now", 7, 10, "Kind regards", false);
        assertEquals("I said Kind regards now", m.text);
        assertEquals(19, m.cursor);
    }

    @Test public void reversedAndOutOfRangeSelectionIsSafe() {
        TextMerge m = TextMerge.apply("abc", 10, 1, "X", false);
        assertEquals("aX", m.text);
        assertEquals(2, m.cursor);
    }

    @Test public void nullTextIsTreatedAsEmpty() {
        assertEquals("Hi", TextMerge.apply(null, 0, 0, "Hi", true).text);
    }

    @Test public void placeholderTextCountsAsEmpty() {
        assertEquals("", TextMerge.realText("Message", "Message", false));
        assertEquals("", TextMerge.realText("Type a message", null, true));
        assertEquals("", TextMerge.realText(null, "Message", false));
        assertEquals("Message me later", TextMerge.realText("Message me later", "Message", false));
        assertEquals("Hello", TextMerge.realText("Hello", null, false));
    }

    @Test public void dictatingIntoWhatsAppPlaceholderGivesJustTheText() {
        String cur = TextMerge.realText("Message", "Message", false);
        assertEquals("Hey, check those two emails.", TextMerge.apply(cur, -1, -1, "Hey, check those two emails.", true).text);
    }
}
