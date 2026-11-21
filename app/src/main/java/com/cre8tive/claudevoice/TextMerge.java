package com.cre8tive.claudevoice;

/** Works out the new contents of a text box when we insert text at the cursor or over a selection. */
final class TextMerge {
    final String text;
    final int cursor;

    private TextMerge(String text, int cursor) { this.text = text; this.cursor = cursor; }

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
        return new TextMerge(t.substring(0, s) + ins + t.substring(e), s + ins.length());
    }
}
