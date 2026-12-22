package com.cre8tive.claudevoice;

/** Works out the new contents of a text box when we insert text at the cursor or over a selection. */
final class TextMerge {
    final String text;
    final int cursor;
    /** The range of the old text that was replaced, the exact string put there, and where the inserted words start. */
    final int replaceStart, replaceEnd;
    final String inserted;
    final int textStart;

    private TextMerge(String text, int cursor, int replaceStart, int replaceEnd, String inserted, int textStart) {
        this.text = text; this.cursor = cursor;
        this.replaceStart = replaceStart; this.replaceEnd = replaceEnd;
        this.inserted = inserted; this.textStart = textStart;
    }

    // android.text.InputType values, copied so this class stays plain Java.
    private static final int CLASS_MASK = 0xf, VARIATION_MASK = 0xff0;
    private static final int CLASS_TEXT = 1, CLASS_NUMBER = 2, CLASS_PHONE = 3;
    private static final int TEXT_VISIBLE_PASSWORD = 0x90, TEXT_WEB_PASSWORD = 0xe0, TEXT_PASSWORD = 0x80;
    private static final int NUMBER_PASSWORD = 0x10;

    /** True for fields that should never be sent to Claude: passwords (hidden or visible), PINs, numbers and phone numbers. */
    static boolean sensitiveInputType(int inputType) {
        int cls = inputType & CLASS_MASK, var = inputType & VARIATION_MASK;
        if (cls == CLASS_NUMBER || cls == CLASS_PHONE) return true;
        return cls == CLASS_TEXT && (var == TEXT_PASSWORD || var == TEXT_VISIBLE_PASSWORD || var == TEXT_WEB_PASSWORD);
    }

    /** True if {@code expected} sits in {@code cur} at {@code start}. */
    static boolean matchesAt(String cur, int start, String expected) {
        return cur != null && expected != null && start >= 0 && !expected.isEmpty()
                && start + expected.length() <= cur.length() && cur.startsWith(expected, start);
    }

    /** The last {@code max} characters of s (starting at a word if possible), with a leading ellipsis if cut. */
    static String tail(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() <= max) return t;
        String cut = t.substring(t.length() - max);
        int sp = cut.indexOf(' ');
        if (sp > 0 && sp < cut.length() - 1) cut = cut.substring(sp + 1);
        return "…" + cut;
    }

    /** The longest end of s that {@code fits}, cut at a word and marked with "…", so the newest words always show. */
    static String fitTail(String s, java.util.function.Predicate<String> fits) {
        if (s == null) return "";
        String t = s.trim();
        if (fits.test(t)) return t;
        int lo = 0, hi = t.length();   // cutting hi characters fits, cutting lo does not
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (fits.test("…" + t.substring(mid))) hi = mid; else lo = mid;
        }
        String cut = t.substring(hi);
        int sp = cut.indexOf(' ');
        boolean midWord = hi > 0 && hi < t.length() && t.charAt(hi - 1) != ' ' && t.charAt(hi) != ' ';
        if (midWord && sp > 0 && sp < cut.length() - 1) cut = cut.substring(sp + 1);
        return "…" + cut.trim();
    }

    /**
     * The real text of a box. Some apps (WhatsApp, for one) report their grey placeholder,
     * like "Message", as the box's text, so treat text equal to the hint as empty.
     */
    static String realText(CharSequence text, CharSequence hint, boolean showingHint) {
        return realText(text, hint, showingHint, null);
    }

    /**
     * Like {@link #realText(CharSequence, CharSequence, boolean)}, but also treats the box's
     * label (content description) and common chat-app placeholders ("Message", "Type a message")
     * as empty. WhatsApp, for one, reports "Message" as the text of an empty box with no hint.
     */
    static String realText(CharSequence text, CharSequence hint, boolean showingHint, CharSequence label) {
        if (showingHint || text == null) return "";
        String t = text.toString();
        String n = norm(t);
        if (n.isEmpty()) return t;
        if (hint != null && n.equals(norm(hint.toString()))) return "";
        if (label != null && n.equals(norm(label.toString()))) return "";
        if (PLACEHOLDERS.contains(n)) return "";
        return t;
    }

    private static final java.util.Set<String> PLACEHOLDERS = new java.util.HashSet<>(java.util.Arrays.asList(
            "message", "messages", "type a message", "write a message", "send a message", "start a message",
            "new message", "text message", "sms message", "rcs message", "chat message", "imessage",
            "reply", "write a reply", "add a comment", "write a comment", "add a caption", "aa",
            "say something", "what's on your mind?", "type here", "enter message", "message here"));

    /** Lowercase, trimmed, without a trailing "…" or "...". */
    private static String norm(String s) {
        String t = s.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.endsWith("\u2026")) t = t.substring(0, t.length() - 1).trim();
        else if (t.endsWith("...")) t = t.substring(0, t.length() - 3).trim();
        return t;
    }

    /**
     * @param current  the box's current text ("" if it only shows a hint)
     * @param selStart selection start, or -1 if unknown (then we append at the end)
     * @param selEnd   selection end
     * @param insert   text to insert
     * @param spaceIfNeeded add a space when the text before the cursor doesn't end in whitespace
     */
    static TextMerge apply(String current, int selStart, int selEnd, String insert, boolean spaceIfNeeded) {
        String t = current == null ? "" : current;
        int s = selStart, e = selEnd;
        if (s < 0 || e < 0) { s = t.length(); e = t.length(); }
        if (s > e) { int x = s; s = e; e = x; }
        s = Math.min(s, t.length());
        e = Math.min(e, t.length());
        String ins = insert;
        if (spaceIfNeeded && s > 0 && !Character.isWhitespace(t.charAt(s - 1))) ins = " " + ins;
        return new TextMerge(t.substring(0, s) + ins + t.substring(e), s + ins.length(),
                s, e, ins, s + ins.length() - insert.length());
    }
}
