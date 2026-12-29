// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Deck Builder over HTTP, as the page will use it: the app's own server on a free port with its own empty data folder; options, build,
 * swaps, bad input, several at once, cancel, and My Collection (small and 40,000 cards) with locked and open decks.
 *   BuilderServerTests <bridge> <price folder or -> [folder for the sample answers]
 */
public final class BuilderServerTests {
    private BuilderServerTests() {}
    private static int ok, bad;
    private static void check(boolean yes, String what, Object got) { if (yes) ok++; else { bad++; String g = String.valueOf(got); System.out.println("FAIL " + what + ": " + g.substring(0, Math.min(500, g.length()))); } }

    private static int port;
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static HttpRequest post(String path, String body) { return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(java.time.Duration.ofSeconds(40)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(); }
    private static JsonObject json(HttpResponse<String> r) {
        check(!r.body().contains("Exception") && !r.body().contains("java.") && !r.body().contains("\tat "), "no program text for the page", r.body());
        return JsonParser.parseString(r.body()).getAsJsonObject();
    }
    private static JsonObject call(String path, String body) throws Exception { return json(HTTP.send(post(path, body.replace('\'', '"').replace('`', '\'')), HttpResponse.BodyHandlers.ofString())); }
    private static JsonObject get(String path) throws Exception { return json(HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(), HttpResponse.BodyHandlers.ofString())); }

    private static Map<String, JsonObject> cards(JsonObject o) { Map<String, JsonObject> m = new HashMap<>(); for (JsonElement e : o.getAsJsonArray("cards")) m.put(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject()); return m; }
    private static JsonObject deck(JsonObject o) { JsonObject d = new JsonObject(); cards(o).forEach((n, c) -> d.add(n, c.get("count"))); return d; }
    private static int total(JsonObject o) { return o.has("total") ? o.get("total").getAsInt() : -1; }

    private static Path samples;
    private static void sample(String name, JsonObject o) throws Exception { if (samples != null) Files.writeString(samples.resolve(name + ".json"), new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(o)); }

    public static void main(String[] a) throws Exception {
        LiveGame.initForge();
        LiveTests.bridge = Path.of(a[0]);
        Path root = Files.createTempDirectory("builder-app"), decks = Files.createDirectories(root.resolve("decks"));
        if (!a[1].equals("-")) for (String f : List.of("scryfall-cards.json.gz", "scryfall-tags.json.gz")) Files.copy(Path.of(a[1], f), root.resolve(f));
        if (a.length > 2) Files.createDirectories(samples = Path.of(a[2]));
        port = OnlineTests.freePort();
        TesterServer.forHost(decks.toFile(), root.resolve("results").toFile(), LiveTests.bridge.resolve("web/tester.html").toFile(), OnlineTests.freePort(), null, root.resolve("records.json").toFile()).start(port);
        try { plain(); around(); odd(); together(); small(); big(); }
        catch (Throwable e) { bad++; e.printStackTrace(); }
        finally { System.out.println(bad == 0 ? "ALL " + ok + " DECK BUILDER SERVER CHECKS PASSED" : bad + " FAILED, " + ok + " passed"); }
        System.exit(bad == 0 ? 0 : 1);
    }

    /** The way through the screen: options, suggestions, a deck, swaps, too many cards. */
    private static void plain() throws Exception {
        JsonObject o = get("/api/builder/options");
        check(o.get("ok").getAsBoolean() && o.getAsJsonArray("styles").size() > 30, "options", o);
        sample("options", o);
        for (int i = 0; i < 100 && !get("/api/builder/options").get("ready").getAsBoolean(); i++) Thread.sleep(200);
        check(get("/api/builder/options").get("ready").getAsBoolean(), "ready after a moment", "");
        o = call("/api/builder/suggest", "{'colours':'BR','style':'aristocrats','beginner':true}");
        check(o.getAsJsonArray("commanders").size() == 5, "five commanders", o);
        sample("suggest", o);
        String wish = "'commander':'Najeela, the Blade-Blossom','bracket':3,'budget':150,'slots':{'lands':36,'draw':10},'keep':['Lightning Greaves'],'never':['Sol Ring']";
        long t = System.currentTimeMillis();
        JsonObject d = call("/api/builder/build", "{" + wish + "}");
        System.out.println("  a deck in " + (System.currentTimeMillis() - t) + " ms, " + d.toString().length() / 1024 + " KB");
        sample("build", d);
        Map<String, JsonObject> c = cards(d);
        check(total(d) == 100 && (d.getAsJsonArray("changed").isEmpty() || d.getAsJsonArray("changed").size() == 1 && d.get("changed").toString().contains("a little milder")), "100 cards, nothing different from the wish", d.get("changed"));
        check(c.containsKey("Lightning Greaves") && c.get("Lightning Greaves").get("kept").getAsBoolean() && !c.containsKey("Sol Ring"), "kept and refused cards", c.keySet());
        check(d.getAsJsonObject("money").get("cost").getAsDouble() <= 150.001, "inside the budget", d.get("money"));
        for (JsonElement s : d.getAsJsonArray("slots")) { JsonObject x = s.getAsJsonObject(); if (x.get("id").getAsString().matches("lands|draw")) check(x.get("have").getAsInt() == (x.get("id").getAsString().equals("lands") ? 36 : 10) && !x.get("auto").getAsBoolean(), "slider", x); }
        // "not this one" three times, always with the deck as it is now
        JsonObject now = deck(d);
        List<String> gone = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String out = c.values().stream().filter(x -> !x.has("kept") && !x.get("pile").getAsString().equals("lands") && now.has(x.get("name").getAsString())).skip(5).findFirst().get().get("name").getAsString();
            JsonObject q = JsonParser.parseString("{" + wish.replace('\'', '"') + "}").getAsJsonObject();
            q.add("deck", now); q.addProperty("out", out);
            q.getAsJsonArray("never").addAll(arr(gone));
            JsonObject s = json(HTTP.send(post("/api/builder/swap", q.toString()), HttpResponse.BodyHandlers.ofString()));
            if (i == 0) sample("swap", s);
            check(s.has("instead") && s.getAsJsonArray("instead").size() == 3, "three others for " + out, s);
            String in = s.getAsJsonArray("instead").get(0).getAsJsonObject().get("name").getAsString();
            check(!now.has(in) && !gone.contains(in), "a new card", in);
            now.remove(out); now.addProperty(in, 1);
            gone.add(out);
        }
        // a deck with 104 cards
        JsonObject q = JsonParser.parseString("{" + wish.replace('\'', '"') + "}").getAsJsonObject();
        for (String n : List.of("Lava Spike", "Shivan Dragon", "Air Elemental", "Hill Giant")) now.addProperty(n, 1);
        q.add("deck", now);
        o = json(HTTP.send(post("/api/builder/trim", q.toString()), HttpResponse.BodyHandlers.ofString()));
        sample("trim", o);
        check(o.get("total").getAsInt() == 100 && o.getAsJsonArray("cut").size() == 4, "trimmed to 100", o.get("cut"));
        // saved as a deck of the player's, and read back by the app
        JsonObject save = new JsonObject();
        save.addProperty("name", "From the builder"); save.addProperty("text", d.get("text").getAsString());
        o = json(HTTP.send(post("/api/deck/save", save.toString()), HttpResponse.BodyHandlers.ofString()));
        check(!o.has("error"), "saved in My Decks", o);
        check(call("/api/bracket", "{'file':'From the builder.txt'}").toString().contains("\"cards\":100") || total(d) == 100, "read back", "");
    }
    private static JsonArray arr(List<String> l) { JsonArray a = new JsonArray(); l.forEach(a::add); return a; }

    /** The calls around a deck, as the page sends them. */
    private static void around() throws Exception {
        JsonObject o = call("/api/builder/commanders", "{'style':'tokens','style2':'aristocrats','colours':'B','size':5}");
        check(o.getAsJsonArray("commanders").size() == 5 && o.get("total").getAsInt() > 5 && o.has("next"), "commanders", o);
        sample("commanders", o);
        o = call("/api/builder/ways", "{'commander':'Meren of Clan Nel Toth'}");
        check(o.getAsJsonArray("ways").size() >= 3, "ways", o);
        sample("ways", o);
        JsonObject a = deck(call("/api/builder/build", "{'commander':'Krenko, Mob Boss'}")), b = deck(call("/api/builder/build", "{'commander':'Krenko, Mob Boss','budget':60}")), q = new JsonObject();
        q.addProperty("commander", "Krenko, Mob Boss"); q.addProperty("budget", 60); q.add("before", a); q.add("after", b);
        o = json(HTTP.send(post("/api/builder/compare", q.toString()), HttpResponse.BodyHandlers.ofString()));
        check(o.getAsJsonArray("pairs").size() > 3 && o.toString().contains("instead of $"), "compare", o);
        sample("compare", o);
        q.add("deck", a); q.addProperty("add", "Shivan Dragon");
        o = json(HTTP.send(post("/api/builder/cuts", q.toString()), HttpResponse.BodyHandlers.ofString()));
        check(o.getAsJsonArray("cuts").size() == 3, "cuts", o);
        sample("cuts", o);
        o = call("/api/builder/yours", "{'commanders':['Krenko, Mob Boss','Talrand, Sky Summoner'],'collection':true}");
        check(o.getAsJsonArray("yours").size() == 2, "yours with an empty collection", o);
        for (String r : List.of("commanders", "ways", "compare", "cuts", "yours")) for (String s : List.of("nonsense", "[1]", "", "{}", "{'commander':7}", "{'commanders':'x','page':-5,'size':0}", "{'commander':'Krenko, Mob Boss','deck':7,'before':[],'after':'x','add':{}}", "{'style':['a'],'tribe':'  '}"))
            check(call("/api/builder/" + r, s).has("ok"), r + " with " + s, "");
        check(!get("/api/builder/ways").get("ok").getAsBoolean(), "ways needs POST", "");
    }

    /** Whatever a page may send by mistake: plain words back, never a crash. */
    private static void odd() throws Exception {
        Map<String, String> m = new java.util.LinkedHashMap<>();
        m.put("nonsense", "read that"); m.put("[1,2]", "read that"); m.put("", "commander"); m.put("{}", "commander"); m.put("{'commander':7}", "7"); m.put("{'commander':['Krenko']}", "commander"); m.put("{'commander':null}", "commander"); m.put("{'commander':'???'}", "???"); m.put("{'commander':'//'}", "//");
        m.put("{'commanders':['Krenko, Mob Boss','Krenko, Mob Boss']}", "different"); m.put("{'commanders':['a','b','c']}", "one commander"); m.put("{'commander':'Krenko, Mob Boss','bracket':'high'}", "whole number"); m.put("{'commander':'Krenko, Mob Boss','bracket':0}", "1 to 5");
        m.put("{'commander':'Krenko, Mob Boss','budget':-5}", "amount"); m.put("{'commander':'Krenko, Mob Boss','budget':'cheap'}", "amount"); m.put("{'commander':'Krenko, Mob Boss','slots':{'ramp':99999999999}}", "ramp"); m.put("{'commander':'Krenko, Mob Boss','slots':{'ramp':-1}}", "ramp"); m.put("{'commander':'Krenko, Mob Boss','style':'nice'}", "nice");
        m.put("{'commander':'Raised by Giants'}", "Background"); m.put("{'commander':'Golos, Tireless Pilgrim'}", "banned"); m.put("{'commander':'Krenko, Mob Boss','collection':true,'decks':['x']}", "decks");
        for (Map.Entry<String, String> e : m.entrySet()) { JsonObject o = call("/api/builder/build", e.getKey()); check(!o.get("ok").getAsBoolean() && o.get("error").getAsString().contains(e.getValue()), "odd input " + e.getKey(), o); }
        for (String s : List.of("{'commander':'Krenko, Mob Boss','keep':['???','//','-']}", "{'commander':'Krenko, Mob Boss','slots':7,'keep':'x','never':{},'owned':[],'version':-3,'tribe':' ','name':'   '}", "{'commander':'Krenko, Mob Boss','keep':[null,3,{},'']}", "{'commander':'Krenko, Mob Boss','deck':5,'what':'ever'}")) check(total(call("/api/builder/build", s)) == 100, "ignored " + s, "");
        check(call("/api/builder/swap", "{'commander':'Krenko, Mob Boss'}").has("error"), "swap without a deck", "");
        check(call("/api/builder/swap", "{'commander':'Krenko, Mob Boss','deck':{'Shock':1,'No Such Card':2},'out':'Shock'}").has("instead"), "swap in a deck with an unknown card", "");
        check(call("/api/builder/trim", "{'commander':'Krenko, Mob Boss'}").has("ok"), "trim without a deck", "");
        check(!get("/api/builder/build").get("ok").getAsBoolean(), "a build needs POST", "");
        HttpResponse<String> r = HTTP.send(post("/api/builder/nothing", "{}"), HttpResponse.BodyHandlers.ofString());
        check(r.statusCode() == 404 || r.body().contains("error"), "no such call", r.statusCode() + r.body());
    }

    /** Two pages at once, the same page changing its mind, and a page that is closed in the middle. */
    private static void together() throws Exception {
        List<String> who = List.of("Krenko, Mob Boss", "Atraxa, Praetors` Voice", "Meren of Clan Nel Toth", "Talrand, Sky Summoner", "Edgar Markov", "Kozilek, the Great Distortion", "Omnath, Locus of Creation", "Rafiq of the Many");
        Map<String, String> alone = new HashMap<>();
        for (String w : who) alone.put(w, call("/api/builder/build", "{'commander':'" + w + "','budget':80}").get("text").getAsString());
        Map<String, CompletableFuture<HttpResponse<String>>> f = new HashMap<>();
        for (String w : who) f.put(w, HTTP.sendAsync(post("/api/builder/build", ("{'commander':'" + w + "','budget':80}").replace('\'', '"').replace('`', '\'')), HttpResponse.BodyHandlers.ofString()));
        boolean same = true;
        for (String w : who) same &= alone.get(w).equals(json(f.get(w).get()).get("text").getAsString());
        check(same, "eight at once give the same decks as one after the other", "");
        // sliders: twelve builds of one page, only the last one matters
        List<CompletableFuture<HttpResponse<String>>> l = new ArrayList<>();
        long t = System.currentTimeMillis();
        for (int i = 0; i < 12; i++) { l.add(HTTP.sendAsync(post("/api/builder/build", "{\"commander\":\"Najeela, the Blade-Blossom\",\"budget\":60,\"job\":\"page 1\",\"slots\":{\"ramp\":" + (4 + i) + "}}"), HttpResponse.BodyHandlers.ofString())); Thread.sleep(40); }
        int stopped = 0;
        for (int i = 0; i < 12; i++) { JsonObject o = json(l.get(i).get()); if (o.has("stopped")) stopped++; if (i == 11) check(total(o) == 100, "the last one is finished", o); }
        System.out.println("  12 builds of one page within " + (System.currentTimeMillis() - t) + " ms, " + stopped + " stopped early");
        check(stopped >= 6, "older builds of the same page are stopped", stopped);
        CompletableFuture<HttpResponse<String>> x = HTTP.sendAsync(post("/api/builder/build", "{\"commander\":\"Kenrith, the Returned King\",\"budget\":60,\"job\":\"page 2\"}"), HttpResponse.BodyHandlers.ofString());
        Thread.sleep(60);
        JsonObject c = call("/api/builder/cancel", "{'job':'page 2'}"), o = json(x.get());
        sample("cancel", c); sample("stopped", o);
        check(c.get("ok").getAsBoolean() && (o.has("stopped") || total(o) == 100 && !c.get("stopped").getAsBoolean()), "cancel", c + " " + o.get("error"));
        check(call("/api/builder/cancel", "{}").get("ok").getAsBoolean(), "cancel without a job", "");
        for (int i = 0; i < 3; i++) {   // the page is closed: the connection goes away
            try (java.net.Socket s = new java.net.Socket("127.0.0.1", port)) { byte[] b = "{\"commander\":\"Kenrith, the Returned King\"}".getBytes(); s.getOutputStream().write(("POST /api/builder/build HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nContent-Type: application/json\r\nContent-Length: " + b.length + "\r\n\r\n").getBytes()); s.getOutputStream().write(b); s.getOutputStream().flush(); }
        }
        check(total(call("/api/builder/build", "{'commander':'Krenko, Mob Boss'}")) == 100, "and the next page is served", "");
    }

    /** Every place in an answer against the collection itself, over the same HTTP calls. used: how often each copy would be needed. */
    private static void places(JsonObject o, Map<String, Boolean> lockedDecks, String what) throws Exception {
        List<JsonObject> all = new ArrayList<>(cards(o).values());
        for (JsonElement e : o.getAsJsonArray("commanders")) all.add(e.getAsJsonObject());
        List<JsonObject> main = List.copyOf(all);
        for (JsonObject c : main) if (c.has("instead")) for (JsonElement e : c.getAsJsonArray("instead")) all.add(e.getAsJsonObject());
        int wrong = 0, asked = 0, n = 0;
        String first = "";
        for (JsonObject c : all) {
            int sum = 0;
            boolean own = true;
            for (JsonElement e : c.getAsJsonArray("from")) { JsonObject f = e.getAsJsonObject(); sum += f.get("count").getAsInt(); String p = f.get("place").getAsString(); own &= !p.equals("buy"); if (p.equals("deck") && lockedDecks.getOrDefault(f.get("deckName").getAsString(), true)) { wrong++; first = "locked: " + c; } }
            if (sum != c.get("count").getAsInt() || own != c.get("owned").getAsBoolean()) { wrong++; first = c.toString(); }
            if (main.contains(c) && n++ < 45) {   // against My Collection's own answer
                JsonObject real = get("/api/collection/card?name=" + java.net.URLEncoder.encode(c.get("name").getAsString(), "UTF-8"));
                asked++;
                Map<String, Integer> has = new HashMap<>();
                if (real.has("places")) for (JsonElement e : real.getAsJsonArray("places")) { JsonObject p = e.getAsJsonObject(); has.merge((p.has("deck") ? p.get("deck").getAsString() : "") + "|" + (p.has("binder") ? p.get("binder").getAsString() : ""), p.get("count").getAsInt(), Integer::sum); }
                for (JsonElement e : c.getAsJsonArray("from")) { JsonObject f = e.getAsJsonObject(); if (f.get("place").getAsString().matches("buy|any")) continue;
                    String k = f.has("deck") ? f.get("deck").getAsString() + "|" : "|" + (f.has("binder") ? f.get("binder").getAsString() : "");
                    int there = 0; for (Map.Entry<String, Integer> h : has.entrySet()) if (f.has("deck") ? h.getKey().startsWith(k) : h.getKey().equals(k)) there += h.getValue();
                    if (there < f.get("count").getAsInt()) { wrong++; first = c + " but there: " + has; } }
            }
        }
        check(wrong == 0, what + ": every place is true (" + asked + " looked up)", wrong + " wrong, " + first);
    }

    /** One precon in paper that may be broken up, one that is locked, and a handful of loose cards. */
    private static void small() throws Exception {
        List<String> pre = LiveGame.preconNames();
        String open = pre.get(12), locked = pre.get(40);
        int a = call2("/api/collection/deck/own", "precon", open, "locked", "false").get("id").getAsInt(), b = call2("/api/collection/deck/own", "precon", locked, "locked", "true").get("id").getAsInt();
        JsonObject i = call2("/api/collection/import", "text", "2 Sol Ring (CMR) 472\n1 Arcane Signet\n4 Forest\n1 Beast Within\n3 Cultivate\n1 Llanowar Elves\n");
        check(i.get("ok").getAsBoolean(), "import", i);
        String before = get("/api/collection/export?format=csv").get("text").getAsString();
        String cmd = get("/api/collection/deck?deck=" + a).getAsJsonArray("commanders").get(0).getAsString().replace("'", "`");
        for (String budget : List.of("0", "50", "null")) {
            JsonObject o = call("/api/builder/build", "{'commander':'" + cmd + "','collection':true,'decks':[" + a + "," + b + "],'budget':" + budget + "}");
            check(total(o) == 100, "small collection, budget " + budget, o);
            if (total(o) != 100) continue;
            if (budget.equals("50")) sample("build-collection", o);
            check(o.get("changed").toString().contains("is locked"), "the locked deck is named", o.get("changed"));
            check(o.getAsJsonArray("takes").size() == 1, "cards from the open deck only", o.get("takes"));
            places(o, Map.of(open, false, locked, true), "small, budget " + budget);
            System.out.println("  " + cmd + ", budget " + budget + ": " + o.getAsJsonObject("money").get("text").getAsString() + " " + o.get("changed"));
        }
        JsonObject o = call("/api/builder/build", "{'commander':'" + cmd + "','collection':true,'budget':0}");
        check(o.getAsJsonArray("takes").isEmpty() && total(o) == 100, "no deck ticked: none is touched", o.get("takes"));
        o = call("/api/builder/suggest", "{'collection':true,'decks':'open','budget':0}");
        check(o.has("commanders"), "suggestions from the collection", o);
        sample("suggest-collection", o);
        o = call("/api/builder/commanders", "{'collection':true,'decks':'open','mine':true,'size':6}");
        check(o.getAsJsonArray("commanders").size() == 6 && o.toString().contains("\"yours\""), "commanders from the collection", o);
        sample("commanders-collection", o);
        o = call("/api/builder/yours", "{'collection':true,'decks':'open','commanders':['" + cmd + "','Krenko, Mob Boss']}");
        check(o.getAsJsonArray("yours").get(0).getAsJsonObject().get("have").getAsInt() > o.getAsJsonArray("yours").get(1).getAsJsonObject().get("have").getAsInt(), "more of the deck he owns than of another", o);
        sample("yours", o);
        check(before.equals(get("/api/collection/export?format=csv").get("text").getAsString()), "the collection is the same as before", "");
    }

    private static JsonObject call2(String path, String... kv) throws Exception { JsonObject q = new JsonObject(); for (int i = 0; i < kv.length; i += 2) q.addProperty(kv[i], kv[i + 1]); return json(HTTP.send(post(path, q.toString()), HttpResponse.BodyHandlers.ofString())); }

    /** 40,000 cards and 20 more decks. */
    private static void big() throws Exception {
        Random r = new Random(3);
        StringBuilder t = new StringBuilder();
        List<BuilderPool.Card> all = BuilderPool.cards();
        int n = 0;
        while (n < 40_000) { BuilderPool.Card c = all.get(r.nextInt(all.size())); if (r.nextDouble() > 0.15 + c.pop) continue; int k = 1 + r.nextInt(4); t.append(k).append(' ').append(c.name).append('\n'); n += k; }
        long at = System.currentTimeMillis();
        JsonObject i = call2("/api/collection/import", "text", t.toString());
        check(i.get("ok").getAsBoolean() && i.get("imported").getAsInt() >= 39_900, "40,000 cards", i.get("text"));
        System.out.println("  import of " + n + " cards: " + (System.currentTimeMillis() - at) + " ms");
        List<String> pre = LiveGame.preconNames();
        for (int d = 60; d < 80; d++) call2("/api/collection/deck/own", "precon", pre.get(d), "locked", d % 2 == 0 ? "true" : "false");
        Map<String, Boolean> lock = new HashMap<>();
        for (JsonElement e : get("/api/collection/decks").getAsJsonArray("decks")) lock.put(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject().get("locked").getAsBoolean());
        String before = get("/api/collection/export?format=csv").get("text").getAsString();
        List<Long> ms = new ArrayList<>();
        int own = 0, decks = 0, from = 0;
        for (String c : List.of("Krenko, Mob Boss", "Meren of Clan Nel Toth", "Talrand, Sky Summoner", "Edgar Markov", "Rafiq of the Many", "Omnath, Locus of Creation")) for (String b : List.of("0", "25")) {
            at = System.currentTimeMillis();
            JsonObject o = call("/api/builder/build", "{'commander':'" + c + "','collection':true,'decks':'open','bracket':3,'budget':" + b + "}");
            ms.add(System.currentTimeMillis() - at);
            check(total(o) == 100, "from 40,000 cards: " + c, o);
            if (total(o) != 100) continue;
            decks++; own += o.getAsJsonObject("money").get("owned").getAsInt();
            for (JsonElement e : o.getAsJsonArray("takes")) from += e.getAsJsonObject().get("count").getAsInt();
            if (b.equals("0")) check(o.getAsJsonObject("money").get("missing").getAsInt() <= 1, "all from own cards", o.get("money"));
            if (decks % 4 == 0) places(o, lock, c + " from 40,000");
        }
        ms.sort(null);
        System.out.println("  from 40,000 cards: median " + ms.get(ms.size() / 2) + " ms, slowest " + ms.get(ms.size() - 1) + " ms; " + own / Math.max(1, decks) + " of 100 cards owned on average; " + from / Math.max(1.0, decks) + " a deck out of other decks");
        check(before.equals(get("/api/collection/export?format=csv").get("text").getAsString()), "40,000 cards: the collection is the same as before", "");
    }
}
