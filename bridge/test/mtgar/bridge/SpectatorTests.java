// Proliferate fork: seats while the room is open, and people who only watch (OnlineHost, Onlookers, WebSocketServer.watch). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import forge.game.GameType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** java bridge/Launcher.java test roomSeats spectatorSees spectatorRoom */
final class SpectatorTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static JsonObject o(String s) { return OnlineTests.obj(s); }
    private static boolean ok(JsonObject v) { return v.get("ok").getAsBoolean(); }

    /** "host ai friend:Gus open | Ida" */
    private static String table(JsonObject v) {
        List<String> a = new ArrayList<>();
        for (JsonElement e : v.getAsJsonArray("seats")) {
            JsonObject s = e.getAsJsonObject();
            String k = ScriptPolicy.str(s, "kind");
            a.add(k.equals("friend") ? ScriptPolicy.str(s, "name") : k);
        }
        List<String> w = new ArrayList<>();
        for (JsonElement e : v.getAsJsonArray("watchers")) w.add(ScriptPolicy.str(e.getAsJsonObject(), "name"));
        return String.join(" ", a) + (w.isEmpty() ? "" : " | " + w.stream().sorted().collect(Collectors.joining(" ")));
    }
    private static void now(OnlineHost on, String want) throws InterruptedException {
        OnlineTests.waitFor(() -> table(on.hostView()).equals(want), 8000, () -> "the table is \"" + want + "\", not \"" + table(on.hostView()) + "\"");
    }
    private static String id(OnlineHost on, String name) {
        JsonObject v = on.hostView();
        for (String list : new String[] {"seats", "watchers"}) for (JsonElement e : v.getAsJsonArray(list))
            if (name.equals(ScriptPolicy.str(e.getAsJsonObject(), "name"))) return ScriptPolicy.str(e.getAsJsonObject(), "id");
        return "";
    }
    private static OnlineTests.Ws hello(String url, String code, String name, String more) {
        OnlineTests.Ws w = OnlineTests.Ws.open(url);
        w.send(o("{'type':'hello','room':'" + code + "','name':'" + name + "','v':1" + more + "}"));
        return w;
    }

    /** The host changes the seats while the room is open; a friend takes an AI's place, and the AI is back when they go. */
    static void seats() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-seats-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        try {
            JsonObject h = on.host(o("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'ai','deck':{'precon':'Mutant Menace'}},{'kind':'ai'}],'lan':true,'online':false}"));
            check(ok(h) && table(h).equals("host ai ai"), "a room with only AIs in it opens: " + h);
            String code = h.get("code").getAsString(), url = "ws://127.0.0.1:" + lan + "/r/" + code;
            OnlineTests.Ws gus = hello(url, code, "Gus", "");
            JsonObject lob = gus.nextOfType("lobby", 15000);
            check(lob != null && !lob.has("watching"), "a friend comes in although every seat was an AI's: " + lob);
            now(on, "host ai Gus");
            OnlineTests.Ws ida = hello(url, code, "Ida", "");
            now(on, "host Ida Gus");
            JsonObject no = hello(url, code, "Max", "").nextOfType("refused", 8000);
            check(no != null && no.get("canWatch").getAsBoolean(), "with a person on every seat the next one may watch: " + no);
            OnlineTests.Ws max = hello(url, code, "Max", ",'watch':true");
            JsonObject w = max.nextOfType("lobby", 8000);
            check(w != null && w.get("watching").getAsBoolean() && !w.get("canSit").getAsBoolean() && !w.has("playing"), "and does: " + w);
            now(on, "host Ida Gus | Max");
            max.send(o("{'type':'watch','watch':false}"));
            check(max.nextOfType("notice", 5000) != null, "no seat is free for them yet");
            ida.send(o("{'type':'leave'}"));
            now(on, "host ai Gus | Max");
            check(on.hostView().getAsJsonArray("seats").get(1).toString().contains("Mutant Menace"), "the AI is back, with its deck");
            max.send(o("{'type':'watch','watch':false}"));
            now(on, "host Max Gus");
            check(ok(on.hostMoves(o("{'id':'" + id(on, "Gus") + "','watch':true}"))), "the host lets Gus watch");
            now(on, "host Max ai | Gus");
            check(ok(on.hostSeats(o("{'op':'add','kind':'friend'}"))) && ok(on.hostSeats(o("{'op':'add','kind':'ai'}"))) && ok(on.hostSeats(o("{'op':'add','kind':'ai'}"))), "three more seats");
            now(on, "host Max ai open ai ai | Gus");
            check(!ok(on.hostSeats(o("{'op':'add','kind':'ai'}"))), "six players at most");
            check(!ok(on.hostSeats(o("{'op':'remove','seat':2}"))) && !ok(on.hostSeats(o("{'op':'set','seat':2,'kind':'ai'}"))) && !ok(on.hostSeats(o("{'op':'remove','seat':9}"))), "a seat with a person on it stays, and there is no seat 9");
            check(ok(on.hostSeats(o("{'op':'remove','seat':6}"))) && ok(on.hostSeats(o("{'op':'set','seat':4,'kind':'ai'}"))) && ok(on.hostSeats(o("{'op':'set','seat':3,'kind':'friend'}"))), "fewer, and other ones");
            now(on, "host Max open ai ai | Gus");
            check(ok(on.hostMoves(o("{'id':'" + id(on, "Gus") + "','watch':false}"))), "Gus gets a seat again");
            now(on, "host Max Gus ai ai");
            JsonObject again = on.host(o("{'name':'Hana','format':'commander','houseRules':true,'keepSeats':true,'deck':{'random':true},'seats':[{'kind':'ai'}],'lan':true,'online':false}"));
            check(ok(again) && again.get("houseRules").getAsBoolean() && table(again).equals("host Max Gus ai ai"), "another rule leaves the seats alone: " + table(again));
            again = on.host(o("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'}],'lan':true,'online':false}"));
            check(table(again).equals("host Max | Gus"), "a smaller table: who has no seat watches: " + table(again));
            check(!ok(on.hostSeats(o("{'op':'remove','seat':2}"))), "two players at least");
            on.kick(id(on, "Gus"));
            check(gus.nextOfType("kicked", 5000) != null, "a spectator can be shown out");
            now(on, "host Max");
        } finally {
            on.stopHosting("test over");
        }
    }

    /** The channel of seat 1 of a game that can be watched. */
    private record Watched(Channel in, Onlookers onlookers) implements Channel {
        @Override public void send(JsonObject m) { in.send(m); }
        @Override public JsonObject receive() { return in.receive(); }
        @Override public JsonObject takeSaid() { return in.takeSaid(); }
    }

    /** OnlineTests.hiddenInfo once more, for somebody who only watches: the open board, and nothing of anybody's hidden cards. */
    static void sees() throws Exception {
        List<String> scenario = List.of("turn=1", "activeplayer=p2", "activephase=MAIN1",
                "p0life=20", "p0hand=Colossal Dreadmaw;Divination;Abzan Guide", "p0battlefield=Forest;Island;Forest;Ainok Tracker|FaceDown", "p0exile=Saw It Coming|Foretold", "p0graveyard=Bog Imp",
                "p0library=Serra Angel;Serra Angel;Serra Angel;Serra Angel;Serra Angel;Serra Angel;Serra Angel;Serra Angel",
                "p1life=20", "p1hand=Hill Giant;Shock", "p1battlefield=Mountain;Icefeather Aven|FaceDown", "p1library=Air Elemental;Air Elemental;Air Elemental;Air Elemental;Air Elemental;Air Elemental;Air Elemental;Air Elemental",
                "p2life=20", "p2hand=Craw Wurm;Craw Wurm", "p2battlefield=Mountain", "p2library=Swamp;Swamp;Swamp;Swamp;Swamp;Swamp;Swamp;Swamp");
        List<JsonObject> got = new ArrayList<>();
        int[] kept = {0};
        boolean[] here = {true};
        Onlookers on = new Onlookers(new Onlookers.Out() {
            @Override public boolean anyone() { return here[0]; }
            @Override public synchronized void send(JsonObject m) { got.add(m.deepCopy()); }
            @Override public void keep(JsonObject state) { kept[0]++; got.add(state.deepCopy()); }
        });
        for (boolean watched : new boolean[] {true, false}) {
            here[0] = watched;
            got.clear();
            ScriptPolicy a = LiveTests.policy(), b = LiveTests.policy();
            List<LiveGame.Seat> seats = List.of(new LiveGame.Seat("Ann", "mono-green.dck", new Watched(LiveTests.connect(a), on)),
                    new LiveGame.Seat("Ben", "mono-red.dck", LiveTests.connect(b)), new LiveGame.Seat("Cora", "mono-red.dck", null));
            LiveGame.play(LiveTests.decksDir(), seats, 42, scenario, GameType.Constructed, 3);
            String all = got.toString();
            for (String n : OnlineTests.A_HIDDEN) check(!all.contains(n), "never Ann's hidden card " + n);
            for (String n : OnlineTests.B_HIDDEN) check(!all.contains(n), "never Ben's hidden card " + n);
            check(!all.contains("Craw Wurm") && !all.contains("Swamp"), "nor the AI's");
            check(all.contains("Bog Imp"), "but a graveyard lies open");
            if (!watched) { check(kept[0] > 0, "with nobody there, the board is kept for whoever comes"); continue; }
            check(kept[0] == 0 && got.size() > 20, "messages: " + got.size());
            JsonObject last = got.get(got.size() - 1);
            check("gameOver".equals(ScriptPolicy.str(last, "type")) && last.has("state") && !last.has("stats"), "the result comes last, with the board");
            int states = 0;
            for (JsonObject m : got) {
                String type = ScriptPolicy.str(m, "type");
                check(!type.equals("decision") && !m.has("options"), "nobody asks a spectator anything: " + type);
                if (!m.has("state")) continue;
                states++;
                JsonObject st = m.getAsJsonObject("state");
                check(st.get("spectator").getAsBoolean() && "Ann".equals(ScriptPolicy.str(st, "you")), "seen from the host's side");
                for (JsonElement p : st.getAsJsonArray("players")) check(!p.getAsJsonObject().has("hand") && !p.getAsJsonObject().has("mayPlay") && p.getAsJsonObject().has("handSize"), "hands are only counted");
            }
            check(states > 10 && got.stream().anyMatch(m -> OnlineTests.hasFaceDown(m, "Ann", "battlefield") && OnlineTests.hasFaceDown(m, "Ann", "exile")), "face-down cards are face down");
            check(got.stream().anyMatch(m -> m.has("log") && m.getAsJsonArray("log").size() > 0), "with the log");
            System.out.println("  a spectator got " + got.size() + " messages, " + states + " boards");
        }
    }

    /** A real room: somebody watches from the start, somebody else from the middle; they point at cards, and that is all they can do. */
    static void room() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-watch-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        OnlineTests.Ws host = null;
        try {
            JsonObject h = on.host(o("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'ai'},{'kind':'ai'}],'lan':true,'online':false}"));
            String code = h.get("code").getAsString(), url = "ws://127.0.0.1:" + lan + "/r/" + code;
            OnlineTests.Ws gus = hello(url, code, "Gus", "");
            gus.send(o("{'type':'deck','random':true}"));
            check(gus.nextOfType("deckOk", 20000) != null, "Gus has a deck");
            gus.send(o("{'type':'ready','ready':true}"));
            OnlineTests.Ws ida = hello(url, code, "Ida", ",'watch':true"), old = hello(url, code, "Old", "");
            now(on, "host Old Gus | Ida");
            on.hostMoves(o("{'id':'" + id(on, "Old") + "','watch':true}"));   // an app that can't show it
            now(on, "host ai Gus | Ida Old");
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "ready");
            JsonObject st = on.start(new JsonObject());
            check(st.has("ws"), "spectators don't have to be ready: " + st);
            JsonObject go = ida.nextOfType("start", 8000), play = gus.nextOfType("start", 8000);
            check(go.get("watch").getAsBoolean() && go.get("seat").getAsInt() == 0 && !play.has("watch"), "Ida's page opens the table to watch: " + go);
            check(old.nextOfType("start", 700) == null, "an app without that stays in the room");

            RandomPolicy hp = new RandomPolicy(5), gp = new RandomPolicy(6);
            host = OnlineTests.Ws.open(st.get("ws").getAsString());
            host.send(o("{'type':'join','seat':1}"));
            OnlineTests.Ws friend = OnlineTests.Ws.open(url), table = OnlineTests.Ws.open(url), raw = OnlineTests.Ws.open(st.get("ws").getAsString());
            friend.send(o("{'type':'join','token':'" + play.get("token").getAsString() + "'}"));
            raw.send(o("{'type':'watch','key':'guess','name':'x'}"));
            check(raw.nextOfType("error", 5000) != null, "the game itself lets nobody watch without its key");
            table.send(o("{'type':'join','token':'" + go.get("token").getAsString() + "'}"));
            JsonObject welcome = table.nextOfType("welcome", 15000);
            check(welcome != null && welcome.get("spectator").getAsBoolean() && !welcome.has("token"), "welcome to a spectator: " + welcome);

            JsonObject[] board = {null};
            StringBuilder hands = new StringBuilder();
            int[] waiting = {0};
            OnlineTests.Ws h2 = host;
            pump(h2, hp, friend, gp, 60000, () -> {
                for (String t; (t = table.in.poll()) != null; ) {
                    JsonObject m = JsonParser.parseString(t).getAsJsonObject();
                    String type = ScriptPolicy.str(m, "type");
                    if (type.equals("decision")) hands.append("a decision; ");
                    if (type.equals("waitingFor")) waiting[0]++;
                    if (!m.has("state")) continue;
                    board[0] = m.getAsJsonObject("state");
                    for (JsonElement p : board[0].getAsJsonArray("players")) if (p.getAsJsonObject().has("hand")) hands.append(p.getAsJsonObject().get("name")).append("; ");
                }
                return board[0] != null && board[0].get("turn").getAsInt() >= 2 && waiting[0] > 0;
            });
            check(board[0] != null && board[0].get("turn").getAsInt() >= 2, "the board moves for Ida too: " + (board[0] == null ? null : board[0].get("turn")));
            check(hands.length() == 0, "and shows no hand: " + hands);
            check(waiting[0] > 0, "she sees who is thinking");

            // what a spectator sends does nothing, except pointing at a card
            for (String s : new String[] {"{'choose':0,'seq':1}", "{'concede':true}", "{'type':'settings','smartStops':{'pause':true}}", "{'type':'newGame'}", "{'type':'react','r':'gg'}", "{'type':'chat','text':'he has a Counterspell'}"}) table.send(o(s));
            drain(h2, hp, 300);
            drain(friend, gp, 300);
            int id = board[0].getAsJsonArray("players").get(0).getAsJsonObject().getAsJsonArray("command").get(0).getAsJsonObject().get("id").getAsInt();
            table.send(o("{'type':'ping','card':" + id + "}"));
            JsonObject p1 = next(h2, hp, "ping"), p2 = next(friend, gp, "ping"), p3 = table.nextOfType("ping", 5000);
            check(p1 != null && p2 != null && "Ida".equals(ScriptPolicy.str(p1, "by")) && p1.get("spectator").getAsBoolean() && !p2.get("mine").getAsBoolean() && p3 != null && p3.get("mine").getAsBoolean(), "everybody sees where Ida points: " + p1 + p2 + p3);
            friend.send(o("{'type':'ping','card':" + id + "}"));
            JsonObject back = table.nextOfType("ping", 5000);
            check(back != null && "Gus".equals(ScriptPolicy.str(back, "by")), "and Ida sees where Gus points");
            check(!on.hostView().toString().contains("Counterspell"), "nothing she writes meanwhile is passed on");
            ida.send(o("{'type':'chat','text':'he has a Counterspell'}"));
            check(ida.nextOfType("notice", 5000) != null && !on.hostView().toString().contains("Counterspell"), "not from the lobby either");
            ida.send(o("{'type':'music','op':'add','id':'abcdefghijk'}"));
            check(ida.nextOfType("musicError", 5000) != null, "the music is the players'");

            // somebody comes in the middle, and gets the board although nobody plays on right now
            JsonObject late = hello(url, code, "Jo", "").nextOfType("refused", 5000);
            check(late != null && late.get("canWatch").getAsBoolean(), "too late to play, not to watch: " + late);
            OnlineTests.Ws jo = hello(url, code, "Jo", ",'watch':true");
            JsonObject js = jo.nextOfType("start", 8000);
            OnlineTests.Ws joTable = OnlineTests.Ws.open(url);
            joTable.send(o("{'type':'join','token':'" + js.get("token").getAsString() + "'}"));
            JsonObject jw = joTable.nextOfType("welcome", 10000);
            check(jw != null && jw.has("state") && jw.getAsJsonObject("state").get("turn").getAsInt() >= 2, "Jo sees the board at once");
            check(on.hostSeats(o("{'op':'add','kind':'ai'}")).has("error") && on.hostView().get("started").getAsBoolean(), "the seats stay while the game runs");
            jo.send(o("{'type':'leave'}"));
            check(joTable.nextOfType("ended", 5000) != null, "who leaves the room leaves the table");

            app.stop("The host ended the game.");
            check(table.nextOfType("ended", 10000) != null && table.waitClosed(5000) && table.closeCode == 4001, "the end of the game is the end for spectators: " + table.closeCode);
            OnlineTests.waitFor(() -> !on.hostView().get("started").getAsBoolean(), 8000, "the room is open again");
            ida.send(o("{'type':'watch','watch':false}"));
            now(on, "host Ida Gus | Old");
        } finally {
            if (host != null) host.abort();
            on.stopHosting("test over");
            app.stop("test over");
        }
    }

    private static void answer(OnlineTests.Ws w, RandomPolicy p, long ms) throws InterruptedException {
        String t = w.next(ms);
        if (t == null) return;
        JsonObject r = p.onMessage(JsonParser.parseString(t).getAsJsonObject());
        if (r != null && !r.has("concede")) w.send(r);
    }
    private static void drain(OnlineTests.Ws w, RandomPolicy p, long ms) throws InterruptedException {   // read, but answer nothing: the game waits
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; ) w.next(20);
    }
    private static JsonObject next(OnlineTests.Ws w, RandomPolicy p, String type) throws InterruptedException { return w.nextOfType(type, 5000); }
    private static void pump(OnlineTests.Ws a, RandomPolicy ap, OnlineTests.Ws b, RandomPolicy bp, long ms, java.util.function.BooleanSupplier done) throws InterruptedException {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end && !done.getAsBoolean(); ) { answer(a, ap, 20); answer(b, bp, 20); }
    }
}
