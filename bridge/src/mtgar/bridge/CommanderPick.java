// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.deck.DeckFormat;

/**
 * Deck Builder: five commanders for the chosen colours and style, different from each other, with one plain sentence each. Score:
 * does its text (or do its decks) support the style, are there enough cards for it (in the collection when only own cards count), how
 * popular it is, is it owned; for a beginner also how easy it is to play.
 */
final class CommanderPick {
    private CommanderPick() {}

    /** req: colours ("WU" or "" = any, "C" = colourless), style, tribe, bracket, budget, owned, never; beginner = simple ones first. */
    static JsonObject suggest(DeckBuilder.Req q, String colours, boolean beginner, int n) {
        String changed = null;
        JsonObject o = suggest(q, colours, beginner, n, false);
        boolean only = q.budget != null && q.budget <= 0, asks = q.style != null || q.style2 != null || q.tribe != null;
        if (!has(o) && (only || q.budget != null)) {   // nothing of the player's own (or no price) fits: then commanders to get
            JsonObject x = suggest(q, colours, beginner, n, true);
            if (has(x)) { o = x; changed = only ? "None of your own cards can lead such a deck, so these are commanders to get, picked to go with the cards you have." : "I found none that surely fits your budget, so look at the price of each."; }
        }
        if (!has(o) && asks && !o.has("typo")) {
            String style = q.style, tribe = q.tribe, two = q.style2;
            q.style = null; q.tribe = null; q.style2 = null;
            JsonObject x = suggest(q, colours, beginner, n, true);
            q.style = style; q.tribe = tribe; q.style2 = two;
            if (has(x)) { changed = o.get("error").getAsString().replaceFirst("\\. Try .*", "") + ", so these are the best ones in " + (mask(colours) < 0 ? "any colors." : "these colors."); o = x; }
        }
        if (changed != null) { JsonArray a = new JsonArray(); a.add(changed); o.add("changed", a); }
        return o;
    }

    /** 0-1: how well this commander suits a plan; type only for Tribal. */
    static double fit(BuilderPool.Card c, BuilderPool.Wants w, OptimizerStyles.Style st, String type) {
        if (st.id().equals(OptimizerStyles.TRIBAL))
            return type == null ? 0 : w.tribes.containsAll(BuilderPool.both(type)) ? 1 : c.rules.getType().getCreatureTypes().contains(type) ? 0.35 : BuilderPool.CHOSEN_TYPE.matcher(c.hay).find() ? 0.5 : 0;
        if (st.id().equals(OptimizerStyles.GOOD)) return 0.5;
        double plays = BuilderPool.plays(c.name, st.id());
        boolean says = BuilderStyles.asks(st, w.text);
        return plays < 0 ? (says ? 0.75 : 0) : (says ? 0.4 : 0) + 0.6 * Math.min(1, plays);
    }

    private static boolean has(JsonObject o) { return o.has("commanders"); }

    private static JsonObject suggest(DeckBuilder.Req q, String colours, boolean beginner, int n, boolean loosely) {
        List<BuilderPool.Card> all = BuilderPool.cards();
        OptimizerStyles.Style style = BuilderStyles.byId(q.style);
        String tribe = q.tribe == null || q.tribe.isBlank() ? null : Character.toUpperCase(q.tribe.trim().charAt(0)) + q.tribe.trim().substring(1);
        if (tribe != null && !BuilderPool.isType(tribe)) {
            String one = tribe.endsWith("ves") ? tribe.substring(0, tribe.length() - 3) + "f" : tribe.replaceFirst("s$", "");
            if (!BuilderPool.isType(one)) { JsonObject o = cant("I don't know the creature type \"" + q.tribe + "\"."); o.addProperty("typo", true); return o; }
            tribe = one;
        }
        OptimizerStyles.Style second = BuilderStyles.byId(q.style2);
        if (tribe != null && (style == null || !style.id().equals(OptimizerStyles.TRIBAL))) { if (second == null) second = style; style = OptimizerStyles.byId(OptimizerStyles.TRIBAL); }
        if (style == null) { style = second; second = null; }
        final OptimizerStyles.Style also = second == style ? null : second;
        int want = mask(colours);
        boolean only = !loosely && q.budget != null && q.budget <= 0;
        boolean mine = q.owned != null && !q.owned.isEmpty();
        if (only && !mine) return cant("You chose \"only my cards\", but your collection is empty. Add your cards first, or allow cards to buy.");
        BitSet owned = new BitSet();
        if (mine) for (BuilderPool.Card c : all) if (q.owned.getOrDefault(BuilderPool.key(c.name), 0) > 0 && !c.land()) owned.set(c.id);
        Set<String> never = new HashSet<>();
        for (String x : q.never) never.add(BuilderPool.key(x));

        record Pick(BuilderPool.Card c, double v, String main, OptimizerStyles.Style style, String tribe) {}
        List<Pick> l = new ArrayList<>(), loose = new ArrayList<>();
        Map<Integer, BitSet> byMask = new HashMap<>();
        for (BuilderPool.Card c : all) {
            if (!DeckFormat.Commander.isLegalCommander(c.rules) || c.rules.canBeBackground() || never.contains(BuilderPool.key(c.name))) continue;
            if (want >= 0 && (want == 0 ? c.mask != 0 : c.mask != want)) continue;
            boolean has = mine && q.owned.getOrDefault(BuilderPool.key(c.name), 0) > 0;
            if (only && !has) continue;
            if (!loosely && q.budget != null && q.budget > 0 && !has) { OptimizerPrices.Quote p = OptimizerPrices.quote(c.name); if (p == null || p.usd() == null || p.usd() > 0.35 * q.budget) continue; }
            if (over(c, q)) continue;
            BuilderPool.Wants w = BuilderPool.wants(List.of(c.rules));
            if (w.features.isEmpty() && w.tribes.isEmpty()) continue;          // nothing to build around
            OptimizerStyles.Style st = style;
            double fit;
            String type = tribe;
            if (st == null) { DeckBuilder.Suits b = DeckBuilder.suits(List.of(c), w).get(0); st = b.style(); fit = Math.min(1, b.fit()); if (st.id().equals(OptimizerStyles.TRIBAL)) type = DeckBuilder.tribeOf(List.of(c), w, c.mask); }
            else if (st.id().equals(OptimizerStyles.TRIBAL)) {
                if (type == null) type = w.tribes.isEmpty() ? null : DeckBuilder.tribeOf(List.of(c), w, c.mask);
                if (type == null) continue;
                fit = fit(c, w, st, type);
            } else fit = fit(c, w, st, null);
            if (fit < 0.1) continue;
            if (also != null && also != st) {                              // two plans in one deck: it has to suit both
                double two = also.id().equals(OptimizerStyles.TRIBAL) ? w.tribes.isEmpty() ? 0 : 1 : fit(c, w, also, null);
                if (two < 0.3 || fit < 0.3) continue;
                fit = 0.35 * (fit + two) + 0.3 * Math.min(fit, two);
            }
            double enough = 1;
            if (mine) {
                BitSet can = byMask.computeIfAbsent(c.mask, m -> { BitSet b = new BitSet(); for (int i = owned.nextSetBit(0); i >= 0; i = owned.nextSetBit(i + 1)) if ((all.get(i).mask & ~m) == 0) b.set(i); return b; });
                BitSet plan = (BitSet) can.clone();
                plan.and(BuilderPool.onPlan(st, type, Set.of()));
                enough = 0.5 * Math.min(1, can.cardinality() / 90.0) + 0.5 * Math.min(1, plan.cardinality() / 30.0);
                if (only && can.cardinality() < 63) continue;                  // not enough cards for a whole deck
            }
            double v = 0.40 * fit + (mine ? 0.35 : 0.05) * enough + 0.30 * Math.min(1, 1.15 * c.pop) + (has ? 0.12 : 0) + (beginner ? 0.22 * (CommanderLevel.HIGHEST - CommanderList.lead(c).level.level()) / 4 : 0) - (c.info.printed() >= 7 ? 0.05 : 0);
            if (only && Integer.bitCount(c.mask) >= 3) {                       // many colours need lands that make several of them
                int lands = 0, many = Integer.bitCount(c.mask);
                for (BuilderPool.Card x : all) if (x.land() && !x.basic && (x.mask & ~c.mask) == 0 && Integer.bitCount(OptimizerPlan.makes(x.rules, c.mask)) >= 2 && q.owned.getOrDefault(BuilderPool.key(x.name), 0) > 0) lands++;
                v -= 0.35 * Math.max(0, 1 - lands / (5.0 * (many - 1)));
            }
            String main = st.id() + (type == null ? "" : type);
            double top = 0;
            if (style != null) for (int i = 0; i < w.features.size(); i++) if (w.weights.get(i) > top) { top = w.weights.get(i); main = w.features.get(i).id(); }
            (fit < 0.3 ? loose : l).add(new Pick(c, v, main, st, type));
        }
        loose.sort(Comparator.comparingDouble((Pick p) -> -p.v()).thenComparing(p -> p.c().name));
        for (Pick p : loose) if (l.size() < n) l.add(p);   // few commanders really suit this: the next best ones, last
        if (l.isEmpty()) return cant(only ? "None of your own cards can lead such a deck: it needs a legendary creature in these colors and enough cards to go with it. Try other colors, or allow a few cards to buy."
                : "I found no commander in " + (want < 0 ? "any colors" : BuilderWords.colours(want)) + (style == null ? "" : " that suits " + (tribe != null ? DeckBuilder.many(tribe) : BuilderStyles.plain(style).name()) + (also == null ? "" : " and " + BuilderStyles.plain(also).name())) + ". Try other colors or another style.");
        l.sort(Comparator.comparingDouble((Pick p) -> -p.v()).thenComparing(p -> p.c().name));
        List<Pick> out = new ArrayList<>();
        Map<String, Integer> same = new HashMap<>();
        Set<String> who = new HashSet<>();
        for (int pass = 0; pass < 2; pass++) for (Pick p : l) {
            if (out.size() >= n) break;
            String person = p.c().name.replaceFirst(",.*| of .*| the .*", "");   // never two versions of the same character
            if (out.contains(p) || pass == 0 && (same.getOrDefault(p.main(), 0) >= 2 || who.contains(person))) continue;
            // the last place goes to a little-known one, if a good one is there
            if (pass == 0 && out.size() == n - 1 && p.c().rank > 0 && p.c().rank < 4000 && p.v() > 0) {
                Pick rare = l.stream().filter(x -> x.c().rank > 4000 && !out.contains(x) && x.v() > p.v() - 0.17 && same.getOrDefault(x.main(), 0) < 2).findFirst().orElse(null);
                if (rare != null) { out.add(rare); break; }
            }
            out.add(p);
            same.merge(p.main(), 1, Integer::sum);
            who.add(person);
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        JsonArray a = new JsonArray();
        for (Pick p : out) {
            JsonObject x = new JsonObject();
            x.addProperty("name", p.c().name);
            x.addProperty("colours", BuilderAnswer.letters(p.c().mask));
            x.addProperty("cost", p.c().info.printed());
            x.addProperty("why", sentence(p.c()));
            x.addProperty("style", p.style().id());
            x.addProperty("styleLabel", p.tribe() != null && p.style().id().equals(OptimizerStyles.TRIBAL) ? DeckBuilder.many(p.tribe()) : p.style().label());
            x.addProperty("styleName", BuilderStyles.name(p.style(), p.tribe()));
            if (also != null) x.addProperty("also", also.id());
            if (p.tribe() != null && p.style().id().equals(OptimizerStyles.TRIBAL)) x.addProperty("tribe", p.tribe());
            if (mine) x.addProperty("owned", q.owned.getOrDefault(BuilderPool.key(p.c().name), 0) > 0);
            CommanderList.lead(p.c()).tell(x);
            OptimizerPrices.Quote pr = OptimizerPrices.quote(p.c().name);
            if (pr != null && pr.usd() != null) x.addProperty("price", pr.usd());
            a.add(x);
        }
        o.add("commanders", a);
        return o;
    }

    private static JsonObject cant(String why) { JsonObject o = AppServer.error(why); o.addProperty("cant", true); return o; }

    private static boolean over(BuilderPool.Card c, DeckBuilder.Req q) {
        return BracketAnalyzer.analyze(List.of(new BracketAnalyzer.Card(c.name, 1, Optimizer.oracle(c.rules), true, false)), q.data).get("bracket").getAsInt() > q.bracket;
    }

    /** "WU" -> 3; "C" -> 0; empty = -1 (any). */
    static int mask(String colours) {
        if (colours == null || colours.isBlank()) return -1;
        int m = 0;
        for (char ch : colours.toUpperCase().toCharArray()) { int i = "WUBRG".indexOf(ch); if (i >= 0) m |= 1 << i; }
        return m;
    }

    /** One plain sentence: what this commander does or likes. */
    static String sentence(BuilderPool.Card c) { return sentence(c, null); }
    /** type = the creature type the player asked for: of several it helps, that one is named. */
    static String sentence(BuilderPool.Card c, String type) {
        BuilderPool.Wants w = BuilderPool.wants(List.of(c.rules));
        List<String> t = List.copyOf(w.tribes);
        String helps = type != null ? DeckBuilder.many(type) : t.isEmpty() ? null : DeckBuilder.many(t.size() == 2 ? t.get(0) + " and " + t.get(1) : t.get(0));
        return CommanderSays.sentence(BuilderPool.own(c.rules), Optimizer.oracle(c.rules), helps, String.valueOf(c.power), String.valueOf(c.toughness));
    }
}
