package com.cre8tive.claudevoice;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds small word fixes the user made to text we typed ("Nasaw" -> "Nassau") by comparing
 * what we inserted with what is in the field now. Plain Java so it can be unit tested.
 */
final class CorrectionLearner {
    private CorrectionLearner() {}

    /** One heard -> meant fix. {@code heard} is lower case; {@code meant} keeps the user's casing. */
    static final class Pair {
        final String heard, meant;
        Pair(String heard, String meant) { this.heard = heard; this.meant = meant; }
        @Override public boolean equals(Object o) {
            return o instanceof Pair && ((Pair) o).heard.equals(heard) && ((Pair) o).meant.equals(meant);
        }
        @Override public int hashCode() { return heard.hashCode() * 31 + meant.hashCode(); }
        @Override public String toString() { return heard + " -> " + meant; }
    }

    static final int MAX_HUNK_WORDS = 4;
    static final int MAX_TOKENS = 200;
    static final int MIN_CHARS = 3;
    static final double MAX_CHANGED_FRACTION = 0.5;
    static final double MAX_EDIT_FRACTION = 0.6;

    private static final class Tok {
        final String core;      // word with edge punctuation removed, original case
        final String norm;      // lower case core
        final boolean atStart;  // first word of the text, a sentence or a line
        Tok(String core, boolean atStart) {
            this.core = core;
            this.norm = core.toLowerCase(Locale.ROOT);
            this.atStart = atStart;
        }
    }

    private static final Pattern WORD = Pattern.compile("\\S+");

    private static List<Tok> tokenize(String s) {
        List<Tok> out = new ArrayList<>();
        if (s == null) return out;
        Matcher m = WORD.matcher(s);
        boolean atStart = true;
        int prevEnd = 0;
        while (m.find()) {
            if (s.substring(prevEnd, m.start()).indexOf('\n') >= 0) atStart = true;
            String raw = m.group().replace('’', '\'');
            String core = strip(raw);
            if (!core.isEmpty()) out.add(new Tok(core, atStart));
            atStart = endsSentence(raw);
            prevEnd = m.end();
        }
        return out;
    }

    private static String strip(String w) {
        int a = 0, b = w.length();
        while (a < b && !Character.isLetterOrDigit(w.charAt(a))) a++;
        while (b > a && !Character.isLetterOrDigit(w.charAt(b - 1))) b--;
        return w.substring(a, b);
    }

    private static boolean endsSentence(String raw) {
        int i = raw.length() - 1;
        while (i >= 0 && "\"')]}".indexOf(raw.charAt(i)) >= 0) i--;
        return i >= 0 && ".!?".indexOf(raw.charAt(i)) >= 0;
    }

    /**
     * @param inserted the text we typed
     * @param now      what that spot in the field holds now
     * @return the small word fixes found (possibly empty)
     */
    static List<Pair> extract(String inserted, String now) {
        List<Pair> out = new ArrayList<>();
        List<Tok> a = tokenize(inserted), b = tokenize(now);
        int n = a.size(), m = b.size();
        if (n == 0 || m == 0 || n > MAX_TOKENS || m > MAX_TOKENS) return out;

        // longest common subsequence on lower-cased words
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--)
            for (int j = m - 1; j >= 0; j--)
                lcs[i][j] = a.get(i).norm.equals(b.get(j).norm) ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);

        List<Pair> caseFixes = new ArrayList<>();
        List<int[]> hunks = new ArrayList<>();   // {aFrom, aTo, bFrom, bTo}
        int i = 0, j = 0, changed = 0;
        int ha = -1, hb = -1;
        while (i < n || j < m) {
            boolean match = i < n && j < m && a.get(i).norm.equals(b.get(j).norm)
                    && lcs[i][j] == lcs[i + 1][j + 1] + 1;
            if (match) {
                if (ha >= 0) { hunks.add(new int[]{ha, i, hb, j}); changed += Math.max(i - ha, j - hb); ha = hb = -1; }
                Tok x = a.get(i), y = b.get(j);
                if (!x.core.equals(y.core) && !x.atStart && !y.atStart && x.core.length() >= MIN_CHARS
                        && !y.core.equals(x.norm))
                    caseFixes.add(new Pair(x.norm, y.core));
                i++; j++;
            } else {
                if (ha < 0) { ha = i; hb = j; }
                if (j < m && (i >= n || lcs[i][j + 1] >= lcs[i + 1][j])) j++; else i++;
            }
        }
        if (ha >= 0) { hunks.add(new int[]{ha, n, hb, m}); changed += Math.max(n - ha, m - hb); }

        // The user rewrote most of it: not a correction.
        if (n > 1 && changed > MAX_CHANGED_FRACTION * Math.max(n, m)) return out;

        for (Pair p : caseFixes) if (!out.contains(p)) out.add(p);
        for (int[] h : hunks) {
            int da = h[1] - h[0], db = h[3] - h[2];
            if (da == 0 || db == 0) continue;                       // pure deletion or insertion
            if (da > MAX_HUNK_WORDS || db > MAX_HUNK_WORDS) continue;
            String heard = join(a, h[0], h[1]), meant = join(b, h[2], h[3]);
            String hs = heard.replace(" ", ""), ms = meant.replace(" ", "");
            if (hs.length() < MIN_CHARS || ms.length() < MIN_CHARS) continue;
            if (hs.equalsIgnoreCase(ms) && heard.equalsIgnoreCase(meant)) continue;
            int dist = distance(hs.toLowerCase(Locale.ROOT), ms.toLowerCase(Locale.ROOT));
            if (dist > MAX_EDIT_FRACTION * Math.max(hs.length(), ms.length())) continue;   // a different thought
            Pair p = new Pair(heard.toLowerCase(Locale.ROOT), meant);
            if (!out.contains(p)) out.add(p);
        }
        return out;
    }

    private static String join(List<Tok> t, int from, int to) {
        StringBuilder s = new StringBuilder();
        for (int k = from; k < to; k++) { if (s.length() > 0) s.append(' '); s.append(t.get(k).core); }
        return s.toString();
    }

    /** Levenshtein edit distance. */
    static int distance(String x, String y) {
        int[] prev = new int[y.length() + 1], cur = new int[y.length() + 1];
        for (int j = 0; j <= y.length(); j++) prev[j] = j;
        for (int i = 1; i <= x.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= y.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1], prev[j]) + 1, prev[j - 1] + (x.charAt(i - 1) == y.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[y.length()];
    }
}
