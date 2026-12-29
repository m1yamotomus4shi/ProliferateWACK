// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deck Builder: what a card does FOR THIS DECK, in one line. A card is chosen because of the plan, so its reason is looked for there first:
 *   1. the plan's own rules (PLANS: one list per style and per thing a commander can ask for, the most exact line first),
 *   2. the commander's text ("Whenever another Scarecrow enters, destroy target permanent": such a card destroys something),
 *   3. BuilderWords' general list, with what the card is for this plan behind it ("Makes extra mana; an artifact").
 * No line names a card, and every line only says what the pattern beside it has found in the card's text. Reminder text is not read,
 * and "~" stands for the card itself, so "deals damage" of one creature is never taken for something it does to others.
 */
final class BuilderReasons {
    private BuilderReasons() {}

    /** kind ' ' = a whole reason, ';' = only a word to put behind another reason, '=' = a whole reason when there is nothing better. */
    private record Say(Pattern p, char kind, String words) {
        /** Only a pattern that starts with ^ reads the type line: "Artifact Creature" there is no text about artifact creatures. */
        boolean fits(String text) { int nl = text.indexOf('\n'); return p.matcher(p.pattern().startsWith("^") || nl < 0 ? text : text.substring(nl)).find(); }
    }
    private static final Map<String, List<Say>> PLANS = new HashMap<>();
    /** What a commander's text asks for (BuilderPool.FEATURES) -> the plans that say it. */
    private static final Map<String, List<String>> ASKED = new HashMap<>();

    private static Pattern p(String re) { return Pattern.compile(re, Pattern.CASE_INSENSITIVE); }
    /** pairs of pattern, words; words that start with ';' or '=' are of that kind. */
    private static void plan(String id, String... l) {
        List<Say> to = PLANS.computeIfAbsent(id, k -> new ArrayList<>());
        for (int i = 0; i < l.length; i += 2) { char k = l[i + 1].charAt(0); to.add(new Say(p(l[i]), k == ';' || k == '=' ? k : ' ', k == ';' || k == '=' ? l[i + 1].substring(1) : l[i + 1])); }
    }
    private static final String DRAW = "[^\\n]*?(?<!opponent |player |controller )\\bdraws? (?:a|an|two|three|x|that many|cards)\\b", MAKE = "[^\\n]*?(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreates?\\b[^.\\n]*creature tokens?", GOLD = "[^\\n]*?\\btreasure tokens?",
            HURT = "[^\\n]*?(?:(?:opponents?|player)s? (?:each )?loses? |damage (?:equal[^.\\n]*)?to (?:each opponent|each player|any target|that player|target (?:player|opponent)|them))", GROW = "[^\\n]*?\\+1/\\+1 counters? on ~", LIFE = "[^\\n]*?\\byou (?:may )?gain\\b";
    /** One trigger with its different rewards. The words: draw, make a creature, Treasure, hurt opponents, grow, gain life, anything else (null = leave that one out). */
    private static void pays(String id, String when, String draw, String make, String gold, String hurt, String grow, String life, String other) {
        String[] re = { DRAW, MAKE, GOLD, HURT, GROW, LIFE, "" }, w = { draw, make, gold, hurt, grow, life, other };
        for (int i = 0; i < 7; i++) if (w[i] != null) plan(id, when + re[i], w[i]);
    }

    private static final String A_CREATURE = "(?:~ or another|a|an|another|one or more|two or more|each)(?: other)? (?:[\\w+/'-]+ ){0,3}?creatures?\\b",
            SPELL = "whenever you (?:cast|copy|cast or copy) (?:(?:a|an|your|one or more) )?(?:(?:first|second|third|noncreature|instant|sorcery|spell)\\b)[^,\\n]*,",
            MILLS = "(?<!opponent )(?<!opponents )(?<!defending player )(?<!that player )(?<!opponents each )\\bmills? (?:a|two|three|four|five|six|seven|ten|x|that many|cards|half)\\b|\\bsurveil|(?:put|puts) [^.\\n]*into your graveyard(?! from)", ETB = "^[^\\n]*\\bcreature\\b[\\s\\S]*\\bwhen(?:ever)? ~ enters\\b(?!, if)(?! tapped)[^,\\n]*,",
            OWN_TOSS = "(?<!opponent )(?<!player )(?<!they )(?<!controller )\\bdiscard (?:a|two|three|your|up to|any number|that|x)\\b", TYPE = "^[^\\n]*\\b", SMALL_X = "[\\s\\S]*\\{X\\}";

    static {
        // ---- spells
        pays("spells", SPELL, "Draws cards as you cast spells", "Makes creatures as you cast spells", "Makes Treasure as you cast spells", "Hurts opponents as you cast spells", "Grows with each spell you cast", "Gains you life as you cast spells", null);
        plan("spells", SPELL + "[^\\n]*\\bcopy (?:that|it|target)", "Copies the spells you cast", SPELL + "[^\\n]*~ gets \\+", "Hits harder with each spell you cast", SPELL + "[^\\n]*\\badd ", "Gives you mana as you cast spells", SPELL, "Pays you for casting spells",
                "(?:^|\\n|, )prowess\\b", "Hits harder with each noncreature spell you cast",
                "(?<!~ )(?<!creature |dragon )spells?[^.\\n]* costs? (?:up to )?\\{\\w\\} less", "Makes your spells cheaper",
                "copy target [^.\\n]*(?:instant|sorcery|spell)|copy (?:that|the) spell|copy it for each", "Copies a spell, so you get it twice",
                "(?:has|have|gains?) (?:flashback|jump-start|retrace)|cast [^.\\n]*(?:instant|sorcery|spell)[^.\\n]*from (?:your|a|any) graveyard|exile [^.\\n]*(?:instant|sorcery)[^.\\n]*from (?:your|a|target player's) graveyard[\\s\\S]*(?:cast|copy)", "Casts spells from the graveyard once more",
                "return [^.\\n]*(?:instant|sorcery)[^.\\n]*from your graveyard to your hand", "Gets a used spell back to your hand",
                "\\bstorm\\b(?! \\w+ed)", "Copies itself for each spell cast before it this turn",
                "~ costs [^.\\n]*less[^.\\n]*(?:instant|spell)", "Costs less when you play many spells",
                "for each (?:other )?(?:instant|spell|noncreature)|number of (?:instant|spells|noncreature)", "Gets stronger the more spells you play",
                "(?:instant|sorcery)[^.\\n]*(?:from among them|revealed this way)|reveal cards [^.\\n]*until you reveal an? (?:instant|noncreature)|search your library for an? (?:instant|sorcery)", "Finds you another spell",
                TYPE + "(?:instant|sorcery)\\b[\\s\\S]*(?:^|\\n)(?:flashback|jump-start|retrace|aftermath|rebound)\\b", "A spell you can cast a second time",
                "(?:instant|sorcery|noncreature) spells?", "Works best with many spells", TYPE + "(?:instant|sorcery)\\b", ";one more spell");
        plan("tricks", "whenever you cast [^,\\n]*targets? (?:only )?(?:~|a creature|one or more|it)", "Pays you when a spell targets your creature", "(?:^|\\n)heroic\\b", "Pays you when a spell targets it",
                TYPE + "(?:instant|sorcery)\\b[\\s\\S]*target creature[\\s\\S]*\\bdraw a card", "A cheap trick for your creature that draws a card",
                TYPE + "(?:instant|sorcery)\\b[\\s\\S]*target creature[^.]*(?:gains?|have) [^.]*(?:hexproof|indestructible|protection)", "Keeps a creature safe, and is a spell that targets it",
                TYPE + "(?:instant|sorcery)\\b[\\s\\S]*target creature[^.]*(?:can't be blocked|trample|flying|menace)", "Helps a creature through, and is a spell that targets it",
                TYPE + "(?:instant|sorcery)\\b[\\s\\S]*target creature[^.]*double strike", "Lets a creature hit twice, and is a spell that targets it",
                TYPE + "(?:instant|sorcery)\\b[\\s\\S]*target creatures?[^.]*(?:gets? \\+|\\+1/\\+1 counter)|" + TYPE + "(?:instant|sorcery)\\b[\\s\\S]*\\+1/\\+1 counters? on target creature", "Makes a creature bigger, and is a spell that targets it",
                TYPE + "(?:instant|sorcery)\\b[^\\n]*\\n[\\s\\S]*target creatures?[^.]*you control", ";a spell for your own creature");
        plan("targets", TYPE + "(?:instant|sorcery)\\b" + SMALL_X, "Grows with the mana you put in: X is yours to choose", BuilderPool.MANY_TARGETS, "One spell that can hit several targets");
        plan("xspells", "\\{X\\}[^\\n]*(?:spells?|mana cost)|whenever you cast [^,\\n]*\\{X\\}", "Pays you for spells with X", "\\{X\\}", "Takes as much mana as you have: X is yours to choose", "double [^.\\n]*mana|additional (?:mana|\\{)", "Makes more mana for your X spells");
        // ---- damage and life
        plan("burn", "(?:double|triple|twice) (?:that|the) (?:much )?damage|deals? (?:double|triple|twice)[^.\\n]*damage|damage plus|that much damage plus|plus \\d[^.\\n]* damage", "Makes your damage bigger",
                SPELL + HURT, "Deals damage as you cast spells", "(?:whenever|landfall)[^\\n]*(?:enters)[^\\n]*?damage to (?:each opponent|any target|target (?:player|opponent))", "Deals damage when something enters", "whenever [^\\n]*\\bdraws?\\b[^,\\n]*,[^\\n]*damage", "Deals damage when cards are drawn",
                "whenever [^\\n]*\\b(?:dies|sacrifice)\\b[^\\n]*damage to (?:each opponent|any target|target)", "Deals damage when something dies or is sacrificed",
                "at the beginning of [^\\n]*?damage to", "Deals damage turn after turn", "\\{T\\}[^:\\n]*:[^\\n]*?deals? [^.\\n]*damage to", "Can deal damage every turn", "whenever[^\\n]*?deals? [^.\\n]*damage to (?:each opponent|any target|target)", "Deals damage again and again",
                "deals? [^.\\n]*damage[^.\\n]* to each opponent", "Burns every opponent at once", "deals? [^.\\n]*damage[^.\\n]* to each (?:player|creature and each player|creature)", "Burns the whole table at once",
                "deals? [^.\\n]*damage[^.\\n]* to any target|damage divided", "Burns a player or a creature, as you like", "deals? [^.\\n]*damage[^.\\n]* to target (?:player|opponent)", "Burns a player", "deals? [^.\\n]*damage[^.\\n]* to (?:up to \\w+ )?target", "Burns a creature out of the way",
                "(?:^|\\n)extort\\b", "Drains opponents a little as you cast spells", "damage can't be prevented", "Makes sure your damage gets through");
        pays("life", "whenever you gain (?:or lose )?life[^,\\n]*,", "Draws cards when you gain life", "Makes creatures when you gain life", null, "Turns each life gain into damage", "Grows every time you gain life", null, "Pays you every time you gain life");
        plan("life", "(?:^|\\n)extort\\b", "Takes a little life as you cast spells", "if you would gain life", "Makes you gain more life each time", "you(?:'ve)? gained [^.\\n]*life[^.\\n]*(?:this turn|last turn)|life you gained", "Pays you on turns when you gain life", "(?:your life total|you have (?:\\d+|at least \\d+) (?:or more )?life|life more than)", "Better the more life you have",
                "whenever [^,\\n]*creatures?[^,\\n]*enters?[^,\\n]*,[^\\n]*you (?:may )?gain", "Gains you life for creatures that enter", "whenever [^,\\n]*(?:dies|sacrifice)[^,\\n]*,[^\\n]*you gain", "Gains you life when something dies", "whenever you cast[^\\n]*you gain", "Gains you life as you cast spells", "landfall[^\\n]*you gain|whenever a land[^\\n]*you gain", "Gains you life for each land you play",
                "whenever[^,\\n]*attacks?[^,\\n]*,[^\\n]*you gain", "Gains you life when you attack", "whenever[^,\\n]*,[^\\n]*you (?:may )?gain [^.\\n]*life", "Gains you life again and again", "at the beginning[^.\\n]*you (?:may )?gain [^.\\n]*life", "Gains you life turn after turn",
                "(?:opponent|player)s? loses? [^\\n]*you gain|damage to [^\\n]*you gain", "Hurts an opponent and gains you life", "creatures you control (?:have|gain)[^.\\n]*lifelink", "Gains you life with every hit of your team", "(?:equipped|enchanted|target) creature[^.\\n]*lifelink", "Gains you life when that creature hits", "(?:^|\\n|, )lifelink\\b", "Gains you life every time it deals damage",
                "\\{T\\}[^\\n]*you (?:may )?gain [^.\\n]*life", "Can gain you life every turn", "you (?:may )?gain [^.\\n]*life|you gain life", "Gains you life");
        plan("paylife", "pay (?:\\d+|x) life[^\\n]*draw|draw[^\\n]*you lose [^.\\n]*life|you lose [^.\\n]*life[^\\n]*draw", "Trades a little life for cards", "pay (?:\\d+|x) life", "Lets you pay with life instead of mana");
        plan("drain", "whenever an opponent loses life", "Pays you when opponents lose life", "would lose life|loses? twice that much life", "Makes opponents lose more life each time", "(?:whenever|at the beginning)[^\\n]*,[^\\n]*(?:each|target|that|an) (?:opponent|player)[^.\\n]* loses?\\b", "Drains opponents' life again and again", "each opponent loses", "Takes life from every opponent", "(?:target (?:player|opponent)|that player) loses", "Takes life from an opponent", "damage to each opponent", "Hurts every opponent at once");
        // ---- creatures by the dozen
        plan("tokens", "tokens? would be created|(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreates? [^.\\n]*tokens? [^.\\n]*instead", "Makes more tokens each time you make some", "\\bamass\\b", "Makes an Army creature or lets it grow", "\\bpopulate\\b", "Makes another copy of your best creature token");
        enters("tokens");
        plan("tokens", "creature tokens? you control[^.\\n]*(?:get|have|gain)|(?:creatures?|tokens?) you control that are tokens|tokens you control (?:get|have|gain)", "Makes your tokens better",
                "creatures you control [^.\\n]*(?:get|gets) \\+[^.\\n]*(?:trample|flying|menace|double strike|indestructible|haste)", "Turns a board of creatures into a winning attack", "(?<!~ and )(?:other |white |red |green |black |blue |token |attacking )?creatures (?:tokens )?you control get \\+", "Makes a whole board of creatures bigger",
                "for each (?:other )?creature you control|number of creatures you control|creatures you control[^.\\n]*equal to the number", "Better with every creature you have",
                "(?:^|\\n)convoke\\b", "Your creatures help to pay for it", "\\+1/\\+1 counters? on each (?:other )?creature you control", "Makes your whole board of creatures grow",
                "whenever[^.\\n]*,[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreates? [^\\n]*creature tokens?|landfall[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreates?[^\\n]*creature token", "Makes new creatures again and again", "at the beginning[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreates? [^\\n]*creature tokens?", "Makes new creatures turn after turn", "when ~ dies[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreates? [^\\n]*creature tokens?", "Leaves a creature behind when it dies",
                "\\{T\\}[^:\\n]*:[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature tokens?", "Can make a creature every turn", ":[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature tokens?", "Can make more creatures later on", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate (?:two|three|four|five|six|seven|eight|ten|x|twelve|that many|a number of)\\b[^\\n]*creature tokens?", "Makes several creatures at once", "when ~ enters[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature token", "Brings another creature along", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature tokens?", "Makes a creature token",
                "creatures you control (?:have|gain)", "Helps a whole board of creatures", "sacrifice (?:a|another|two|three) creatures?[^:\\n]*:", "Turns creatures you can spare into something better", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*(?:treasure|food|clue|map|blood)[^\\n]* tokens?", "Makes extra tokens");
        // ---- creatures that die
        String dies = "whenever (?:~ or )?" + A_CREATURE + "[^.,\\n]*(?:\\bdies?\\b|put into (?:a|your) graveyard from the battlefield)[^,\\n]*,";
        plan("dies", "gains? \"when this creature dies, return", "Brings a creature back when it dies", dies + "[^\\n]*(?:opponent|player)s? sacrifices?", "Makes opponents lose a creature when one of yours dies", dies + "[^\\n]*(?:return|put) (?:it|that card|~)[^\\n]*(?:to|onto) the battlefield", "Brings creatures back after they die", dies + "[^\\n]*(?:proliferate|\\+1/\\+1 counters? on (?!~))", "Makes your creatures grow when others die", dies + "[^\\n]*\\badd ", "Gives you mana when a creature dies");
        pays("dies", dies, "Draws cards when creatures die", "Makes a new creature when one dies", "Makes Treasure when creatures die", "Hurts opponents each time a creature dies", "Grows when creatures die", "Gains you life when creatures die", "Pays you when creatures die");
        pays("dies", "whenever (?:you|you create or|a player) sacrifices?[^,\\n]*,", "Draws cards when you sacrifice something", "Makes a creature when you sacrifice something", "Makes Treasure when you sacrifice something", "Hurts opponents each time you sacrifice", "Grows each time you sacrifice something", "Gains you life when you sacrifice something", "Pays you each time you sacrifice something");
        String give = "sacrifice (?:a|an|another|one or more|x|two|three|any number of)(?: other)? (?:nontoken )?(?:[A-Z]\\w+ or )?(?:artifact or |enchantment or |land or )?(?:creatures?\\b|permanents?\\b|tokens?\\b|(?-i:(?!Food|Treasure|Clue|Blood|Map|Gold|Junk|Forest|Swamp|Island|Mountain|Plains|Equipment|Aura|Vehicle)[A-Z][a-z]+)\\b)";
        plan("dies", "dying causes [^.\\n]*additional time|dies [^.\\n]*triggers? an additional time", "Makes everything happen twice when a creature dies",
                give + "[^:.\\n]*:[^\\n]*\\badd ", "Lets you sacrifice creatures for mana", give + "[^:.\\n]*:[^\\n]*\\bdraw", "Lets you sacrifice creatures for cards", give + "[^:.\\n]*:[^\\n]*(?:damage|loses)", "Lets you sacrifice creatures to deal damage", give + "[^:.\\n]*:[^\\n]*\\bsearch", "Lets you sacrifice a creature to find another card", give + "[^:.\\n]*:[^\\n]*scry", "Lets you sacrifice creatures and see better cards", give + "[^:.\\n]*:[^\\n]*(?:\\+\\d/|\\+1/\\+1 counter)", "Lets you sacrifice creatures to grow", give + "[^:.\\n]*:", "Lets you sacrifice creatures for value",
                "(?:as an additional cost|~ costs)[^\\n]*" + give + "[\\s\\S]*\\bdraw", "Sacrifices a creature to draw cards", "as an additional cost[^\\n]*" + give + "[\\s\\S]*(?:onto the battlefield)", "Sacrifices a creature to put a better card into play", "as an additional cost[^\\n]*" + give + "[\\s\\S]*search", "Sacrifices a creature to find the card you need", "as an additional cost[^\\n]*" + give, "Sacrifices a creature for a strong effect",
                "(?:you may|when ~ enters,?|, |\\. )" + give + "|\\bexploit\\b|\\bdevour\\b|\\bcasualty\\b", "Can sacrifice a creature for something better", "each (?:player|other player|opponent) sacrifices", "Makes others sacrifice a creature too",
                "(?:^|\\n|, )(?:undying|persist)\\b", "Good to sacrifice: comes back once by itself", "(?:return ~(?: card)? from your graveyard|cast ~ from your graveyard|when ~ dies[^\\n]*return (?:it|~))", "Good to sacrifice: it can come back",
                "when(?:ever)? ~ (?:enters or )?(?:dies|is put into a graveyard)[^\\n]*create", "Good to sacrifice: leaves something behind when it dies", "when(?:ever)? ~ (?:enters or )?(?:dies|is put into a graveyard)[^\\n]*draw", "Good to sacrifice: draws a card when it dies", "when(?:ever)? ~ (?:enters or )?(?:dies|is put into a graveyard)", "Good to sacrifice: does something when it dies",
                "(?:enchanted|equipped) creature dies", "Pays you when the creature it is on dies", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate (?:two|three|four|five|x|that many)[^\\n]*creature tokens?", "Makes several creatures to sacrifice", "(?:whenever|at the beginning)[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature tokens?", "Keeps making creatures to sacrifice", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature tokens?", "Makes an extra creature to sacrifice", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*(?:treasure|food|clue|blood|map)[^\\n]*tokens?", "Makes small things to sacrifice",
                "sacrifice ~", "Can sacrifice itself when you need it");
        // ---- counters
        plan("counters", "(?:twice|double)[^.\\n]*(?:\\+1/\\+1|kinds? of|those|loyalty) (?:\\+1/\\+1 )?counters|counters? would be (?:put|placed) on (?:a|an|another|~)[^.\\n]*(?:creature|permanent)|if you would put one or more[^.\\n]*counters|double the number of (?:\\+1/\\+1|each kind|counters|those)", "Makes your counters grow faster",
                "whenever ~ deals [^,\\n]*,[^\\n]*\\bproliferate", "Adds to all your counters each time it hits", "(?:whenever|landfall|at the beginning)[^\\n]*\\bproliferate", "Adds to all your counters again and again", "\\bproliferates?\\b", "Adds one more to all the counters you like", "whenever (?:one or more|a|you put one or more|you put a)[^,\\n]*counters?[^,\\n]*(?:put|placed|are put)|whenever you put[^,\\n]*counters?", "Pays you when you add counters",
                "creatures? you control with (?:a |one or more |\\w+ or more )?(?:\\+1/\\+1 )?counters? on", "Rewards creatures that have counters", "\\+1/\\+1 counters? (?:on|among) (?:each|all)|\\+1/\\+1 counters? on each of (?:up to|any)", "Adds +1/+1 counters to several creatures at once",
                "(?:whenever ~|at the beginning)[^\\n]*\\+1/\\+1 counters? on it\\b|(?:whenever|at the beginning|landfall)[^\\n]*\\+1/\\+1 counters? on ~", "Keeps growing with +1/+1 counters", "(?:whenever|at the beginning|landfall)[^\\n]*\\+1/\\+1 counters?", "Adds +1/+1 counters again and again", "\\bmove [^.\\n]*counters?", "Moves counters to where you need them", "remove [^:\\n]*counters?[^:\\n]*:", "Turns counters into something useful",
                "\\+1/\\+1 counters? on (?:another |up to \\w+ )?(?:other )?target", "Adds +1/+1 counters where you want them", "creatures?[^.\\n]* enters? with [^.\\n]*\\+1/\\+1 counters?", "Gives your creatures +1/+1 counters as they enter", "~ enters with [^.\\n]*\\+1/\\+1 counters?", "Comes with +1/+1 counters on it", "for each [^.\\n]*counter|number of [^.\\n]*counters?", "Better with every counter you have",
                "\\+1/\\+1 counters?", "Adds +1/+1 counters", "(?:^|\\n|, )(?:evolve|training|mentor|modular|graft|riot|renown|outlast|bloodthirst|unleash|sunburst)\\b", "Gets +1/+1 counters as you play", "\\b(?:bolster|support|adapt|monstrosity|fabricate|backup|reinforce|scavenge) (?:\\d|x)", "Adds +1/+1 counters",
                "-1/-1 counters? on each", "Shrinks many creatures with -1/-1 counters", "-1/-1 counters?", "Works with -1/-1 counters", "(?:charge|loyalty|oil|experience|time|lore|quest|verse|age) counters?", "Collects counters of its own");
        // ---- graveyard
        plan("graveyard", "(?:leaves|leave) your graveyard, ~ deals|creature card leaves your graveyard", "Pays you when cards move to or from your graveyard", "\\bexplores?\\b", "Can put cards into your graveyard as you play", "(?:^|\\n)dredge\\b", "Fills your graveyard and comes back to your hand", "whenever you (?:cast|play)[^,\\n]*from (?:your|a) graveyard", "Pays you for playing cards from your graveyard", "spells? you cast from your graveyard", "Helps you play cards from your graveyard", "(?<!you've )(?<!if you )(?:cast|play) (?!~)[^.\\n]*from your graveyard|(?:have|has|gains?) (?:flashback|escape|unearth|encore)", "Lets you play cards from your graveyard",
                "~ (?:is|are) in your graveyard", "Helps you while it lies in your graveyard", "(?:" + MILLS + ")[\\s\\S]*return [^.\\n]*(?:from your graveyard|milled this way|from among)[^.\\n]*to (?:your hand|the battlefield)", "Fills your graveyard and takes a card back",
                "whenever [^,\\n]*graveyard[^,\\n]*,[^\\n]*(?:damage|loses)", "Hurts opponents when cards go to the graveyard", "whenever [^,\\n]*(?:card|cards)[^,\\n]*(?:leaves?|into|from)[^,\\n]*graveyard[^,\\n]*,", "Pays you when cards move to or from your graveyard",
                "(?:return|put) (?:all|each|any number|up to (?:two|three|x)|x|two|three)[^.\\n]*graveyards?[^.\\n]*(?:to|onto) the battlefield", "Brings several cards back from the graveyard into play", "(?:return|put) (?!~)[^.\\n]*lands? cards?[^.\\n]*graveyard[^.\\n]*(?:to|onto) the battlefield", "Brings lands back from your graveyard into play", "(?:return|put) (?!~)[^.\\n]*(?:from|in) (?:your|a|any|target player's) graveyards?[^.\\n]*(?:to|onto) the battlefield|enchant creature card in a graveyard", "Brings a card back from the graveyard into play",
                "(?:whenever|at the beginning)[^\\n]*(?:return|put) (?!~)[^.\\n]*from your graveyard (?:to|into) your hand", "Gets cards back from your graveyard again and again", "(?:return|put) (?!~)[^.\\n]*from your graveyard[^.\\n]*(?:to|into) your hand", "Gets a card back from your graveyard",
                "(?:return|cast|put) ~(?: card)? from your graveyard|~ from your graveyard|(?:^|\\n)(?:flashback|escape|unearth|embalm|eternalize|encore|disturb|aftermath|jump-start|retrace|recover|scavenge)\\b", "Works a second time from your graveyard",
                "(?:for each|number of|equal to|as long as|if)[^.\\n]*cards?[^.\\n]* in (?:your|all|each) graveyards?|(?:cards?|types?)[^.\\n]* in your graveyard|\\bdelirium\\b|\\bthreshold\\b|(?:^|\\n)delve\\b", "Better the fuller your graveyard is", "search your library for [^.]*(?:into your graveyard)", "Puts the card you want into your graveyard",
                "(?:whenever|at the beginning|\\{T\\}[^:\\n]*:)[^\\n]*(?:" + MILLS + ")", "Fills your graveyard again and again", "(?:each player|target player|controller) mills", "Can fill your graveyard", "(?:reveal|look at) the top[\\s\\S]*(?:into your graveyard|graveyard)", "Finds a card and fills your graveyard", MILLS, "Fills your graveyard",
                OWN_TOSS + "|\\bconnives?\\b", "Puts cards from your hand into your graveyard", "exile [^.\\n]*(?:from|in) [^.\\n]*graveyard", "Makes use of cards in graveyards", "(?:from|in|into) [^.\\n]*graveyard", "Works with your graveyard",
                "(?:, |^|\\n)sacrifice ~", "=Goes to your graveyard by itself, ready to come back", ETB, "=Worth getting back from the graveyard: acts when it enters");
        plan("reanimate", "(?:return|put) (?:all|each|any number|up to (?:two|three|x)|x|two|three)[^.\\n]*(?:creature|permanent)[^.\\n]*graveyards?[^.\\n]*(?:to|onto) the battlefield", "Brings several creatures back into play at once", "(?:whenever|at the beginning)[^\\n]*(?:return|put) (?!~)[^.\\n]*(?:creature|permanent|card)[^.\\n]*graveyards?[^.\\n]*(?:to|onto) the battlefield", "Keeps bringing creatures back into play", "(?:return|put) (?!~)[^.\\n]*(?:creature|permanent|nonland)[^.\\n]*graveyards?[^.\\n]*(?:to|onto) the battlefield|enchant creature card in a graveyard|creature cards?[^.\\n]*graveyard[^\\n]*\\. (?:return|put) (?:it|that card|them)[^.\\n]*(?:to|onto) the battlefield", "Brings a creature back from the graveyard into play",
                "search your library for [^.\\n]*creature[^.\\n]*into your graveyard|search your library for [^.\\n]*cards?[^.\\n]*into your graveyard", "Puts the card you want straight into the graveyard", "return [^.\\n]*creature cards?[^.\\n]*to your hand", "Gets a creature back from the graveyard to your hand", "(?:return ~(?: card)? from your graveyard|(?:^|\\n)(?:unearth|embalm|eternalize|encore)\\b)", "Comes back from the graveyard by itself",
                OWN_TOSS, "Gets big creatures from your hand into the graveyard", MILLS + "|\\bconnives?\\b", "Fills your graveyard with things to bring back", "^[^\\n]*creature[\\s\\S]*#mv[56]", "=Costs a lot, so bringing it back from the graveyard pays", ETB, "=Worth bringing back: does something when it enters", "(?<!whenever )(?:each|target) (?:player|opponent)[^.,\\n]* discards?", "Makes players discard, which fills graveyards");
        // ---- lands
        String land = "(?:landfall|whenever (?:a|another|one or more) (?:\\w+ )?lands?[^,\\n]*(?:enters?|put onto the battlefield))[^,\\n]*,";
        plan("lands", "\\bearthbend", "Turns a land into a creature that grows", land + "[^\\n]*\\badd ", "Gives you mana for each land you play", land + "[^\\n]*(?:mills?|into [^.\\n]*graveyard)", "Mills cards for each land you play", land + "[^\\n]*~ gets \\+", "Gets stronger for each land you play", land + "[^\\n]*(?:\\+1/\\+1 counter|gets? \\+)(?![^\\n]* on ~)", "Makes a creature bigger for each land you play", land + "[^\\n]*\\buntap", "Untaps something for each land you play");
        pays("lands", land, "Draws cards for each land you play", "Makes creatures for each land you play", "Makes Treasure for each land you play", "Hurts opponents for each land you play", "Grows with each land you play", "Gains you life for each land you play", "Pays you for each land you play");
        plan("lands", "play lands? (?:and [^.\\n]*)?from your graveyard|play a land from your graveyard", "Lets you play lands from your graveyard", "play lands? (?:and [^.\\n]*|or [^.\\n]*)?from the top of your library", "Lets you play lands from the top of your library", "additional lands? (?:on each of your turns|each turn|during each)|play (?:an|two|three) additional lands? (?:on|during) each", "Lets you play extra lands every turn", "additional lands?|any number of lands", "Lets you play extra lands this turn",
                "return [^.\\n]*lands?[^.\\n]*from your graveyard|put [^.\\n]*land cards?[^.\\n]*from your graveyard", "Gets lands back from your graveyard", "search your library for [^.]*(?:lands?|forest|plains|island|swamp|mountain)[^.]*onto the battlefield", "Puts another land into play", "put [^.\\n]*land cards?[^.]*onto the battlefield", "Puts an extra land from your hand or library into play", "search your library for [^.\\n]*(?:lands?|forest)", "Finds you the next land",
                "(?:number of|for each|equal to)[^.\\n]*lands? (?:you control|card)|domain\\b", "Better with every land you have", "sacrifice (?:a|an|another|two|x|any number of) (?:\\w+ )?lands?", "Turns lands you can spare into something better", "lands? (?:you control|enters)[^.\\n]*(?:becomes?|are|is) [^.\\n]*creatures?|target land[^.\\n]*becomes?", "Turns a land into a creature", "lands? you control", "Makes your lands do more", "(?:reveal|look at)[^\\n]*land cards?[^\\n]*(?:hand|battlefield)", "Finds you more lands", "return [^.\\n]*lands? you control to [^.\\n]*hand", "Takes a land back to play it again", "\\blands? cards?\\b", "Works with your lands");
        // ---- artifacts
        String art = "whenever [^,\\n]*\\bartifacts?\\b[^,\\n]*,";
        pays("artifacts", art, "Draws cards for your artifacts", "Makes creatures as you play artifacts", "Makes Treasure as you play artifacts", "Hurts opponents for each artifact", "Grows with each artifact", "Gains you life for your artifacts", "Pays you for each artifact");
        plan("artifacts", "(?<!~ )artifact[^.\\n]* spells?[^.\\n]* cost[^.\\n]*less|artifact spells", "Helps you cast your artifacts", "affinity for artifacts|\\bimprovise\\b|~ costs[^.\\n]*less[^.\\n]*artifact", "Costs less with every artifact you have", "for each (?:other )?artifact|(?<!any )number of (?:other )?artifacts|artifacts you control[^.\\n]*equal to", "Better with every artifact you have", "\\bmetalcraft\\b|control (?:three|two) or more (?:other )?artifacts", "Better when you have three artifacts",
                "sacrifice (?:an|another|x|two|three|one or more)(?: other)? (?:nontoken )?artifacts?[^:\\n]*:", "Turns artifacts you can spare into something better", "(?:cast|return|put|play|exile) (?!~)[^.\\n]*artifact[^.\\n]*graveyard|artifact cards?[^.\\n]*graveyard", "Gets artifacts back from your graveyard", "search your library for [^.\\n]*(?:artifact|equipment)", "Finds the artifact you need", "copy of ~", "Makes copies of itself", "copy (?:of )?[^.\\n]*artifact", "Copies your best artifact",
                "(?:artifacts?|artifact creatures?|noncreature artifacts?) you control[^.\\n]*(?:get|have|gain|become)", "Makes your artifacts better", "untap (?:target|another target|all|each|up to \\w+ target) (?:[\\w]+ (?:or )?)?artifact", "Uses your artifacts a second time", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*(?:thopter|servo|construct|golem|myr|robot)[^\\n]*tokens?", "Makes artifact creatures", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*(?:treasure|clue|food|map|blood|powerstone|artifact|gold|junk|lander)[^\\n]*tokens?|\\binvestigates?\\b", "Makes extra artifacts", "artifacts? (?:cards?|you control|creatures?)", "Works with your artifacts", TYPE + "artifact\\b[^\\n]*\\bcreature\\b", ";an artifact that can fight too", TYPE + "artifact\\b", ";an artifact");
        // ---- enchantments
        String ench = "(?:constellation|whenever (?:you cast )?(?:an|another|one or more|~ or another|your)[^,\\n]*\\benchantments?\\b)[^\\n]*?,";
        pays("enchantments", ench, "Draws cards for your enchantments", "Makes creatures as you play enchantments", null, "Hurts opponents for each enchantment", "Grows with each enchantment you play", "Gains you life for each enchantment", "Pays you for each enchantment");
        plan("enchantments", "(?:enchantment|aura)[^.\\n]* spells?[^.\\n]* cost[^.\\n]*less", "Makes your enchantments cheaper", "for each (?:other )?(?:aura and |artifact and/or )?enchantment|(?<!any )number of (?:other )?enchantments|affinity for enchantments", "Better with every enchantment you have", "(?:return|put|cast) (?!~)[^.\\n]*(?:enchantment|aura)[^.\\n]*graveyard|enchantment cards?[^.\\n]*graveyard", "Gets enchantments back from your graveyard", "search your library for [^.\\n]*(?:enchantment|aura)", "Finds the enchantment you need", "enchantments? you control[^.\\n]*(?:get|have|gain|are|with)|enchanted creatures? you control", "Makes your enchantments better", "enchantments? (?:cards?|spells?|you control)", "Works with your enchantments", TYPE + "enchantment\\b", ";an enchantment");
        // ---- entering the battlefield
        plan("enters", "exile [^.\\n]*(?:you control|target creature|target permanent|target nonland|all [^.\\n]*creatures)[^\\n]*?(?:return|put) (?:it|that card|those cards|them|the exiled|each)[^.\\n]*(?:to|onto) the battlefield", "Makes your creatures leave and enter again", "enter(?:s|ing)?[^.\\n]*additional time", "Makes effects happen twice when something enters", "return [^.\\n]*you control to (?:its owner's|your|their owner's|their owners')[^.\\n]*hand", "Takes a creature back so it can enter again");
        enters("enters");
        String etb = ETB;
        plan("enters", etb + DRAW, "Draws a card each time it enters", etb + "[^\\n]*search your library for [^.\\n]*(?:land|forest|plains|island|swamp|mountain)", "Finds a land each time it enters", etb + "[^\\n]*search your library", "Finds a card each time it enters", etb + "[^\\n]*(?:destroy|exile) (?:up to one |another |up to one other )?target(?![^.\\n]*you control)", "Gets rid of something each time it enters", etb + "[^\\n]*exile [^.\\n]*you control[\\s\\S]*?return", "Makes a creature leave and enter again", etb + "[^\\n]*return[^.\\n]*from your graveyard to the battlefield", "Brings a card back into play each time it enters", etb + "[^\\n]*from your graveyard", "Gets a card back each time it enters", etb + "[^\\n]*return[^.\\n]*(?:hand|library)", "Sends something away each time it enters",
                etb + "[^\\n]*creates?", "Makes a token each time it enters", etb + "[^\\n]*(?:damage|loses)", "Hurts somebody each time it enters", etb + "[^\\n]*you (?:may )?gain [^.\\n]*life", "Gains you life each time it enters", etb + "[^\\n]*\\+1/\\+1 counter", "Adds +1/+1 counters each time it enters", etb + "[^\\n]*\\buntap", "Untaps something each time it enters", etb + "[^\\n]*\\btap\\b", "Taps something each time it enters", etb + "[^\\n]*(?:scry|surveil|look at the top|reveal the top|mill)", "Helps you find better cards each time it enters", etb + "[^\\n]*discards?", "Makes players discard each time it enters", etb + "[^\\n]*sacrifices?", "Costs somebody a permanent each time it enters", etb + "[^\\n]*gain control of", "Takes something from an opponent each time it enters", etb + "[^\\n]*copy", "Copies something each time it enters", etb, "Does something useful each time it enters",
                "(?:whenever|at the beginning)[^\\n]*(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature tokens?", "Keeps making creatures that enter", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreate[^\\n]*creature tokens?", "Makes creatures that enter", "(?:return|put) (?!~)[^.\\n]*creature[^.\\n]*(?:to|onto) the battlefield", "Makes a creature enter without casting it");
        // ---- combos, control, politics
        plan("combo", "you win the game|loses the game", "Can win the game by itself", "search your library for (?:a|an|up to \\w+|two|three) (?!(?:basic |snow-covered )?(?:land|forest|plains|island|swamp|mountain))", "Finds the piece you need", "\\bstorm\\b", "Copies itself for each spell cast before it", "copy target (?:activated|triggered)", "Uses an ability twice", "\\buntap (?:target|all|each|another|up to|it|~|that|enchanted|equipped)", "Untaps things so you can use them again", "copy target|copy (?:that|it)\\b", "Copies something, to use it again");
        plan("control", "counter target", "Stops a spell before it happens", "gain control of (?:target|all|each)", "Takes the best thing an opponent has", "whenever an opponent casts", "Pays you when opponents cast spells", "(?:destroy|exile) (?:all|each)", "Clears the table when you fall behind", "(?:destroy|exile) (?:up to \\w+ )?(?:another |other )?target (?!card|player)", "Gets rid of something dangerous", "return (?:up to \\w+ )?(?:another )?target [^.\\n]*owner(?:'s|s') hand", "Sends a threat back to its owner's hand", "\\btap (?:up to \\w+ )?target", "Taps a threat before it can hurt you", TYPE + "planeswalker", ";a planeswalker to protect", "^[^\\n]*creature[\\s\\S]*#mv[56]", ";big enough to win late");
        plan("hug", "each player[^.\\n]*(?:draws|may draw)|each player's draw step", "Gives everybody cards, you too", "each opponent[^.\\n]*draws?|each other player[^.\\n]*draws?", "Gives your opponents cards", "target (?:player|opponent) draws|any player may|that player draws", "Gives cards to a player you choose", "each player[^.\\n]*(?:lands?|\\badd)", "Gives everybody more lands or mana", "each (?:player|opponent)[^.\\n]*(?:gains?|creates?|untaps?|may|puts?|returns?)", "Gives something to everybody", "\\bvotes?\\b", "Lets everybody vote", "each player|each opponent", "Touches everybody at the table");
        plan("gravehate", "would (?:be put into|go to) (?:a|an opponent's|their) graveyard[^.\\n]*exile", "Keeps cards from ever reaching a graveyard", "can't (?:cast|play) [^.\\n]*from graveyards?|graveyards?[^.\\n]*can't", "Stops everybody from using graveyards", "(?:whenever|at the beginning|\\{T\\}[^\\n:]*:|\\{\\d\\}[^\\n:]*:)[^\\n]*exile [^.\\n]*graveyard", "Exiles cards from graveyards again and again", "exile (?:all|each|target (?:player|opponent)'s|(?:all )?opponents')[^.\\n]*graveyards?", "Empties a graveyard at once", "exile [^.\\n]*graveyards?", "Exiles cards from a graveyard");
        plan("regrow", "(?:whenever|at the beginning)[^\\n]*(?:return|put) (?!~)[^.\\n]*graveyard to your hand", "Brings a card back to your hand again and again", "(?:return|put) (?:all|each|any number|up to (?:two|three|x)|x|two|three)[^.\\n]*graveyard to your hand", "Brings several cards back to your hand", "(?:return|put) (?!~)[^.\\n]*from your graveyard to your hand", "Brings a card back to your hand", "(?:return|put) (?!~)[^.\\n]*graveyard[^.\\n]*on top of your library", "Puts a used card back on top of your library", "return ~ from your graveyard|you may cast ~ from your graveyard", "Comes back by itself");
        plan("pillow", "can't attack you\\b(?![^.\\n]*unless)", "Keeps creatures from attacking you", "can't attack you\\b|attacks? you [^.\\n]*unless|can't attack[^.\\n]*unless[^.\\n]*pays?", "Makes it costly to attack you", "\\bgoad", "Makes opponents' creatures attack somebody else", "whenever [^,\\n]*(?:attacks?|deals? [^,\\n]*damage to) you", "Punishes anybody who attacks you", "attacks? [^.\\n]*(?:if able|other than you)", "Forces creatures to attack", "prevent all [^.\\n]*damage", "Stops damage");
        plan("stax", "costs? \\{\\w+\\} more|cost an additional", "Makes spells or abilities cost more", "opponents[^.\\n]* can't cast", "Limits what opponents can cast", "players?[^.\\n]* can't cast|can't be cast", "Limits what everybody can cast", "enters? (?:the battlefield )?tapped", "Makes things enter tapped and late", "don't untap|doesn't untap|can't untap", "Keeps things tapped", "can't (?:attack|block)", "Slows down attackers", "can't be activated|can't activate|can't search", "Switches off what opponents rely on", "each (?:other )?(?:player|opponent) sacrifices", "Makes everybody give something up", "\\bskips?\\b", "Makes players skip a part of their turn", "(?:players?|opponents?)[^.\\n]* can't", "Slows opponents down");
        // ---- attacking
        plan("connect", "whenever ~ deals combat damage to (?:a player|an opponent|one or more)[^\\n]*?draw", "Draws cards when it hits a player", "(?:creatures?|ninjas?|rogues?|creatures) you control deals? combat damage to (?:a player|an opponent|one or more)[^\\n]*?draw|whenever (?:enchanted|equipped) creature deals combat damage[^\\n]*?draw", "Draws cards when your creatures hit a player", "whenever ~ deals (?:combat )?damage to (?:a player|an opponent|one or more)", "Pays you each time it hits a player", "whenever [^,\\n]*creatures?[^,\\n]*deals? combat damage to (?:a player|an opponent|one or more|one of)", "Pays you each time your creatures hit a player",
                "\\bninjutsu\\b", "Swaps in for an attacker nobody blocked", "(?:creatures you control|target creatures?|equipped creature|enchanted creature|another target creature|creature)[^.\\n]*can't be blocked", "Lets a creature attack without being blocked", "~ can't be blocked(?! by more)|(?:^|\\n|, )(?:shadow|horsemanship)\\b", "Can't be blocked, so it always hits", "(?:^|\\n|, )(?:menace|skulk|fear|intimidate|\\w+walk)\\b|~ can't be blocked", "Hard to block", "(?:^|\\n|, )double strike\\b", "Hits twice", "double strike", "Lets a creature hit twice");
        plan("tempo", "\\btap or untap|\\btap (?:target|up to|all)[^\\n]*(?:doesn't|don't) untap", "Taps a blocker or a threat", "\\btap (?:target|up to \\w+ target|all)", "Taps blockers and threats", "(?:doesn't|don't) untap", "Keeps opponents' things tapped", "return (?:up to \\w+ )?(?:another )?target [^.\\n]*owner(?:'s|s') hand", "Sends a blocker or a threat back to its owner's hand", "counter target", "Stops a spell before it happens", "\\buntap (?:target|all|each|another|up to)", "Untaps your things for a second use", "(?:^|\\n|, )flash\\b", "Comes down by surprise, on anybody's turn");
        String hit = "whenever (?:(?:" + A_CREATURE + "[^.,\\n]*|~ and at least [^,\\n]*|[^,\\n]*you control )\\battacks?\\b(?! you| a planeswalker)|you attack)[^,\\n]*,", self = "whenever ~ (?:enters or |and at least [^,\\n]*)?attacks?\\b[^,\\n]*,";
        plan("attack", "additional combat phase", "Lets you attack again in the same turn", "(?:creatures? )?attacking[^.\\n]*causes?[^.\\n]*additional time|attack[^.\\n]*triggers? [^.\\n]*additional time", "Makes attack effects happen twice", hit + "[^\\n]*(?:gets? \\+|\\+1/\\+1 counter|double strike)", "Makes your attackers stronger", self + "[^\\n]*(?:creatures you control|other attacking creatures?|each other attacking)[^.\\n]*(?:gets? \\+|gain)", "Makes the whole team stronger when it attacks");
        pays("attack", hit, "Draws cards when you attack", "Makes creatures when you attack", "Makes Treasure when you attack", "Hurts opponents each time you attack", null, "Gains you life when you attack", "Pays you for attacking");
        pays("attack", self, "Draws a card when it attacks", "Makes creatures when it attacks", "Makes Treasure when it attacks", "Hurts opponents each time it attacks", "Grows each time it attacks", "Gains you life when it attacks", null);
        plan("attack", self + "[^\\n]*\\+1/\\+1 counters? on it", "Grows each time it attacks", self + "[^\\n]*(?:destroy|exile) (?:up to one )?target", "Gets rid of something when it attacks", self + "[^\\n]*(?:onto|to) the battlefield", "Puts a card into play when it attacks", self + "[^\\n]*~ gets \\+", "Hits harder when it attacks", self, "Does something each time it attacks",
                "\\bmyriad\\b", "Attacks every opponent at once", "(?:^|\\n|, )(?:battle cry|melee|dethrone)\\b", "Makes attacks stronger", "\\bmobilize\\b", "Brings extra attackers each time it attacks", "\\bannihilator\\b", "Costs a player permanents when it attacks", "attacking creatures?[^.\\n]*(?:gets?|have|has|gains?) ", "Makes attackers stronger", "creatures you control (?:have|gain)[^.\\n]*haste", "Lets your creatures attack right away", "can't be blocked|creatures you control (?:have|gain)[^.\\n]*(?:menace|flying|trample)", "Helps attackers get past blockers",
                "combat damage to (?:a player|an opponent|one or more)", "Pays you when attackers hit a player", "creatures you control (?:get|gets) \\+", "Makes your attackers bigger", "creatures you control (?:have|gain)", "Helps your attackers", "(?<!can't )\\battack(?!s? you)", "Goes with your attacks", "(?:^|\\n|, )haste\\b", "Attacks right away");
        plan("alone", "\\bexalted\\b|attacks? alone", "Makes a creature that attacks alone stronger");
        plan("goad", "\\bgoad", "Makes opponents' creatures attack each other", "attacks? [^.\\n]*if able", "Forces creatures to attack", "can't attack you\\b|attacks? (?:one of )?your opponents|attacks? [^.\\n]*other than you", "Sends attackers to somebody else", "whenever (?:an opponent|a player|a goaded|a creature an opponent)[^,\\n]*attacks?", "Pays you when others attack");
        // ---- gear
        plan("gear", "whenever you cast an (?:aura|enchantment|instant)[^\\n]*draw|whenever an (?:aura|enchantment|equipment)[^\\n]*draw", "Draws cards for the gear you play", "(?:auras?|equipment)[^.\\n]* costs? [^.\\n]*less|equip (?:abilit|cost)[^.\\n]*(?:less|\\{0\\})", "Makes your gear cheaper", "search your library for [^.\\n]*equipment", "Finds the Equipment you need", "search your library for [^.\\n]*aura", "Finds the Aura you need", "for each (?:aura|equipment)|(?<!any )number of (?:auras?|equipment)|for each [^.\\n]*attached", "Counts your Auras and Equipment",
                "attach (?:target|any number|an|another target|all|it|that|up to)[^\\n]*equipment|equipment[^.\\n]*attach", "Moves Equipment onto a creature for free", "whenever [^,\\n]*(?:aura|equipment|enchanted creature|equipped creature)[^,\\n]*you control[^,\\n]*,", "Pays you for your gear", "(?:return|put) (?!~)[^.\\n]*(?:aura|equipment)[^.\\n]*(?:battlefield|hand)", "Gets your gear back or into play", "(?:equipped|enchanted) creatures? you control|creatures? you control (?:that's|that are) (?:enchanted|equipped)", "Makes creatures that carry gear better");
        for (String[] g : new String[][] { { "enchanted", "the creature it is on" }, { "equipped", "the creature that carries it" } }) plan("gear",
                g[0] + " creature[^.\\n]*(?:indestructible|hexproof|shroud|protection from)|(?:umbra|totem) armor", "Protects " + g[1], g[0] + " creature[^\\n]*can't be blocked", "Lets " + g[1] + " always hit", "whenever " + g[0] + " creature (?:deals|attacks)[^\\n]*draw", "Draws cards when " + g[1] + " hits", g[0] + " creature[^.\\n]*(?:double strike)", "Makes " + g[1] + " hit twice", g[0] + " creature[^.\\n]*(?:flying|trample|menace|shadow)", "Helps " + g[1] + " get past blockers",
                g[0] + " creature gets \\+[^.\\n]*for each", "Can make " + g[1] + " huge", g[0] + " creature gets \\+", "Makes " + g[1] + " bigger", "whenever " + g[0] + " creature (?:deals|attacks)", "Pays you when " + g[1] + " attacks or hits", g[0] + " creature has [^.\\n]*haste", "Lets " + g[1] + " attack right away", "whenever " + g[0] + " creature", "Pays you through " + g[1], g[0] + " creature (?:has|gains|gets)", "Gives an ability to " + g[1]);
        plan("gear", "\\bauras?\\b (?:spells?|cards?|you control)|\\bequipment\\b (?:spells?|cards?|you control)", "Works with your gear", "double strike", "Lets an attacker hit twice", "target creature[^.\\n]*(?:hexproof|indestructible|protection)|creatures? you control[^.\\n]*(?:hexproof|indestructible)", "Keeps your best creature safe", TYPE + "equipment", ";a piece of gear", TYPE + "aura", ";an Aura");
        // ---- discard, hands, wheels, cards
        String toss = "whenever you (?:cycle or )?discards?[^,\\n]*,";
        plan("discard", toss + "[^\\n]*(?:onto the battlefield|to the battlefield)", "Puts cards into play when you discard", toss + "[^\\n]*(?:-\\d/-\\d|destroy)", "Kills creatures when you discard", toss + "[^\\n]*\\badd ", "Gives you mana when you discard");
        pays("discard", toss, "Draws cards when you discard", "Makes creatures when you discard", "Makes Treasure when you discard", "Hurts opponents each time you discard", "Grows when you discard", "Gains you life when you discard", "Pays you each time you discard");
        plan("discard", "(?:^|\\n)madness\\b", "Cheap to cast when you discard it", "discards? (?:their|your|his or her) hand[^\\n]*draws?", "Discards your hand and draws a new one", "draws? [^.\\n]*(?:then|and) discards?|discards? [^.\\n]*(?:then|and|\\. if you do,) draws?|\\bconnives?\\b|discard a card[^:.\\n]*(?:: |\\. if you do, )[^.\\n]*draw", "Discards cards and draws new ones", "discard (?:a|two|one or more|x|your|an?)\\b[^:.\\n]*:", "Lets you discard cards when you like", "you(?:'ve| have)? discarded", "Pays you on turns when you discard",
                OWN_TOSS, "Lets you discard cards on purpose", "(?:^|\\n)(?:\\w+)?cycling\\b", "You can discard it for a new card", "~(?: card)? from your graveyard|(?:^|\\n)(?:flashback|escape|unearth|embalm|eternalize|encore|disturb|scavenge)\\b", "Good to discard: works from your graveyard", "each player discards", "Makes everybody discard, you too", "from your graveyard", "Gets discarded cards back", "\\bdiscards?\\b", "Works with discarding");
        plan("theydiscard", "whenever (?:an opponent|a player|each opponent)[^,\\n]*discards?", "Pays you when opponents discard", "each (?:opponent|player|other player)[^.\\n]*discards?", "Makes every opponent discard", "whenever[^\\n]*(?:player|opponent) discards?", "Makes opponents discard again and again", "(?:target|that|defending) (?:player|opponent)[^.\\n]*discards?|(?:chooses?|choose) [^\\n]*discards?", "Makes an opponent discard", "each (?:opponent|other player|player)[^.\\n]*sacrifices?", "Makes everybody sacrifice something", "(?:target|that) (?:player|opponent)[^.\\n]*sacrifices?", "Makes an opponent sacrifice something", "whenever [^,\\n]*sacrifices?", "Pays you when something is sacrificed", "cards? in (?:their|that player's|an opponent's) hand", "Punishes opponents with the wrong number of cards in hand");
        plan("wheels", "whenever (?:an opponent|a player|one or more opponents)[^,\\n]*draws?[^,\\n]*,[^\\n]*\\bcreates?\\b", "Makes tokens when opponents draw cards", "(?:discards?|shuffles?) (?:their|your|his or her) hands?[^\\n]*draws?|discards? all the cards in (?:their|your)[^\\n]*draws?", "Gives everybody a whole new hand", "whenever (?:an opponent|a player|one or more opponents|each opponent)[^,\\n]*draws?[^,\\n]*,[^\\n]*(?:damage|loses)", "Hurts opponents for every card they draw", "whenever (?:an opponent|a player|one or more opponents)[^,\\n]*draws?", "Pays you when opponents draw cards", "for each card in (?:that player's|their|his or her) hand|number of cards in (?:that player's|their|his or her) hand", "Punishes opponents who hold many cards", "each player's draw step|that player draws", "Makes everybody draw extra cards", "each player[^.\\n]*draws?|each player may draw", "Lets the whole table draw cards", "each (?:opponent|other player)[^.\\n]*draws?", "Makes every opponent draw a card", "target (?:player|opponent)[^.\\n]*draws?", "Makes a player you choose draw cards",
                "whenever (?:an opponent|a player)[^,\\n]*discards?", "Pays you when opponents discard", "(?:each|target) (?:player|opponent)[^.\\n]*discards?", "Makes opponents discard", "no maximum hand size", "Lets you keep every card you draw", "if [^.\\n]*would draw|can't draw", "Changes how players draw cards");
        pays("draw", "whenever you draw[^,\\n]*,", null, "Makes creatures when you draw", "Makes Treasure when you draw", "Hurts opponents for each card you draw", "Grows with each card you draw", "Gains you life for each card you draw", "Pays you for each card you draw");
        plan("draw", "would draw[^.\\n]*(?:draw (?:two|three|that many)[^.\\n]*instead|additional|twice)", "Makes you draw more cards each time", "no maximum hand size", "Lets you keep every card you draw", "(?:number of|for each) cards? in your hand", "Stronger the more cards you hold", "(?:whenever|at the beginning)[^\\n]*?(?<!opponent |player |controller )\\bdraws? (?:a|two|three|x|that many|an|cards)", "Draws you cards again and again", ETB + DRAW, "Draws a card when it enters", "(?:(?:two|second|third|three) (?:or more )?cards?|cards? you(?:'ve| have) drawn)[^.\\n]*(?:turn|drawn)", "Pays you for drawing extra cards", "\\{T\\}[^:\\n]*:[^\\n]*\\bdraw", "Can draw you a card every turn", "(?<!opponent |player |controller )\\bdraws? (?:three|four|five|six|seven|x|that many|cards equal)", "Draws you many cards", "(?<!opponent |player |controller )\\bdraws? (?:a|two|an additional)", "Draws you new cards");
        plan("topdeck", "(?:play|cast)[^.\\n]*from the top of your library", "Lets you play cards from the top of your library", "look at the top card of your library any time|top card of your library revealed", "Shows you the top card of your library", "on top of your library|on the top of your library", "Puts a good card on top of your library", "look at the top|reveal the top", "Digs for the best card on top of your library", "\\bscry\\b|\\bsurveil", "Helps you draw better cards next", "(?:^|\\n)miracle\\b", "Very cheap when it is the first card you draw", "top (?:\\w+ )?(?:cards? )?of your library", "Uses the top of your library");
        // ---- exile and opponents' cards
        plan("exile", "whenever you (?:play|cast)[^,\\n]*(?:from exile|other than your hand)", "Pays you for playing cards from exile", "spells? (?:you cast )?from (?:exile|anywhere other)|spells you cast from", "Helps you play cards from exile", "(?:whenever|at the beginning)[^\\n]*exile the top[\\s\\S]{0,160}\\b(?:play|cast)\\b", "Gives you extra cards from exile again and again", "exile (?:the top|cards from the top)[\\s\\S]{0,200}\\b(?:play|cast)\\b", "Gives you extra cards to play from exile", "(?:^|\\n)(?:foretell|plot|suspend)\\b", "Can wait in exile until you want to cast it", "\\b(?:cascade|discover)\\b", "Brings another card from your library for free", "\\badventure\\b", "Two cards in one: the second part waits in exile", "(?:^|\\n)rebound\\b", "Is cast a second time from exile", "cast ~ from [^.\\n]*exile", "Can be cast from exile itself", "from exile", "Works with cards in exile", "exile[^.\\n]*[\\s\\S]{0,120}\\b(?:play|cast)\\b (?:it|that card|them|those cards|the)", "Lets you play a card from exile");
        plan("steal", "you don't own|you own [^.\\n]*(?:don't|opponent)", "Rewards you for using opponents' cards", "gains? control of (?:target|all|up to|each|that|enchanted|another)[^\\n]*until end of turn", "Borrows an opponent's creature for an attack", "(?<!they )(?<!opponent )(?<!player )\\bgain control of(?! all permanents you own)|you control enchanted", "Takes something from an opponent for good", "exchange control", "Swaps something of yours for something better", "(?:opponent|player)'?s? library[\\s\\S]{0,250}\\b(?:cast|play)\\b|exile the top [^.\\n]*(?:each|that|target) (?:opponent|player)[\\s\\S]{0,250}\\b(?:cast|play)\\b", "Lets you play opponents' cards", "(?:from|in) (?:an opponent's|target opponent's|a|any|their|that player's|target player's) graveyards?[^\\n]*(?:battlefield|cast|play)", "Uses cards out of opponents' graveyards", "copy of [^.\\n]*(?:creature|permanent|artifact)", "Copies the best thing an opponent has", "mana of any type", "Helps you pay for opponents' cards");
        plan("gifts", "(?:opponent|player)s? gains? control of", "Gives something of yours to an opponent", "exchange control", "Swaps something of yours with an opponent", "under (?:target opponent|an opponent|that player|their)'?s? control", "Gives an opponent something they don't want", "you own but don't control|you own[^.\\n]*(?:opponent|don't)", "Pays you for what you gave away");
        plan("mill", "(?:whenever|at the beginning|\\{T\\}[^:\\n]*:)[^\\n]*(?:opponent|player|controller)s? mills?", "Empties libraries turn after turn", "would mill|mills? twice", "Makes opponents mill more", "whenever [^,\\n]*(?:opponent's|a player's|their|a) (?:graveyard|library)", "Pays you when cards leave opponents' libraries", "(?:opponent|player)s?[^.\\n]* mills?", "Puts opponents' libraries into the graveyard", "(?:opponents?'|each|all) graveyards?|graveyards? of", "Uses opponents' full graveyards", "library into (?:their|his or her|that player's|its owner's) graveyard", "Empties an opponent's library");
        // ---- kinds of cards
        plan("walkers", "whenever you cast a planeswalker|planeswalker spells?", "Helps you cast planeswalkers", "loyalty (?:abilit)[^.\\n]*(?:twice|additional|any player|on any)", "Lets your planeswalkers do more each turn", "\\bproliferate", "Gives each planeswalker another counter", "planeswalkers? you control", "Helps or guards your planeswalkers", "loyalty counters?", "Adds loyalty to your planeswalkers", TYPE + "planeswalker\\b", ";a planeswalker");
        plan("vehicles", "creates?[^\\n]*\\bpilot\\b", "Brings Pilots to drive your Vehicles", "vehicles? you control[^.\\n]*(?:get|have|gain|become|attack)|each vehicle", "Makes your Vehicles better", "vehicle spells?", "Helps you cast Vehicles", "crews? (?:a )?vehicles?|whenever ~ crews|\\bcrews? [^.\\n]*(?:power|greater)", "Drives your Vehicles", "(?:return|put) (?!~)[^.\\n]*vehicle[^.\\n]*(?:battlefield|hand)|vehicle cards?", "Finds a Vehicle or brings one back", "(?:create|target|an?|another) [^.\\n]*vehicle(?! \\d)", "Works with Vehicles", TYPE + "vehicle\\b[\\s\\S]*(?:whenever|when) ~ (?:enters|attacks)", ";a Vehicle", TYPE + "vehicle\\b", ";a Vehicle");
        plan("legends", "legendary[^.\\n]*spells?[^.\\n]* cost[^.\\n]*less", "Makes your legends cheaper", "whenever [^,\\n]*\\bhistoric\\b", "Pays you for legends, artifacts and Sagas", "whenever [^,\\n]*\\blegendary\\b", "Pays you for each legend", "legendary (?:creatures?|permanents?) you control[^.\\n]*(?:get|have|gain)|other legendary", "Makes your legends stronger", "for each [^.\\n]*legendary|number of legendary", "Better with every legend you have", "(?:search|reveal|look)[^\\n]*legendary", "Finds you a legend", "legendary[^.\\n]*graveyard", "Gets a legend back", "legendary (?:creatures?|permanents?|spells?|cards?)|\\bhistoric\\b", "Works best with legends", "#legend", ";a legend");
        plan("cycling", "(?:whenever you cycle|" + toss + ")" + MAKE, "Makes creatures when you cycle a card", "whenever you cycle[^\\n]*(?:damage|loses)", "Hurts opponents when you cycle a card", "whenever you (?:cycle|discard)", "Pays you each time you cycle a card", "cycling (?:abilities|costs?)|with cycling|have cycling|cycle (?:a|another) card", "Helps the cards you cycle", "(?:^|\\n)(?:\\w+)?cycling\\b", "Cycles into a new card when you don't need it");
        plan("energy", "gets? [^.\\n]*\\{E\\}[\\s\\S]*pay[^.\\n]*\\{E\\}|pay[^.\\n]*\\{E\\}[\\s\\S]*gets? [^.\\n]*\\{E\\}", "Makes energy and has a use for it", "gets? [^.\\n]*\\{E\\}", "Makes energy", "\\{E\\}|\\benergy\\b", "Works with your energy");
        plan("facedown", "face-down (?:creatures?|permanents?|spells?)|(?:is |are )?turned face up|turn [^.\\n]*face up", "Pays you for face-down creatures", "(?:^|\\n)(?:morph|megamorph|disguise)\\b", "Can be played face down and turned up later", "\\bmanifest|\\bcloak\\b", "Puts cards into play face down");
        plan("flash", "(?:have|had) flash|as though [^.\\n]*flash", "Lets you play cards on anybody's turn", "during (?:an |each )?opponent|not your turn|isn't your turn|each opponent's turn|other player's", "Better when you act on an opponent's turn", "(?:^|\\n|, )flash\\b", "You can play it on an opponent's turn", TYPE + "instant\\b", ";works on anybody's turn");
        plan("tokens", "copy of that permanent|for each token you control", "Makes copies of your tokens");
        plan("copy", "copy of ~", "Makes copies of itself", "token[^.\\n]*copy of (?:target|another|that|enchanted|equipped|each|a|up to)[^\\n]*|\\bpopulate\\b", "Makes a copy of a creature or token", "(?:enter|enters|become|becomes)[^.\\n]* (?:as )?a copy", "Becomes a copy of the best thing around", "copy (?:target|that|it|each|the)[^\\n]*(?:spell|instant|sorcery|ability)|copy (?:it|that spell|that ability)", "Copies a spell or ability", "whenever [^,\\n]*\\bcop(?:y|ies)", "Pays you for copying", "\\bcop(?:y|ies)\\b", "Makes copies", "tokens? would be created", "Makes more copies each time you make one", ETB, "=Worth copying: does something when it enters");
        plan("treasure", "whenever (?:you|you create or|a player) sacrifices?[^,\\n]*,", "Pays you each time you sacrifice something", "sacrifice (?:an|another|two|three|x) (?:artifact|token|food|clue|treasure|permanent)s?[^:\\n]*:", "Turns small artifacts into something better", "(?:whenever|at the beginning|landfall)[^\\n]*\\bcreates?\\b[^.\\n]*treasure", "Makes Treasure again and again", "\\bcreates?\\b[^.\\n]*treasure", "Makes Treasure", "\\btreasures\\b|sacrifice [^.\\n]*\\btreasure", "Uses Treasure", "\\btreasure", "Works with Treasure", "(?:whenever|at the beginning|landfall)[^\\n]*(?:\\binvestigates?|\\bcreates?\\b[^.\\n]*\\bclue)", "Makes Clues again and again", "\\binvestigates?\\b|\\bcreates?\\b[^.\\n]*\\bclue", "Makes Clues", "\\bclues\\b|sacrifice [^.\\n]*\\bclue\\b", "Uses Clues", "\\bclue\\b", "Works with Clues", "(?:whenever|at the beginning|landfall)[^\\n]*\\bcreates?\\b[^.\\n]*\\bfood", "Makes Food again and again", "\\bcreates?\\b[^.\\n]*\\bfood", "Makes Food", "\\bfoods\\b|sacrifice [^.\\n]*\\bfood\\b", "Uses Food", "\\bfood\\b", "Works with Food", "\\bblood tokens?", "Makes or uses Blood tokens", "\\bmap tokens?", "Makes Maps", "whenever [^,\\n]*\\bartifact", "Pays you for each artifact", "for each artifact|artifacts you control", "Counts your artifacts", "sacrifice (?:a|an|another)\\b", "Sacrifices something small for a better effect");
        plan("walls", "toughness rather than", "Makes your creatures hit with their toughness", "creatures?[^.\\n]*can attack[^.\\n]*(?:didn't have|had no) defender", "Lets your Walls attack", "whenever [^,\\n]*defender", "Pays you for your Walls", "(?:equal to|total|greatest)[^.\\n]*toughness|toughness (?:of|among)", "Turns high toughness into something useful", "(?<!base )toughness (?:4|5|greater)", "Rewards creatures with high toughness", "(?:for each|number of|other creatures?)[^.\\n]*defender|creatures? (?:you control )?with defender|walls? you control", "Helps your Walls");
        pays("creatures", "whenever you cast [^,\\n]*\\bcreature spells?[^,\\n]*,", "Draws cards as you cast creatures", "Makes more creatures as you cast creatures", null, "Hurts opponents as you cast creatures", "Grows as you cast creatures", "Gains you life as you cast creatures", "Pays you for casting creatures");
        plan("creatures", "\\bcreature spells?[^.\\n]*cost[^.\\n]*less", "Makes your creatures cheaper", "return (?:a|an|another|target|up to)[^.\\n]*(?:creature|permanent)[^.\\n]*you control to [^.\\n]*hand", "Takes a creature back so you can cast it again", "\\bcreature spells?", "Helps you cast creatures");
        plan("monarch", "become the monarch|becomes the monarch", "Makes you the monarch: an extra card every turn", "\\bmonarch\\b", "Better while you are the monarch", "^[^\\n]*creature[\\s\\S]*(?:^|\\n|, )deathtouch\\b", "=Nobody likes to attack into it: it kills what it fights");
        plan("flyers", "creatures?[^.\\n]* with flying[^.\\n]*(?:get|gets) \\+", "Makes your flyers stronger", "creatures?[^.\\n]* with flying[^.\\n]*(?:have|gain|cost)", "Makes your flyers better", "whenever [^,\\n]*with flying", "Pays you for your flyers", "(?<!opponent )(?<!player )(?<!controller )(?<!who does )\\bcreates?[^.\\n]*(?:with|and have) flying", "Makes creatures that fly", "with flying", "Works with flyers", "creatures you control (?:have|gain)[^.\\n]*flying", "Lets your creatures fly", "#flyer", ";it flies");
        plan("big", "whenever [^,\\n]*power (?:4|5|6|7) or greater[^\\n]*draw", "Draws cards for your big creatures", "power (?:4|5|6|7) or greater|\\bferocious\\b|\\bformidable\\b", "Rewards you for big creatures", "draws? cards equal to [^.\\n]*power", "Draws as many cards as a creature has power", "equal to [^.\\n]*(?:its|creature's|greatest|total|their|the sacrificed creature's) power|total power|greatest power|power among", "Counts how much power your creatures have", "creatures you control[^.\\n]*trample", "Gets the power of big creatures past blockers", "^[^\\n]*creature[\\s\\S]*#big", ";power {p}");
        plan("cheat", "from (?:your hand|among them)[^.\\n]*onto the battlefield", "Puts a card into play without paying for it", "without paying", "Lets you play something for free", "put [^.\\n]*(?:creature|permanent)[^.\\n]*onto the battlefield", "Puts a creature straight into play", "^[^\\n]*creature[\\s\\S]*#mv[56]", ";well worth getting in for free");
        plan("bigmana", "whenever [^,\\n]*taps?[^,\\n]*for mana[^\\n]*add|(?:double|twice|triple) [^.\\n]*mana|produces? (?:twice|an additional|three)", "Makes your mana sources give more mana", "\\badds? [^.\\n]*for each|add an amount|add x mana|add that much", "Can make a lot of mana at once", "\\buntap (?:target|all|another|each|up to|it|enchanted|equipped)", "Untaps things so you can use them twice", "unspent mana|don't lose[^.\\n]*mana|mana empties", "Lets you keep mana you don't use", "\\{T\\}[^:\\n]*:[^\\n]*\\badd", "Makes mana every turn", "(?<!costs )\\{X\\}(?! less)", "Turns all the mana you have into something big", "(?:^|\\n)[^\\n:]*\\{\\d+\\}[^\\n:]*:", "Gives you something to spend extra mana on", "add ", "Makes extra mana", "#mv6", ";a good use for a lot of mana");
        plan("small", "power (?:1|2|3) or less", "Rewards creatures with low power");
        plan("colorless", "(?<!#)\\bcolorless (?:spell|creature|card|permanent|artifact)s?\\b(?! token)(?! artifact token)|\\beldrazi (?:spell|creature|card)", "Works with your colorless cards", "#colorless|\\bdevoid\\b", ";colorless");
        plan("multi", "\\bmulticolored\\b", "Rewards cards of several colors", "#multi", ";of several colors");
        plan("party", "\\bparty\\b", "Rewards a full party", TYPE + "(?:cleric|rogue|warrior|wizard)\\b", ";one for the party");
        plan("outlaws", "\\boutlaws?\\b", "Helps your outlaws", TYPE + "(?:assassin|mercenary|pirate|rogue|warlock)\\b", ";an outlaw");
        plan("dungeon", "\\binitiative\\b", "Takes the initiative for you", "\\bventure\\b|\\bdungeon\\b", "Sends you through a dungeon for rewards");
        plan("saga", "\\blore counters?\\b", "Gets more out of your Sagas", TYPE + "saga\\b", ";a Saga", "\\bsagas?\\b", "Works with your Sagas", "\\bproliferate", "Moves your Sagas along faster");
        plan("poison", "gets? [^.\\n]*poison counters?", "Gives opponents poison counters", "\\bproliferates?\\b", "Adds one more poison counter to poisoned players", "(?:have|gains?) [^.\\n]*(?:infect|toxic)|creature has (?:infect|toxic)", "Makes your creatures deal poison", "(?:^|\\n|, )(?:infect|toxic \\d|poisonous \\d)", "Gives a player poison when it hits", "\\bcorrupted\\b|poison counters?|poisoned", "Better once opponents are poisoned", "with (?:[\\w ]+ and )?(?:infect|toxic)", "Brings creatures that deal poison");
        // the small themes a commander can name: the card names the same thing
        String[][] named = { { "maps?", "Maps" }, { "roles?", "Roles" }, { "kick(?:er|ed)", "kicked spells" }, { "snow", "snow cards" }, { "shrines?", "Shrines" }, { "gates?", "Gates" }, { "explores?", "exploring" }, { "crimes?", "committing crimes" }, { "adventures?", "Adventures" }, { "rooms?", "Rooms" }, { "modified", "modified creatures" }, { "time counters?", "time counters" }, { "the ring tempts", "the Ring" }, { "flip", "coin flips" }, { "suspect", "suspected creatures" }, { "powerstones?", "Powerstones" }, { "lessons?", "Lessons" }, { "exhaust", "exhaust abilities" }, { "bend", "bending" }, { "spacecraft|station", "Spacecraft" }, { "experience counters?", "experience counters" }, { "ongoing|sieges?|battles?\\b(?!field)", "battles" }, { "mutate", "mutating creatures" }, { "blood tokens?", "Blood tokens" }, { "foods?", "Food" } };
        for (String[] n : named) { plan("w:" + n[0], "\\b" + n[0], ";for your " + n[1]); ASKED.put(n[0], List.of("w:" + n[0])); }

        // what a commander's text asks for
        String[][] ask = { { "spells", "spells" }, { "makestokens", "tokens dies" }, { "tokens", "tokens" }, { "plus", "counters" }, { "minus", "counters" }, { "counters", "counters" }, { "artifacts", "artifacts" }, { "equipment", "gear" }, { "auras", "gear" }, { "enchantments", "enchantments" }, { "yourgrave", "graveyard" }, { "reanimate", "reanimate" }, { "mill", "mill" }, { "youdiscard", "discard" }, { "theydiscard", "theydiscard" },
                { "cycling", "cycling discard" }, { "sacrifice", "dies" }, { "dies", "dies" }, { "enters", "enters" }, { "blink", "enters" }, { "lifegain", "life" }, { "drain", "drain" }, { "paylife", "paylife life" }, { "burn", "burn" }, { "attack", "attack connect" }, { "connect", "connect attack" }, { "landfall", "lands" }, { "landsback", "graveyard lands" }, { "draw", "draw" }, { "theydraw", "wheels" }, { "steal", "steal" }, { "copy", "copy" }, { "untap", "untap" }, { "big", "big" }, { "small", "small" },
                { "walls", "walls" }, { "flyers", "flyers" }, { "vehicle", "vehicles" }, { "legends", "legends" }, { "walkers", "walkers" }, { "exilecast", "exile" }, { "topdeck", "topdeck" }, { "offturn", "flash" }, { "cheat", "cheat" }, { "costly", "cheat" }, { "xspells", "xspells" }, { "colorless", "colorless" }, { "multi", "multi" }, { "poison", "poison" }, { "energy", "energy" }, { "extracombat", "attack connect" }, { "goad", "goad" }, { "gifts", "hug pillow" }, { "targets", "targets" }, { "castcreatures", "creatures enters" }, { "taxes", "stax pillow" },
                { "treasure", "treasure artifacts" }, { "facedown", "facedown" }, { "saga", "saga" }, { "clue", "treasure" }, { "dungeon", "dungeon" }, { "monarch", "monarch pillow" }, { "party", "party" }, { "outlaws", "outlaws" }, { "cascade", "exile cheat" }, { "connives?", "discard" } };
        for (String[] a : ask) ASKED.put(a[0], List.of(a[1].split(" ")));
        ASKED.put("landwalk|swampwalk|islandwalk|forestwalk", List.of("connect"));
        ASKED.put("foods?", List.of("treasure", "w:foods?"));
        ASKED.put("blood tokens?", List.of("treasure", "w:blood tokens?"));
    }

    private static void enters(String id) {
        String in = "whenever " + A_CREATURE + "[^.,\\n]*enters?[^,\\n]*,";
        pays(id, in, "Draws cards when creatures enter", "Makes even more creatures when some enter", "Makes Treasure when creatures enter", "Hurts opponents when creatures enter", "Grows when creatures enter", "Gains you life when creatures enter", "Pays you for each creature that enters");
    }

    /** The style's own name -> the plans that say why a card is in it, the closest first. */
    private static List<String> topics(String style) {
        return switch (style) {
            case "spellslinger" -> List.of("spells"); case "tricks" -> List.of("tricks", "spells"); case "targets" -> List.of("targets", "spells", "xspells");
            case "lifegain" -> List.of("life"); case "lifedrain" -> List.of("drain", "life", "dies"); case "recursion" -> List.of("reanimate", "regrow", "graveyard"); case "gravehate" -> List.of("gravehate", "reanimate"); case "voltron", "auras" -> List.of("gear"); case "alone" -> List.of("alone", "gear", "connect");
            case "aristocrats" -> List.of("dies", "drain"); case "reanimator" -> List.of("reanimate", "graveyard"); case "landfall" -> List.of("lands");
            case "enchantress" -> List.of("enchantments"); case "blink" -> List.of("enters"); case "creatures" -> List.of("creatures", "enters"); case "grouphug" -> List.of("hug", "pillow");
            case "stax" -> List.of("stax", "pillow"); case "tempo" -> List.of("connect", "tempo", "flyers"); case "handattack" -> List.of("theydiscard"); case "attack" -> List.of("attack", "connect");
            case "monarch" -> List.of("monarch", "pillow"); case "goad" -> List.of("goad", "pillow"); case "cycling" -> List.of("cycling", "discard"); case "treasure" -> List.of("treasure", "artifacts"); case "cheat" -> List.of("cheat", "reanimate");
            default -> PLANS.containsKey(style) ? List.of(style) : List.of();
        };
    }

    // ------------------------------------------------------------------ the card's text

    private static final Map<Integer, String> TEXT = new ConcurrentHashMap<>();
    /** Type line, rules text without reminder text, marks (#big ...); "~" = the card itself. */
    static String text(BuilderPool.Card c) {
        return TEXT.computeIfAbsent(c.id, k -> {
            String t = BuilderWords.OWN_LIMIT.matcher(c.hay.replaceAll("\\([^)]*\\)", "")).replaceAll("");
            int nl = t.indexOf('\n');
            String type = nl < 0 ? t : t.substring(0, nl), rest = nl < 0 ? "" : t.substring(nl);
            for (String n : c.name.split(" // ")) {
                rest = rest.replace(n, "~");
                String s = n.replaceFirst(",.*| of .*| the .*", "");
                if (c.rules.getType().isLegendary() && s.length() > 3) rest = rest.replaceAll("\\b" + Pattern.quote(s) + "\\b", "~");
            }
            // what stands in quotes is said by a token or another creature: "this creature" there is not this card
            String[] q = rest.split("\"", -1);
            for (int i = 0; i < q.length; i += 2) q[i] = q[i].replaceAll("\\b[Tt]his (?:creature|artifact|enchantment|permanent|land|card|spell|Aura|Equipment|Vehicle|Saga|token|planeswalker|Class|Room|Case|Spacecraft)\\b", "~");
            return type + String.join("\"", q).replaceAll("[ \\t]+\\n", "\n");
        });
    }

    // ------------------------------------------------------------------ creature types

    private static final Map<String, List<Say>> TRIBES = new ConcurrentHashMap<>();
    private static List<Say> tribe(String type) {
        return TRIBES.computeIfAbsent(type, k -> {
            String n = "(?:" + BuilderPool.names(type).pattern() + "|\\b" + Pattern.quote(DeckBuilder.many(type)) + "\\b)", any = "(?:" + n + "|(?i:creatures?|permanents?)[^.\\n]* (?i:of the chosen type|of that type|chosen type))", many = DeckBuilder.many(type);
            String[][] l = {
                    { "(?i:whenever) [^,\\n]*" + any + "[^,\\n]*\\b(?:enters?)\\b", "Pays you when " + many + " enter" }, { "(?i:whenever) [^,\\n]*" + any + "[^,\\n]*\\b(?:dies|die)\\b", "Pays you when " + many + " die" }, { "(?i:whenever) [^,\\n]*" + any + "[^,\\n]*\\battacks?\\b", "Pays you when " + many + " attack" }, { "(?i:whenever) [^,\\n]*" + any + "[^,\\n]*\\bdeals?\\b", "Pays you when " + many + " hit" }, { "(?i:whenever you cast) [^,\\n]*" + any, "Pays you for casting " + many }, { "(?i:whenever) [^,\\n]*" + any, "Pays you for playing " + many },
                    { any + "[^.\\n]*\\bspells?[^.\\n]*(?i:cost)[^.\\n]*less|(?i:spells?) [^.\\n]*(?i:of the chosen type)[^.\\n]*less", "Makes your " + many + " cheaper" }, { any + "[^.\\n]*(?i:gets? \\+)", "Makes your " + many + " stronger" }, { any + "[^.\\n]*(?:have|has|gains?) [^.\\n]*(?i:haste)", "Lets your " + many + " attack right away" }, { any + "[^.\\n]*(?:have|has|gains?) [^.\\n]*(?i:flying|menace|trample|fear|intimidate|walk\\b)|" + any + "[^.\\n]*can't be blocked", "Helps your " + many + " past blockers" }, { any + "[^.\\n]*(?:have|has|gains?) [^.\\n]*(?i:indestructible|hexproof|protection|shroud|ward|regenerate)", "Keeps your " + many + " safe" }, { any + "[^.\\n]*(?:have|has|gains?|become|becomes) ", "Gives your " + many + " an extra ability" }, { "(?i:\\+1/\\+1 counters?) on [^.\\n]*" + any, "Makes your " + many + " grow" },
                    { "(?i:for each|number of|equal to|as long as|if you control|times)[^.\\n]*" + any, "Better with every one of your " + many }, { "(?i:creates?)[^.\\n]*(?i:two|three|four|five|x|that many)[^.\\n]*" + n + "[^.\\n]*(?i:tokens?)", "Makes several " + many + " at once" }, { "(?i:whenever|at the beginning)[^\\n]*(?i:creates?)[^.\\n]*" + n + "[^.\\n]*(?i:tokens?)", "Makes more " + many + " again and again" }, { "(?i:creates?)[^.\\n]*" + n + "[^.\\n]*(?i:tokens?)", "Makes more " + many }, { "(?i:search your library|reveal|look at)[^\\n]*" + any, "Finds more " + many }, { "(?i:sacrifice)[^.\\n]*" + any, "Turns spare " + many + " into something better" }, { any + "[^.\\n]*graveyard", "Gets " + many + " back from the graveyard" }, { "(?i:add)[^\\n]*" + any, "Gives you mana for your " + many }, { "(?i:untap|tap)[^\\n]*" + any, "Puts your " + many + " to use" }, { "\\n[\\s\\S]*" + any, "Works with your " + many }, { "(?i:share a creature type|creature type)", "Cares about creature types, like your " + many } };
            List<Say> out = new ArrayList<>();
            // a line about a type speaks of "other Goblins you control", never of what the card says about itself
            for (String[] x : l) out.add(new Say(Pattern.compile("\\n[\\s\\S]*(?:" + x[0].replaceFirst("^\\\\n\\[\\\\s\\\\S\\]\\*", "") + ")"), ' ', x[1]));
            return out;
        });
    }

    /** The type (of the deck's and the commander's types) this creature has; null = none. */
    static String type(DeckBuilder.State s, BuilderPool.Card c) {
        for (String t : types(s)) for (String u : BuilderPool.both(t)) if (c.rules.getType().getCreatureTypes().contains(u)) return u;
        return null;
    }
    private static Set<String> types(DeckBuilder.State s) { Set<String> l = new LinkedHashSet<>(); if (s.tribe != null) l.add(s.tribe); l.addAll(s.wants.tribes); return l; }
    /** Is there one of them in the deck at all, or a card that makes them? "Better with every one of your Dragons" is no reason in a deck without a Dragon. */
    private static boolean there(DeckBuilder.State s, String t) {
        if (s.picks.isEmpty()) return true;
        String key = t + s.picks.hashCode();
        Boolean known = s.there.get(key);
        if (known == null) {
            known = s.picks.stream().anyMatch(c -> changeling(c) || BuilderPool.both(t).stream().anyMatch(u -> c.rules.getType().getCreatureTypes().contains(u)));
            if (!known) for (Say y : tribe(t)) if (y.words().startsWith("Makes more") || y.words().startsWith("Makes several"))
                known |= s.commanders.stream().anyMatch(c -> y.fits(text(c))) || s.picks.stream().anyMatch(c -> y.fits(text(c)));
            s.there.put(key, known);
        }
        return known;
    }
    private static boolean changeling(BuilderPool.Card c) { return c.hay.contains("Changeling") || c.hay.contains("is every creature type"); }

    // ------------------------------------------------------------------ what the commander does with such a card

    /** who = the cards, narrow = only some kind of card (a type, defenders, legends), not every creature or spell. */
    private record Clause(Predicate<BuilderPool.Card> who, boolean narrow, String words) {}
    private static final Map<String, List<Clause>> CLAUSES = new ConcurrentHashMap<>();
    private static final Pattern CASTS = Pattern.compile("[Ww]henever you cast (?:an?|another) ([^,.\\n]*?)\\bspells?((?: with [^,\\n]*)?), ([^\\n]*)"),
            HAPPENS = Pattern.compile("[Ww]henever (?:this creature or )?(?:an?|another|one or more)(?: other)? ([^,.\\n]*?) (enters?|dies?|attacks?)((?: the battlefield)?(?: under your control)?), ([^\\n]*)"),
            LEADS = Pattern.compile("(?:^|\\n|[.,] )(?:[Oo]ther |[Ee]ach other )?([^.,:\\n]{3,60}?) you control ((?:with [^.,\\n]{3,40} )?)(gets? \\+|have |has )([^.\\n]*)"), CHEAPER = Pattern.compile("(?:^|\\n|\\. )([^.,:\\n]{3,60}?) spells you cast cost \\{\\w\\} less"),
            BACK = Pattern.compile("[Rr]eturn (?:up to one )?target ([^.,\\n]{3,40}?) cards? ((?:with [^.,\\n]*? )?)from your graveyard to the battlefield"), FREE = Pattern.compile("[Pp]ut (?:an?|up to one) ([^.\\n]{3,60}?) cards? ((?:with [^.,\\n]*? )?)from your hand onto the battlefield"),
            TOSS = Pattern.compile("[Ww]henever you discard (?:an?|one or more) (?:([^,.\\n]*?) )?cards?, ([^\\n]*)"), COPIES = Pattern.compile("[Ee]xile (?:an?|target) ([^.,\\n]{3,40}?) card (?:with [^.,\\n]*? )?from your graveyard[^\\n]*\\bcop(?:y|ies)\\b");

    private static List<Clause> clauses(DeckBuilder.State s) {
        String who = s.cmdName();
        return CLAUSES.computeIfAbsent(who + "\n" + s.wants.text, k -> {
            String t = s.wants.text;
            List<Clause> out = new ArrayList<>();
            boolean tough = t.contains("toughness rather than its power");
            boolean only = p("with defender assigns").matcher(t).find();
            Predicate<BuilderPool.Card> hits = c -> tough && c.rules.getType().isCreature() && c.toughness > c.power && (!only || defends(c));
            for (Matcher m = HAPPENS.matcher(t); m.find();) {
                Who w = who(m.group(1).replace(" you control", ""));
                if (w == null || m.group(1).contains("opponent")) continue;
                String verb = m.group(2), when = verb.startsWith("enter") ? "when it enters" : verb.startsWith("die") ? "when it dies" : "when it attacks";
                if (!verb.startsWith("enter")) w = w.and(c -> c.rules.getType().isCreature());
                if (tough && verb.startsWith("enter") && m.group(4).startsWith("draw a card")) out.add(new Clause(w.p.and(hits), w.narrow, "Draws you a card and hits for {t} with " + who + " out"));
                out.add(new Clause(w.p, w.narrow, who + " " + does(m.group(4)) + " " + when));
            }
            if (tough) out.add(new Clause(hits, true, "Hits for {t}, not {p}, with " + who + " out"));
            for (Matcher m = CASTS.matcher(t); m.find();) { Who w = who(m.group(1) + m.group(2)); if (w != null && !m.group(1).isBlank()) out.add(new Clause(w.p, w.narrow, who + " " + does(m.group(3)) + " when you cast it")); }
            for (Matcher m = TOSS.matcher(t); m.find();) { Who w = m.group(1) == null ? null : who(m.group(1)); if (w != null) out.add(new Clause(w.p.and(c -> c.info.printed() >= 4), true, who + " " + does(m.group(2)) + " when you discard it")); }
            for (Matcher m = BACK.matcher(t); m.find();) { Who w = who(m.group(1) + " " + m.group(2)); if (w != null) out.add(new Clause(w.p.and(c -> w.narrow || c.info.printed() >= 4), true, who + " can bring it back from your graveyard")); }
            for (Matcher m = COPIES.matcher(t); m.find();) { Who w = who(m.group(1)); if (w != null) out.add(new Clause(w.p, false, who + " can copy it from your graveyard")); }
            for (Matcher m = FREE.matcher(t); m.find();) { Who w = who(m.group(1) + " " + m.group(2)); if (w != null) out.add(new Clause(w.p.and(c -> c.info.printed() >= 4), true, who + " can put it into play for free")); }
            for (Matcher m = CHEAPER.matcher(t); m.find();) { Who w = who(m.group(1)); if (w != null) out.add(new Clause(w.p, w.narrow, "Costs less with " + who + " out")); }
            for (Matcher m = LEADS.matcher(t); m.find();) {
                Who w = who(m.group(1) + " " + m.group(2));
                if (w == null || !w.creatures) continue;
                String g = m.group(4).toLowerCase(java.util.Locale.ROOT);
                out.add(new Clause(w.p.and(c -> c.rules.getType().isCreature()), w.narrow, m.group(3).contains("+") ? "Gets bigger with " + who + " out" : g.startsWith("haste") ? "Attacks right away with " + who + " out" : g.startsWith("flying") ? "Flies with " + who + " out" : g.startsWith("indestructible") ? "Can't be destroyed with " + who + " out" : "Gets an extra ability with " + who + " out"));
            }
            return out;
        });
    }

    private static boolean defends(BuilderPool.Card c) { return p("(?:^|\\n|, )defender\\b").matcher(text(c)).find(); }

    /** "draw a card" -> "draws you a card"; "you may pay {1}. If you do ..." -> "can ...". */
    private static String does(String pay) {
        String t = pay.toLowerCase(java.util.Locale.ROOT), first = t.replaceFirst("\\. (?!if you do|when you do).*", "");
        boolean can = p("\\bmay\\b|\\bpay\\b|\\bif\\b|only once|unless").matcher(t).find();
        String[][] l = { { "that player|its controller (?!creates?)|each player|that opponent draws|they may", "" }, { "\\bdraws? ", "draw you a card" }, { "onto the battlefield", "put a card into play" }, { "search your library", "find you another card" }, { "experience counter", "give you an experience counter" }, { "double strike", "let creatures hit twice" }, { "treasure", "make Treasure" }, { "token that's a copy|copy of (?:it|that)", "make a copy of it" }, { "create[^.]*creature token", "make you a creature" }, { "create", "make you a token" }, { "destroy target", "destroy something" }, { "exile target", "exile something" }, { "damage to|loses? \\w+ life|loses? life", "hurt somebody" },
                { "\\+1/\\+1 counter", "hand out +1/+1 counters" }, { "you gain [^.]*life", "gain you life" }, { "\\badd ", "give you mana" }, { "\\buntap", "untap something" }, { "\\bscry|surveil|look at the top", "show you better cards" }, { "\\bmills?\\b", "mill cards" }, { "gets? \\+", "make a creature stronger" }, { "discard", "make players discard" }, { "proliferate", "add counters" } };
        String[] one = { "", "draws you a card", "puts a card into play", "finds you another card", "gives you an experience counter", "lets creatures hit twice", "makes Treasure", "makes a copy of it", "makes you a creature", "makes you a token", "destroys something", "exiles something", "hurts somebody", "hands out +1/+1 counters", "gains you life", "gives you mana", "untaps something", "shows you better cards", "mills cards", "makes a creature stronger", "makes players discard", "adds counters" };
        for (int i = 0; i < l.length; i++) if (p(l[i][0]).matcher(first).find()) return i == 0 ? "does something extra" : can ? "can " + l[i][1] : one[i];
        return "does something extra";
    }

    private static final class Who {
        final Predicate<BuilderPool.Card> p;
        final boolean narrow, creatures;
        Who(Predicate<BuilderPool.Card> p, boolean narrow, boolean creatures) { this.p = p; this.narrow = narrow; this.creatures = creatures; }
        Who and(Predicate<BuilderPool.Card> q) { return new Who(p.and(q), narrow, creatures); }
    }

    /** "Scarecrow", "Angel, Demon, or Dragon creature", "creature with defender", "instant or sorcery": the cards it means; null = it says something this can't read. */
    private static Who who(String words) {
        String w = words.trim();
        Predicate<BuilderPool.Card> also = c -> true;
        boolean narrow = false, creatures = false;
        Matcher with = Pattern.compile("^(.*?) ?\\bwith (defender|flying|(power|toughness|mana value) (\\d+) or (greater|less))$").matcher(w);
        if (with.matches()) {
            narrow = true;
            w = with.group(1).trim();
            if (with.group(3) == null) also = with.group(2).equals("flying") ? c -> c.hay.contains("#flyer") : BuilderReasons::defends;
            else {
                int n = Integer.parseInt(with.group(4)), sign = with.group(5).equals("greater") ? 1 : -1;
                String what = with.group(3);
                also = c -> sign * Integer.compare(what.equals("power") ? c.power : what.equals("toughness") ? c.toughness : c.info.printed(), n) >= 0;
            }
        }
        Predicate<BuilderPool.Card> any = null;
        for (String part : w.split(",? (?:or|and/or|and) |, ")) {
            Predicate<BuilderPool.Card> all = null;
            for (String x : part.trim().split(" ")) {
                String y = x.replaceFirst("s$", "");
                Predicate<BuilderPool.Card> one;
                switch (y) {
                    case "", "nontoken", "other", "card", "permanent", "nonland" -> { one = c -> !c.land() && !(y.equals("permanent") && (c.rules.getType().isInstant() || c.rules.getType().isSorcery())); }
                    case "creature" -> { one = c -> c.rules.getType().isCreature(); creatures = true; }
                    case "noncreature" -> one = c -> !c.rules.getType().isCreature();
                    case "artifact" -> one = c -> c.rules.getType().isArtifact();
                    case "enchantment" -> one = c -> c.rules.getType().isEnchantment();
                    case "instant" -> one = c -> c.rules.getType().isInstant();
                    case "sorcery" -> one = c -> c.rules.getType().isSorcery();
                    case "planeswalker" -> { one = c -> c.rules.getType().isPlaneswalker(); narrow = true; }
                    case "legendary" -> { one = c -> c.rules.getType().isLegendary(); narrow = true; }
                    case "multicolored" -> { one = c -> c.hay.contains("#multi"); narrow = true; }
                    case "colorless" -> { one = c -> c.hay.contains("#colorless"); narrow = true; }
                    case "historic" -> { one = c -> c.rules.getType().isLegendary() || c.rules.getType().isArtifact() || c.rules.getType().hasSubtype("Saga"); narrow = true; }
                    case "Aura", "Equipment", "Vehicle", "Saga" -> { one = c -> c.rules.getType().hasSubtype(y); narrow = true; }
                    default -> {
                        String t = BuilderPool.isType(x) ? x : BuilderPool.isType(y) ? y : x.endsWith("ves") && BuilderPool.isType(x.substring(0, x.length() - 3) + "f") ? x.substring(0, x.length() - 3) + "f" : null;
                        if (t == null || !Character.isUpperCase(x.charAt(0))) return null;
                        one = c -> c.rules.getType().getCreatureTypes().contains(t) || changeling(c);
                        narrow = creatures = true;
                    }
                }
                all = all == null ? one : all.and(one);
            }
            any = any == null ? all : any.or(all);
        }
        return any == null ? null : new Who(any.and(also), narrow, creatures);
    }

    // ------------------------------------------------------------------ all of it together

    /** One possible reason. about = it speaks of the plan. */
    record Reason(String words, boolean about) {}

    private static String fill(String w, BuilderPool.Card c) { return w.replace("{p}", String.valueOf(c.power)).replace("{t}", String.valueOf(c.toughness)); }

    /** Every line that is true for this card in this deck, the best one first (never empty). */
    static List<Reason> of(DeckBuilder.State s, BuilderPool.Card c) {
        String pile = c.pile(), text = text(c), general = BuilderWords.does(c);
        boolean job = !pile.equals("plan") && !pile.equals("win");
        List<Reason> out = new ArrayList<>();
        List<String> style = new ArrayList<>(topics(s.style.id())), asked = new ArrayList<>();
        if (s.style2 != null) for (String x : topics(s.style2.id())) if (!style.contains(x)) style.add(x);
        // what the commander asks for: the strongest theme first
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < s.wants.features.size(); i++) order.add(i);
        order.sort((a, b) -> Double.compare(s.wants.weights.get(b), s.wants.weights.get(a)));
        for (int i : order) if (s.wants.features.get(i).hits().get(c.id)) for (String x : ASKED.getOrDefault(s.wants.features.get(i).id(), List.of())) if (!style.contains(x) && !asked.contains(x)) asked.add(x);
        String type = type(s, c), tail = null, last = null;
        if (type != null) tail = article(type) + type;
        List<String> strong = new ArrayList<>(), later = new ArrayList<>();
        Set<String> types = types(s);
        if (DeckBuilder.is(s, OptimizerStyles.TRIBAL)) for (String t : types) if (there(s, t)) add(strong, tribe(t), text, 2);
        for (int g = 0; g < 2; g++) for (String x : g == 0 ? style : asked) {
            if (x.equals("untap")) { String u = untaps(s, text); if (u != null) (g == 0 ? strong : later).add(u); continue; }
            List<Say> l = PLANS.get(x);
            add(g == 0 ? strong : later, l, text, g == 0 ? 3 : 2);
            for (Say y : l) if (y.kind() != ' ' && y.fits(text)) {
                if (y.kind() == '=') { if (last == null) last = y.words(); }
                else if (tail == null) tail = fill(y.words(), c);
                break;
            }
        }
        if (!DeckBuilder.is(s, OptimizerStyles.TRIBAL)) for (String t : types) if (there(s, t)) add(later, tribe(t), text, 1);
        List<String> narrow = new ArrayList<>(), broad = new ArrayList<>();
        for (Clause k : clauses(s)) if (k.who().test(c)) (k.narrow() ? narrow : broad).add(fill(k.words(), c));
        boolean body = c.rules.getType().isCreature() && general.startsWith("A solid"), plain = body || general.equals(BuilderWords.PLAIN);
        String each = types.isEmpty() || type != null || !changeling(c) ? null : "Counts as every creature type, so as " + article(first(types)) + first(types) + " too";
        if (job && !pile.equals("draw")) out.add(new Reason(general, true));   // it is here for that job
        for (int i = 0; i < strong.size(); i++) { if (job && i == 1) out.add(new Reason(general, true)); out.add(new Reason(strong.get(i), true)); }
        if (job) out.add(new Reason(general, true));
        for (String w : narrow) out.add(new Reason(w, true));
        if (each != null) out.add(new Reason(each, true));
        for (String w : later) out.add(new Reason(w, true));
        if (tail != null && !plain) out.add(new Reason(general.length() + tail.length() > 66 ? general : general + "; " + tail, true));
        for (String w : broad) out.add(new Reason(w, true));
        if (last != null) out.add(new Reason(last, true));
        if (plain && tail != null) out.add(new Reason(body ? "A " + c.power + "/" + c.toughness + " body for " + c.info.printed() + " mana; " + tail : "Part of your plan; " + tail, true));
        if (!plain) out.add(new Reason(general, false));
        out.add(new Reason(general, false));
        // a creature of the deck's type says so
        if (type != null) out.replaceAll(r -> r.words().contains("; ") || r.words().length() > 62 || BuilderPool.names(type).matcher(r.words()).find() ? r : new Reason(r.words() + "; " + article(type) + type, true));
        return out;
    }

    private static String first(Set<String> types) { return BuilderPool.both(types.iterator().next()).get(0); }
    private static String article(String t) { return t.matches("[AEIOU].*") ? "an " : "a "; }
    private static void add(List<String> to, List<Say> from, String text, int most) {
        for (Say y : from) if (most > 0 && y.kind() == ' ' && !to.contains(y.words()) && y.fits(text)) { to.add(y.words()); most--; }
    }

    private static final Pattern TAPS = p("(?:^|\\n|, )\\{T\\}[^\\n:]*:"), UNTAPS = p("untap (?:another |up to \\w+ )?target (?:creature|permanent|legendary|nonland|artifact or creature|artifact, creature)|untap (?:that|enchanted|equipped) creature|untap (?:all|each) (?:other )?(?:creatures?|nonland permanents|permanents)|tap or untap target (?:creature|permanent|artifact, creature)"),
            READY = p("creatures you control have[^.\\n]*haste|(?:equipped|enchanted) creature[^.\\n]*haste|as though [^.\\n]*haste");
    /** A commander that has to tap for its ability: what lets it do so twice, or at once. */
    private static String untaps(DeckBuilder.State s, String text) {
        if (!TAPS.matcher(s.wants.text).find()) return null;
        return UNTAPS.matcher(text).find() ? "Untaps " + s.cmdName() + ", to use the ability twice" : READY.matcher(text).find() ? "Lets " + s.cmdName() + " use the ability right away" : null;
    }

    static final int OFTEN = 6;

    /** The reasons of a whole deck: the best line for each card, but not the same one over and over when the card has another good one. */
    static Map<Integer, String> deck(DeckBuilder.State s, List<BuilderPool.Card> cards) {
        Map<Integer, String> out = new LinkedHashMap<>();
        Map<String, Integer> used = new HashMap<>();
        List<BuilderPool.Card> order = new ArrayList<>(cards);
        // what the commander does with a card goes to the big ones first: "bring it back" means most for them
        Map<Integer, Integer> first = new HashMap<>();
        for (BuilderPool.Card c : cards) first.put(c.id, c.land() || !of(s, c).get(0).words().startsWith(s.cmdName()) ? 0 : -1 - c.cost());
        order.sort(Comparator.comparing(c -> first.get(c.id)));
        for (BuilderPool.Card c : order) {
            if (c.land()) continue;
            Reason best = null;
            for (Reason r : of(s, c)) if (r.about() && used.getOrDefault(plain(r.words()), 0) < OFTEN) { best = r; break; }
            if (best == null) best = of(s, c).get(0);
            used.merge(plain(best.words()), 1, Integer::sum);
            out.put(c.id, best.words() + ".");
        }
        return out;
    }
    private static String plain(String w) { return w.replaceFirst("; .*", ""); }
}
