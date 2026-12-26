// Proliferate fork: the coin (Decider.showCoin) and pointing at a card (WebSocketServer.pingCard). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** java bridge/Launcher.java test coinToss coinCard coinOkaun. */
final class CoinTossTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    /** A host's table and a friend's table: nobody can toss a coin by asking for it; both can point at a card. */
    static void everyoneSees() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-coin-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        OnlineTests.Ws host = null, friend = null, lobby = null;
        try {
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'precon':'Counter Blitz'},'seats':[{'kind':'friend'}],'lan':true,'online':false}"));
            String url = "ws://127.0.0.1:" + lan + "/r/" + h.get("code").getAsString(), origin = "http://127.0.0.1:7778";
            lobby = OnlineTests.Ws.open(url, "Origin", origin);
            lobby.send(OnlineTests.obj("{'type':'hello','room':'" + h.get("code").getAsString() + "','name':'Gus','v':1}"));
            lobby.send(OnlineTests.obj("{'type':'deck','random':true}"));
            check(lobby.nextOfType("deckOk", 15000) != null, "deck accepted");
            // 0.7.0: the host's deck can be changed while the room is open
            JsonObject other = on.hostDeck(OnlineTests.obj("{'deck':{'precon':'Mutant Menace'}}"));
            check(other.get("ok").getAsBoolean() && other.has("changed") && !on.hostDeck(OnlineTests.obj("{'deck':{'precon':'Mutant Menace'}}")).has("changed"), "another deck for the host: " + other);
            check(!on.hostDeck(OnlineTests.obj("{'deck':{'precon':'No Such Deck'}}")).get("ok").getAsBoolean(), "a deck that isn't there is refused");
            lobby.send(OnlineTests.obj("{'type':'chat','text':'hello from the lobby'}"));
            lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus") != null && OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "ready");
            JsonObject st = on.start(new JsonObject());
            JsonObject start = lobby.nextOfType("start", 10000);
            host = OnlineTests.Ws.open(st.get("ws").getAsString());
            host.send(OnlineTests.obj("{'type':'join','seat':1}"));
            friend = OnlineTests.Ws.open(url, "Origin", origin);
            friend.send(OnlineTests.obj("{'type':'join','token':'" + start.get("token").getAsString() + "'}"));
            check(host.nextOfType("welcome", 30000) != null && friend.nextOfType("welcome", 30000) != null, "both at the table");

            JsonObject board = deal(host, friend);
            for (OnlineTests.Ws w : new OnlineTests.Ws[] {host, friend}) w.send(OnlineTests.obj("{'type':'coin','result':'heads'}"));
            check(friend.nextOfType("coinToss", 1500) == null && host.nextOfType("coinToss", 300) == null, "no coin without a card that flips one");
            pings(host, friend, board);
            chat(on, host, friend, lobby);
        } finally {
            for (OnlineTests.Ws w : new OnlineTests.Ws[] {host, friend, lobby}) if (w != null) w.abort();
            on.stopHosting("test over");
        }
    }

    /** Both answer what they are asked until the friend has seen a board with a commander and an opening hand. */
    private static JsonObject deal(OnlineTests.Ws host, OnlineTests.Ws friend) throws Exception {
        RandomPolicy hp = new RandomPolicy(3), fp = new RandomPolicy(4);
        JsonObject hostBoard = null;
        for (long end = System.currentTimeMillis() + 60000; System.currentTimeMillis() < end; ) {
            String own = host.next(40);
            // the ping goes to boards that show the card: the host's has to be there too
            if (own != null && com.google.gson.JsonParser.parseString(own).getAsJsonObject().get("state") instanceof JsonObject s && id(s, true, "command") > 0) hostBoard = s;
            answer(host, hp, own);
            String text = friend.next(40);
            if (text == null) continue;
            JsonObject m = com.google.gson.JsonParser.parseString(text).getAsJsonObject();
            if (hostBoard != null && m.has("state") && id(m.getAsJsonObject("state"), false, "command") > 0 && id(m.getAsJsonObject("state"), true, "hand") > 0) return m.getAsJsonObject("state");
            answer(friend, fp, text);
        }
        throw new AssertionError("the friend never saw a board with a commander and a hand");
    }
    private static void answer(OnlineTests.Ws w, RandomPolicy p, String text) {
        JsonObject r = text == null ? null : p.onMessage(com.google.gson.JsonParser.parseString(text).getAsJsonObject());
        if (r != null && !r.has("concede")) w.send(r);
    }

    /** 0.7.0: what is written at a table reaches the other tables, and what was written before is there to read. */
    private static void chat(OnlineHost on, OnlineTests.Ws host, OnlineTests.Ws friend, OnlineTests.Ws lobby) throws Exception {
        host.send(OnlineTests.obj("{'type':'chat','text':'hi Gus'}"));
        JsonObject f = said(friend, "hi Gus"), h = said(host, "hi Gus");
        check(f != null && h != null && "Hana".equals(f.get("from").getAsString()), "the friend reads the host: " + f + " " + h);
        friend.send(OnlineTests.obj("{'type':'chat','text':'hi \u202eHana'}"));
        h = said(host, "Hana");
        check(h != null && "Gus".equals(h.get("from").getAsString()) && h.get("text").getAsString().indexOf('\u202e') < 0, "the host reads the friend: " + h);
        for (OnlineTests.Ws w : new OnlineTests.Ws[] {host, friend}) {
            w.send(OnlineTests.obj("{'type':'chat','log':true}"));
            JsonObject log = w.nextOfType("chatLog", 5000);
            check(log != null && log.toString().contains("hello from the lobby") && log.toString().contains("hi Gus"), "everything said so far, the lobby's too: " + log);
        }
        check(!on.hostDeck(OnlineTests.obj("{'deck':{'random':true}}")).get("ok").getAsBoolean() && on.hosting(), "no other deck during the game");
    }
    private static JsonObject said(OnlineTests.Ws w, String part) throws Exception {
        for (int i = 0; i < 6; i++) { JsonObject m = w.nextOfType("chat", 5000); if (m == null || m.get("text").getAsString().contains(part)) return m; }
        return null;
    }

    /** Pointing at a card: both see it, but never a card in the pointing player's hand. */
    static void pings(OnlineTests.Ws host, OnlineTests.Ws friend, JsonObject board) throws Exception {
        int commander = id(board, false, "command"), hand = id(board, true, "hand");
        check(WebSocketServer.shows(board, commander) && WebSocketServer.shows(board, hand) && !WebSocketServer.shows(board, -5), "what a board shows");
        friend.send(OnlineTests.obj("{'type':'ping','card':" + commander + "}"));
        JsonObject a = host.nextOfType("ping", 10000), b = friend.nextOfType("ping", 10000);
        check(a != null && b != null && a.get("card").getAsInt() == commander && "Gus".equals(a.get("by").getAsString())
                && !a.get("mine").getAsBoolean() && b.get("mine").getAsBoolean(), "both see the ping: " + a + " " + b);
        friend.send(OnlineTests.obj("{'type':'ping','card':" + commander + "}"));
        check(host.nextOfType("ping", 400) == null, "not twice at once");
        Thread.sleep(300);
        friend.send(OnlineTests.obj("{'type':'ping','card':" + hand + "}"));
        check(friend.nextOfType("ping", 10000) != null && host.nextOfType("ping", 1200) == null, "a card in hand stays the friend's secret");
        for (String bad : new String[] {"{'type':'ping'}", "{'type':'ping','card':'x'}", "{'type':'ping','card':{}}", "{'type':'ping','card':999999}"}) friend.send(OnlineTests.obj(bad));
        check(host.nextOfType("ping", 800) == null, "nonsense is dropped");
    }

    /** The id of the first card in that zone: the viewer's (the seat with a hand to read) or another player's. */
    private static int id(JsonObject state, boolean own, String zone) {
        for (var p : state.getAsJsonArray("players")) {
            JsonObject o = p.getAsJsonObject();
            boolean mine = o.has("hand") && !o.getAsJsonArray("hand").isEmpty() && o.getAsJsonArray("hand").get(0).getAsJsonObject().has("id");
            if (mine == own && o.has(zone) && !o.getAsJsonArray(zone).isEmpty()) return o.getAsJsonArray(zone).get(0).getAsJsonObject().get("id").getAsInt();
        }
        return -1;
    }

    /** A card that flips a coin shows the same coin. */
    static void cardFlip() throws Exception {
        List<JsonObject> seen = new ArrayList<>();
        boolean[] cast = {false};
        BoardsQaTests.Bot you = new BoardsQaTests.Bot(d -> {
            if (!"priority".equals(ScriptPolicy.str(d, "kind"))) return null;
            if (cast[0]) return BoardsQaTests.concede();
            cast[0] = true;
            return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast Mana Clash"));
        }) {
            @Override public JsonObject onMessage(JsonObject m) {
                if ("coinToss".equals(ScriptPolicy.str(m, "type"))) seen.add(m);
                return super.onMessage(m);
            }
        };
        BoardsQaTests.play(BigNumberTests.board("p0life=20", "p0hand=Mana Clash", "p0battlefield=Mountain", "p1life=20"), 60,
                new BoardsQaTests.S("You", you), new BoardsQaTests.S("Opponent", null));
        check(!seen.isEmpty() && seen.get(0).has("result") && "Mana Clash".equals(ScriptPolicy.str(seen.get(0), "card")), "Mana Clash's flips were shown: " + seen);
        System.out.println("  " + seen.size() + " coin(s) shown, first: " + seen.get(0));
    }

    /** Okaun, Eye of Chaos: at combat he flips until you lose; every win shows a coin and doubles him. */
    static void okaun() throws Exception {
        int wins = 0;
        java.util.Set<String> kinds = new java.util.TreeSet<>();   // won or lost, on heads or tails: the side is the real one, not "heads = won"
        for (int game = 0; game < 12 && (wins == 0 || kinds.size() < 4); game++) {   // half of the games lose the first flip
            List<JsonObject> seen = new ArrayList<>();
            int[] power = {3};
            boolean tails = game % 2 == 1;
            BoardsQaTests.Bot you = new BoardsQaTests.Bot(d -> tails && BoardsQaTests.opt(d, "Tails") >= 0 ? BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Tails")) : "priority".equals(ScriptPolicy.str(d, "kind"))
                    && d.has("state") && d.getAsJsonObject("state").get("turn").getAsInt() >= 2 ? BoardsQaTests.concede() : null) {
                @Override public JsonObject onMessage(JsonObject m) {
                    if ("coinToss".equals(ScriptPolicy.str(m, "type"))) seen.add(m);
                    if (m.has("state")) for (var p : m.getAsJsonObject("state").getAsJsonArray("players")) for (var c : p.getAsJsonObject().getAsJsonArray("battlefield")) {
                        JsonObject o = c.getAsJsonObject();
                        if (ScriptPolicy.str(o, "name").startsWith("Okaun") && o.has("power")) power[0] = Math.max(power[0], o.get("power").getAsInt());
                    }
                    return super.onMessage(m);
                }
            };
            BoardsQaTests.play(100 + game, BigNumberTests.board("p0life=20", "p0battlefield=Okaun, Eye of Chaos", "p1life=2000"), 60,
                    new BoardsQaTests.S("You", you), new BoardsQaTests.S("Opponent", null));
            check(!seen.isEmpty(), "Okaun's flips were shown");
            int won = 0;
            for (JsonObject c : seen) {
                check(ScriptPolicy.str(c, "card").startsWith("Okaun") && c.get("call").getAsBoolean() && List.of("heads", "tails").contains(ScriptPolicy.str(c, "result")), "his coin: " + c);
                if (c.get("won").getAsBoolean()) won++;
                kinds.add((c.get("won").getAsBoolean() ? "won on " : "lost on ") + ScriptPolicy.str(c, "result"));
            }
            check(won == seen.size() - 1 && !seen.get(seen.size() - 1).get("won").getAsBoolean(), "he flips until you lose, once: " + seen);
            check(power[0] == 3 << won, won + " wins make him " + (3 << won) + "/" + (3 << won) + ", he was " + power[0]);
            System.out.println("  " + seen.size() + " flips, " + won + " won: power " + power[0]);
            wins = Math.max(wins, won);
        }
        check(wins > 0, "a game with at least one win");
        check(kinds.size() == 4, "the coin shows the side it landed on: " + kinds);
    }
}
