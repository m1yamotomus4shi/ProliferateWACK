// Proliferate fork: continuing a saved game (SavedGame.java, SavedRoom.java). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import forge.deck.Deck;
import forge.game.GameType;

/** java bridge/Launcher.java test savedGame: AI pods, saved, begun again from the save and saved once more: the same table. */
final class SavedGameTests {
    private static final String[] REFS = {"on", "with"}, LISTS = {"mem", "imprint", "chosen"};

    private static JsonObject play(List<Deck> decks, long seed, int turns, JsonObject from, List<JsonObject> saves) throws Exception {
        List<LiveGame.Seat> seats = new ArrayList<>();
        for (int i = 0; i < decks.size(); i++) seats.add(new LiveGame.Seat("P" + i, decks.get(i).getName(), null, decks.get(i)));
        return LiveGame.play(null, seats, seed, null, GameType.Commander, turns, 240, new Shortcuts.Options(false, false, 1, false),
                AiStyles.Setup.NONE, null, new SavedGame.Keep(from, saves::add));
    }

    /** Card ids are new in the continued game: numbered by where the cards lie. Links to cards that are gone say nothing. */
    static JsonObject plain(JsonObject save) {
        JsonObject o = save.deepCopy();
        o.remove("lost");
        Map<Integer, Integer> at = new HashMap<>();
        List<JsonObject> cards = new ArrayList<>();
        for (JsonElement p : o.getAsJsonArray("players")) if (p.getAsJsonObject().has("zones"))
            for (Map.Entry<String, JsonElement> z : p.getAsJsonObject().getAsJsonObject("zones").entrySet())
                for (JsonElement c : z.getValue().getAsJsonArray()) { cards.add(c.getAsJsonObject()); at.put(c.getAsJsonObject().get("i").getAsInt(), at.size()); }
        for (JsonObject c : cards) {
            c.add("i", new JsonPrimitive(at.get(c.get("i").getAsInt())));
            for (String r : REFS) if (c.has(r)) { Integer n = at.get(c.get(r).getAsInt()); if (n == null) c.remove(r); else c.addProperty(r, n); }
            for (String l : LISTS) if (c.has(l)) {
                JsonArray a = new JsonArray();
                for (JsonElement e : c.getAsJsonArray(l)) if (at.containsKey(e.getAsInt())) a.add(at.get(e.getAsInt()));
                if (a.isEmpty()) c.remove(l); else c.add(l, a);
            }
        }
        return o;
    }

    /** Every difference, one line each. */
    static void differences(String where, JsonElement a, JsonElement b, List<String> out) {
        if (a == null || b == null) { out.add(where + ": " + a + " -> " + b); return; }
        if (a.isJsonObject() && b.isJsonObject()) {
            java.util.Set<String> keys = new java.util.TreeSet<>(a.getAsJsonObject().keySet());
            keys.addAll(b.getAsJsonObject().keySet());
            String name = a.getAsJsonObject().has("n") && a.getAsJsonObject().has("i") ? where + "[" + a.getAsJsonObject().get("n").getAsString() + "]" : where;
            for (String k : keys) differences(name + "." + k, a.getAsJsonObject().get(k), b.getAsJsonObject().get(k), out);
        } else if (a.isJsonArray() && b.isJsonArray() && a.getAsJsonArray().size() == b.getAsJsonArray().size()) {
            for (int i = 0; i < a.getAsJsonArray().size(); i++) differences(where + "/" + i, a.getAsJsonArray().get(i), b.getAsJsonArray().get(i), out);
        } else if (!a.equals(b)) out.add(where + ": " + a + " -> " + b);
    }

    static void roundTrip() throws Exception {
        LiveGame.initForge();
        int games = Integer.getInteger("savedGames", 3), turns = Integer.getInteger("savedTurns", 28);
        long seed = Long.getLong("savedSeed", 11);
        File[] all = new File(LiveGame.PRECONS).listFiles((d, n) -> n.endsWith(".dck"));
        java.util.Arrays.sort(all);
        SavedGame.probe = (c, o) -> {   // size, words, number of abilities as the players see them
            List<String> words = new ArrayList<>();
            c.getKeywords().forEach(k -> words.add(k.getOriginal()));
            java.util.Collections.sort(words);
            o.addProperty("~", (c.isCreature() ? c.getNetPower() + "/" + c.getNetToughness() + " " : "") + c.getType() + " " + c.getColor() + " " + words
                    + " " + c.getTriggers().size() + "t" + c.getStaticAbilities().size() + "s" + c.getSpellAbilities().size() + "a");
        };
        TreeMap<String, Integer> kinds = new TreeMap<>();
        for (int g = 0; g < games; g++) {
            long seedNow = seed + g;
            Random r = new Random(seedNow);
            List<Deck> decks = new ArrayList<>();
            for (int i = 0; i < 4; i++) decks.add(DeckImport.readDck(all[r.nextInt(all.length)]));
            List<JsonObject> saves = new ArrayList<>();
            play(decks, seed + g, turns, null, saves);
            JsonObject last = com.google.gson.JsonParser.parseString(saves.get(saves.size() - 1).toString()).getAsJsonObject();   // as from the file
            List<JsonObject> again = new ArrayList<>();
            JsonObject result = play(decks, seed + g + 1000, last.get("turn").getAsInt() + 5, last, again);
            List<String> diff = new ArrayList<>();
            differences("", plain(last), plain(again.get(0)), diff);
            List<String> looks = new ArrayList<>(diff);
            looks.removeIf(l -> !l.contains(".~:"));   // told, not judged: an effect that lasted longer than its turn is gone
            diff.removeAll(looks);
            looks.forEach(l -> System.out.println("      looks different, seed " + seedNow + ": " + l));
            int cards = 0;
            for (JsonElement p : last.getAsJsonArray("players")) if (p.getAsJsonObject().has("zones")) for (Map.Entry<String, JsonElement> z : p.getAsJsonObject().getAsJsonObject("zones").entrySet())
                for (JsonElement c : z.getValue().getAsJsonArray()) { cards++; for (String k : c.getAsJsonObject().keySet()) kinds.merge(z.getKey().charAt(0) + "." + k, 1, Integer::sum); }
            LiveTests.check(diff.isEmpty(), "seed " + (seed + g) + ", turn " + last.get("turn") + ": the same " + cards + " cards, life, counters and links"
                    + (diff.isEmpty() ? "" : "\n      " + String.join("\n      ", diff.subList(0, Math.min(25, diff.size())))));
            LiveTests.check(again.size() >= 2 && result.get("turns").getAsInt() > last.get("turn").getAsInt() || result.has("winner") && !result.get("winner").isJsonNull(), "and it plays on (" + again.size() + " more turns)");
            if (last.has("lost")) System.out.println("      not kept: " + last.get("lost"));
        }
        System.out.println("      compared: " + kinds);
    }

    // ------------------------------------------------------------------ the room

    private static AppServer server(java.nio.file.Path decks, int lan) throws Exception {
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        return app;
    }

    private static WebSocketClientChannel hostTable(String url, int seed) throws Exception {
        WebSocketClientChannel t = new WebSocketClientChannel(url, 1);
        RandomPolicy policy = new RandomPolicy(seed);
        Thread run = new Thread(() -> {
            JsonObject m;
            while ((m = t.receive()) != null) {
                JsonObject r = policy.onMessage(m);
                if (r != null && !r.has("concede")) t.send(r);
            }
        }, "host-table");
        run.setDaemon(true);
        run.start();
        return t;
    }

    private static int savedTurn(OnlineHost on, java.nio.file.Path file) {
        try { return com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject().getAsJsonObject("game").get("turn").getAsInt(); }
        catch (Exception e) { return 0; }
    }

    /** test savedRoom: the host's app goes away in the middle, a new one opens the same room and the friend sits down again. */
    static void room() throws Exception {
        java.nio.file.Path tmp = java.nio.file.Files.createTempDirectory("proliferate-saved-test"), decks = tmp.resolve("my-decks"), file = tmp.resolve("friends-game.json");
        java.nio.file.Files.createDirectories(decks);
        int lan = OnlineTests.freePort();
        AppServer app = server(decks, lan);
        OnlineHost on = app.online();
        LiveTests.check(on.savedInfo().get("saved").isJsonNull(), "nothing to continue at first");
        try {
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'precon':'Mutant Menace'},'seats':[{'kind':'friend'}],'lan':true,'online':false}"));
            String code = h.get("code").getAsString(), url = "ws://127.0.0.1:" + lan + "/r/" + code;
            OnlineTests.Ws gus = OnlineTests.Ws.open(url);
            gus.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'Gus','v':1}"));
            String key = ScriptPolicy.str(gus.nextOfType("lobby", 15000), "key");
            gus.send(OnlineTests.obj("{'type':'deck','random':true}"));
            LiveTests.check(gus.nextOfType("deckOk", 15000) != null, "Gus has a deck");
            gus.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "Gus is ready");
            JsonObject st = on.start(new JsonObject());
            hostTable(st.get("ws").getAsString(), 7);
            OnlineTests.Table t = new OnlineTests.Table("Gus", 11);
            t.ws = OnlineTests.Ws.open(url);
            t.run();
            t.ws.send("{\"type\":\"join\",\"token\":\"" + ScriptPolicy.str(gus.nextOfType("start", 5000), "token") + "\"}");
            OnlineTests.waitFor(() -> savedTurn(on, file) >= 7 || t.gameOver, 90000, () -> "seven turns are played and saved: " + savedTurn(on, file));
            app.stop("gone");   // the app closes: nobody says a turn is over any more
            on.stopHosting("gone");
            Thread.sleep(1500);
            JsonObject saved = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
            JsonArray was = saved.getAsJsonObject("game").getAsJsonArray("players");
            int turn = saved.getAsJsonObject("game").get("turn").getAsInt();
            LiveTests.check(!was.get(0).getAsJsonObject().has("out") && !was.get(1).getAsJsonObject().has("out"), "closing the app is not saved as giving up");

            AppServer app2 = server(decks, lan);
            OnlineHost on2 = app2.online();
            JsonObject offer = on2.savedInfo().getAsJsonObject("saved");
            LiveTests.check(offer.get("turn").getAsInt() == turn && offer.toString().contains("Gus") && !offer.toString().contains(key), "the new app offers it, without the seat's key: " + offer);
            JsonObject r = on2.resume(OnlineTests.obj("{'lan':true}"));
            LiveTests.check(code.equals(ScriptPolicy.str(r, "code")) && r.has("resume"), "the room has the same code");
            LiveTests.check(on2.start(new JsonObject()).has("notReady"), "Gus is not back yet");
            OnlineTests.Ws eve = OnlineTests.Ws.open(url);
            eve.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'Eve','v':1}"));
            LiveTests.check(ScriptPolicy.str(eve.nextOfType("refused", 5000), "text").contains("Gus"), "somebody else is told whose seat it is");
            OnlineTests.Ws back = OnlineTests.Ws.open(url);
            back.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'Gus','key':'" + key + "','v':1}"));
            LiveTests.check(back.nextOfType("lobby", 5000).get("resumeTurn").getAsInt() == turn, "Gus's lobby says which turn");
            JsonObject go = on2.start(new JsonObject());
            LiveTests.check(go.has("ws"), "it goes on: " + go);
            hostTable(go.get("ws").getAsString(), 8);
            OnlineTests.Table t2 = new OnlineTests.Table("Gus", 12);
            t2.ws = OnlineTests.Ws.open(url);
            t2.run();
            t2.ws.send("{\"type\":\"join\",\"token\":\"" + ScriptPolicy.str(back.nextOfType("start", 5000), "token") + "\"}");
            OnlineTests.waitFor(() -> t2.lastWelcome != null, 20000, "Gus sits down again");
            LiveTests.check(t2.lastWelcome.get("seat").getAsInt() == 2, "in his seat");
            OnlineTests.waitFor(() -> savedTurn(on2, file) > turn && t2.decisions > 0 || t2.gameOver, 90000, () -> "they play on, and it is saved again: " + savedTurn(on2, file));
            LiveTests.check(t2.leak == null, "nobody sees another hand: " + t2.leak);
            LiveTests.check(on2.kick(ScriptPolicy.str(OnlineTests.hostSeat(on2, "Gus"), "id")).get("ok").getAsBoolean(), "the host ends it: Gus's seat concedes");
            OnlineTests.waitFor(() -> !java.nio.file.Files.exists(file), 60000, "a game played to its end is not offered again");
            app2.stop("test over");
            on2.stopHosting("test over");
        } finally {
            on.stopHosting("test over");
        }
    }

    private static OnlineTests.Ws join(String url, String code, String name, String key) {
        OnlineTests.Ws w = OnlineTests.Ws.open(url);
        w.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'" + name + "','key':'" + key + "','v':1}"));
        return w;
    }

    private static void ready(OnlineHost on, OnlineTests.Ws w, String name, boolean deck) throws Exception {
        if (deck) {
            w.send(OnlineTests.obj("{'type':'deck','random':true}"));
            LiveTests.check(w.nextOfType("deckOk", 15000) != null, name + " has a deck");
        }
        w.send(OnlineTests.obj("{'type':'ready','ready':true}"));
        OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, name).get("ready").getAsBoolean(), 8000, name + " is ready");
    }

    /** test roomAgain: a finished game lets go of everybody: no forced rematch, the room opens again for whoever wants. */
    static void again() throws Exception {
        int lan = OnlineTests.freePort();
        AppServer app = server(java.nio.file.Files.createTempDirectory("proliferate-again-test").resolve("my-decks"), lan);
        OnlineHost on = app.online();
        try {
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'precon':'Mutant Menace'},'seats':[{'kind':'friend'}],'lan':true,'online':false}"));
            String code = h.get("code").getAsString(), url = "ws://127.0.0.1:" + lan + "/r/" + code;
            OnlineTests.Ws gus = join(url, code, "Gus", "");
            String key = ScriptPolicy.str(gus.nextOfType("lobby", 15000), "key");
            ready(on, gus, "Gus", true);
            for (int game = 1; game <= 2; game++) {
                JsonObject st = on.start(new JsonObject());
                LiveTests.check(st.has("ws"), "game " + game + " starts: " + st);
                WebSocketClientChannel host = hostTable(st.get("ws").getAsString(), 7);
                String token = ScriptPolicy.str(gus.nextOfType("start", 5000), "token");
                OnlineTests.Ws t = OnlineTests.Ws.open(url);
                t.send("{\"type\":\"join\",\"token\":\"" + token + "\"}");
                LiveTests.check(t.nextOfType("welcome", 20000) != null, "Gus is at the table");
                Thread.sleep(500);
                t.send("{\"concede\":true}");
                LiveTests.check(t.nextOfType("gameOver", 30000) != null, "Gus gives up: the game is over");
                JsonObject end = t.nextOfType("ended", 10000);
                LiveTests.check(end != null && end.has("room") && t.waitClosed(5000), "his table is let go, back to the room: " + end);
                try { host.send(OnlineTests.obj("{'type':'newGame'}")); } catch (RuntimeException e) { /* closed already: an old Rematch button reaches nobody */ }
                OnlineTests.waitFor(() -> !on.hostView().get("started").getAsBoolean() && !OnlineTests.hostSeat(on, "Gus").has("inGame"), 8000, "the room is open again");
                LiveTests.check(on.start(new JsonObject()).has("notReady"), "nobody is taken along without saying so");
                OnlineTests.Ws late = OnlineTests.Ws.open(url);
                late.send("{\"type\":\"join\",\"token\":\"" + token + "\"}");
                LiveTests.check(late.nextOfType("ended", 5000) != null && late.waitClosed(5000), "a table that comes back late is told it is over");
                OnlineTests.Ws old = OnlineTests.Ws.open(url);
                old.send("{\"type\":\"join\",\"token\":\"a-seat-from-before-the-host-restarted\"}");
                LiveTests.check(old.nextOfType("ended", 5000) != null && old.waitClosed(5000), "and so is one whose seat nobody knows");
                if (game == 1) {   // Gus closes everything and comes back: his seat, his deck
                    gus.abort();
                    OnlineTests.waitFor(() -> !OnlineTests.hostSeat(on, "Gus").get("connected").getAsBoolean(), 8000, "Gus is away");
                    gus = join(url, code, "Gus", key);
                    LiveTests.check(gus.nextOfType("lobby", 5000) != null, "Gus is back in the room");
                    ready(on, gus, "Gus", false);
                }
            }
            gus.send(OnlineTests.obj("{'type':'leave'}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus") == null, 8000, "Gus leaves");
            OnlineTests.Ws ida = join(url, code, "Ida", "");
            LiveTests.check(ida.nextOfType("lobby", 5000) != null, "and somebody else can have the seat");
            // Gus goes in the middle of a game: his seat is free when it ends, whichever way
            ready(on, ida, "Ida", true);
            LiveTests.check(on.start(new JsonObject()).has("ws"), "game 3");
            ida.nextOfType("start", 5000);
            ida.send(OnlineTests.obj("{'type':'leave'}"));
            Thread.sleep(300);
            app.stop("stopped");
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Ida") == null && !on.hostView().get("started").getAsBoolean(), 8000, "a stopped game opens the room too");
        } finally {
            on.stopHosting("test over");
            app.stop("test over");
        }
    }
}
