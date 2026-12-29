// Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deck Builder, only for getting ready after a start: about 200 patterns are looked for in all 32,000 cards. Most cards don't even have the
 * words of a pattern ("exile the top ... play" needs "exile the top"), and looking for a word is many times quicker than trying the pattern.
 * words() reads from a pattern which words a text must have at least one of; where it isn't sure it says nothing, and the pattern itself is
 * tried on every card as before. The answer is always the pattern's own (BuilderStartTests compares both for every pattern and card).
 */
final class BuilderSieve {
    private BuilderSieve() {}

    private static final int LEAST = 3;   // shorter words are in nearly every text

    /** In small letters; a text without any of them can't match. null = can't be said. */
    static List<String> words(Pattern p) {
        String s = p.pattern();
        if ((p.flags() & ~(Pattern.CASE_INSENSITIVE | Pattern.DOTALL | Pattern.MULTILINE)) != 0 || s.contains("\\Q")) return null;
        try { return any(s); } catch (IndexOutOfBoundsException e) { return null; }
    }

    static boolean may(List<String> words, String small) {
        if (words == null) return true;
        for (String w : words) if (small.contains(w)) return true;
        return false;
    }

    /** "a|b|c": a word of each part. */
    private static List<String> any(String s) {
        List<String> l = new ArrayList<>();
        int from = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == '|') {
                List<String> w = one(s.substring(from, i));
                if (w == null) return null;
                for (String x : w) if (!l.contains(x)) l.add(x);
                from = i + 1;
            } else i = end(s, i) - 1;
        }
        return l;
    }

    /** One part without "|" outside of brackets: the longest word it can't do without, or the words of a group it can't do without. */
    private static List<String> one(String s) {
        List<String> best = null;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            char c = s.charAt(i);
            int e = end(s, i), after = e;
            char q = e < s.length() ? s.charAt(e) : 0;
            boolean times = q == '?' || q == '*' || q == '+' || q == '{', maybe = times && q != '+';
            if (times) {
                after = q == '{' ? s.indexOf('}', e) + 1 : e + 1;
                if (after == 0) throw new IndexOutOfBoundsException();
                if (after < s.length() && (s.charAt(after) == '?' || s.charAt(after) == '+')) after++;
            }
            char letter = c == '\\' ? s.charAt(i + 1) : c;
            boolean plain = letter < 128 && (c == '\\' ? !Character.isLetterOrDigit(letter) : "[(.^$".indexOf(c) < 0);
            if (plain && !maybe) run.append(letter);
            if (!plain || times) { best = better(best, run); run.setLength(0); }
            if (c == '(' && !maybe && (s.charAt(i + 1) != '?' || s.startsWith("(?:", i))) {
                List<String> in = any(s.substring(i + (s.charAt(i + 1) == '?' ? 3 : 1), e - 1));
                if (in != null && (best == null || least(in) > least(best))) best = in;
            }
            i = after;
        }
        return better(best, run);
    }

    private static List<String> better(List<String> best, StringBuilder run) {
        return run.length() >= LEAST && (best == null || run.length() >= least(best)) ? List.of(run.toString().toLowerCase(Locale.ROOT)) : best;
    }
    private static int least(List<String> l) { int n = 99; for (String x : l) n = Math.min(n, x.length()); return n; }

    /** Where the piece that begins at i ends: a letter, "\b", "[...]", "(...)". */
    private static int end(String s, int i) {
        char c = s.charAt(i);
        if (c == '\\') return i + 2;
        if (c == '[') {
            int j = i + 1;
            if (s.charAt(j) == '^') j++;
            if (s.charAt(j) == ']') j++;
            while (s.charAt(j) != ']') { if (s.charAt(j) == '[') throw new IndexOutOfBoundsException(); j += s.charAt(j) == '\\' ? 2 : 1; }
            return j + 1;
        }
        if (c == '(') { int j = i + 1; while (s.charAt(j) != ')') j = end(s, j); return j + 1; }
        return i + 1;
    }
}
