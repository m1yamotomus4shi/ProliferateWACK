// Proliferate fork: "connect with codes" (P2p.java). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * java bridge/Launcher.java test p2pTunnel. A real room; one friend who only ever talks to the local end of the WebRTC
 * tunnel: codes swapped, lobby, a game, chunked game messages, no hidden hands, and the close arrives when the room stops.
 * P2P_DELAY_S=90 waits that long before the friend pastes the reply, as a person would.
 */
final class P2pTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    static void tunnel() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-p2p-test");
        int wsPort = OnlineTests.freePort(), lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), wsPort);
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        WebSocketClientChannel hostTable = null;
        OnlineTests.Table friend = null;
        try {
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'},{'kind':'ai'}],'lan':true,'online':false}"));
            check(h.get("ok").getAsBoolean(), "hosting started: " + h);
            String code = h.get("code").getAsString();
            Thread.sleep(8000);
            String os = System.getProperty("os.name").toLowerCase();   // Awake does nothing on Linux
            if (os.contains("win") || os.contains("mac")) check(Awake.running(), "the computer is kept awake while the room is open");

            JsonObject mine = P2p.api("invite", null, null);
            String offer = mine.get("code").getAsString();
            check(offer.startsWith(P2p.PREFIX) && offer.length() < 2000, "the friend's code fits in one chat message: " + offer.length());
            check(refused(() -> P2p.api("accept", codeBody(offer), null)), "a friend's own code is not a reply");
            check(refused(() -> P2p.api("reply", codeBody(P2p.PREFIX + "nonsense"), on.hostView())), "a damaged code is refused");
            // a chat app wraps long lines
            String wrapped = offer.substring(0, 60) + "\n" + offer.substring(60);
            String reply = P2p.api("reply", codeBody(wrapped), on.hostView()).get("code").getAsString();
            System.out.println("  codes: " + offer.length() + " and " + reply.length() + " characters");
            String delay = System.getenv("P2P_DELAY_S");
            if (delay != null) Thread.sleep(1000L * Integer.parseInt(delay));
            String invite = P2p.api("accept", codeBody(reply), null).get("invite").getAsString();
            check(invite.startsWith("127.0.0.1:") && invite.endsWith("/" + code), "the friend joins an address on its own computer: " + invite);
            OnlineTests.waitFor(() -> "connected".equals(state()), 30000, () -> "direct connection, state " + state());

            String url = "ws://" + invite.replace("/" + code, "/r/" + code), origin = "http://127.0.0.1:7778";
            boolean otherSite;
            try { OnlineTests.Ws.open(url, "Origin", "https://evil.example").abort(); otherSite = true; }
            catch (RuntimeException e) { otherSite = false; }
            check(!otherSite, "another web site cannot use the tunnel");

            OnlineTests.Ws lobby = OnlineTests.Ws.open(url, "Origin", origin);
            lobby.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'Gus','v':1}"));
            JsonObject l = lobby.nextOfType("lobby", 15000);
            check(l != null && "Gus".equals(ScriptPolicy.str(l, "name")), "in the lobby through the tunnel: " + l);
            lobby.send(OnlineTests.obj("{'type':'deck','random':true}"));
            check(lobby.nextOfType("deckOk", 15000) != null, "deck accepted");
            lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus") != null && OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "ready");

            JsonObject st = on.start(new JsonObject());
            check(st.has("ws"), "the game started: " + st);
            JsonObject start = lobby.nextOfType("start", 10000);
            check(start != null, "the friend got its seat");
            RandomPolicy hostPolicy = new RandomPolicy(7);
            hostTable = new WebSocketClientChannel(st.get("ws").getAsString(), 1);
            WebSocketClientChannel ht = hostTable;
            Thread hostThread = new Thread(() -> {
                JsonObject m;
                while ((m = ht.receive()) != null) {
                    JsonObject r = hostPolicy.onMessage(m);
                    if (r != null && !r.has("concede")) ht.send(r);
                }
            }, "host-table");
            hostThread.setDaemon(true);
            hostThread.start();
            friend = new OnlineTests.Table("Gus", 11);
            friend.ws = OnlineTests.Ws.open(url, "Origin", origin);
            friend.run();
            friend.ws.send("{\"type\":\"join\",\"token\":\"" + start.get("token").getAsString() + "\"}");
            OnlineTests.Table t = friend;
            OnlineTests.waitFor(() -> t.decisions >= 8 || t.gameOver, 120000, () -> "the friend played, decisions " + t.decisions + ", " + t.lastError);
            check(t.leak == null, "no hidden information: " + t.leak);
            System.out.println("  Gus made " + t.decisions + " decisions through the tunnel");

            // the friend's app "crashes" with a decision open: lobby and table gone, only the saved key is left
            friend.ended = true;
            friend.thread.join(10000);
            JsonObject open = friend.ws.nextOfType("decision", 60000);
            check(open != null, "a decision is waiting for the friend");
            lobby.abort();
            friend.ws.abort();
            String again = P2p.api("invite", null, null).get("code").getAsString();
            String reply2 = P2p.api("reply", codeBody(again), on.hostView()).get("code").getAsString();
            check(invite.equals(P2p.api("accept", codeBody(reply2), null).get("invite").getAsString()), "the same local address");
            OnlineTests.waitFor(() -> "connected".equals(state()), 30000, () -> "connected again, state " + state());
            OnlineTests.Ws back = OnlineTests.Ws.open(url, "Origin", origin);
            back.send(OnlineTests.obj("{'type':'hello','room':'" + code + "','name':'Gus','v':1,'key':'" + l.get("key").getAsString() + "'}"));
            JsonObject start2 = back.nextOfType("start", 15000);
            check(start2 != null && start2.get("token").equals(start.get("token")), "the saved key gets the same seat back: " + start2);
            OnlineTests.Ws table = OnlineTests.Ws.open(url, "Origin", origin);
            table.send("{\"type\":\"join\",\"token\":\"" + start2.get("token").getAsString() + "\"}");
            JsonObject resent = table.nextOfType("decision", 30000);
            check(resent != null && resent.get("seq").equals(open.get("seq")), "the same decision is asked again: " + open.get("seq") + " / "
                    + (resent == null ? null : resent.get("seq")));
            System.out.println("  rejoined after losing everything but the key; decision " + open.get("seq") + " still open");
            friend.ws = table;

            on.stopHosting("The host closed the room.");
            OnlineTests.waitFor(() -> t.ws.closeCode >= 0 || t.ended, 15000, "the friend's table hears the room closed");
            check(!Awake.running(), "and may sleep again once the room is closed");
        } finally {
            if (friend != null) friend.ended = true;
            if (hostTable != null) hostTable.close();
            on.stopHosting("test over");
            P2p.api("stop", null, null);
        }
    }

    private static String state() {
        try { return P2p.api("status", null, null).get("state").getAsString(); } catch (Exception e) { return e.toString(); }
    }

    private static JsonObject codeBody(String code) {
        JsonObject o = new JsonObject();
        o.addProperty("code", code);
        return o;
    }

    private interface Call { void run() throws Exception; }

    private static boolean refused(Call c) {
        try { c.run(); return false; } catch (Exception e) { return true; }
    }
}
