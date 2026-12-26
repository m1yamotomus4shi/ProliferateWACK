// Proliferate fork (0.7.0): a friend whose connection is gone, the AI in their place, and conceding while somebody else thinks.
// GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.util.function.Predicate;

final class StandInTests {
    private StandInTests() {}

    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    /** One page at the table: answers like RandomPolicy until a message matches. */
    static final class Page {
        final OnlineTests.Ws ws;
        final RandomPolicy policy;
        JsonObject state, open;
        final StringBuilder info = new StringBuilder();

        Page(OnlineTests.Ws ws, long seed) { this.ws = ws; policy = new RandomPolicy(seed); }

        /** Reads one message (ms at most); answers it when answer. */
        JsonObject read(int ms, boolean answer) throws Exception {
            String text = ws.next(ms);
            if (text == null) return null;
            JsonObject m = JsonParser.parseString(text).getAsJsonObject();
            if (m.has("state")) state = m.getAsJsonObject("state");
            if ("info".equals(ScriptPolicy.str(m, "type"))) info.append(ScriptPolicy.str(m, "text")).append('|');
            if ("decision".equals(ScriptPolicy.str(m, "type"))) {
                open = m;
                if (answer) reply(m);
            }
            return m;
        }
        void reply(JsonObject m) {
            JsonObject r = policy.onMessage(m);
            if (r != null && !r.has("concede")) ws.send(r);
            open = null;
        }
        int turn() { return state == null || !state.has("turn") ? 0 : state.get("turn").getAsInt(); }
        JsonObject player(String name) {
            if (state != null) for (var e : state.getAsJsonArray("players")) if (name.equals(e.getAsJsonObject().get("name").getAsString())) return e.getAsJsonObject();
            return null;
        }
    }

    static JsonObject until(Page p, int ms, String what, Predicate<JsonObject> ok, Page... others) throws Exception {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; ) {
            JsonObject m = p.read(20, false);
            if (m != null && ok.test(m)) return m;
            if (p.open != null) p.reply(p.open);
            for (Page o : others) o.read(5, true);
        }
        throw new AssertionError(what);
    }

    static boolean is(JsonObject m, String type) { return type.equals(ScriptPolicy.str(m, "type")); }

    interface Body { void run(OnlineHost on, Page host, Page friend, java.util.concurrent.Callable<Page> again) throws Exception; }

    static OnlineTests.Ws lobby;   // the friend's, of the table that is open

    static void table(boolean aiToo, Body body) throws Exception {
        var decks = Files.createTempDirectory("proliferate-standin-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        java.util.List<OnlineTests.Ws> all = new java.util.ArrayList<>();
        try {
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'precon':'Mutant Menace'},'seats':[{'kind':'friend'}"
                    + (aiToo ? ",{'kind':'ai','name':'Ashling','deck':{'precon':'Animated Army'}}" : "") + "],'lan':true,'online':false}"));
            String url = "ws://127.0.0.1:" + lan + "/r/" + h.get("code").getAsString(), origin = "http://127.0.0.1:7778";
            OnlineTests.Ws lobby = StandInTests.lobby = OnlineTests.Ws.open(url, "Origin", origin);
            all.add(lobby);
            lobby.send(OnlineTests.obj("{'type':'hello','room':'" + h.get("code").getAsString() + "','name':'Gus','v':1}"));
            lobby.send(OnlineTests.obj("{'type':'deck','precon':'Animated Army'}"));
            check(lobby.nextOfType("deckOk", 15000) != null, "deck accepted");
            lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus") != null && OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "ready");
            JsonObject st = on.start(new JsonObject());
            JsonObject start = lobby.nextOfType("start", 10000);
            java.util.concurrent.Callable<Page> join = () -> {
                OnlineTests.Ws w = OnlineTests.Ws.open(url, "Origin", origin);
                all.add(w);
                w.send(OnlineTests.obj("{'type':'join','token':'" + start.get("token").getAsString() + "'}"));
                return new Page(w, 4);
            };
            OnlineTests.Ws hw = OnlineTests.Ws.open(st.get("ws").getAsString());
            all.add(hw);
            hw.send(OnlineTests.obj("{'type':'join','seat':1}"));
            body.run(on, new Page(hw, 3), join.call(), join);
        } finally {
            for (OnlineTests.Ws w : all) w.abort();
            on.stopHosting("test over");
        }
    }

    /** The friend's connection goes away: the AI plays on for them, they come back and have the seat again. */
    static void aiStandsIn() throws Exception {
        table(false, (on, host, friend, again) -> {
            until(host, 60000, "the game never got to turn 2", m -> host.turn() >= 2, friend);
            check(!on.away(OnlineTests.obj("{'seat':2,'do':'ai'}")).get("ok").getAsBoolean(), "nobody takes the seat of a friend who is there");
            check(!on.away(OnlineTests.obj("{'seat':1,'do':'ai'}")).get("ok").getAsBoolean(), "nor the host's own");
            friend.ws.abort();
            until(host, 30000, "the host never heard that Gus is gone", m -> is(m, "waitingFor") && m.has("disconnected"));
            int turn = host.turn(), hand = host.player("Gus").get("handCount") == null ? -1 : host.player("Gus").get("handCount").getAsInt();
            JsonObject r = on.away(OnlineTests.obj("{'seat':2,'do':'ai'}"));
            check(r.get("ok").getAsBoolean(), "the AI takes the seat: " + r);
            until(host, 90000, "the game did not go on: still turn " + host.turn() + " (it was " + turn + ")", m -> host.turn() >= turn + 4);
            JsonObject gus = host.player("Gus");
            check(!gus.has("eliminated") || !gus.get("eliminated").getAsBoolean(), "Gus is still in the game");
            int cards = gus.getAsJsonArray("battlefield").size();
            System.out.println("  turn " + turn + " -> " + host.turn() + ", Gus' board: " + cards + " cards (hand before: " + hand + "), told: " + host.info);
            check(cards >= 2, "the AI really plays Gus' cards: " + cards + " on the battlefield");
            check(host.info.toString().contains("The AI plays for Gus"), "the table is told");
            Page back = again.call();
            JsonObject d = until(back, 60000, "Gus came back and is never asked anything", m -> is(m, "decision"), host);
            check(d.getAsJsonObject("state").get("you").getAsString().equals("Gus") && host.info.toString().contains("Gus is back"), "Gus has the seat again: " + host.info);
            // and once more, removed for good this time
            back.ws.abort();
            until(host, 30000, "the host never heard that Gus is gone again", m -> is(m, "waitingFor") && m.has("disconnected"));
            check(on.away(OnlineTests.obj("{'seat':2,'do':'ai'}")).get("ok").getAsBoolean(), "the AI again");
            int t = host.turn();
            until(host, 60000, "the game did not go on the second time", m -> host.turn() >= t + 1);
            check(on.away(OnlineTests.obj("{'seat':2,'do':'remove'}")).get("ok").getAsBoolean(), "the host removes a friend the AI plays for");
            JsonObject over = until(host, 20000, "the game goes on after the last opponent was removed", m -> is(m, "gameOver"));
            check("Hana".equals(ScriptPolicy.str(over, "winner")), "Hana wins: " + ScriptPolicy.str(over, "winner"));
        });
    }

    /** A friend concedes while the host is asked and does nothing: out at once. Two at the table: the game is over. */
    static void concedeAtOnce() throws Exception {
        for (boolean three : new boolean[] {false, true}) table(three, (on, host, friend, again) -> {
            until(host, 90000, "no turn 3", m -> host.turn() >= 3, friend);
            JsonObject q = until(host, 60000, "no priority question", m -> is(m, "decision") && "priority".equals(ScriptPolicy.str(m, "kind")), friend);
            long t0 = System.currentTimeMillis();
            friend.ws.send(OnlineTests.obj("{'concede':true}"));
            JsonObject m = null;
            for (long end = t0 + 5000; System.currentTimeMillis() < end; m = null) {   // the host answers nothing
                m = host.read(50, false);
                if (m != null && (three ? is(m, "decision") && host.player("Gus").has("eliminated") && host.player("Gus").get("eliminated").getAsBoolean() : is(m, "gameOver"))) break;
            }
            check(m != null, (three ? "three" : "two") + " at the table: Gus conceded and nothing happened for 5 s while Hana was asked");
            System.out.println("  " + (three ? "three" : "two") + " at the table: out after " + (System.currentTimeMillis() - t0) + " ms");
            if (three) {
                check(m.get("seq").getAsInt() > q.get("seq").getAsInt(), "asked anew, on the board without Gus");
                int turn = host.turn();
                host.reply(m);
                until(host, 90000, "the game does not go on without Gus", x -> host.turn() > turn || is(x, "gameOver"));
            } else check("Hana".equals(ScriptPolicy.str(m, "winner")), "Hana wins");
        });
    }

    /** The lobby measures each friend's connection: a friend whose answers take long is shown as slow. */
    static void connectionCheck() throws Exception {
        check(OnlineHost.grade(149) == 0 && OnlineHost.grade(150) == 1 && OnlineHost.grade(399) == 1 && OnlineHost.grade(400) == 2, "good, all right, slow");
        java.nio.file.Path decks = Files.createTempDirectory("proliferate-rtt-test");
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        int lan = OnlineTests.freePort();
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        OnlineTests.Ws quick = null, slow = null;
        try {
            String code = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'},{'kind':'friend'}],'lan':true,'online':false}")).get("code").getAsString();
            quick = OnlineTests.Ws.open("ws://127.0.0.1:" + lan + "/r/" + code, "Origin", "http://127.0.0.1:7778");
            slow = OnlineTests.Ws.open("ws://127.0.0.1:" + lan + "/r/" + code, "Origin", "http://127.0.0.1:7778");
            quick.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'Quick','v':1}"));
            slow.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'Slow','v':1}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Quick") != null && OnlineTests.hostSeat(on, "Slow") != null, 5000, "both have a seat");
            check(!OnlineTests.hostSeat(on, "Quick").has("ms"), "nothing is claimed before it is measured");
            JsonObject a = quick.nextOfType("rtt", 6000);
            quick.send(OnlineTests.obj("{'type':'rtt','n':" + (a.get("n").getAsLong() + 5) + "}"));   // an answer to a question nobody asked
            quick.send(OnlineTests.obj("{'type':'rtt','n':" + a.get("n").getAsLong() + "}"));
            JsonObject b = slow.nextOfType("rtt", 6000);
            Thread.sleep(700);
            slow.send(OnlineTests.obj("{'type':'rtt','n':" + b.get("n").getAsLong() + "}"));
            slow.send(OnlineTests.obj("{'type':'rtt','n':{}}"));   // nonsense is dropped
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Slow").has("ms") && OnlineTests.hostSeat(on, "Quick").has("ms"), 5000, "both are measured");
            int q = OnlineTests.hostSeat(on, "Quick").get("ms").getAsInt(), s = OnlineTests.hostSeat(on, "Slow").get("ms").getAsInt();
            check(OnlineHost.grade(q) == 0 && OnlineHost.grade(s) == 2, "quick " + q + " ms, slow " + s + " ms");
            System.out.println("  quick " + q + " ms, slow " + s + " ms");
        } finally {
            if (quick != null) quick.abort();
            if (slow != null) slow.abort();
            on.stopHosting("test over");
        }
    }
}
