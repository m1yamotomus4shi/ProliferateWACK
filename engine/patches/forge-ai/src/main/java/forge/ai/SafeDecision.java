package forge.ai;

import forge.game.Game;
import forge.game.GameObject;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.util.AITimeoutTracker;

/**
 * Proliferate (fb-0387): an error while the AI only thinks (what to play, targets of a trigger, attack, block, "you may") costs it that
 * one decision and not everybody the game. Only for the AI's own decisions in the real game, and only when the board is the same as before
 * it began to think: once something has changed, the error goes on and ends the game, as everywhere else in the rules engine. Being out of
 * time (AITimeoutTracker.Expired) and the game's own stop signals (LeftGameStop and every other Error) are never caught here.
 */
final class SafeDecision {
    private static final int LINES = 30;
    private static final ZoneType[] ZONES = { ZoneType.Hand, ZoneType.Library, ZoneType.Graveyard, ZoneType.Exile, ZoneType.Command };
    private static int said;

    private final Player ai;
    private final String what;
    private final boolean watched;
    private final long before;

    SafeDecision(final Player ai, final String what) {
        this.ai = ai;
        this.what = what;
        watched = !ai.getGame().isSimulationCopy(); // a rollout deals with its errors itself
        before = watched ? board(ai.getGame()) : 0;
    }

    /** Whether the game can go on without this decision; if not, the caller throws the error on. */
    boolean goesOn(final Throwable e, final SpellAbility sa) {
        if (!watched || !(e instanceof RuntimeException || e instanceof StackOverflowError) || e instanceof AITimeoutTracker.Expired
                || Thread.currentThread().isInterrupted() || ai.getGame().isGameOver()) {
            return false;
        }
        final boolean same = before == board(ai.getGame());
        if (said++ < LINES) {
            final StackTraceElement[] at = e.getStackTrace();
            System.err.println("[ai] " + ai.getName() + " could not decide " + what + (sa == null ? "" : " (" + sa.getHostCard() + ")") + ", turn "
                    + ai.getGame().getPhaseHandler().getTurn() + " " + ai.getGame().getPhaseHandler().getPhase() + ": " + e
                    + (at.length == 0 ? "" : " at " + at[0]) + (same ? "; the game goes on" : "; the game was changed already"));
        }
        return same;
    }

    /** The simplest legal targets for an ability that has to go on the stack; false when there are none (or they aren't simple). */
    static boolean anyTargets(final SpellAbility sa) {
        if (sa.getApi() == ApiType.Charm) {
            return false; // its modes weren't chosen
        }
        for (SpellAbility a = sa; a != null; a = a.getSubAbility()) {
            if (!a.usesTargeting()) {
                continue;
            }
            a.resetTargets();
            if (a.isDividedAsYouChoose()) {
                return false;
            }
            for (final GameObject o : a.getTargetRestrictions().getAllCandidates(a, true)) {
                if (a.isMinTargetChosen()) {
                    break;
                }
                if (a.canTarget(o)) {
                    a.getTargets().add(o);
                }
            }
            if (!a.isTargetNumberValid()) {
                a.resetTargets();
                return false;
            }
        }
        return true;
    }

    /**
     * What a decision must not change: where every card is, what is tapped, counters, damage, life, mana, the stack. As one number: it is
     * taken before every decision, also with thousands of permanents or a pile of a thousand triggers.
     */
    private static long board(final Game game) {
        long b = mix(game.getPhaseHandler().getTurn(), game.getPhaseHandler().getPhase() == null ? -1 : game.getPhaseHandler().getPhase().ordinal());
        b = mix(b, game.getStack().size());
        if (!game.getStack().isEmpty()) {
            b = mix(b, game.getStack().peek().getId());
        }
        for (final Player p : game.getRegisteredPlayers()) {
            b = mix(b, p.getLife());
            b = mix(b, p.getManaPool().totalMana());
            b = mix(b, p.getCounters().size());
            for (final ZoneType z : ZONES) {
                b = mix(b, p.getZone(z).size());
            }
            for (final Card c : p.getZone(ZoneType.Battlefield)) {
                b = mix(b, c.getId());
                b = mix(b, (c.isTapped() ? 1 : 0) + (c.isPhasedOut() ? 2 : 0) + 4L * c.getDamage() + ((long) c.getNumAllCounters() << 32));
            }
        }
        return b;
    }

    private static long mix(final long sum, final long next) {
        final long x = (sum ^ next) * 0x9E3779B97F4A7C15L;
        return x ^ x >>> 29;
    }
}
