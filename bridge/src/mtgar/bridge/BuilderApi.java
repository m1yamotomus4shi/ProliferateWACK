// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Deck Builder: the server calls (docs/APP-API.md "Deck Builder"). call() needs no HTTP, so the tests use it as the page does. */
final class BuilderApi {
    private BuilderApi() {}

    private static final AtomicBoolean WARMING = new AtomicBoolean();
    private static volatile boolean warm;

    static JsonObject api(HttpCall ex, String path, String method, BracketAnalyzer.Data data, Path dataDir, Mine mine) throws Exception {
        OptimizerPrices.setDir(dataDir);
        ScryfallBulk.setDir(dataDir);
        if (!LiveGame.forgeReady()) {
            JsonObject o = AppServer.error("the card database is still loading; try again in a few seconds");
            o.addProperty("loading", true);
            return o;
        }
        JsonObject q = new JsonObject();
        if (method.equals("POST")) {
            String body = new String(IoCompat.readAll(ex.getRequestBody()), StandardCharsets.UTF_8);
            try { if (!body.isBlank()) q = JsonParser.parseString(body).getAsJsonObject(); }
            catch (RuntimeException e) { return AppServer.error("I couldn't read that request. Please try again."); }
        } else if (!path.equals("/api/builder/options")) return AppServer.error("this call needs POST");
        return call(path.substring("/api/builder/".length()), q, data, mine);
    }

    /** My Collection as it is now (ValuePack hands it in). */
    interface Mine { CollectionState now() throws java.io.IOException; }

    static JsonObject call(String route, JsonObject q, BracketAnalyzer.Data data) { return call(route, q, data, null); }

    // a page that changes its wishes quickly: "job" is any name it gives; a newer build with the same name stops the older one
    private static final java.util.concurrent.ConcurrentHashMap<String, Object> JOBS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.Semaphore AT_ONCE = new java.util.concurrent.Semaphore(2, true);

    private static JsonObject build(JsonObject q, BracketAnalyzer.Data data, Mine mine) { return job(q, data, mine, DeckBuilder::build); }

    /** Work that builds decks: two at a time, and a newer one with the same "job" stops it. */
    private static JsonObject job(JsonObject q, BracketAnalyzer.Data data, Mine mine, java.util.function.Function<DeckBuilder.Req, JsonObject> work) {
        String job = str(q, "job");
        Object me = new Object();
        if (job != null) JOBS.put(job, me);
        try {
            while (!AT_ONCE.tryAcquire(50, java.util.concurrent.TimeUnit.MILLISECONDS)) if (job != null && JOBS.get(job) != me) return stopped();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return stopped();
        }
        try {
            DeckBuilder.Req r = req(q, data, mine);
            if (job != null) r.stop = () -> JOBS.get(job) != me;
            return work.apply(r);
        } catch (DeckBuilder.Stopped s) {
            return stopped();
        } finally {
            AT_ONCE.release();
            if (job != null) JOBS.remove(job, me);
        }
    }

    private static JsonObject stopped() {
        JsonObject o = AppServer.error("Stopped.");
        o.addProperty("stopped", true);
        return o;
    }

    private static JsonObject cancel(JsonObject q) {
        String job = str(q, "job");
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("stopped", job != null && JOBS.remove(job) != null);
        return o;
    }

    /** null = no such call. */
    static JsonObject call(String route, JsonObject q, BracketAnalyzer.Data data, Mine mine) {
        try {
            return switch (route) {
                case "options" -> options(q);
                case "suggest" -> CommanderPick.suggest(req(q, data, mine), str(q, "colours"), yes(q, "beginner"), 5);
                case "commanders" -> CommanderList.list(req(q, data, mine), str(q, "colours"), level(q), str(q, "text"), yes(q, "mine"), yes(q, "have"), has(q, "page") ? Math.max(0, Math.min(1000, whole(q.get("page"), "page"))) : 0, has(q, "size") ? Math.max(1, Math.min(100, whole(q.get("size"), "size"))) : 20);
                case "yours" -> job(q, data, mine, BuilderMore::yours);
                case "types" -> BuilderPage.typeCounts(req(q, data, mine), str(q, "colours"), level(q), str(q, "text"), yes(q, "have"));
                case "counts" -> job(q, data, mine, r -> BuilderMore.counts(r, names(q, "ways")));
                case "ways" -> job(q, data, mine, BuilderMore::ways);
                case "build" -> build(q, data, mine);
                case "cuts" -> BuilderMore.cuts(req(q, data, mine), deck(q, "deck"), str(q, "add"));
                case "compare" -> BuilderMore.compare(req(q, data, mine), deck(q, "before"), deck(q, "after"));
                case "cancel" -> cancel(q);
                case "swap" -> swap(q, data, mine);
                case "adjust" -> job(q, data, mine, r -> DeckBuilder.adjust(r, deck(q, "deck")));
                case "cards" -> BuilderPage.cards(req(q, data, mine), str(q, "text"), has(q, "size") ? Math.max(1, Math.min(40, whole(q.get("size"), "size"))) : 8);
                case "partners" -> BuilderPage.partners(req(q, data, mine), str(q, "text"), has(q, "page") ? Math.max(0, Math.min(1000, whole(q.get("page"), "page"))) : 0, has(q, "size") ? Math.max(1, Math.min(200, whole(q.get("size"), "size"))) : 40);
                case "trim" -> DeckBuilder.trim(req(q, data, mine), deck(q, "deck"));
                default -> null;
            };
        } catch (DeckBuilder.Cant c) {
            JsonObject o = AppServer.error(c.getMessage());
            o.addProperty("cant", true);
            return o;
        } catch (RuntimeException e) {   // our mistake, not the player's: the details go to the log, never to the page
            System.err.println("Deck Builder: " + route + " " + str(q, "commander") + " " + q.get("commanders") + " " + str(q, "style") + ":");
            e.printStackTrace();
            return AppServer.error("Something went wrong there, sorry. Nothing of yours was changed. Try it again, or with another choice.");
        }
    }

    /** The styles and what is loaded; also gets everything ready in the background, so the first build is quick too. */
    private static JsonObject options(JsonObject q) {
        // prices and popularity: fetched here too (once a day), or somebody who never opened the Deck Lab would have none. Only with the switch on
        ScryfallBulk.refreshIfStale(OptimizerOnline.allowed(q), yes(q, "asked"));
        if (!warm && WARMING.compareAndSet(false, true)) {
            Thread t = new Thread(() -> { try { BuilderPool.warm(() -> warm = true); } catch (RuntimeException e) { System.err.println("Deck Builder: " + e); } finally { WARMING.set(false); } }, "deck-builder");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);   // somebody may be waiting for it; a game and the page still come first
            t.start();
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("ready", warm);
        o.add("styles", BuilderStyles.catalog());
        if (warm) { o.add("types", BuilderPage.types()); o.add("typeGroups", BuilderTypes.groups()); }
        o.addProperty("prices", ScryfallBulk.hasCards());
        if (ScryfallBulk.cardsAt() > 0) o.addProperty("pricesFrom", ScryfallBulk.cardsAt());
        if (ScryfallBulk.refreshing()) o.addProperty("pricesComing", true);
        else if (ScryfallBulk.failed()) o.addProperty("pricesFailed", true);
        return o;
    }

    private static JsonObject swap(JsonObject q, BracketAnalyzer.Data data, Mine mine) {
        Map<String, Integer> cards = deck(q, "deck");
        BuilderPool.Card out = BuilderPool.find(str(q, "out") == null ? "" : str(q, "out"));
        if (out == null || cards.isEmpty()) throw new DeckBuilder.Cant("Say which card should go (\"out\") and send the deck as it is now (\"deck\").");
        DeckBuilder.Req r = req(q, data, mine);
        r.keep = new ArrayList<>();
        DeckBuilder.State s = DeckBuilder.resume(r, cards);
        JsonArray a = new JsonArray();
        for (BuilderPool.Card c : DeckBuilder.instead(s, out, 3)) a.add(BuilderAnswer.card(s, c, c.pile(), 1, BuilderAnswer.why(s, c)));
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("out", out.name);
        o.add("instead", a);
        return o;
    }

    /** "How easy should it be?": 1-5, 0 = any; "easy" is what pages before 0.3.6 asked for. */
    private static int level(JsonObject q) {
        if (!has(q, "level")) return yes(q, "easy") ? -2 : 0;
        int n = whole(q.get("level"), "level");
        if (n < 0 || n > CommanderLevel.HIGHEST) throw new DeckBuilder.Cant("The level is a number from 1 (very easy) to 5 (for experts).");
        return n;
    }

    private static Map<String, Integer> deck(JsonObject q, String k) {
        Map<String, Integer> cards = new LinkedHashMap<>();
        if (q.has(k) && q.get(k).isJsonObject()) for (Map.Entry<String, JsonElement> e : q.getAsJsonObject(k).entrySet()) cards.put(e.getKey(), Math.max(1, Math.min(300, whole(e.getValue(), k))));
        return cards;
    }

    static DeckBuilder.Req req(JsonObject q, BracketAnalyzer.Data data, Mine mine) {
        DeckBuilder.Req r = new DeckBuilder.Req();
        r.data = data;
        r.commanders = names(q, "commanders");
        if (str(q, "commander") != null) r.commanders.add(str(q, "commander"));
        r.style = str(q, "style"); if ("auto".equals(r.style)) r.style = null;
        r.style2 = str(q, "style2");
        r.tribe = str(q, "tribe");
        r.name = str(q, "name");
        if (has(q, "bracket")) r.bracket = whole(q.get("bracket"), "bracket");
        if (r.bracket < 1 || r.bracket > 5) throw new DeckBuilder.Cant("The bracket is a number from 1 to 5.");
        r.asked = r.bracket;
        if (r.bracket == 1) r.bracket = 2;   // the same limits; the rest of Bracket 1 is the player's own idea of the deck
        if (has(q, "version")) r.version = Math.max(0, whole(q.get("version"), "version"));
        if (has(q, "budget")) {
            try { r.budget = q.get("budget").getAsDouble(); } catch (RuntimeException e) { throw new DeckBuilder.Cant("The budget is an amount of dollars."); }
            if (r.budget.isNaN() || r.budget < 0 || r.budget > 1_000_000) throw new DeckBuilder.Cant("The budget is an amount of dollars.");
        }
        if (has(q, "cap")) {
            try { r.cap = q.get("cap").getAsDouble(); } catch (RuntimeException e) { throw new DeckBuilder.Cant("The most for one card is an amount of dollars."); }
            if (r.cap.isNaN() || r.cap < 0) throw new DeckBuilder.Cant("The most for one card is an amount of dollars.");
        }
        r.noGc = "false".equals(str(q, "gameChangers"));
        if (has(q, "slots") && q.get("slots").isJsonObject()) for (Map.Entry<String, JsonElement> e : q.getAsJsonObject("slots").entrySet()) {
            if (e.getValue().isJsonNull()) continue;   // auto
            if (!e.getKey().equals("lands") && !DeckBuilder.PILES.contains(e.getKey())) throw new DeckBuilder.Cant("I don't know the slot \"" + e.getKey() + "\".");
            int n = whole(e.getValue(), e.getKey());
            if (n < 0 || n > 70) throw new DeckBuilder.Cant(n + " cards for \"" + e.getKey() + "\" can't work.");
            r.slots.put(e.getKey(), n);
        }
        if (has(q, "owned") && q.get("owned").isJsonObject()) {
            r.owned = new HashMap<>();
            for (Map.Entry<String, JsonElement> e : q.getAsJsonObject("owned").entrySet()) own(r.owned, e.getKey(), whole(e.getValue(), e.getKey()));
        }
        if (yes(q, "collection")) {
            List<Integer> ticked = new ArrayList<>();
            if (has(q, "decks") && q.get("decks").isJsonArray()) for (JsonElement e : q.getAsJsonArray("decks")) ticked.add(whole(e, "decks"));
            CollectionState now;
            try { now = mine == null ? new CollectionState() : mine.now(); }
            catch (java.io.IOException e) { System.err.println("Deck Builder: collection: " + e); throw new DeckBuilder.Cant("I couldn't read your collection just now. Open My Collection once, then try again."); }
            r.mine = BuilderOwned.of(now, ticked, "open".equals(str(q, "decks")));
            r.owned = r.mine.counts;
        }
        r.keep = names(q, "keep");
        r.never = names(q, "never");
        return r;
    }

    /** Counts under the name the builder uses, whether the list says "Fire // Ice", "Fire" or "fire / ice". */
    static void own(Map<String, Integer> owned, String name, int free) {
        if (free <= 0) return;
        BuilderPool.Card c = BuilderPool.find(name);
        owned.merge(BuilderPool.key(c == null ? name : c.name), free, Integer::sum);
    }

    private static boolean has(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull(); }
    private static String str(JsonObject o, String k) { return has(o, k) && o.get(k).isJsonPrimitive() && !o.get(k).getAsString().isBlank() ? o.get(k).getAsString().trim() : null; }
    private static boolean yes(JsonObject o, String k) { return "true".equals(str(o, k)); }
    private static int whole(JsonElement e, String what) {
        try { return e.getAsInt(); } catch (RuntimeException x) { throw new DeckBuilder.Cant("\"" + what + "\" has to be a whole number."); }
    }
    private static List<String> names(JsonObject o, String k) {
        List<String> l = new ArrayList<>();
        if (has(o, k) && o.get(k).isJsonArray()) for (JsonElement e : o.getAsJsonArray(k)) if (e.isJsonPrimitive() && l.size() < 200 && !e.getAsString().isBlank()) l.add(e.getAsString().trim());
        return l;
    }
}
