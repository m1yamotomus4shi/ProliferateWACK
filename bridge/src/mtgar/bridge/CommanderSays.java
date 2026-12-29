package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One plain sentence about a commander, read from its own rules text: what it DOES ("Makes Goblin tokens and gives your team haste").
 * This is only for reading. What cards the builder looks for is BuilderPool.Feature's work; those patterns are wide on purpose
 * (a commander that says "tap" wants untappers) and made odd sentences ("Krenko wants to be tapped").
 *
 * The rules are tried from the most telling to the most ordinary; the first two of different groups are the sentence.
 */
final class CommanderSays {
    private CommanderSays() {}

    /** group: two rules of one group never stand in the same sentence. A "$1" in the words is the pattern's first group. */
    private record Rule(String group, String says, Pattern text) {}

    private static Rule r(String group, String says, String re) { return new Rule(group, says, Pattern.compile(re, Pattern.CASE_INSENSITIVE | Pattern.MULTILINE)); }

    private static final String TEAM = "(?:creatures|permanents|\\w+s) you control";
    private static final String OPP = "(?:each|an|target|that|one or more|your) (?:opponents?|players?)";

    private static final List<Rule> RULES = List.of(
            // ---- things a deck is built around
            r("turns", "takes extra turns", "(?<!that player )(?<!opponent )(?<!the chosen player )\\btakes? (?:an|two|three) extra turns?|extra turns? after"),
            r("win", "can win the game on the spot", "you win the game|loses? the game(?! .*instead)"),
            r("combat", "gives you extra attacks", "additional combat phase"),
            r("poison", "wins with poison", "poison counter|\\binfect\\b|\\btoxic \\d|\\bcorrupted\\b"),
            r("twice", "makes effects happen twice", "triggers? (?:an additional time|twice)"),
            r("tokens", "multiplies the tokens you make", "tokens? would be created|would create (?:one or more|a) [^.]*tokens?"),
            r("counters", "puts extra counters on everything", "counters? (?:on [^.]* )?would be put|would (?:put|get) (?:one or more|a) [^.]*counters?"),
            r("damage", "makes your damage bigger", "would deal [^.]*damage[^.]*(?:double|triple|twice|plus)|deals? (?:double|triple) that damage|sources? you control would deal|double all damage"),
            r("goad", "makes opponents attack each other", "\\bgoad|attacks? [^.]*(?:other than you|one of your opponents)|creatures? (?:your opponents|that player|target player|target opponent) controls? attacks?[^.]*if able"),
            r("theydraw", "punishes opponents for drawing cards", "whenever (?:an opponent|a player|each opponent) draws|opponents? [^.]*draws? [^.]*(?:lose|damage)"),
            r("theycast", "pays you when opponents cast spells", "whenever (?:an opponent|one of your opponents) casts"),
            r("quiet", "keeps opponents quiet on your turn", "opponents can't cast spells during your turn|during your turn, [^.]*opponents can't"),
            r("monarch", "makes you the monarch", "\\bmonarch\\b"),
            r("dungeon", "goes into dungeons", "\\bventure\\b|\\binitiative\\b"),
            r("ring", "is tempted by the Ring", "the ring tempts"),
            r("energy", "collects energy", "\\{E\\}"),
            r("coins", "flips coins", "flips? (?:a|two|three|x|that many) coins?|coin flip"),
            r("dice", "rolls dice", "\\brolls? (?:a|two|one|x|that many)[^.]*(?:d\\d|dice|die)\\b"),
            r("vote", "makes the table vote", "\\bvotes?\\b"),
            r("mutate", "mutates creatures", "\\bmutate"),
            r("morph", "plays creatures face down", "\\bface[- ]down\\b|\\bmorph\\b|\\bmanifest|\\bdisguise\\b|\\bcloak\\b"),
            r("saga", "tells Sagas", "\\bsagas?\\b|\\blore counters?\\b"),
            r("snow", "likes snow cards", "\\bsnow (?:lands?|permanents?|creatures?|spells?|mana)"),
            r("shrine", "gathers Shrines", "\\bshrines?\\b"),
            r("gate", "likes Gates", "\\bgates? you control|\\bgates?\\b [^.]*enters"),
            r("room", "unlocks Rooms", "\\brooms?\\b"),
            r("crime", "rewards you for committing crimes", "commit(?:s|ted)? a crime"),
            r("explore", "explores", "\\bexplores?\\b"),
            r("adventure", "likes Adventures", "\\badventures?\\b"),
            r("kick", "likes kicked spells", "\\bkicked\\b|\\bkicker\\b (?:cost|abilit)"),
            r("cascade", "gives you free spells with cascade", "\\bcascade\\b"),
            r("discover", "gives you free spells", "\\bdiscover (?:\\d|x)"),
            r("party", "gathers a party", "\\bparty\\b"),
            r("outlaws", "leads outlaws", "\\boutlaws?\\b"),
            r("modified", "likes creatures with counters, Equipment or Auras", "\\bmodified\\b"),
            r("exp", "collects experience", "experience counter"),
            r("suspend", "plays with time counters", "\\btime counters?\\b|\\bsuspend(?:ed)?\\b"),
            r("cycling", "rewards cycling", "\\bcycl(?:e|ing)\\b"),
            r("xspell", "likes spells with X in the cost", "\\{X\\} in (?:its|their)|with \\{X\\}"),
            r("walkers", "works with planeswalkers", "loyalty (?:abilit|counter)|planeswalker spells?|planeswalkers? you control (?:have|has|enters?|gets?)|whenever [^.]*planeswalkers? [^.]*enters?"),
            r("walls", "fights with toughness instead of power", "toughness rather than|damage equal to [^.]*toughness"),
            r("walls", "leads creatures with defender", "\\bdefenders?\\b"),
            r("legends", "leads other legends", "(?<!non)legendary (?:creatures?|permanents?) (?:you control|spells?)|(?<!non)legendary (?:spells?|creature cards?|cards?)|another legendary"),
            r("historic", "likes artifacts, legends and Sagas", "\\bhistoric\\b"),
            r("colours", "likes cards of several colors", "\\bmulticolored\\b"),
            r("colourless", "likes colorless cards", "\\bcolorless (?:spells?|creatures? (?!tokens?)|cards?|permanents?)"),
            r("mill", "empties opponents' libraries", OPP + "(?: \\w+)? mills?\\b"),
            r("steal", "takes over an opponent's turn", "gain control of target (?:opponent|player)|you control (?:target|that) (?:opponent|player)"),
            r("steal", "takes control of opponents' cards", "(?<!opponent )(?<!player )\\bgain control of (?!this)"),
            r("steal", "lets you play opponents' cards", "you don't own|exiles? the top [^.]*(?:opponent|player)'?s?'? librar|exile target [^.]*card[^.]*(?:opponent|a) graveyard[^.]*\\. you may cast"),
            r("copy", "makes copies of your creatures", "(?:token that's|tokens that are) (?:a )?(?:cop(?:y|ies))"),
            r("copy", "turns into a copy of another creature", "(?:enter|becomes?|enters) (?:the battlefield )?(?:as )?a copy of|as a copy of"),
            r("copy", "copies spells", "\\bcop(?:y|ies) (?:that|target|the|it|each)[^.]*(?:spell|instant|sorcery)|whenever you cast[^.]*,[^.]*\\bcopy (?:it|that)"),
            r("copy", "copies abilities", "\\bcopy (?:that|target)[^.]*abilit"),
            // ---- lands and mana
            r("lands", "lets you play extra lands", "additional lands?|any number of lands"),
            r("lands", "rewards you for every land you play", "\\blandfall\\b|whenever (?:a|one or more|another) lands? [^.]*enters?|whenever you play a land"),
            r("landgrave", "pays you when lands go to your graveyard", "land cards? (?:is|are)? ?put into your graveyard|lands? you control (?:is|are) put into a graveyard"),
            r("graveplay", "plays cards from your graveyard", "(?:play|cast)[^.]* from (?:your|a|among [^.]*) graveyard|cards? in your graveyard (?:has|have|gains?)|\\bescape\\b"),
            r("raise", "brings lands back from the graveyard", "(?:return|put)s? [^.]*land cards?[^.]*graveyard[^.]*(?:to|onto) the battlefield"),
            r("remove", "makes creatures leave and come back for their effects", "exile (?!this creature|the top)[^.\\n]*(?:creature|permanent|artifact)s?[^\\n]{0,110}?\\breturns? (?:it|that card|those cards|them|the exiled cards?)[^.]* to the battlefield"),
            r("raise", "brings creatures back from the graveyard", "(?:return|put)s? [^.]*(?:card|creature)s?[^.]*(?:from (?:your|a|their|any|each|an opponent's) graveyards?|milled this way)[^.]* (?:to|onto) the battlefield|return (?:it|that card|them) to the battlefield under your control"),
            r("raise", "gets cards back from your graveyard", "return[^.]*(?:from|in) your graveyard to your hand|return [^.]*card[^.]*graveyard[^.]*hand"),
            // ---- what it asks you to do
            r("spells", "rewards you for casting instants and sorceries", "whenever you cast (?:or copy )?(?:a|an|your (?:first|second)|your next)?[^.]*(?:instant|sorcery)|magecraft|instants? (?:and|or) sorcer(?:y|ies) (?:spells? (?:you|from)|cards?)"),
            r("spells", "rewards you for casting noncreature spells", "whenever you cast (?:a|your (?:first|second)) noncreature"),
            r("creatures", "rewards you for casting creatures", "whenever you cast (?:a|an|another|your first|your second)[^.]*\\bcreature spell"),
            r("cheap", "makes your creatures cheaper", "creature spells you cast [^.]*cost [^.]*less"),
            r("big", "gets cheaper the stronger your creatures are", "this spell costs \\{X\\} less[^.]*power"),
            r("cheap", "makes your spells cheaper", "(?<!this )spells? (?:you cast|of the chosen)[^.]*costs? [^.]*less|\\bhave (?:convoke|improvise|miracle|affinity)|rather than pay (?:the|its|their) mana cost"),
            r("artifacts", "gets more out of artifacts", "artifacts? you control|artifact spells?|whenever [^.]*\\bartifacts? [^.]*(?:enters?|graveyard)|(?:for each|number of|affinity for) artifacts?|sacrifice an? (?:\\w+ )?artifact(?!,)|artifact cards?"),
            r("enchant", "gets more out of enchantments", "enchantments? you control|enchantment spells?|constellation|whenever [^.]*\\benchantments? [^.]*(?:enters?|graveyard)|(?:for each|number of) enchantments?|enchantment cards?"),
            r("theydiscard", "makes opponents discard", OPP + " (?:\\w+ )?discards?|discards? (?:a|two|their|that) (?:cards?|hand)[^.]*(?:at random|unless)"),
            r("gainlife", "rewards you for gaining life", "whenever you gain|gained [^.]*life|life you gained|if you would gain life"),
            r("draws", "rewards you for drawing cards", "whenever you draw|cards? you(?:'ve| have) drawn|(?:second|third) card (?:each|you)|number of cards in your hand"),
            r("theysac", "makes opponents sacrifice", "(?<!whenever a )(?<!whenever an )\\b(?:opponent|player|controller)s? (?:\\w+ )?sacrifices?"),
            r("drain", "makes opponents lose life", OPP + " (?:\\w+ )?loses? (?!the game)[^.]*life|they lose [^.]*life|loses? (?:that much|half|\\d|x) life"),
            r("deaths", "rewards you when creatures die", "whenever (?!this creature dies)[^.]*\\b(?:dies|die)\\b|died this turn"),
            r("sac", "rewards you for sacrificing creatures", "(?:^|[,:.] |may |cost, |— ?)sacrifice (?:a|an|another|one or more|x|two|three|any number of)(?: other)?(?: \\w+){0,2} ?(?:creatures?|permanents?|[a-z]+s?)(?=[:,. ])(?<!artifact)(?<!land)(?<!lands)(?<!token)(?<!treasure)(?<!food)(?<!clue)|\\bexploit\\b|\\bdevour\\b|whenever (?:you|a player) sacrifices? (?:a|another) (?:creature|permanent)"),
            r("paylife", "trades your life for power", "pays? (?:\\d+|x|any amount of) life|whenever you lose life|pay life"),
            r("discard", "rewards you for discarding cards", "whenever you discard|discard (?:a|two|one or more|your|x|any number of)[^.:\\n]*:|\\bmadness\\b|you may discard"),
            r("tokens", "makes $1 tokens", "(?<!controller )(?<!opponent )(?<!player )(?<!each )\\bcreates? (?![^.]*that's a copy)[^.]*?((?:(?-i:[A-Z])[\\w'-]+ ){1,2})(?:artifact |enchantment |land )*creature tokens?"),
            r("tokens", "makes creature tokens", "(?<!controller )(?<!opponent )(?<!player )\\bcreates? [^.]*creature tokens?|\\bpopulate\\b|\\bincubate\\b|\\bfabricate\\b|\\bamass"),
            r("tokens", "makes your tokens better", "tokens you control"),
            r("treasure", "makes Treasure", "(?<!controller )(?<!opponent )(?<!that player )creates? [^.]*treasure"),
            r("food", "makes Food", "creates? [^.]*\\bfood\\b|\\bfoods? you control"),
            r("clue", "finds Clues", "\\binvestigate|creates? [^.]*\\bclue\\b"),
            r("blood", "makes Blood", "creates? [^.]*\\bblood\\b"),
            r("enters", "rewards you for every creature that enters", "whenever (?:a|an|another|one or more|this creature or another)(?![^.,]*\\b(?:lands?|artifacts?|enchantments?)\\b)[^.,]*(?:creatures?|permanents?|\\w+s?)[^.,]* enters?"),
            r("minus", "shrinks creatures with -1/-1 counters", "-1/-1 counter"),
            r("prolif", "adds to every counter you have", "\\bproliferate"),
            r("abil", "makes creatures cheat death", "\\bundying\\b|\\bpersist\\b"),
            r("grow", "makes your creatures grow", "put [^.]*\\+1/\\+1 counters? on (?:another|target|each|up to|one or more|it\\b|that|them|a creature|those|any)|(?:creatures?|it|\\w+) [^.]*enters? with [^.]*additional \\+1/\\+1|\\+1/\\+1 counters? (?:among|from among)|distribute|\\bmentor\\b|\\btraining\\b|\\bsupport \\d|\\bbolster\\b"),
            r("hit", "pays you for hitting a player", "whenever [^.]*deals? combat damage to (?:a player|an opponent|one or more|one of)|\\bninjutsu\\b"),
            r("pump", "makes your whole team stronger", "creatures you control (?:get|have base) |(?:other|attacking) [^.]*creatures [^.]*get \\+|each (?:other )?creature you control gets|other \\w+s? (?:creatures )?you control get \\+|\\bbattle cry\\b|double the power of each"),
            r("weak", "weakens every opponent's creatures", "creatures (?:your opponents control|you don't control)[^.]* (?:get -|have base (?:power|toughness))"),
            r("give", "makes your team impossible to destroy", TEAM + "(?: [^.]*)? (?:have|gain) [^.\\n]*indestructible"),
            r("give", "protects your team from spells", TEAM + "(?: [^.]*)? (?:have|gain) [^.\\n]*(?:hexproof|shroud|ward)|you [^.]*have hexproof"),
            r("give", "gives your team $1", "(?:creatures|\\w+s) you control(?: [^.\\n]*?)? (?:have|gain) (flying|haste|trample|double strike|first strike|vigilance|lifelink|deathtouch|menace|riot)"),
            r("give", "gives another creature $1", "(?:another )?target [^.]*(?:creature|\\w+) [^.\\n]*(?:gains?|has) (flying|haste|trample|double strike|first strike|vigilance|lifelink|deathtouch|menace|hexproof|indestructible)"),
            r("big", "likes big creatures", "power (?:4|5|6|7) or greater|(?:greatest|highest|total) power|greater power|power among"),
            r("small", "likes small creatures", "power (?:1|2|3) or less|power less than|mana value (?:1|2|3) or less"),
            r("flyers", "leads flying creatures", "creatures? (?:cards? |spells? |you control )?with flying"),
            r("topdeck", "plays cards from the top of your library", "(?:play|cast)[^.]*(?:from )?the top [^.]*(?:of|card) (?:of )?your library|(?:exiles?|reveals?) (?:the top|cards? from the top)[^.]*your library[\\s\\S]{0,120}(?:play|cast)"),
            r("costly", "rewards you for expensive spells", "mana value (?:4|5|6|7|8) or greater|(?:greatest|highest) mana value"),
            r("cheat", "puts cards straight from your hand onto the battlefield", "from (?:your|their) hand (?:onto|to) the battlefield|from your hand[^.]*onto the battlefield"),
            r("cheat", "gives you spells for free", "without paying"),
            r("fetch", "finds more lands", "search(?:es)? your library for [^.]*(?:\\blands?\\b|forest|plains|island|swamp|mountain)|put (?:a|that|all|any number of|those|up to \\w+) [^.]*land cards?[^.]*onto the battlefield"),
            r("fetch", "finds the card you need", "search(?:es)? your library for"),
            r("mana", "makes extra mana", "\\badds? (?:\\{|one mana|two mana|three mana|x mana|that much|an amount|an additional|twice|\\w+ mana)|don't lose (?:this|unspent) mana"),
            r("untap", "untaps your cards for another use", "(?<!doesn't )(?<!don't )\\buntap (?:target|all|each|another|up to|that|those|two|it\\b|one)"),
            // ---- what it does by itself
            r("burn", "deals damage without attacking", "deals? [^.]*damage divided|deals? [^.]*damage[^.]* to (?!a player,|a player\\b[^.]*,)(?:any |each |up to |target |that |another |one |a |its |them|the |player)"),
            r("counterspell", "stops opponents' spells", "counter (?:target|that) [^.]*(?:spell|abilit)|counter (?:it|that spell)"),
            r("tax", "slows opponents down", "costs? \\{\\w\\} more|opponents?[^.]* can't|players? can't|can't (?:be activated|untap|search|attack you)|can cast spells only|enters? tapped(?= )[^.]*opponent|opponents control enter|doesn't untap|don't untap"),
            r("remove", "gets rid of opponents' cards", "\\bdestroys? (?:target|up to|all|each|that|an|any|it\\b)|exiles? (?:up to \\w+ |two |three |x )?(?:other |another )?targets? (?!card)[^.]*(?:creature|permanent|artifact|enchantment|nonland)|gets? -(?:\\d|x)/-|\\bfights?\\b"),
            r("bounce", "sends cards back to their owners' hands", "return (?:up to \\w+ )?(?:another )?(?:target|each|all|that)[^.]*to (?:its|their) owners?'?s?'? hands?"),
            r("tap", "taps opponents' creatures down", "\\btap (?:up to \\w+ )?(?:target|all|each|another target)|\\bstun counter|\\bdetain\\b"),
            r("dig", "draws you cards", "(?:^|you |may |then |and |, |: |\\. |— ?)draws? (?:a card|two|three|four|five|seven|x|that many|cards?|another|an additional)"),
            r("dig", "finds you good cards", "look at the top|reveal the top|\\bscry\\b|\\bsurveil\\b|\\bconnives?\\b|put (?:it|that card|one of them|them|those cards) into your hand"),
            r("everyone", "gives the whole table something", "each (?:player|opponent) (?:may|draws|gains|creates)|players (?:have|may)|each player's draw step"),
            r("gain", "gains you life", "\\bgains? [^.]*\\blife\\b"),
            r("gravehate", "shuts down graveyards", "exiles? [^.]*(?:cards?|all)[^.]* from (?:a|target|all|each)[^.]*graveyard|exile (?:target|all|each|that) (?:player's|opponent's|opponents'|graveyards?)[^.]*"),
            r("fillgrave", "fills your graveyard", "\\bmills? |into your graveyard"),
            r("gravecount", "counts what lies in the graveyard", "cards? (?:in|among cards in) (?:your|all|each|their)[^.]*graveyards?"),
            r("attack", "gets stronger when it attacks", "whenever this creature attacks[^.]*(?:gets?|gains?|double|counter)"),
            r("attack", "rewards you for attacking", "whenever [^.]*\\battacks?\\b|\\battacking\\b|\\bmyriad\\b|\\bexalted\\b|\\bmobilize\\b|\\bmelee\\b"),
            r("grow", "grows bigger as the game goes on", "\\+1/\\+1 counters?|gets? \\+(?:\\d|x)/\\+(?:\\d|x)|power (?:and toughness )?(?:is|are) (?:each )?equal"),
            r("evade", "is hard to block", "can't be blocked|\\w+walk\\b|blocked (?:except|by more)"),
            r("tough", "is hard to get rid of", "protection from|\\bhexproof\\b|\\bindestructible\\b|\\bward\\b|\\bshroud\\b|return (?:this creature|it) |regenerate|shuffle [^.]*into [^.]*library|prevent"),
            r("block", "makes blocking hard for the others", "can't block|\\bblocks?\\b|\\bbanding\\b"),
            r("abilities", "makes the most of abilities", "activated abilit|loses? all abilities|abilities of "),
            r("flash", "lets you play on opponents' turns", "(?:had|has|have) flash"),
            r("elements", "bends the elements", "(?:air|water|earth|fire)bend"),
            r("hand", "keeps a full hand of cards", "no maximum hand size"),
            r("landother", "gets more out of your lands", "\\blands?\\b|\\bforests?\\b|\\bislands?\\b|\\bswamps?\\b|\\bmountains?\\b|\\bplains\\b"),
            r("attackall", "changes how combat goes", "\\battacks?\\b|\\bcombat\\b"));

    /** Said only when there is nothing better to say. */
    private static final Set<String> FILLERS = Set.of("attackall", "landother", "abilities", "block", "hand", "gravecount");
    private static final Set<String> KEYWORDS = Set.of("flying", "trample", "haste", "vigilance", "lifelink", "deathtouch", "menace", "first strike", "double strike", "indestructible", "hexproof", "reach");
    private static final Pattern SUIT = Pattern.compile("\\b(equipments?|equipped|auras?|enchanted (?:creature|permanent)|vehicles?|crews?)\\b", Pattern.CASE_INSENSITIVE);

    /** text = BuilderPool.own(rules), helps = the creature types its text names ("Goblins"), or null. */
    static String sentence(String text, String oracle, String helps, String power, String toughness) {
        List<String> parts = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        if (helps != null) parts.add("helps " + helps);
        String suits = suits(text);
        for (Rule x : RULES) {
            if (parts.size() >= 2) break;
            if (seen.contains(x.group()) || !parts.isEmpty() && FILLERS.contains(x.group())) continue;
            if (suits != null && (x.group().equals("artifacts") || x.group().equals("enchant") || x.group().equals("spells"))) { parts.add(suits); suits = null; if (parts.size() >= 2) break; }
            Matcher m = x.text().matcher(text);
            if (!m.find()) continue;
            String s = x.says();
            if (s.contains("$1")) {
                String g = m.group(1).trim();
                if (x.group().equals("tokens") && helps != null && helps.contains(g.length() > 4 ? g.substring(0, 4) : g)) g = "more of them";
                s = g.equals("more of them") ? "makes more of them" : s.replace("$1", x.group().equals("tokens") ? g : g.toLowerCase(java.util.Locale.ROOT));
            }
            parts.add(s);
            seen.add(x.group());
            if (s.startsWith("makes creatures leave")) seen.add("raise");   // the coming back is the same thing
        }
        if (parts.isEmpty()) return plain(oracle, power, toughness);
        if (parts.size() == 2) for (String same : List.of("rewards you ", "makes opponents ")) if (parts.get(0).startsWith(same) && parts.get(1).startsWith(same)) parts.set(1, parts.get(1).substring(same.length()));
        String s = String.join(" and ", parts);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1) + ".";
    }

    /** "likes Equipment and Auras", or null when its text names none of them as something it wants. */
    private static String suits(String text) {
        boolean e = false, a = false, v = false;
        Matcher m = SUIT.matcher(text);
        while (m.find()) {
            String w = m.group(1).toLowerCase(java.util.Locale.ROOT);
            if (w.startsWith("equip")) e = true; else if (w.startsWith("aura") || w.startsWith("ench")) a = true; else v = true;
        }
        List<String> l = new ArrayList<>();
        if (a) l.add("Auras");
        if (e) l.add("Equipment");
        if (v) l.add("Vehicles");
        return l.isEmpty() ? null : "likes " + (l.size() == 3 ? "Auras, Equipment and Vehicles" : String.join(" and ", l));
    }

    /** No text to speak of: say what stands on the table ("A 6/5 fighter with flying and haste"). */
    private static String plain(String oracle, String power, String toughness) {
        List<String> k = new ArrayList<>();
        String low = oracle.replaceAll("\\([^)]*\\)", "").toLowerCase(java.util.Locale.ROOT);
        for (String w : new java.util.TreeSet<>(KEYWORDS)) if (k.size() < 3 && Pattern.compile("(?m)(?:^|, )" + w + "\\b").matcher(low).find()) k.add(w);
        String size = power + "/" + toughness;
        String s = (size.startsWith("8") || size.startsWith("11/") || size.startsWith("18/") ? "An " : "A ") + size + " fighter";
        if (!k.isEmpty()) s += " with " + (k.size() == 1 ? k.get(0) : String.join(", ", k.subList(0, k.size() - 1)) + " and " + k.get(k.size() - 1));
        return s + ". The deck around it does the rest.";
    }
}
