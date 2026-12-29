// Proliferate fork: spectators of a friends' game (docs/MULTIPLAYER.md "Spectators"). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.common.eventbus.Subscribe;
import com.google.gson.JsonObject;

import forge.game.Game;
import forge.game.event.*;
import forge.game.player.Player;

/**
 * What people who only watch are sent. Nobody's seat: the board is built for a viewer who is not in the game (ViewJson.view with
 * no viewer), so it holds what lies open on the table and never a hand, a library or the face of a face-down card.
 *
 * Boards are built on the game's own thread, as for the seats, and only while somebody watches. One exception: when the game
 * asks a person something it may wait for minutes, so the board of that moment is kept for whoever comes in meanwhile.
 */
final class Onlookers {
    /** Where the messages go (WebSocketServer). */
    interface Out {
        boolean anyone();
        /** To everybody who watches. A message with a "state" also becomes the board a newcomer gets. */
        void send(JsonObject m);
        /** The board a newcomer gets; nobody is told. */
        void keep(JsonObject state);
    }

    private final Out out;
    private final List<JsonObject> pending = new ArrayList<>();
    private final Set<String> eliminated = new HashSet<>();
    volatile GamePause pause;
    private Game game;
    private int logSent;
    private long lastAt, lastMs;
    private volatile boolean over;

    Onlookers(Out out) { this.out = out; }

    /** A new game (or a rematch) begins. */
    synchronized void bind(Game g) {
        game = g;
        logSent = 0;
        lastAt = lastMs = 0;
        over = false;
        pending.clear();
        eliminated.clear();
    }

    @Subscribe
    public synchronized void onGameEvent(GameEvent event) {
        if (over || game == null) return;
        try {
            if (!out.anyone()) { pending.clear(); logSent = ViewJson.logSize(game); return; }
            JsonObject details = ViewJson.eventDetails(game, event, ViewJson.NOBODY);
            boolean plain = event instanceof GameEventTurnBegan || event instanceof GameEventTurnPhase || event instanceof GameEventSpellResolved
                    || event instanceof GameEventBlockersDeclared || event instanceof GameEventCombatEnded || event instanceof GameEventPlayerLivesChanged
                    || event instanceof GameEventGameOutcome;
            if (details != null || plain) add(event.getClass().getSimpleName().replace("GameEvent", ""), details);
            for (Player p : game.getRegisteredPlayers()) if (p.hasLost() && eliminated.add(p.getName())) {
                JsonObject d = new JsonObject();
                d.addProperty("player", p.getName());
                d.addProperty("reason", ViewJson.lossReason(p));
                add("PlayerEliminated", d);
            }
            // what the seats hold for a moment (Decider.presentationMs) is shown here at once too; bursts wait as theirs do
            boolean shown = event instanceof GameEventAttackersDeclared || event instanceof GameEventSpellAbilityCast || event instanceof GameEventLandPlayed
                    || event instanceof GameEventSpellResolved || event instanceof GameEventGameOutcome;
            if (!pending.isEmpty() && !game.getAction().isEnteringTogether() && (shown && lastMs < 40 || System.currentTimeMillis() - lastAt >= rest())) flush(game);
        } catch (RuntimeException e) {   // the game goes on, whatever happens to its audience
            System.err.println("[watch] an update was left out: " + e);
        }
    }

    private long rest() { return Math.max(Decider.COALESCE_MS, Math.min(Decider.MAX_REST_MS, lastMs * Decider.VIEW_REST)); }

    private void add(String event, JsonObject details) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "update");
        m.addProperty("event", event);
        m.addProperty("turn", game.getPhaseHandler().getTurn());
        if (details != null) for (var e : details.entrySet()) m.add(e.getKey(), e.getValue());
        if (ViewJson.logSize(game) < logSent) logSent = ViewJson.logSize(game);   // an undo took lines back
        m.add("log", ViewJson.newLog(game, logSent));
        logSent = ViewJson.logSize(game);
        pending.add(m);
    }

    private void flush(Game of) {
        JsonObject state = board(of);
        for (int i = 0; i < pending.size(); i++) {
            JsonObject m = pending.get(i);
            if (i == pending.size() - 1) m.add("state", state);
            out.send(m);
        }
        pending.clear();
    }

    private JsonObject board(Game of) {
        long began = System.nanoTime();
        JsonObject state = ViewJson.view(of, null);
        HouseRules.decorate(of, state);
        GamePause p = pause;
        if (p != null) p.decorate(state);
        lastMs = (System.nanoTime() - began) / 1_000_000;
        lastAt = System.currentTimeMillis();
        return state;
    }

    /** The game (or the subgame) asks a person something: everybody sees the board as it is while they think. Game thread. */
    synchronized void asking(Game of) {
        if (over || of == null) return;
        try {
            if (!out.anyone()) { out.keep(board(of)); return; }
            if (pending.isEmpty() || of != game) {   // of != game: a subgame, whose events nobody sends here
                JsonObject m = new JsonObject();
                m.addProperty("type", "update");
                m.addProperty("event", "Waiting");
                m.addProperty("turn", of.getPhaseHandler().getTurn());
                pending.add(m);
            }
            flush(of);
        } catch (RuntimeException e) {
            System.err.println("[watch] the board could not be sent: " + e);
        }
    }

    /** The game was stopped: what it still does while it winds down is not shown. */
    void close() { over = true; }

    /** A light message without a board ("pause"); any thread. */
    void tell(JsonObject m) { if (!over && out.anyone()) out.send(m.deepCopy()); }

    /** The result, as the players get it, with the open board. */
    synchronized void finish(JsonObject result) {
        if (over || game == null) return;
        over = true;
        pending.clear();
        JsonObject m = result.deepCopy();
        m.remove("stats");
        try { m.add("state", board(game)); } catch (RuntimeException e) { System.err.println("[watch] the result goes out without the board: " + e); }
        out.send(m);
        game = null;
    }
}
