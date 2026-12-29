// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

/** Deck Builder: a finished build as the page gets it: the cards with their jobs and reasons, how the deck wins, the numbers. */
final class BuilderAnswer {
    private BuilderAnswer() {}

    static JsonObject of(DeckBuilder.State s) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("estimated", true);
        forge.deck.Deck deck = DeckBuilder.deck(s);
        o.addProperty("name", deck.getName());
        JsonArray cmds = new JsonArray();
        for (BuilderPool.Card c : s.commanders) cmds.add(card(s, c, "commander", 1, commanderWhy(c)));
        o.add("commanders", cmds);
        o.addProperty("colours", letters(s.mask));
        JsonObject st = style(s);
        if (s.styleWhy != null) st.addProperty("why", s.styleWhy);   // only when the app chose it
        o.add("style", st);
        JsonObject b = DeckBuilder.bracket(s), bb = new JsonObject();
        for (String k : List.of("bracket", "name", "label", "reasons", "gameChangers", "combos", "extraTurns")) if (b.has(k)) bb.add(k, b.get(k));
        bb.addProperty("asked", s.req.asked == 0 ? s.req.bracket : s.req.asked);
        o.add("bracket", bb);

        // the cards, pile by pile
        List<BuilderPool.Card> main = DeckBuilder.main(s);
        List<String> order = List.of("plan", "win", "draw", "ramp", "removal", "wipes", "protection", "lands");
        main.sort(Comparator.comparingInt((BuilderPool.Card c) -> order.indexOf(c.pile())).thenComparingInt(c -> c.basic ? 99 : c.info.printed()).thenComparing(c -> c.name));
        JsonArray cards = new JsonArray();
        int own = 0, buy = 0, unknown = 0;
        double cost = 0;
        Map<Integer, String> whys = whys(s, main);
        for (BuilderPool.Card c : main) {
            int n = s.base.count(c);
            JsonObject x = card(s, c, c.pile(), n, whys.get(c.id));
            JsonArray in = new JsonArray();
            for (BuilderPool.Card i : DeckBuilder.instead(s, c, 3)) in.add(card(s, i, i.pile(), 1, why(s, i)));
            x.add("instead", in);
            cards.add(x);
        }
        List<BuilderPool.Card> all = new ArrayList<>(s.commanders);
        all.addAll(main);
        for (BuilderPool.Card c : all) {
            int n = c.basic ? s.base.count(c) : 1;
            if (s.owns(c)) { own += n; continue; }
            buy += n;
            double p = s.price(c);
            if (Double.isNaN(p)) unknown++; else cost += n * p;
        }
        o.add("cards", cards);
        o.addProperty("total", deck.getMain().countAll() + s.commanders.size());

        JsonArray slots = new JsonArray();
        slots.add(slot(s, "lands", s.base.total, s.lands, s.landsLocked));
        for (String p : List.of("ramp", "draw", "removal", "wipes", "protection")) {
            int extra = p.equals("removal") ? s.count("wipes") : 0;   // the slider "removal" holds the wipes too
            slots.add(slot(s, p, s.count(p) + extra, s.target.get(p) + (p.equals("removal") ? s.target.get("wipes") : 0), s.locked.contains(p)));
        }
        o.add("slots", slots);

        JsonObject m = new JsonObject();
        m.addProperty("owned", own);
        m.addProperty("missing", buy);
        m.addProperty("cost", Math.round(cost * 100) / 100.0);
        m.addProperty("noPrice", unknown);
        if (s.req.budget != null) m.addProperty("budget", s.req.budget);
        long at = 0;
        for (BuilderPool.Card c : all) { OptimizerPrices.Quote q = OptimizerPrices.quote(c.name); if (q != null && q.usd() != null) at = at == 0 ? q.at() : Math.min(at, q.at()); }
        if (at > 0) m.addProperty("pricesFrom", at);
        m.addProperty("text", (s.req.owned == null ? (unknown == all.size() || cost == 0 ? "" : "All cards together cost about " + BuilderWords.money(cost) + ".")
                : own + " of 100 from your cards" + (buy == 0 ? "." : ", " + buy + " to get" + (cost > 0 ? " (about " + BuilderWords.money(cost) + ")" : "") + "."))
                + (unknown > 0 && cost > 0 ? " I have no price for " + unknown + " of them." : ""));
        StringBuilder list = new StringBuilder();   // the shopping list, as every shop's "paste your list" box reads it
        for (BuilderPool.Card c : all) if (!s.owns(c)) list.append("1 ").append(c.name).append('\n');
        m.addProperty("list", list.toString());
        o.add("money", m);
        if (s.req.mine != null) o.add("takes", s.req.mine.takes(s, all));

        o.add("plan", plan(s));
        JsonObject mana = new JsonObject();
        double sum = 0;
        int n = 0, late = 0, sharp = 0;
        for (BuilderPool.Card c : s.picks) if (!c.land()) { n++; sum += c.info.printed(); if (s.base.miss(c, true) > 0) late++; if (s.base.miss(c, false) > 0) sharp++; }
        mana.addProperty("average", Math.round(100 * sum / Math.max(1, n)) / 100.0);
        JsonObject src = new JsonObject();
        for (int i = 0; i < 5; i++) if ((s.mask & 1 << i) != 0) { JsonObject x = new JsonObject(); x.addProperty("have", s.base.sources[i]); x.addProperty("aim", s.base.need[i]); src.add("WUBRG".substring(i, i + 1), x); }
        mana.add("sources", src);
        mana.addProperty("tapped", s.base.tapped);
        mana.addProperty("hardToCast", late);
        mana.addProperty("notOnTime", sharp);
        o.add("mana", mana);
        JsonArray notes = new JsonArray();
        s.notes.stream().distinct().forEach(notes::add);
        int weak = 0;
        for (BuilderPool.Card c : s.picks) if (!c.land() && !s.pinned.contains(c.id) && s.score[c.id] < 0.13) weak++;
        if (weak >= 5 && !s.req.open) notes.add(weak + " of these cards are only fillers" + (s.req.budget != null && s.req.budget <= 0 ? ": your collection has little more for this plan. A few cards to buy would help a lot." : s.req.budget != null ? ": there is too little money for better ones. $20 or $30 more would help a lot." : "."));
        if (late >= 6) notes.add(late + " of these cards are hard to pay for with these lands" + (s.colours >= 2 ? ": lands that make two or more of your colors would help this deck most." : "."));
        int is = b.get("bracket").getAsInt();
        // fb-0378: this is the first thing to know about the deck, so it is said first
        if (is < s.req.bracket) s.changed.add(0, "You asked for Bracket " + s.req.bracket + ", but this deck only reaches Bracket " + is + ", because it has " + (is == 2 ? "no Game Changer" + (s.req.noGc ? " (as you asked)" : "") : "no more than three Game Changers and no two-card combo")
                + (s.req.budget == null || s.req.noGc ? "." : s.onlyMine() ? ": your collection has none that fits this deck." : ": they are expensive, and your budget does more for this deck elsewhere.") + " You can still play it there; it is only a little milder.");
        o.add("notes", notes);
        JsonArray changed = new JsonArray();
        s.changed.stream().distinct().forEach(changed::add);
        o.add("changed", changed);
        JsonArray like = new JsonArray();
        s.like.like.forEach(like::add);
        o.add("like", like);
        o.addProperty("version", s.req.version);
        o.addProperty("text", OptimizerPlan.text(deck));
        return o;
    }

    static String letters(int mask) { StringBuilder b = new StringBuilder(); for (int i = 0; i < 5; i++) if ((mask & 1 << i) != 0) b.append("WUBRG".charAt(i)); return b.toString(); }

    private static JsonObject slot(DeckBuilder.State s, String id, int have, int target, boolean set) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("label", DeckBuilder.PILE_LABEL.get(id));
        o.addProperty("have", have);
        o.addProperty("target", target);
        o.addProperty("auto", !set);
        if (s.slotNote.containsKey(id)) o.addProperty("note", s.slotNote.get(id));
        return o;
    }

    /** The plan of a deck: label as players say it, name and says in words a new player understands. */
    static JsonObject style(DeckBuilder.State s) {
        JsonObject st = new JsonObject();
        st.addProperty("id", s.style.id());
        st.addProperty("label", DeckBuilder.label(s));
        st.addProperty("name", BuilderStyles.name(s.style, s.tribe) + (s.style2 == null ? "" : " and " + lower(BuilderStyles.name(s.style2, s.tribe), s.style2)));
        if (!BuilderStyles.plain(s.style).known().isEmpty()) st.addProperty("known", BuilderStyles.plain(s.style).known());
        st.addProperty("blurb", s.style.blurb());
        st.addProperty("says", BuilderStyles.plain(s.style).says());
        if (s.style2 != null) st.addProperty("also", s.style2.id());
        thin(st, s);
        if (s.tribe != null && DeckBuilder.is(s, OptimizerStyles.TRIBAL)) st.addProperty("tribe", s.tribe);
        return st;
    }
    /** thin = what the deck lacks for its plan, "no Dragons"; thinMain = it is the first of its two plans. Not there: the plan holds. */
    static void thin(JsonObject o, DeckBuilder.State s) {
        String t = DeckBuilder.thin(s);
        if (t == null) return;
        o.addProperty("thin", t);
        o.addProperty("thinMain", DeckBuilder.thin(s, s.style) != null);
    }
    private static String lower(String n, OptimizerStyles.Style st) { return st.id().equals(OptimizerStyles.TRIBAL) || n.startsWith("+") || n.startsWith("Aura") ? n : Character.toLowerCase(n.charAt(0)) + n.substring(1); }

    /** The few piles the page shows: the plan, mana, cards, answers, lands. */
    static String group(String pile) {
        return switch (pile) { case "ramp" -> "mana"; case "draw" -> "draw"; case "removal", "wipes", "protection" -> "answers"; case "lands" -> "lands"; case "commander" -> "commander"; default -> "plan"; };
    }
    static final Map<String, String> GROUP_NAME = Map.of("plan", "The plan", "mana", "Extra mana", "draw", "Card draw", "answers", "Answers", "lands", "Lands", "commander", "Commander");

    static JsonObject card(DeckBuilder.State s, BuilderPool.Card c, String pile, int n, String why) {
        JsonObject o = new JsonObject();
        o.addProperty("name", c.name);
        o.addProperty("count", n);
        o.addProperty("pile", pile);
        if (!pile.equals("commander")) o.addProperty("job", DeckBuilder.PILE_LABEL.get(pile));
        o.addProperty("group", group(pile));
        o.addProperty("why", why);
        o.addProperty("cost", c.info.printed());
        if (s.req.owned != null) o.addProperty("owned", s.owns(c));
        if (!s.owns(c) || s.req.owned == null && !c.basic) {
            double p = s.price(c);
            o.add("price", Double.isNaN(p) ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(p));
        }
        else if (!c.basic) { OptimizerPrices.Quote p = OptimizerPrices.quote(c.name); if (p != null && p.usd() != null) o.addProperty("worth", p.usd()); }   // the player has it already
        if (s.req.owned != null) o.addProperty("mark", !s.owns(c) ? "get" : s.req.mine != null && s.req.mine.onlyInDecks(c) ? "deck" : "yours");
        if (s.req.mine != null) { s.req.mine.tell(o, c, n, s.price(c)); s.req.mine.tellElsewhere(o, c); }
        if (s.gameChanger(c)) o.addProperty("gameChanger", true);
        if (s.pinned.contains(c.id)) o.addProperty("kept", true);
        if (c.noAi) o.addProperty("aiSkips", true);
        BuilderPage.facts(o, c);
        return o;
    }

    static String commanderWhy(BuilderPool.Card c) { return CommanderPick.sentence(c); }

    /** One plain sentence: what the card does for this deck. */
    static String why(DeckBuilder.State s, BuilderPool.Card c) { return whys(s, List.of(c)).get(c.id); }

    /** The same for a whole deck, so that no line comes again and again while a card has another good one. */
    static Map<Integer, String> whys(DeckBuilder.State s, List<BuilderPool.Card> cards) {
        Map<Integer, String> m = BuilderReasons.deck(s, cards), combo = comboOf(s);
        for (BuilderPool.Card c : cards) {
            if (c.land()) m.put(c.id, LandBuilder.why(s, c));
            else if (combo.containsKey(c.id)) m.put(c.id, BuilderWords.does(c) + ". Together with " + combo.get(c.id) + " it wins the game.");
        }
        return m;
    }

    private static final java.util.regex.Pattern ENTER_PAY = java.util.regex.Pattern.compile("(?i)whenever (?:a|another|one or more|this creature or another) (?:other )?creatures?[^.,]*\\benters?\\b");

    private static Map<Integer, String> comboOf(DeckBuilder.State s) {
        if (!DeckBuilder.is(s, OptimizerStyles.COMBO) || s.req.bracket < 4) return Map.of();
        Map<Integer, String> m = new java.util.HashMap<>();
        List<BuilderPool.Card> l = new ArrayList<>(s.commanders);
        l.addAll(s.picks);
        for (BuilderPool.Card a : l) for (BuilderPool.Card b : l) if (s.combos.getOrDefault(BuilderPool.key(a.name), java.util.Set.of()).contains(BuilderPool.key(b.name))) m.put(a.id, b.name);
        return m;
    }

    /** How a deck of this plan wins; nothing about the plan when the cards for it aren't there. */
    private static String how(DeckBuilder.State s) {
        if (DeckBuilder.thin(s, s.style) == null) return how(s, s.style);
        if (s.style2 != null && DeckBuilder.thin(s, s.style2) == null) return how(s, s.style2);
        return (s.onlyMine() && !s.req.open ? "Your cards bring " : "This deck has ") + DeckBuilder.thin(s) + ", so it wins the plain way: play something every turn, stop their best cards, and finish with your biggest ones.";
    }
    private static String how(DeckBuilder.State s, OptimizerStyles.Style of) {
        String who = s.cmdName();
        return switch (of.id()) {
            case "spellslinger" -> "Cast many cheap spells and let the cards that reward each one pile up damage, creatures or cards.";
            case "burn" -> "Point damage at everybody, and make each point count double.";
            case "lifegain" -> "Gain a little life all the time; your payoffs turn every bit into damage, counters or cards.";
            case "tokens" -> ENTER_PAY.matcher(s.wants.text).find() ? "Make as many creatures as you can: " + who + " pays you for every single one that enters." : "Fill the board with small creatures, make them all bigger, and attack with everything at once.";
            case "voltron" -> "Dress up " + who + " and hit one player at a time: 21 damage from a commander knocks a player out.";
            case "aristocrats" -> "Make small creatures and sacrifice them; every death costs each opponent a little life.";
            case "counters" -> "Keep putting +1/+1 counters on your creatures until nobody can block them.";
            case "reanimator" -> "Put huge creatures into your graveyard early and bring them back for a fraction of their cost.";
            case "landfall" -> "Play more lands than anybody else; each one makes creatures, damage or cards.";
            case "artifacts" -> "Build a pile of artifacts that make mana and cards, then win with the ones that count them.";
            case "enchantress" -> "Every enchantment draws you a card; the board gets hard to attack and then too strong.";
            case "blink" -> "Play creatures that do something when they enter, and make them enter again and again.";
            case "combo" -> s.req.bracket >= 4 ? "Find the two cards that win together, protect them, and win in one turn." : "Find the best pieces of your engine early and let it outgrow the table.";
            case "control" -> "Answer what matters, draw more cards than the others, and win late with something they can't answer any more.";
            case "grouphug" -> "Give everybody presents so they fight each other, stay hard to attack, and finish a tired table.";
            case "stax" -> "Slow everybody down while your own cards keep working, and win while they can't move.";
            case "tempo" -> "Hit with creatures that are hard to block and keep the best blockers and threats out of the way.";
            case "tribal" -> "Play " + DeckBuilder.many(s.tribe) + " every turn; each one that helps the others makes the whole team hit harder.";
            default -> BuilderStyles.extra(of.id()) != null ? BuilderStyles.extra(of.id()).how() : "Play strong cards on every turn, trade evenly, and win with the bigger ones at the end.";
        };
    }

    /** How it wins, with its own finishers by name, and what to keep in an opening hand. */
    private static JsonObject plan(DeckBuilder.State s) {
        String who = s.cmdName();
        List<BuilderPool.Card> ends = new ArrayList<>();
        for (DeckBuilder.Pack k : s.packs) if (k.id.equals("win")) for (BuilderPool.Card c : s.picks) if (k.cards.get(c.id)) ends.add(c);
        ends.sort(Comparator.comparingInt((BuilderPool.Card c) -> -DeckBuilder.ends(c)).thenComparingDouble(c -> -s.score[c.id]));
        List<String> best = new ArrayList<>();
        for (BuilderPool.Card c : ends) if (best.size() < 3) best.add(c.name);
        String how = how(s);
        JsonObject o = new JsonObject();
        o.addProperty("wins", how);
        JsonArray f = new JsonArray();
        best.forEach(f::add);
        o.add("finishers", f);
        o.addProperty("finisherCount", ends.size());
        int cost = 0;
        for (BuilderPool.Card c : s.commanders) cost = Math.max(cost, c.info.printed());
        o.addProperty("openingHand", "Keep a hand with three or four lands" + (s.colours >= 2 ? " that make at least two of your colors" : "") + " and something to do in the first three turns"
                + (cost >= 5 ? ", best of all a card that gives you mana: " + who + " costs " + cost + "." : ". " + who + " can come down on turn " + Math.max(2, cost) + "."));
        return o;
    }
}
