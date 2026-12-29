// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Deck Builder: the lands, chosen LAST, from what the chosen cards cost. Every colour gets a number of sources to aim for (need());
 * a land counts 1 for each colour it makes, a mana rock or mana creature 0.5. Then lands are taken one by one: the one that brings the
 * colours that are still short, that decks like this one play, and that doesn't enter tapped; a basic land whenever no other land beats it.
 *
 * AIM / PASS are our own calculation (ENGINE.md section 2: 99 cards, 37 lands, on the draw, no mulligan, a success of 89% + the turn):
 * AIM = castable on the turn equal to its cost, PASS = two turns later. A card that misses PASS is swapped for another one (cantPay).
 */
final class LandBuilder {
    private LandBuilder() {}

    static final String[] BASIC = { "Plains", "Island", "Swamp", "Mountain", "Forest" };
    /** Sources for 1, 2, 3 symbols of a colour on turn 1 ... 6. */
    private static final int[][] AIM = { { 21, 20, 17, 16, 14, 13 }, { 31, 31, 27, 24, 22, 20 }, { 34, 34, 34, 31, 28, 25 } };
    /** The fewest basic lands and the most lands that don't help with colours, by number of colours. */
    private static final int[] BASICS = { 10, 22, 12, 8, 6, 5 }, UTILITY = { 24, 8, 4, 2, 1, 1 };

    static int aim(int symbols, int cost) { return AIM[Math.min(3, symbols) - 1][Math.max(1, Math.min(6, cost)) - 1]; }
    static int pass(int symbols, int cost) { return aim(symbols, cost + 2); }

    static final class Result {
        final List<BuilderPool.Card> lands = new ArrayList<>();
        final Map<BuilderPool.Card, Integer> copies = new LinkedHashMap<>();
        final double[] sources = new double[5];
        final int[] need = new int[5];
        int total, tapped, basics, utility;

        int count(BuilderPool.Card c) { return copies.getOrDefault(c, 1); }

        /** Cards the lands can't pay for in time (the worst first, at most 5; never the player's own choices). */
        List<BuilderPool.Card> cantPay(DeckBuilder.State s) {
            List<BuilderPool.Card> l = new ArrayList<>();
            for (BuilderPool.Card c : s.picks) if (!c.land() && !s.pinned.contains(c.id) && miss(c, true) > 0) l.add(c);
            l.sort(Comparator.comparingDouble((BuilderPool.Card c) -> -miss(c, true)).thenComparingInt(c -> c.id));
            return new ArrayList<>(l.subList(0, Math.min(5, l.size())));
        }

        /** By how many sources a card misses PASS (or AIM); 0 = fine. */
        double miss(BuilderPool.Card c, boolean pass) {
            double m = 0;
            int cost = Math.max(1, Math.min(c.info.printed(), Math.max(1, c.cost())));
            for (int i = 0; i < 5; i++) if (c.pips[i] > 0) m = Math.max(m, (pass ? pass(c.pips[i], cost) : aim(c.pips[i], cost)) - sources[i]);
            return m;
        }

        List<BuilderPool.Card> instead(DeckBuilder.State s, BuilderPool.Card out, int n) {
            List<BuilderPool.Card> l = new ArrayList<>();
            int makes = makes(s, out);
            boolean was = lands.contains(out);
            if (was && !out.basic) drop(s, this, out, false);   // its own place counts as free
            for (int i = s.pool.nextSetBit(0); i >= 0; i = s.pool.nextSetBit(i + 1)) {
                BuilderPool.Card c = s.all.get(i);
                if (c == out || !c.land() || lands.contains(c) || !allowed(s, this, c)) continue;
                if (s.req.budget != null && s.req.budget > 0 && !s.noBudget && s.price(c) > 0 && s.spent - s.price(out) + s.price(c) > Math.max(s.req.budget, s.spent)) continue;
                if (Integer.bitCount(makes(s, c) & makes) < Integer.bitCount(makes)) continue;
                l.add(c);
            }
            l.sort(Comparator.comparingDouble((BuilderPool.Card c) -> -worth(s, this, c)).thenComparingInt(c -> c.id));
            if (was && !out.basic) take(s, this, out);
            return new ArrayList<>(l.subList(0, Math.min(n, l.size())));
        }
    }

    static int makes(DeckBuilder.State s, BuilderPool.Card c) { return c.makes(s.mask); }

    static Result build(DeckBuilder.State s) {
        Result r = new Result();
        need(s, r);
        for (BuilderPool.Card c : s.picks) {
            if (c.land()) { take(s, r, c); continue; }
            if (c.info.permanent() && c.pile().equals("ramp") || !c.info.permanent() && c.pile().equals("ramp") && c.hay.contains("earch your library")) {
                int m = makes(s, c);
                for (int i = 0; i < 5; i++) if ((m & 1 << i) != 0) r.sources[i] += 0.5;
            }
        }
        List<BuilderPool.Card> can = new ArrayList<>();
        for (int i = s.pool.nextSetBit(0); i >= 0; i = s.pool.nextSetBit(i + 1)) {
            BuilderPool.Card c = s.all.get(i);
            if (c.land() && !s.in.get(i) && !s.banned.contains(i)) can.add(c);
        }
        int least = Math.min(BASICS[s.colours], s.lands);
        if (DeckBuilder.is(s, "landfall")) least += s.colours >= 3 ? 1 : 2;
        while (r.total < s.lands) {
            BuilderPool.Card best = null;
            double top = basicWorth(s, r);
            if (s.lands - r.total > least - r.basics) for (BuilderPool.Card c : can) {
                if (r.lands.contains(c) || !allowed(s, r, c)) continue;
                double v = worth(s, r, c);
                if (v > top) { top = v; best = c; }
            }
            if (best == null) best = basic(s, r);
            take(s, r, best);
        }
        r.lands.sort(Comparator.comparing((BuilderPool.Card c) -> c.basic));
        return r;
    }

    /** One more land for a deck that is there already: the one it needs most, often a basic. */
    static BuilderPool.Card next(DeckBuilder.State s, Result r) {
        need(s, r);
        BuilderPool.Card best = null;
        double top = basicWorth(s, r), left = DeckBuilder.left(s);
        for (int i = s.pool.nextSetBit(0); i >= 0; i = s.pool.nextSetBit(i + 1)) {
            BuilderPool.Card c = s.all.get(i);
            if (!c.land() || s.in.get(i) || s.banned.contains(i) || r.lands.contains(c) || !allowed(s, r, c) || !DeckBuilder.affordable(s, c, left)) continue;
            double v = worth(s, r, c);
            if (v > top) { top = v; best = c; }
        }
        return best != null ? best : basic(s, r);
    }

    static void take(DeckBuilder.State s, Result r, BuilderPool.Card c) {
        if (c.basic) { r.copies.merge(c, 1, Integer::sum); r.basics++; }
        if (!r.lands.contains(c)) r.lands.add(c);
        r.total++;
        int m = makes(s, c);
        for (int i = 0; i < 5; i++) if ((m & 1 << i) != 0) r.sources[i]++;
        if (!c.basic && tapped(c)) r.tapped++;
        if (!c.basic && utility(s, m)) r.utility++;
    }

    static void drop(DeckBuilder.State s, Result r, BuilderPool.Card c, boolean all) {
        int n = all ? r.count(c) : 1, m = makes(s, c);
        if (c.basic) { r.basics -= n; if (r.count(c) > n) r.copies.put(c, r.count(c) - n); else { r.copies.remove(c); r.lands.remove(c); } }
        else r.lands.remove(c);
        r.total -= n;
        for (int i = 0; i < 5; i++) if ((m & 1 << i) != 0) r.sources[i] -= n;
        if (!c.basic && tapped(c)) r.tapped--;
        if (!c.basic && utility(s, m)) r.utility--;
    }

    /** The land a deck misses least (null = none left that may go). */
    static BuilderPool.Card weakest(DeckBuilder.State s, Result r) {
        need(s, r);
        BuilderPool.Card worst = null;
        double least = Double.MAX_VALUE;
        for (BuilderPool.Card c : new ArrayList<>(r.lands)) {
            if (s.pinned.contains(c.id)) continue;
            drop(s, r, c, false);
            double v = worth(s, r, c) + (c.basic ? 0.24 : 0);
            take(s, r, c);
            if (v < least) { least = v; worst = c; }
        }
        return worst;
    }

    private static boolean utility(DeckBuilder.State s, int makes) { return Integer.bitCount(makes) < Math.min(2, Math.max(1, s.colours)) || s.colours == 1; }

    /** Bracket, combos and how many lands of a kind fit. */
    private static boolean allowed(DeckBuilder.State s, Result r, BuilderPool.Card c) {
        int m = makes(s, c);
        if (utility(s, m) && r.utility >= UTILITY[s.colours]) return false;
        if (c.info.printed() > 0 && r.lands.stream().filter(x -> x.info.printed() > 0).count() >= 3) return false;   // spells with a land on the back: a few
        int gc = 0, fast = 0;
        for (BuilderPool.Card x : r.lands) if (!s.in.get(x.id)) { if (s.gameChanger(x)) gc++; if (s.fasts.get(x.id)) fast++; }
        if (s.gameChanger(c) && s.gc + gc >= BracketAnalyzer.gcLimit(s.req.bracket)) return false;
        if (s.fasts.get(c.id) && s.fast + fast >= BracketAnalyzer.fastLimit(s.req.bracket)) return false;
        if (s.req.bracket < 4) {
            java.util.BitSet with = s.pairs.get(c.id);
            if (with != null && (with.intersects(s.in) || s.commanders.stream().anyMatch(x -> with.get(x.id)))) return false;
        }
        return s.req.budget == null || s.req.open || s.noBudget || !Double.isNaN(s.price(c));
    }

    /** How short a colour is: 1 = nothing yet, 0 = enough. */
    private static double shortBy(Result r, int i) { return r.need[i] == 0 ? 0 : Math.max(0, 1 - r.sources[i] / r.need[i]); }

    private static double worth(DeckBuilder.State s, Result r, BuilderPool.Card c) {
        double v = 0.9 * s.score[c.id] + 0.35 * Math.sqrt(OptimizerPool.baseline(c.name, s.mask));
        int m = makes(s, c);
        for (int i = 0; i < 5; i++) if ((m & 1 << i) != 0) v += 0.42 * shortBy(r, i);
        if (tapped(c)) v -= r.tapped < 3 ? 0.07 : r.tapped < 5 ? 0.12 : r.tapped < 8 ? 0.2 : 0.35;
        if (utility(s, m) && s.colours >= 2) v -= 0.10 * (s.colours - 1);
        if (m == 0 && s.colours > 0) v -= 0.06;
        double p = s.price(c);
        if (p != 0) {
            if (s.req.owned != null && !s.req.owned.isEmpty()) v -= s.req.open ? 0.5 : 0.12;
            if (s.req.open && !Double.isNaN(p)) v -= Math.min(1.5, 0.08 * p);
            if (Double.isNaN(p)) v -= s.req.bracket <= 2 && ScryfallBulk.hasCards() ? 0.6 : 0.05;   // no price = Tundra and its like
            else if (s.req.budget != null && !s.noBudget) v -= s.lambda * p;
            else if (s.req.bracket <= 2) v -= Math.min(0.6, 0.013 * Math.max(0, p - 3));   // no precon has $30 fetch lands
            else if (s.req.bracket < 5 && p > 10) v -= Math.min(0.5, 0.0035 * (p - 10));
        }
        return v;
    }

    private static double basicWorth(DeckBuilder.State s, Result r) {
        double most = 0;
        for (int i = 0; i < 5; i++) most = Math.max(most, shortBy(r, i));
        return 0.24 + 0.42 * most;
    }

    /** The basic land of the colour that is shortest. */
    private static BuilderPool.Card basic(DeckBuilder.State s, Result r) {
        if (s.mask == 0) return BuilderPool.find("Wastes");
        int best = -1;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 5; i++) if ((s.mask & 1 << i) != 0) {
            double have = r.need[i] == 0 ? 90 + r.sources[i] : r.sources[i] / r.need[i];
            if (have < least) { least = have; best = i; }
        }
        return BuilderPool.find(BASIC[best]);
    }

    /** What each colour should reach: enough for four in five of its cards on the turn they cost (at least 14 for a main colour, 9 for a splash). */
    static void need(DeckBuilder.State s, Result r) {
        List<BuilderPool.Card> cards = new ArrayList<>(s.commanders);
        for (BuilderPool.Card c : s.picks) if (!c.land()) cards.add(c);
        for (int i = 0; i < 5; i++) {
            if ((s.mask & 1 << i) == 0) continue;
            List<Integer> a = new ArrayList<>();
            for (BuilderPool.Card c : cards) if (c.pips[i] > 0) a.add(aim(c.pips[i], Math.max(1, Math.min(c.info.printed(), c.cost()))));
            Collections.sort(a);
            r.need[i] = a.isEmpty() ? 5 : Math.max(a.size() >= 10 ? 14 : 9, Math.min(26, a.get((int) (0.8 * (a.size() - 1)))));
        }
    }

    private static final Pattern TAPPED = Pattern.compile("(?i)\\benters(?: the battlefield)? tapped\\b(?! unless)"), MAY_PAY = Pattern.compile("(?i)you may (?:pay|reveal)[^.]*\\. if you don't|if [^.]*, (?:it|this land) enters tapped|unless");

    private static final Pattern FINDS_TAPPED = Pattern.compile("(?i)search your library for a basic land card, put (?:it|that card) onto the battlefield tapped");

    static boolean tapped(BuilderPool.Card c) { return c.tapped(); }
    static boolean tapped(String hay) { return TAPPED.matcher(hay).find() && !MAY_PAY.matcher(hay).find() || FINDS_TAPPED.matcher(hay).find(); }

    static String why(DeckBuilder.State s, BuilderPool.Card c) {
        int m = makes(s, c);
        if (c.info.printed() > 0) return "A land when you need one, a spell later.";
        String what = c.hay.toLowerCase();
        String also = what.contains("draw") ? " and can draw a card" : what.matches("(?s).*(?:destroy|exile) target.*") ? " and can answer something" : what.contains("can't be blocked") ? " and gets a creature through"
                : what.matches("(?s).*create[^.]*token.*") ? " and makes creatures" : what.contains("proliferate") ? " and adds counters" : what.contains("haste") ? " and gives haste" : what.matches("(?s).*exile [^.]*graveyard.*") ? " and stops graveyard tricks"
                : what.contains("hexproof") || what.contains("indestructible") ? " and protects a creature" : what.contains("scry") || what.contains("surveil") ? " and improves a draw" : what.contains("gain") && what.contains("life") ? " and gains you some life" : "";
        if (c.basic) return m == 0 ? "A basic land: it always works." : "A basic land for " + BuilderWords.colours(m) + ": never tapped, never destroyed by land hate.";
        if (m == 0) return "Makes colorless mana" + also + ".";
        if (Integer.bitCount(m) == s.colours && s.colours >= 3) return "Makes every color of your deck" + also + ".";
        List<String> l = new ArrayList<>(Arrays.asList(BuilderWords.colours(m).split(", | and ")));
        String or = l.size() == 1 ? l.get(0) : String.join(", ", l.subList(0, l.size() - 1)) + " or " + l.get(l.size() - 1);
        return (what.contains("search your library") ? "Finds a land for " : "Makes ") + or + also + ".";
    }
}
