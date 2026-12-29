// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import forge.game.Game;

/**
 * 0.3.8 (Thor: "left for an hour, came back to this and it won't cancel", 2 of 100 games): one hung game of a deck test or a
 * tournament never holds up the others, nor the app. It is ended, counted as a game stopped by the time limit, and its thread
 * really stops:
 * - no new turn for TURN_SECONDS (a hung game used to block its place for the whole time limit, 20 minutes);
 * - the memory stays full: the game that has been in its turn the longest goes. An endless loop that keeps making objects
 *   left the whole app too short of memory to answer, Cancel and closing the window included;
 * - a game that was cancelled or timed out and does not stop by itself ran on for good, with its processor and its memory.
 * Only time the PC was awake counts: after sleep the games being played used to be over their limit at once.
 */
final class TestGameLimit {
    /** Not final: tests. */
    static int TURN_SECONDS = Integer.getInteger("mtgar.testTurnSeconds", 300);
    static int STOP_SECONDS = 30;        // from "over" until its thread is stopped (Forge normally stops at its next check)
    static int FULL_SECONDS = 10;        // the memory has to be this full for so long: a garbage collection empties it otherwise
    static double FULL = 0.93;
    private static final long AWAKE_NANOS = TimeUnit.SECONDS.toNanos(5);   // a longer step: the PC slept (or stood still)

    private static final Set<TestGameLimit> PLAYING = ConcurrentHashMap.newKeySet();
    private static long fullSince = -1;   // guarded by PLAYING

    private final Game game;
    private final CompletableFuture<Void> done;
    private final Thread thread;   // null = Forge's own pool thread: never stopped
    private int turn = -1;
    private volatile long inTurn;   // nanoseconds awake since the turn began
    private volatile boolean memoryFull;

    TestGameLimit(Game game, CompletableFuture<Void> done, Thread thread) {
        this.game = game;
        this.done = done;
        this.thread = thread;
    }

    /** Waits for the game's end. True = it was ended here, as a draw by the time limit. */
    boolean await(int maxSeconds) throws InterruptedException, ExecutionException {
        PLAYING.add(this);
        try {
            long played = 0, last = System.nanoTime();
            while (true) {
                try {
                    done.get(1, TimeUnit.SECONDS);
                    return false;
                } catch (TimeoutException e) {
                    long now = System.nanoTime(), step = Math.min(now - last, AWAKE_NANOS);
                    last = now;
                    played += step;
                    int t = game.getPhaseHandler().getTurn();
                    inTurn = t == turn ? inTurn + step : 0;
                    turn = t;
                    checkMemory(now);
                    String why = memoryFull ? "the memory is full"
                            : played >= TimeUnit.SECONDS.toNanos(maxSeconds) ? "the time limit of " + maxSeconds + " s"
                            : inTurn >= TimeUnit.SECONDS.toNanos(TURN_SECONDS) ? "no new turn for " + TURN_SECONDS + " s" : null;
                    if (why == null) continue;
                    System.err.println("[game] a test game ends as a draw in turn " + turn + ": " + why);
                    end();
                    return true;
                }
            }
        } catch (InterruptedException e) {   // cancelled: nobody waits for this game any more, but it has to stop
            Thread t = new Thread(() -> {
                try { end(); } catch (InterruptedException x) { /* nobody does that */ }
            }, "test-game-end");
            t.setDaemon(true);
            t.start();
            throw e;
        } finally {
            PLAYING.remove(this);
        }
    }

    /** The memory is full and stays full: the game longest in its turn has to go. */
    private static void checkMemory(long now) {
        synchronized (PLAYING) {
            if (Memory.usedNow() < Memory.maxHeap() * FULL) { fullSince = -1; return; }
            if (fullSince < 0) { fullSince = now; return; }
            if (now - fullSince < TimeUnit.SECONDS.toNanos(FULL_SECONDS)) return;
            fullSince = -1;   // the next one only after as long again
            TestGameLimit worst = null;
            for (TestGameLimit g : PLAYING) if (!g.memoryFull && (worst == null || g.inTurn > worst.inTurn)) worst = g;
            if (worst != null) worst.memoryFull = true;
        }
    }

    /** Ends the game; its thread normally stops at Forge's next check, and is stopped when it never gets there. */
    private void end() throws InterruptedException {
        // on a thread of its own: it tells every listener, and waits for good when the game hangs inside one of them
        Thread tell = new Thread(() -> game.setGameOver(forge.game.GameEndReason.Draw), "test-game-over");
        tell.setDaemon(true);
        tell.start();
        if (over(memoryFull ? 3 : STOP_SECONDS) || thread == null) return;
        System.err.println("[game] the game's thread is stuck; stopping it");
        for (int i = 0; i < 5; i++) {   // more than once: something in Forge may catch it and go on
            try {
                stop(thread);
            } catch (UnsupportedOperationException | NoSuchMethodError e) {
                return;   // Android, Java 20 and later: it can only be left behind, as before
            }
            if (over(2)) {
                tell.join(2000);
                return;
            }
        }
        System.err.println("[game] the game's thread could not be stopped");
    }

    /** Forge's AI does the same with a think that never ends (AiController): this game is thrown away. */
    @SuppressWarnings({"deprecation", "removal"})
    private static void stop(Thread t) { t.stop(); }

    private boolean over(int seconds) throws InterruptedException {
        try {
            done.get(seconds, TimeUnit.SECONDS);
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (ExecutionException e) {
            return true;   // it broke off: over all the same
        }
    }
}
