package mtgar.bridge;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.google.gson.JsonObject;

import forge.card.CardRules;
import forge.model.FModel;
import forge.util.FileUtil;

/**
 * Proliferate fork (0.7.5): card updates go in while the app runs. CardSync leaves an installed update in
 * forge-run/cardsync-pending/, and until now it went in at the next start. This looks for one every few seconds; as soon as no
 * game, test, tournament or room is on, it moves the files into place (CardSync.applyPending, as at the start), reads the
 * scripts that differ and gives them to the running engine (StaticData.putCards, engine/patches), which swaps its card
 * database in one go. Nobody has to press or restart anything. If the engine can't take them, it keeps the cards it has and the
 * app says so as before (cardsJson "pendingRestart"): the files are in place, so any start brings them.
 * Not on the phone: there, cards come with a new version of the app.
 */
final class CardsLive {
    private CardsLive() { }

    private static final long LOOK_MS = 2_000, AGAIN_MS = 10 * 60_000;
    /** Is a game, test, tournament or room on? Set by TesterServer. */
    static volatile BooleanSupplier busy = () -> false;
    static Path engineCards;   // for the tests, whose updates go into a small folder of their own: the file this engine read
    private static volatile boolean on, atStart;   // atStart: this update has to wait for the next start
    private static volatile JsonObject last, restart;   // the last update that went in; one the engine didn't take

    /** Does an installed update go in by itself, without a restart? */
    static boolean on() { return on && !atStart; }
    /** What went in last while the app ran: at, commit, cards, newCards; null = nothing yet. */
    static JsonObject last() { return last; }
    /** The same for files that are in place but that this engine only reads at its next start; null = none. */
    static JsonObject restart() { return restart; }

    static synchronized void start(CardSync cs) {
        if (on) return;
        on = true;
        try {
            remember(cs);
        } catch (IOException e) {
            System.out.println("[cards] live: " + e);
        }
        Thread t = new Thread(() -> {
            long notBefore = 0;
            while (true) {
                try {
                    Thread.sleep(LOOK_MS);
                    if (!Files.exists(cs.pendingDir().resolve("apply.json"))) { atStart = false; continue; }
                    if (System.currentTimeMillis() < notBefore || !LiveGame.forgeReady() || CardSync.jobRunning() || busy.getAsBoolean()) continue;
                    if (!put(cs)) notBefore = System.currentTimeMillis() + AGAIN_MS;
                } catch (InterruptedException e) {
                    return;
                } catch (Throwable e) {
                    System.out.println("[cards] live: " + e);
                    notBefore = System.currentTimeMillis() + AGAIN_MS;
                }
            }
        }, "cards-live");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Puts the installed update in now. false = its files can't go into place yet (another program has them open). */
    static synchronized boolean put(CardSync cs) throws IOException {
        long t0 = System.nanoTime();
        JsonObject info = said(cs), a = AppUpdate.readJson(cs.pendingDir().resolve("apply.json"));
        sets |= some(a, "editions") || some(a, "deleteEditions");
        if (cards == null) remember(cs);
        if (!CardSync.applyPending(cs.run, System.out::println)) {
            atStart = true;
            return false;
        }
        atStart = false;
        try {
            Changed k = new Changed(tokens, cs.tokenZip()), c = new Changed(cards, cs.cardZip());
            if (sets || c.any() || k.any()) {
                Set<String> goneTokens = new HashSet<>();
                for (String f : k.gone) goneTokens.add(CardSync.base(f));
                try (Scripts all = new Scripts(engineCards != null ? engineCards : cs.cardZip())) {
                    FModel.getMagicDb().putCards(c.put, c.gone, k.put, goneTokens, sets, all);
                }
                forget();
            }
            cards = c.now;
            tokens = k.now;
            System.out.println("[cards] in use without a restart: " + c.put.size() + " cards, " + k.put.size() + " tokens" + (sets ? ", sets" : "")
                    + " (" + (System.nanoTime() - t0) / 1_000_000 + " ms)");
            sets = false;
            restart = null;
            info.addProperty("at", Instant.now().toString());
            last = info;
        } catch (Throwable e) {   // the engine still has every card it had; the next update brings these too
            restart = info;
            System.out.println("[cards] the new cards go in at the next start: " + CardSync.rootMessage(e));
            e.printStackTrace();
        }
        return true;
    }

    // ------------------------------------------------------------------ what the engine has, and what is new

    /** Script file -> checksum, as the running engine read them. */
    private static Map<String, Long> cards, tokens;
    private static boolean sets;   // edition files changed since then

    /** At the start, before any update goes in while the app runs. */
    private static void remember(CardSync cs) throws IOException {
        Map<String, Long> c = sums(cs.cardZip()), t = sums(cs.tokenZip());
        tokens = t;
        cards = c;
    }

    private static Map<String, Long> sums(Path zip) throws IOException {
        Map<String, Long> m = new HashMap<>();
        try (ZipFile z = new ZipFile(zip.toFile())) {
            for (ZipEntry e : Collections.list(z.entries())) if (!e.isDirectory() && e.getName().endsWith(".txt")) m.put(e.getName(), e.getCrc());
        }
        return m;
    }

    /** Card scripts by CardRules.getPath: an entry of the packed file, or a loose file. */
    static final class Scripts implements Function<String, CardRules>, AutoCloseable {
        private final ZipFile zip;
        private final CardRules.Reader reader = new CardRules.Reader();

        Scripts(Path file) throws IOException { zip = new ZipFile(file.toFile()); }

        @Override public CardRules apply(String path) {
            try {
                ZipEntry e = zip.getEntry(path);
                Path loose = e == null ? Path.of(path) : null;
                if (e == null && !Files.isRegularFile(loose)) return null;
                try (InputStream in = e == null ? Files.newInputStream(loose) : zip.getInputStream(e)) {
                    reader.reset();
                    CardRules r = reader.readCard(FileUtil.readAllLines(new InputStreamReader(in, StandardCharsets.UTF_8), true), CardSync.base(path.replace('\\', '/')));
                    r.setPath(path);
                    return r;
                }
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        @Override public void close() throws IOException { zip.close(); }
    }

    private static final class Changed {
        final Map<String, Long> now;
        final List<CardRules> put = new ArrayList<>();
        final Set<String> gone;

        Changed(Map<String, Long> was, Path zip) throws IOException {
            now = sums(zip);
            gone = new HashSet<>(was.keySet());
            gone.removeAll(now.keySet());
            Set<String> loose = new HashSet<>();   // somebody's own loose script wins over the zip's, as at the start
            try (Stream<Path> s = Files.walk(zip.getParent())) {
                for (Path p : (Iterable<Path>) s::iterator) if (p.toString().endsWith(".txt")) loose.add(p.getFileName().toString());
            }
            try (Scripts all = new Scripts(zip)) {
                for (Map.Entry<String, Long> e : now.entrySet()) {
                    if (e.getValue().equals(was.get(e.getKey())) || loose.contains(CardSync.base(e.getKey()) + ".txt")) continue;
                    put.add(all.apply(e.getKey()));
                }
            }
        }

        boolean any() { return !put.isEmpty() || !gone.isEmpty(); }
    }

    private static boolean some(JsonObject a, String list) { return a.has(list) && a.getAsJsonArray(list).size() > 0; }

    /** What the page says about the update that waits: commit, cards, newCards. */
    static JsonObject said(CardSync cs) {
        JsonObject st = cs.status(), o = new JsonObject(), staged = st.has("staged") ? st.getAsJsonObject("staged") : new JsonObject();
        JsonObject lu = staged.has("lastUpdate") ? staged.getAsJsonObject("lastUpdate") : new JsonObject();
        o.addProperty("commit", CardSync.str(staged, "upstreamCommit"));
        o.addProperty("cards", lu.has("installed") ? lu.getAsJsonObject("installed").get("cards").getAsInt() : 0);
        o.addProperty("newCards", lu.has("newCards") ? lu.getAsJsonArray("newCards").size() : 0);
        return o;
    }

    /** Lists made from the card database are made again when they are next needed. */
    private static void forget() {
        CardLookup.forget();
        DeckImport.forget();
        SandboxSupport.forget();
        OptimizerPool.forget();
        CostWords.forget();
        LogWords.forget();
    }
}
