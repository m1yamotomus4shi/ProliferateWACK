// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

import forge.game.Game;
import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.spellability.SpellAbilityStackInstance;
import forge.game.spellability.TargetRestrictions;
import forge.game.staticability.StaticAbility;
import forge.game.staticability.StaticAbilityMode;
import forge.game.zone.ZoneType;

/**
 * fb-0263 (Splendid Reclamation, over 4,000 landfall triggers, nearly 4 hours): before every trigger that resolves the bridge looks
 * up what you could play. Two of Forge's answers go through the whole board again and again for that: "how many targets are there"
 * (every creature against every card in play) and "what else could this land cost" (every card in play, for each land). The same
 * answers here, without the needless part.
 */
final class PlainBoard {
    private PlainBoard() {}

    /** ComputerUtilAbility.isFullyTargetable, which counts every target there is: this stops at the number needed. */
    static boolean fullyTargetable(SpellAbility sa) {
        for (SpellAbility s = sa; s != null; s = s.getSubAbility()) if (s.usesTargeting() && !enough(s, s.getMinTargets())) return false;
        return true;
    }

    private static boolean enough(SpellAbility s, int need) {
        TargetRestrictions t = s.getTargetRestrictions();
        Game game = s.getActivatingPlayer().getGame();
        int n = t.getAllCandidates(s, true).size();   // the players; also puts text changes into the restrictions
        if (n >= need) return true;
        if (t.getZone().contains(ZoneType.Stack))
            for (SpellAbilityStackInstance i : s.getHostCard().getGame().getStack()) if (s.canTargetSpellAbility(i.getSpellAbility()) && ++n >= need) return true;
        for (Card c : game.getCardsIn(t.getZone())) if (s.canTarget(c) && ++n >= need) return true;
        return false;
    }

    /** Nothing in play gives abilities another cost ("pay life rather than ..."), and you may not use other players' lands. */
    static boolean is(Game game, Player player) {
        if (player.hasKeyword("Piracy")) return false;
        for (Card c : game.getCardsIn(ZoneType.STATIC_ABILITIES_SOURCE_ZONES))
            for (StaticAbility s : c.getStaticAbilities()) if (s.checkMode(StaticAbilityMode.AlternativeCost)) return false;
        return true;
    }

    /** Card.getAllPossibleAbilities(player, true). On a plain board a permanent has what stands on it: no other costs, and its own spell can't be cast from there. */
    static List<SpellAbility> possible(Card card, Player player, boolean plain) {
        if (!plain || !card.isInPlay() || card.isFaceDown() || card.getStates().size() > 1) return card.getAllPossibleAbilities(player, true);
        List<SpellAbility> out = new ArrayList<>();
        for (SpellAbility sa : card.getSpellAbilities()) {
            if (sa.isSpell() || sa.isLandAbility()) continue;
            sa.setActivatingPlayer(player);
            if (sa.canPlay(true)) out.add(sa);
        }
        return out;
    }
}
