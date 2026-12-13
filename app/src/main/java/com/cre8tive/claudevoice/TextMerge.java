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

    /**
     * The real text of a box. Some apps (WhatsApp, for one) report their grey placeholder,
     * like "Message", as the box's text, so treat text equal to the hint as empty.
     */
    static String realText(CharSequence text, CharSequence hint, boolean showingHint) {
        if (showingHint || text == null) return "";
        String t = text.toString();
        if (hint != null && t.trim().equals(hint.toString().trim())) return "";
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
