// Proliferate fork: the coin (WebSocketServer.tossCoin, Decider.showCoin). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** java bridge/Launcher.java test coinToss coinCard. */
final class CoinTossTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    /** A host's table and a friend's table: whoever tosses, both are told the same side. */
    static void everyoneSees() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-coin-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        OnlineTests.Ws host = null, friend = null, lobby = null;
        try {
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'}],'lan':true,'online':false}"));
            String url = "ws://127.0.0.1:" + lan + "/r/" + h.get("code").getAsString(), origin = "http://127.0.0.1:7778";
            lobby = OnlineTests.Ws.open(url, "Origin", origin);
            lobby.send(OnlineTests.obj("{'type':'hello','room':'" + h.get("code").getAsString() + "','name':'Gus','v':1}"));
            lobby.send(OnlineTests.obj("{'type':'deck','random':true}"));
            check(lobby.nextOfType("deckOk", 15000) != null, "deck accepted");
            lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus") != null && OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "ready");
            JsonObject st = on.start(new JsonObject());
            JsonObject start = lobby.nextOfType("start", 10000);
            host = OnlineTests.Ws.open(st.get("ws").getAsString());
            host.send(OnlineTests.obj("{'type':'join','seat':1}"));
            friend = OnlineTests.Ws.open(url, "Origin", origin);
            friend.send(OnlineTests.obj("{'type':'join','token':'" + start.get("token").getAsString() + "'}"));
            check(host.nextOfType("welcome", 30000) != null && friend.nextOfType("welcome", 30000) != null, "both at the table");

            friend.send(OnlineTests.obj("{'type':'coin'}"));
            JsonObject a = host.nextOfType("coinToss", 20000), b = friend.nextOfType("coinToss", 20000);
            check(a != null && b != null && a.get("result").equals(b.get("result")), "the friend tossed, both see one result: " + a + " " + b);
            check("Gus".equals(a.get("by").getAsString()) && !a.get("mine").getAsBoolean() && b.get("mine").getAsBoolean(), "and who tossed: " + a + " " + b);
            friend.send(OnlineTests.obj("{'type':'coin'}"));
            check(friend.nextOfType("coinToss", 1500) == null, "not twice within three seconds");
            host.send(OnlineTests.obj("{'type':'coin','result':'heads'}"));
            check(friend.nextOfType("coinToss", 20000) != null, "the host's toss reaches the friend");
        } finally {
            for (OnlineTests.Ws w : new OnlineTests.Ws[] {host, friend, lobby}) if (w != null) w.abort();
            on.stopHosting("test over");
        }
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
}
