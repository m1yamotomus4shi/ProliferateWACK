// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Deck Builder, the questions around a deck: the ways to play a commander, what changed between two decks and why, which card goes when
 * one more comes in, and how much of a deck the player owns.
 */
final class BuilderMore {
    private BuilderMore() {}

    // ------------------------------------------------------------------ the ways to play a commander

    private record Way(DeckBuilder.State s, DeckBuilder.Suits by) {}

    /** Three to five plans that suit this commander and really make different decks, the best first; each with three cards only it plays. */
    static JsonObject ways(DeckBuilder.Req q) {
        List<CommanderList.Kind> wish = CommanderList.kinds(q);
        DeckBuilder.State first = DeckBuilder.solve(copy(q));
        List<Way> l = new ArrayList<>();
        l.add(new Way(first, null));
        List<DeckBuilder.Suits> suits = DeckBuilder.suits(first.commanders, first.wants);
        Map<OptimizerStyles.Style, DeckBuilder.State> built = new java.util.HashMap<>();
        for (int pass = 0; pass < 2; pass++) for (DeckBuilder.Suits x : suits) {   // the second time less strict, only until there are three
            if (l.size() >= (pass == 0 ? 5 : 3) || built.size() >= 9) break;
            boolean good = x.style().id().equals(OptimizerStyles.GOOD);
            if (x.style() == first.style || x.style() == first.style2 && wish.size() == 2 || !good && x.fit() < (pass == 0 ? l.size() < 3 ? 0.35 : 0.5 : 0.15) || good && pass == 0 || l.stream().anyMatch(w -> w.by() == x)) continue;
            DeckBuilder.State s = built.get(x.style());
            if (s == null) {
                DeckBuilder.Req r = copy(q);
                r.style = x.style().id(); r.style2 = null; r.tribe = null;
                try { s = DeckBuilder.solve(r); } catch (DeckBuilder.Cant c) { continue; }
                built.put(x.style(), s);
            }
            if (s.style != x.style()) continue;   // no creature type to build around after all
            final DeckBuilder.State now = s;
            if (l.stream().anyMatch(w -> same(w.s(), now) > 0.8)) continue;   // another name for the same deck
            l.add(new Way(s, x));
        }
        JsonArray a = new JsonArray();
        for (Way w : l) {
            DeckBuilder.State s = w.s();
            JsonObject o = BuilderAnswer.style(s);
            o.addProperty("best", w == l.get(0));
            o.addProperty("why", w.by() != null ? w.by().why() : s.styleWhy != null ? s.styleWhy : "The plan you chose.");
            if (w.by() != null && w.by().why().isEmpty()) o.addProperty("why", "A less usual way to play " + s.cmdName() + ".");
            o.add("cards", samples(s, l.stream().map(Way::s).toList()));
            Tally t = tally(s);
            o.add("count", t.json());
            if (q.owned != null) o.addProperty("yours", t.mine());
            a.add(o);
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("commander", first.commanders.get(0).name);
        o.add("ways", a);
        o.add("good", BuilderPage.good(suits));
        return o;
    }

    /** Three cards that show what this deck is about, best those none of the others plays. */
    private static JsonArray samples(DeckBuilder.State s, List<DeckBuilder.State> all) {
        BitSet others = new BitSet(), on = BuilderPool.onPlan(s.style, s.tribe, Set.of());
        for (DeckBuilder.State x : all) if (x != s) others.or(x.in);
        List<BuilderPool.Card> c = new ArrayList<>(s.picks);
        c.removeIf(x -> x.land());
        c.sort(Comparator.comparingInt((BuilderPool.Card x) -> (on.get(x.id) ? 0 : 2) + (others.get(x.id) ? 1 : 0)).thenComparingDouble(x -> -s.score[x.id]).thenComparing(x -> x.name));
        List<BuilderPool.Card> three = c.subList(0, Math.min(3, c.size()));
        Map<Integer, String> whys = BuilderAnswer.whys(s, three);
        JsonArray cards = new JsonArray();
        for (BuilderPool.Card x : three) cards.add(BuilderAnswer.card(s, x, x.pile(), 1, whys.get(x.id)));
        return cards;
    }

    /** The part of the nonland cards two decks share. */
    private static double same(DeckBuilder.State a, DeckBuilder.State b) {
        int n = 0, both = 0;
        for (BuilderPool.Card c : a.picks) if (!c.land()) { n++; if (b.in.get(c.id)) both++; }
        return both / (double) Math.max(1, n);
    }

    private static DeckBuilder.Req copy(DeckBuilder.Req q) {
        DeckBuilder.Req r = new DeckBuilder.Req();
        r.commanders = new ArrayList<>(q.commanders); r.style = q.style; r.style2 = q.style2; r.tribe = q.tribe; r.name = q.name;
        r.bracket = q.bracket; r.asked = q.asked; r.version = q.version; r.mine = q.mine; r.stop = q.stop; r.budget = q.budget;
        r.cap = q.cap; r.noGc = q.noGc; r.slots = new java.util.HashMap<>(q.slots); r.owned = q.owned; r.keep = new ArrayList<>(q.keep); r.never = new ArrayList<>(q.never); r.data = q.data;
        return r;
    }

    // ------------------------------------------------------------------ how much of it is the player's

    /** All 100 places of a deck, counted as the finished deck counts them: whose the cards are, and what the others cost. */
    record Tally(int yours, int ticked, int basics, int buy, double cost, int noPrice, Map<String, Integer> piles) {
        int mine() { return yours + ticked; }
        JsonObject json() {
            JsonObject o = new JsonObject(), p = new JsonObject();
            o.addProperty("yours", yours);      // loose or in a binder
            o.addProperty("ticked", ticked);    // in a deck that may be used
            o.addProperty("basics", basics);    // basic lands the player has not got
            o.addProperty("buy", buy);
            o.addProperty("cost", Math.round(cost * 100) / 100.0);
            o.addProperty("noPrice", noPrice);
            piles.forEach(p::addProperty);
            o.add("piles", p);
            return o;
        }
    }
    static Tally tally(DeckBuilder.State s) {
        int yours = 0, ticked = 0, basics = 0, buy = 0, noPrice = 0;
        double cost = 0;
        Map<String, Integer> piles = new java.util.TreeMap<>();
        List<BuilderPool.Card> l = new ArrayList<>(s.commanders);
        l.addAll(DeckBuilder.main(s));
        for (BuilderPool.Card c : l) {
            boolean lead = s.commanders.contains(c);
            int n = lead ? 1 : s.base.count(c);
            if (!lead) piles.merge(c.pile(), n, Integer::sum);
            if (c.basic) {
                int have = s.req.owned == null ? 0 : Math.min(n, s.req.owned.getOrDefault(BuilderPool.key(c.name), 0));
                yours += have;
                basics += n - have;
            }
            else if (s.owns(c)) { if (s.req.mine != null && s.req.mine.onlyInDecks(c)) ticked += n; else yours += n; }
            else {
                buy += n;
                double p = s.price(c);
                if (Double.isNaN(p)) noPrice += n; else cost += p * n;
            }
        }
        return new Tally(yours, ticked, basics, buy, cost, noPrice, piles);
    }

    /** The numbers of some ways to play ("style|type|second style") with every wish as it is now; each is the deck "build" would give. */
    static JsonObject counts(DeckBuilder.Req q, List<String> ways) {
        JsonObject o = new JsonObject(), a = new JsonObject();
        Map<String, DeckBuilder.State> l = new java.util.LinkedHashMap<>();
        for (String w : ways.subList(0, Math.min(8, ways.size()))) {
            String[] p = (w + "|||").split("\\|", -1);
            DeckBuilder.Req r = copy(q);
            r.style = p[0].isEmpty() ? null : p[0]; r.tribe = p[1].isEmpty() ? null : p[1]; r.style2 = p[2].isEmpty() ? null : p[2];
            try { l.put(w, DeckBuilder.solve(r)); } catch (DeckBuilder.Cant c) { a.add(w, com.google.gson.JsonNull.INSTANCE); }
        }
        l.forEach((w, s) -> {
            JsonObject x = tally(s).json();
            x.add("cards", samples(s, List.copyOf(l.values())));
            BuilderAnswer.thin(x, s);
            a.add(w, x);
        });
        o.addProperty("ok", true);
        o.add("counts", a);
        return o;
    }

    /** The exact numbers for the commanders the page shows; each deck is built once and then remembered for this collection. */
    static JsonObject yours(DeckBuilder.Req q) {
        if (q.owned == null) throw new DeckBuilder.Cant("Your collection isn't part of this request.");
        CommanderList.Yours y = CommanderList.Yours.of(q);
        List<CommanderList.Kind> kinds = CommanderList.kinds(q);
        JsonArray a = new JsonArray();
        for (String n : q.commanders.subList(0, Math.min(24, q.commanders.size()))) {
            BuilderPool.Card c = BuilderPool.find(n);
            if (c == null) continue;
            Integer have = q.owned.isEmpty() ? Integer.valueOf(0) : y.known(c, kinds, q);
            if (have == null) {
                DeckBuilder.Req r = copy(q);
                r.commanders = new ArrayList<>(List.of(n));
                r.version = 0; r.slots = new java.util.HashMap<>();
                r.keep.removeIf(k -> { BuilderPool.Card x = BuilderPool.find(k); return x == null || x == c || (x.mask & ~c.mask) != 0; });   // must-have cards of other colours can't go in
                try { have = tally(DeckBuilder.solve(r)).mine(); } catch (DeckBuilder.Cant x) { continue; }
                y.put(c, kinds, q, have);
            }
            JsonObject o = new JsonObject();
            o.addProperty("name", c.name);
            o.addProperty("have", have);
            o.addProperty("of", 100);
            a.add(o);
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.add("yours", a);
        return o;
    }

    // ------------------------------------------------------------------ one more card: which one goes

    /** add = the card that comes in; the three cards the deck misses least, each with the reason, the one to take first. */
    static JsonObject cuts(DeckBuilder.Req q, Map<String, Integer> cards, String add) {
        BuilderPool.Card in = BuilderPool.find(add == null ? "" : add);
        if (add == null || cards.isEmpty()) throw new DeckBuilder.Cant("Say which card should come in (\"add\") and send the deck as it is now (\"deck\").");
        if (in == null) throw new DeckBuilder.Cant(add + " isn't a card a Commander deck may play.");
        q.keep = new ArrayList<>(q.keep);
        List<String> kept = List.copyOf(q.keep);
        DeckBuilder.State s = DeckBuilder.resume(q, cards);
        if (s.commanders.contains(in)) throw new DeckBuilder.Cant(in.name + " already leads this deck.");
        if (!s.allows(in)) throw new DeckBuilder.Cant(in.name + " has a color " + s.cmdName() + " doesn't allow.");
        if (!in.basic && (s.in.get(in.id) || s.base.lands.contains(in))) throw new DeckBuilder.Cant(in.name + " is already in this deck.");
        s.pinned.clear();
        for (String k : kept) { BuilderPool.Card c = BuilderPool.find(k); if (c != null) s.pinned.add(c.id); }
        List<BuilderPool.Card> out = DeckBuilder.cuts(s, in, 3);
        if (out.isEmpty()) throw new DeckBuilder.Cant("Everything in this deck is marked as \"keep\", so I can't take anything out.");
        JsonArray a = new JsonArray();
        for (BuilderPool.Card c : out) {
            JsonObject o = BuilderAnswer.card(s, c, c.pile(), 1, BuilderAnswer.why(s, c));
            o.addProperty("because", because(s, c, in));
            a.add(o);
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.add("add", BuilderAnswer.card(s, in, in.pile(), 1, BuilderAnswer.why(s, in)));
        int now = s.commanders.size() + s.base.total;
        for (BuilderPool.Card c : s.picks) if (!c.land()) now++;
        o.addProperty("full", now >= 100);   // false: there is still room, nothing has to go
        o.add("cuts", a);
        return o;
    }

    private static String because(DeckBuilder.State s, BuilderPool.Card c, BuilderPool.Card in) {
        if (c.basic) return "You have " + s.base.count(c) + " of these, so one less hurts little.";
        if (c.land()) return in.land() ? "It is the land this deck needs least." : "You have more lands than this deck needs.";
        String g = BuilderAnswer.group(c.pile());
        Integer want = s.target.get(c.pile());
        if (want != null && s.count(c.pile()) > want) return "You have more than enough cards for that job (" + BuilderAnswer.GROUP_NAME.get(g).toLowerCase(java.util.Locale.ROOT) + ").";
        if (c.pile().equals(in.pile()) && want != null) return "It does the same job as " + DeckBuilder.shortName(in.name) + ".";
        if (!s.plan.get(c.id) && !s.text.get(c.id) && want == null) return "It does little for " + s.cmdName() + "'s plan.";
        if (c.cost() >= 6) return "It costs a lot for what it does here.";
        return want != null ? "The weakest of your cards for that job (" + BuilderAnswer.GROUP_NAME.get(g).toLowerCase(java.util.Locale.ROOT) + ")." : "The weakest of the cards for your plan.";
    }

    // ------------------------------------------------------------------ what changed between two decks

    /** The wishes are those of the new deck. Pairs: this one goes out for that one, and why; what has no partner stands alone. */
    static JsonObject compare(DeckBuilder.Req q, Map<String, Integer> before, Map<String, Integer> after) {
        if (before.isEmpty() || after.isEmpty()) throw new DeckBuilder.Cant("Send both decks: \"before\" and \"after\".");
        List<String> keep = List.copyOf(q.keep);
        Set<String> never = new java.util.HashSet<>(), wanted = new java.util.HashSet<>();
        for (String x : q.never) never.add(BuilderPool.key(x));
        for (String x : keep) wanted.add(BuilderPool.key(x));
        DeckBuilder.State s = DeckBuilder.resume(q, after);
        List<BuilderPool.Card> out = new ArrayList<>(), in = new ArrayList<>();
        JsonObject lands = new JsonObject();
        Set<BuilderPool.Card> a = cards(before.keySet()), b = cards(after.keySet());
        for (BuilderPool.Card c : a) if (!c.basic && !b.contains(c)) out.add(c);
        for (BuilderPool.Card c : b) if (!c.basic && !a.contains(c)) in.add(c);
        for (String n : List.of("Plains", "Island", "Swamp", "Mountain", "Forest", "Wastes")) {
            int d = after.getOrDefault(n, 0) - before.getOrDefault(n, 0);
            if (d != 0) lands.addProperty(n, d);
        }
        Comparator<BuilderPool.Card> order = Comparator.comparingDouble((BuilderPool.Card c) -> -s.score[c.id]).thenComparing(c -> c.name);
        in.sort(order); out.sort(order);
        JsonArray pairs = new JsonArray();
        for (int round = 0; round < 3; round++) for (BuilderPool.Card x : List.copyOf(in)) {   // the same job, then the same group, then any two spells
            BuilderPool.Card best = null;
            double least = 99;
            for (BuilderPool.Card y : out) {
                if (round == 0 ? !y.pile().equals(x.pile()) : round == 1 ? !BuilderAnswer.group(y.pile()).equals(BuilderAnswer.group(x.pile())) : y.land() != x.land()) continue;
                double d = Math.abs(y.info.printed() - x.info.printed()) + (y.rules.getType().isCreature() == x.rules.getType().isCreature() ? 0 : 1.5);
                if (d < least) { least = d; best = y; }
            }
            if (best == null) continue;
            JsonObject o = new JsonObject();
            o.add("out", BuilderAnswer.card(s, best, best.pile(), 1, BuilderAnswer.why(s, best)));
            o.add("in", BuilderAnswer.card(s, x, x.pile(), 1, BuilderAnswer.why(s, x)));
            o.addProperty("why", why(s, best, x, never, wanted));
            pairs.add(o);
            in.remove(x); out.remove(best);
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("changed", pairs.size() + Math.max(in.size(), out.size()));
        o.add("pairs", pairs);
        o.add("in", list(s, in)); o.add("out", list(s, out));
        o.add("basics", lands);
        return o;
    }

    private static Set<BuilderPool.Card> cards(Collection<String> names) { Set<BuilderPool.Card> l = new LinkedHashSet<>(); for (String n : names) { BuilderPool.Card c = BuilderPool.find(n); if (c != null) l.add(c); } return l; }
    private static JsonArray list(DeckBuilder.State s, List<BuilderPool.Card> l) { JsonArray a = new JsonArray(); for (BuilderPool.Card c : l) a.add(BuilderAnswer.card(s, c, c.pile(), 1, BuilderAnswer.why(s, c))); return a; }

    private static String why(DeckBuilder.State s, BuilderPool.Card out, BuilderPool.Card in, Set<String> never, Set<String> wanted) {
        String o = DeckBuilder.shortName(out.name);
        double po = s.price(out), pi = s.price(in);
        if (never.contains(BuilderPool.key(out.name))) return "You didn't want " + o + ".";
        if (wanted.contains(BuilderPool.key(in.name))) return "You asked for it.";
        if (!s.allows(out)) return o + " has a color this commander doesn't allow.";
        if (s.gameChanger(out) && !s.gameChanger(in) && s.gc >= BracketAnalyzer.gcLimit(s.req.bracket)) return o + " is too strong for the strength you chose.";
        if (s.gameChanger(in) && !s.gameChanger(out)) return "One of the strongest cards there are, for a stronger deck.";
        if (s.req.owned != null && s.owns(in) && !s.owns(out)) return "You already own this one.";
        if (s.req.budget != null && !Double.isNaN(po) && !Double.isNaN(pi) && po > pi + 0.25) return "About " + BuilderWords.money(pi) + " instead of " + BuilderWords.money(po) + ".";
        String a = BuilderAnswer.group(out.pile()), b = BuilderAnswer.group(in.pile());
        if (!a.equals(b)) return "One more for \"" + BuilderAnswer.GROUP_NAME.get(b) + "\", one less for \"" + BuilderAnswer.GROUP_NAME.get(a) + "\".";
        boolean x = s.plan.get(in.id), y = s.plan.get(out.id);
        if (x && !y && !in.land()) return "Goes better with " + s.cmdName() + "'s plan.";
        if (!in.land() && in.info.printed() < out.info.printed()) return "The same job for " + (out.info.printed() - in.info.printed()) + " mana less.";
        if (s.score[in.id] > s.score[out.id] + 0.02) return in.land() ? "The better land for these colors." : "Does more for this deck.";
        return "Another good card for the same job.";
    }
}
