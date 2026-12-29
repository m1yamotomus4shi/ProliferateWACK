// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deck Builder: what a card DOES in a few plain words ("Draws cards again and again"), read from its rules text. The first line of the
 * list that fits is taken, so the special ones stand first. No card is described by something its text does not say.
 */
final class BuilderWords {
    private BuilderWords() {}

    private record Say(Pattern p, String words) {}
    private static final List<Say> LANDS = new ArrayList<>(), RAMP = new ArrayList<>(), DRAW = new ArrayList<>(), REMOVAL = new ArrayList<>(), WIPES = new ArrayList<>(), PROTECT = new ArrayList<>(), ANY = new ArrayList<>();

    private static void a(List<Say> l, String re, String words) { l.add(new Say(Pattern.compile(re, Pattern.CASE_INSENSITIVE), words)); }

    static {
        a(RAMP, "play (?:an|two|three) additional lands?|any number of lands", "Lets you play extra lands");
        a(RAMP, "^[^\\n]*creature[\\s\\S]*\\{T\\}[^\\n]*: add", "A creature that taps for mana");
        a(RAMP, "^[^\\n]*artifact[\\s\\S]*\\{T\\}[^\\n]*: add", "Taps for mana every turn");
        a(RAMP, "enchant (?:land|forest)[\\s\\S]*\\badds?\\b", "Makes one land give more mana");
        a(RAMP, "search your library for (?:up to )?(?:two|three)[^.]*lands?", "Finds several lands");
        a(RAMP, "search your library for [^.]*(?:lands?|forest|plains|island|swamp|mountain)[^.]*(?:onto the battlefield|put (?:it|that card|them) onto)", "Puts an extra land onto the battlefield");
        a(RAMP, "search your library for [^.]*lands?", "Finds a land");
        a(RAMP, "put [^.]*lands? cards?[^.]*onto the battlefield", "Puts an extra land onto the battlefield");
        a(RAMP, "costs? \\{?\\w\\}? less", "Makes your spells cheaper");
        a(RAMP, "treasure", "Makes Treasure, which is mana for later");
        a(RAMP, "double[^.]*mana|adds? (?:an )?additional|one mana of any type that land", "Makes your lands give more mana");
        a(RAMP, "\\badds? ", "Makes extra mana");
        a(DRAW, "search your library for [^.]*into your graveyard", "Puts the card you want into your graveyard");
        a(DRAW, "each player[^.]*discards?[^.]*hand[^.]*draws?|discards? (?:their|your) hand[^.]*draws?", "Gives everyone a fresh hand");
        a(DRAW, "search your library for (?:a|an|up to|two|three)[^.]*cards?", "Finds the card you need");
        a(DRAW, "whenever [^.]*, (?:you may (?:pay [^.]*\\. if you do, )?)?draw|whenever [^.]*draw (?:a|that many|two) cards?", "Draws you cards again and again");
        a(DRAW, "at the beginning of [^.]*draw", "Draws you an extra card every turn");
        a(DRAW, "^[^\\n]*creature[\\s\\S]*when [^.]*enters[^.]*draw", "Draws when it enters, and leaves you a body");
        a(DRAW, "when [^.]*enters[^.]*draw", "Draws the moment it enters");
        a(DRAW, "\\{T\\}[^\\n]*: draw|\\}: draw|: draw", "Turns spare mana or cards into new ones");
        a(DRAW, "draw (?:three|four|five|six|seven|x|that many|cards equal)", "Refills your hand");
        a(DRAW, "^[^\\n]*(?:instant|sorcery)[\\s\\S]*draw (?:a|two) cards?|when ~ (?:leaves|dies|is put)[^\\n]*draw (?:a|two)", "Replaces itself with fresh cards");
        a(DRAW, "draw (?:a|two) cards?", "Can draw you cards");
        a(DRAW, "exile the top [^.]*[\\s\\S]*may (?:play|cast)", "Gives you extra cards to play from the top of your library");
        a(DRAW, "investigate", "Makes Clues to draw with");
        a(DRAW, "look at the top|reveal the top", "Digs for the best card on top of your library");
        a(DRAW, "scry|surveil", "Improves your next draws");
        a(WIPES, "exile each creature that crewed", "Makes creatures leave and enter again");
        a(WIPES, "overload", "Early it answers one thing, late it clears every opponent's board");
        a(WIPES, "damage to each (?:other )?(?:creature|nontoken creature)[^.\\n]*(?:opponents control|you don't control|they control)", "Sweeps away opponents' creatures and spares yours");
        a(WIPES, "destroy all creatures (?:with|that)", "Clears away many creatures at once");
        a(WIPES, "destroy all creatures|destroy each creature|all creatures get -|deals? [^.]*damage to each creature|exile all creatures|each creature gets -", "Clears all creatures when you fall behind");
        a(WIPES, "you don't control|opponents control|each opponent sacrifices", "Clears opponents' boards and leaves yours alone");
        a(WIPES, "destroy all|exile all|return all|destroy each|exile each", "Clears the table when you fall behind");
        a(WIPES, "damage to each", "Sweeps away many creatures at once");
        a(WIPES, ".", "Deals with many things at once");
        a(REMOVAL, "counter target [^.\\n]*(?:spell|ability)|counter (?:it|that spell)", "Stops a spell before it happens");
        a(REMOVAL, "(?:destroy|exile) (?:up to one )?(?:another )?target (?:permanent|nonland permanent)|target nonland permanent[^.]*(?:exile|library)|owner of target permanent", "Gets rid of almost anything");
        a(REMOVAL, "choose one[\\s\\S]*damage to target creature[\\s\\S]*destroy target artifact|choose one[\\s\\S]*destroy target artifact[\\s\\S]*damage to target creature", "Kills a creature or an artifact, whichever you need");
        a(REMOVAL, "^(?![\\s\\S]*enchantment)[\\s\\S]*(?:destroy|exile) (?:up to (?:one|two|three|x) |another )?target artifacts?\\b(?! (?:or|and)|,)", "Gets rid of an artifact");
        a(REMOVAL, "(?:destroy|exile) target artifact or creature", "Gets rid of an artifact or a creature");
        a(REMOVAL, "(?:destroy|exile) (?:up to (?:one|two|three|x) |another )?target (?:artifacts and/or|artifact or enchantment|artifact, enchantment|artifact|enchantment|noncreature)", "Answers artifacts or enchantments");
        a(REMOVAL, "(?:destroy|exile) (?:up to (?:one|two|three) (?:other )?|another )?target (?:\\w+ )*?creatures?", "Gets rid of a creature");
        a(REMOVAL, "gain control of target", "Takes an opponent's best card for yourself");
        a(REMOVAL, "return (?:up to \\w+ |another )?target [^.]*owner(?:'s|s'|s’) hands?", "Sends a problem back to its owner's hand");
        a(REMOVAL, "\\bfights?\\b|deals? damage equal to its power", "Uses your creature to kill another one");
        a(REMOVAL, "deals? [^.\\n]*damage[^.\\n]* to (?:any target|target|up to|each of)", "Deals damage where you need it");
        a(REMOVAL, "(?:opponent|player) sacrifices|sacrifices? (?:a|an) (?:creature|permanent|nontoken)", "Makes an opponent give up a creature");
        a(REMOVAL, "gets? [+-](?:\\d+|x)/-(?:\\d+|x)", "Shrinks a creature, often to death");
        a(REMOVAL, "enchanted (?:creature|permanent)", "Switches off a creature");
        a(REMOVAL, "attach target equipment", "Moves Equipment to where you need it");
        a(REMOVAL, ".", "Helps against what opponents do");
        a(PROTECT, "phases? out", "Takes your things out of harm's way");
        a(PROTECT, "equipped creature (?:has|gets|gains)[^.]*(?:hexproof|shroud|indestructible)", "Equipment that keeps a creature safe");
        a(PROTECT, "enchanted creature[^.]*(?:hexproof|shroud|indestructible|protection)", "Keeps one creature safe");
        a(PROTECT, "permanents you control (?:gain|have)[^.]*(?:hexproof|indestructible)", "Saves everything you have from removal and wipes");
        a(PROTECT, "creatures you control (?:gain|have|get)[^.]*(?:hexproof|indestructible|shroud|protection)", "Keeps your creatures alive");
        a(PROTECT, "opponents control lose[^.]*(?:hexproof|indestructible)", "Takes away what protects opponents' things");
        a(PROTECT, "(?:^|\\n)indestructible\\b(?![\\s\\S]*(?:gains?|have|has) [^.\\n]*(?:hexproof|indestructible|shroud|protection))", "Can hardly be destroyed itself");
        a(PROTECT, "you have hexproof", "Keeps opponents from aiming at you");
        a(PROTECT, "(?:^|\\n)[^\\n]*~ gains? (?:hexproof|indestructible)", "Can keep itself safe");
        a(PROTECT, "(?:hexproof|indestructible|shroud|protection from)", "Saves your best creature");
        a(PROTECT, "change the target|new targets", "Turns a spell aimed at you against somebody else");
        a(PROTECT, ".", "Protects what you have");
        a(ANY, "whenever (?:an opponent|a player|one or more opponents)[^,\\n]*\\bdraws?\\b[^,\\n]*,[^\\n]*(?:damage|loses)", "Hurts opponents for every card they draw");
        a(ANY, "(?:discards?|shuffles?) (?:their|your|his or her) hands?[^\\n]*draws?", "Swaps a hand for a fresh one");
        a(ANY, "whenever (?:equipped|enchanted) creature dies[^\\n]*draw", "Draws cards when the creature that carries it dies");
        a(ANY, "exile [^.\\n]*(?:instant|sorcery)[^.\\n]*from your graveyard[\\s\\S]*(?:copy|cast)", "Casts a spell from your graveyard once more");
        a(ANY, "copy of ~", "Makes copies of itself");
        a(ANY, "exile [^.\\n]*(?:creatures?|permanents?)[^.\\n]* you control[\\s\\S]*?\\breturns? (?:it|that card|those cards|them|the exiled)[^.\\n]*battlefield", "Makes a creature leave and enter again");
        a(ANY, "whenever ~ deals combat damage to a creature", "Punishes whatever it fights");
        a(ANY, "\\bexalted\\b|whenever [^.]*attacks alone", "Makes a creature that attacks alone stronger");
        a(ANY, "play an additional land|play (?:one|two) additional lands?", "Lets you play an extra land each turn");
        a(ANY, "you win the game", "Can win the game by itself");
        a(ANY, "takes? an extra turn", "Gives you an extra turn");
        a(ANY, "additional combat phase", "Lets you attack twice");
        a(ANY, "if [^.]*tokens? would be created", "Makes more tokens each time you make some");
        a(ANY, "if [^.]*counters? would be (?:put|placed)|(?:twice|double) [^.]*(?:\\+1/\\+1|kinds? of|those) counters", "Makes your counters grow faster");
        a(ANY, "(?:double|twice) [^.]*damage|damage[^.]*(?:double|triple|twice) that|deals (?:double|that much damage plus)", "Makes all your damage bigger");
        a(ANY, "creatures you control (?:get|gain|have) [^.]*(?:trample|double strike)|creatures you control get \\+(?:x|[2-9])", "Turns a board of creatures into a winning attack");
        a(ANY, "(?:whenever|when) [^.]*\\bdies\\b[^.]*(?:each opponent|target (?:player|opponent)|any target)[^.]*(?:loses|damage)", "Hurts opponents each time a creature dies");
        a(ANY, "whenever [^.]*(?:creature|permanent|artifact|land|token|enchantment)[^.]*enters?[^.]*(?:each opponent|damage to|any target|loses)", "Hurts opponents each time something of yours enters");
        a(ANY, "whenever you gain life[^.]*(?:opponent|player) loses", "Turns each life gain into damage");
        a(ANY, "whenever you gain life", "Pays you every time you gain life");
        a(ANY, "whenever [^.]*dies", "Pays you when creatures die");
        a(ANY, "whenever you cast [^.]*, [^.]*create", "Makes a creature for each spell you cast");
        a(ANY, "whenever you cast [^.]*(?:damage|loses)", "Hurts opponents for each spell you cast");
        a(ANY, "whenever you cast|magecraft", "Pays you for casting spells");
        a(ANY, "copy (?:target|that|it)[^.]*(?:spell|instant|sorcery)", "Copies your best spell");
        a(ANY, "constellation|whenever [^.]*enchantment[^.]*enters", "Pays you for each enchantment");
        a(ANY, "landfall|whenever a land", "Pays you for each land you play");
        a(ANY, "whenever [^.]*artifact[^.]*enters", "Pays you for each artifact");
        a(ANY, "other (?:\\w+ )?(?:creatures|\\w+s) you control (?:get|have)|creatures you control get|creatures? (?:you control )?of the chosen type get", "Makes your other creatures stronger");
        a(ANY, "gain control of all permanents you own", "Gives you back everything that is yours");
        a(ANY, "gain control of(?! all permanents you own)", "Takes something from an opponent");
        a(ANY, "graveyard (?:to|onto) the battlefield", "Brings something back from the graveyard into play");
        a(ANY, "return [^.]*from your graveyard to your hand", "Gets a card back from your graveyard");
        a(ANY, "exile [^.]*you control[^.]*return", "Lets a creature enter again, with all its effects");
        a(ANY, "sacrifice (?:a|another) (?:creature|permanent|artifact)[^.\\n]*:", "Lets you sacrifice creatures whenever you like");
        a(ANY, "proliferate", "Adds another counter to everything that has one");
        a(ANY, "create[^.]*(?:two|three|four|five|x|that many|a number of)[^.]*creature tokens?", "Makes several creatures at once");
        a(ANY, "(?:whenever|at the beginning)[^.]*create[^.]*creature tokens?", "Makes new creatures again and again");
        a(ANY, "create[^.]*copy", "Makes copies of your best cards");
        a(ANY, "when ~ enters[^.\\n]*create[^.]*creature tokens?", "Brings an extra creature with it");
        a(ANY, "(?<!opponent )(?<!player )(?<!controller )\\bcreates?\\b[^.]*creature tokens?", "Makes an extra creature");
        a(ANY, "\\+1/\\+1 counters? on (?:each|all)", "Makes all your creatures grow");
        a(ANY, "\\+1/\\+1 counters? on ~|~ enters with[^.]*\\+1/\\+1 counter", "Grows with +1/+1 counters");
        a(ANY, "\\+1/\\+1 counters?", "Adds +1/+1 counters");
        a(ANY, "each opponent loses", "Takes life from every opponent");
        a(ANY, "each opponent (?:discards|mills|sacrifices)", "Hits every opponent at once");
        a(ANY, "damage to each opponent|damage to any target|damage to target", "Deals extra damage");
        a(ANY, "each (?:player|opponent) draws|target player draws", "Lets others draw cards too");
        a(ANY, "(?:player|opponent)s? mills?", "Empties opponents' libraries");
        a(ANY, "that target ~ cost", "Costs opponents extra to aim at");
        a(ANY, "(?:doesn't|don't) untap", "Keeps something tapped");
        a(ANY, "costs? \\{\\d\\} more|can't (?:cast|attack|untap)", "Slows opponents down");
        a(ANY, "each player (?:draws|may)", "Gives everyone something, so they leave you alone");
        a(ANY, "whenever ~ deals combat damage to (?:a player|an opponent|one or more)", "Does something each time it hits a player");
        a(ANY, "whenever [^.]*combat damage to (?:a player|an opponent|one or more)", "Pays you when creatures get through");
        a(ANY, "whenever ~ (?:enters or )?attacks?\\b", "Does something each time it attacks");
        a(ANY, "whenever [^.]*attacks? you\\b", "Does something when you are attacked");
        a(ANY, "whenever [^.]*attacks?", "Pays you for attacking");
        a(ANY, "equipped creature (?:gets|has)", "Makes the creature that carries it stronger");
        a(ANY, "enchanted creature (?:gets|has)", "Makes the creature it is on stronger");
        a(ANY, "can't be blocked", "Gets past blockers");
        a(ANY, "(?:creature|token|flying|#)[^\\n]*creatures (?:with flying )?get \\+|(?<!this )(?<!equipped )(?<!enchanted )\\bcreatures? [^.\\n]*\\bgets? \\+\\d/\\+\\d", "Makes your creatures stronger");
        a(ANY, "twice that many", "Doubles what you make");
        a(ANY, "additional time", "Makes effects happen twice");
        a(ANY, "\\bgoad|attack [^.]*if able", "Sends opponents' creatures at somebody else");
        a(ANY, "(?:cast|play)[^.]*from (?:your|a|among)[^.]*graveyard|(?:gains?|have|has) flashback", "Lets you use your graveyard as a second hand");
        a(ANY, "(?:creatures?|return)[^.]*(?:onto|to) the battlefield", "Puts a creature onto the battlefield cheaply");
        a(ANY, "exile (?:target|any number|all)[^.]*graveyard(?<!your graveyard)|(?<!your )graveyards?[^.]*exile", "Keeps graveyards in check");
        a(ANY, "(?:^|\\n)[^\\n.]*~ gets \\+", "Can grow into a bigger attacker");
        a(ANY, "(?:player|opponent)[^.,\\n]* discards\\b|opponents[^.,\\n]* discard\\b", "Makes opponents discard");
        a(ANY, "copy of", "Becomes a copy of the best thing around");
        a(ANY, "double strike|gets? \\+", "Makes one attacker hit much harder");
        a(ANY, "(?:creatures|artifacts|lands|permanents)[^.]* enters? (?:the battlefield )?tapped", "Slows opponents down");
        a(ANY, "deals? (?!combat)[^.]*damage", "Deals damage");
        a(ANY, "destroy (?:target|all)|sacrifices?", "Clears something out of the way");
        a(ANY, "without paying", "Casts something for free");
        a(ANY, "\\bdraws? ", "Draws cards along the way");
        a(ANY, "you gain [^.]*life|lifelink", "Gains you life");
        a(ANY, "(?<!doesn't )(?<!don't )(?<!can't )\\buntap (?!~|during|step)", "Untaps your things for a second use");
        a(ANY, "when [^.]*enters", "Does something useful the moment it enters");
        a(ANY, "\\bmills?\\b|into your graveyard|\\bsurveil", "Fills your graveyard");
        a(ANY, "\\bflying\\b[\\s\\S]*#big|#big[\\s\\S]*#flyer", "A big flyer that ends games");
        a(ANY, "(?:play|cast)[^.]*from the top of your library", "Lets you play cards from the top of your library");
        a(ANY, "as though (?:it|they) had flash", "Lets you act on everybody's turn");
        a(ANY, "(?<!this )\\b(?:spells?|abilit(?:y|ies)|costs?)[^.]* cost[^.]* less|(?<!this spell )costs? \\{\\w+\\} less|costs? up to \\{", "Makes your spells cheaper");
        a(ANY, "copy (?:it|that ability|target[^.]*ability)|abilities? [^.]*copy", "Uses an ability twice");
        a(ANY, "\\battach", "Moves your gear onto a creature for free");
        a(ANY, "search your library for [^.]*\\bland\\b", "Finds the land you need");
        a(ANY, "(?:additional|for mana)[^.]*\\badds?\\b|\\badds? (?:\\{|one|two|three|x|an amount)", "Makes extra mana");
        a(ANY, "creatures you control have base power|power and toughness [^.]*equal", "Makes your creatures bigger");
        a(ANY, "(?:all|other) [^.\\n]*(?:creatures?|s) (?:you control )?have|(?:creatures?|s) you control (?:have|gain)", "Gives an ability to your whole team");
        a(ANY, "can't be countered", "Makes sure your spells get through");
        a(ANY, "\\bhaste\\b", "Attacks right away");
        a(ANY, "#big", "A big creature to attack with");
        a(ANY, "#flyer", "Attacks through the air");
    }

    /** "Draws you cards again and again" (no full stop). */
    static final String PLAIN = "Supports the plan";
    /** "Lupine Prototype can't attack or block unless ...": a limit of the card itself, nothing it does to others. */
    static final Pattern OWN_LIMIT = Pattern.compile("(?im)^(?!(?:other |non\\w+ )?(?:creatures?|each|all|enchanted|equipped|players?|your|opponents?|no|target)\\b)[^.\\n]{2,45} can't (?:attack|block)\\b(?!ed)[^.\\n]*\\.?");
    static String does(BuilderPool.Card c) { return does(c, BuilderReasons.text(c)); }
    /** Words that say too little to be a reason, but a card with them is no mere body when the deck is chosen. */
    private static final Pattern FAINT = Pattern.compile("(?i)\\buntap|gain control of|(?:player|opponent)s?[^.]*discards?|creates?[^.]*creature token|deals? [^.]*damage|exile (?:target|any number|all)[^.]*graveyard|graveyards?[^.]*exile|(?:twice|double) [^.]*counters");
    /** Its own text gives no reason to play it: a body, or nothing there are words for. Choosing cards asks this; how a reason is worded must not change it. */
    static boolean vague(BuilderPool.Card c) {
        String hay = OWN_LIMIT.matcher(c.hay.replaceAll("\\([^)]*\\)", "")).replaceAll(""), d = does(c, hay);
        return (d.equals(PLAIN) || d.startsWith("A solid")) && !FAINT.matcher(hay).find();
    }
    private static String does(BuilderPool.Card c, String hay) {
        List<Say> l = switch (c.pile()) { case "ramp" -> RAMP; case "draw" -> DRAW; case "removal" -> REMOVAL; case "wipes" -> WIPES; case "protection" -> PROTECT; default -> ANY; };
        String s = first(l, hay);
        if (s == null && l != ANY) s = first(ANY, hay);
        if (s != null) return s;
        return c.rules.getType().isCreature() ? "A solid " + c.power + "/" + c.toughness + " body for " + c.info.printed() + " mana" : PLAIN;
    }

    private static String first(List<Say> l, String hay) {
        for (Say s : l) { Matcher m = s.p().matcher(hay); if (m.find()) return s.words(); }
        return null;
    }

    static String colours(int mask) {
        List<String> l = new ArrayList<>();
        String[] n = { "white", "blue", "black", "red", "green" };
        for (int i = 0; i < 5; i++) if ((mask & 1 << i) != 0) l.add(n[i]);
        return l.isEmpty() ? "colorless" : BuilderPool.words(l);
    }

    /** What lifts a list over this bracket, in a few words ("" = nothing does). b = BracketAnalyzer.analyze(). */
    static String reason(com.google.gson.JsonObject b, int over) {
        java.util.function.Function<String, List<String>> names = k -> { List<String> l = new ArrayList<>(); for (com.google.gson.JsonElement e : b.getAsJsonArray(k)) l.add(e.getAsString()); return l; };
        List<String> mld = names.apply("massLandDenial"), gc = names.apply("gameChangers"), fast = names.apply("fastMana"), extra = names.apply("extraTurns");
        if (mld.size() > BracketAnalyzer.mldLimit(over)) return BuilderPool.words(mld) + (mld.size() == 1 ? " takes" : " take") + " everybody's lands away";
        if (b.getAsJsonArray("combos").size() > BracketAnalyzer.comboLimit(over)) { List<String> l = new ArrayList<>(); for (com.google.gson.JsonElement e : b.getAsJsonArray("combos").get(0).getAsJsonObject().getAsJsonArray("cards")) l.add(e.getAsString()); return BuilderPool.words(l) + " are a two-card combo"; }
        if (fast.size() > BracketAnalyzer.fastLimit(over)) return BuilderPool.words(fast) + (fast.size() == 1 ? " is" : " are") + " very fast mana on the Game Changer list";
        if (gc.size() > BracketAnalyzer.gcLimit(over)) return gc.size() == 1 ? gc.get(0) + " is a Game Changer" : gc.size() + " Game Changers";
        if (extra.size() > BracketAnalyzer.extraLimit(over)) return BuilderPool.words(extra) + " give extra turns";
        return "";
    }

    static String money(double d) { return d >= 100 ? "$" + Math.round(d) : String.format(java.util.Locale.ROOT, "$%.2f", d); }
}
