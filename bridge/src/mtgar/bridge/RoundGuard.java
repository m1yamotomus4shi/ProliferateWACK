// mtg-ar bridge. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.HashMap;
import java.util.Map;

import forge.game.Game;
import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.zone.ZoneType;

/**
 * What a round of a repeat costs you in life, and what it changes on the table, beside LibraryGuard's cards ("Keep repeating?" paid 2 life
 * to Erebos, Bleak-Hearted again and again until the player was dead).
 *   - Life: the deepest dip of a round, measured at every event, plus what it grew by since the round before. A repeat goes on only while
 *     the next round leaves you alive.
 *   - Board: cards on the battlefield, tokens left out, with their controllers. While a round leaves them as they were, a round that
 *     doesn't ends the repeat. A loop that moves a card each round (a creature that dies and comes back) isn't held up by it.
 */
final class RoundGuard {
    private int start = -1, low, last = -1, cost = 0, grew = 0;
    private Map<Integer, String> cards = null;   // id -> controller's id and the card's name
    private int players = 0;
    private boolean steady = false;

    static int life(Player me) { return me == null ? Integer.MAX_VALUE : me.getLife(); }

    void seen(int life) { if (start >= 0) low = Math.min(low, life); }

    /** A round begins: false when this one changed a board that the round before had left alone. */
    boolean round(Game game, Player me) {
        int life = life(me);
        if (start >= 0) {
            int took = start - Math.min(low, life);
            grew = last < 0 ? 0 : Math.max(0, took - last);
            last = took;
            cost = Math.max(cost, took);
        }
        start = low = life;
        Map<Integer, String> now = new HashMap<>();
        for (Card c : game.getCardsIn(ZoneType.Battlefield)) if (!c.isToken()) now.put(c.getId(), c.getController().getId() + "|" + c.getName());
        boolean left = players != game.getPlayers().size();   // somebody is out, and their cards with them
        boolean same = now.equals(cards), changed = steady && !left && !same;
        if (!left) steady = same;
        what = changed ? difference(now) : null;
        players = game.getPlayers().size();
        cards = now;
        return !changed;
    }

    private String what = null;

    private String difference(Map<Integer, String> now) {
        for (var e : cards.entrySet()) if (!now.containsKey(e.getKey())) return name(e.getValue()) + " left the battlefield";
        for (var e : now.entrySet()) if (!cards.containsKey(e.getKey())) return name(e.getValue()) + " entered the battlefield";
        for (var e : now.entrySet()) if (!e.getValue().equals(cards.get(e.getKey()))) return name(e.getValue()) + " changed";
        return "";
    }

    private static String name(String v) { return v.substring(v.indexOf('|') + 1); }

    String changed() { return "The board changed: " + what; }

    boolean couldKill(int life) { return cost > 0 && life <= cost + grew; }

    String stopped(int life) { return "Stopped before your life runs out (you have " + life + ", a round takes up to " + (cost + grew) + ")"; }

    RoundGuard copy() {
        RoundGuard g = new RoundGuard();
        g.start = start; g.low = low; g.last = last; g.cost = cost; g.grew = grew;
        g.cards = cards; g.players = players; g.steady = steady;
        return g;
    }
}
