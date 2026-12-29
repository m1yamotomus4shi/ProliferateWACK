// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import forge.card.CardEdition;
import forge.card.CardRules;
import forge.card.mana.ManaCostShard;
import forge.deck.CardRelationMatrixGenerator;
import forge.game.GameFormat;
import forge.item.PaperCard;
import forge.model.FModel;

/**
 * Deck Builder: the table of EVERY card a Commander deck may hold (about 32,000), made once per start (about 1 second), plus
 * what the builder asks about cards: is it on plan for a style, does it do what a commander's text asks for, how often do decks
 * of commanders LIKE this one play it. No network.
 *
 * Left out of the table (the app's own legality check lets them through, a player at a table would not): cards that exist only
 * on Arena / Magic Online, cards that exist only in joke sets, cards not released yet, and cards that need things outside the
 * 100 cards (Attractions, stickers, Contraptions, "from outside the game").
 *
 * Commanders the deck data (OptimizerPool: Commander.dat + the bundled precons) doesn't know, about half of them, are read from their
 * text: FEATURES is a list of "a commander that says this wants cards that do that". The same list finds the known commanders
 * most like it, and their decks' cards are the evidence (Near).
 */
final class BuilderPool {
    private BuilderPool() {}

    /** One card. id = its place in the table; pips = coloured symbols W U B R G (hybrid symbols are left out: either colour pays). */
    static final class Card {
        final int id;
        final PaperCard paper;
        final CardRules rules;
        final String name, hay;
        final RealCurve.Info info;
        final int mask, power, toughness;
        final int[] pips = new int[5];
        final boolean basic, noAi;
        int rank;             // Scryfall's popularity rank, 0 = not loaded / unknown
        double pop, usual;    // 0-1

        Card(int id, PaperCard p, RealCurve.Info info) {
            this.id = id;
            paper = p;
            rules = p.getRules();
            name = p.getName();
            this.info = info;
            mask = rules.getColorIdentity().getColor() & 31;
            power = num(rules.getMainPart().getPower());
            toughness = num(rules.getMainPart().getToughness());
            basic = OptimizerPlan.BASICS.contains(name);
            noAi = rules.getAiHints() != null && rules.getAiHints().getRemAIDecks();
            if (rules.getManaCost() != null) for (ManaCostShard s : rules.getManaCost()) {
                int c = s.getColorMask() & 31;
                if (Integer.bitCount(c) == 1) for (int i = 0; i < 5; i++) if (c == 1 << i) pips[i]++;
            }
            hay = OptimizerStyles.hay(rules) + "\n" + marks();
        }

        /** Searchable marks for what the text does not say in words (#big = power 4 or more ...). */
        private String marks() {
            StringBuilder b = new StringBuilder();
            boolean c = rules.getType().isCreature();
            if (c && power >= 4) b.append("#big ");
            if (c && power <= 2) b.append("#small ");
            if (c && toughness >= 4 && toughness > power) b.append("#wall ");
            if (c && has("Flying")) b.append("#flyer ");
            if (info.printed() >= 5) b.append("#mv5 ");
            if (info.printed() >= 6) b.append("#mv6 ");
            if (rules.getType().isLegendary() && !info.land()) b.append("#legend ");
            if (mask == 0 && !info.land()) b.append("#colorless ");
            if (Integer.bitCount(rules.getColor().getColor() & 31) >= 2) b.append("#multi ");
            return b.toString();
        }

        private boolean has(String keyword) {
            for (String k : rules.getMainPart().getKeywords()) if (k.equals(keyword)) return true;
            return false;
        }

        private static int num(String s) { try { return s == null ? 0 : Integer.parseInt(s); } catch (NumberFormatException e) { return 0; } }

        boolean land() { return info.land(); }
        private static final Pattern CLEARS = Pattern.compile("(?i)(?:destroy|exile|return|put|sacrifices?|tap|remove)s? (?:all|each|every|any number|half|\\w+ target)|damage[^.]*(?:each|all|every)[^.]*(?:creature|permanent|planeswalker)|all[^.]*(?:creatures?|permanents?)[^.]*(?:gets? -|are destroyed|become)|creatures?[^.]* get -|-x/-x|all creatures[^.]*/-|hands? all |\\boverload\\b|for each (?:creature|permanent|nonland)|each (?:player|opponent)[^.]*(?:sacrifices?|chooses?|destroys?|exiles?)|(?:destroy|exile)[^.]*(?:the rest|others?)|each [^.]*(?:creature|permanent)|-1/-1 counter"),
                SHIELDS = Pattern.compile("(?i)(?:creatures?|permanents?|you|it|they|commander|planeswalkers?|artifacts?|enchantments?|this|those|them)\\b(?<!enchanted land)[^.]*(?:hexproof|shroud|indestructible|protection from|phases? out|can't be (?:the target|countered|destroyed|sacrificed)|\\bward\\b|regenerate)|phase[sd]? out|regenerate|prevent (?:all|the next|that)|counter target|change (?:the|a) target|new targets?|exile [^.]*you control[^.]*(?:\\.|then|,)[^.]*return|would (?:die|be destroyed)[^.]*(?:creature|instead)|umbra armor|totem armor|can't lose|life total can't|gains? (?:hexproof|indestructible)|can't cast spells|\\bward\\b|silence");
        /** Sentences about what happens to one land ("that land gains indestructible"). */
        private static final Pattern LAND_ONLY = Pattern.compile("(?i)[^.\\n]*\\b(?:enchanted|that|target|this) land\\b[^.\\n]*");
        int cost() { return info.effective(); }
        /** The pile it lies in: "lands", "ramp", "draw", "removal", "wipes", "protection", "win" or "plan" (exactly one). */
        String pile() { String p = pile; if (p == null) pile = p = sort(); return p; }
        // asked for every card at every place of a deck: worked out once per card
        private String pile;
        private Boolean tapped, turns;
        private volatile int[] makes = { -1, 0 };
        boolean tapped() { Boolean b = tapped; if (b == null) tapped = b = LandBuilder.tapped(hay); return b; }
        boolean extraTurn() { Boolean b = turns; if (b == null) turns = b = BracketAnalyzer.isExtraTurn(Optimizer.oracle(rules)); return b; }
        int makes(int of) { int[] m = makes; if (m[0] != of) makes = m = new int[] { of, OptimizerPlan.makes(rules, of) }; return m[1]; }
        private static final Pattern GIFT = Pattern.compile("(?i)enchanted creature (?:can't be blocked|gets \\+|has|gains)"),
                HARMS = Pattern.compile("(?i)enchanted (?:creature|permanent)[^.\\n]* (?:can't (?:attack|block(?!ed))|loses|doesn't|gets -|is a)|\\b(?:destroy|gain control|return|counter|tap) (?:up to \\w+ )?(?:target|enchanted)|exile (?:target|enchanted)|damage to|you control enchanted|fights?\\b");
        /** Its own text gives no reason to play it: a body, or nothing the app has words for. */
        boolean vague() { Boolean b = vague; if (b == null) vague = b = BuilderWords.vague(this); return b; }
        private Boolean vague;
        private String sort() {
            if (land()) return "lands";
            String r = OptimizerPlan.ringOf(info);
            // a wipe clears permanents: damage to the players alone ("4 damage to each player") is no wipe; and to shield one land is no protection
            if ("wipes".equals(r) && !CLEARS.matcher(hay).find()) return "plan";
            if ("protection".equals(r) && !SHIELDS.matcher(LAND_ONLY.matcher(hay).replaceAll(" ")).find()) return "plan";
            // an Aura that only helps the creature it is on ("can't be blocked") answers nothing
            if ("interaction".equals(r) && GIFT.matcher(hay).find() && !HARMS.matcher(hay).find()) return "plan";
            if (r != null) return r.equals("interaction") ? "removal" : r;
            return info.role().equals(RealCurve.WINCON) ? "win" : "plan";
        }
        @Override public String toString() { return name; }
    }

    // ------------------------------------------------------------------ many cards side by side

    /**
     * The threads the big readings are shared out to: one processor stays free for the page and a game, and they step back for both. Work given
     * to them never takes a lock (cards(), types(), known(), asks(), CommanderList.all()): what it needs is worked out before. And nobody waits
     * for them while holding this class's lock, except the very first cards(), when there is nothing else to do yet.
     */
    private static final java.util.concurrent.ForkJoinPool WORKERS = new java.util.concurrent.ForkJoinPool(Math.max(1, Runtime.getRuntime().availableProcessors() - 1), pool -> {
        java.util.concurrent.ForkJoinWorkerThread t = java.util.concurrent.ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        t.setName("deck-builder-" + t.getPoolIndex());
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    }, null, false);

    /** work(0) ... work(n - 1), side by side; back when all are done. */
    static void each(int n, java.util.function.IntConsumer work) {
        if (java.util.concurrent.ForkJoinTask.getPool() == WORKERS) IntStream.range(0, n).parallel().forEach(work);
        else WORKERS.submit(() -> IntStream.range(0, n).parallel().forEach(work)).join();
    }

    // ------------------------------------------------------------------ the table

    private static volatile List<Card> cards;
    private static final Map<String, Card> BY_NAME = new HashMap<>();   // lower-case name and front face
    private static final Map<String, BitSet> STYLE = new ConcurrentHashMap<>(), HITS = new ConcurrentHashMap<>();
    private static long popAt = -1;

    /** Every card a Commander deck may hold; the first call takes about 2 seconds (call it from a background thread at start). */
    static synchronized List<Card> cards() {
        if (cards == null) {
            var files = WORKERS.submit(() -> { OptimizerPool.load(); ScryfallBulk.cardsAt(); });   // two files nothing here needs yet
            GameFormat f = FModel.getFormats().get("Commander");
            Date now = new Date();
            List<PaperCard> may = new ArrayList<>();
            for (PaperCard p : FModel.getMagicDb().getCommonCards().getUniqueCards()) {
                CardRules r = p.getRules();
                if (r == null || r.isCustom() || p.getName().startsWith("A-") && p.getName().length() > 2 && Character.isUpperCase(p.getName().charAt(2))) continue;
                if (f != null && (f.getBannedCardNames().contains(p.getName()) || !f.getFilterRules().test(p))) continue;
                if (!forge.StaticData.instance().getCommanderPredicate().test(p)) continue;
                may.add(p);
            }
            boolean[] fits = new boolean[may.size()];
            each(fits.length, i -> fits[i] = onPaper(may.get(i), now) && !NEEDS_MORE.matcher(OptimizerStyles.hay(may.get(i).getRules())).find());
            List<PaperCard> in = new ArrayList<>();
            for (int i = 0; i < fits.length; i++) if (fits[i]) in.add(may.get(i));
            in.sort(java.util.Comparator.comparing(PaperCard::getName));   // the same order on every PC, so ties fall the same way
            files.join();
            Card[] made = new Card[in.size()];   // no card is without rules here, so its place is its number
            each(made.length, i -> {
                Card c = made[i] = new Card(i, in.get(i), RealCurve.of(in.get(i).getRules()));
                c.usual = OptimizerPool.usual(c.name);
            });
            List<Card> out = List.of(made);
            for (Card c : out) BY_NAME.putIfAbsent(key(c.name), c);
            for (Card c : out) if (c.name.contains(" // ")) BY_NAME.putIfAbsent(key(c.name.substring(0, c.name.indexOf(" // "))), c);
            cards = out;
        }
        if (popAt != ScryfallBulk.cardsAt()) {   // the popularity list came in (or got newer) since
            popAt = ScryfallBulk.cardsAt();
            for (Card c : cards) {
                ScryfallBulk.Info b = ScryfallBulk.card(c.name);
                c.rank = b == null ? 0 : b.rank();
                double p = ScryfallBulk.popularity(c.name);
                c.pop = p >= 0 ? p : Math.min(1, 1.2 * Math.sqrt(c.usual));
            }
        }
        return cards;
    }

    static boolean ready() { return cards != null; }

    /** The cards for reading their text: no look at how popular they are now, so no lock once they are there. */
    private static List<Card> table() { List<Card> l = cards; return l != null ? l : cards(); }

    private static final Pattern NEEDS_MORE = Pattern.compile("(?i)\\battractions?\\b|\\bstickers?\\b|\\{TK\\}|\\bcontraptions?\\b|\\bfrom outside the game\\b(?![^(]*\\))|\\bante\\b|\\bassemble\\b|^[^\\n]*\\b(?:conspiracy|scheme|phenomenon|vanguard|dungeon)\\b");

    private static final Set<String> SILVER = Set.of("UGL", "UNH", "UST", "UND");   // silver-bordered sets: nothing in them may be played

    /** Printed on paper, in a set that is not a joke set, and out already. */
    private static boolean onPaper(PaperCard p, Date now) {
        if (!OptimizerPlan.BASICS.contains(p.getName())) for (PaperCard q : FModel.getMagicDb().getCommonCards().getAllCards(p.getName()))
            if (SILVER.contains(q.getEdition())) return false;   // a joke card printed again in a Secret Lair (Blacker Lotus) is still a joke card
        for (PaperCard q : FModel.getMagicDb().getCommonCards().getAllCards(p.getName())) {
            CardEdition e = FModel.getMagicDb().getEditions().get(q.getEdition());
            if (e == null || e.getType() == CardEdition.Type.ONLINE || e.getType() == CardEdition.Type.FUNNY || e.getType() == CardEdition.Type.UNKNOWN) continue;
            if ("SLX".equals(e.getCode())) continue;   // the second name of a card that is in the list under its first name
            if (e.getDate() == null || !e.getDate().after(now)) return true;
        }
        return false;
    }

    static String key(String name) { return BracketAnalyzer.norm(name); }

    /** Any card Forge knows by this name, allowed or not; null = none. */
    static PaperCard printed(String name) { return name.matches("(?s).*[\\p{L}\\p{N}].*") ? FModel.getMagicDb().getCommonCards().getCard(name.trim()) : null; }

    /** A card by its name (any case, front face alone is fine); null = not one a Commander deck may hold. */
    static Card find(String name) {
        cards();
        if (name == null || !name.matches("(?s).*[\\p{L}\\p{N}].*")) return null;   // "", "???": nothing Forge's own search can take
        String k = key(name);
        Card c = BY_NAME.get(k);
        if (c == null && k.contains("//")) c = BY_NAME.get(k.substring(0, k.indexOf("//")).trim());
        if (c == null && k.contains("/")) c = BY_NAME.get(k.replaceAll("\\s*/+\\s*", " // "));
        if (c == null) {   // "Lim-Dul's Vault", "Jotun Grunt": as typed on a keyboard without accents
            PaperCard p = FModel.getMagicDb().getCommonCards().getCard(name.trim());
            if (p != null) c = BY_NAME.get(key(p.getName()));
        }
        return c;
    }

    /**
     * The kept answer, or work it out and keep it. Not computeIfAbsent: that holds a part of the map while it works, and the work needs cards()
     * (this class's lock), while known() and asks() hold that lock and come in here. Two pages asking at the start then waited for each other for
     * ever (Dec 24, 2026: "Build" while the page was still getting ready). Two at once now both work it out, and the first answer counts.
     */
    static <V> V once(Map<String, V> kept, String key, java.util.function.Function<String, V> work) {
        V v = kept.get(key);
        if (v != null) return v;
        V mine = work.apply(key), first = kept.putIfAbsent(key, mine);
        return first != null ? first : mine;
    }

    /** The cards that match a pattern; worked out once per pattern (a few hundredths of a second), then kept. */
    static BitSet hits(Pattern p) {
        return once(HITS, p.pattern(), k -> { java.util.function.Predicate<Card> f = finds(p); return scan(f); });
    }

    private static volatile String[] small;   // the cards' texts in small letters, only while everything is read after a start

    /** Is this pattern in the card's text? While getting ready a card without the pattern's words is passed over (BuilderSieve). */
    private static java.util.function.Predicate<Card> finds(Pattern p) {
        String[] t = small;
        List<String> words = t == null ? null : BuilderSieve.words(p);
        return words == null ? c -> p.matcher(c.hay).find() : c -> BuilderSieve.may(words, t[c.id]) && p.matcher(c.hay).find();
    }

    private static BitSet scan(java.util.function.Predicate<Card> test) {
        List<Card> all = table();
        boolean[] hit = new boolean[all.size()];
        int parts = java.util.concurrent.ForkJoinTask.getPool() == WORKERS ? 8 : 128;   // few when it is one of many patterns: the others are looked for beside it
        each(parts, k -> { for (int i = (int) ((long) hit.length * k / parts), to = (int) ((long) hit.length * (k + 1) / parts); i < to; i++) hit[i] = test.test(all.get(i)); });
        BitSet b = new BitSet(all.size());
        for (int i = 0; i < hit.length; i++) if (hit[i]) b.set(i);
        return b;
    }

    /** The nonland cards on plan for a style (tribe: only for Tribal). Good stuff has none of its own. */
    static BitSet onPlan(OptimizerStyles.Style s, String tribe, Set<String> comboPieces) {
        if (s.id().equals(OptimizerStyles.GOOD)) return new BitSet();
        if (s.id().equals(OptimizerStyles.TRIBAL)) return tribe == null ? new BitSet() : tribe(tribe);
        return once(STYLE, s.id(), k -> {
            OptimizerStyles.Ctx ctx = new OptimizerStyles.Ctx(null, comboPieces, List.of());
            java.util.function.Predicate<Card> also = ALSO.containsKey(k) ? finds(ALSO.get(k)) : c -> false, not = NOT.containsKey(k) ? finds(NOT.get(k)) : c -> false;
            String[] t = small;
            List<String> words = t == null || s.card() == null ? null : BuilderSieve.words(s.card());   // without them the text says nothing for this style
            return scan(c -> !c.land() && (OptimizerStyles.onPlan(s, ctx, c.info, c.rules, words == null || BuilderSieve.may(words, t[c.id]) ? c.hay : "") || also.test(c)) && !not.test(c));
        });
    }

    private static Pattern p(String re) { return Pattern.compile(re, Pattern.CASE_INSENSITIVE); }

    /** On plan although the Deck Lab's style pattern misses them / off plan although it matches (the pattern reads single words). */
    private static final Map<String, Pattern> ALSO = Map.of(
            "tokens", p("whenever (?:a|another|one or more) (?:nontoken )?creatures? (?:you control )?enters?"),
            "aristocrats", p("^[^\\n]*creature[\\s\\S]*(?:undying|persist)\\b|return this card from your graveyard"),
            "reanimator", p("^[^\\n]*creature[\\s\\S]*#mv6[\\s\\S]*#big|^[^\\n]*creature[\\s\\S]*#big[\\s\\S]*#mv6")),
            NOT = Map.of(
            "voltron", p("^[^\\n]*\\bcreature\\b(?![\\s\\S]*(?:\\bequip|\\baura|\\battached|\\benchanted))"),   // a creature with hexproof of its own does nothing for the one you suit up
            "tokens", p("^(?![\\s\\S]*(?:creature tokens?|populate|tokens? you control|tokens? would|creatures you control get|creatures? (?:you control )?enters?))"));   // Treasure, Food and Clues alone are no crowd

    /** Cards of this creature type, or that name it. */
    static BitSet tribe(String type) {
        if (type.contains(" and ")) { BitSet b = new BitSet(); for (String t : both(type)) b.or(tribe(t)); return b; }
        return once(HITS, "tribe:" + type, k -> {
            Pattern named = names(type);
            // what "Elf|Elves", "Ogre|Ogres", "Dwarf|Dwarves" have in common: looking for that first is ten times quicker than the pattern
            String stem = type.endsWith("f") ? type.substring(0, type.length() - 1) : type.endsWith("man") ? type.substring(0, type.length() - 2) : type;
            BitSet own = types().of(type), any = once(HITS, "tribe:", x -> scan(c -> c.hay.contains("hangeling") || CHOSEN_TYPE.matcher(c.hay).find()));
            return scan(c -> !c.land() && (own.get(c.id) || any.get(c.id) || c.hay.contains(stem) && named.matcher(c.hay).find()));
        });
    }

    /** Only the creatures of the type itself (changelings too). */
    static BitSet tribeCreatures(String type) {
        if (type.contains(" and ")) { BitSet b = new BitSet(); for (String t : both(type)) b.or(tribeCreatures(t)); return b; }
        return once(HITS, "creatures:" + type, k -> {
            BitSet b = (BitSet) types().of(type).clone();
            b.or(once(HITS, "creatures:", x -> scan(c -> c.hay.contains("Changeling"))));
            b.and(once(HITS, "creatures", x -> scan(c -> c.rules.getType().isCreature())));
            return b;
        });
    }

    static final Pattern CHOSEN_TYPE = p("(?:creatures?|permanents?)[^.\\n]* of the chosen type|chosen creature type|share(?:s)? a creature type|creature type of your choice");

    /** "Cat and Dog" (a commander that names two types leads both) -> Cat, Dog; "Elf" -> Elf. */
    static List<String> both(String type) { return List.of(type.split(" and ")); }

    static Pattern names(String type) {
        if (type.contains(" and ")) { List<String> l = both(type); return Pattern.compile(names(l.get(0)).pattern() + "|" + names(l.get(1)).pattern()); }
        String t = Pattern.quote(type);
        String many = type.endsWith("f") ? Pattern.quote(type.substring(0, type.length() - 1)) + "ves" : type.endsWith("man") && !type.equals("Human") && !type.equals("Shaman") ? Pattern.quote(type.substring(0, type.length() - 2)) + "en" : t + "e?s";
        return Pattern.compile("(?<!non-)(?<!non)\\b(?:" + t + "|" + many + ")\\b");
    }

    // ------------------------------------------------------------------ what a commander asks for

    /**
     * "A commander whose text matches cmd wants cards whose type line + text match card."
     * says = what the commander does or likes, in plain words ("makes creature tokens"); because = what such a card does for it.
     */
    record Feature(String id, String says, String because, Pattern cmd, Pattern card) {
        BitSet hits() { return BuilderPool.hits(card); }
    }

    private static Feature f(String id, String says, String because, String cmd, String card) { return new Feature(id, says, because, p(cmd), p(card)); }
    /** A named mechanic: a commander that names it wants the cards that name it. */
    private static Feature w(String word, String says) { return f(word, says, "is part of the " + word + " theme", "\\b" + word, "\\b" + word); }

    /** Instants and sorceries that can point at several things, or at X of them. */
    static final String MANY_TARGETS = "^[^\\n]*\\b(?:instant|sorcery)\\b[\\s\\S]*(?:any number of|up to (?:two|three|four|five|x)|one or two|one, two|\\btwo|\\bthree|\\bx|each of)(?: [\\w-]+){0,2} targets?|^[^\\n]*\\b(?:instant|sorcery)\\b[\\s\\S]*(?:\\bx damage|\\bdraws? x|\\bx cards)";
    /** Small creatures with an effect when they enter, and ways to take a creature back to your hand. */
    static final String AGAIN = "^[^\\n]*creature(?![\\s\\S]*#mv5)[\\s\\S]*\\bwhen (?:this creature|[^.\\n,]{0,40}) enters|return (?:a|an|another|target|up to \\w+ target) [^.]*(?:creature|permanent)[^.]* you control to [^.]*hand";

    static final List<Feature> FEATURES = List.of(
            f("spells", "rewards you for casting instants and sorceries", "is an instant or sorcery, or pays you for casting them",
                    "\\binstants? (?:and|or|and/or) sorcer|magecraft|(?<!can't cast )noncreature spells?|prowess|\\binstant, sorcery", "^[^\\n]*\\b(?:instant|sorcery)\\b|magecraft|whenever you (?:cast|copy)[^.]*(?:instant|sorcery|noncreature)|instant and sorcery"),
            f("makestokens", "makes creature tokens", "makes the most of many creature tokens",
                    "create[^.]*creature tokens?|populate", "(?:creature )?tokens? you control|creatures you control (?:get \\+|have|gain)|populate|if [^.]*tokens? would be created|whenever (?:a|another|one or more) (?:nontoken )?creatures? (?:you control )?enters?|sacrifice (?:a|another) creature\\s*:|convoke|for each creature you control"),
            f("tokens", "cares about tokens", "makes tokens", "tokens? you control|populate|whenever [^.]*\\btokens? |if [^.]*tokens? would be", "(?<!controller )(?<!opponent )(?<!player )create[^.]*\\btokens?\\b|populate|tokens? would be created"),
            f("plus", "grows creatures with +1/+1 counters", "adds or uses +1/+1 counters", "\\+1/\\+1 counters?", "\\+1/\\+1 counters?|proliferate|(?:twice|double)[^.\\n]*counters"),
            f("minus", "uses -1/-1 counters", "works with -1/-1 counters", "-1/-1 counter", "-1/-1 counters?|proliferate|\\bpersist\\b|\\bwither\\b"),
            f("counters", "cares about counters of every kind", "adds or multiplies counters", "proliferate|one or more counters|number of counters|kinds? of counters?|counters? (?:among|on (?:it|them|that|permanents|creatures))",
                    "proliferate|\\+1/\\+1 counters?|(?:charge|loyalty|oil|experience|energy) counters?|double[^.\\n]*counters|additional counter|\\btoxic\\b"),
            f("artifacts", "gets more out of artifacts", "is an artifact, or rewards you for them",
                    "artifacts? (?:you control|spells?|cards?|creatures? you|enters?|tokens?|and/or|or enchantment you)|sacrifice (?:an?|another|one|two|three|x) (?:\\w+ )?artifacts?|noncreature artifact|for each artifact|\\bhistoric\\b|\\bmodular\\b|affinity for artifacts", "^[^\\n]*\\bartifact\\b|artifacts? you control|whenever [^.]*\\bartifact|create[^.]*(?:treasure|clue|food|thopter|servo|artifact) tokens?|affinity for artifacts"),
            f("equipment", "wants to carry Equipment", "is Equipment, or makes it better", "\\bequip(?:ment|ped)?\\b", "\\bequip(?:ment|ped)?\\b"),
            f("auras", "wants to be enchanted with Auras", "is an Aura, or pays you for them", "\\bauras?\\b|enchanted (?:creature|permanent|player)|is enchanted", "\\bauras?\\b|enchanted creature"),
            f("enchantments", "gets more out of enchantments", "is an enchantment, or rewards you for them", "enchantments? (?:you control|spells?|cards?|enters?|or (?!planeswalker|land))|constellation|artifact or enchantment (?:you|spell|card|enters)", "^[^\\n]*\\benchantment\\b|constellation|enchantments? you control|cast an enchantment"),
            f("yourgrave", "uses your graveyard", "fills your graveyard or works from there", "(?:your|from a|from any) graveyard|\\bescape\\b|\\bflashback\\b|self-mill", "you(?:r library)? mills?|\\bmill (?:a|two|three|four|five|x)|surveil|\\bflashback\\b|\\bescape\\b|\\bunearth\\b|\\bdredge\\b|into your graveyard|from your graveyard|cards? in your graveyard"),
            f("reanimate", "brings creatures back from the graveyard", "brings creatures back, or is worth bringing back", "(?:creature|permanent|nonland)[^.]*cards? [^.]*(?:from|in) (?:your|a|their|any) graveyards?", "graveyard (?:to|onto) the battlefield|return target creature card|into your graveyard|you mill|^[^\\n]*creature[\\s\\S]*\\bwhen [^.]*(?:enters|dies)"),
            f("mill", "puts opponents' libraries into the graveyard", "mills opponents, or uses their full graveyards", "(?:opponent|player)s?\\b[^.]*\\bmills?\\b|opponents?' graveyards?|put into an opponent's graveyard", "(?:opponent|player)s?\\b[^.]*\\bmills?\\b|opponents?' graveyards?|each graveyard"),
            f("youdiscard", "turns your discards into value", "discards cards, or is better in the graveyard", "whenever you discard|discard (?:a|your|two|one or more|an?)\\b|you discarded", "discard (?:a|your|two|one|that)\\b[^.]*|\\bmadness\\b|\\bcycling\\b|\\bconnives?\\b"),
            f("theydiscard", "makes opponents discard", "makes opponents discard, or punishes empty hands", "(?:opponent|each player|that player|target player)s? discards?|cards? in (?:their|that player's) hand", "(?:opponent|each player|that player|target player)s? discards?|cards? in (?:their|that player's) hand"),
            f("cycling", "rewards cycling", "has cycling, or rewards it", "\\bcycl(?:e|ing)\\b", "\\bcycl(?:e|ing)\\b|whenever you discard"),
            f("sacrifice", "sacrifices creatures for value", "is good to sacrifice, or pays you when something is",
                    "\\bsacrifice (?:a|an|another|one|two|three|x|any number)(?! (?:\\w+ )?(?:lands?|treasures?|foods?|clues?|bloods?|tokens?|artifacts?(?!,| or)))|whenever you sacrifice|\\bexploits?\\b|\\bdevour", "create[^.]*\\btokens?\\b|when(?:ever)? [^.]*\\bdies\\b|whenever you sacrifice|return this card from your graveyard|\\bundying\\b|\\bpersist\\b|sacrifice (?:a|another) (?:creature|permanent)"),
            f("dies", "gets something each time a creature dies", "makes creatures die at the right time, or pays you when they do", "\\bdies\\b|\\bdie\\b|died this turn|creatures? [^.]*put into [^.]*graveyard from the battlefield", "sacrifice (?:a|an|another) (?:\\w+ )?(?:creature|permanent)|whenever [^.]*\\bdies\\b|create[^.]*creature tokens?|return this card from your graveyard"),
            f("enters", "rewards creatures that enter the battlefield", "does something when it enters, or makes creatures enter again",
                    "whenever (?:a|an|another|one or more|this creature or)[^.]*(?:creature|permanent|nontoken|human|elf|dragon|\\w+) (?:you control )?enters?|enters(?: the battlefield)? under your control|triggers? an additional time", "^[^\\n]*creature[\\s\\S]*\\bwhen [^.\\n]*\\benters\\b|exile [^.]*you control[^.]*return|create[^.]*creature tokens?|triggers an additional time"),
            f("blink", "exiles your creatures and brings them back", "has an effect when it enters that you can use again and again", "exile [^.]*(?:then|\\. )?return|return (?:it|that card|those cards|them) to the battlefield", "^[^\\n]*creature[\\s\\S]*\\bwhen [^.\\n]*\\benters\\b|exile [^.]*you control[^.]*return|triggers an additional time"),
            f("lifegain", "rewards you for gaining life", "gains you life, or pays you for it", "you gain(?:ed)? [^.]*life|gained life|life you gained|life total is", "you gain [^.]*life|\\blifelink\\b|whenever you gain life|would gain life|gained life"),
            f("drain", "punishes opponents' life totals", "makes opponents lose life", "opponents? (?:loses?|lost) [^.]*life|loses? that much life|loses life", "(?:each|target|an) opponent (?:loses|lost)|player loses [^.]*life|damage to each opponent"),
            f("paylife", "pays its own life for power", "pays life for cards or power", "pay (?:\\d+|x) life|you (?:lose|lost) [^.]*life", "pay (?:\\d+|x) life|you lose [^.]*life|\\blifelink\\b"),
            f("burn", "deals damage without attacking", "deals damage, or makes damage bigger", "deals? [^.]*damage to (?:any target|each opponent|each player|target (?:player|opponent|creature or))|noncombat damage|(?:would deal|source you control deals) [^.]*damage", "deals? [^.]*damage to (?:any target|each opponent|each player|each other|target (?:player|opponent|creature or))|noncombat damage|(?:double|triple|plus \\d) [^.]*damage|damage plus"),
            f("attack", "wants to attack", "helps your creatures attack", "whenever [^.]*\\battacks?\\b|attacking creatures?|attacked (?:this|with)|\\bmyriad\\b|\\bexalted\\b|\\bbattle cry\\b|\\bmobilize\\b", "\\bhaste\\b|whenever [^.]*\\battacks?\\b|additional combat|attacking creatures?|can't be blocked|creatures you control (?:get \\+|have|gain)"),
            f("connect", "gets paid when it deals combat damage to a player", "helps your creatures get through", "combat damage to (?:a player|an opponent|one or more|that player|them)|\\bninjutsu\\b", "can't be blocked|\\bdouble strike\\b|combat damage to (?:a player|an opponent|one or more)|\\bninjutsu\\b|\\bmenace\\b|additional combat|\\bshadow\\b|\\bskulk\\b|#small [\\s\\S]*#flyer"),
            f("landfall", "rewards you for playing lands", "gets you more lands, or pays you when one enters", "\\blandfall\\b|whenever (?:a|one or more|another) lands?|additional lands?|number of lands|lands? you control", "\\blandfall\\b|whenever a land|search your library for [^.]*lands?|additional lands?|lands? you control|put a land card|play lands? "),
            f("landsback", "plays lands from the graveyard", "puts lands into the graveyard or gets them back", "land cards? [^.]*graveyard|lands? (?:is|are|cards?) put into [^.]*graveyard|play lands? from your graveyard", "land cards? [^.]*graveyard|sacrifice (?:a|this) land|lands? from your graveyard|you mill|search your library for [^.]*lands?"),
            f("draw", "gets stronger the more cards you draw", "draws cards, or rewards you for drawing", "whenever you draw|(?:second|third) card|cards? you(?:'ve| have) drawn|maximum hand size|cards in your hand|would draw a card", "\\bdraws? (?:a|two|three|four|x|that many|cards)|whenever you draw|cards in your hand"),
            f("theydraw", "uses the cards opponents draw", "makes everyone draw, or punishes it", "(?:opponent|player)s? draws?|each player's draw step", "(?:each|target|that) (?:player|opponent)s? draws?|whenever an opponent draws|discards? (?:their|his or her|your) hand"),
            f("steal", "plays with opponents' cards", "takes opponents' cards, or lets you use them", "gains? control of|you don't own|opponents? own|(?:opponent|player)'s? library[^.]*exile|exile[^.]*(?:opponent|player)'s? library", "gain control of|you don't own|opponent'?s? library[^.]*(?:exile|cast|play)|exile the top [^.]*(?:each|that|target) (?:opponent|player)|mana of any type can be spent"),
            f("copy", "copies things", "copies a creature or a spell, or is worth copying", "\\bcop(?:y|ies)\\b", "\\bcop(?:y|ies)\\b"),
            f("untap", "wants to be tapped and untapped", "untaps it or makes its ability come sooner", "(?:^|\\n|, )\\{T\\}[^\\n]*:|\\buntap\\b|becomes? tapped", "\\buntap (?:target|all|it|that|each|up to|another|equipped|enchanted)|(?:equipped creature|creatures you control|target creature)[^.]* (?:has|have|gains?) [^.]*haste|activate abilities [^.]*as though|becomes tapped"),
            f("big", "wants creatures with high power", "has high power, or uses it", "power (?:4|5|6|7) or greater|(?:greatest|total|highest) power|greater power|power among", "#big|power (?:4|5|6|7) or greater|(?:greatest|total) power|equal to (?:its|that creature's|the) [^.]*power"),
            f("small", "helps creatures with low power", "has low power, or helps creatures that do", "power (?:1|2|3) or less|power less than|base power and toughness 1/1", "#small[^#]*$|power (?:1|2|3) or less"),
            f("walls", "fights with toughness instead of power", "has high toughness", "\\bdefenders?\\b|toughness rather than|toughness (?:greater|4|5)|total toughness|greatest toughness", "#wall|\\bdefenders?\\b|toughness rather than"),
            f("flyers", "leads flying creatures", "flies, or helps creatures that do", "creatures? (?:you control )?with flying|flying creatures?", "#flyer|with flying"),
            f("vehicle", "drives Vehicles", "is a Vehicle, or helps drive them", "\\bvehicles?\\b|\\bcrews?\\b", "\\bvehicles?\\b|\\bcrews?\\b"),
            f("legends", "leads legendary permanents", "is legendary, or rewards you for legends", "legendary (?:creature|permanent|spell|card)s?|\\bhistoric\\b|another legendary", "#legend|legendary (?:creature|permanent|spell)s?|\\bhistoric\\b"),
            f("walkers", "works with planeswalkers", "is a planeswalker, or keeps them alive", "planeswalkers? you control (?:have|has|enters?|gets?)|planeswalker (?:spell|card)|loyalty (?:abilit|counter)", "^[^\\n]*planeswalker|loyalty (?:abilit|counter)|planeswalkers? you control|proliferate"),
            f("exilecast", "plays cards from exile", "lets you play cards from exile, or pays you for it", "(?:cast|play)[^.]*from exile|exile the top [^.]*(?:\\. |, )(?:you may|until)|from anywhere other than your hand|(?:cast|play) (?:it|that card|them|those cards) this turn", "exile the top [^.]*[\\s\\S]{0,60}(?:play|cast)|from exile|\\bforetell\\b|\\bplot\\b|\\bsuspend\\b|\\bcascade\\b|\\bdiscover\\b|\\badventure\\b|other than your hand"),
            f("topdeck", "uses the top card of your library", "puts the right card on top of your library, or looks there", "top (?:card )?of your library|\\bscry\\b|\\bsurveil\\b|\\bmiracle\\b", "\\bscry\\b|\\bsurveil\\b|top (?:\\w+ )?(?:cards? )?of your library|\\bmiracle\\b"),
            f("offturn", "plays on opponents' turns", "can be played on an opponent's turn", "(?:each|an) opponents?'?s? turns?|\\bflash\\b|not your turn|isn't your turn|during each other", "\\bflash\\b|^[^\\n]*\\binstant\\b|during each other player's|opponent's turn"),
            f("cheat", "puts big things onto the battlefield without paying", "is expensive to cast, so skipping its cost is worth a lot", "from your hand onto the battlefield|put [^.]*(?:creature|permanent|dragon|eldrazi)[^.]*onto the battlefield|without paying", "#mv6|top of your library|from your hand onto the battlefield"),
            f("costly", "wants expensive spells", "costs a lot, which is what it wants", "mana value (?:4|5|6|7|8) or greater|(?:greatest|highest) mana value|equal to (?:its|that (?:spell|card)'s) mana value", "#mv5"),
            f("xspells", "wants spells with X in their cost", "has X in its cost, or makes a lot of mana", "\\{X\\} (?:in|spell)|\\bx spells?\\b|with \\{x\\}|amount of mana", "\\{X\\}|double [^.]*mana|additional mana"),
            f("colorless", "likes colorless cards", "is colorless", "\\bcolorless (?:spells?|creatures? (?!tokens?)|cards?|permanents?)|\\bdevoid\\b", "#colorless|\\bcolorless\\b|\\bdevoid\\b"),
            f("multi", "likes cards of several colors", "has several colors", "\\bmulticolored\\b|\\bcolors? (?:of|among)|exactly (?:two|three) colors", "#multi|\\bmulticolored\\b"),
            f("poison", "wins with poison", "gives poison counters, or adds to them", "\\bpoison(?:ed)?\\b|\\binfect\\b|\\btoxic\\b|\\bcorrupted\\b", "\\bpoison(?:ed)?\\b|\\binfect\\b|\\btoxic\\b|\\bproliferate\\b"),
            f("energy", "uses energy", "makes or uses energy", "\\{E\\}|\\benergy\\b", "\\{E\\}|\\benergy\\b"),
            f("extracombat", "adds attack phases", "makes each attack count for more", "additional combat phase", "additional combat|\\bdouble strike\\b|\\bhaste\\b|whenever [^.]*\\battacks?\\b|combat damage to a player"),
            f("goad", "forces opponents to attack each other", "makes opponents attack somebody else", "\\bgoad|attacks? [^.]*other than you|attacks one of your opponents|creatures? (?:your opponents|that player|target player|target opponent) controls? attacks?[^.]*if able", "\\bgoad|attacks? [^.]*if able|can't attack you|attacks (?:one of )?your opponents"),
            f("gifts", "gives the whole table something", "gives everyone something, or keeps you safe", "each (?:player|opponent) (?:may|draws|gains|creates)|\\bjoin forces\\b|\\bvotes?\\b|\\btempting offer\\b", "each (?:player|opponent) (?:may|draws|gains|creates|untaps)|\\bvotes?\\b|can't attack you|\\bjoin forces\\b"),
            f("targets", "makes spells with several targets cheaper", "has several targets, or X of them", "for each target", MANY_TARGETS),
            f("castcreatures", "rewards you for casting creatures", "is a creature you like to cast again, or pays you for casting them", "whenever you cast (?:a|an|another) (?:\\w+ )?creature spell|creature spells? (?:you cast|cost)", "whenever you cast [^.]*creature spell|creature spells?|" + AGAIN),
            f("taxes", "slows everybody else down", "slows opponents down", "costs? \\{\\d\\} more|can't cast|can't untap|don't untap|can't (?:attack|search|activate)", "costs? \\{\\d\\} more|can't (?:cast|attack|search|activate|untap)|doesn't untap|don't untap"),
            f("treasure", "makes Treasure", "makes or uses Treasure", "\\btreasures?\\b", "\\btreasures?\\b|whenever you sacrifice|whenever [^.]*artifact"),
            f("facedown", "plays creatures face down", "can be played face down, or rewards it", "\\bmorph\\b|\\bface[- ]down\\b|\\bmanifest\\b|\\bdisguise\\b|\\bcloak\\b", "\\bmorph\\b|\\bmegamorph\\b|\\bface[- ]down\\b|\\bmanifest\\b|\\bdisguise\\b|\\bcloak\\b"),
            f("saga", "tells Sagas", "is a Saga, or gets more out of them", "\\bsagas?\\b|\\blore counters?\\b", "\\bsagas?\\b|\\blore counters?\\b|proliferate"),
            f("clue", "investigates for Clues", "makes or uses Clues", "\\bclues?\\b|\\binvestigate\\b", "\\bclues?\\b|\\binvestigates?\\b|whenever you sacrifice"),
            f("dungeon", "takes the initiative or goes into dungeons", "ventures into the dungeon or takes the initiative", "\\bventure\\b|\\binitiative\\b|\\bdungeon\\b", "\\bventure\\b|\\binitiative\\b|\\bdungeon\\b"),
            f("monarch", "makes you the monarch", "makes you the monarch, or protects the crown", "\\bmonarch\\b", "\\bmonarch\\b|can't attack you|\\bdeathtouch\\b"),
            f("party", "gathers a party", "counts for the party", "\\bparty\\b", "\\bparty\\b|^[^\\n]*(?:cleric|rogue|warrior|wizard)"),
            f("outlaws", "leads outlaws", "is an outlaw, or helps them", "\\boutlaws?\\b", "\\boutlaws?\\b|^[^\\n]*(?:assassin|mercenary|pirate|rogue|warlock)"),
            w("foods?", "bakes Food"), w("blood tokens?", "makes Blood"), w("maps?", "makes Maps"), w("roles?", "hands out Roles"), w("mutate", "mutates creatures"), w("kick(?:er|ed)", "likes kicked spells"),
            w("snow", "wants snow cards"), w("shrines?", "gathers Shrines"), w("gates?", "wants Gates"), w("explores?", "explores"), w("crimes?", "commits crimes"), w("adventures?", "sends creatures on Adventures"),
            w("rooms?", "unlocks Rooms"), w("modified", "leads modified creatures"), w("cascade", "cascades"), w("time counters?", "uses time counters"), w("the ring tempts", "is tempted by the Ring"), w("flip", "flips coins"),
            w("connives?", "connives"), w("suspect", "suspects creatures"), w("powerstones?", "makes Powerstones"), w("lessons?", "learns Lessons"), w("exhaust", "uses exhaust abilities"), w("bend", "bends the elements"), w("spacecraft|station", "stations Spacecraft"),
            w("experience counters?", "collects experience"), w("ongoing|sieges?|battles?\\b(?!field)", "fights battles"), w("landwalk|swampwalk|islandwalk|forestwalk", "walks past blockers"));

    /** What one commander (or a pair) asks for. */
    static final class Wants {
        final List<Feature> features = new ArrayList<>();
        final List<Double> weights = new ArrayList<>();
        final Set<String> tribes = new LinkedHashSet<>();   // creature types its text names
        String text = "";
    }

    private static final Map<String, Wants> WANTS = new ConcurrentHashMap<>();

    static Wants wants(List<CardRules> commanders) {
        StringBuilder k = new StringBuilder();
        for (CardRules r : commanders) k.append(r.getName()).append('|');
        return once(WANTS, k.toString(), x -> {
            Wants o = new Wants();
            StringBuilder t = new StringBuilder();
            for (CardRules r : commanders) t.append(own(r)).append('\n');
            o.text = t.toString();
            String asked = asked(o.text);
            for (Feature f : FEATURES) if (f.cmd().matcher(f.id().equals("burn") ? asked : o.text).find()) {
                o.features.add(f);
                // a theme only few cards have says more about the deck than one that half of all cards fit
                o.weights.add(Math.max(0.35, Math.min(1, 1 - 0.13 * (Math.log(Math.max(60, f.hits().cardinality())) / Math.log(2) - 9.5))));
            }
            // a small tax on the others next to something that helps you is a bonus, not the plan
            for (int i = 0; i < o.features.size(); i++) if (o.features.get(i).id().equals("taxes") && o.features.size() > 1) o.weights.set(i, 0.35);
            // the type of a token it makes or of a copy ("except it's a 4/4 black Zombie") is no theme; what it does for a type is
            // "non-Human" and "Doctor's companion" name a type without wanting it
            String cares = o.text.replaceAll("\\b[Nn]on-?[A-Z]\\w+|\\b(?i:doctor's companion)|(?i:whenever an? [a-z]+ deals (?:combat )?damage to you)|(?i:protection from [^.\\n]*)|(?i:partner with [^\\n]*)", "").replaceAll("(?i)creates?[^.]*?tokens?\\b(?: that are [^.]*)?", "create").replaceAll("(?i),? except [^.]*", "")
                    .replaceAll("(?i)\\b(?:it's|it is|that's|is|becomes?|are) an? [^.,]*", "is");
            for (String type : types().names()) if (cares.contains(type.endsWith("f") || type.endsWith("man") ? type.substring(0, type.length() - (type.endsWith("f") ? 1 : 2)) : type) && names(type).matcher(cares).find() && !itself(type, commanders)) o.tribes.add(type);
            return o;
        });
    }

    /** "When Archer enters" on Captain Jonathan Archer, who is no Archer: a name, not a creature type. */
    private static boolean itself(String type, List<CardRules> commanders) {
        for (CardRules r : commanders) if (r.getName().matches("[^,]* " + Pattern.quote(type) + "(?:,.*)?") && !r.getType().hasSubtype(type)) return true;
        return false;
    }

    /** "Whenever a creature enters, it deals 2 damage": the trigger is what the deck has to do, the damage is only the pay. */
    static String asked(String text) { return PAY.matcher(text).replaceAll("$1."); }
    private static final Pattern PAY = p("(\\bwhenever [^.,\\n]*\\b(?:enters?|dies|attacks?|sacrifices?|gains?|draws?|discards?|mills?|leaves|put)\\b[^.\\n]*?),[^.\\n]*\\bdamage\\b[^.\\n]*");

    /** A commander's rules text without reminder text and without its own name ("Goblin ... " in a name is not a tribe). */
    static String own(CardRules r) {
        String t = Optimizer.oracle(r).replaceAll("\\([^)]*\\)", "");
        // a line of plain keywords ("Flying, vigilance, deathtouch, lifelink") is how it fights, not what it wants
        t = t.replaceAll("(?im)^(?:(?:flying|vigilance|deathtouch|lifelink|trample|haste|first strike|double strike|menace|reach|hexproof|indestructible|flash|defender|shroud|fear|intimidate|ward ?(?:\\{\\d\\}|—[^\\n]*)?)(?:, |; |\\s*$))+", "");
        String n = r.getName().contains(" // ") ? r.getName().substring(0, r.getName().indexOf(" // ")) : r.getName();
        t = t.replace(n, "this creature");
        String shortName = n.replaceFirst(",.*| of .*| the .*", "");
        return shortName.length() > 3 ? t.replaceAll("\\b" + Pattern.quote(shortName) + "\\b", "this creature") : t;
    }

    /** The creature types in the order of their names, and the cards that have each. */
    private record Types(List<String> names, Set<String> set, Map<String, BitSet> cards) {
        BitSet of(String type) { return cards.getOrDefault(type, NOBODY); }
        private static final BitSet NOBODY = new BitSet();
    }
    private static volatile Types types;
    private static Types types() {
        Types t = types;
        if (t != null) return t;
        List<Card> all = table();
        synchronized (BuilderPool.class) {
            if (types == null) {
                Map<String, BitSet> m = new HashMap<>();
                for (Card c : all) for (String x : c.rules.getType().getCreatureTypes()) m.computeIfAbsent(x, k -> new BitSet(all.size())).set(c.id);
                Set<String> s = new java.util.TreeSet<>();
                for (String x : m.keySet()) if (x.length() > 2) s.add(x);
                types = new Types(List.copyOf(s), Set.copyOf(s), m);
            }
            return types;
        }
    }

    /** The cards with this type on their type line (all types: a changeling has it too). Not to be changed. */
    static BitSet typed(String type) { return types().of(type); }

    static boolean isType(String t) { return t != null && both(t).size() <= 2 && types().set().containsAll(both(t)); }

    // ------------------------------------------------------------------ commanders like this one

    /** A commander the deck data knows: what its text asks for, and how strongly its decks play each style. */
    private record Known(String name, int mask, Wants wants, Map<String, Integer> cards, int top, Map<String, Double> styles) {}
    private static volatile List<Known> known;
    private static volatile Map<String, Known> byName;

    private static final Object KNOWN = new Object(), ASKS = new Object();   // one works it out, others wait; never asked for while holding this class's lock

    private static List<Known> known() {
        List<Known> l = known;
        if (l != null) return l;
        synchronized (KNOWN) { if (known == null) known = readKnown(); return known; }
    }

    private static List<Known> readKnown() {
        ahead();
        Map<String, List<Map.Entry<PaperCard, Integer>>> m = CardRelationMatrixGenerator.cardPools.get("Commander");
        if (m == null || m.isEmpty()) m = forge.deck.io.CardThemedMatrixIO.loadMatrix("Commander");
        if (m == null) m = Map.of();
        List<Map.Entry<String, List<Map.Entry<PaperCard, Integer>>>> es = new ArrayList<>(m.entrySet());
        es.sort(Map.Entry.comparingByKey());
        List<OptimizerStyles.Style> styles = BuilderStyles.ALL.stream().filter(s -> !s.id().equals(OptimizerStyles.GOOD) && !s.id().equals(OptimizerStyles.TRIBAL)).toList();
        List<BitSet> plans = styles.stream().map(s -> onPlan(s, null, Set.of())).toList();
        Known[] out = new Known[es.size()];
        each(out.length, n -> {
            Map.Entry<String, List<Map.Entry<PaperCard, Integer>>> e = es.get(n);
            Card c = BY_NAME.get(key(e.getKey()));
            if (c == null) return;
            Map<String, Integer> has = new HashMap<>();
            int top = 1;
            for (Map.Entry<PaperCard, Integer> x : e.getValue()) if (x.getKey() != null) { has.merge(x.getKey().getName(), x.getValue(), Integer::sum); top = Math.max(top, x.getValue()); }
            int[] ids = new int[has.size()];
            double[] weigh = new double[ids.length];
            int many = 0;
            double sum = 0;
            for (Map.Entry<String, Integer> x : has.entrySet()) {
                Card k = BY_NAME.get(key(x.getKey()));
                if (k == null || k.land()) continue;
                ids[many] = k.id;
                sum += weigh[many++] = (double) x.getValue() / top;
            }
            Map<String, Double> st = new HashMap<>();
            for (int i = 0; i < styles.size(); i++) {
                double hit = 0;
                for (int k = 0; k < many; k++) if (plans.get(i).get(ids[k])) hit += weigh[k];
                st.put(styles.get(i).id(), sum == 0 ? 0 : hit / sum / styles.get(i).share());
            }
            out[n] = new Known(c.name, c.mask, wants(List.of(c.rules)), has, top, st);
        });
        return Arrays.stream(out).filter(java.util.Objects::nonNull).toList();
    }

    /** What reading many commanders needs, before it is shared out: the types, every style's cards, every feature's. */
    private static void ahead() {
        types();
        List<Runnable> l = new ArrayList<>();
        for (OptimizerStyles.Style s : BuilderStyles.ALL) l.add(() -> onPlan(s, null, Set.of()));
        for (Feature f : FEATURES) l.add(f::hits);
        each(l.size(), i -> l.get(i).run());
    }

    /** All that a commander is judged by is there: reading many of them side by side waits for nothing. */
    static void readyForLeads() { cards(); ahead(); byName(); }

    /** Everything a build needs, worked out ahead (the page opened, or the app has time). */
    static void warm() { warm(() -> { }); }

    /** page = run as soon as all is there that the page shows (the commanders, the types); what only a build needs comes after that. */
    static void warm(Runnable page) {
        List<Card> all = cards();
        if (asks == null || known == null) { String[] t = new String[all.size()]; each(t.length, i -> t[i] = all.get(i).hay.toLowerCase(Locale.ROOT)); small = t; }
        try {
            CommanderList.all();
            BuilderPage.types();
            page.run();
            asks();
        } finally { small = null; }
    }

    // ------------------------------------------------------------------ what a card needs around it

    /** A card that rewards something ("whenever another Goblin enters", "artifacts you control") is dead weight in a deck without it. */
    static final class Asks {
        final List<String> ids = new ArrayList<>();
        final List<Integer> least = new ArrayList<>();
        int[][] wants, gives;     // per card: the things it asks for, the things it is or makes
    }
    private static volatile Asks asks;

    static Asks asks() {
        Asks a = asks;
        if (a != null) return a;
        synchronized (ASKS) { if (asks == null) asks = readAsks(); return asks; }
    }

    private static Asks readAsks() {
        List<Card> all = table();
        types();
        Asks a = new Asks();
        List<BitSet> gives = new ArrayList<>(), wants = new ArrayList<>();
        Object[][] kinds = {
            { "Equipment", 5, "equipment you control|equipment spells?|equipment cards?|equip abilit|equip costs?|attach (?:target|an|any number of|another target) equipment|whenever [^.]*equipped creature you|for each equipment", "^[^\\n]*\\bequipment\\b" },
            { "Auras", 5, "auras? (?:spells?|cards?|you control)|for each aura|enchanted creatures? you control", "^[^\\n]*\\baura\\b" },
            { "artifacts", 12, "affinity for artifacts|metalcraft|improvise|artifacts you control|artifact spells? you cast|cast an artifact|for each artifact|(?:an|another)(?: nontoken)? artifact (?:you control )?enters|number of artifacts|artifact spells cost", "^[^\\n]*\\bartifact\\b|creates?[^.]*(?:treasure|clue|food|thopter|servo|construct|artifact)[^.]*token" },
            { "enchantments", 10, "constellation|enchantments you control|enchantment spells? you cast|cast an enchantment|for each enchantment|(?:an|another) enchantment (?:you control )?enters|number of enchantments|enchantment spells cost", "^[^\\n]*\\benchantment\\b" },
            { "spells", 15, "whenever you cast (?:or copy )?(?:an|your [a-z]+) instant or sorcery|magecraft|instant (?:and|or) sorcery (?:spells?|cards?) (?:you|in your)|for each instant", "^[^\\n]*\\b(?:instant|sorcery)\\b" },
            { "Vehicles", 4, "vehicles? you control|vehicle spells?|crews? (?:a )?vehicle", "^[^\\n]*\\bvehicle\\b" },
            { "planeswalkers", 4, "(?<!or )(?<!and )planeswalkers? you control (?:have|gets?|enters?)|cast a planeswalker|planeswalker spells?|activate[^.]*loyalty abilit[^.]*(?:you control|twice)|loyalty counters? on (?:each|target) planeswalker", "^[^\\n]*\\bplaneswalker\\b" },
            { "tokens", 9, "tokens? would be created|(?<!non)tokens you control (?:get|have)|would create one or more|\\bpopulate\\b|whenever you create", "creates?[^.]*tokens?" },
            { "+1/+1 counters", 10, "if one or more \\+1/\\+1 counters would|creatures? you control with (?:a )?\\+1/\\+1 counters?|\\bproliferate\\b|whenever (?:one or more|a) \\+1/\\+1 counters?", "\\+1/\\+1 counter|\\bproliferate\\b|enters with[^.]*counters?|^[^\\n]*\\bplaneswalker\\b|infect|toxic" },
            { "creatures", 20, "whenever (?:a|another)(?: nontoken)? creature you control (?:enters|dies|deals|attacks)|whenever another creature (?:enters|dies)|(?<!other )creatures you control get \\+|for each creature you control", "^[^\\n]*\\bcreature\\b|creates?[^.]*creature tokens?" },
            { "creatures in the graveyard", 9, "return target (?:creature|permanent) card from your graveyard to the battlefield|return target creature card from your graveyard to your hand|enchant creature card in a graveyard|put target creature card from (?:a|your) graveyard|creature cards? in your graveyard|return (?:a|up to \\w+ target) creature cards? [^.]*from your graveyard", "you mill|\\bmills? (?:a|two|three|four|five|six|x)|\\bsurveil|into your graveyard|then discard|discards? (?:a|two|your|their)|\\bdredge\\b|\\bconnives?\\b|sacrifice (?:a|another|this) creature|\\bcycling \\{|\\bevoke\\b" },
            { "colorless cards", 12, "colorless (?:creature|spell|permanent|card)s?|\\beldrazi (?:spell|creature|card)s?|eldrazi you control|mana value 7 or greater", "#colorless|\\bdevoid\\b|\\beldrazi\\b" },
            { "poison", 9, "\\bcorrupted\\b|(?:has|have) (?:three or more |\\w+ )?poison|for each poison|is poisoned", "\\binfect\\b|\\btoxic\\b|poison counters?" },
            { "ways to discard", 8, "whenever you (?:cycle or )?discard|\\bmadness\\b|if you(?:'ve)? discarded", "(?:then|may|,|\\.|:|^|\\n)\\s*discards? (?:a|two|three|your|that|up to|x)\\b|draw [^.]*discard|\\bconnives?\\b|\\bcycling\\b|discards? (?:their|your) hand" },
            { "life gain", 10, "whenever you gain life|if you(?:'ve)? gained life|would gain life", "you gain [^.]*life|\\blifelink\\b|gains? (?:that much|\\d+) life" },
            { "legends", 14, "legendary (?:creatures?|permanents?|spells?) you|cast a legendary|(?:cast|whenever) [^.]*historic|for each legendary", "^[^\\n]*\\blegendary\\b" },
            { "cards from exile", 8, "whenever you (?:play|cast)[^.]*from exile|spells? you cast from exile|from anywhere other than your hand", "exile the top[\\s\\S]{0,160}(?:play|cast)|\\bplot\\b|\\bforetell\\b|\\bcascade\\b|\\bdiscover\\b|\\bon an adventure|\\bsuspend\\b|\\brebound\\b" },
            { "power 4 or more", 12, "(?:creatures?|permanent)[^.]*(?:you control )?with power (?:4|5|6) or greater (?:enters?|you control)|you control a creature with power (?:4|5) or greater|\\bferocious\\b|\\bformidable\\b", "#big" },
            { "flyers", 10, "creatures? you control with flying|creatures with flying you control|other creatures with flying", "#flyer|creature tokens?[^.]*with flying" },
            { "sacrifices", 7, "whenever you sacrifice", "sacrifice (?:a|an|another|one or more|this|two|x)\\b|treasure|\\bfood\\b|\\bclue|investigate" },
            { "energy", 6, "pay[^.]*\\{E\\}", "gets? [^.]*\\{E\\}" },
            { "walls", 8, "defenders? you control|creatures? (?:you control )?with defender|toughness rather than", "#wall|\\bdefender\\b" },
            { "face-down creatures", 8, "face-down (?:creature|permanent)s? (?:you control|enters)|turned face up", "\\bmorph\\b|\\bmegamorph\\b|\\bmanifests?\\b|\\bdisguise\\b|\\bcloak\\b" },
            { "Shrines", 4, "shrines? you control", "^[^\\n]*\\bshrine\\b" } };
        each(2 * kinds.length, i -> hits(Pattern.compile((String) kinds[i / 2][2 + i % 2], Pattern.CASE_INSENSITIVE)));
        for (Object[] k : kinds) { a.ids.add((String) k[0]); a.least.add((Integer) k[1]); wants.add(hits(Pattern.compile((String) k[2], Pattern.CASE_INSENSITIVE))); gives.add(hits(Pattern.compile((String) k[3], Pattern.CASE_INSENSITIVE))); }
        // "Aura or Equipment": either will do
        BitSet both = (BitSet) wants.get(0).clone();
        both.and(wants.get(1));
        BitSet any = (BitSet) gives.get(0).clone();
        any.or(gives.get(1));
        wants.get(0).andNot(both); wants.get(1).andNot(both);
        a.ids.add("Auras or Equipment"); a.least.add(6); wants.add(both); gives.add(any);
        // creature types: what a card says about a type you control or cast; making tokens of the type is no demand
        Map<String, BitSet> types = new java.util.TreeMap<>();
        Pattern say = Pattern.compile("\\b([A-Z][a-z]+)(?: creatures?)?(?: you control| spells?\\b| creature cards?| cards? (?:from|in) your| enters| dies| attacks)");
        List<Set<String>> said = new ArrayList<>(java.util.Collections.nCopies(all.size(), null));
        each(all.size(), i -> {
            Card c = all.get(i);
            java.util.regex.Matcher m = say.matcher(c.hay);
            while (m.find()) {
                String t = m.group(1);
                if (!isType(t)) t = t.endsWith("ves") ? t.substring(0, t.length() - 3) + "f" : t.endsWith("men") ? t.substring(0, t.length() - 2) + "an" : t.replaceFirst("s$", "");
                if (isType(t) && !c.name.contains(m.group(1)) && !names(t).matcher(c.hay.replaceAll("(?s)" + m.group(1) + "(?<![Cc]reate[^.]{0,80}" + m.group(1) + ")", "")).find()) {   // the word first, then what stands before it: the other way round it looks back at every letter
                    if (said.get(i) == null) said.set(i, new HashSet<>());
                    said.get(i).add(t);
                }
            }
        });
        for (int i = 0; i < said.size(); i++) if (said.get(i) != null) for (String t : said.get(i)) types.computeIfAbsent(t, x -> new BitSet()).set(i);
        List<String> tribes = List.copyOf(types.keySet());
        each(tribes.size(), i -> tribe(tribes.get(i)));
        for (Map.Entry<String, BitSet> e : types.entrySet()) { a.ids.add(e.getKey()); a.least.add(7); wants.add(e.getValue()); gives.add(tribe(e.getKey())); }
        a.wants = lists(wants, all.size());
        a.gives = lists(gives, all.size());
        return a;
    }

    private static int[][] lists(List<BitSet> l, int n) {
        int[][] out = new int[n][];
        List<List<Integer>> x = new ArrayList<>();
        for (int i = 0; i < n; i++) x.add(null);
        for (int k = 0; k < l.size(); k++) for (int c = l.get(k).nextSetBit(0); c >= 0; c = l.get(k).nextSetBit(c + 1)) { if (x.get(c) == null) x.set(c, new ArrayList<>(2)); x.get(c).add(k); }
        for (int i = 0; i < n; i++) out[i] = x.get(i) == null ? NONE : x.get(i).stream().mapToInt(Integer::intValue).toArray();
        return out;
    }
    private static final int[] NONE = {};

    private static Map<String, double[]> usual;     // style -> {average, spread} over all known decks

    /**
     * How much MORE than other commanders' decks the known decks of this commander play a style: 0 = no more than anybody's, about 0.3 a little,
     * 1 = this is what they are; -1 = nobody knows. tribe = the creature type when the style is Tribal.
     */
    static double stands(String commander, OptimizerStyles.Style style, String tribe) {
        Known me = null;
        for (Known k : known()) if (k.name().equals(commander)) me = k;
        if (me == null) return -1;
        if (tribe != null) {
            double hit = 0, sum = 0;
            for (Map.Entry<String, Integer> x : me.cards().entrySet()) {
                Card c = BY_NAME.get(key(x.getKey()));
                if (c == null || c.land()) continue;
                sum += x.getValue();
                if (c.rules.getType().getCreatureTypes().contains(tribe)) hit += x.getValue();
            }
            return Math.min(1, 0.36 * Math.log(1 + 20 * (sum == 0 ? 0 : hit / sum)) / Math.log(2));
        }
        List<Known> all = known();   // before the lock
        synchronized (BuilderPool.class) {
            if (usual == null) {
                Map<String, double[]> m = new HashMap<>();
                for (OptimizerStyles.Style s : BuilderStyles.ALL) {
                    double n = 0, a = 0, q = 0;
                    for (Known k : all) { double x = k.styles().getOrDefault(s.id(), 0.0); n++; a += x; q += x * x; }
                    m.put(s.id(), new double[] { a / n, Math.sqrt(Math.max(1e-6, q / n - a / n * a / n)) });
                }
                usual = m;
            }
        }
        double[] u = usual.get(style.id());
        double z = (me.styles().getOrDefault(style.id(), 0.0) - u[0]) / u[1];
        return Math.min(1, 0.33 * Math.log(1 + Math.max(0, z)) / Math.log(2));
    }

    private static final Map<String, Double> RARE = new ConcurrentHashMap<>();

    /** 0 = every second commander's text asks for this style, 1 = hardly any does: the rarer, the more it says about the deck. */
    static double rare(OptimizerStyles.Style s) {
        return once(RARE, s.id(), k -> {
            int n = 0, hit = 0;
            for (Card c : cards()) if (c.rules.getType().isLegendary() && c.rules.getType().isCreature()) { n++; if (BuilderStyles.asks(s, own(c.rules))) hit++; }
            return Math.max(0, Math.min(1, Math.log((double) n / Math.max(1, hit)) / Math.log(2) / 7));
        });
    }

    private static Map<String, Known> byName() {
        Map<String, Known> m = byName;
        if (m == null) { m = new HashMap<>(); for (Known k : known()) m.putIfAbsent(k.name(), k); byName = m; }
        return m;
    }

    /** How strongly the known decks of this commander play a style (1 = as much as such a deck should), or -1. */
    static double plays(String commander, String style) {
        Known k = byName().get(commander);
        return k == null ? -1 : k.styles().getOrDefault(style, 0.0);
    }

    /**
     * How often decks of commanders like this one play each card: share (0-1) and lift (share minus what is usual for the card).
     * like = the names of the closest ones.
     */
    static final class Near {
        double[] share, lift;
        final List<String> like = new ArrayList<>();
        boolean any;
    }

    /** By what the commander asks for (style = null), or by a style played in these colours. */
    static Near near(List<Card> commanders, Wants w, int mask, OptimizerStyles.Style style, String tribe) {
        List<Card> all = cards();
        Near n = new Near();
        n.share = new double[all.size()];
        n.lift = new double[all.size()];
        Set<String> self = new HashSet<>();
        for (Card c : commanders) self.add(c.name);
        List<Sim> sims = new ArrayList<>();
        double own = 0;
        for (double x : w.weights) own += x * x;
        own += w.tribes.size() * 1.5;
        for (Known k : known()) {
            if (self.contains(k.name()) || Integer.bitCount(k.mask() & mask) == 0 && mask != 0) continue;
            double s;
            if (style == null) {
                double dot = 0, theirs = 0;
                for (int i = 0; i < k.wants().features.size(); i++) {
                    double x = k.wants().weights.get(i);
                    theirs += x * x;
                    if (w.features.contains(k.wants().features.get(i))) dot += x * x;
                }
                for (String t : k.wants().tribes) { theirs += 1.5; if (w.tribes.contains(t)) dot += 1.5; }
                s = own == 0 || theirs == 0 ? 0 : dot / Math.sqrt(own * theirs);
                if (s < 0.3) continue;
            } else if (style.id().equals(OptimizerStyles.TRIBAL)) {
                Card c = BY_NAME.get(key(k.name()));
                if (tribe == null || c == null) continue;
                s = k.wants().tribes.contains(tribe) ? 1 : c.rules.getType().getCreatureTypes().contains(tribe) ? 0.25 : 0;
                if (s == 0) continue;
            } else {
                s = Math.min(1.6, k.styles().getOrDefault(style.id(), 0.0));
                if (s < 0.7) continue;
                if (style.cmd() != null && style.cmd().matcher(k.wants().text).find()) s += 0.4;
            }
            sims.add(new Sim(k, s * colours(k, mask)));
        }
        return mix(n, sims, 24);
    }

    /** Commanders whose decks hold the same cards as a deck that is already begun (the cards say more than the commander's text). */
    static Near nearCards(List<Card> commanders, List<Card> cards, int mask) {
        Near n = new Near();
        n.share = new double[cards().size()];
        n.lift = new double[cards().size()];
        Set<String> self = new HashSet<>();
        for (Card c : commanders) self.add(c.name);
        List<Sim> sims = new ArrayList<>();
        double most = 0;
        for (Known k : known()) {
            if (self.contains(k.name()) || Integer.bitCount(k.mask() & mask) == 0 && mask != 0) continue;
            double s = 0;
            for (Card c : cards) s += Math.max(0, Math.min(1, k.cards().getOrDefault(c.name, 0) / (double) k.top()) - c.usual);
            s *= colours(k, mask);
            if (s > 0) { sims.add(new Sim(k, s)); most = Math.max(most, s); }
        }
        List<Sim> l = new ArrayList<>();
        for (Sim x : sims) l.add(new Sim(x.k(), x.sim() / most));
        return mix(n, l, 20);
    }

    private record Sim(Known k, double sim) {}

    private static double colours(Known k, int mask) {
        double shared = Integer.bitCount(k.mask() & mask), any = Integer.bitCount(k.mask() | mask);
        return mask == 0 && k.mask() == 0 ? 1 : 0.4 + 0.6 * shared / Math.max(1, any);
    }

    private static Near mix(Near n, List<Sim> sims, int top) {
        List<Card> all = cards();
        sims.sort((a, b) -> a.sim() != b.sim() ? Double.compare(b.sim(), a.sim()) : a.k().name().compareTo(b.k().name()));
        if (sims.size() > top) sims = sims.subList(0, top);
        if (sims.isEmpty()) return n;
        n.any = true;
        for (Sim s : sims) if (n.like.size() < 3) n.like.add(s.k().name());
        // per colour identity: how much weight the commanders have that could play such a card at all
        double[] could = new double[32];
        for (Sim s : sims) for (int m = 0; m < 32; m++) if ((m & ~s.k().mask()) == 0) could[m] += s.sim() * s.sim();
        for (Sim s : sims) for (Map.Entry<String, Integer> e : s.k().cards().entrySet()) {
            Card c = BY_NAME.get(key(e.getKey()));
            if (c != null) n.share[c.id] += s.sim() * s.sim() * Math.min(1, (double) e.getValue() / s.k().top());
        }
        double base = sims.get(0).sim() * sims.get(0).sim();
        for (Card c : all) {
            if (n.share[c.id] == 0) continue;
            n.share[c.id] /= could[c.mask] + 0.6 * base;   // a card only one lookalike could play is not "played by all"
            n.lift[c.id] = n.share[c.id] - c.usual;
        }
        return n;
    }

    // ------------------------------------------------------------------ two-card combos

    /** Two-card combos besides the bracket file's own list, so a Bracket 2-3 deck never holds one by accident. */
    static final List<List<String>> PAIRS = pairs();

    private static List<List<String>> pairs() {
        List<List<String>> out = new ArrayList<>();
        cross(out, List.of("Kiki-Jiki, Mirror Breaker", "Splinter Twin"), List.of("Corridor Monitor", "Combat Celebrant", "Hyrax Tower Scout", "Bounding Krasis", "Village Bell-Ringer", "Zealous Conscripts", "Intruder Alarm", "Deceiver Exarch", "Pestermite", "Restoration Angel"));
        cross(out, List.of("Dualcaster Mage", "Naru Meha, Master Wizard"), List.of("Ghostly Flicker", "Displace", "Electroduplicate", "Molten Duplication", "Twinflame", "Heat Shimmer", "Quasiduplicate", "Cackling Counterpart", "Saw in Half"));
        cross(out, List.of("Exquisite Blood", "Bloodthirsty Conqueror"), List.of("Defiant Bloodlord", "Starscape Cleric", "Vizkopa Guildmage", "Dina, Soul Steeper", "Vito, Thorn of the Dusk Rose", "Sanguine Bond", "Marauding Blight-Priest", "Enduring Tenacity"));
        cross(out, List.of("Staff of Domination", "Umbral Mantle", "Sword of the Paruns", "Pemmin's Aura", "Freed from the Real"), List.of("Priest of Titania", "Elvish Archdruid", "Circle of Dreams Druid", "Marwyn, the Nurturer", "Karametra's Acolyte", "Viridian Joiner", "Bloom Tender", "Faeburrow Elder", "Wirewood Channeler",
                "Magus of the Coffers", "Metalworker", "Selvala, Heart of the Wilds", "Kami of Whispered Hopes", "Sanctum Weaver", "Incubation Druid", "Gyre Sage", "Argothian Elder", "Arbor Adherent", "Cradle Clearcutter"));
        cross(out, List.of("Scurry Oak", "Herd Baloth", "Basking Broodscale"), List.of("Rosie Cotton of South Lane", "Ivy Lane Denizen", "Cathars' Crusade", "Juniper Order Ranger", "Blade of the Bloodchief", "Sadistic Glee"));
        cross(out, List.of("Animate Dead", "Necromancy", "Dance of the Dead"), List.of("Leonin Relic-Warder", "Abdel Adrian, Gorion's Ward", "Worldgorger Dragon"));
        cross(out, List.of("Deadeye Navigator", "Emiel the Blessed", "Displacer Kitten"), List.of("Peregrine Drake", "Great Whale", "Palinchron"));
        cross(out, List.of("Aggravated Assault"), List.of("Savage Ventmaw", "Neheb, the Eternal", "Bear Umbra", "Nature's Will", "Grand Warlord Radha", "Old Gnawbone", "Sword of Feast and Famine", "Klauth, Unrivaled Ancient", "Hellkite Charger"));
        cross(out, List.of("Basalt Monolith"), List.of("Forsaken Monument", "Mesmeric Orb", "Zirda, the Dawnwaker", "Rings of Brighthearth", "Power Artifact"));
        cross(out, List.of("Devoted Druid"), List.of("Swift Reconfiguration", "Luxior, Giada's Gift", "Quillspike", "Machine God's Effigy", "Vizier of Remedies"));
        cross(out, List.of("Spike Feeder"), List.of("Archangel of Thune", "Heliod, Sun-Crowned", "Light of Promise", "Cleric Class", "Sunbond"));
        cross(out, List.of("Aluren"), List.of("Shrieking Drake", "Cavern Harpy"));
        cross(out, List.of("Ashaya, Soul of the Wild"), List.of("Quirion Ranger", "Scryb Ranger", "Argothian Elder"));
        cross(out, List.of("Presence of Gond"), List.of("Midnight Guard", "Intruder Alarm"));
        cross(out, List.of("Time Sieve"), List.of("Thopter Assembly", "Tivit, Seller of Secrets"));
        cross(out, List.of("Niv-Mizzet, Parun", "Niv-Mizzet, the Firemind"), List.of("Curiosity", "Ophidian Eye", "Tandem Lookout"));
        cross(out, List.of("Combat Celebrant"), List.of("Helm of the Host", "Rionya, Fire Dancer"));
        out.addAll(List.of(List.of("Food Chain", "Prossh, Skyraider of Kher"), List.of("Intruder Alarm", "Krenko, Mob Boss"), List.of("Gravecrawler", "Phyrexian Altar"), List.of("Animar, Soul of Elements", "Ancestral Statue"),
                List.of("Eldrazi Displacer", "Brood Monitor"), List.of("Famished Paladin", "Resplendent Mentor"), List.of("The Gitrog Monster", "Dakmor Salvage"), List.of("Sliver Queen", "Mana Echoes"), List.of("Zirda, the Dawnwaker", "Grim Monolith"),
                List.of("Sage of Hours", "Ezuri, Claw of Progress"), List.of("The Chain Veil", "Teferi, Temporal Archmage"), List.of("Magistrate's Scepter", "Contagion Engine"), List.of("Palinchron", "High Tide"), List.of("Palinchron", "Phantasmal Image"),
                List.of("Earthcraft", "Squirrel Nest"), List.of("Curiosity", "Glint-Horn Buccaneer"), List.of("Sensei's Divining Top", "Mystic Forge"), List.of("Bolas's Citadel", "Aetherflux Reservoir"), List.of("Mindcrank", "Bloodchief Ascension"),
                List.of("Phyrexian Dreadnought", "Stifle"), List.of("Painter's Servant", "Grindstone")));
        return List.copyOf(out);
    }

    private static void cross(List<List<String>> out, Collection<String> a, Collection<String> b) { for (String x : a) for (String y : b) if (!x.equals(y)) out.add(List.of(x, y)); }

    /** lower-case card -> the lower-case cards it makes a two-card combo with (the bracket file's list and PAIRS). */
    static Map<String, Set<String>> combos(BracketAnalyzer.Data data) {
        Map<String, Set<String>> m = new LinkedHashMap<>();
        List<List<String>> all = new ArrayList<>(PAIRS);
        if (data != null) for (BracketAnalyzer.Combo c : data.combos) if (c.cards().size() == 2) all.add(c.cards());
        for (List<String> c : all) {
            m.computeIfAbsent(key(c.get(0)), k -> new HashSet<>()).add(key(c.get(1)));
            m.computeIfAbsent(key(c.get(1)), k -> new HashSet<>()).add(key(c.get(0)));
        }
        return m;
    }

    static String words(Collection<String> l) {
        List<String> a = new ArrayList<>(l);
        return a.isEmpty() ? "" : a.size() == 1 ? a.get(0) : String.join(", ", a.subList(0, a.size() - 1)) + " and " + a.get(a.size() - 1);
    }

    static String lower(String s) { return s.toLowerCase(Locale.ROOT); }

    /** Tests only. */
    static int[] sizes() { return new int[] { cards().size(), known().size(), Arrays.stream(FEATURES.toArray()).toArray().length }; }
}
