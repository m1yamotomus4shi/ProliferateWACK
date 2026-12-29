// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * My Collection: is this deck already in the player's list, or does it come on top? No file says so for Archidekt and Moxfield, and
 * a wrong guess counts a whole deck twice or not at all. So each card of the deck (without basic lands) is weighed: how much more
 * likely is it to be in the list when the deck is in it than by chance? The chance comes from the list itself: of all cards that are
 * reprinted as often and sit in as many precons, how many does this player own anyway? A Sol Ring found says nothing, a card
 * with one printing found in a list of 500 cards says a lot, in a list of 40,000 less. The same version weighs more than the name.
 *
 * The limits were measured (bridge/test/mtgar/bridge/CollectionSim.java): change one, run it again.
 */
final class CollectionMatch {
    private CollectionMatch() {}

    /** Points (natural log of the odds, corrected for cards that come together): above IN = in the list, below OUT = not; else ask. */
    static double IN = 12, OUT = -12;
    /** Whatever the points say: never "in" below this share of the deck's cards found, never "out" above that one. */
    static double IN_SHARE = 0.80, OUT_SHARE = 0.70;
    /** Never "out" when this much more of the deck is in the list than chance explains (by name; in the same version): part of it is there. */
    static double MORE = 0.15, MORE_SAME = 0.10;
    /** One card can't decide alone. */
    static double CAP = 2.5;
    /** Below this many cards that say anything there is nothing to compare. */
    static int FEW = 8;

    /** have of "of" cards are in the list, "same" of them in the same version; points as above; chance = the share expected by chance. */
    record Verdict(String how, String likely, int have, int of, int same, double points, double chance) {}

    /** What the player's free cards look like, for the chances. Made once, then kept up to date by took(). */
    static final class Pool {
        final CollectionState s;
        final CollectionCards db;
        private final Map<Integer, int[]> group = new HashMap<>();       // cards of this kind: {owned, all}
        private final Map<String, Set<String>> bySet = new HashMap<>();  // versions owned of a set
        Pool(CollectionState s, CollectionCards db) {
            this.s = s;
            this.db = db;
            for (String n : db.names()) group.computeIfAbsent(kind(n), k -> new int[2])[1]++;
            for (var e : s.cards.entrySet()) {
                boolean free = false;
                for (var p : e.getValue().entrySet()) {
                    if (p.getKey().deck() != 0) continue;
                    free = true;
                    CollectionState.Card c = p.getKey().card();
                    if (!c.set().isEmpty() && !c.number().isEmpty()) bySet.computeIfAbsent(c.set(), k -> new HashSet<>()).add(CollectionCards.num(c.number()));
                }
                int[] g = free ? group.get(kind(e.getKey())) : null;
                if (g != null) g[0]++;
            }
        }
        private int kind(String n) {
            int p = db.printings(n), t = db.staple(n);
            return (p < 2 ? 0 : p < 3 ? 1 : p < 5 ? 2 : p < 9 ? 3 : p < 16 ? 4 : 5) * 10 + (t < 1 ? 0 : t < 2 ? 1 : t < 4 ? 2 : t < 8 ? 3 : t < 16 ? 4 : t < 40 ? 5 : 6);
        }
    }

    /** Compares one deck with the free cards (its own copies must not be among them, unless they are free). */
    static Verdict compare(Pool pool, CollectionState.Deck d) {
        CollectionState s = pool.s;
        CollectionCards db = pool.db;
        Map<String, List<CollectionState.Want>> wants = new LinkedHashMap<>();
        for (CollectionState.Want w : d.wants) if (!db.basic(w.card().name())) wants.computeIfAbsent(w.card().name(), k -> new ArrayList<>()).add(w);
        // what the deck itself takes out of each group and set: the chance must come from the OTHER cards
        Map<Integer, int[]> mine = new HashMap<>();
        Map<String, int[]> mineSet = new HashMap<>();
        List<Object[]> found = new ArrayList<>();
        int of = 0, have = 0, same = 0;
        for (var e : wants.entrySet()) {
            int n = e.getValue().stream().mapToInt(CollectionState.Want::count).sum();
            CollectionState.Card want = e.getValue().get(0).card();
            int free = 0, exact = 0;
            boolean listKnows = false;
            for (var p : s.cards.getOrDefault(e.getKey(), Map.of()).entrySet()) {
                if (p.getKey().deck() != 0) continue;
                CollectionState.Card c = p.getKey().card();
                free += p.getValue();
                if (!c.set().isEmpty() && !c.number().isEmpty()) listKnows = true;
                for (CollectionState.Want w : e.getValue()) if (c.samePrint(w.card())) { exact += p.getValue(); break; }
            }
            of += n;
            have += Math.min(n, free);
            same += Math.min(n, exact);
            int[] g = mine.computeIfAbsent(pool.kind(e.getKey()), k -> new int[2]);
            g[1]++;
            if (free > 0) g[0]++;
            boolean known = !want.set().isEmpty() && !want.number().isEmpty();
            if (known) {
                int[] t = mineSet.computeIfAbsent(want.set(), k -> new int[2]);
                t[1]++;
                if (exact > 0) t[0]++;
            }
            found.add(new Object[] {e.getKey(), want, free >= n, exact >= n, known && (listKnows || free == 0), known});
        }
        double byName = 0, byPrint = 0, chance = 0, chanceSame = 0;
        for (Object[] f : found) {
            CollectionState.Card want = (CollectionState.Card) f[1];
            int k = pool.kind((String) f[0]);
            int[] g = pool.group.getOrDefault(k, new int[] {0, 1}), m = mine.get(k);
            double p = clamp((g[0] - m[0] + 0.5) / (Math.max(1, g[1] - m[1]) + 1.0));
            chance += p;
            boolean here = (boolean) f[2];
            byName += cap(here ? Math.log(0.95 / p) : Math.log(0.05 / (1 - p)));
            if (!(boolean) f[4]) { byPrint += cap(here ? Math.log(0.95 / p) : Math.log(0.05 / (1 - p))); continue; }
            CollectionCards.CardSet set = db.set(want.set());
            int[] t = mineSet.get(want.set());
            int size = Math.max(set == null ? 0 : set.nums.size(), t[1]) - t[1], owned = pool.bySet.getOrDefault(want.set(), Set.of()).size() - t[0];
            double q = Math.min(p * 0.9, clamp((owned + 0.5) / (size + 2.0)));   // exactly this version, by chance
            chanceSame += q;
            byPrint += cap((boolean) f[3] ? Math.log(0.80 / q) : here ? Math.log(0.15 / Math.max(0.02, p - q)) : Math.log(0.05 / (1 - p)));
        }
        double share = of == 0 ? 0 : (double) have / of, points = Math.max(byName, byPrint);
        double c = found.isEmpty() ? 0 : chance / found.size();
        boolean some = share - c > MORE || of > 0 && (double) same / of - chanceSame / found.size() > MORE_SAME;
        String likely = points >= 0 || some ? "in" : "out";
        String how = found.size() < FEW ? have == 0 ? "out" : "ask"
                : points >= IN && share >= IN_SHARE ? "in" : points <= OUT && share <= OUT_SHARE && !some ? "out" : have == 0 ? "out" : "ask";
        return new Verdict(how, likely, have, of, same, points, c);
    }

    private static double clamp(double p) { return Math.max(0.003, Math.min(0.97, p)); }
    private static double cap(double x) { return Math.max(-CAP, Math.min(CAP, x)); }

    /**
     * Decides several decks together: the clearest one first takes its copies out of the free cards, so the next one can't count them
     * again. rule: turns a verdict into what is done ("in" | "out" | "ask"), or null = leave this deck as it is. Decks must hold no cards.
     */
    static void decide(CollectionState s, CollectionCards db, List<CollectionState.Deck> open, java.util.function.BiFunction<CollectionState.Deck, Verdict, String> rule) {
        Map<CollectionState.Deck, Verdict> left = new LinkedHashMap<>();
        Pool pool = open.isEmpty() ? null : new Pool(s, db);
        for (CollectionState.Deck d : open) left.put(d, compare(pool, d));
        while (!left.isEmpty()) {
            CollectionState.Deck best = null;
            Verdict v = null;
            // what was taken meanwhile only makes the others weaker: look again at the best one until it stays the best (80 decks: 200 looks, not 3,000)
            for (int again = 0; ; again++) {
                CollectionState.Deck top = null;
                for (var e : left.entrySet()) if (top == null || e.getValue().points() > left.get(top).points()) top = e.getKey();
                if (top == best || again > left.size()) break;
                best = top;
                v = compare(pool, best);
                left.put(best, v);
            }
            v = left.get(best);
            left.remove(best);
            best.have = v.have();
            best.of = v.of();
            best.same = v.same();
            best.likely = v.likely();
            String how = rule.apply(best, v);
            s.settle(best, how, db);
            if (!left.isEmpty() && !how.equals("out")) pool = new Pool(s, db);
        }
    }
}
