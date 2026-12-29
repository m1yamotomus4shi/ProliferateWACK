// Proliferate. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import forge.card.CardRules;
import forge.card.CardType;

/**
 * 0.3.6 (player report fb-0269: Tovolar, Dire Overlord as card draw for a Dinosaur deck; he only draws for Wolves and Werewolves).
 * What a suggested card needs from the deck: creature types, colours and kinds of cards ("Goblins you control", "whenever you cast a red
 * spell", "sacrifice an artifact", "of the chosen type"). An ability whose need the deck does not meet is read as not there: a card
 * that loses its job (draw, ramp, removal ...) with it, or everything it does, is no suggestion; of any other card only the abilities
 * that work count for "fits your plan". Read from the rules text, so it is an estimate; words it does not know are never a need.
 */
final class OptimizerNeeds {
    /** Cards the deck plays or makes: as for the token and counter doublers, 8 of 99 is about one in the first 13 cards you see. */
    static final int ENOUGH = Optimizer.ENOUGH_TO_MULTIPLY;

    private static Pattern p(String re) { return Pattern.compile(re, Pattern.CASE_INSENSITIVE); }

    /** What a card is, or what a token it makes is: lower-case types, colours, kinds. any = every creature type (Changeling). */
    private record Thing(Set<String> words, boolean any) {}
    /** One thing asked for in one of several ways ("Aura, Equipment, or Vehicle"): each way = words that must all fit. chosen = "of the chosen type". */
    private record Need(List<Set<String>> ways, boolean chosen) {}
    /** One sentence and the tokens it makes; head = the need stands in a trigger or cost, so the rest of that line goes with it. */
    private record Part(int line, String text, List<Need> needs, boolean head, List<Thing> makes) {}
    private record Card(List<Part> parts) {}

    private static final Map<String, Card> CACHE = new ConcurrentHashMap<>();
    private final List<Thing> deck = new ArrayList<>();
    private final List<Integer> copies = new ArrayList<>(), owner = new ArrayList<>();
    private final Map<Need, Boolean> met = new java.util.HashMap<>();
    private final String tribe;

    OptimizerNeeds(List<RealCurve.Line> lines, String tribe) {
        this.tribe = tribe;
        int cards = 0;
        for (RealCurve.Line l : lines) {
            List<Thing> all = new ArrayList<>();
            for (Part q : read(l.rules()).parts()) all.addAll(q.makes());
            all.add(thing(l.rules()));
            for (Thing t : all) { deck.add(t); copies.add(l.count()); owner.add(cards); }   // counts once, for what it is or for what it makes
            cards++;
        }
    }

    /** The candidates that do something in this deck, each with only the text that works here. */
    List<OptimizerPool.Cand> works(List<OptimizerPool.Cand> pool, java.util.function.BiPredicate<RealCurve.Info, String> fills) {
        List<OptimizerPool.Cand> out = new ArrayList<>(pool.size());
        for (OptimizerPool.Cand x : pool) {
            Card c = x.info().land() ? null : read(x.card().getRules());
            if (c == null || c.parts().stream().allMatch(q -> q.needs().isEmpty())) { out.add(x); continue; }
            // its own tokens count (Krenko brings his Goblins), but only from an ability that works: Magda makes no Treasure without Dwarves
            List<Part> on = c.parts(), was;
            do { was = on; on = working(c.parts(), was); } while (on.size() < was.size());
            StringBuilder kept = new StringBuilder(), gone = new StringBuilder();
            for (Part q : c.parts()) (on.contains(q) ? kept : gone).append(q.text()).append('\n');
            if (gone.isEmpty()) { out.add(x); continue; }
            boolean lost = false;
            for (Map.Entry<String, Pattern> j : JOBS.entrySet())
                lost |= fills.test(x.info(), j.getKey()) && j.getValue().matcher(gone).find() && !j.getValue().matcher(kept).find();
            boolean ours = tribe != null && x.card().getRules().getType().getCreatureTypes().contains(tribe);
            if (lost || !ours && !SAYS.matcher(CHOOSE.matcher(kept).replaceAll("")).find()) continue;
            out.add(new OptimizerPool.Cand(x.card(), x.info(), x.card().getRules().getType() + "\n" + kept, x.with(), x.usual(), x.gameChanger(), x.base(), x.n(), x.inc()));
        }
        return out;
    }

    /** The parts of a card whose needs the deck, or the card itself with those of its parts that worked so far, meets. */
    private List<Part> working(List<Part> all, List<Part> soFar) {
        List<Thing> own = new ArrayList<>();
        for (Part q : soFar) own.addAll(q.makes());
        List<Part> out = new ArrayList<>();
        int off = -1;
        boolean lastOff = false;
        for (Part q : all) {
            // "You may behold a Dragon. If you do, create a Treasure token."
            boolean ok = q.line() != off && !(lastOff && GOES_ON.matcher(q.text()).find()) && q.needs().stream().allMatch(n -> met(n, own));
            if (ok) out.add(q);
            else if (q.head()) off = q.line();
            lastOff = !ok;
        }
        return out;
    }

    /** What the words of a job look like in rules text. */
    private static final Map<String, Pattern> JOBS = Map.of(
            "draw", p("\\bdraws?\\b|into your hand|search your library|\\byou may (?:play|cast)\\b|investigate|connive"),
            "ramp", p("\\badds?\\b|\\bland|treasure|costs? \\{?\\w+\\}? less|\\buntap"),
            "interaction", p("destroy|exile|counter target|damage|sacrifice|fight|gets? -|return [^.]*owner|gain control|can't|tap target"),
            "wipes", p("destroy|exile|damage|sacrifice|gets? -|return"),
            "protection", p("hexproof|indestructible|protection|shroud|ward|phase|prevent|return|regenerate|can't"));
    /** More than keywords: a sentence or an ability. */
    private static final Pattern SAYS = Pattern.compile("[.:—]"), GOES_ON = p("^\\W*(?:if|when) you (?:do|don't)\\b"), CHOOSE = Pattern.compile("(?im)^\\s*choose (?:one|two|any|up)[^\\n]*—\\s*$");

    private boolean met(Need n, List<Thing> own) {
        if (n.chosen()) return tribe != null;
        for (Thing t : own) for (Set<String> w : n.ways()) if (fits(t, w)) return true;
        return met.computeIfAbsent(n, k -> {
            int sum = 0, last = -1;
            for (int i = 0; i < deck.size(); i++) {
                if (owner.get(i) == last) continue;
                for (Set<String> w : k.ways()) if (fits(deck.get(i), w)) { sum += copies.get(i); last = owner.get(i); break; }
            }
            return sum >= ENOUGH;
        });
    }

    private static boolean fits(Thing t, Set<String> want) {
        for (String w : want) if (!t.words().contains(w) && !(t.any() && CREATURE_TYPES.contains(w))) return false;
        return true;
    }

    // ------------------------------------------------------------------ reading cards

    private static final Set<String> CREATURE_TYPES = ConcurrentHashMap.newKeySet();
    private static final Map<Integer, String> COLOURS = Map.of(1, "white", 2, "blue", 4, "black", 8, "red", 16, "green");
    private static final Set<String> KINDS = Set.of("artifact", "enchantment", "instant", "sorcery", "planeswalker", "battle", "legendary", "snow", "historic",
            "equipment", "aura", "vehicle", "saga", "shrine", "food", "clue", "treasure", "blood", "curse", "class", "room", "map", "background",
            "white", "blue", "black", "red", "green", "colorless", "multicolored");
    /** Every deck has them or they say nothing about a kind: "creature" and "land" are counted, the others fit everything. */
    private static final Set<String> COUNTED = Set.of("creature", "land"), PLAIN = Set.of("permanent", "spell", "card", "token", "nontoken", "other", "another", "untapped",
            "tapped", "attacking", "blocking", "a", "an", "each", "all", "the", "target", "more", "one", "two", "three", "four", "five", "x", "any", "number", "of", "basic", "single");
    private static final Set<String> JOIN = Set.of("or", "and", "and/or");

    private static Thing thing(CardRules r) {
        Set<String> w = new HashSet<>();
        for (Object o : r.getType().getCoreTypes()) w.add(o.toString().toLowerCase(Locale.ROOT));
        for (Object o : r.getType().getSupertypes()) w.add(o.toString().toLowerCase(Locale.ROOT));
        for (String s : r.getType().getSubtypes()) w.add(s.toLowerCase(Locale.ROOT));
        if (w.contains("artifact") || w.contains("legendary") || w.contains("saga")) w.add("historic");
        if (!w.contains("land")) {
            int n = 0;
            for (Map.Entry<Integer, String> c : COLOURS.entrySet()) if ((r.getColor().getColor() & c.getKey()) != 0) { w.add(c.getValue()); n++; }
            if (n != 1) w.add(n == 0 ? "colorless" : "multicolored");
        }
        String t = Optimizer.oracle(r).toLowerCase(Locale.ROOT);
        return new Thing(w, t.contains("changeling") || t.contains("is every creature type"));
    }

    private static String word(String raw) {
        String w = raw.contains("{") ? "" : raw.replaceAll("[^A-Za-z'/-]", "");   // {Q} is no creature type here
        if (w.isEmpty()) return "";
        if (Character.isUpperCase(w.charAt(0))) {
            String one = CardType.Constant.singularTypes.getOrDefault(w, w);
            if (CardType.isACreatureType(one)) { one = one.toLowerCase(Locale.ROOT); CREATURE_TYPES.add(one); return "#" + one; }
        }
        w = w.toLowerCase(Locale.ROOT);
        if (KINDS.contains(w) || COUNTED.contains(w) || PLAIN.contains(w) || JOIN.contains(w)) return w;
        String one = w.equals("sorceries") ? "sorcery" : w.endsWith("s") ? w.substring(0, w.length() - 1) : w;
        return KINDS.contains(one) || COUNTED.contains(one) || PLAIN.contains(one) ? one : "";
    }

    private static final Pattern MAKES = p("\\b(?:creates?|those tokens plus|that many)\\b[^.\\n]*?\\btokens?\\b(?:[^.\\n]*?\\btokens?\\b)*"), AMASS = Pattern.compile("(?i:amass) ([A-Z]\\w+)"), INVESTIGATE = p("\\binvestigates?\\b"),
            CHOSEN = p("choose a creature type|chosen type|shares? (?:a|at least one|no) creature types?|same creature type|creature type of your choice"),
            NOT_OURS = p("\\b(?:destroys?|exiles? (?:all|target|each|up)|counters? target|protection from|blocked|named|damage to|becomes?|gain control of|isn't|aren't|wasn't|not|choose (?!target|an?\\b|up))\\b[^,:;]*$|\\bexcept\\b|\\b(?:is|are) $|\\byou,? $"),
            THEIRS = p("^\\s*—|^\\W*(?:(?:an? |your |target |each |that )?(?:opponents?|player|players)\\b|defending|they control|you don't control|in addition)"),
            ZONE = p("\\byour (?:graveyard|hand|library)\\b|\\breveal|\\bdiscard");

    static Card read(CardRules r) { return CACHE.computeIfAbsent(r.getName(), k -> parse(r)); }

    private static Card parse(CardRules r) {
        String text = Optimizer.oracle(r).replaceAll("\\([^)]*\\)", "");
        for (String n : r.getName().split(" // ")) {
            text = text.replace(n, "this");
            if (n.contains(",")) text = text.replace(n.substring(0, n.indexOf(',')), "this");
        }
        List<Part> parts = new ArrayList<>();
        int line = 0;
        Set<String> self = thing(r).words();
        boolean chooses = text.toLowerCase(Locale.ROOT).contains("creature type");
        for (String l : text.split("\n")) {
            line++;
            boolean first = true, trigger = p("^\\W*(?:[\\w' ]+ — )?(?:when|whenever|at the)\\b").matcher(l).find();
            for (String s : l.split("(?<=[.])\\s+|(?=, then )")) {
                if (s.isBlank()) continue;
                int head = !first ? 0 : trigger ? s.indexOf(',') : s.indexOf(':');
                boolean[] inHead = { false };
                parts.add(new Part(line, s.trim(), needs(s, head, inHead, self, chooses), inHead[0], makes(s)));
                first = false;
            }
        }
        return new Card(parts);
    }

    private static List<Thing> makes(String s) {
        List<Thing> out = new ArrayList<>();
        Matcher m = MAKES.matcher(s);
        while (m.find()) for (String one : m.group().split("(?i)\\btokens?\\b")) {
            Set<String> w = new HashSet<>();
            for (String t : one.split("\\s+")) { String k = word(t).replace("#", ""); if (!k.isEmpty()) w.add(k); }
            for (String a : List.of("treasure", "food", "clue", "blood", "map", "equipment", "vehicle")) if (w.contains(a)) w.add("artifact");
            if (w.contains("artifact")) w.add("historic");
            out.add(new Thing(w, one.toLowerCase(Locale.ROOT).contains("changeling")));
        }
        m = AMASS.matcher(s);
        while (m.find()) out.add(new Thing(new HashSet<>(List.of("creature", "army", "black", word(m.group(1)).replace("#", ""))), false));
        if (INVESTIGATE.matcher(s).find()) out.add(new Thing(Set.of("clue", "artifact", "historic"), false));
        return out;
    }

    private static List<Need> needs(String s, int head, boolean[] inHead, Set<String> self, boolean chooses) {
        List<Need> out = new ArrayList<>();
        Matcher m = CHOSEN.matcher(s);
        if (chooses && m.find()) { out.add(new Need(List.of(), true)); inHead[0] |= m.start() < head; }
        List<int[]> made = new ArrayList<>();
        for (m = MAKES.matcher(s); m.find();) made.add(new int[] { m.start(), m.end() });
        List<String> run = new ArrayList<>();
        int start = -1, end = -1;
        for (m = Pattern.compile("\\S+").matcher(s); ; ) {
            boolean more = m.find();
            String raw = more ? m.group() : "", w = word(raw);
            if (more && !w.isEmpty()) {
                if (run.isEmpty()) start = m.start();
                run.add(w);
                end = m.end();
                if (raw.endsWith(",")) run.add("or");
                if (!raw.matches(".*[:.;\"—]$")) continue;
            }
            if (!run.isEmpty()) {
                Need n = need(s, run, start, end, made, self);
                if (n != null) { out.add(n); inHead[0] |= start < head; }
                run.clear();
            }
            if (!more) return out;
        }
    }

    /** Is this run of known words ("another Wolf or Werewolf") something the card asks of your deck? */
    private static Need need(String s, List<String> run, int start, int end, List<int[]> made, Set<String> self) {
        boolean type = run.stream().anyMatch(w -> w.startsWith("#"));
        if (!type && run.stream().noneMatch(KINDS::contains)) return null;
        for (int[] x : made) if (start >= x[0] && start < x[1]) return null;
        String before = s.substring(0, start), after = s.substring(end), low = s.toLowerCase(Locale.ROOT);
        if (NOT_OURS.matcher(before).find() || THEIRS.matcher(after).find()) return null;
        boolean yours = p("^\\W*you control\\b").matcher(after).find() || p("\\bsacrifice $").matcher(before).find() && !low.contains("opponent")
                || run.contains("spell") && p("\\byou cast\\b").matcher(s).find() || run.contains("card") && ZONE.matcher(s).find();
        if (!type && !yours) return null;
        if (run.contains("planeswalker") && low.contains("creature")) return null;   // "you, planeswalkers you control, and other creatures you control"
        if (low.matches(".*\\b(?:a|another|target|each|untapped|among) legendary creatures?\\b.*")) return null;   // your commander is one
        if (p("^ (?:you control )?have \"").matcher(after).find() && !run.contains("other") && run.stream().anyMatch(w -> w.startsWith("#") && self.contains(w.substring(1)))) return null;   // a Sliver has what it gives
        List<Set<String>> ways = new ArrayList<>();
        Set<String> way = new HashSet<>();
        run = new ArrayList<>(run);
        run.add("or");
        boolean said = false;
        for (String w : run) {
            if (JOIN.contains(w)) { if (!way.isEmpty()) ways.add(way); else if (said) return null; way = new HashSet<>(); said = false; continue; }
            if (w.equals("permanent")) said = true;
            if (!PLAIN.contains(w)) way.add(w.replace("#", ""));
        }
        return ways.isEmpty() ? null : new Need(ways, false);
    }
}
