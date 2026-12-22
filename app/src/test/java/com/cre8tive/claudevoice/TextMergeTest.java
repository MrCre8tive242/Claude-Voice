package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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

    @Test public void reportsReplacedRangeAndInsertedWords() {
        TextMerge m = TextMerge.apply("Hello world", 5, 5, "there", true);
        assertEquals(5, m.replaceStart);
        assertEquals(5, m.replaceEnd);
        assertEquals(" there", m.inserted);
        assertEquals(6, m.textStart);
        assertEquals("there", m.text.substring(m.textStart, m.cursor));
        TextMerge n = TextMerge.apply("I said bye now", 7, 10, "Kind", false);
        assertEquals(7, n.replaceStart);
        assertEquals(10, n.replaceEnd);
        assertEquals(7, n.textStart);
    }

    @Test public void matchesAtChecksTheExactWords() {
        assertTrue(TextMerge.matchesAt("Hello there world", 6, "there"));
        assertFalse(TextMerge.matchesAt("Hello there world", 5, "there"));
        assertFalse(TextMerge.matchesAt("Hi", 1, "there"));
        assertFalse(TextMerge.matchesAt(null, 0, "x"));
        assertFalse(TextMerge.matchesAt("abc", -1, "a"));
    }

    @Test public void undoSwapRestoresRawWords() {
        TextMerge m = TextMerge.apply("Hello world", 5, 5, "Cleaned.", true);
        assertTrue(TextMerge.matchesAt(m.text, m.textStart, "Cleaned."));
        TextMerge u = TextMerge.apply(m.text, m.textStart, m.textStart + "Cleaned.".length(), "um raw words", false);
        assertEquals("Hello um raw words world", u.text);
    }

    @Test public void sensitiveInputTypes() {
        assertTrue(TextMerge.sensitiveInputType(0x81));   // text | password
        assertTrue(TextMerge.sensitiveInputType(0x91));   // text | visible password
        assertTrue(TextMerge.sensitiveInputType(0xe1));   // text | web password
        assertTrue(TextMerge.sensitiveInputType(0x2));    // number
        assertTrue(TextMerge.sensitiveInputType(0x12));   // number | password
        assertTrue(TextMerge.sensitiveInputType(0x3));    // phone
        assertFalse(TextMerge.sensitiveInputType(0x1));   // plain text
        assertFalse(TextMerge.sensitiveInputType(0x20001)); // text | multi-line flag etc.
        assertFalse(TextMerge.sensitiveInputType(0xa1));  // text | email address
        assertFalse(TextMerge.sensitiveInputType(0));
    }

    @Test public void tailKeepsTheEndOfLongText() {
        assertEquals("short one", TextMerge.tail("  short one ", 40));
        assertEquals("…three four five", TextMerge.tail("one two three four five", 17));
        assertEquals("", TextMerge.tail(null, 10));
    }

    @org.junit.Test
    public void chatPlaceholdersWithNoHintAreTreatedAsEmpty() {
        // WhatsApp: empty box reports "Message" as its text, with no hint.
        assertEquals("", TextMerge.realText("Message", null, false, null));
        assertEquals("", TextMerge.realText("  message ", null, false, null));
        assertEquals("", TextMerge.realText("Type a message\u2026", null, false, null));
        assertEquals("", TextMerge.realText("Write to Jeff", null, false, "Write to Jeff"));
        assertEquals("Message me later", TextMerge.realText("Message me later", null, false, null));
        assertEquals("Hello", TextMerge.realText("Hello", null, false, "Message"));
        TextMerge m = TextMerge.apply(TextMerge.realText("Message", null, false, null), -1, -1, "Hi there", true);
        assertEquals("Hi there", m.text);
    }

    @Test public void fitTailKeepsTheNewestWords() {
        assertEquals("short", TextMerge.fitTail(" short ", x -> x.length() <= 20));
        String r = TextMerge.fitTail("move the pickup to Friday if that works for you and the team", x -> x.length() <= 20);
        assertTrue(r, r.startsWith("…") && r.endsWith("and the team") && r.length() <= 20);
        assertEquals("", TextMerge.fitTail(null, x -> true));
    }
}
