// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.card.CardRules;
import forge.deck.Deck;
import forge.deck.DeckFormat;
import forge.deck.DeckSection;
import forge.model.FModel;

/**
 * Deck Builder: a legal, playable 100-card Commander deck from ZERO (Optimizer / OptimizerPlan improve a deck that exists). No network.
 *
 *   build(Req) -> the answer of POST /api/builder/build (docs/APP-API.md "Deck Builder").
 *
 * How a deck is made (all numbers are Proliferate's own estimates; the bench BuilderBench measures the result):
 *   1. pool: every card of BuilderPool inside the colours, minus banned / refused / what the bracket forbids / (budget 0) what isn't owned
 *   2. a score per card, 0-1 (score()): how often decks with this commander and with commanders like it play it, whether it is on plan
 *      for the style, whether it does what the commander's text asks for, how popular it is; minus cost, colour strain, price
 *   3. slots: how many ramp / draw / removal / wipe / protection cards, from the style's bands, less what the commander does itself;
 *      a number the player set is met exactly
 *   4. packages: what this style needs to work (makers AND payoffs, sacrifice outlets AND things to sacrifice ...), finishers,
 *      answers to artifacts and enchantments, creatures to block with, cheap plays
 *   5. cards are taken one by one, always the one that adds the most now (its score + the needs it fills); then every card has to
 *      defend its place twice against the best card left out
 *   6. lands last, from what the chosen cards really cost (LandBuilder); cards those lands can't pay for go out again
 *   7. checks: the game's own legality check, the bracket, the budget. A deck that fails is repaired or not shown at all.
 * The same wishes always give the same deck; "version" 1, 2, ... gives others.
 */
final class DeckBuilder {
    private DeckBuilder() {}

    static final List<String> PILES = List.of("ramp", "draw", "removal", "wipes", "protection");
    static final Map<String, String> PILE_LABEL = Map.of("lands", "Lands", "ramp", "Ramp", "draw", "Card draw", "removal", "Removal", "wipes", "Board wipes", "protection", "Protection", "win", "Finishers", "plan", "The plan");

    /** What the player asks for. */
    static final class Req {
        List<String> commanders = new ArrayList<>();
        String style, style2, tribe, name;
        int bracket = 2, version;               // bracket: raised when the commander alone needs more (asked = what the player said)
        int asked;                              // 0 = the same as bracket
        BuilderOwned mine;                      // My Collection: where every copy lies (owned holds its counts); null = not asked for
        java.util.function.BooleanSupplier stop;   // true = nobody waits for this deck any more
        boolean open;                           // "only my cards" didn't make 100: the rest may be cards to buy
        Double budget;                          // null = no limit, 0 = only my cards
        Double cap;                             // the most one card to buy may cost; null = no limit
        boolean noGc;                           // no Game Changers, whatever the bracket allows
        Map<String, Integer> slots = new HashMap<>();   // "lands", "ramp", "draw", "removal" (wipes are part of it), "wipes", "protection"
        Map<String, Integer> owned;             // lower-case name -> free copies; null = no collection
        List<String> keep = new ArrayList<>(), never = new ArrayList<>();
        BracketAnalyzer.Data data;
        /** Only own cards, and they weren't enough: from now on the rest may be bought. false = that was not it. */
        boolean onlyMineOpen() { if (budget == null || budget > 0 || open) return false; open = true; return true; }
    }

    /** "This can't work, because ...": plain words for the player. */
    static final class Cant extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final transient JsonObject more = new JsonObject();
        Cant(String why) { super(why, null, false, false); }
    }

    /** One thing the deck must hold a number of. min = wished number, label for the answer. */
    static final class Pack {
        final String id, label;
        final BitSet cards;
        final int min;
        final double weight;
        int have;
        OptimizerStyles.Style of;               // the plan it belongs to; want, whole: the number and the cards before the player's pool cut them (thin)
        int want;
        BitSet whole;
        Pack(String id, String label, BitSet cards, int min, double weight) { this.id = id; this.label = label; this.cards = cards; this.min = min; this.weight = weight; }
    }

    /** One build in progress. */
    static final class State {
        Req req;
        List<BuilderPool.Card> all, commanders = new ArrayList<>();
        /**
         * May this deck hold the card? The same check as the Deck Lab's (DeckCheck): a "Rulebreaker" commander lets some cards of other
         * colours in (Maular: any creature of 7 mana and more). The builder itself picks only what the deck's lands can pay for; these cards
         * come in when the player asks for them.
         */
        boolean allows(BuilderPool.Card c) {
            if ((c.mask & ~mask) == 0) return true;
            for (BuilderPool.Card l : commanders) if (l.rules.getDeckRules() != null) return DeckCheck.inIdentity(c.rules, mask, commanders.stream().map(x -> x.rules).toList());
            return false;
        }
        java.util.function.Predicate<CardRules> barred = c -> false;   // what the commander itself forbids to cast (Nikya: noncreature spells)
        int mask, colours, size;                // size = 99, or 98 with two commanders
        OptimizerStyles.Style style, style2;
        String tribe, styleWhy;
        BuilderPool.Wants wants;
        BuilderPool.Near like, styled;
        BitSet pool = new BitSet(), plan = new BitSet(), text = new BitSet();
        double[] score;                         // static score per card id
        double lambda;                          // score per dollar for cards to buy
        Map<String, Integer> target = new LinkedHashMap<>(), low = new HashMap<>(), high = new HashMap<>();
        Set<String> locked = new HashSet<>();
        Map<String, String> slotNote = new HashMap<>();
        List<Pack> packs = new ArrayList<>();
        int lands;
        boolean landsLocked;
        Map<String, Set<String>> combos;
        final BitSet firsts = new BitSet();                 // Sol Ring, Arcane Signet: in before the choosing starts (staples)
        BitSet gcs = new BitSet(), fasts = new BitSet();    // Game Changers, and those that are fast mana
        Map<Integer, BitSet> pairs = new HashMap<>();       // card -> the cards it makes a two-card combo with
        Set<Integer> pinned = new LinkedHashSet<>(), banned = new HashSet<>();
        // the deck so far
        List<BuilderPool.Card> picks = new ArrayList<>();
        final Map<String, Boolean> there = new java.util.concurrent.ConcurrentHashMap<>();   // BuilderReasons.there
        BitSet in = new BitSet();
        Map<String, Integer> pile = new HashMap<>();
        int[] curve = new int[8];
        int gc, fast, tutors, nonland, costSum, ones;
        double aimCost = 3;
        boolean quick;                          // looking for the price level: one round of improving is enough
        int[] around;                           // per BuilderPool.asks(): how many cards in the deck give it
        List<BuilderPool.Card> begun = List.of();   // the player's own cards when he brings a good part of a deck
        double spent;
        boolean noBudget;                       // a budget was asked for, but there are no prices
        int lands0;                             // the number of lands the player set
        LandBuilder.Result base;
        final List<String> notes = new ArrayList<>(), changed = new ArrayList<>();   // changed: what is different from the wish, and why
        boolean relaxed;
        List<BuilderPool.Card> shortlist;       // kept for instead()

        int bracket() { return req.bracket; }
        boolean onlyMine() { return req.budget != null && req.budget <= 0; }
        boolean owns(BuilderPool.Card c) { return req.owned != null && req.owned.getOrDefault(BuilderPool.key(c.name), 0) > 0 || c.basic; }
        double price(BuilderPool.Card c) {      // what it costs to have it: 0 = owned, NaN = no price known
            if (owns(c)) return 0;
            Double p = prices[c.id] == 0 ? null : prices[c.id];
            if (p == null) {
                OptimizerPrices.Quote q = OptimizerPrices.quote(c.name);
                p = q == null || q.usd() == null ? Double.NaN : Math.max(0.01, q.usd());
                prices[c.id] = p;
            }
            return p;
        }
        double[] prices;
        String cmdName() { return shortName(commanders.get(0).name); }
        int count(String p) { return pile.getOrDefault(p, 0); }
        boolean gameChanger(BuilderPool.Card c) { return gcs.get(c.id); }
    }

    /** "Meren of Clan Nel Toth" -> "Meren", "Krenko, Mob Boss" -> "Krenko", "Lord of Tresserhorn" stays. */
    static String shortName(String n) {
        if (n.contains(" // ")) n = n.substring(0, n.indexOf(" // "));
        if (n.contains(",")) return n.substring(0, n.indexOf(','));
        String s = n.replaceFirst(" (?:of|the) .*", "");
        return s.matches("(?i)(?:lord|queen|king|child|keeper|master|mistress|eye|hand|heart|soul|spirit|avatar|champion|guardian|scion|voice|prince|princess|light|mother|father|sword|the)") ? n : s;
    }

    static boolean named(Map<String, String> m, String name) {
        String n = BracketAnalyzer.norm(name);
        return m.containsKey(n) || n.contains(" // ") && m.containsKey(n.substring(0, n.indexOf(" // ")));
    }

    private static Pattern p(String re) { return Pattern.compile(re, Pattern.CASE_INSENSITIVE); }

    // ------------------------------------------------------------------ the whole job

    /** The answer for the page: the deck, or {"ok":false,"cant":true,"error":"..."} in plain words. */
    static JsonObject build(Req req) {
        long t0 = System.nanoTime();
        try {
            State s = solve(req);
            JsonObject o = BuilderAnswer.of(s);
            o.addProperty("ms", (System.nanoTime() - t0) / 1_000_000);
            return o;
        } catch (Cant c) {
            JsonObject o = AppServer.error(c.getMessage());
            o.addProperty("cant", true);
            if (c.more != null) for (Map.Entry<String, com.google.gson.JsonElement> e : c.more.entrySet()) o.add(e.getKey(), e.getValue());
            return o;
        }
    }

    /**
     * Always a deck when the commander is one: a wish that can't be met is met as closely as possible, and State.changed says what is
     * different. Only a commander that isn't one, or words nobody understands, are refused.
     */
    static State solve(Req req) {
        if (req.asked == 0) req.asked = req.bracket;
        State s;
        try { s = attempt(req); }
        catch (TooFew few) {
            if (req.budget == null || req.budget > 0) throw few;
            req.open = true;      // "only my cards", but they aren't enough: the rest is marked as to buy
            s = attempt(req);
        }
        if (req.open) {
            int own = 0;
            double cost = 0;
            for (BuilderPool.Card c : s.commanders) if (s.owns(c)) own++; else if (!Double.isNaN(s.price(c))) cost += s.price(c);
            for (BuilderPool.Card c : main(s)) if (s.owns(c)) own += s.base.count(c); else if (!Double.isNaN(s.price(c))) cost += s.price(c);
            s.changed.add(0, (req.owned == null || req.owned.isEmpty() ? "Your collection is still empty, so only the basic lands count as yours; the other " + (100 - own) + " cards"
                    : "Your own cards fill " + own + " of the 100 places for this commander; the other " + (100 - own) + " cards") + " are ones to get" + (cost > 0 ? " (about " + BuilderWords.money(cost) + ")" : "") + ".");
        }
        else if (s.onlyMine()) for (BuilderPool.Card c : s.commanders) if (!s.owns(c))
            s.changed.add("You don't own " + c.name + " yet, so your commander is a card to get" + (Double.isNaN(s.price(c)) ? "" : " (about " + BuilderWords.money(s.price(c)) + ")") + "; the rest is yours.");
        if (!req.open && s.onlyMine()) {
            List<String> l = new ArrayList<>();
            for (BuilderPool.Card c : main(s)) if (!s.owns(c)) l.add(c.name);
            if (!l.isEmpty()) s.changed.add(short3(l) + (l.size() == 1 ? " isn't" : " aren't") + " among your free cards, but you wanted to keep " + (l.size() == 1 ? "it, so it is a card" : "them, so they are cards") + " to get.");
        }
        for (String p : PILES) if (s.locked.contains(p) && s.count(p) < s.target.get(p) && !(p.equals("wipes") && s.locked.contains("removal")))
            s.changed.add("The deck has " + (s.count(p) + (p.equals("removal") ? s.count("wipes") : 0)) + " cards in \"" + PILE_LABEL.get(p) + "\", not " + (s.target.get(p) + (p.equals("removal") ? s.target.get("wipes") : 0)) + ": there were no more that fit next to everything else you asked for.");
        if (s.landsLocked && s.base.total != s.lands0) s.changed.add("The deck has " + s.base.total + " lands, not " + s.lands0 + ": there weren't enough other cards that fit your wishes.");
        return s;
    }

    /** Names for a sentence: at most four, else three "and 5 more". */
    private static String short3(List<String> l) { return l.size() <= 4 ? BuilderPool.words(l) : String.join(", ", l.subList(0, 3)) + " and " + (l.size() - 3) + " more"; }

    /** The page asked for something else meanwhile. */
    static final class Stopped extends RuntimeException {
        private static final long serialVersionUID = 1L;
        Stopped() { super("stopped", null, false, false); }
    }
    private static void waiting(State s) { if (s.req.stop != null && s.req.stop.getAsBoolean()) throw new Stopped(); }

    /** Not enough cards for 100. */
    private static final class TooFew extends RuntimeException {
        private static final long serialVersionUID = 1L;
        TooFew() { super("too few cards", null, false, false); }
    }

    private static State attempt(Req req) {
        State s = setup(req);
        if (req.style == null && req.style2 == null && s.begun.isEmpty() && s.style.id().equals(OptimizerStyles.GOOD)) {
            // nothing in the commander's text says it: then look at what the best cards for it turn out to be
            State t = again(s);
            t.quick = true;
            finish(t);
            OptimizerStyles.Style is = turnedOut(t);
            if (is != null) s = setup(req, is);
        }
        if (s.noBudget || req.budget == null || req.budget <= 0) return checked(s, 0, 0);
        // a budget: the dearer the money (lambda), the cheaper the deck; the best deck that fits
        double cmd = 0;
        for (BuilderPool.Card c : s.commanders) if (!Double.isNaN(s.price(c))) cmd += s.price(c);
        else s.notes.add("I have no price for " + c.name + " yet, so your budget is for the other 99 cards.");
        if (cmd > req.budget) {
            s.changed.add(names(s.commanders) + (s.commanders.size() == 1 ? " alone costs" : " together cost") + " about " + BuilderWords.money(cmd) + ", more than your budget of " + BuilderWords.money(req.budget) + ", so I kept the other cards as cheap as makes sense.");
            return checked(s, 0.5, cmd);
        }
        if (cmd > 0.5 * req.budget) s.changed.add(names(s.commanders) + (s.commanders.size() == 1 ? " alone costs" : " together cost") + " about " + BuilderWords.money(cmd) + " of your " + BuilderWords.money(req.budget) + ", so there was little left for the other cards.");
        State best = null;
        double lo = 0, hi = 0.02;
        for (int i = 0; i < 11; i++) {   // on until the money is really used: a commander that eats half of it, or $25, needs more steps than six
            State t = again(s);
            t.quick = true;
            t.lambda = i == 0 ? 0.0004 : best == null ? hi : lo > 0 && hi > 3 * lo ? Math.sqrt(lo * hi) : (lo + hi) / 2;
            finish(t);
            if (t.spent + cmd <= req.budget + 0.001) { best = t; hi = t.lambda; if (i == 0 || hi - lo < 0.0004 || t.spent > (i < 6 ? 0.88 : 0.8) * (req.budget - cmd)) break; }
            else { lo = t.lambda; if (best == null) hi = Math.min(6, Math.max(t.lambda * 4, 0.01)); }
        }
        if (best != null) {   // the price level is found: once more with full care
            State t = checked(s, best.lambda, cmd);
            for (double more : new double[] { 1.06, 1.15 }) if (t.spent + cmd > req.budget + 0.001) t = checked(s, best.lambda * more + 0.0005, cmd);
            return t.spent + cmd <= req.budget + 0.001 ? t : checked(s, best.lambda * 1.3 + 0.002, cmd);
        }
        State t = checked(s, 40, cmd);
        if (t.spent + cmd > req.budget + 0.001)
            t.changed.add("This deck costs about " + BuilderWords.money(t.spent + cmd) + ", not " + BuilderWords.money(req.budget) + ": it is the cheapest playable one I found" + (s.pinned.isEmpty() ? "." : " with the cards you want to keep."));
        return t;
    }

    /** The same wishes, an empty deck (the scores are shared). */
    private static State again(State s) {
        State t = new State();
        t.req = s.req; t.all = s.all; t.commanders = s.commanders; t.barred = s.barred; t.mask = s.mask; t.colours = s.colours; t.size = s.size;
        t.style = s.style; t.style2 = s.style2; t.tribe = s.tribe; t.styleWhy = s.styleWhy; t.wants = s.wants; t.like = s.like; t.styled = s.styled;
        t.pool = s.pool; t.plan = s.plan; t.text = s.text; t.score = s.score; t.prices = s.prices; t.target.putAll(s.target); t.low.putAll(s.low); t.high.putAll(s.high);
        t.locked = s.locked; t.slotNote.putAll(s.slotNote); t.landsLocked = s.landsLocked; t.lands = s.lands; t.combos = s.combos; t.gcs = s.gcs; t.fasts = s.fasts; t.pairs = s.pairs; t.pinned = s.pinned; t.begun = s.begun;
        t.banned.addAll(s.banned);
        for (BuilderPool.Card c : s.commanders) { if (s.gameChanger(c)) t.gc++; if (s.fasts.get(c.id)) t.fast++; }   // a commander can be a Game Changer itself
        t.notes.addAll(s.notes); t.changed.addAll(s.changed); t.noBudget = s.noBudget; t.lands0 = s.lands0;
        for (Pack p : s.packs) { Pack x = new Pack(p.id, p.label, p.cards, p.min, p.weight); x.of = p.of; x.want = p.want; x.whole = p.whole; t.packs.add(x); }
        return t;
    }

    // ------------------------------------------------------------------ 1-4: wishes -> pool, scores, slots, packages

    /** The plan most of these cards share although nobody asked for it, or null when they are really just good cards. */
    private static OptimizerStyles.Style turnedOut(State s) {
        OptimizerStyles.Style best = null;
        double most = 0.14;
        for (OptimizerStyles.Style x : BuilderStyles.ALL) {
            if (List.of(OptimizerStyles.GOOD, OptimizerStyles.TRIBAL, "control", "combo", "stax", "tempo", "flash", "draw", "bigmana", "legends", "walkers", "artifacts").contains(x.id())) continue;
            BitSet on = BuilderPool.onPlan(x, null, Set.of());
            double n = 0, all = 0;
            for (BuilderPool.Card c : s.picks) if (!c.land()) { all++; if (on.get(c.id)) n++; }
            double share = n / Math.max(1, all), more = share - 1.3 * and(on, s.pool).cardinality() / Math.max(1, s.pool.cardinality());
            if (share >= 0.8 * x.share() && more > most) { most = more; best = x; }
        }
        return best;
    }

    static State setup(Req req) { return setup(req, null); }

    private static State setup(Req req, OptimizerStyles.Style found) {
        State s = new State();
        s.req = req;
        if (req.mine != null) s.changed.addAll(req.mine.changed);
        s.all = BuilderPool.cards();
        s.prices = new double[s.all.size()];
        for (BuilderPool.Card c : s.all) if (named(req.data.gameChangers, c.name)) { s.gcs.set(c.id); if (req.data.isFastMana(c.name)) s.fasts.set(c.id); }
        commanders(s);
        s.combos = BuilderPool.combos(req.data);
        for (Map.Entry<String, Set<String>> e : s.combos.entrySet()) {
            BuilderPool.Card a = BuilderPool.find(e.getKey());
            if (a == null) continue;
            BitSet b = s.pairs.computeIfAbsent(a.id, x -> new BitSet());
            for (String n : e.getValue()) { BuilderPool.Card c = BuilderPool.find(n); if (c != null) b.set(c.id); }
        }
        s.wants = BuilderPool.wants(rules(s.commanders));
        s.barred = barred(rules(s.commanders));
        List<BuilderPool.Card> begun = new ArrayList<>();
        for (String n : req.keep) { BuilderPool.Card c = BuilderPool.find(n); if (c != null && !c.land() && !s.commanders.contains(c)) begun.add(c); }
        if (begun.size() >= 15) s.begun = begun;
        if (found != null) { s.style = found; s.styleWhy = "Most of the best cards for " + s.cmdName() + " play this way."; }
        style(s);
        pool(s);
        slots(s);
        packs(s);
        pins(s);
        score(s);
        return s;
    }

    static List<CardRules> rules(List<BuilderPool.Card> l) { List<CardRules> r = new ArrayList<>(); for (BuilderPool.Card c : l) r.add(c.rules); return r; }

    private static void commanders(State s) {
        if (s.req.commanders.isEmpty()) throw new Cant("Choose a commander first, or let me suggest one.");
        if (s.req.commanders.size() > 2) throw new Cant("A deck has one commander, or two that are partners.");
        for (String n : s.req.commanders) {
            BuilderPool.Card c = BuilderPool.find(n);
            if (c == null) {
                forge.item.PaperCard pc = BuilderPool.printed(n);
                if (pc == null) throw new Cant("I don't know a card called \"" + n + "\".");
                forge.game.GameFormat f = FModel.getFormats().get("Commander");
                throw new Cant(pc.getName() + (f != null && f.getBannedCardNames().contains(pc.getName()) ? " is banned in Commander." : " can't be played in a paper Commander deck."));
            }
            if (!DeckFormat.Commander.isLegalCommander(c.rules)) throw new Cant(c.name + " can't be a commander: it has to be a legendary creature, or say that it can be your commander.");
            if (s.commanders.contains(c)) throw new Cant("Your two commanders have to be different cards.");
            s.commanders.add(c);
            s.mask |= c.mask;
        }
        if (s.commanders.size() == 2 && !s.commanders.get(0).rules.canBePartnerCommanders(s.commanders.get(1).rules) && !s.commanders.get(1).rules.canBePartnerCommanders(s.commanders.get(0).rules))
            throw new Cant(s.commanders.get(0).name + " and " + s.commanders.get(1).name + " can't lead a deck together: they aren't partners.");
        if (s.commanders.size() == 1 && s.commanders.get(0).rules.canBeBackground())
            throw new Cant(s.commanders.get(0).name + " is a Background: it needs a commander that says \"Choose a Background\".");
        s.colours = Integer.bitCount(s.mask);
        s.size = 100 - s.commanders.size();
        // the commander itself may ask for more than the bracket gives
        JsonObject b = BracketAnalyzer.analyze(bracketCards(s, List.of()), s.req.data);
        int now = b.get("bracket").getAsInt();
        s.req.bracket = Math.max(now, s.req.bracket);
        if (now > s.req.asked && s.req.asked > 0) s.changed.add("This is a Bracket " + now + " deck, not " + s.req.asked + ", because " + BuilderWords.reason(b, Math.max(2, s.req.asked)) + ", and it leads the deck.");
        for (BuilderPool.Card c : s.commanders) { if (s.gameChanger(c)) s.gc++; if (s.fasts.get(c.id)) s.fast++; }
    }

    static String names(List<BuilderPool.Card> l) { List<String> n = new ArrayList<>(); for (BuilderPool.Card c : l) n.add(c.name); return BuilderPool.words(n); }

    /** The style: the player's, or the one that suits the commander best. */
    private static void style(State s) {
        Req q = s.req;
        if (q.tribe != null && !q.tribe.isBlank()) {
            s.tribe = type(q.tribe);
            if (s.tribe == null) throw new Cant("I don't know the creature type \"" + q.tribe + "\".");
            if (q.style == null) q.style = OptimizerStyles.TRIBAL;
            else if (!q.style.equalsIgnoreCase(OptimizerStyles.TRIBAL) && q.style2 == null) { q.style2 = q.style; q.style = OptimizerStyles.TRIBAL; }   // Vampires + Lifegain: both
        }
        if (q.style != null) {
            s.style = BuilderStyles.byId(q.style);
            if (s.style == null) throw new Cant("I don't know the style \"" + q.style + "\".");
        }
        List<Suits> suits = suits(s.commanders, s.wants);
        if (s.style == null && !s.begun.isEmpty()) {   // the cards that are already there show the plan
            Suits best = null;
            for (Suits x : suits) {
                String t = x.style().id().equals(OptimizerStyles.TRIBAL) ? tribeIn(s.begun) : null;
                double more = 0;
                if (!x.style().id().equals(OptimizerStyles.GOOD) && !(x.style().id().equals(OptimizerStyles.TRIBAL) && t == null)) {
                    BitSet on = BuilderPool.onPlan(x.style(), t, Set.of());
                    int n = 0;
                    for (BuilderPool.Card c : s.begun) if (on.get(c.id)) n++;
                    more = 1.3 * Math.max(-0.2, Math.min(0.6, n / (double) s.begun.size() - 1.5 * on.cardinality() / s.all.size()));
                }
                Suits y = new Suits(x.style(), 0.7 * x.fit() + more, "The cards you have so far point that way.");
                if (best == null || y.fit() > best.fit()) best = y;
            }
            s.style = best.style();
            s.styleWhy = best.why();
            if (s.style.id().equals(OptimizerStyles.TRIBAL)) s.tribe = tribeIn(s.begun);
        }
        if (s.style == null) {
            Suits best = suits.get(0);
            s.style = best.style();
            s.styleWhy = best.why();
            // a commander that asks for two things gets both: Warriors AND extra attacks
            if (suits.get(1).fit() >= 0.8 && !suits.get(1).style().id().equals(OptimizerStyles.TRIBAL) && !s.style.id().equals(OptimizerStyles.GOOD)) s.style2 = suits.get(1).style();
        }
        if (q.style2 != null) s.style2 = BuilderStyles.byId(q.style2);
        if (s.style2 == s.style) s.style2 = null;
        if (s.tribe == null && (is(s, OptimizerStyles.TRIBAL))) {
            s.tribe = tribeOf(s.commanders, s.wants, s.mask);
            if (s.tribe == null) {   // then the style that suits the commander best
                OptimizerStyles.Style other = suits.get(suits.get(0).style().id().equals(OptimizerStyles.TRIBAL) ? 1 : 0).style();
                if (s.style.id().equals(OptimizerStyles.TRIBAL)) s.style = s.style2 != null ? s.style2 : other;
                s.style2 = null;
                s.changed.add("The deck is \"" + s.style.label() + "\" and not Tribal: " + s.cmdName() + " has no creature type that enough cards support. Choose a type (Elf, Dragon ...) if you want one.");
            }
        }
        if (s.style.id().equals(OptimizerStyles.COMBO) && q.bracket < 4)
            s.notes.add("Two-card combos start at Bracket 4, so this deck is built around " + s.cmdName() + "'s engine without them.");
    }

    /** "vampires", "Elves", "elf" -> the creature type, or null. */
    static String type(String word) {
        if (word == null || word.isBlank()) return null;
        String t = Character.toUpperCase(word.trim().charAt(0)) + word.trim().substring(1);
        for (String x : new String[] { t, t.endsWith("ves") ? t.substring(0, t.length() - 3) + "f" : t, t.endsWith("ies") ? t.substring(0, t.length() - 3) + "y" : t, t.endsWith("es") ? t.substring(0, t.length() - 2) : t, t.endsWith("s") ? t.substring(0, t.length() - 1) : t, t.endsWith("men") ? t.substring(0, t.length() - 2) + "an" : t })
            if (BuilderPool.isType(x)) return x;
        return null;
    }

    /** The creature type at least a fifth of these cards share, or null. */
    private static String tribeIn(List<BuilderPool.Card> cards) {
        Map<String, Integer> n = new java.util.TreeMap<>();
        for (BuilderPool.Card c : cards) for (String t : c.rules.getType().getCreatureTypes()) n.merge(t, 1, Integer::sum);
        String best = null;
        for (Map.Entry<String, Integer> e : n.entrySet()) if (e.getValue() >= cards.size() / 5.0 && (best == null || e.getValue() > n.get(best)) && (!e.getKey().equals("Human") || e.getValue() >= cards.size() / 3.0)) best = e.getKey();
        return best;
    }

    static boolean is(State s, String style) { return s.style.id().equals(style) || s.style2 != null && s.style2.id().equals(style); }

    /** How well a style suits a commander (higher = better), and why in a few words. */
    record Suits(OptimizerStyles.Style style, double fit, String why) {}

    static List<Suits> suits(List<BuilderPool.Card> commanders, BuilderPool.Wants w) {
        List<Suits> out = new ArrayList<>();
        int mask = 0;
        for (BuilderPool.Card c : commanders) mask |= c.mask;
        String who = shortName(commanders.get(0).name);
        // a cheap fighter with nothing but keywords (first strike, menace, trample) is there to carry weapons
        boolean bare = commanders.size() == 1 && commanders.get(0).info.printed() <= 3 && w.text.replaceAll("(?i)\\b(?:partner|friends forever)\\b", "").isBlank();
        for (OptimizerStyles.Style st : BuilderStyles.ALL) {
            boolean says = BuilderStyles.asks(st, w.text) || st.id().equals("voltron") && bare;
            double fit;
            String why;
            if (st.id().equals(OptimizerStyles.GOOD)) { fit = 0.5; why = "A balanced deck of strong cards fits " + who + " best."; }
            else if (st.id().equals(OptimizerStyles.TRIBAL)) {
                String t = tribeOf(commanders, w, mask);
                boolean named = t != null && w.tribes.containsAll(BuilderPool.both(t));
                double stands = 0;
                if (named) for (BuilderPool.Card c : commanders) { double x = -1; for (String one : BuilderPool.both(t)) x = Math.max(x, BuilderPool.stands(c.name, st, one)); stands = Math.max(stands, x < 0 ? 0.6 : x); }
                fit = !named ? 0.1 : (w.tribes.size() >= 3 ? 0.35 : 0.65) + 0.6 * stands;
                why = named ? who + "'s own text helps " + many(t) + "." : "";
            } else {
                double stands = -1;
                for (BuilderPool.Card c : commanders) stands = Math.max(stands, BuilderPool.stands(c.name, st, null));
                fit = (says ? 0.35 + 0.35 * BuilderPool.rare(st) : 0) + (stands < 0 ? (says ? 0.35 : 0) : (says ? 0.65 : 0.5) * stands);
                if (List.of("control", "combo", "stax", "tempo").contains(st.id())) fit -= 0.15;   // their cards are in nearly every deck
                if (st.id().equals("recursion") || st.id().equals("gravehate")) fit -= st.id().equals("recursion") ? 0.2 : 0.4;       // many commanders do a little of it beside their real plan
                if (st.id().equals("artifacts") && mask == 0) fit += 0.55;   // colourless cards are mostly artifacts
                why = bare && says ? who + " is cheap and has nothing but fighting words: made to carry weapons." : says ? who + "'s own text supports it." : "Decks with " + who + " usually play this way.";
            }
            out.add(new Suits(st, fit, why));
        }
        // a clause that slows the others never outranks the one that helps you
        for (int i = 0; i < out.size(); i++) if (out.get(i).style().id().equals("stax") && BuilderStyles.asks(out.get(i).style(), w.text))
            for (Suits x : List.copyOf(out)) if (x != out.get(i) && !x.style().id().equals("control") && !x.style().id().equals(OptimizerStyles.GOOD) && BuilderStyles.asks(x.style(), w.text) && x.fit() <= out.get(i).fit())
                out.set(i, new Suits(out.get(i).style(), x.fit() - 0.01, out.get(i).why()));
        out.sort((a, b) -> Double.compare(b.fit(), a.fit()));
        return out;
    }

    /** Creature types that are the same for one and for many, as Magic's own cards write them, and the few with a plural of their own. */
    private static final Set<String> SAME = Set.of("Merfolk", "Eldrazi", "Treefolk", "Moonfolk", "Kithkin", "Myr", "Samurai", "Vedalken", "Kor", "Kirin", "Aetherborn", "Fish", "Jellyfish", "Starfish",
            "Astartes", "Kavu", "Nephilim", "Gith", "Soltari", "Thalakos", "Dauthi", "Viashino", "Naga", "Sheep", "Bison", "Squid", "Kree", "Ferengi", "Surrakar", "Spawn", "Aenar");
    private static final java.util.Map<String, String> OWN = java.util.Map.of("Homunculus", "Homunculi", "Cyclops", "Cyclopes", "Mouse", "Mice", "Ox", "Oxen", "Fungus", "Fungi", "Pegasus", "Pegasi", "Inhuman", "Inhumans", "Primarch", "Primarchs", "Elk", "Elk");
    static String many(String type) { return SAME.contains(type) ? type : OWN.containsKey(type) ? OWN.get(type) : type.contains(" and ") ? many(BuilderPool.both(type).get(0)) + " and " + many(BuilderPool.both(type).get(1)) : type.endsWith("f") ? type.substring(0, type.length() - 1) + "ves" : type.endsWith("man") && !type.equals("Human") && !type.equals("Shaman") ? type.substring(0, type.length() - 2) + "en" : type.matches(".*(?:s|x|ch|sh|Hero)") ? type + "es" : type.endsWith("y") && !type.matches(".*[aeiou]y") ? type.substring(0, type.length() - 1) + "ies" : type + "s"; }

    /** The creature type a tribal deck of this commander would play: one its text names, else its own with the most support. */
    static String tribeOf(List<BuilderPool.Card> commanders, BuilderPool.Wants w, int mask) {
        String best = null;
        double most = 0;
        Set<String> own = new LinkedHashSet<>();
        for (BuilderPool.Card c : commanders) own.addAll(c.rules.getType().getCreatureTypes());
        for (String t : union(w.tribes, own)) {
            int n = 0;
            BitSet b = BuilderPool.tribeCreatures(t);
            for (int i = b.nextSetBit(0); i >= 0; i = b.nextSetBit(i + 1)) if ((BuilderPool.cards().get(i).mask & ~mask) == 0) n++;
            if (n < 20) continue;
            double v = Math.log(n) + (w.tribes.contains(t) ? 5 : 0) + (own.contains(t) ? 1.5 : 0) - (t.equals("Human") && !w.tribes.contains(t) ? 3 : 0);
            if (v > most) { most = v; best = t; }
        }
        // its text names two types: it leads both
        if (best != null && w.tribes.size() == 2 && w.tribes.contains(best)) {
            boolean two = true;
            for (String t : w.tribes) { int n = 0; BitSet b = BuilderPool.tribeCreatures(t); for (int i = b.nextSetBit(0); i >= 0; i = b.nextSetBit(i + 1)) if ((BuilderPool.cards().get(i).mask & ~mask) == 0) n++; two &= n >= 20; }
            if (two) return String.join(" and ", w.tribes);
        }
        return best;
    }

    private static List<String> union(Collection<String> a, Collection<String> b) { Set<String> s = new LinkedHashSet<>(a); s.addAll(b); return new ArrayList<>(s); }

    private static final Pattern BARS = p("(?:^|[\\n.] ?)(?:you|players) can't cast (non)?(\\w+) spells(?=\\.|\\n|$)|(?:^|[\\n.] ?)(non)?(\\w+) spells with (?:mana value (\\d+) or greater|\\{x\\} in their mana costs?) can't be cast");

    /**
     * fb-0378: the cards a deck with these commanders could never cast, by the commanders' own text: Nikya of the Old Ways ("You can't cast
     * noncreature spells"), Codie ("permanent spells"), Gaddock Teeg (noncreature spells of four mana and more, and those with X). Lands are
     * played, not cast. A ban for a moment ("... this turn", "during combat") or for opponents only is none.
     */
    static final java.util.function.Predicate<CardRules> CASTS_ALL = c -> false;
    static java.util.function.Predicate<CardRules> barred(List<CardRules> commanders) {
        java.util.function.Predicate<CardRules> all = CASTS_ALL;
        for (CardRules r : commanders) {
            java.util.regex.Matcher m = BARS.matcher(Optimizer.oracle(r).replaceAll("\\([^)]*\\)", "").replace("\\n", "\n"));
            while (m.find()) {
                boolean plain = m.group(2) != null, not = m.group(plain ? 1 : 3) != null;
                String kind = m.group(plain ? 2 : 4).toLowerCase(Locale.ROOT);
                int from = m.group(5) == null ? 0 : Integer.parseInt(m.group(5));
                boolean x = !plain && m.group(5) == null;
                all = all.or(c -> !c.getType().isLand() && kind(c, kind) != not && c.getManaCost().getCMC() >= from && (!x || c.getManaCost().countX() > 0));
            }
        }
        return all;
    }

    private static boolean kind(CardRules c, String word) {
        return switch (word) {
            case "permanent" -> c.getType().isPermanent();
            case "creature" -> c.getType().isCreature();
            case "artifact" -> c.getType().isArtifact();
            case "enchantment" -> c.getType().isEnchantment();
            case "planeswalker" -> c.getType().isPlaneswalker();
            case "instant" -> c.getType().isInstant();
            case "sorcery" -> c.getType().isSorcery();
            default -> false;
        };
    }

    private static void pool(State s) {
        Req q = s.req;
        Set<Integer> no = new HashSet<>();
        for (String n : q.never) { BuilderPool.Card c = BuilderPool.find(n); if (c != null) no.add(c.id); }
        boolean onlyMine = s.onlyMine() && !q.open;
        if (q.budget != null && q.budget > 0 && !ScryfallBulk.hasCards() && !anyPrice()) {
            s.noBudget = true;
            s.changed.add("I couldn't keep to your budget of " + BuilderWords.money(q.budget) + ", because the card prices aren't loaded yet. Load them and build again.");
        }
        for (BuilderPool.Card c : s.all) {
            if ((c.mask & ~s.mask) != 0 || c.basic || no.contains(c.id) || s.commanders.contains(c)) continue;
            if (s.barred.test(c.rules)) continue;
            if (Optimizer.manyCopies(c.rules) || Optimizer.countsItself(c.rules)) continue;     // one Relentless Rats is nothing
            if (q.bracket < 5 && named(q.data.massLandDenial, c.name)) continue;
            boolean gc = s.gameChanger(c);
            if (gc && (q.noGc || BracketAnalyzer.gcLimit(q.bracket) == 0) || tooDear(s, c)) continue;
            if (s.fasts.get(c.id) && BracketAnalyzer.fastLimit(q.bracket) == 0) continue;
            if (q.bracket < 4 && c.extraTurn()) continue;
            if (onlyMine && !s.owns(c)) continue;
            if (q.budget != null && q.budget > 0 && !s.noBudget) { double p = s.price(c); if (Double.isNaN(p) || p > Math.max(0.35 * q.budget, 1)) continue; }
            s.pool.set(c.id);
        }
    }

    /** Over "the most for one card". A price nobody knows counts as too much, as long as there are prices at all. */
    private static boolean tooDear(State s, BuilderPool.Card c) {
        if (s.req.cap == null || s.owns(c)) return false;
        double p = s.price(c);
        return Double.isNaN(p) ? ScryfallBulk.hasCards() : p > s.req.cap + 0.001;
    }

    /** One more card still fits into the budget. */
    static boolean affordable(State s, BuilderPool.Card c, double left) { double p = s.price(c); return p == 0 || left == Double.MAX_VALUE || !Double.isNaN(p) && p <= left + 0.001; }

    /** What is left of the budget for the deck as it is now; MAX_VALUE = there is none. */
    static double left(State s) {
        if (s.req.budget == null || s.req.budget <= 0 || s.noBudget) return Double.MAX_VALUE;
        double sum = 0;
        for (List<BuilderPool.Card> l : List.of(s.commanders, main(s))) for (BuilderPool.Card x : l) if (!Double.isNaN(s.price(x))) sum += s.price(x);
        return s.req.budget - sum;
    }

    private static boolean anyPrice() { for (String n : List.of("Sol Ring", "Arcane Signet", "Cultivate", "Swords to Plowshares")) if (OptimizerPrices.quote(n) != null) return true; return false; }

    // ------------------------------------------------------------------ slots

    /** What the commander does by itself: "draw", "ramp", "removal" -> 3 again and again, 2 under a condition, 1 once. */
    static Map<String, Integer> jobs(List<BuilderPool.Card> commanders) {
        Map<String, Integer> j = new LinkedHashMap<>();
        for (BuilderPool.Card c : commanders) for (String line : BuilderPool.own(c.rules).split("\n")) {
            String l = line.toLowerCase(Locale.ROOT);
            int kind = l.matches("^when .*\\benters\\b.*") && !l.contains("whenever") ? 1 : l.matches(".*\\b(?:dies|if|unless|second|third|only)\\b.*") ? 2 : 3;
            if (l.matches(".*\\b(?:you (?:may )?|, |: |then |and )draws? (?:a|two|three|four|that many|x|cards?)\\b.*") && !l.matches(".*(?:opponent|that player|each player) draws.*") && !l.contains("draw a card, then discard") && !l.contains("discard a card, then draw")) j.merge("draw", kind, Math::max);
            if (l.matches(".*\\badds? (?:\\{|one|two|three|an additional|x|that much).*") || l.matches(".*create[^.]*treasure.*") || l.matches(".*(?:play an additional land|land card[^.]*onto the battlefield).*") || l.matches(".*spells? you cast [^.]*cost.*less.*")) j.merge("ramp", kind, Math::max);
            if (l.matches(".*(?:destroy|exile) (?:up to one )?target [^.]*(?:creature|permanent|artifact|enchantment).*") && !l.contains("you control") && !l.contains("graveyard") || l.matches(".*damage to (?:any target|target creature|target permanent).*")) j.merge("removal", kind, Math::max);
        }
        return j;
    }

    private static void slots(State s) {
        OptimizerStyles.Style a = s.style, b = s.style2;
        int cost = 0;
        for (BuilderPool.Card c : s.commanders) cost = Math.max(cost, c.info.printed());
        Map<String, Integer> jobs = jobs(s.commanders);
        for (String p : PILES) {
            double[] x = band(a, p), y = b == null ? x : band(b, p);
            double[] w = band(a, "wipes"), v = b == null ? w : band(b, "wipes");
            double lo = (x[0] + y[0]) / 2, mid = (x[1] + y[1]) / 2, hi = (x[2] + y[2]) / 2;
            if (p.equals("removal")) { lo -= (w[0] + v[0]) / 2; mid -= (w[1] + v[1]) / 2; hi -= (w[1] + v[1]) / 2; }   // "removal" here is without the wipes; the slider shows both
            int job = jobs.getOrDefault(p, 0), less = job == 0 ? 0 : cost <= 4 ? (job == 3 ? 3 : job == 2 ? 2 : 1) : job == 3 ? 2 : job == 2 ? 1 : 0;
            int t = (int) Math.round(mid);
            if (less > 0) {
                t = Math.max((int) Math.round(lo), t - less);
                if (t < Math.round(mid)) s.slotNote.put(p, s.cmdName() + (p.equals("draw") ? " already draws cards" : p.equals("ramp") ? " already gives you mana" : " already removes things") + ", so " + t + " instead of " + Math.round(mid) + ".");
            }
            if (p.equals("ramp") && cost >= 6) { t++; s.slotNote.putIfAbsent(p, s.cmdName() + " costs " + cost + ", so one more than usual."); }
            if (p.equals("protection") && (a.id().equals("voltron") || !jobs.isEmpty())) t++;
            // whatever the style or the commander brings along: a deck that never draws, answers or clears anything loses
            int floor = switch (p) { case "draw", "ramp" -> 8; case "removal" -> 7; case "wipes" -> 1; default -> 0; };
            t = Math.max(t, floor);
            lo = Math.max(lo, floor);
            s.low.put(p, Math.min(t, (int) Math.round(lo)));
            s.target.put(p, t);
            s.high.put(p, Math.max(t, (int) Math.round(hi)));
        }
        // what the player set himself: met exactly
        Map<String, Integer> q = s.req.slots;
        for (String p : List.of("ramp", "draw", "protection", "wipes")) if (q.containsKey(p)) lock(s, p, q.get(p));
        if (q.containsKey("removal")) {
            int all = q.get("removal");
            if (q.containsKey("wipes") && q.get("wipes") > all) {
                s.changed.add("Board wipes are part of removal, so your " + q.get("wipes") + " wipes make it " + q.get("wipes") + " removal cards, not " + all + ".");
                all = q.get("wipes");
            }
            if (!q.containsKey("wipes")) { s.target.put("wipes", Math.min(all, s.target.get("wipes"))); lock(s, "wipes", s.target.get("wipes")); }
            lock(s, "removal", all - s.target.get("wipes"));
        }
        s.lands = q.containsKey("lands") ? q.get("lands") : Math.round((a.landsLo() + a.landsHi()) / 2f);
        s.landsLocked = q.containsKey("lands");
        if (s.landsLocked && (s.lands < 20 || s.lands > 60)) {
            int was = s.lands;
            s.lands = was < 20 ? 20 : 60;
            s.changed.add("The deck has " + s.lands + " lands, not " + was + ": with " + (was < 20 ? "fewer you could hardly cast anything" : "more there is no room left for a plan") + " (most decks have 35 to 38).");
        }
        s.lands0 = s.lands;
        int set = s.landsLocked ? s.lands : 30, free = s.size - set;
        for (String p : s.locked) set += s.target.get(p);
        if (set > s.size) {   // more than fits: every number a little lower, by the same share
            int sum = set - (s.landsLocked ? s.lands : 30);
            List<String> now = new ArrayList<>();
            for (String p : PILES) if (s.locked.contains(p)) { int n = s.target.get(p) * free / sum; s.target.put(p, n); s.low.put(p, n); s.high.put(p, n); if (n > 0) now.add(n + " " + PILE_LABEL.get(p).toLowerCase(Locale.ROOT)); }
            s.changed.add("Your numbers add up to " + set + " cards" + (s.landsLocked ? "" : " (with at least 30 lands)") + ", but there are only " + s.size + " places besides the commander, so I lowered them all: " + BuilderPool.words(now) + ".");
        }
    }

    private static void lock(State s, String p, int n) {
        if (n < 0) throw new Cant("A number of cards can't be below zero.");
        s.locked.add(p);
        s.target.put(p, n); s.low.put(p, n); s.high.put(p, n);
        s.slotNote.remove(p);
    }

    /** The style's band for a pile; good stuff has the bundled precons' quartiles. */
    private static double[] band(OptimizerStyles.Style st, String pile) {
        double[] b = st.band(pile.equals("removal") ? "interaction" : pile);
        if (b != null) return b;
        JsonObject base = CurveStats.baseline();
        String key = pile.equals("removal") ? "interaction" : pile;
        if (base != null && base.has("static") && base.getAsJsonObject("static").has(key) && base.getAsJsonObject("static").get(key).isJsonObject()) {
            JsonObject o = base.getAsJsonObject("static").getAsJsonObject(key);
            return new double[] { o.get("p25").getAsDouble(), o.get("median").getAsDouble(), o.get("p75").getAsDouble() };
        }
        return switch (pile) { case "ramp" -> new double[] { 8, 10, 12 }; case "draw" -> new double[] { 6, 8, 11 }; case "removal" -> new double[] { 8, 10, 12 }; case "wipes" -> new double[] { 1, 2, 3 }; default -> new double[] { 2, 4, 6 }; };
    }

    // ------------------------------------------------------------------ packages

    private static final Pattern ANSWERS = p("(?:destroy|exile|return|counter|gain control of|put|shuffle)s? (?:up to \\w+ )?(?:other )?(?:another )?target (?:\\w+, )*(?:\\w+ or )?(?:artifact|enchantment|permanent|nonland permanent|noncreature|spell|nonbasic)|destroy all (?:artifacts|enchantments|nonland)|owner of target (?:nonland )?permanent|destroy target creature or enchantment|each (?:artifact|enchantment|nonland permanent)");
    private static final Pattern CREATURE = p("^[^\\n]*\\bcreature\\b");
    private static final Pattern OVERRUN = p("creatures you control (?:get|gain|have)[^.]*(?:\\+[2-9x]/|trample|double strike|can't be blocked)|additional combat phase|creatures you control get \\+(?:x|[2-9])|(?:double|twice) [^.]*(?:power|damage)|you win the game|each opponent loses (?:x|half|life equal|that much|[3-9])|deals? (?:x|[4-9]|\\d\\d|that much|damage equal)[^.]*damage to (?:each opponent|any target|each player)|whenever (?:a|another|one or more)[^.]*(?:enters|dies|attacks?)[^.]*(?:each opponent (?:loses|gets)|damage to (?:each opponent|any target|target player|that player)|(?:player|opponent) loses)");

    private static final Pattern DOUBLES = p("(?:double|twice|triple) [^.]*(?:power|damage)"), ENDS = p("you win the game|additional combat phase");

    /** 3 = ends games by itself, 2 = grinds everybody down, 1 = a big threat, 0 = none of these. */
    static int ends(BuilderPool.Card c) {
        if (c.land()) return 0;
        if (c.info.role().equals(RealCurve.WINCON) && c.info.printed() >= 4 || BuilderPool.hits(ENDS).get(c.id)) return 3;
        if (BuilderPool.hits(OVERRUN).get(c.id) && (c.info.permanent() || !BuilderPool.hits(DOUBLES).get(c.id))) return c.info.printed() >= 4 ? 3 : 2;
        return c.info.printed() >= 5 && (c.power >= 5 && c.rules.getType().isCreature() || c.rules.getType().isPlaneswalker()) ? 1 : 0;
    }

    private static void pack(State s, String id, String label, Pattern p, int min, double w) { pack(s, id, label, BuilderPool.hits(p), min, w); }
    private static void pack(State s, String id, String label, BitSet cards, int min, double w) {
        BitSet b = (BitSet) cards.clone();
        b.and(s.pool);
        for (int i = b.nextSetBit(0); i >= 0; i = b.nextSetBit(i + 1)) if (s.all.get(i).land()) b.clear(i);
        Pack x = new Pack(id, label, b, Math.min(min, b.cardinality()), w);
        x.want = min; x.whole = cards;
        s.packs.add(x);
    }

    // ------------------------------------------------------------------ does the deck hold what its plan promises?

    /** The part a plan can't do without (packs); for the plans of BuilderStyles it is their first half. The others are strong cards anyway. */
    private static final Map<String, List<String>> CORE = Map.ofEntries(Map.entry("spellslinger", List.of("spells")), Map.entry("burn", List.of("burn")), Map.entry("lifegain", List.of("gain")), Map.entry("tokens", List.of("make")),
            Map.entry("voltron", List.of("gear")), Map.entry("aristocrats", List.of("outlet", "pay")), Map.entry("counters", List.of("make")), Map.entry("reanimator", List.of("back")), Map.entry("landfall", List.of("pay")),
            Map.entry("artifacts", List.of("arts")), Map.entry("enchantress", List.of("ench")), Map.entry("blink", List.of("blink")), Map.entry("grouphug", List.of("gift")), Map.entry("stax", List.of("tax")), Map.entry("tempo", List.of("evade")));

    /** The other half of a plan: it may be small, or the commander itself when it comes early enough, but not missing. */
    private static final Map<String, String> HALF = Map.of("spellslinger", "pay", "lifegain", "pay", "artifacts", "pay", "reanimator", "fat", "cheat", "cheat1", "wheels", "wheels1", "creatures", "creatures1", "graveyard", "graveyard1", "discard", "discard1", "bigmana", "bigmana1");

    /** What the finished deck lacks for this plan, in words ("no Dragons", "only 4 Slivers"), or null when it holds at least a third of it: nothing may promise more than is there. */
    static String thin(State s, OptimizerStyles.Style st) {
        Pack worst = null;
        double least = 1 / 3.0;
        int have = 0;
        for (Pack k : s.packs) {
            if (k.of != st || k.want < 3) continue;
            boolean half = k.id.equals(HALF.get(st.id()));
            if (half ? s.commanders.stream().anyMatch(c -> k.whole.get(c.id) && c.info.printed() <= 6) : !(CORE.containsKey(st.id()) ? CORE.get(st.id()).contains(k.id) : k.id.startsWith("tribe") || k.id.equals(st.id() + "0"))) continue;
            int n = 0;
            for (BuilderPool.Card c : s.picks) if (!c.land() && k.whole.get(c.id)) n++;
            if (half ? n == 0 && worst == null : n / (double) k.want < least) { least = n / (double) k.want; worst = k; have = n; }
        }
        return worst == null ? null : have == 0 ? "no " + worst.label : have == 1 ? "hardly any " + worst.label + " (just one)" : "only " + have + " " + worst.label;
    }
    /** The same for the whole plan, both halves of it. */
    static String thin(State s) {
        String a = thin(s, s.style), b = s.style2 == null ? null : thin(s, s.style2);
        return a == null ? b : b == null ? a : a + " and " + b;
    }

    private static BitSet and(BitSet a, BitSet b) { BitSet x = (BitSet) a.clone(); x.and(b); return x; }
    private static BitSet or(BitSet a, BitSet b) { BitSet x = (BitSet) a.clone(); x.or(b); return x; }
    private static BitSet h(String re) { return BuilderPool.hits(p(re)); }

    private static void packs(State s) {
        double k = s.style2 == null ? 1 : 0.6;
        packs(s, s.style, k);
        for (Pack x : s.packs) x.of = s.style;
        if (s.style2 != null) { packs(s, s.style2, 0.5); for (Pack x : s.packs) if (x.of == null) x.of = s.style2; }
        BitSet creatures = BuilderPool.hits(CREATURE);
        boolean few = List.of("spellslinger", "control", "enchantress", "artifacts", "stax", "grouphug", "combo", "burn").contains(s.style.id());
        pack(s, "win", "ways to end the game", ids(c -> ends(c) > 0), 8, 0.14);
        pack(s, "answers", "answers to artifacts and enchantments", and(BuilderPool.hits(ANSWERS), ids(c -> c.info.interaction())), 4, 0.10);
        pack(s, "creatures", "creatures", creatures, few ? 13 : s.style.id().equals("tribal") ? 30 : s.style.id().equals("voltron") ? 13 : 22, 0.05);
        pack(s, "cheap", "plays for one or two mana", ids(c -> c.cost() <= 2), 18, 0.05);
        BitSet plan = (BitSet) s.plan.clone();
        pack(s, "plan", "cards on plan", plan, (int) Math.round(63 * s.style.share()), 0.05);
        // the cards the commander's own text asks for: its strongest theme first
        BitSet on = BuilderPool.onPlan(s.style, s.tribe, Set.of());
        for (int i = 0, n = 0; i < s.wants.features.size() && n < 3; i++) {
            if (s.wants.weights.get(i) < 0.5 || agrees(s, on, i) < 0.6) continue;
            pack(s, "wants:" + s.wants.features.get(i).id(), "cards for " + s.cmdName(), s.wants.features.get(i).hits(), 12, 0.05);
            n++;
        }
    }

    private static BitSet ids(java.util.function.Predicate<BuilderPool.Card> t) { BitSet b = new BitSet(); for (BuilderPool.Card c : BuilderPool.cards()) if (!c.land() && t.test(c)) b.set(c.id); return b; }

    /** What each style needs on both of its sides: things that make it go AND things that pay you. */
    private static void packs(State s, OptimizerStyles.Style st, double k) {
        double w = 0.13;
        switch (st.id()) {
            case "spellslinger" -> {
                pack(s, "pay", "cards that pay you for casting spells", h("magecraft|whenever you (?:cast|copy)[^.]*(?:instant|sorcery|noncreature|a spell)|copy target instant|\\bprowess\\b|for each instant and sorcery|instant and sorcery (?:spells|cards)"), n(10, k), w);
                pack(s, "spells", "cheap instants and sorceries", ids(c -> c.cost() <= 3 && (c.rules.getType().isInstant() || c.rules.getType().isSorcery())), n(24, k), 0.10);
            }
            case "burn" -> {
                pack(s, "pay", "cards that repeat or multiply damage", h("(?:whenever|at the beginning)[^.]*deals? [^.]*damage to|(?:double|triple|plus \\d) [^.]*damage|damage plus|deals (?:double|twice)"), n(10, k), w);
                pack(s, "burn", "burn", h("deals? (?:x|\\d+|that much)?[^.]*damage to (?:any target|each opponent|each player|target (?:player|opponent|creature or))"), n(18, k), w);
            }
            case "lifegain" -> {
                pack(s, "pay", "cards that pay you for gaining life", h("whenever you gain[^.]*life|you gained [^.]*life|would gain life|life total is|life you gained|equal to your life"), n(10, k), w);
                pack(s, "gain", "cards that gain life over and over", h("(?:whenever|at the beginning)[^.]*you gain|\\blifelink\\b|\\{T\\}[^\\n]*you gain"), n(12, k), w);
            }
            case "tokens" -> {
                pack(s, "make", "token makers", h("(?:whenever|at the beginning|:)[^.]*create[^.]*creature tokens?|create (?:two|three|four|five|x|that many)[^.]*creature tokens?"), n(16, k), w);
                pack(s, "pay", "payoffs for a crowd", h("creatures you control (?:get|gain|have)|creature tokens you control|tokens? would be created|whenever (?:a|another|one or more) (?:nontoken )?creatures? (?:you control )?(?:enters?|attacks?|dies)|for each creature you control|number of creatures you control|sacrifice (?:a|another) creature\\s*:"), n(12, k), w);
            }
            case "voltron" -> {
                pack(s, "gear", "Auras and Equipment", or(h("^[^\\n]*\\bequipment\\b"), and(h("^[^\\n]*\\baura\\b"), h("enchanted creature (?:gets|has)"))), n(18, k), w);
                pack(s, "reach", "ways to get through", h("(?:equipped|enchanted|target) creature[^.]*(?:can't be blocked|flying|trample|double strike|menace|protection|shadow)|double strike"), n(10, k), 0.10);
                pack(s, "gearup", "help for your gear", h("whenever [^.]*(?:equipped|aura|equipment)|(?:aura|equipment) (?:card|spell)s?|attach|equip costs?"), n(6, k), 0.08);
            }
            case "aristocrats" -> {
                pack(s, "outlet", "ways to sacrifice whenever you like", h("sacrifice (?:a|an|another) (?:nontoken )?(?:creature|permanent)[^.\\n]*:"), n(7, k), 0.16);
                pack(s, "pay", "cards that pay you when creatures die", h("whenever [^.]*(?:creature|permanent|token)s?[^.]*\\b(?:dies?|sacrificed?)\\b|whenever you sacrifice|whenever this creature or another"), n(11, k), w);
                pack(s, "fodder", "things worth sacrificing", h("create[^.]*creature tokens?|when this creature dies|return this card from your graveyard|\\bundying\\b|\\bpersist\\b"), n(16, k), w);
            }
            case "counters" -> {
                pack(s, "make", "cards that add +1/+1 counters", h("(?:whenever|at the beginning|:|when )[^.]*(?:put|puts)[^.]*\\+1/\\+1 counters?|\\+1/\\+1 counters? on each|proliferate"), n(16, k), w);
                pack(s, "pay", "payoffs for counters", h("(?:twice|double)[^.]*counters|counters? would be (?:put|placed)|with (?:a|one or more) (?:\\+1/\\+1 )?counters? on|for each [^.]*counter|whenever (?:one or more|a) \\+1/\\+1 counters?|counters? (?:you control|among)"), n(9, k), w);
            }
            case "reanimator" -> {
                pack(s, "back", "ways to bring creatures back", h("(?:creature|permanent) cards? [^.]*graveyard[^.]*(?:to|onto) the battlefield|enchant creature card in a graveyard|put target creature card from a graveyard|return [^.]*creature[^.]*graveyard to the battlefield"), n(10, k), 0.16);
                pack(s, "fill", "ways to fill the graveyard", h("you mill|\\bmills? (?:two|three|four|five|six|x)|surveil|discard (?:a|two|your)|into your graveyard|then discard"), n(12, k), w);
                pack(s, "fat", "creatures worth cheating into play", ids(c -> c.rules.getType().isCreature() && c.info.printed() >= 6), n(9, k), w);
            }
            case "landfall" -> {
                pack(s, "pay", "cards that pay you for lands", h("\\blandfall\\b|whenever (?:a|one or more) lands?[^.]*enters?|number of lands you control|for each land you control"), n(13, k), 0.16);
                pack(s, "lands", "extra land drops and land searches", h("additional lands?|search your library for [^.]*lands?[^.]*battlefield|land cards? from your graveyard|play lands? from|put [^.]*land cards?[^.]*battlefield"), n(14, k), w);
            }
            case "artifacts" -> {
                pack(s, "pay", "cards that pay you for artifacts", h("whenever [^.]*artifact|artifacts? you control|for each artifact|number of artifacts|affinity for artifacts|improvise|artifact (?:spells?|creatures?) you"), n(12, k), w);
                pack(s, "arts", "artifacts", h("^[^\\n]*\\bartifact\\b"), n(28, k), 0.08);
            }
            case "enchantress" -> {
                pack(s, "draw", "cards that draw from enchantments", h("whenever (?:you cast an enchantment|an(?:other)? enchantment)[^.]*draw|constellation[^.]*draw|enchantment[^.]*enters[^.]*draw"), n(7, k), 0.2);
                pack(s, "pay", "payoffs for enchantments", h("whenever [^.]*enchantment|constellation|enchantments? you control|for each enchantment|enchantment spells?"), n(11, k), w);
                pack(s, "ench", "enchantments", h("^[^\\n]*\\benchantment\\b"), n(28, k), 0.08);
            }
            case "blink" -> {
                pack(s, "blink", "ways to blink", h("exile [^.]*(?:you control|another target|target creature|target permanent)[^.]*(?:\\.|,|then)[^.]*return|(?:creature|permanent)s? entering[^.]*triggers? an additional time|enters? the battlefield causes[^.]*additional time"), n(10, k), 0.16);
                pack(s, "etb", "creatures with a strong effect when they enter", ids(c -> c.rules.getType().isCreature() && c.hay.matches("(?is).*\\bwhen (?:this creature|[^.\\n,]{0,40}) enters.*")), n(20, k), w);
            }
            case "combo" -> {
                pack(s, "find", "tutors", ids(c -> c.info.role().equals(RealCurve.TUTOR) || c.info.tags().contains("tutor")), s.req.bracket >= 4 ? n(8, k) : 3, w);
            }
            case "control" -> {
                pack(s, "stop", "counterspells", h("counter target (?:spell|noncreature|creature spell|activated|instant)"), (s.mask & 2) != 0 ? n(8, k) : 0, w);
                pack(s, "late", "threats that win late", ids(c -> c.info.printed() >= 5 && (c.rules.getType().isCreature() || c.rules.getType().isPlaneswalker()) || c.rules.getType().isPlaneswalker()), n(8, k), 0.1);
            }
            case "grouphug" -> {
                pack(s, "gift", "gifts for the table", h("each player (?:draws|may|gains|puts|untaps)|each opponent (?:draws|may)|whenever [^.]*(?:player|opponent)[^.]*draws|at the beginning of each player's|for each player"), n(13, k), w);
                pack(s, "safe", "reasons not to attack you", h("can't attack you|attacks? you[^.]*(?:pays?|unless)|creatures? [^.]*attack(?:s|ing)? you|\\bgoad"), n(6, k), w);
            }
            case "stax" -> pack(s, "tax", "taxes and locks", h("can't (?:cast|untap|attack|search|activate|be cast|draw|gain)|don't untap|doesn't untap|costs? \\{\\d+\\} more|each (?:player|opponent) sacrifices"), n(15, k), w);
            case "tempo" -> {
                pack(s, "evade", "creatures that connect", and(BuilderPool.hits(CREATURE), h("can't be blocked|#flyer|\\bmenace\\b|combat damage to (?:a player|an opponent)")), n(15, k), w);
                pack(s, "slow", "ways to slow opponents down", h("\\btap (?:target|up to)|doesn't untap|don't untap|return target [^.]*owner's hand|\\bflash\\b|counter target"), n(12, k), w);
            }
            case "tribal" -> {
                List<String> types = BuilderPool.both(s.tribe);
                // "whenever a non-Human creature attacks": half the team must be something else
                boolean others = types.size() == 1 && p("\\bnon-?" + s.tribe).matcher(s.wants.text).find();
                if (others) { BitSet b = and(BuilderPool.hits(CREATURE), ids(c -> c.cost() <= 3)); b.andNot(BuilderPool.tribeCreatures(s.tribe)); pack(s, "others", "creatures that are no " + many(s.tribe), b, n(15, k), 0.25); }
                for (String t : types) pack(s, types.size() == 1 ? "tribe" : "tribe:" + t, many(t), types.size() == 1 ? BuilderPool.tribeCreatures(t) : ids(c -> c.rules.getType().isCreature() && c.rules.getType().getCreatureTypes().contains(t)), types.size() == 1 ? n(others ? 16 : 26, k) : 12, types.size() == 1 ? 0.14 : 0.28);
                BitSet lords = (BitSet) BuilderPool.tribe(s.tribe).clone();
                Pattern named = BuilderPool.names(s.tribe);
                for (int i = lords.nextSetBit(0); i >= 0; i = lords.nextSetBit(i + 1)) {
                    String text = Optimizer.oracle(s.all.get(i).rules);
                    if (!named.matcher(text).find() && !BuilderPool.CHOSEN_TYPE.matcher(text).find()) lords.clear(i);
                }
                pack(s, "lords", "cards that help " + many(s.tribe), lords, n(12, k), w);
            }
            default -> {
                BuilderStyles.Extra x = BuilderStyles.extra(st.id());
                if (x != null) for (int i = 0; i < x.halves().size(); i++) pack(s, st.id() + i, x.halves().get(i).label(), BuilderPool.hits(x.halves().get(i).cards()), n(x.halves().get(i).min(), k), st.id().equals("gravehate") ? 0.20 : w);   // few decks play these cards, so nothing else speaks for them
            }
        }
        // the commander's text pays for a CREATURE card it discards, brings back or puts in for free: then big ones with something to say
        if (List.of("discard", "reanimator").contains(st.id()) && FAT.matcher(s.wants.text).find())
            pack(s, "fat", "creatures worth getting for less", ids(c -> c.rules.getType().isCreature() && c.info.printed() >= 5 && (c.info.printed() >= 6 || c.power >= 4) && c.hay.matches("(?is).*\\b(?:when|whenever|at the beginning|creatures you control|each opponent)\\b.*")), n(15, k), 0.2);
    }
    private static final Pattern FAT = p("(?:discard|graveyard|copy of|put)[^.]*creature cards?|creature cards?[^.]*(?:discard|graveyard)");

    private static int n(int full, double k) { return (int) Math.round(full * k); }

    /** The cards the player insists on. */
    private static void pins(State s) {
        List<BuilderPool.Card> with = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<BuilderPool.Card> foreign = new ArrayList<>();
        int spells = 0, most = s.size - (s.landsLocked ? Math.min(30, s.lands) : 30), over = 0;
        for (String n : s.req.keep) {
            BuilderPool.Card c = BuilderPool.find(n);
            if (c == null) { s.changed.add(stays(n)); continue; }
            if (s.commanders.contains(c) || c.basic || with.contains(c)) continue;
            if (!s.allows(c)) { foreign.add(c); continue; }
            if (!c.land() && ++spells > most) { over++; continue; }
            with.add(c);
        }
        for (BuilderPool.Card c : foreign) names.add(c.name);
        if (foreign.size() == 1) s.changed.add(names.get(0) + " stayed out: it is " + BuilderWords.colours(foreign.get(0).mask) + ", and " + s.cmdName() + " only allows " + BuilderWords.colours(s.mask) + " cards.");
        else if (!foreign.isEmpty()) s.changed.add(foreign.size() + " cards you want to keep stayed out, because " + s.cmdName() + " only allows " + BuilderWords.colours(s.mask) + " cards: " + short3(names) + ".");
        if (over > 0) s.changed.add("You want to keep " + spells + " cards besides lands; only the first " + most + " went in, because a deck needs at least " + (s.size - most) + " lands.");
        if (analyzed(s, with) > s.req.bracket) {   // the bracket is a promise to the table: what breaks it stays out
            List<BuilderPool.Card> ok = new ArrayList<>();
            for (BuilderPool.Card c : with) {
                ok.add(c);
                if (analyzed(s, ok) <= s.req.bracket) continue;
                String why = BuilderWords.reason(BracketAnalyzer.analyze(bracketCards(s, ok), s.req.data), s.req.bracket);
                ok.remove(c);
                s.changed.add(c.name + " stayed out: with it the deck would be above Bracket " + s.req.bracket + " (" + why + ").");
            }
            with = ok;
        }
        for (BuilderPool.Card c : with) s.pinned.add(c.id);
        List<String> stuck = new ArrayList<>();
        for (BuilderPool.Card c : with) if (s.barred.test(c.rules)) stuck.add(c.name);
        if (!stuck.isEmpty()) s.changed.add(short3(stuck) + (stuck.size() == 1 ? " is" : " are") + " in because you want to keep " + (stuck.size() == 1 ? "it" : "them") + ", but you can't cast " + (stuck.size() == 1 ? "it" : "them") + " while " + s.cmdName() + " is in play.");
        spells = 0;
        for (BuilderPool.Card c : with) if (!c.land()) spells++;
        if (s.landsLocked && s.lands + spells > s.size) {
            s.lands = s.size - spells;
            s.changed.add("The deck has " + s.lands + " lands, not " + s.lands0 + ", because the cards you want to keep need the room.");
            s.lands0 = s.lands;
        }
        for (String p : PILES) if (s.locked.contains(p)) {
            int n = 0;
            for (BuilderPool.Card c : with) if (c.pile().equals(p)) n++;
            if (n <= s.target.get(p)) continue;
            s.changed.add("The deck has " + n + " cards in \"" + PILE_LABEL.get(p) + "\", not " + s.target.get(p) + ": that many of the cards you want to keep do that job.");
            s.target.put(p, n); s.low.put(p, n); s.high.put(p, n);
        }
    }

    private static int analyzed(State s, List<BuilderPool.Card> with) { return BracketAnalyzer.analyze(bracketCards(s, with), s.req.data).get("bracket").getAsInt(); }

    private static String stays(String n) {
        forge.item.PaperCard pc = BuilderPool.printed(n);
        if (pc == null) return "\"" + n + "\" stayed out: I don't know a card of that name.";
        forge.game.GameFormat f = FModel.getFormats().get("Commander");
        return pc.getName() + " stayed out: it " + (f != null && f.getBannedCardNames().contains(pc.getName()) ? "is banned in Commander." : "can't be played in a paper Commander deck.");
    }

    // ------------------------------------------------------------------ the score

    private static void score(State s) {
        Req q = s.req;
        List<String> cmd = new ArrayList<>();
        for (BuilderPool.Card c : s.commanders) cmd.add(c.name);
        s.like = BuilderPool.near(s.commanders, s.wants, s.mask, null, s.tribe);
        s.styled = BuilderPool.near(s.commanders, s.wants, s.mask, s.style.id().equals(OptimizerStyles.GOOD) ? null : s.style, s.tribe);
        Set<String> pieces = OptimizerStyles.comboPieces(q.data);
        BitSet plan1 = BuilderPool.onPlan(s.style, s.tribe, pieces);
        BitSet plan = s.style2 == null ? plan1 : or(plan1, BuilderPool.onPlan(s.style2, s.tribe, pieces));
        boolean known = OptimizerPool.known(cmd);
        double plays = -1;
        for (String c : cmd) plays = Math.max(plays, BuilderPool.plays(c, s.style.id()));
        if (is(s, OptimizerStyles.TRIBAL)) plays = s.wants.tribes.containsAll(BuilderPool.both(s.tribe)) ? 1 : 0.3;
        if (s.style.id().equals(OptimizerStyles.GOOD)) plays = 1;
        double agree = known ? Math.max(0.15, Math.min(1, plays)) : 0;   // does the known deck of this commander play the wished style?
        double[] text = new double[s.all.size()];
        Arrays.fill(text, 1);
        for (int i = 0; i < s.wants.features.size(); i++) {
            double w = 0.75 * s.wants.weights.get(i) * agrees(s, plan, i);
            BitSet b = s.wants.features.get(i).hits();
            for (int c = b.nextSetBit(0); c >= 0; c = b.nextSetBit(c + 1)) text[c] *= 1 - w;
        }
        for (String t : s.wants.tribes) { BitSet b = BuilderPool.tribe(t); for (int c = b.nextSetBit(0); c >= 0; c = b.nextSetBit(c + 1)) text[c] *= 0.3; }
        BuilderPool.Near begun = null;
        if (!s.begun.isEmpty()) {
            begun = BuilderPool.nearCards(s.commanders, s.begun, s.mask);
            // what these cards have in common, beyond what any pile of cards has
            for (BuilderPool.Feature f : BuilderPool.FEATURES) {
                BitSet h = f.hits();
                int n = 0;
                for (BuilderPool.Card c : s.begun) if (h.get(c.id)) n++;
                double more = n / (double) s.begun.size() - 2.0 * h.cardinality() / s.all.size();
                if (n >= 4 && more > 0.05) for (int c = h.nextSetBit(0); c >= 0; c = h.nextSetBit(c + 1)) text[c] *= 1 - Math.min(0.6, 2 * more);
            }
        }
        s.score = new double[s.all.size()];
        double wOwn = 0.42 * agree, wLike = 0.10 + 0.16 * (1 - agree), wStyle = 0.08 + 0.12 * (1 - agree), wPlan = 0.17, wText = 0.13, wPop = 0.10;
        if (s.style.id().equals(OptimizerStyles.GOOD)) { wText += 0.06; wPlan = 0; }
        boolean hate = s.style.id().equals("gravehate");
        if (hate) wPlan = 0.22;
        for (BuilderPool.Card c : s.all) {
            if (!s.allows(c)) continue;
            double own = 0;
            if (known) {
                double with = Math.max(0, OptimizerPool.with(cmd, c.name)), lift = Math.max(0, with - c.usual);
                own = 0.6 * Math.sqrt(with) + 0.4 * Math.min(1, 1.6 * Math.sqrt(lift));
            }
            double like = 0.5 * Math.sqrt(s.like.share[c.id]) + 0.5 * Math.min(1, 1.8 * Math.sqrt(Math.max(0, s.like.lift[c.id])));
            double sty = 0.5 * Math.sqrt(s.styled.share[c.id]) + 0.5 * Math.min(1, 1.8 * Math.sqrt(Math.max(0, s.styled.lift[c.id])));
            double mate = begun == null ? 0 : 0.35 * Math.sqrt(begun.share[c.id]) + 0.65 * Math.min(1, 1.8 * Math.sqrt(Math.max(0, begun.lift[c.id])));
            double seen = Math.max(Math.max(own, mate), Math.max(like, sty));
            // a card that fits by its words but that nobody plays anywhere is usually a weak card
            double good = 0.25 + 0.75 * Math.min(1, Math.max(1.7 * c.pop, 1.6 * seen));
            boolean on = plan.get(c.id);
            if (hate && on) good = Math.max(good, 0.6);   // graveyard hate is rarely played, which says nothing against it in the deck that wants it
            double staple = 1.6 * Math.sqrt(OptimizerPool.baseline(c.name, s.mask));   // played by all kinds of decks in these colours
            if (on) s.plan.set(c.id);
            double t = 1 - text[c.id];
            if (t >= 0.3) s.text.set(c.id);
            double v = wOwn * own + wLike * like + wStyle * sty + good * (wPlan * (on ? 1 : 0) + wText * t) + (s.style.id().equals(OptimizerStyles.GOOD) ? 0.30 * Math.min(1, staple) : 0)
                    + wPop * Math.min(1, on || t >= 0.3 ? 1.3 * c.pop : Math.min(1.3 * c.pop, staple));   // popular for ONE kind of deck is no reason in another
            v += MATE * mate;
            // a card for the plan needs a reason in THIS deck: the style, the commander's text, decks of this commander, or the cards already there
            boolean reason = on || t >= 0.25 || own >= 0.45 || mate >= 0.45 || s.style.id().equals(OptimizerStyles.GOOD);
            if (!reason && (c.pile().equals("plan") || c.pile().equals("win"))) v -= 0.18;
            // nothing in its own text to say for it: a plainer card that does something for the plan goes first
            if (reason && c.pile().equals("plan") && t < 0.25 && c.vague() && !(is(s, OptimizerStyles.TRIBAL) && on)) v -= 0.07;
            if (!c.land()) {
                v -= 0.028 * Math.max(0, c.cost() - 3) + (c.cost() >= 7 ? 0.03 : 0);
                v += quality(s, c);
                for (int i = 0; i < 5; i++) if (s.colours >= 3 && c.pips[i] >= 2) v -= c.pips[i] >= 3 ? 0.09 : c.info.printed() <= 3 ? 0.05 : 0.02;
                else if (s.colours == 2 && c.pips[i] >= 3) v -= c.info.printed() <= 4 ? 0.05 : 0.02;
            }
            if (c.noAi) v -= 0.035;    // the AI can't play it when it pilots this deck (Test vs AI); a person can, so only a small minus
            if (s.gameChanger(c)) v += q.bracket == 3 ? 0.05 : q.bracket >= 4 ? 0.12 : 0;
            if (q.bracket >= 4) v += FAST.getOrDefault(c.name, 0.0);
            // what nearly every deck of these colors plays (Sol Ring, Arcane Signet): in every version, and among the first things a small budget buys
            double all = c.land() ? 0 : OptimizerPool.baseline(c.name, s.mask);
            if (all >= 0.55) v += 0.5 * (all - 0.4);
            if (q.version > 0) v += 0.34 * (hash(c.name, q.version) - 0.5) * (all >= 0.55 ? 0.2 : 1);
            s.score[c.id] = v;
        }
        for (Pack x : s.packs) if (x.id.equals("plan")) {   // now known
            BitSet b = and(s.plan, s.pool);
            s.packs.set(s.packs.indexOf(x), new Pack(x.id, x.label, b, Math.min(b.cardinality(), s.style.id().equals(OptimizerStyles.GOOD) ? 0 : x.min == 0 ? (int) Math.round(60 * s.style.share()) : x.min), x.weight));
            break;
        }
    }

    /** A commander with many abilities pulls in many directions: what goes with the chosen style counts in full, the rest less. */
    private static double agrees(State s, BitSet plan, int feature) {
        if (s.wants.features.size() <= 2 || plan.isEmpty()) return 1;
        BitSet h = s.wants.features.get(feature).hits();
        double both = and(h, plan).cardinality() / (double) Math.max(1, h.cardinality());
        return both >= 0.4 ? 1.15 : both >= 0.2 ? 0.8 : 0.45;
    }

    /** High power only: fast mana that is right in every deck. The table counts precons, which never hold it, so without this no deck got any. The Moxen cost a card each and stay out. */
    private static final Map<String, Double> FAST = Map.of("Mana Vault", 0.5, "Ancient Tomb", 0.8, "Grim Monolith", 0.25);
    private static final double MATE = 0.5;   // how much the cards of a deck already begun count (0.15-0.7 tried on 138 precons: little difference)

    private static double hash(String name, int version) {
        long h = 1125899906842597L + version * 7919L;
        for (int i = 0; i < name.length(); i++) h = 31 * h + name.charAt(i);
        h ^= h >>> 29; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 32;
        return (h >>> 11) / (double) (1L << 53);
    }

    /** How well a card does its job, compared with others that do the same one. */
    private static double quality(State s, BuilderPool.Card c) {
        double v = 0;
        String hay = c.hay;
        switch (c.pile()) {
            case "ramp" -> v += c.cost() <= 1 ? 0.06 : c.cost() == 2 ? 0.07 : c.cost() == 3 ? 0 : c.cost() == 4 ? -0.04 : -0.12;
            case "draw" -> { if (REPEAT_DRAW.matcher(hay).find()) v += 0.03; if (c.cost() >= 6) v -= 0.05; if (NO_CARD.matcher(hay).find()) v -= 0.05; }
            case "removal" -> { if (c.rules.getType().isInstant()) v += 0.025; if (c.cost() <= 2) v += 0.02; if (c.cost() >= 5) v -= 0.05; }
            case "wipes" -> { if (c.cost() <= 5) v += 0.02; if (c.cost() >= 7) v -= 0.05; }
            case "protection" -> { if (c.cost() <= 2) v += 0.03; if (c.cost() >= 5) v -= 0.06; }
            default -> { if (c.info.needsTarget() && !is(s, "voltron") && !is(s, "enchantress")) v -= 0.05; }
        }
        if (OWN_DRAWBACK.matcher(hay).find()) v -= 0.08;
        if (c.rules.getType().isCreature() && IDLE_BODY.matcher(hay).find()) v -= 0.22 * Math.max(0.3, 1 - 3 * c.pop);    // big numbers that mostly stand still
        return v;
    }

    private static final Pattern REPEAT_DRAW = p("(?:whenever|at the beginning)[^.]*draw"), NO_CARD = p("^(?![\\s\\S]*(?:draws? |into your hand|investigate|may (?:play|cast)|search))"),
            OWN_DRAWBACK = p("you lose the game|skip your (?:draw|untap)|you can't cast|sacrifice (?:this creature|this enchantment|this artifact) unless|cumulative upkeep(?!.*draw)"),
            IDLE_BODY = p("(?:^|\\n)[^.\\n]{2,45} (?:can't attack(?: or block)? unless|enters with [^.\\n]*stun counters?)|this creature doesn't untap|when(?:ever)? this creature (?:enters|attacks|blocks)[^.]*(?:sacrifice it|sacrifice this)|cumulative upkeep(?!.*draw)");

    // ------------------------------------------------------------------ 5: picking

    private static final double NO = -1e9;

    /** What the card adds to the deck as it is now; NO = it can't go in. */
    private static double value(State s, BuilderPool.Card c, int left) {
        if (s.in.get(c.id) || s.banned.contains(c.id)) return NO;
        double v = s.score[c.id];
        String pile = c.pile();
        boolean on = s.plan.get(c.id) || s.text.get(c.id), relaxed = s.relaxed || s.req.open && s.owns(c);   // own cards that would be one too many still beat buying
        Integer want = s.target.get(pile);
        if (want != null) {
            int have = s.count(pile);
            if (have < want) v += 0.09 + 0.12 * (want - have) / Math.max(3, want);
            else if (s.locked.contains(pile)) return NO;
            else if (!relaxed) {
                int cap = on ? s.high.get(pile) + (s.style.planRoles().isEmpty() ? 1 : 4) : want;
                if (have >= cap) return NO;
                v -= (on ? 0.03 : 0.07) * (have - want + 1);
            }
            if (!relaxed && !fits(c, pile)) return NO;
        }
        // the places left are needed for what is still missing
        int need = 0;
        for (String p : PILES) need += Math.max(0, (s.locked.contains(p) ? s.target.get(p) : s.relaxed ? 0 : s.low.get(p)) - s.count(p));
        if (left <= need && !(want != null && s.count(pile) < (s.locked.contains(pile) ? want : s.low.get(pile)))) return NO;
        for (Pack k : s.packs) if (k.cards.get(c.id)) {
            if (k.have < k.min) v += k.weight * (0.35 + 0.65 * (k.min - k.have) / k.min);
            else if (k.id.equals("win") && k.have >= k.min + 5) v -= 0.05;
        }
        int b = Math.min(7, c.cost());
        double cap = CURVE[b] * (0.6 + 0.4 * s.style.curveTarget() / 3.4) * (b >= 5 && is(s, "reanimator") ? 1.7 : 1);
        if (b >= 2 && s.curve[b] >= cap) v -= 0.035 * (s.curve[b] - cap + 1);
        // the average cost is steered to what the style wants: a pile of one-drops runs out of things to do
        if (s.nonland >= 12) v += 0.03 * (Math.min(7, c.info.printed()) - 3) * Math.max(-1.5, Math.min(1.5, (s.aimCost - (double) s.costSum / s.nonland) / 0.35));
        if (c.info.printed() <= 1 && s.ones >= 9 && !pile.equals("ramp")) v -= 0.03 * (s.ones - 8);
        // a card that needs others around it (Equipment, Elves, artifacts ...) which this deck hardly has
        if (s.nonland >= 15) for (int k : BuilderPool.asks().wants[c.id]) {
            int least = BuilderPool.asks().least.get(k);
            double there = s.around[k] * 62.0 / Math.max(s.nonland, 30);
            if (there < least) v -= 0.40 * (1 - there / least);
        }
        // bracket
        int br = s.req.bracket;
        if (s.gameChanger(c) && s.gc >= BracketAnalyzer.gcLimit(br)) return NO;
        if (s.fasts.get(c.id) && s.fast >= BracketAnalyzer.fastLimit(br)) return NO;
        if (br < 4) {
            BitSet with = s.pairs.get(c.id);
            if (with != null && (with.intersects(s.in) || s.commanders.stream().anyMatch(x -> with.get(x.id)))) return NO;
            if (c.info.role().equals(RealCurve.TUTOR) && s.tutors >= (br == 3 ? 4 : 2) && !s.relaxed) return NO;
        }
        // a deck for Bracket 3 or 4 that holds none of the strongest cards is really one for the bracket below
        if (br >= 3 && s.gameChanger(c) && s.gc < (br == 3 ? 2 : 6)) v += br == 3 ? 0.16 : 0.20;
        // money
        double pr = s.price(c);
        if (s.req.mine != null && pr == 0 && s.req.mine.onlyInDecks(c)) v -= 0.03;   // free cards before cards out of another deck
        if (pr != 0) {
            if (s.req.owned != null && !s.req.owned.isEmpty()) v -= s.req.open ? 0.5 : 0.12;      // own cards first
            if (s.req.open && !Double.isNaN(pr)) v -= Math.min(1.5, 0.08 * pr);
            if (Double.isNaN(pr)) { if (s.req.budget != null && !s.req.open && !s.noBudget) return NO; v -= !ScryfallBulk.hasCards() ? 0 : br <= 2 ? 0.4 : 0.05; }
            else if (s.req.budget != null && !s.noBudget) v -= s.lambda * pr;
            else if (br <= 2) v -= Math.min(0.6, 0.009 * Math.max(0, pr - 2));   // like a precon: a dear card has to be clearly better, or this is High power without the name
            else if (br < 5 && pr > 15) v -= Math.min(0.30, 0.0016 * (pr - 15));   // no limit set: still no $300 card where a $5 one does nearly the same
        }
        return v;
    }

    /** About how many cards a deck of 62 spells wants at each cost (0-7+). */
    private static final double[] CURVE = { 99, 99, 19, 14, 10, 7, 4, 3 };
    private static boolean fits(BuilderPool.Card c, String pile) { return OptimizerPlan.fitsCost(c.info, pile.equals("removal") ? "interaction" : pile); }

    private static void add(State s, BuilderPool.Card c) { count(s, c, 1); s.picks.add(c); s.in.set(c.id); }
    private static void remove(State s, BuilderPool.Card c) { count(s, c, -1); s.picks.remove(c); s.in.clear(c.id); }

    private static void count(State s, BuilderPool.Card c, int d) {
        if (s.around == null) { s.around = new int[BuilderPool.asks().ids.size()]; for (BuilderPool.Card x : s.commanders) for (int k : BuilderPool.asks().gives[x.id]) s.around[k]++; }
        for (int k : BuilderPool.asks().gives[c.id]) s.around[k] += d;
        s.pile.merge(c.pile(), d, Integer::sum);
        if (!c.land()) {
            s.curve[Math.min(7, c.cost())] += d;
            s.nonland += d;
            s.costSum += d * Math.min(9, c.info.printed());
            if (c.info.printed() <= 1) s.ones += d;
        }
        if (s.gameChanger(c)) s.gc += d;
        if (s.fasts.get(c.id)) s.fast += d;
        if (c.info.role().equals(RealCurve.TUTOR)) s.tutors += d;
        double p = s.price(c);
        if (!Double.isNaN(p)) s.spent += d * p;
        for (Pack k : s.packs) if (k.cards.get(c.id)) k.have += d;
    }

    /** The few thousand cards that can win a place at all: the best of each pile and package. */
    private static List<BuilderPool.Card> shortlist(State s) {
        double[] v = new double[s.all.size()];
        List<BuilderPool.Card> l = new ArrayList<>();
        for (int i = s.pool.nextSetBit(0); i >= 0; i = s.pool.nextSetBit(i + 1)) {
            BuilderPool.Card c = s.all.get(i);
            if (c.land() || s.banned.contains(i)) continue;
            double p = s.price(c);
            v[i] = s.score[i] - (Double.isNaN(p) ? 0 : s.req.budget != null && s.req.budget > 0 ? s.lambda * p : 0);
            l.add(c);
        }
        l.sort(Comparator.<BuilderPool.Card>comparingDouble(c -> -v[c.id]).thenComparingInt(c -> c.id));
        if (l.size() <= 1500) return l;
        Map<String, Integer> piles = new HashMap<>(), packs = new HashMap<>();
        List<BuilderPool.Card> out = new ArrayList<>();
        int n = 0;
        for (BuilderPool.Card c : l) {
            boolean take = n++ < 500 || piles.merge(c.pile(), 1, Integer::sum) <= 120;
            for (Pack k : s.packs) if (k.cards.get(c.id) && packs.merge(k.id, 1, Integer::sum) <= 80) take = true;
            if (take) out.add(c);
        }
        return out;
    }

    private static void fill(State s, List<BuilderPool.Card> from) {
        int room = s.size - s.lands;
        while (spells(s) < room) {
            waiting(s);
            BuilderPool.Card c = best(s, from, room - spells(s));
            if (c == null) { if (s.relaxed) return; s.relaxed = true; continue; }
            add(s, c);
        }
    }

    private static int spells(State s) { int n = 0; for (BuilderPool.Card c : s.picks) if (!c.land()) n++; return n; }

    private static BuilderPool.Card best(State s, List<BuilderPool.Card> from, int left) {
        BuilderPool.Card best = null;
        double top = NO / 2;
        for (BuilderPool.Card c : from) {
            double v = value(s, c, left);
            if (v > top) { top = v; best = c; }
        }
        return best;
    }

    /** Every card defends its place against the best card left out (the first picks were made without knowing the later ones). */
    private static void improve(State s, List<BuilderPool.Card> from, int rounds) {
        for (int r = 0; r < rounds; r++) {
            boolean any = false;
            waiting(s);
            for (BuilderPool.Card c : new ArrayList<>(s.picks)) {
                if (s.pinned.contains(c.id) || s.firsts.get(c.id) || c.land()) continue;
                remove(s, c);
                double mine = value(s, c, 1);
                BuilderPool.Card b = best(s, from, 1);
                if (b != null && b != c && value(s, b, 1) > mine + 0.012) { add(s, b); any = true; }
                else add(s, c);
            }
            if (!any) return;
        }
    }

    private static void finish(State s) {
        s.aimCost = s.style.curveTarget() - (s.req.bracket >= 5 ? 1.1 : s.req.bracket == 4 ? 0.8 : s.req.bracket == 3 ? 0.45 : 0.3);
        for (int i : s.pinned) add(s, s.all.get(i));
        combo(s);
        List<BuilderPool.Card> from = shortlist(s);
        have(s);
        staples(s);
        for (int round = 0; ; round++) {
            fill(s, from);
            improve(s, from, s.quick ? 1 : 2);
            int n = lands(s);
            if (n != s.lands && !s.landsLocked && round < 3) {
                s.lands = n;
                // too many now: the weakest go; too few: fill() again
                while (spells(s) > s.size - s.lands) dropWeakest(s);
                continue;
            }
            int missing = s.size - s.lands - spells(s);
            if (missing > 0) few(s, missing);
            s.base = LandBuilder.build(s);
            List<BuilderPool.Card> cant = round < 5 ? s.base.cantPay(s) : List.of();
            if (round < 5) { cant = new ArrayList<>(cant); for (BuilderPool.Card c : idle(s)) if (!cant.contains(c) && cant.size() < 10) cant.add(c); }
            if (cant.isEmpty() || from.size() < 150) break;
            for (BuilderPool.Card c : cant) { remove(s, c); s.banned.add(c.id); }
        }
        for (BuilderPool.Card c : s.base.lands) if (!s.in.get(c.id)) {
            double p = s.price(c);
            if (!Double.isNaN(p)) s.spent += p;
        }
    }

    /** Sol Ring and, from two colors on, Arcane Signet: every Commander player looks for them, so they are in before the choosing starts and stay in every version. */
    private static void staples(State s) {
        for (String n : s.colours >= 2 ? List.of("Sol Ring", "Arcane Signet") : List.of("Sol Ring")) {
            BuilderPool.Card c = BuilderPool.find(n);
            if (c == null || s.in.get(c.id) || !s.pool.get(c.id) || s.banned.contains(c.id) || spells(s) >= s.size - s.lands) continue;
            Integer most = s.target.get(c.pile());
            if (s.locked.contains(c.pile()) && most != null && s.count(c.pile()) >= most) continue;
            double p = s.price(c), money = s.req.budget == null || s.noBudget ? -1 : s.req.budget;
            if (money >= 0 && p != 0 && (Double.isNaN(p) || p > 0.1 * money)) continue;
            if (p != 0 && s.req.open) continue;   // from the player's own cards first: nothing is bought for this
            add(s, c);
            s.firsts.set(c.id);
        }
    }

    /** Cards that wait for something this deck doesn't have (less than half of what they need): they go, and don't come back. */
    private static List<BuilderPool.Card> idle(State s) {
        List<BuilderPool.Card> l = new ArrayList<>();
        BuilderPool.Asks a = BuilderPool.asks();
        for (BuilderPool.Card c : s.picks) if (!c.land() && !s.pinned.contains(c.id) && (c.pile().equals("plan") || c.pile().equals("win")))
            for (int k : a.wants[c.id]) if (s.around[k] < 0.55 * a.least.get(k)) { l.add(c); break; }
        return l;
    }

    /** Fewer usable cards than places: up to four more basic lands, else say so. */
    private static void few(State s, int missing) {
        int extra = Math.min(missing, Math.max(0, 41 - s.lands));
        if ((missing > extra || s.landsLocked) && s.onlyMine() && !s.req.open) throw new TooFew();
        s.lands += missing;
        if (!s.landsLocked) (missing > 4 ? s.changed : s.notes).add((s.onlyMine() ? "Your cards were" : "The cards that fit your wishes were") + " a little short here, so there " + (missing == 1 ? "is one more land" : "are " + missing + " more lands") + " than usual.");
    }

    private static void have(State s) {
        Map<String, Integer> n = new HashMap<>();
        for (int i = s.pool.nextSetBit(0); i >= 0; i = s.pool.nextSetBit(i + 1)) if (!s.banned.contains(i)) n.merge(s.all.get(i).pile(), 1, Integer::sum);
        for (String p : PILES) {
            int can = n.getOrDefault(p, 0);
            for (int i : s.pinned) if (!s.pool.get(i) && s.all.get(i).pile().equals(p)) can++;
            if (s.locked.contains(p) && can < s.target.get(p)) {
                s.changed.add("The deck has " + can + " cards in \"" + PILE_LABEL.get(p) + "\", not " + s.target.get(p) + ": there are no more " + (s.onlyMine() && !s.req.open ? "among your own cards." : "that may go in this deck."));
                s.target.put(p, can); s.high.put(p, can);
            }
            s.low.put(p, Math.min(can, s.low.get(p)));
        }
    }

    private static void dropWeakest(State s) {
        BuilderPool.Card worst = null;
        double least = Double.MAX_VALUE;
        for (BuilderPool.Card c : new ArrayList<>(s.picks)) {
            if (c.land() || s.pinned.contains(c.id) || s.firsts.get(c.id) || s.locked.contains(c.pile())) continue;
            if (s.low.containsKey(c.pile()) && s.count(c.pile()) <= s.low.get(c.pile())) continue;
            remove(s, c);
            double v = value(s, c, 1);
            add(s, c);
            if (v < least) { least = v; worst = c; }
        }
        if (worst == null) for (BuilderPool.Card c : s.picks) if (!c.land() && !s.pinned.contains(c.id)) { worst = c; if (!s.locked.contains(c.pile())) break; }
        if (worst == null) { s.lands--; return; }   // everything left is a card to keep
        remove(s, worst);
    }

    /** Lands = 37 + 2 x (average cost - 3.3) - 0.28 x (cheap ramp - 10), inside the style's range (ENGINE.md, section 2).
     *  High power: one less for each fast mana card that is really in, two at most (two less without any left about one game in six stuck on three lands). */
    private static int lands(State s) {
        if (s.landsLocked) return s.lands;
        double sum = 0;
        int n = 0, cheap = 0;
        for (BuilderPool.Card c : s.picks) if (!c.land()) { n++; sum += c.cost(); if (c.pile().equals("ramp") && c.cost() <= 2) cheap++; }
        double l = 37 + 2 * (sum / Math.max(1, n) - 3.3) - 0.28 * (cheap - 10);
        int lo = s.style.landsLo(), hi = s.style.landsHi();
        if (s.req.bracket >= 4) { l -= Math.min(2, s.fast); lo -= 3; } else lo = Math.max(33, lo);
        return (int) Math.round(Math.max(lo, Math.min(hi, l)));
    }

    /** Bracket 4 and up with the combo style: the two-card combo whose cards fit best goes in first. */
    private static void combo(State s) {
        if (!is(s, OptimizerStyles.COMBO) || s.req.bracket < 4) return;
        List<List<String>> all = new ArrayList<>();
        for (BracketAnalyzer.Combo c : s.req.data.combos) if (c.cards().size() == 2) all.add(c.cards());
        all.addAll(BuilderPool.PAIRS);
        List<BuilderPool.Card> best = null;
        double top = 0;
        for (List<String> names : all) {
            List<BuilderPool.Card> l = new ArrayList<>();
            double v = 0;
            boolean ok = true;
            for (String n : names) {
                BuilderPool.Card c = BuilderPool.find(n);
                if (c == null) { ok = false; break; }
                if (s.commanders.contains(c)) { v += 0.6; continue; }
                if (!s.pool.get(c.id) || s.banned.contains(c.id)) { ok = false; break; }
                double p = s.price(c);
                l.add(c);
                v += s.score[c.id] - (Double.isNaN(p) ? 0.1 : s.req.budget == null ? 0.0008 * p : s.lambda * p);
            }
            if (ok && v > top) { top = v; best = l; }
        }
        if (best == null) { s.notes.add("I know no two-card combo in these colors and cards, so the deck wins through its engine."); return; }
        List<String> n = new ArrayList<>();
        for (BuilderPool.Card c : best) { if (!s.in.get(c.id)) add(s, c); s.pinned = new LinkedHashSet<>(s.pinned); s.pinned.add(c.id); n.add(c.name); }
        for (BuilderPool.Card c : s.commanders) if (best.size() < 2) n.add(c.name);
        s.notes.add("The combo: " + BuilderPool.words(n) + ".");
    }

    // ------------------------------------------------------------------ 7: checks

    static List<BracketAnalyzer.Card> bracketCards(State s, Collection<BuilderPool.Card> main) {
        List<BracketAnalyzer.Card> l = new ArrayList<>();
        for (BuilderPool.Card c : s.commanders) l.add(new BracketAnalyzer.Card(c.name, 1, Optimizer.oracle(c.rules), true, false));
        for (BuilderPool.Card c : main) l.add(new BracketAnalyzer.Card(c.name, 1, Optimizer.oracle(c.rules), false, c.land()));
        return l;
    }

    /** The cards besides the commander, every land included; basics once per kind. */
    static List<BuilderPool.Card> main(State s) {
        Set<BuilderPool.Card> l = new LinkedHashSet<>(s.picks);
        l.addAll(s.base.lands);
        return new ArrayList<>(l);
    }

    static Deck deck(State s) {
        Deck d = new Deck(s.req.name == null || s.req.name.isBlank() ? s.cmdName() + " " + holds(s) : s.req.name.trim());
        for (BuilderPool.Card c : s.commanders) d.getOrCreate(DeckSection.Commander).add(c.paper);
        for (BuilderPool.Card c : main(s)) d.getMain().add(c.paper, s.base.count(c));
        return d;
    }

    /** For the deck's name: only the plans it really has cards for. */
    private static String holds(State s) {
        if (thin(s) == null) return label(s);
        OptimizerStyles.Style st = thin(s, s.style) == null ? s.style : s.style2 != null && thin(s, s.style2) == null ? s.style2 : null;
        return st == null ? "Deck" : st.id().equals(OptimizerStyles.TRIBAL) ? many(s.tribe) : st.label();
    }

    static String label(State s) {
        String a = s.style.id().equals(OptimizerStyles.TRIBAL) ? many(s.tribe) : s.style.label();
        return s.style2 == null ? a : a + " + " + (s.style2.id().equals(OptimizerStyles.TRIBAL) ? many(s.tribe) : s.style2.label());
    }

    static JsonObject bracket(State s) { return BracketAnalyzer.analyze(bracketCards(s, main(s)), s.req.data); }

    /** The deck at this price level, and never one that breaks a rule: what lifts it over its bracket is refused, and it is made again. */
    private static State checked(State from, double lambda, double cmd) {
        for (int i = 0; ; i++) {
            State s = again(from);
            s.lambda = lambda;
            finish(s);
            String bad = DeckFormat.Commander.getDeckConformanceProblem(deck(s));
            if (bad != null) { System.err.println("Deck Builder: " + names(s.commanders) + ": the deck " + bad); throw new Cant("Something went wrong with this deck, sorry: it wouldn't be legal. Try another style or commander."); }
            JsonObject b = bracket(s);
            int is = b.get("bracket").getAsInt();
            if (is <= s.req.bracket) return s;
            Set<Integer> out = i < 6 ? over(s, is) : Set.of();
            if (out.isEmpty()) { s.changed.add("This deck is Bracket " + is + ", not " + s.req.asked + ": " + BuilderWords.reason(b, s.req.bracket) + "."); return s; }
            from.banned.addAll(out);
        }
    }

    /** The cards that lift the deck over its bracket and may go: for each, the bracket is lower (or the reasons fewer) without it. */
    private static Set<Integer> over(State s, int is) {
        Set<Integer> out = new LinkedHashSet<>();
        List<BuilderPool.Card> all = main(s);
        int reasons = bracket(s).getAsJsonArray("reasons").toString().length();
        BuilderPool.Card best = null;
        double least = Double.MAX_VALUE;
        for (BuilderPool.Card c : all) {
            if (c.basic || s.pinned.contains(c.id) && s.req.keep.stream().anyMatch(n -> BuilderPool.find(n) == c)) continue;
            List<BuilderPool.Card> l = new ArrayList<>(all);
            l.remove(c);
            JsonObject b = BracketAnalyzer.analyze(bracketCards(s, l), s.req.data);
            double v = 10 * b.get("bracket").getAsInt() + b.getAsJsonArray("reasons").toString().length() / (double) reasons + 0.01 * s.score[c.id];
            if ((b.get("bracket").getAsInt() < is || b.getAsJsonArray("reasons").toString().length() < reasons - 3) && v < least) { least = v; best = c; }
        }
        if (best != null) out.add(best.id);
        return out;
    }

    /** A deck the player has already changed by hand, so that swaps are judged against what is in it now. Cards it doesn't know are skipped. */
    static State resume(Req req, Map<String, Integer> cards) {
        State s = setup(req);
        s.base = new LandBuilder.Result();
        for (Map.Entry<String, Integer> e : cards.entrySet()) {
            BuilderPool.Card c = BuilderPool.find(e.getKey());
            if (c == null || s.in.get(c.id) || s.commanders.contains(c)) continue;
            if (c.land()) for (int i = 0; i < (c.basic ? e.getValue() : 1); i++) LandBuilder.take(s, s.base, c);
            else add(s, c);
        }
        for (BuilderPool.Card c : s.base.lands) if (!s.in.get(c.id) && !Double.isNaN(s.price(c))) s.spent += s.price(c);
        s.lands = s.base.total;
        return s;
    }

    /** The answer to "adjust": see adjusted(). */
    static JsonObject adjust(Req req, Map<String, Integer> cards) {
        if (cards.isEmpty()) throw new Cant("Send the deck as it is now (\"deck\").");
        if (req.asked == 0) req.asked = req.bracket;
        long t0 = System.nanoTime();
        List<String> keep = List.copyOf(req.keep);
        State s;
        try { s = adjusted(req, keep, cards); }
        catch (TooFew few) {
            if (!req.onlyMineOpen()) throw new Cant("There weren't enough cards for these numbers. Try smaller ones.");
            s = adjusted(req, keep, cards);
        }
        JsonObject o = BuilderAnswer.of(s);
        o.addProperty("ms", (System.nanoTime() - t0) / 1_000_000);
        return o;
    }

    /**
     * A finished deck, changed as little as possible until it has what is asked for now: the numbers (slots), the cards to keep are in, those
     * never wanted, over the price for one card or refused as Game Changers are out. A card that goes makes room for one that does the same job;
     * the plan gives or takes the rest. With nothing asked the deck comes back as it is, with everything worked out for the cards it has now.
     */
    private static State adjusted(Req req, List<String> keep, Map<String, Integer> cards) {
        req.keep = new ArrayList<>(keep);
        State s = resume(req, cards);
        s.changed.clear();   // the wishes were talked about when the deck was built
        s.notes.clear();
        if (req.mine != null) s.changed.addAll(req.mine.changed);
        s.pinned.clear();
        for (String n : keep) { BuilderPool.Card c = BuilderPool.find(n); if (c != null && s.allows(c) && !s.commanders.contains(c)) s.pinned.add(c.id); }
        s.aimCost = Math.max(1.5, s.nonland == 0 ? 3 : (double) s.costSum / s.nonland);   // it stays as cheap or as dear as it is
        s.lambda = req.budget != null && req.budget > 0 ? 0.004 : 0;
        s.lands = s.base.total;
        Set<String> asked = new HashSet<>(s.locked);
        boolean lands = s.landsLocked;
        Map<String, Integer> style = new HashMap<>(s.target), aim = new LinkedHashMap<>();
        for (String p : PILES) aim.put(p, asked.contains(p) ? s.target.get(p) : s.count(p));
        int landAim = lands ? s.lands0 : s.base.total;
        Set<Integer> never = new HashSet<>();
        for (String n : req.never) { BuilderPool.Card c = BuilderPool.find(n); if (c != null) never.add(c.id); }
        for (BuilderPool.Card c : main(s)) {
            if (c.basic || !(never.contains(c.id) || !s.allows(c) || !s.pinned.contains(c.id) && (tooDear(s, c) || req.noGc && s.gameChanger(c)))) continue;
            if (c.land()) LandBuilder.drop(s, s.base, c, true); else remove(s, c);
            s.banned.add(c.id);
        }
        for (int i : List.copyOf(s.pinned)) {
            BuilderPool.Card c = s.all.get(i);
            if (s.in.get(i) || s.base.lands.contains(c)) continue;
            if (c.land()) { LandBuilder.take(s, s.base, c); if (!lands) landAim = Math.max(landAim, s.base.total); }
            else { add(s, c); if (aim.containsKey(c.pile()) && !asked.contains(c.pile())) aim.merge(c.pile(), 1, Integer::sum); }
        }
        for (String p : PILES) { s.locked.add(p); s.target.put(p, aim.get(p)); s.low.put(p, aim.get(p)); s.high.put(p, aim.get(p)); }
        // too many of one job go out, then too few come in
        while (s.base.total > landAim) { BuilderPool.Card c = LandBuilder.weakest(s, s.base); if (c == null) break; LandBuilder.drop(s, s.base, c, false); }
        while (s.base.total < landAim) LandBuilder.take(s, s.base, LandBuilder.next(s, s.base));
        s.lands = s.base.total;
        for (String p : PILES) while (s.count(p) > aim.get(p)) {
            BuilderPool.Card c = weakest(s, null).stream().filter(x -> x.pile().equals(p)).findFirst().orElse(null);
            if (c == null) break;
            remove(s, c);
        }
        for (String p : PILES) while (s.count(p) < aim.get(p)) {
            BuilderPool.Card c = one(s, x -> x.pile().equals(p));
            if (c == null) break;
            add(s, c);
        }
        // the plan gives or takes the rest
        while (spells(s) + s.base.total > s.size) {
            List<BuilderPool.Card> l = weakest(s, null);
            BuilderPool.Card c = l.stream().filter(x -> !s.target.containsKey(x.pile())).findFirst().orElse(null);
            if (c == null && s.base.total > (lands ? s.lands0 : 33)) { BuilderPool.Card w = LandBuilder.weakest(s, s.base); if (w != null) { LandBuilder.drop(s, s.base, w, false); continue; } }
            if (c == null) c = l.isEmpty() ? null : l.get(0);
            if (c == null) throw new Cant("Everything in this deck is marked as \"keep\", so I can't take anything out.");
            remove(s, c);
        }
        while (spells(s) + s.base.total < s.size) {
            waiting(s);
            BuilderPool.Card c = one(s, x -> !s.target.containsKey(x.pile()));
            if (c == null) c = one(s, x -> x.pile().equals("ramp") || x.pile().equals("draw") || s.target.containsKey(x.pile()));
            if (c != null) { add(s, c); continue; }
            if (s.onlyMine() && !req.open || s.size - spells(s) - s.base.total > 6) throw new TooFew();
            LandBuilder.take(s, s.base, LandBuilder.next(s, s.base));   // nothing else fits the wishes
        }
        s.lands = s.base.total;
        s.spent = 0;
        for (BuilderPool.Card c : main(s)) if (!Double.isNaN(s.price(c))) s.spent += s.price(c);
        double all = s.spent;
        for (BuilderPool.Card c : s.commanders) if (!Double.isNaN(s.price(c))) all += s.price(c);
        if (!s.noBudget && req.budget != null && req.budget > 0 && all > req.budget + 0.5 && (!asked.isEmpty() || lands || !keep.isEmpty()))
            s.changed.add("With these wishes the cards to get cost about " + BuilderWords.money(all) + ", more than your budget of " + BuilderWords.money(req.budget) + ".");
        LandBuilder.need(s, s.base);
        List<String> off = new ArrayList<>();
        for (String p : PILES) if (asked.contains(p) && s.count(p) != aim.get(p) && !p.equals("removal")) off.add(s.count(p) + " " + PILE_LABEL.get(p).toLowerCase(Locale.ROOT) + ", not " + aim.get(p));
        int answers = s.count("removal") + s.count("wipes"), want = aim.get("removal") + aim.get("wipes");
        if (asked.contains("removal") && answers != want) off.add(s.count("removal") + " removal, not " + aim.get("removal"));
        if (lands && s.base.total != s.lands0) off.add(s.base.total + " lands, not " + s.lands0);
        if (!off.isEmpty()) s.changed.add("I couldn't meet every number with the cards that fit your wishes: the deck has " + String.join("; ", off) + ".");
        s.locked.retainAll(asked);
        for (String p : PILES) if (!asked.contains(p)) { s.target.put(p, style.get(p)); s.high.put(p, Math.max(style.get(p), s.count(p))); s.low.put(p, 0); }
        s.relaxed = false;
        return s;
    }

    /** The best card for a free place, of this kind; first one that fits well, then any that may go in. */
    private static BuilderPool.Card one(State s, java.util.function.Predicate<BuilderPool.Card> kind) {
        if (s.shortlist == null) s.shortlist = shortlist(s);
        for (int round = 0; round < 3; round++) {
            s.relaxed = round > 0;
            BuilderPool.Card best = null;
            double top = NO / 2, left = left(s);
            for (BuilderPool.Card c : round < 2 ? s.shortlist : s.all) {
                if (c.land() || !kind.test(c) || round == 2 && !s.pool.get(c.id)) continue;
                double v = value(s, c, 999);
                if (v > top && affordable(s, c, left)) { top = v; best = c; }
            }
            if (best != null) return best;
        }
        return null;
    }

    /** A deck with too many cards (or cards that aren't allowed): what goes, the least useful first, until 100 are left. */
    static JsonObject trim(Req req, Map<String, Integer> cards) {
        Set<String> kept = new HashSet<>();
        for (String n : req.keep) kept.add(BuilderPool.key(n));
        State s = resume(req, cards);
        for (int i : new ArrayList<>(s.pinned)) if (!cards.keySet().stream().anyMatch(n -> BuilderPool.find(n) == s.all.get(i))) s.pinned.remove(i);
        com.google.gson.JsonArray cut = new com.google.gson.JsonArray();
        for (Map.Entry<String, Integer> e : cards.entrySet()) {
            BuilderPool.Card c = BuilderPool.find(e.getKey());
            if (c != null && s.commanders.contains(c)) continue;
            if (c == null) cut.add(gone(e.getKey(), e.getValue(), "Isn't allowed in Commander."));
            else if (!s.allows(c)) { cut.add(gone(c.name, e.getValue(), "Has a color " + s.cmdName() + " doesn't allow.")); if (s.in.get(c.id)) remove(s, c); else if (s.base.lands.contains(c)) LandBuilder.drop(s, s.base, c, true); }
            else if (!c.basic && e.getValue() > 1) cut.add(gone(c.name, e.getValue() - 1, "Only one copy is allowed."));
        }
        s.aimCost = s.style.curveTarget();
        while (spells(s) + s.base.total > s.size) {
            s.lands = lands(s);
            BuilderPool.Card land = s.base.total > s.lands || spells(s) == 0 ? LandBuilder.weakest(s, s.base) : null;
            if (land != null) { LandBuilder.drop(s, s.base, land, false); cut.add(gone(land.name, 1, "You have more lands than this deck needs.")); continue; }
            List<BuilderPool.Card> weak = weakest(s, null);
            BuilderPool.Card worst = weak.isEmpty() ? null : weak.get(0);
            if (worst == null) throw new Cant("Everything in this deck is marked as \"keep\", so I can't take anything out.");
            boolean full = s.target.containsKey(worst.pile()) && s.count(worst.pile()) > s.target.get(worst.pile());
            remove(s, worst);
            cut.add(gone(worst.name, 1, full ? "You have more than enough cards for that job (" + PILE_LABEL.get(worst.pile()) + ")." : s.plan.get(worst.id) ? "The weakest of the cards for your plan." : "Does little for " + s.cmdName() + "'s plan."));
        }
        JsonObject o = new JsonObject(), deck = new JsonObject();
        o.addProperty("ok", true);
        o.add("cut", cut);
        for (BuilderPool.Card c : s.picks) deck.addProperty(c.name, 1);
        for (BuilderPool.Card c : s.base.lands) deck.addProperty(c.name, s.base.count(c));
        o.add("deck", deck);
        o.addProperty("total", spells(s) + s.base.total + s.commanders.size());
        return o;
    }

    /** The spells of a deck, the one it misses least first; not = never this one. */
    private static List<BuilderPool.Card> weakest(State s, BuilderPool.Card not) {
        Map<BuilderPool.Card, Double> v = new HashMap<>();
        for (BuilderPool.Card c : new ArrayList<>(s.picks)) {
            if (s.pinned.contains(c.id) || c == not || c.land()) continue;
            remove(s, c);
            v.put(c, quality(s, c) + 0.35 * Math.max(-1, value(s, c, 1)));   // the card first, then how full its job is
            add(s, c);
        }
        List<BuilderPool.Card> l = new ArrayList<>(v.keySet());
        l.sort(Comparator.comparingDouble((BuilderPool.Card c) -> v.get(c)).thenComparing(c -> c.name));
        return l;
    }

    /**
     * One more card comes in: what could go, the best cut first. A land for a land; for a spell the weakest ones, one of them always a card
     * that does the same job, and a land when there are too many.
     */
    static List<BuilderPool.Card> cuts(State s, BuilderPool.Card in, int n) {
        s.aimCost = s.style.curveTarget();
        s.lands = lands(s);
        List<BuilderPool.Card> out = new ArrayList<>();
        if (in.land() && s.base.total >= s.lands || !in.land() && s.base.total > s.lands + 1) {
            List<BuilderPool.Card> gone = new ArrayList<>();
            while (out.size() < (in.land() ? n : 1) && gone.size() < 40) {
                BuilderPool.Card c = LandBuilder.weakest(s, s.base);
                if (c == null) break;
                LandBuilder.drop(s, s.base, c, false);
                gone.add(c);
                if (!out.contains(c)) out.add(c);
            }
            for (BuilderPool.Card c : gone) LandBuilder.take(s, s.base, c);   // only looked at
            if (in.land() && s.base.basics >= 8 && out.stream().noneMatch(c -> c.basic)) {   // a basic land is always a choice
                BuilderPool.Card most = null;
                for (BuilderPool.Card c : s.base.lands) if (c.basic && !s.pinned.contains(c.id) && (most == null || s.base.count(c) > s.base.count(most))) most = c;
                if (most != null) { if (out.size() >= n) out.remove(out.size() - 1); out.add(0, most); }
            }
            if (in.land()) return out;
        }
        if (!in.land()) add(s, in);
        List<BuilderPool.Card> l = weakest(s, in);
        if (!in.land()) remove(s, in);
        BuilderPool.Card twin = in.land() ? null : l.stream().filter(c -> c.pile().equals(in.pile())).findFirst().orElse(null);
        for (BuilderPool.Card c : l) {
            if (out.size() >= n) break;
            if (twin != null && !out.contains(twin) && out.size() == n - 1) out.add(twin);
            else if (!out.contains(c)) out.add(c);
        }
        return out;
    }

    private static JsonObject gone(String name, int n, String why) { JsonObject o = new JsonObject(); o.addProperty("name", name); o.addProperty("count", n); o.addProperty("why", why); return o; }

    /** What could stand in a card's place: the best cards left out that do the same job (three of them). */
    static List<BuilderPool.Card> instead(State s, BuilderPool.Card out, int n) {
        List<BuilderPool.Card> l = new ArrayList<>();
        if (out.basic) return l;
        if (out.land()) return s.base.instead(s, out, n);
        boolean was = s.in.get(out.id), relaxed = s.relaxed;
        if (was) remove(s, out);
        if (s.shortlist == null) s.shortlist = shortlist(s);
        List<BuilderPool.Card> from = s.shortlist;
        boolean win = out.pile().equals("win") || out.pile().equals("plan");
        double[] v = new double[s.all.size()];
        for (int round = 0; round < 2 && l.size() < n; round++) for (BuilderPool.Card c : round == 0 ? from : s.all) {   // the whole pool only when the shortlist runs dry
            s.relaxed = relaxed || round == 1;
            if (c == out || round == 1 && (!s.pool.get(c.id) || l.contains(c)) || !(c.pile().equals(out.pile()) || win && (c.pile().equals("win") || c.pile().equals("plan")))) continue;
            double x = value(s, c, 1);
            if (x <= NO / 2 || s.req.budget != null && s.req.budget > 0 && !s.noBudget && s.price(c) > 0 && s.spent + s.price(c) > Math.max(s.req.budget, was ? s.spent + s.price(out) : 0)) continue;
            v[c.id] = x;
            l.add(c);
        }
        l.sort(Comparator.comparingDouble(c -> -v[c.id]));
        if (was) add(s, out);
        s.relaxed = relaxed;
        return new ArrayList<>(l.subList(0, Math.min(n, l.size())));
    }
}
