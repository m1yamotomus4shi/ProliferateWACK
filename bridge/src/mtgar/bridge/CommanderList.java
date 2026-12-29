// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.deck.DeckFormat;

/**
 * Deck Builder, "Help me choose": every commander that fits, page by page, with how many there are and what one more colour or plan would
 * leave. All of them are read once (warm) and kept; an answer then takes a few thousandths of a second.
 */
final class CommanderList {
    private CommanderList() {}

    /** One plan the player picked: a style, or a creature type. */
    record Kind(OptimizerStyles.Style style, String tribe) {
        String name() { return BuilderStyles.name(style, tribe); }
        String id() { return tribe == null ? style.id() : "type:" + tribe; }
    }

    static final class Lead {
        final BuilderPool.Card c;
        final BuilderPool.Wants wants;
        final double[] fits = new double[BuilderStyles.ALL.size()];   // per style, 0-1; Tribal stays 0 (it depends on the type)
        final double fame;         // how many known decks it leads, 0-1
        final CommanderLevel.Level level;
        final String key;          // "The Ur-Dragon" = "the ur dragon"
        private String why;
        Lead(BuilderPool.Card c) {
            this.c = c;
            key = CardLookup.key(c.name);
            fame = Math.min(1, OptimizerPool.most(c.name) / 10500.0);
            wants = BuilderPool.wants(List.of(c.rules));
            for (int i = 0; i < fits.length; i++) if (!BuilderStyles.ALL.get(i).id().equals(OptimizerStyles.TRIBAL)) fits[i] = CommanderPick.fit(c, wants, BuilderStyles.ALL.get(i), null);
            level = CommanderLevel.of(c, k -> fits[BuilderStyles.ALL.indexOf(BuilderStyles.byId(k))]);
        }
        String why() { if (why == null) why = CommanderPick.sentence(c); return why; }
        /** Asked for Dragons, a commander of Angels, Demons and Dragons speaks of the Dragons. */
        String why(List<Kind> kinds) {
            for (Kind k : kinds) if (k.tribe() != null && wants.tribes.size() > 1 && wants.tribes.containsAll(BuilderPool.both(k.tribe()))) return CommanderPick.sentence(c, k.tribe());
            return why();
        }
        /** How well the typed name is this one's: 0 = not at all. A whole word first, then the start of the name, of a word, any part. */
        double called(String t) {
            if (t.isEmpty()) return 0;
            if ((key + " ").startsWith(t + " ")) return 3.4;
            if ((" " + key + " ").contains(" " + t + " ")) return 3;
            if (key.startsWith(t)) return 2.6;
            if ((" " + key).contains(" " + t)) return 2.3;
            return key.contains(t) || t.length() >= 5 && key.replace(" ", "").contains(t.replace(" ", "")) ? 2 : 0;
        }
        /** "krenco", "shelodred": one wrong letter, two in a long word. */
        boolean nearly(String t) {
            if (t.length() < 4) return false;
            int may = t.length() < 7 ? 1 : 2;
            for (int i = 0; i >= 0 && i < key.length(); i = key.indexOf(' ', i) + 1) {
                for (int d = -1; d <= 1; d++) if (CardLookup.distance(t, key.substring(i, Math.min(key.length(), i + t.length() + d))) <= may) return true;
                if (key.indexOf(' ', i) < 0) break;
            }
            return false;
        }
        double fit(Kind k) {
            if (k.tribe() != null) return CommanderPick.fit(c, wants, k.style(), k.tribe());
            if (k.style().id().equals(OptimizerStyles.TRIBAL)) return wants.tribes.isEmpty() ? 0 : 1;
            return fits[BuilderStyles.ALL.indexOf(k.style())];
        }
        boolean suits(Kind k) { return fit(k) >= ENOUGH; }
        /** How hard it is to play: level 1-5, and what makes it hard. */
        void tell(JsonObject o) {
            o.addProperty("level", level.level());
            if (!level.why().isEmpty()) o.addProperty("levelWhy", level.why());
            o.addProperty("easy", level.level() <= 2);
        }
    }
    static final double ENOUGH = 0.3;
    private static volatile List<Lead> all;

    static List<Lead> all() { List<Lead> l = all; return l != null ? l : readAll(); }
    private static synchronized List<Lead> readAll() {
        if (all == null) {
            BuilderPool.readyForLeads();
            List<BuilderPool.Card> can = BuilderPool.cards().stream().filter(c -> !c.land() && DeckFormat.Commander.isLegalCommander(c.rules) && !c.rules.canBeBackground()).toList();
            Lead[] l = new Lead[can.size()];
            BuilderPool.each(l.length, i -> l[i] = new Lead(can.get(i)));
            Map<BuilderPool.Card, Lead> m = new HashMap<>();
            for (Lead x : l) m.put(x.c, x);
            byCard = m;
            all = List.of(l);
        }
        return all;
    }
    private static volatile Map<BuilderPool.Card, Lead> byCard;
    /** null = it can't lead a deck. */
    static Lead lead(BuilderPool.Card c) { if (byCard == null) all(); return byCard.get(c); }

    /** "lifegain", "type:Vampire" (or "Vampires"). */
    static Kind kind(String id) {
        String t = id.trim();
        if (!t.regionMatches(true, 0, "type:", 0, 5)) {
            OptimizerStyles.Style s = BuilderStyles.byId(t);
            if (s != null) return new Kind(s, null);
        } else t = t.substring(5).trim();
        String type = DeckBuilder.type(t);
        if (type == null) throw new DeckBuilder.Cant("I don't know the plan or creature type \"" + t + "\".");
        return new Kind(OptimizerStyles.byId(OptimizerStyles.TRIBAL), type);
    }

    /** The plans of a request: style + style2 + tribe as in every other call. */
    static List<Kind> kinds(DeckBuilder.Req q) {
        Map<String, Kind> l = new LinkedHashMap<>();
        if (q.tribe != null && !q.tribe.isBlank()) { Kind k = kind("type:" + q.tribe); l.put(k.id(), k); }
        for (String s : new String[] { q.style, q.style2 }) if (s != null && !(s.equals(OptimizerStyles.TRIBAL) && !l.isEmpty())) { Kind k = kind(s); l.putIfAbsent(k.id(), k); }
        return new ArrayList<>(l.values());
    }

    /** The colours exactly; when no commander has exactly these, all that have them and more. */
    private static List<Lead> coloured(List<Lead> l, int want, boolean[] exact) {
        exact[0] = true;
        if (want < 0) return l;
        List<Lead> e = l.stream().filter(x -> x.c.mask == want).toList();
        if (!e.isEmpty() || want == 0) return e;
        exact[0] = false;
        return l.stream().filter(x -> (want & ~x.c.mask) == 0).toList();
    }

    /** The commander's name, a creature type or a plan: "vamp", "life drain", "steal". */
    private static java.util.function.Predicate<Lead> says(String text) {
        String t = text.toLowerCase(Locale.ROOT).trim(), type = DeckBuilder.type(t);
        List<Kind> k = new ArrayList<>();
        if (type != null) k.add(new Kind(OptimizerStyles.byId(OptimizerStyles.TRIBAL), type));
        if (t.length() >= 3) for (OptimizerStyles.Style s : BuilderStyles.ALL) {
            BuilderStyles.Plain p = BuilderStyles.plain(s);
            if (!s.id().equals(OptimizerStyles.TRIBAL) && (" " + p.name() + " " + p.known() + " " + p.words() + " " + s.label()).toLowerCase(Locale.ROOT).contains(" " + t)) k.add(new Kind(s, null));
        }
        String name = CardLookup.key(text);
        return x -> x.called(name) > 0 || k.stream().anyMatch(x::suits);
    }

    // ------------------------------------------------------------------ how easy it should be

    /** Fewer than this at exactly the level asked for: those one step easier or harder come after them. */
    static final int FEW = 12;
    /** level 0 = any, 1-5, -2 = "easy" as older pages ask for it (1 and 2). */
    static List<Lead> levelled(List<Lead> l, int level) {
        if (level == 0) return l;
        if (level < 0) return l.stream().filter(x -> x.level.level() <= -level).toList();
        List<Lead> e = l.stream().filter(x -> x.level.level() == level).toList();
        return e.size() >= FEW ? e : l.stream().filter(x -> Math.abs(x.level.level() - level) <= 1).toList();
    }

    private static boolean owned(DeckBuilder.Req q, Lead x) { return q.owned != null && q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0; }
    /** Everybody the player may still choose from, before the kinds of deck, the colours and the level. */
    static List<Lead> base(DeckBuilder.Req q, boolean have) {
        java.util.Set<String> never = new java.util.HashSet<>();
        for (String x : q.never) never.add(BuilderPool.key(x));
        return all().stream().filter(x -> (!have || owned(q, x)) && !never.contains(BuilderPool.key(x.c.name))).toList();
    }
    /** What a click on the kind leaves. */
    static List<Lead> pick(List<Lead> base, java.util.Set<Lead> kind, int want, int level) {
        return levelled(coloured(base.stream().filter(kind::contains).toList(), want, new boolean[1]), level);
    }

    static java.util.function.Predicate<Lead> words(String text) { return text == null ? x -> true : says(text); }

    /** colours as in suggest; mine = start with the decks the player's own cards fill best. */
    static JsonObject list(DeckBuilder.Req q, String colours, int level, String text, boolean mine, int page, int size) { return list(q, colours, level, text, mine, false, page, size); }

    /** have = only commanders the player owns. */
    static JsonObject list(DeckBuilder.Req q, String colours, int level, String text, boolean mine, boolean have, int page, int size) {
        List<Kind> kinds = kinds(q);
        int want = CommanderPick.mask(colours);
        List<Lead> everybody = base(q, have), base = everybody.stream().filter(words(text)).toList();
        boolean near = false;
        if (text != null && base.isEmpty()) {   // a name with a slip of the finger
            String n = CardLookup.key(text);
            base = everybody.stream().filter(x -> x.nearly(n)).toList();
            near = !base.isEmpty();
        }
        List<Lead> fits = base.stream().filter(x -> kinds.stream().allMatch(x::suits)).toList();
        boolean[] exact = new boolean[1];
        List<Lead> anyLevel = coloured(fits, want, exact), l = levelled(anyLevel, level);
        boolean own = q.owned != null && !q.owned.isEmpty();
        Yours yours = own ? Yours.of(q) : null;
        Map<Lead, Double> v = new HashMap<>();
        Map<Lead, Integer> has = new HashMap<>();
        String t = text == null ? "" : CardLookup.key(text);
        for (Lead x : l) {
            double s = 0.12 * Math.min(1, 1.15 * x.c.pop) + 0.22 * x.fame;   // what many people play, as a commander above all
            for (Kind k : kinds) s += 0.4 * x.fit(k);
            if (kinds.size() == 2) s += 0.3 * Math.min(x.fit(kinds.get(0)), x.fit(kinds.get(1)));   // both, rather than one of them a lot
            if (!t.isEmpty()) { double n = x.called(t); s += n; if (n > 0 || near) s += 0.9 * x.fame; }   // "krenko" = Krenko, Mob Boss: the one most people mean
            if (own) { has.put(x, yours.have(x, kinds, q)); if (mine) s = has.get(x) / 8.0 + (q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0 ? 1 : 0) + 0.3 * s; }
            v.put(x, level > 0 && x.level.level() != level ? s - 100 : s);   // exactly the level first
        }
        List<Lead> order = new ArrayList<>(l);
        order.sort(Comparator.comparingDouble((Lead x) -> -v.get(x)).thenComparing(x -> x.c.name));
        if (own && mine) {   // the best one of every colour first, then the second best of every colour ...: no wall of near twins
            Map<Integer, Integer> n = new HashMap<>();
            Map<Lead, Integer> round = new HashMap<>();
            for (Lead x : order) round.put(x, n.merge(x.c.mask, 1, Integer::sum) + (level > 0 && x.level.level() != level ? 1000 : 0));
            order.sort(Comparator.comparingInt((Lead x) -> round.get(x)).thenComparingDouble(x -> -v.get(x)).thenComparing(x -> x.c.name));
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("total", order.size());
        o.addProperty("exact", exact[0]);
        if (near) o.addProperty("near", true);
        if (level > 0) o.addProperty("atLevel", l.stream().filter(x -> x.level.level() == level).count());
        JsonArray levels = new JsonArray();   // how many there are at each level with all other choices as they are
        for (int i = CommanderLevel.LOWEST; i <= CommanderLevel.HIGHEST; i++) { int k = i; levels.add(anyLevel.stream().filter(x -> x.level.level() == k).count()); }
        o.add("levels", levels);
        if (own) o.addProperty("mine", all().stream().filter(x -> q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0).count());   // commanders the player owns
        if (own) o.addProperty("mineFit", l.stream().filter(x -> owned(q, x)).count());   // and how many of those fit the other choices
        o.addProperty("page", page);
        o.addProperty("pages", (order.size() + size - 1) / size);
        JsonArray a = new JsonArray();
        for (Lead x : order.subList(Math.min(order.size(), page * size), Math.min(order.size(), (page + 1) * size))) {
            JsonObject y = new JsonObject();
            y.addProperty("name", x.c.name);
            y.addProperty("colours", BuilderAnswer.letters(x.c.mask));
            y.addProperty("cost", x.c.info.printed());
            y.addProperty("why", x.why(kinds));
            BuilderPage.facts(y, x.c);
            if (own) {
                y.addProperty("owned", q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0);
                y.add("yours", yours.tell(x, kinds, q, has.get(x)));
                if (q.mine != null) q.mine.tellElsewhere(y, x.c);
                if (q.mine != null && q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0) {   // the version the player has, and where it lies
                    q.mine.tell(y, x.c, 1, Double.NaN);
                    y.addProperty("mark", q.mine.onlyInDecks(x.c) ? "deck" : "yours");
                }
            }
            OptimizerPrices.Quote p = OptimizerPrices.quote(x.c.name);
            if (p != null && p.usd() != null) y.addProperty("price", p.usd());
            a.add(y);
        }
        o.add("commanders", a);
        // how many would be left with each colour button pressed (or let go), and with each second plan
        JsonObject next = new JsonObject();
        for (int i = 0; i < 6; i++) {
            int m = i == 5 ? want == 0 ? -1 : 0 : want <= 0 ? 1 << i : (want ^ 1 << i) == 0 ? -1 : want ^ 1 << i;
            boolean[] e = new boolean[1];
            List<Lead> n = levelled(coloured(fits, m, e), level);
            next.addProperty(String.valueOf("WUBRGC".charAt(i)), e[0] ? n.size() : 0);
        }
        o.add("next", next);
        if (kinds.size() < 2) {
            List<Lead> in = levelled(coloured(base, want, new boolean[1]), level).stream().filter(x -> kinds.stream().allMatch(x::suits)).toList();
            JsonObject also = new JsonObject();
            for (int i = 0; i < BuilderStyles.ALL.size(); i++) {
                Kind k = new Kind(BuilderStyles.ALL.get(i), null);
                if (kinds.stream().anyMatch(z -> z.style() == k.style())) continue;
                also.addProperty(k.id(), in.stream().filter(x -> x.suits(k)).count());
            }
            o.add("also", also);
        }
        return o;
    }

    // ------------------------------------------------------------------ how much of its deck the player owns

    /**
     * "89 of 100 are yours" without building the deck: how many good cards for it there are among the player's own (a quick count, marked
     * exact:false); a deck that was really built puts the exact number in its place (put).
     */
    static final class Yours {
        private static volatile Yours last;
        private final Map<String, Integer> owned;
        private final BitSet mine = new BitSet();
        private final Map<String, Integer> exact = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<String, Integer> guessed = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<Integer, double[]> byMask = new java.util.concurrent.ConcurrentHashMap<>();

        private Yours(Map<String, Integer> owned) {
            this.owned = owned;
            for (BuilderPool.Card c : BuilderPool.cards()) if (owned.getOrDefault(BuilderPool.key(c.name), 0) > 0) mine.set(c.id);
        }

        /** The same cards as last time: the numbers found since are kept. */
        static Yours of(DeckBuilder.Req q) {
            Yours y = last;
            if (y == null || y.owned != q.owned && !y.owned.equals(q.owned)) last = y = new Yours(q.owned);
            return y;
        }

        /** The strength and the cards to leave out make another deck, so they belong to the number. */
        private static String id(BuilderPool.Card c, List<Kind> kinds, DeckBuilder.Req q) { StringBuilder b = new StringBuilder(c.name); for (Kind k : kinds) b.append('|').append(k.id()); return b.append('#').append(q.bracket).append(' ').append(q.budget).append(new java.util.TreeSet<>(q.never)).append(new java.util.TreeSet<>(q.keep)).toString(); }

        void put(BuilderPool.Card c, List<Kind> kinds, DeckBuilder.Req q, int have) { exact.put(id(c, kinds, q), have); }
        Integer known(BuilderPool.Card c, List<Kind> kinds, DeckBuilder.Req q) { return exact.get(id(c, kinds, q)); }
        int have(Lead x, List<Kind> kinds, DeckBuilder.Req q) { Integer n = known(x.c, kinds, q); return n != null ? n : guessed.computeIfAbsent(id(x.c, kinds, q), k -> guess(x, q.budget != null && q.budget == 0)); }

        JsonObject tell(Lead x, List<Kind> kinds, DeckBuilder.Req q, int have) {
            JsonObject o = new JsonObject();
            o.addProperty("have", have);
            o.addProperty("of", 100);
            o.addProperty("exact", known(x.c, kinds, q) != null);
            return o;
        }

        /** What the count is made of, for a deck of these colors: the player's cards it may play besides lands, how good they are, and the same for the lands. */
        double[] parts(Lead x) {
            int m = x.c.mask;
            java.util.function.Predicate<forge.card.CardRules> no = DeckBuilder.barred(List.of(x.c.rules));   // fb-0378: Nikya's "You can't cast noncreature spells": those of the player's are none of the deck's
            return byMask.computeIfAbsent(no == DeckBuilder.CASTS_ALL ? m : 64 + x.c.id, k -> {
                List<BuilderPool.Card> all = BuilderPool.cards();
                double count = 0, spells = 0, lands = 0;
                for (int i = mine.nextSetBit(0); i >= 0; i = mine.nextSetBit(i + 1)) {
                    BuilderPool.Card c = all.get(i);
                    if ((c.mask & ~m) != 0 || c.basic || no.test(c.rules)) continue;
                    double good = Math.min(1, 0.25 + 2 * c.pop);
                    if (c.land()) lands += good; else { spells += good; count++; }
                }
                if (k >= 64) {   // the shop has fewer cards for it as well
                    double may = 0, any = 0;
                    for (BuilderPool.Card c : all) if ((c.mask & ~m) == 0 && !c.land()) { double good = Math.min(1, 0.25 + 2 * c.pop); any += good; if (!no.test(c.rules)) may += good; }
                    spells *= any / Math.max(1, may);
                }
                return new double[] { count, spells, lands };
            });
        }

        /**
         * About 37 lands and 63 other cards. More colors: more of the player's lands fit, but there are only so many places for them (LANDS,
         * the rest is basic lands), and the player's other cards have to stand against more cards from the shop. Basic lands count when the
         * player wrote them down. Fitted to decks really built for collections of 400, 1,800, 6,000 and 12,000 cards; for others it was off by 5 on average, by 3 with "only my cards".
         */
        private int guess(Lead x, boolean own) {
            double[] p = parts(x);
            // too few for a deck of them: DeckBuilder builds it with cards to buy after all, but takes the player's own first; the fewer there are, the nearer to a deck with cards to buy
            double all = own ? Math.min(1, p[0] * p[0] / (45 * 45)) : 0;
            return (int) Math.round((all > 0 ? all * guess(x, p, true) : 0) + (all < 1 ? (1 - all) * guess(x, p, false) : 0));
        }
        private double guess(Lead x, double[] p, boolean own) {
            int n = Integer.bitCount(x.c.mask), o = own ? 1 : 0;
            double few = ScryfallBulk.hasCards() ? 1 : FEW[n];
            double lands = LANDS[o][n] * full(p[2], MUCH[o][n] * few);
            double spells = own ? Math.min(62.5, p[0]) : 62 * full(Math.pow(p[1] / (SHOP[n] * few), 0.9), 1);
            double each = (own ? Math.max(0, 37 - lands) : BASICS[n]) / Math.max(1, n), basics = 0;   // of every color as many as the deck needs and the player has
            if (n == 0) basics = Math.min(each, owned.getOrDefault("wastes", 0));
            for (int i = 0; i < 5; i++) if ((x.c.mask & 1 << i) != 0) basics += Math.min(each, owned.getOrDefault(BASIC[i], 0));
            return Math.max(0, Math.min(100, spells + lands + basics));
        }
        // by the number of colors, 0 to 5; first with cards to buy, then "only my cards"
        private static final double[][] LANDS = { { 28, 8, 30, 32, 33.5, 33.5 }, { 28, 8.7, 18.6, 28, 30, 30 } };   // places for lands that aren't basic
        private static final double[][] MUCH = { { 100, 42, 172, 129, 139, 187 }, { 65, 52, 56, 71, 67, 78 } };   // good lands of the player's at which 63% of those places are filled
        private static final double[] BASICS = { 12, 30, 17, 11, 7.5, 9.5 };   // basic lands in a deck with cards to buy
        private static final double[] SHOP = { 239, 305, 925, 1190, 1250, 2200 };   // the same as MUCH for the other cards
        private static final double[] FEW = { 0.66, 0.73, 0.75, 0.76, 0.765, 0.77 };   // until the popularity list is there every card counts for less, the shop's too: how good all cards of n colors are then, against with the list
        private static final String[] BASIC = { "plains", "island", "swamp", "mountain", "forest" };
        private static double full(double have, double much) { return 1 - Math.exp(-have / much); }
    }
}
