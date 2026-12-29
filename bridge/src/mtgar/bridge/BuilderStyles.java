// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Deck Builder: the plans it knows. The Deck Lab's styles (OptimizerStyles, unchanged) and the ones players build that were missing there:
 * poison, discard, wheels, attack triggers, cards from exile, Auras ... Each says what a commander's text looks like that wants it (cmd), which
 * cards belong to it (card), and which two halves such a deck needs (the payoffs, and what sets them off).
 */
final class BuilderStyles {
    private BuilderStyles() {}

    /** One half of a plan: what it is called, which cards are it, how many the deck wants. */
    record Half(String label, Pattern cards, int min) {}
    record Extra(OptimizerStyles.Style style, String how, List<Half> halves) {}

    private static final Map<String, Extra> EXTRA = new LinkedHashMap<>();
    private static Pattern p(String s) { return Pattern.compile(s, Pattern.CASE_INSENSITIVE); }

    /** bands = the slot numbers of a Deck Lab style that plays alike; share = the part of the deck that is on plan. */
    private static void x(String id, String label, String blurb, String how, String bands, double share, String cmd, String card, Half... halves) {
        OptimizerStyles.Style b = OptimizerStyles.byId(bands);
        EXTRA.put(id, new Extra(new OptimizerStyles.Style(id, label, blurb, "", p(cmd), p(card), Set.of(), b.draw(), b.ramp(), b.interaction(), b.wipes(), b.protection(), b.landsLo(), b.landsHi(), b.curveTarget(), share), how, List.of(halves)));
    }
    private static Half half(String label, int min, String cards) { return new Half(label, p(cards), min); }

    private static final String DRAIN = "(?:each|target|that|an|defending) (?:opponent|player)s?[^.\\n]{0,40} loses? (?:\\d+|x|half|that much|life|twice)[^.\\n]*|opponents? each lose|\\bextort\\b",
            BACK = "(?:return|put) (?!~)[^.\\n]*(?:from your graveyard|cards? in your graveyard)[^.\\n]*(?:to your hand|onto the battlefield|to the battlefield|on top of your library)|(?:return|put) (?:it|that card|them|those cards) from your graveyard|(?:cast|play) (?!this card|it )[^.\\n]*(?:spells?|cards?|lands?) from your graveyard",
            HATE = "exile (?:(?:all|each|any number of|up to (?:\\w+)|target|a|one or more|\\w+)(?: other)?(?: target)? )?(?:\\w+ )?cards? (?:from|in) (?:a|all|target|an opponent's|each opponent's|that player's|any|a single|defending player's|their|graveyards)[^.\\n]*|exile (?:all graveyards|(?:target|each|that) (?:player|opponent)'s graveyard|(?:all )?opponents' graveyards|their graveyard)|would (?:be put into|go to) (?:a|an opponent's|their) graveyard[^.\\n]*exile|cards? in graveyards? can't|can't (?:cast|play) [^.\\n]*from graveyards?|graveyards?[^.\\n]*can't be the targets?|creature cards? (?:in|from) graveyards?[^.\\n]*can't";

    static {
        x("poison", "Poison", "Give opponents poison counters, then proliferate them to ten.", "Get one poison counter on everybody early, then add more with every proliferate: ten counters knock a player out, whatever his life is.", "counters", 0.4,
                "\\bpoison(?:ed)?\\b|\\binfect\\b|\\btoxic\\b|\\bcorrupted\\b", "\\bpoison(?:ed)?\\b|\\binfect\\b|\\btoxic\\b|\\bproliferates?\\b|\\bcorrupted\\b",
                half("cards that give poison", 16, "\\binfect\\b|\\btoxic\\b|gets? [^.]*poison counter"), half("ways to proliferate", 10, "\\bproliferates?\\b"));
        x("discard", "Discard", "Throw your own cards away on purpose and get paid for it.", "Discard cards on purpose: each one is a creature, a card or damage for you, and what lies in the graveyard isn't lost.", "reanimator", 0.3,
                "whenever you discard|whenever you cycle or discard|\\bmadness\\b|(?:^|\\n|, )discard (?:a|two|x|your)[^.:\\n]*:|you(?:'ve| have)? discarded",
                "(?:then|may|,|\\.|:|^|\\n)\\s*discards? (?:a|two|three|your|that|up to|x)\\b|draw [^.]*discard|whenever you (?:cycle or )?discard|\\bmadness\\b|\\bconnives?\\b|you(?:'ve| have)? discarded|\\bcycling\\b",
                half("ways to discard", 16, "(?:then|may|,|\\.|:|^|\\n)\\s*discards? (?:a|two|three|your|up to|x)\\b(?! (?:permanent|creature) you)|draw [^.]*(?:then |and )discard|\\bconnives?\\b|discards? (?:their|your) hand"), half("cards that pay you for discarding", 7, "whenever (?:you|a player) (?:cycles? or )?discards?|\\bmadness\\b|you(?:'ve| have)? discarded"));
        x("handattack", "Hand attack", "Make opponents discard and sacrifice, and profit from it.", "Empty the others' hands and boards a little every turn, and turn each card they lose into something for you.", "aristocrats", 0.35,
                "(?:opponent|player)s?[^.]*\\bdiscards?\\b|opponents?[^.]*\\bsacrifices?\\b|cards? in (?:their|that player's) hand", "(?:each|target|an|that) (?:opponent|player)s?[^.]*\\bdiscards?\\b|(?:each|target) (?:opponent|player)s? sacrifices?|each other player sacrifices",
                half("cards that make the others discard", 14, "(?:each|target|that) (?:opponent|player)s?[^.]*\\bdiscards?\\b"), half("cards that make them sacrifice", 8, "(?:each|target|that) (?:other |opponent|player)[^.]*\\bsacrifices?\\b"));
        x("wheels", "Everybody draws", "Make the whole table draw and punish it.", "Make everybody draw far too many cards; your punishers turn each one into damage.", "spellslinger", 0.28,
                "whenever (?:an opponent|a player|each opponent|one or more opponents)[^.]*\\bdraws?\\b|each player's draw step|opponents? draws?", "each (?:other )?player (?:discards (?:their|his or her) hand|draws|may draw)|whenever (?:an opponent|a player)[^.]*draws|each player's draw step|discards? (?:their|your) hand[^.]*draws?|target player draws|each opponent draws",
                half("cards that make everybody draw", 14, "each (?:other )?player[^.]*\\bdraws?\\b|each player's draw step|that player draws|each opponent draws|each player discards"), half("cards that punish drawing", 8, "whenever (?:an opponent|a player)[^.]*(?:draws|discards)|for each card in (?:that player's|their) hand"));
        x("draw", "Card draw", "Draw more cards than anybody and get paid for each one.", "Draw extra cards on every turn; your payoffs turn each one into counters, creatures or damage.", "spellslinger", 0.4,
                "whenever you draw|(?:second|third) card (?:you draw )?each turn|number of cards in your hand|cards? you've drawn", "whenever you draw|\\bdraws? (?:a card|two|three|four|x|that many|cards)|cards in your hand|no maximum hand size",
                half("cards that pay you for drawing", 9, "whenever you draw|second card|number of cards in your hand|cards you've drawn"));
        x("attack", "Attack triggers", "Creatures that do something each time they attack, and extra attacks.", "Attack every turn with creatures that pay you just for attacking, and look for a second attack phase to end it.", "tokens", 0.35,
                "whenever (?!this creature)[^.\\n]*\\battacks?\\b|creatures? attacking causes|additional combat phase|whenever you attack|untap all attacking|attacking creatures you control", "whenever [^.\\n]*\\battacks?\\b|additional combat phase|creature attacking causes|attacking creatures? (?:you control )?(?:get|gain|have)|\\bmyriad\\b|\\bmobilize\\b|\\bbattle cry\\b|\\bannihilator\\b|creatures you control have haste",
                half("attack triggers", 20, "whenever [^.\\n]*\\battacks?\\b|\\bmyriad\\b|\\bmobilize\\b|\\bbattle cry\\b"), half("extra attacks", 5, "additional combat phase|untap all (?:attacking )?creatures|nonland permanents? you control[^.]*untap|untap all lands you control"), half("ways to attack safely", 5, "creatures you control (?:have|gain)[^.]*(?:haste|menace|flying|indestructible|first strike|double strike|trample)|attacking creatures[^.]*(?:have|gain|get)"));
        x("exile", "Cards from exile", "Play cards from exile and get paid for it.", "Exile cards from the top of your library and play them from there: it is a second hand, and your payoffs count every one.", "spellslinger", 0.3,
                "(?:play|cast)[^.]*from exile|exile the top[\\s\\S]{0,130}you may (?:play|cast)|from anywhere other than your hand", "exile the top[\\s\\S]{0,160}(?:play|cast)|from exile|\\bplot\\b|\\bforetell\\b|\\bcascade\\b|\\bdiscover\\b|\\bon an adventure\\b|from anywhere other than your hand",
                half("cards that let you play from exile", 16, "exile the top[\\s\\S]{0,160}you may (?:play|cast)|\\bplot\\b|\\bforetell\\b|\\bcascade\\b|\\bdiscover\\b"), half("payoffs for it", 6, "whenever you (?:play|cast)[^.]*(?:exile|other than your hand)|spells? you cast from exile"));
        x("graveyard", "Graveyard", "Fill your graveyard and play from it as if it were your hand.", "Fill your graveyard early and play from it every turn: removal barely hurts you, and the same good cards come back again and again.", "reanimator", 0.35,
                "(?:cast|play|activate)[^.]*from (?:your|a|any) graveyard|cards? [^.]*from your graveyard to your hand|\\bmills?\\b(?! [^.]*opponent)|leaves? your graveyard|cards? in your graveyard|\\bdredge\\b|choose target [^.]*card in your graveyard",
                "you mill|\\bmills? (?:a|two|three|four|five|x)|surveil|into your graveyard|from your graveyard|cards? in your graveyard|\\bescape\\b|\\bflashback\\b|\\bunearth\\b|\\bdredge\\b|\\bembalm\\b|\\beternalize\\b",
                half("ways to fill the graveyard", 13, "you mill|\\bmills? (?:a|two|three|four|five|six|x)|surveil|into your graveyard|then discard|\\bdredge\\b"), half("cards that use the graveyard", 13, "(?:cast|play|return|put)[^.]*(?:from|in) your graveyard|cards? in your graveyard|\\bescape\\b|\\bflashback\\b|\\bunearth\\b"), half("cards that put themselves there", 8, "sacrifice this (?:creature|artifact|enchantment|permanent)"));
        x("auras", "Auras", "Put Auras on one creature and draw cards for it.", "Put Aura after Aura on one well protected creature: each one makes it bigger, and many draw you a card.", "voltron", 0.45,
                "\\bauras?\\b|enchanted creature", "^[^\\n]*\\baura\\b|\\bauras?\\b|enchanted creatures?|whenever you cast an enchantment|hexproof",
                half("Auras for your own creature", 22, "^[^\\n]*\\baura\\b[\\s\\S]*enchanted creature (?:gets \\+|has|can't be blocked)|umbra armor|totem armor"), half("payoffs for Auras", 9, "whenever [^.]*\\b(?:aura|enchantment|enchanted)\\b|aura (?:card|spell)|\\bauras? you control|for each (?:aura|enchantment)"));
        x("big", "Big creatures", "Creatures with huge power, and cards that count it.", "Get mana early, land one creature with huge power after another, and draw cards or attack for as much as they are big.", "landfall", 0.35,
                "power (?:4|5|6|7) or greater|total power|greatest power|power among|equal to (?:its|that creature's) power", "#big|power (?:4|5|6|7) or greater|(?:total|greatest) power|power among|equal to (?:its|that creature's) power",
                half("big creatures", 18, "^[^\\n]*creature[\\s\\S]*#big"), half("payoffs for power", 8, "power (?:4|5) or greater|(?:total|greatest) power|power among|equal to (?:its|that creature's) power|\\btrample\\b[^\\n]*creatures you control|creatures you control[^.]*trample"));
        x("cheat", "Big things for free", "Put huge creatures onto the battlefield without paying for them.", "Keep the biggest creatures in your hand and put them straight onto the battlefield, many turns before they could be cast.", "reanimator", 0.3,
                "put [^.]*(?:creature|permanent|dragon|angel|eldrazi)[^.]*(?:from (?:your hand|among them)|card)[^.]*onto the battlefield|without paying [^.]*mana cost", "^[^\\n]*creature[\\s\\S]*(?:#mv6|#mv5[\\s\\S]*#big|#big[\\s\\S]*#mv5)|from your hand onto the battlefield|creatures? [^.]*without paying",
                half("big creatures to put in for free", 20, "^[^\\n]*creature[\\s\\S]*(?:#mv6|#mv5[\\s\\S]*#big|#big[\\s\\S]*#mv5)"), half("ways to put big creatures in for free", 6, "creature[^.]*(?:from your hand|graveyard)[^.]*onto the battlefield|graveyard to the battlefield"), half("ways to attack at once", 5, "(?:equipped creature|creatures you control|target creature)[^.]*(?:haste|hexproof|shroud)"));
        x("bigmana", "Big mana", "Make far more mana than anybody and spend it on something huge.", "Mana creatures and rocks first, then more mana than you can count: spend it on the biggest things in the game.", "landfall", 0.4,
                "tap [^.]*for mana|unspent mana|mana [^.]*additional|additional [^.]*mana|add [^.]*for each|amount of mana", "\\{T\\}[^\\n]*:[^\\n]*\\badd\\b|taps?[^.]*for mana|\\buntap (?:target|all|another|each|up to)|add [^.]*for each|unspent mana|\\{X\\}",
                half("creatures and artifacts that make mana", 18, "\\{T\\}[^\\n]*:[^\\n]*\\badd\\b"), half("things to spend it on", 13, "^(?![^\\n]*land)[\\s\\S]*(?:\\{X\\}|#mv6)|\\{\\d+\\}[^\\n]*:"));
        x("tricks", "Cheap tricks", "Cheap spells on your own creatures, each paid twice.", "Point cheap spells at your own creatures: each one draws a card or adds counters, and your payoffs double it.", "spellslinger", 0.42,
                "(?:cast|spell)[^.]*\\btargets? (?:only )?(?:a|one or more|this|another|creatures)|\\bheroic\\b|becomes the target of a spell", "^[^\\n]*\\b(?:instant|sorcery)\\b[\\s\\S]*(?:up to \\w+ )?target creatures?[^.]*(?:you control|gets? \\+|gains?|can't be blocked)|\\bheroic\\b|whenever you cast [^.]*targets?|\\bmagecraft\\b|\\bprowess\\b",
                half("cheap spells for your own creatures", 22, "^[^\\n]*\\binstant\\b[\\s\\S]*target creatures?[^.]*(?:you control|gets? \\+|gains?|can't be blocked)"), half("payoffs for each spell", 9, "\\bheroic\\b|whenever you cast [^.]*(?:targets|instant|spell)|\\bmagecraft\\b|\\bprowess\\b"));
        x("gifts", "Giving things away", "Hand your opponents permanents they don't want.", "Give opponents permanents that hurt them or help you anyway, and draw cards while they deal with your presents.", "grouphug", 0.22,
                "(?:opponent|player)s? gains? control of [^.]*(?:you control|permanent)|permanents? you own that|you own [^.]*(?:opponents?|don't) control", "(?:opponent|player)s? gains? control of|exchange control|you own but don't control|under (?:target opponent|an opponent|that player)'s control",
                half("ways to give things away", 12, "(?:opponent|player)s? gains? control of|exchange control|under (?:target opponent|an opponent|that player)'s control"));
        x("steal", "Theft", "Win with your opponents' own cards.", "Take the best things the others have and beat them with their own cards.", "control", 0.28,
                "gains? control of target|(?:cards?|spells?|permanents?|creatures?) you don't own|(?:opponent|player)'s? library[^.]*exile|exile[^.]*(?:opponent|player)'s? library|you control but don't own", "gains? control of|you don't own|(?:opponent|player)'?s? library[^.]*(?:exile|cast|play)|exile the top [^.]*(?:opponent|player)'?s?",
                half("ways to take their cards", 18, "gains? control of (?:target|all|each|up to)|you don't own|(?:opponent|player)'?s? library"));
        x("mill", "Mill", "Empty the others' libraries.", "Turn over the others' libraries card by card: a player who can't draw loses, and full graveyards are your toolbox.", "control", 0.3,
                "(?:opponent|player)s?[^.]*\\bmills?\\b|put into an opponent's graveyard|opponents?' graveyards", "(?:opponent|player)s?[^.]*\\bmills?\\b|opponents?' graveyards?|(?:opponent|player)'s library into",
                half("cards that mill opponents", 20, "(?:opponent|player)s?[^.]*\\bmills?\\b"));
        x("walkers", "Planeswalkers", "A table full of planeswalkers, kept safe.", "Protect your planeswalkers behind blockers and taxes; after a few turns their big abilities win.", "control", 0.35,
                "planeswalkers? (?:you control|spells?|cards?)|loyalty (?:abilit|counter)", "^[^\\n]*planeswalker|loyalty (?:abilit|counter)|planeswalkers? you control|\\bproliferates?\\b", half("planeswalkers", 16, "^[^\\n]*planeswalker"));
        x("vehicles", "Vehicles", "Vehicles and the crews that drive them.", "Crew your Vehicles with small creatures and attack with machines that board wipes can't touch.", "artifacts", 0.35,
                "\\bvehicles?\\b|\\bcrews?\\b", "\\bvehicles?\\b|\\bcrews?\\b|\\bpilot\\b", half("Vehicles", 16, "^[^\\n]*\\bvehicle\\b"), half("help for Vehicles", 8, "vehicles? you control|crews?[^.]*(?:vehicle|whenever)|each vehicle"));
        x("legends", "Legends", "Legendary creatures and the cards that reward them.", "Play a legendary creature on every turn; the cards that count them make each one worth two.", "tribal", 0.45,
                "legendary (?:creature|permanent|spell|card)s?|\\bhistoric\\b", "#legend|legendary (?:creature|permanent|spell|card)s?|\\bhistoric\\b", half("legendary cards", 24, "^[^\\n]*\\blegendary\\b"), half("payoffs for legends", 8, "legendary (?:creature|permanent|spell|card)s?|\\bhistoric\\b"));
        x("cycling", "Cycling", "Cycle cards and get paid for each one.", "Cycle through your deck; every card you throw away is a creature, damage or another card.", "spellslinger", 0.4, "\\bcycl(?:e|es|ing)\\b", "\\bcycl(?:e|es|ing)\\b|whenever you discard",
                half("cards with cycling", 24, "\\bcycling \\{|landcycling"), half("payoffs for cycling", 7, "whenever you (?:cycle|discard)"));
        x("energy", "Energy", "Collect energy and spend it.", "Collect energy from everything you play and spend it where it hurts most.", "counters", 0.35, "\\{E\\}|\\benergy\\b", "\\{E\\}|\\benergy\\b", half("cards that make energy", 20, "gets? [^.]*\\{E\\}"));
        x("alone", "One attacker", "One creature attacks alone; everything else makes it stronger.", "Send one creature at a time and leave the others at home to block: every exalted card and every way through makes that single attack hit like a whole army.", "voltron", 0.42,
                "\\bexalted\\b|attacks? alone", "\\bexalted\\b|attacks? alone|\\bequipped creature\\b|enchanted creature (?:gets \\+|has)|double strike|can't be blocked|creatures? you control[^.]*(?:deals? combat damage to|gains? (?:protection|hexproof|indestructible|flying|lifelink))",
                half("cards that reward attacking alone", 14, "\\bexalted\\b|attacks? alone"), half("Equipment and Auras for the attacker", 8, "\\bequipped creature (?:gets|has)|enchanted creature (?:gets \\+|has)"), half("ways to get through or hit twice", 9, "(?:equipped|enchanted|target|attacking) creature[^.]*(?:can't be blocked|flying|trample|double strike|protection|shadow)|this creature can't be blocked|double strike"), half("payoffs for a hit", 5, "whenever [^.]*(?:creature|equipped creature)[^.]*deals? combat damage to (?:a|an|one)"));
        x("facedown", "Face-down creatures", "Creatures played face down, turned up at the right moment.", "Keep everybody guessing with creatures that lie face down, and turn up the one that matters.", "tribal", 0.35, "\\bmorph\\b|\\bface[- ]down\\b|\\bmanifests?\\b|\\bdisguise\\b|\\bcloak\\b", "\\bmorph\\b|\\bmegamorph\\b|\\bface[- ]down\\b|\\bmanifests?\\b|\\bdisguise\\b|\\bcloak\\b", half("face-down cards", 20, "\\bmorph\\b|\\bmegamorph\\b|\\bmanifests?\\b|\\bdisguise\\b|\\bcloak\\b"));
        x("flash", "On their turns", "Play everything on the others' turns.", "Keep your mana open and act on everybody else's turn: nobody ever knows what comes.", "control", 0.35, "during (?:each |an? )?(?:opponent|other player)|(?:have|had) flash\\b|not your turn|isn't your turn", "\\bflash\\b|^[^\\n]*\\binstant\\b|during (?:an |each )?opponent|not your turn", half("cards you can play at any time", 28, "\\bflash\\b|^[^\\n]*\\binstant\\b"), half("payoffs for it", 6, "during (?:an |each )?opponent|not your turn|(?:have|had) flash"));
        x("copy", "Copies", "Copy the best creatures and tokens.", "Copy whatever is best on the table, and then copy the copy.", "blink", 0.28, "\\bcop(?:y|ies) of|becomes? a copy", "\\bcop(?:y|ies) of|becomes? a copy|\\bpopulate\\b", half("copy effects", 15, "\\bcop(?:y|ies) of|becomes? a copy"));
        x("treasure", "Treasure, Food and Clues", "Small artifact tokens to sacrifice for value.", "Collect Treasures, Food and Clues and sacrifice them: each one is mana, life or a card, and your payoffs count them all.", "artifacts", 0.33, "\\b(?:treasures?|foods?|clues?|blood tokens?|maps?|investigate)\\b", "\\b(?:treasures?|foods?|clues?|investigates?|blood tokens?)\\b|sacrifice an artifact|whenever you sacrifice",
                half("cards that make Treasure, Food or Clues", 18, "(?:create|investigate)[^.]*(?:treasure|food|clue|blood)?"), half("payoffs for them", 8, "whenever you sacrifice|sacrifice an artifact|artifacts? you control|whenever [^.]*artifact"));
        x("goad", "Goad", "Make the others attack each other.", "Force the others to attack each other, and clean up whoever is left.", "control", 0.22, "\\bgoad", "\\bgoad|attacks? [^.]*if able|can't attack you|attacks (?:one of )?your opponents", half("cards that goad", 14, "\\bgoad|attacks? [^.]*if able"));
        x("walls", "Walls", "Creatures with high toughness that win by toughness.", "Hide behind creatures nobody can attack into, then let their toughness do the damage.", "tribal", 0.4, "\\bdefenders?\\b|toughness rather than|total toughness|greatest toughness|toughness greater", "#wall|\\bdefenders?\\b|toughness rather than|(?:total|greatest) toughness", half("creatures with high toughness", 22, "^[^\\n]*creature[\\s\\S]*(?:#wall|\\bdefender\\b)"));
        x("creatures", "Creature spells", "Cast a creature every turn, take it back and cast it again.", "Cast small creatures with an effect when they enter, take them back to your hand and cast them again: every one of them pays you.", "blink", 0.42,
                "whenever you cast (?:a|an|another) (?:\\w+ )?creature spell|creature spells? (?:you cast|cost)", "whenever you cast [^.]*creature spell|creature spells?|" + BuilderPool.AGAIN,
                half("small creatures with an effect when they enter", 20, "^[^\\n]*creature(?![\\s\\S]*#mv5)[\\s\\S]*\\bwhen (?:this creature|[^.\\n,]{0,40}) enters"), half("ways to take a creature back", 6, "return (?:a|an|another|target|up to \\w+ target) [^.]*(?:creature|permanent)[^.]* you control to [^.]*hand"), half("cards that pay you for casting creatures", 7, "whenever you cast [^.]*creature spell|creature spells"));
        x("targets", "Many targets", "Spells that hit several things at once, or X of them.", "Cast spells that point at three, four or X things at once: each target makes them cheaper or better, and one spell does the work of four.", "spellslinger", 0.35,
                "for each target|\\{X\\} in (?:its|their) mana cost", BuilderPool.MANY_TARGETS + "|\\{X\\}|\\bmagecraft\\b|whenever you cast [^.]*(?:instant|\\{X\\})",
                half("spells with several targets or X", 24, BuilderPool.MANY_TARGETS), half("cards that pay you for spells", 7, "\\bmagecraft\\b|whenever you (?:cast|copy)[^.]*(?:instant|sorcery|noncreature|a spell|\\{X\\})"));
        x("monarch", "Monarch", "Take the crown, keep it, and let the others fight for it.", "Become the monarch and draw an extra card every turn; make it hard to attack you and tempting to attack somebody else.", "control", 0.3,
                "\\bmonarch\\b", "\\bmonarch\\b|can't attack you|attacks? you [^.]*(?:pays?|unless)|creatures? [^.]*can't attack[^.]*unless|\\bgoad",
                half("cards that make you the monarch", 11, "\\bmonarch\\b"), half("reasons not to attack you", 9, "can't attack (?:you|[^.]*unless)|whenever [^.]*attacks you|\\bgoad|#small[\\s\\S]*\\bdeathtouch\\b|\\bdeathtouch\\b[\\s\\S]*#small"));
        x("flyers", "Flyers", "An air force that gets stronger together.", "Attack through the air with flyers that make each other bigger.", "tribal", 0.4, "creatures? (?:you control )?with flying|flying creatures?", "#flyer|with flying", half("flyers", 24, "#flyer"), half("help for flyers", 6, "creatures? (?:you control )?with flying"));
        x("lifedrain", "Life drain", "The others lose life, a little every turn.", "Take a little life from everybody on every turn and give it to yourself: nobody has to be attacked, and all three of them get weaker at once.", "aristocrats", 0.34,
                DRAIN + "|whenever an opponent loses life|opponents? (?:have )?lost [^.]*life", DRAIN + "|whenever an opponent loses life|opponents? (?:have )?lost [^.]*life|whenever you gain (?:or lose )?life",
                half("cards that drain the others", 20, DRAIN), half("drains that come back every turn", 11, "(?:whenever|at the beginning)[^\\n]*,[^\\n]*(?:each|target|that|an) (?:opponent|player)[^.\\n]* loses?|\\bextort\\b"), half("cards that make each drain count for more", 5, "whenever (?:an opponent loses|you gain)[^.]*life|lost life|loses twice|would (?:lose|gain) life"));
        x("recursion", "Recursion", "Use your best cards again and again.", "Get your best cards back from the graveyard every turn: whatever the others destroy, you simply play it again.", "reanimator", 0.32,
                BACK, BACK,
                half("cards that bring something back", 16, BACK), half("cards worth using twice", 15, "sacrifice (?:~|this (?:creature|artifact|enchantment|permanent))|\\bwhen (?:~|this creature|[^.\\n,]{0,40}) (?:enters|dies)\\b"), half("ways to fill the graveyard", 5, "you mill|\\bmills? (?:a|two|three|four|five|x)\\b|surveil|into your graveyard|then discard"));
        x("gravehate", "Graveyard hate", "Nobody else gets anything back from the graveyard.", "Empty the others' graveyards and keep them empty, use what lies there for yourself, and win a fair game nobody else can play.", "control", 0.24,
                HATE + "|(?:in|from) (?:opponents'|all) graveyards", HATE,
                half("cards that empty or lock graveyards", 16, HATE), half("cards that use what lies in the others' graveyards", 5, "(?:from|in) (?:an opponent's|(?:your )?opponents'|a|any|all) graveyards?[^.]*(?:battlefield|cast|counters?|you gain)|(?:put|cast)[^.]*from (?:an opponent's|a|any) graveyard"));
    }

    /**
     * The same plan in words a new player understands, the word players use for it (known, empty when it is the same), the group it stands
     * in on the page, one sentence, and more words the search finds it by.
     */
    record Plain(String id, String group, String name, String known, String says, String words) {}
    private static final Map<String, Plain> PLAIN = new LinkedHashMap<>();   // in the order the page shows them
    private static void n(String id, String group, String name, String known, String says, String words) { PLAIN.put(id, new Plain(id, group, name, known, says, words)); }
    static {
        n("big", "Attack", "Big creatures", "", "Huge creatures that hit very hard.", "stompy power fatties giant huge");
        n("flyers", "Attack", "Flyers", "", "An air force the others can't block.", "flying air birds");
        n("attack", "Attack", "Attack triggers", "", "Something good happens every time you attack.", "combat extra attacks aggro aggressive");
        n("alone", "Attack", "One attacker", "Exalted", "One creature attacks alone, the rest make it strong.", "exalted solo");
        n("voltron", "Attack", "One huge creature", "Voltron", "Swords and armor on one creature, usually your commander.", "equipment equip sword armor commander damage");
        n("auras", "Attack", "Auras", "", "Magic wrapped around one creature, and cards for doing it.", "enchant bogles aura");
        n("vehicles", "Attack", "Vehicles", "", "Ships, cars and trains, and the crews that drive them.", "crew car ship");
        n("counters", "Attack", "+1/+1 counters", "", "Creatures that grow a little bigger every turn.", "proliferate grow plus one modular");
        n("tempo", "Attack", "Quick and slippery", "Tempo", "Sneaky creatures that connect while the others stay off balance.", "unblockable ninja evasive tap freeze");
        n("tokens", "Many creatures", "Lots of tokens", "Go wide", "Fill the table with small creatures.", "wide army swarm token populate");
        n("creatures", "Many creatures", "Creature after creature", "", "Cast a creature every turn, and get paid for it.", "creature spells creaturefall");
        n("walls", "Many creatures", "Walls", "Defenders", "Tough creatures that win with toughness.", "defender toughness");
        n("legends", "Many creatures", "Legends", "", "A cast of famous characters who help each other.", "legendary historic");
        n("facedown", "Many creatures", "Face-down creatures", "Morph", "Played hidden, turned up at the right moment.", "morph manifest disguise secret");
        n("tribal", "Many creatures", "One creature type", "Typal", "Everyone of one kind: Elves, Zombies, Dragons ...", "tribe tribal typal kindred lords");
        n("lifegain", "Life and death", "Lifegain", "", "Gain life often and turn it into cards and damage.", "lifelink life gain heal healing soul");
        n("lifedrain", "Life and death", "Life drain", "", "The others lose life, a little every turn.", "drain lose life bleed extort vampire");
        n("aristocrats", "Life and death", "Sacrifice", "Aristocrats", "Your own creatures die on purpose, and everyone pays.", "sac sacrifice death dies blood");
        n("poison", "Life and death", "Poison", "Infect", "Ten poison counters and a player is out.", "infect toxic proliferate corrupted");
        n("reanimator", "Graveyard", "Raise the dead", "Reanimator", "Big creatures come back from the graveyard, cheaply.", "reanimate reanimation reanimator resurrect undead");
        n("graveyard", "Graveyard", "Play from the graveyard", "", "Your graveyard is a second hand.", "flashback escape dredge self mill delve");
        n("recursion", "Graveyard", "Bring things back", "Recursion", "Use your best cards again and again.", "recursion return regrowth again");
        n("discard", "Graveyard", "Discard your own", "Madness", "Throw cards away on purpose and get paid.", "madness loot discard hellbent");
        n("cycling", "Graveyard", "Cycling", "", "Swap cards for new ones, each time with a bonus.", "cycle");
        n("mill", "Graveyard", "Empty their libraries", "Mill", "A player with no cards left to draw loses.", "mill library deck out");
        n("gravehate", "Graveyard", "Shut down graveyards", "Graveyard hate", "Nobody else gets anything back.", "graveyard hate exile graveyards rest in peace");
        n("spellslinger", "Spells", "Spellslinger", "", "Many quick spells, and a reward for each one.", "instants sorceries storm magecraft prowess wizard spells");
        n("burn", "Spells", "Burn", "", "Fire straight at their life totals.", "damage fire lightning direct pingers");
        n("draw", "Spells", "Card draw", "", "Draw more than anyone, and get paid for it.", "cards hand");
        n("tricks", "Spells", "Cheap tricks", "Heroic", "Small spells on your own creatures, paid twice.", "heroic tricks pump");
        n("targets", "Spells", "Many targets", "", "One spell that hits several things.", "strive target");
        n("copy", "Spells", "Copies", "Clones", "Copy the best creatures and tokens.", "clone copy duplicate populate");
        n("exile", "Spells", "Cards from exile", "", "Play cards from a place where others can't.", "impulse adventure foretell exile");
        n("wheels", "Spells", "Everybody draws", "Wheels", "The whole table draws, and it hurts them.", "wheel windfall nekusar");
        n("control", "Control", "Control", "", "Answer everything, then win late.", "counterspell counter spells removal");
        n("stax", "Control", "Taxes and locks", "Stax", "The others pay more for everything.", "stax tax prison hatebears lock");
        n("flash", "Control", "On their turns", "Flash", "You play when nobody expects it.", "flash instant speed");
        n("handattack", "Control", "Hand attack", "", "They lose the cards in their hands.", "discard opponents hand specter");
        n("steal", "Control", "Stealing", "Theft", "Win with the others' own cards.", "steal theft take control thief borrow");
        n("goad", "Control", "Make them fight", "Goad", "The others must attack each other.", "goad force attack politics");
        n("monarch", "Control", "Monarch", "", "Wear the crown: an extra card every turn.", "crown king queen");
        n("landfall", "Mana and things", "Landfall", "", "Every land you play sets something off.", "lands land");
        n("bigmana", "Mana and things", "Big mana", "", "Far more mana than anyone, spent on something huge.", "ramp mana x spells");
        n("treasure", "Mana and things", "Treasure, Food, Clues", "", "Little objects you cash in for value.", "treasure food clue blood");
        n("artifacts", "Mana and things", "Artifacts", "", "Machines that work better together.", "robots machines affinity artifact");
        n("enchantress", "Mana and things", "Enchantments", "Enchantress", "Lasting magic that draws you cards.", "enchantment constellation shrine saga");
        n("energy", "Mana and things", "Energy", "", "Collect energy, then spend it all.", "energy");
        n("blink", "Mana and things", "Blink", "Flicker", "Creatures leave and come back, their effect happens again.", "flicker etb enter blink bounce");
        n("walkers", "Mana and things", "Planeswalkers", "Superfriends", "A table full of powerful allies, kept safe.", "superfriends planeswalker walkers");
        n("grouphug", "Party and tricks", "Group hug", "", "Presents for everyone. Then you win.", "politics friendly gifts");
        n("gifts", "Party and tricks", "Giving things away", "", "Hand the others things they don't want.", "donate gift curse");
        n("combo", "Party and tricks", "Combo", "", "Find the cards that win on the spot together.", "infinite combo tutor");
        n("cheat", "Party and tricks", "Big things for free", "Cheat into play", "Huge creatures without paying for them.", "sneak cheat free polymorph");
        n("goodstuff", "Party and tricks", "Good stuff", "", "Strong cards, no special theme.", "value midrange best");
    }
    static Plain plain(OptimizerStyles.Style s) { Plain p = PLAIN.get(s.id()); return p == null ? new Plain(s.id(), "More", s.label(), "", s.blurb(), "") : p; }
    /** Its plain name; a creature type in the plural when the plan is one. */
    static String name(OptimizerStyles.Style s, String tribe) { return s.id().equals(OptimizerStyles.TRIBAL) && tribe != null ? DeckBuilder.many(tribe) : plain(s).name(); }

    static final List<OptimizerStyles.Style> ALL = all();
    private static List<OptimizerStyles.Style> all() { List<OptimizerStyles.Style> l = new ArrayList<>(OptimizerStyles.STYLES); for (Extra e : EXTRA.values()) l.add(e.style); return List.copyOf(l); }

    static OptimizerStyles.Style byId(String id) { for (OptimizerStyles.Style s : ALL) if (s.id().equalsIgnoreCase(id == null ? "" : id)) return s; return null; }
    static Extra extra(String id) { return EXTRA.get(id); }

    /**
     * When a commander's own text really asks for a style. The Deck Lab's patterns only have to notice a word; here the whole deck depends on it,
     * so "creates an artifact token" is no artifact deck and "can't be blocked" is no Stax.
     */
    private static final Map<String, Pattern> ASKS = Map.ofEntries(
            Map.entry("spellslinger", p("instants? (?:or|and|and/or) sorcer|noncreature spells?|magecraft|\\bprowess\\b|whenever you cast (?:your|a) (?:second|third|spell)|\\bstorm\\b")),
            Map.entry("burn", p("damage to (?:each opponent|each player|any target|that player)|(?:double|twice|plus \\d)[^.]*damage|noncombat damage|source you control[^.]*deals? [^.]*damage")),
            Map.entry("lifegain", p("whenever you gain[^.]*life|gained [^.]*life|life you gain|you gain (?:\\d+|x|that much) life")),
            Map.entry("tokens", p("create[^.]*creature tokens?|\\bpopulate\\b|tokens? you control|tokens would be|whenever (?:a|another|one or more|this creature or another) (?:other )?creatures?[^.,]*\\benters?\\b")),
            Map.entry("voltron", p("\\bequip(?:ment|ped)?\\b|attached to|commander damage|this creature (?:gets|has|gains)[^.]*(?:double strike|for each)")),
            Map.entry("aristocrats", p("sacrifices? (?:a|an|another|one or more|x|any number of) (?:other )?(?:\\w+ )?(?:creature|permanent|token|artifact|food|treasure|artifact or creature)|whenever [^.]*\\bdie(?:s|d)?\\b|dying causes|whenever you sacrifice|\\bexploits?\\b|\\bdevour")),
            Map.entry("counters", p("\\+1/\\+1 counters?|\\bproliferate\\b|counters? (?:on|among) (?:permanents|creatures) you control")),
            Map.entry("reanimator", p("(?:creature|permanent) cards? [^.]*graveyard[^.]*(?:to|onto) the battlefield|put (?:it|that card) from [^.]*graveyard onto the battlefield")),
            Map.entry("artifacts", p("artifacts? you control|artifact (?:spells?|cards?|creatures?)|whenever [^.]*\\bartifacts? |for each artifact|sacrifice an artifact|\\bmodular\\b|\\bimprovise\\b")),
            Map.entry("enchantress", p("enchantments? (?:spells?|you control|cards?|enters?)|cast an enchantment|constellation|for each enchantment")),
            Map.entry("blink", p("exile [^.]*(?:,? then|\\.)[^.]*return|(?<!graveyard[^\\n]{0,200})return (?:it|that card|those cards|them) to the battlefield|enter(?:s|ing)[^.]*(?:causes?|triggers?)[^.]*additional time|whenever another nontoken [^.]*(?:creature|permanent)[^.]*enters")),
            Map.entry("grouphug", p("each player (?:draws|may|gains (?!control)|puts)|each opponent (?:draws|may)|target player draws")),   // not "each player gains control of all creatures they own"
            Map.entry("combo", p("you win the game|\\bcopy (?:target|that) (?:activated|triggered)|\\bstorm\\b")),
            Map.entry("control", p("counter target|whenever an opponent casts|destroy target|exile target (?:creature|permanent|nonland)")),
            Map.entry("stax", p("(?:opponents?|players?|spells|creatures your opponents control|lands)[^.]*\\b(?:can't|don't|cost \\{?\\w+\\}? more|skip)")),
            Map.entry("tempo", p("tap or untap|\\btap (?:target|up to|all)|doesn't untap|whenever [^.]*(?:one or more|a) creatures? you control deals? combat damage")));

    static boolean asks(OptimizerStyles.Style s, String text) {
        Pattern x = ASKS.getOrDefault(s.id(), s.cmd());
        return x != null && x.matcher(s.id().equals("burn") ? BuilderPool.asked(text) : text).find();
    }

    static JsonArray catalog() {
        JsonArray a = new JsonArray();
        for (OptimizerStyles.Style s : ALL) {
            JsonObject o = new JsonObject();
            o.addProperty("id", s.id()); o.addProperty("label", s.label()); o.addProperty("blurb", s.blurb());
            Plain p = plain(s);
            o.addProperty("name", p.name()); if (!p.known().isEmpty()) o.addProperty("known", p.known());
            o.addProperty("says", p.says()); o.addProperty("group", p.group()); o.addProperty("words", p.words());
            a.add(o);
        }
        return a;
    }
}
