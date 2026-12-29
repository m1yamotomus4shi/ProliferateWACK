// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import forge.card.CardRules;
import forge.item.PaperCard;
import forge.model.FModel;

/**
 * My Collection: brings thousands of cards down to the ones looked for. Filters (all of them together; inside one filter any of the picked
 * values is enough), sorting, groups with their own totals, and for every value how many cards it would leave. Set, rarity, foil and place
 * belong to a copy, everything else to the card: "foil + Commander Legends" is a foil copy from that set, not a foil here and that set there.
 */
final class CollectionFind {
    /** What the filters need to know of a card. lead: "" | "commander" | "partner" (also a Background). roles as the Deck Builder sorts cards. */
    record Facts(int identity, List<String> types, List<String> subtypes, int mv, String lead, Set<String> roles, String line, String text) {}

    static final List<String> TYPES = List.of("Creature", "Planeswalker", "Instant", "Sorcery", "Artifact", "Enchantment", "Battle", "Land");
    private static final List<String> TYPE_GROUPS = List.of("Creature", "Planeswalker", "Land", "Battle", "Instant", "Sorcery", "Artifact", "Enchantment");   // an artifact creature is a creature
    static final List<String> ROLES = List.of("ramp", "draw", "removal", "wipes", "protection", "win");
    private static final String RARITIES = "MRUCSL";
    private static final Map<String, String> RARITY = Map.of("M", "Mythic rare", "R", "Rare", "U", "Uncommon", "C", "Common", "S", "Special", "L", "Basic land");

    private final CollectionState s;
    private final CollectionCards db;
    private final Function<String, Facts> facts;
    private final Function<String, Double> price;

    CollectionFind(CollectionState s, CollectionCards db, Function<String, Facts> facts, Function<String, Double> price) { this.s = s; this.db = db; this.facts = facts; this.price = price; }

    // ------------------------------------------------------------------ the question

    /** Everything that decides which rows there are and in what order; offset and limit are not in it. */
    static final class Ask {
        String text = "", key = "", place = "", sort = "name", group = "", json = "";
        boolean back, lead, foil, exact;
        int colours = -1;                                            // a colour identity (bits W U B R G); -1 = any
        Set<String> types = Set.of(), subs = Set.of(), sets = Set.of(), rarity = Set.of(), roles = Set.of(), mv = Set.of();
        double from = Double.NaN, to = Double.NaN;
        int copies;

        /** {q, place, sort, dir: "back", group, f: {...} or the same as text}. */
        static Ask of(JsonObject q) {
            Ask a = new Ask();
            a.text = CollectionApi.str(q, "q").trim().toLowerCase(Locale.ROOT).replace('\u2019', '\'');
            a.key = CardLookup.key(a.text);
            a.place = CollectionApi.str(q, "place");
            a.sort = CollectionApi.str(q, "sort");
            a.back = CollectionApi.str(q, "dir").equals("back");
            a.group = CollectionApi.str(q, "group");
            JsonObject f = new JsonObject();
            try {
                if (q.has("f")) f = q.get("f").isJsonObject() ? q.getAsJsonObject("f") : CollectionApi.str(q, "f").isBlank() ? f : JsonParser.parseString(CollectionApi.str(q, "f")).getAsJsonObject();
                a.lead = f.has("lead") && f.get("lead").getAsBoolean();
                a.foil = f.has("foil") && f.get("foil").getAsBoolean();
                a.exact = f.has("exact") && f.get("exact").getAsBoolean();
                if (f.has("colors")) a.colours = mask(f.get("colors").getAsString());
                a.types = set(f, "types"); a.subs = set(f, "subs"); a.sets = set(f, "sets"); a.rarity = set(f, "rarity"); a.roles = set(f, "roles"); a.mv = set(f, "mv");
                if (f.has("from")) a.from = f.get("from").getAsDouble();
                if (f.has("to")) a.to = f.get("to").getAsDouble();
                if (f.has("copies")) a.copies = f.get("copies").getAsInt();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("I don't understand that filter.");
            }
            a.json = a.text + "\n" + a.place + "\n" + a.sort + "\n" + a.back + "\n" + a.group + "\n" + f;
            return a;
        }
        private static Set<String> set(JsonObject f, String k) {
            Set<String> s = new HashSet<>();
            if (f.has(k)) for (JsonElement e : f.getAsJsonArray(k)) s.add(e.getAsString());
            return s;
        }
    }

    static int mask(String letters) {
        int m = 0;
        for (char c : letters.toUpperCase(Locale.ROOT).toCharArray()) { int i = "WUBRG".indexOf(c); if (i >= 0) m |= 1 << i; }
        return m;
    }
    static String letters(int mask) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 5; i++) if ((mask & 1 << i) != 0) b.append("WUBRG".charAt(i));
        return b.toString();
    }

    // ------------------------------------------------------------------ the answer

    /** One line of the list: a card in a group, with the copies that fit there. */
    record Row(String name, String group, int copies, double usd) {}
    static final class Group {
        final String key, label;
        int names, copies;
        double value;
        Group(String key, String label) { this.key = key; this.label = label; }
    }
    static final class Found {
        final List<Row> rows = new ArrayList<>();
        final List<Group> groups = new ArrayList<>();
        final Set<String> names = new HashSet<>();
        int copies, priced;
        double value;
        final Map<String, Map<String, Integer>> facets = new LinkedHashMap<>();
        CollectionState of;
        String ask;
        long at;
    }

    /** The facts of a card nobody has rules for (newer than this Forge): it is found by its name and its copies only. */
    private static final Facts NONE = new Facts(-1, List.of(), List.of(), -1, "", Set.of(), "", "");
    // which filter a card or a copy fails; more than one = it counts nowhere
    private static final int TEXT = 1, LEAD = 2, COLOUR = 4, TYPE = 8, SUB = 16, MV = 32, PRICE = 64, COPIES = 128, ROLE = 256, SET = 512, RARE = 1024, FOIL = 2048, PLACE = 4096;

    private int fails(Ask a, String name, Facts f, int owned) {
        int no = 0;
        if (!a.text.isEmpty() && rank(a, name, f) > 3) no |= TEXT;
        if (a.lead && f.lead().isEmpty()) no |= LEAD;
        if (a.colours >= 0 && (f.identity() < 0 || (a.exact ? f.identity() != a.colours : (f.identity() & ~a.colours) != 0))) no |= COLOUR;
        if (!a.types.isEmpty() && Collections.disjoint(a.types, f.types())) no |= TYPE;
        if (!a.subs.isEmpty() && Collections.disjoint(a.subs, f.subtypes())) no |= SUB;
        if (!a.mv.isEmpty() && !a.mv.contains(mv(f))) no |= MV;
        if (!a.roles.isEmpty() && Collections.disjoint(a.roles, f.roles())) no |= ROLE;
        if (a.copies > owned) no |= COPIES;
        if (!Double.isNaN(a.from) || !Double.isNaN(a.to)) { Double d = price.apply(name); if (d == null || d < a.from || d > a.to) no |= PRICE; }
        return no;
    }
    private int fails(Ask a, CollectionState.Pile p) {
        CollectionState.Card c = p.card();
        return (a.sets.isEmpty() || a.sets.contains(c.set()) ? 0 : SET) | (a.rarity.isEmpty() || a.rarity.contains(rarity(c)) ? 0 : RARE)
                | (!a.foil || !c.finish().isEmpty() ? 0 : FOIL) | (at(s, p, a.place) ? 0 : PLACE);
    }
    private String rarity(CollectionState.Card c) { return db.rarity(c.name(), c.set(), c.number()); }
    private static String mv(Facts f) { return f.mv() < 0 || f.types().contains("Land") && f.types().size() == 1 ? "" : f.mv() >= 7 ? "7" : "" + f.mv(); }

    /** 0 the name begins so, 1 has it, 2 the type line ("legendary dragon"), 3 the rules text; 9 = nowhere. */
    private static int rank(Ask a, String name, Facts f) {
        if (!a.key.isEmpty()) {
            String k = key(name);
            if (k.startsWith(a.key)) return 0;
            if (k.contains(a.key)) return 1;
        }
        if (a.text.length() < 3) return a.key.isEmpty() && f.text().contains(a.text) ? 3 : 9;
        boolean all = !f.line().isEmpty();
        for (String w : a.text.split("\\s+")) all &= f.line().contains(w);
        return all ? 2 : f.text().contains(a.text) ? 3 : 9;
    }

    private static final Map<String, String> KEYS = new ConcurrentHashMap<>();
    static String key(String n) { return KEYS.computeIfAbsent(n, CardLookup::key); }

    static boolean at(CollectionState s, CollectionState.Pile p, String place) {
        return switch (place) {
            case "" -> true;
            case "free" -> p.deck() == 0;
            case "decks" -> p.deck() != 0;
            case "open" -> p.deck() != 0 && !s.decks.get(p.deck()).locked;
            case "notsure" -> !p.card().sure();
            default -> place.startsWith("binder:") && p.deck() == 0 && p.binder().equals(place.substring(7)) || place.startsWith("deck:") && place.substring(5).equals("" + p.deck());
        };
    }

    /** Does this copy belong to what is on the screen? (For "put these in a group": only what is shown is moved.) */
    boolean shows(Ask a, CollectionState.Pile p) { return fails(a, p) == 0; }

    private static volatile Found last;   // the same question again: the next page of a long list

    Found find(Ask a) {
        Found was = last;
        if (was != null && was.of == s && was.ask.equals(a.json) && System.currentTimeMillis() - was.at < 60_000) return was;
        Found out = new Found();
        out.of = s; out.ask = a.json; out.at = System.currentTimeMillis();
        for (String k : List.of("lead", "types", "subs", "mv", "roles", "sets", "rarity", "foil", "copies", "place")) out.facets.put(k, new HashMap<>());
        Map<String, List<Row>> by = new HashMap<>();
        Map<String, Integer> ranks = new HashMap<>();
        for (var e : s.cards.entrySet()) {
            String name = e.getKey();
            Facts f = facts.apply(name);
            if (f == null) f = NONE;
            int owned = 0;
            for (int n : e.getValue().values()) owned += n;
            int no = fails(a, name, f, owned);
            if (Integer.bitCount(no) > 1) continue;
            Map<String, Integer> here = new LinkedHashMap<>();
            Set<String> sets = new HashSet<>(), rare = new HashSet<>(), places = new HashSet<>();
            boolean any = false, foil = false;
            for (var p : e.getValue().entrySet()) {
                CollectionState.Pile pile = p.getKey();
                int not = fails(a, pile);
                if (not == 0) { any = true; if (no == 0) here.merge(group(a.group, f, pile), p.getValue(), Integer::sum); }
                if (no != 0) continue;
                if ((not & ~SET) == 0) sets.add(pile.card().set());
                if ((not & ~RARE) == 0) rare.add(rarity(pile.card()));
                if ((not & ~FOIL) == 0 && !pile.card().finish().isEmpty()) foil = true;
                if ((not & ~PLACE) == 0) { places.add(pile.deck() == 0 ? "free" : "decks"); if (pile.deck() == 0) places.add("binder:" + pile.binder()); else places.add("deck:" + pile.deck()); }
            }
            if (no == 0) {
                sets.forEach(v -> count(out, "sets", v));
                rare.forEach(v -> count(out, "rarity", v));
                places.forEach(v -> count(out, "place", v));
                if (foil) count(out, "foil", "yes");
            }
            if (!any) continue;
            if ((no & ~LEAD) == 0 && !f.lead().isEmpty()) count(out, "lead", "yes");
            if ((no & ~TYPE) == 0) for (String t : f.types()) count(out, "types", t);
            if ((no & ~SUB) == 0) for (String t : f.subtypes()) count(out, "subs", t);
            if ((no & ~MV) == 0) count(out, "mv", mv(f));
            if ((no & ~ROLE) == 0) for (String r : f.roles()) count(out, "roles", r);
            if ((no & ~COPIES) == 0) { if (owned > 1) count(out, "copies", "2"); if (owned > 4) count(out, "copies", "5"); }
            if (no != 0) continue;
            Double d = price.apply(name);
            double usd = d == null || d.isNaN() ? Double.NaN : d;
            if (!a.text.isEmpty()) ranks.put(name, rank(a, name, f));
            out.names.add(name);
            for (var g : here.entrySet()) {
                by.computeIfAbsent(g.getKey(), k -> new ArrayList<>()).add(new Row(name, g.getKey(), g.getValue(), usd));
                out.copies += g.getValue();
                if (!Double.isNaN(usd)) { out.value += usd * g.getValue(); out.priced++; }
            }
        }
        Comparator<Row> order = order(a);
        if (!a.text.isEmpty()) order = Comparator.comparingInt((Row r) -> ranks.get(r.name())).thenComparing(order);   // "sol": Sol Ring before Absolute Grace
        for (Group g : groups(a.group, by.keySet())) {
            List<Row> l = by.get(g.key);
            l.sort(order);
            g.names = l.size();
            for (Row r : l) { g.copies += r.copies(); if (!Double.isNaN(r.usd())) g.value += r.usd() * r.copies(); }
            out.groups.add(g);
            out.rows.addAll(l);
        }
        last = out;
        return out;
    }
    private static void count(Found o, String facet, String v) { if (!v.isEmpty()) o.facets.get(facet).merge(v, 1, Integer::sum); }

    // ------------------------------------------------------------------ order and groups

    private Comparator<Row> order(Ask a) {
        Comparator<Row> name = Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER);
        Map<String, Integer> n = new HashMap<>();
        Comparator<Row> c = switch (a.sort) {
            case "count" -> Comparator.comparingInt((Row r) -> -r.copies()).thenComparingInt(r -> -s.owned(r.name()));
            case "price" -> Comparator.comparingDouble((Row r) -> Double.isNaN(r.usd()) ? 1 : -r.usd());
            case "value" -> Comparator.comparingDouble((Row r) -> Double.isNaN(r.usd()) ? 1 : -r.usd() * r.copies());
            case "mv" -> Comparator.comparingInt((Row r) -> { Facts f = of(r); return f.mv() < 0 ? 99 : mv(f).isEmpty() ? 98 : f.mv(); });
            case "color" -> Comparator.comparingInt((Row r) -> colour(of(r)) * 100 + Math.max(0, of(r).identity()));
            case "rarity" -> Comparator.comparingInt((Row r) -> n.computeIfAbsent(r.name(), this::best));
            case "set" -> { Map<String, String> m = new HashMap<>(); yield Comparator.comparing((Row r) -> m.computeIfAbsent(r.name(), this::setOf), String.CASE_INSENSITIVE_ORDER); }
            case "new" -> {
                Map<String, Integer> place = new HashMap<>();   // no time kept (a list from before): what came in last stands last
                for (String k : s.cards.keySet()) place.put(k, place.size());
                yield Comparator.comparingLong((Row r) -> -s.added.getOrDefault(r.name(), 0L)).thenComparingInt(r -> -place.get(r.name()));
            }
            default -> null;
        };
        if (c == null) return a.back ? name.reversed() : name;
        return (a.back ? c.reversed() : c).thenComparing(name);
    }
    private Facts of(Row r) { Facts f = facts.apply(r.name()); return f == null ? NONE : f; }
    private int best(String name) {
        int b = 9;
        for (CollectionState.Pile p : s.cards.get(name).keySet()) { int i = RARITIES.indexOf(rarity(p.card()) + ""); if (!rarity(p.card()).isEmpty() && i >= 0) b = Math.min(b, i); }
        return b;
    }
    private String setOf(String name) {
        String b = null;
        for (CollectionState.Pile p : s.cards.get(name).keySet()) { String t = setName(p.card().set()); if (b == null || t.compareToIgnoreCase(b) < 0) b = t; }
        return b;
    }
    private String setName(String code) { String n = code.isEmpty() ? "" : db.setName(code); return code.isEmpty() ? "\uffff" : n.isEmpty() ? code : n; }

    private static final List<String> COLOURS = List.of("White", "Blue", "Black", "Red", "Green", "More than one color", "Colorless", "Lands");
    private static int colour(Facts f) {
        if (f.identity() < 0) return 8;
        if (f.types().contains("Land") && !f.types().contains("Creature")) return 7;
        return f.identity() == 0 ? 6 : Integer.bitCount(f.identity()) > 1 ? 5 : Integer.numberOfTrailingZeros(f.identity());
    }

    private String group(String by, Facts f, CollectionState.Pile p) {
        switch (by) {
            case "color": return "" + colour(f);
            case "type": for (int i = 0; i < TYPE_GROUPS.size(); i++) if (f.types().contains(TYPE_GROUPS.get(i))) return "" + i; return "9";
            case "rarity": { String r = rarity(p.card()); return r.isEmpty() ? "9" : "" + RARITIES.indexOf(r); }
            case "set": return p.card().set();
            case "deck": return p.deck() == 0 ? "0" : "" + p.deck();
            case "place": return p.deck() == 0 ? "b" + p.binder() : "d";
            case "lead": return f.lead().equals("commander") ? "0" : f.lead().isEmpty() ? "2" : "1";
            default: return "";
        }
    }

    private List<Group> groups(String by, Set<String> keys) {
        Map<String, Group> sorted = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String k : keys) {
            String[] o = switch (by) {   // {what it is sorted by, its name}
                case "color" -> new String[] {k, k.equals("8") ? "Not known" : COLOURS.get(Integer.parseInt(k))};
                case "type" -> new String[] {k, k.equals("9") ? "Other" : List.of("Creatures", "Planeswalkers", "Lands", "Battles", "Instants", "Sorceries", "Artifacts", "Enchantments").get(Integer.parseInt(k))};
                case "rarity" -> new String[] {k, k.equals("9") ? "Not known" : RARITY.get("" + RARITIES.charAt(Integer.parseInt(k)))};
                case "set" -> new String[] {setName(k), k.isEmpty() ? "Set not known" : setName(k)};
                case "deck" -> k.equals("0") ? new String[] {"", "Free, in no deck"} : new String[] {"d" + s.decks.get(Integer.parseInt(k)).name, s.decks.get(Integer.parseInt(k)).name};
                case "place" -> k.equals("d") ? new String[] {"2", "In your decks"} : k.equals("b") ? new String[] {"1", "Not in a group"} : new String[] {"0" + k, k.substring(1)};
                case "lead" -> new String[] {k, List.of("Commanders", "Partners and Backgrounds", "All other cards").get(Integer.parseInt(k))};
                default -> new String[] {"", ""};
            };
            sorted.put(o[0] + "\n" + k, new Group(k, o[1]));
        }
        return new ArrayList<>(sorted.values());
    }

    // ------------------------------------------------------------------ as JSON

    JsonObject answer(Ask a, int from, int max, boolean withFacets, Function<String, JsonObject> line) {
        Found r = find(a);
        JsonObject o = new JsonObject();
        o.addProperty("names", r.names.size());
        o.addProperty("copies", r.copies);
        o.addProperty("rows", r.rows.size());
        if (r.priced > 0) o.addProperty("value", OptimizerPlan.round2(r.value));
        o.addProperty("offset", from);
        JsonArray rows = new JsonArray();
        for (int i = from; i < Math.min(r.rows.size(), from + max); i++) {
            Row w = r.rows.get(i);
            JsonObject x = line.apply(w.name());
            Facts f = of(w);
            x.addProperty("count", w.copies());
            if (!Double.isNaN(w.usd())) x.addProperty("usd", w.usd());
            if (f.identity() >= 0) { x.addProperty("colors", letters(f.identity())); x.addProperty("type", type(f)); if (!mv(f).isEmpty() && !f.types().isEmpty()) x.addProperty("mv", f.mv()); }
            if (!f.lead().isEmpty()) x.addProperty("lead", f.lead());
            rows.add(x);
        }
        o.add("cards", rows);
        if (from == 0 && !a.group.isEmpty()) {
            JsonArray g = new JsonArray();
            for (Group x : r.groups) {
                JsonObject y = new JsonObject();
                y.addProperty("key", x.key); y.addProperty("label", x.label); y.addProperty("names", x.names); y.addProperty("copies", x.copies);
                if (x.value > 0) y.addProperty("value", OptimizerPlan.round2(x.value));
                g.add(y);
            }
            o.add("groups", g);
        }
        if (withFacets) {
            JsonObject all = new JsonObject();
            r.facets.forEach((k, m) -> {
                JsonArray l = new JsonArray();
                List<Map.Entry<String, Integer>> v = new ArrayList<>(m.entrySet());
                v.sort(Map.Entry.comparingByKey());
                for (var e : v) { JsonArray p = new JsonArray(); p.add(e.getKey()); p.add(e.getValue()); if (k.equals("sets")) p.add(setName(e.getKey())); l.add(p); }
                all.add(k, l);
            });
            o.add("facets", all);
            o.addProperty("prices", ScryfallBulk.hasCards() || r.priced > 0);
        }
        return o;
    }
    private static String type(Facts f) { String t = String.join(" ", f.types()); return f.subtypes().isEmpty() ? t : t + ", " + String.join(" ", f.subtypes()); }

    // ------------------------------------------------------------------ Forge

    private static final Map<String, Facts> KNOWN = new ConcurrentHashMap<>();

    /** From Forge's card rules and the Deck Builder's piles, so "ramp" means the same here and there. null = no rules for it, or Forge isn't loaded. */
    static Facts forge(String name) {
        if (!LiveGame.forgeReady()) return null;
        Facts f = KNOWN.computeIfAbsent(name, CollectionFind::read);
        return f == NONE ? null : f;
    }

    private static Facts read(String name) {
        PaperCard pc = FModel.getMagicDb().getCommonCards().getCard(name);
        if (pc == null) pc = FModel.getMagicDb().getVariantCards().getCard(name);
        CardRules r = pc == null ? null : pc.getRules();
        if (r == null) return NONE;
        List<String> types = new ArrayList<>(), subs = new ArrayList<>();
        for (String t : TYPES) if (r.getType().hasStringType(t)) types.add(t);
        for (String t : r.getType().getCreatureTypes()) subs.add(t);
        String lead = r.canBePartnerCommander() ? "partner" : forge.deck.DeckFormat.Commander.isLegalCommander(r) ? "commander" : "";
        Set<String> roles = Set.of();
        RealCurve.Info i = RealCurve.of(r);
        if (i != null) {
            BuilderPool.Card c = BuilderPool.ready() ? BuilderPool.find(name) : null;
            String pile = (c != null ? c : new BuilderPool.Card(-1, pc, i)).pile();
            if (ROLES.contains(pile)) roles = Set.of(pile);
        }
        StringBuilder text = new StringBuilder(Optimizer.oracle(r).toLowerCase(Locale.ROOT));
        String line = r.getType().toString().toLowerCase(Locale.ROOT);
        if (r.getOtherPart() != null) line += " " + r.getOtherPart().getType().toString().toLowerCase(Locale.ROOT);
        return new Facts(r.getColorIdentity().getColor() & 31, types, subs, r.getManaCost() == null ? 0 : r.getManaCost().getCMC(), lead, roles, line, text.toString().replace('\u2019', '\''));
    }

    /** What one copy costs, any version; null = not known. */
    static Double usd(String name) { OptimizerPrices.Quote q = OptimizerPrices.quote(name); return q == null ? null : q.usd(); }
}
