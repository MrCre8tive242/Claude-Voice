package com.cre8tive.claudevoice;

/**
 * Remembers one piece of text we typed into a field, so that later we can find the same
 * spot again (after the user has edited it) by looking for the text around it.
 * Plain Java so it can be unit tested.
 */
final class DictationWatch {
    static final int ANCHOR = 30;

    final String fieldId, app, inserted;
    private final String beforeAnchor, afterAnchor, baseline;
    private final int expectedStart;
    private String lastRegion = "";

    private DictationWatch(String fieldId, String app, String inserted, String before, String after, String baseline, int start) {
        this.fieldId = fieldId; this.app = app == null ? "" : app; this.inserted = inserted;
        this.beforeAnchor = before; this.afterAnchor = after; this.baseline = baseline; this.expectedStart = start;
        this.lastRegion = inserted;
    }

    /**
     * @param fullText    the whole field right after the insertion
     * @param insertStart where the inserted words start in {@code fullText}
     * @param inserted    the inserted words (no leading space we added)
     * @return the watch, or null if the numbers don't fit
     */
    static DictationWatch create(String fieldId, String app, String fullText, int insertStart, String inserted) {
        if (fullText == null || inserted == null || inserted.trim().isEmpty()) return null;
        int end = insertStart + inserted.length();
        if (insertStart < 0 || end > fullText.length() || !fullText.startsWith(inserted, insertStart)) return null;
        String before = fullText.substring(Math.max(0, insertStart - ANCHOR), insertStart);
        String after = fullText.substring(end, Math.min(fullText.length(), end + ANCHOR));
        return new DictationWatch(fieldId, app, inserted, before, after, fullText, insertStart);
    }

    /** True if the field is exactly as we left it (the user has not edited yet). */
    boolean isBaseline(String cur) { return baseline.equals(cur); }

    /** The text now sitting where we inserted, or null if the spot can't be found. */
    String region(String cur) {
        if (cur == null) return null;
        int start;
        if (beforeAnchor.isEmpty()) start = 0;
        else {
            int want = expectedStart - beforeAnchor.length(), best = -1;
            for (int i = cur.indexOf(beforeAnchor); i >= 0; i = cur.indexOf(beforeAnchor, i + 1))
                if (best < 0 || Math.abs(i - want) < Math.abs(best - want)) best = i;
            if (best < 0) return null;
            start = best + beforeAnchor.length();
        }
        int end;
        if (afterAnchor.isEmpty()) end = cur.length();
        else {
            end = cur.indexOf(afterAnchor, start);
            if (end < 0) return null;
        }
        return cur.substring(start, end);
    }

    /** Call with the field text each time it changes, so the last good version is kept (the box may be cleared when sent). */
    void note(String cur) {
        String r = region(cur);
        if (r != null && !r.trim().isEmpty()) lastRegion = r;
    }

    /** The version of the message to learn from: what is there now, or the last version seen. */
    String finalText(String cur) {
        note(cur);
        return lastRegion;
    }

    String lastRegion() { return lastRegion; }
}
