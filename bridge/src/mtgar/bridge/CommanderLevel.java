// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;

/**
 * Deck Builder, "How easy should it be?": how hard a commander is to play well, 1 (very easy) to 5 (for experts). Not how strong it is.
 * Hard is: many choices in a turn, combos to find, tricks with the timing, cards played from odd places, a lot to keep track of.
 * It looks at the card's own text and at what its known decks do. Weights and steps were set against 165 well-known commanders whose
 * level was written down first (BuilderReviewTests has the lists and says how often it agrees).
 */
final class CommanderLevel {
    private CommanderLevel() {}

    static final int LOWEST = 1, HIGHEST = 5;
    /** The steps between the levels, so that every level has plenty: about 20, 27, 27, 17 and 9 of a hundred commanders. */
    private static final double[] STEP = { 1.62, 2.06, 2.70, 3.46 };

    /** What the text says: how much harder it makes a turn, and that in words after "it ..." (null = too small to name). */
    private record Sign(Pattern text, double weight, int most, String words) {}
    private static Sign sign(String text, double weight, int most, String words) { return new Sign(Pattern.compile(text), weight, most, words); }
    private static final List<Sign> SIGNS = List.of(
            sign("search (?:your|their) library for (?!(?:a|up to \\w+) basic)", 1.2, 1, "finds any card you need, so you must know which one"),
            sign("\\bcopy (?:that|target|it|the)\\b(?! creature)[^.]*(?:spell|ability|copies|copy)", 1.1, 1, "copies spells"),
            sign("(?:cast|play)[^.\\n]*from (?:your|a|any|their) graveyard|in your graveyard\\. you may cast", 1.0, 1, "plays cards out of the graveyard"),
            sign("(?:return|put)[^.\\n]*(?:from (?:your|a) graveyard|graveyard to)", 0.2, 1, null),
            sign("(?:play|cast) (?:that|those|it|them|cards?|a card)[^.\\n]*(?:turn|exile)|from exile", 0.5, 1, "lets you play cards for a short time only"),
            sign("\\buntap (?!step|all attacking|all creatures|target attacking|it\\b)", 0.4, 1, "untaps things to use them again"),
            sign("end the turn|extra turn|additional (?:upkeep|end step|beginning)|skip", 0.6, 1, "changes how turns go"),
            sign("noncreature spell|(?:cast|play)[^.\\n]*(?:artifact|enchantment|historic)[^.\\n]* spell", 0.6, 1, "wants many spells in a turn"),
            sign("(?:first|second|third) (?:\\w+ )?spell", 0.6, 1, "makes you count your spells"),
            sign("(?:^|[,:] |may |, )sacrifice (?!it\\b)(?:a|an|another|two|five|x|\\w+) ", 0.65, 1, "asks what you want to sacrifice"),
            sign("remove (?:a|x|\\w+) [^.\\n]*counter", 1.2, 1, "moves counters around"),
            sign("(?:opponents?|players?) (?:can't (?:cast|activate|draw|search|untap)|cast cost)|cost \\{\\d\\} more", 0.95, 1, "changes the rules for the others"),
            sign("exile [^.\\n]*then return|exile [^.]*\\. ?(?:if you do, )?return (?:it|that card|those)", 1.0, 1, "sends cards away and brings them back"),
            sign("(?:opponent|player) gains control|opponents? controls? .*you own|you own that your opponents", 1.4, 1, "gives your own cards to others"),
            sign("you may pay|unless you|x is", 0.15, 2, null),
            sign("triggers an additional time|tokens would be created|twice that many", 0.6, 1, "makes things happen twice"),
            sign("discard", 0.5, 1, "asks what you want to discard"),
            sign("choose (?:one|two|target|any)|\\u2022", 0.2, 1, null),
            sign("has all activated abilities|loses all abilities|becomes a copy|enter as a copy|flip a coin|legend rule", 1.15, 1, "bends the rules in odd ways"),
            sign("\\bflash\\b|any time you could", 0.5, 1, "acts on other players' turns"),
            sign("tap an untapped|tap \\w+ untapped", 0.65, 1, "uses your other cards as tools"));

    /** What its decks do (0-1 per kind of deck; under 0.3 says nothing). */
    private record Kind(double weight, String words) {}
    private static final Map<String, Kind> KINDS = Map.ofEntries(
            Map.entry("combo", new Kind(3, "often wins with combos")), Map.entry("control", new Kind(0.9, "waits for the right moment")), Map.entry("stax", new Kind(1.2, "slows everybody down")),
            Map.entry("blink", new Kind(0.8, "sends cards away and brings them back")), Map.entry("spellslinger", new Kind(0.5, "wants many spells in a turn")), Map.entry("reanimator", new Kind(0.4, "brings creatures back from the graveyard")),
            Map.entry("artifacts", new Kind(0.7, "has many small objects at work")), Map.entry("aristocrats", new Kind(0.4, "asks what you want to sacrifice")), Map.entry("graveyard", new Kind(0.35, "uses the graveyard as a second hand")),
            Map.entry("tricks", new Kind(0.5, "lives from well-timed tricks")), Map.entry("copy", new Kind(0.5, "copies things")), Map.entry("flash", new Kind(0.6, "acts on other players' turns")),
            Map.entry("cycling", new Kind(0.5, null)), Map.entry("discard", new Kind(0.35, "asks what you want to discard")), Map.entry("wheels", new Kind(0.2, null)),
            Map.entry("big", new Kind(-0.5, null)), Map.entry("attack", new Kind(-0.6, null)), Map.entry("alone", new Kind(-0.4, null)), Map.entry("flyers", new Kind(-0.45, null)),
            Map.entry("voltron", new Kind(-0.25, null)), Map.entry("tokens", new Kind(-0.3, null)), Map.entry("lifegain", new Kind(-0.25, null)));

    /** level 1-5; why = what makes it hard ("copies spells and often wins with combos"), empty for the easy ones. */
    record Level(int level, double score, String why) {}

    /** fit = how well a kind of deck suits it, 0-1. */
    static Level of(BuilderPool.Card c, ToDoubleFunction<String> fit) {
        String t = Optimizer.oracle(c.rules).replaceAll("\\([^)]*\\)", "").toLowerCase(Locale.ROOT);
        double v = 1.5 + 0.25 * Math.min(1.4, t.length() / 260.0) + 0.12 * Math.max(0, Integer.bitCount(c.mask) - 2);
        record Reason(double weight, String words) {}
        List<Reason> why = new ArrayList<>();
        if (c.rules.getType().isPlaneswalker()) { v += 0.6; why.add(new Reason(0.6, "has a choice of powers every turn")); }
        for (Sign s : SIGNS) {
            java.util.regex.Matcher m = s.text().matcher(t);
            int n = 0;
            while (n < s.most() && m.find()) n++;
            v += n * s.weight();
            if (n > 0 && s.words() != null) why.add(new Reason(s.weight(), s.words()));
        }
        for (Map.Entry<String, Kind> k : KINDS.entrySet()) {
            double x = Math.max(0, fit.applyAsDouble(k.getKey()) - 0.3) / 0.7 * k.getValue().weight();
            v += x;
            if (x > 0.2 && k.getValue().words() != null) why.add(new Reason(x, k.getValue().words()));
        }
        int level = LOWEST;
        for (double s : STEP) if (v >= s) level++;
        why.sort(Comparator.comparingDouble((Reason r) -> -r.weight()).thenComparing(Reason::words));
        List<String> two = why.stream().map(Reason::words).distinct().limit(2).toList();
        return new Level(level, v, level < 3 ? "" : String.join(" and ", two));
    }
}
