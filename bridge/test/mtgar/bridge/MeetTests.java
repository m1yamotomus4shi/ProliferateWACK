// Proliferate fork: "game codes" (Meet.java). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * java bridge/Launcher.java test gameCode. A real room and one friend who only types the game code. The message service is a
 * stand-in on this computer; env MEET_REAL=1 uses ntfy.sh itself.
 */
final class MeetTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    /** Just enough of ntfy: POST /topic, and GET /topic/json as a stream of one JSON object per line. */
    static final class FakeService {
        final HttpServer server;
        final List<String> posted = new CopyOnWriteArrayList<>();
        private final Map<String, List<OutputStream>> listeners = new ConcurrentHashMap<>();

        FakeService() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newCachedThreadPool());
            server.createContext("/", ex -> {
                String[] path = ex.getRequestURI().getPath().split("/");
                if (ex.getRequestMethod().equals("POST")) {
                    String text = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    posted.add(path[1] + " " + text);
                    JsonObject m = new JsonObject();
                    m.addProperty("id", "m" + posted.size());
                    m.addProperty("event", "message");
                    m.addProperty("message", text);
                    for (OutputStream o : listeners.getOrDefault(path[1], List.of())) {
                        try { o.write((m + "\n").getBytes(StandardCharsets.UTF_8)); o.flush(); } catch (IOException gone) { listeners.get(path[1]).remove(o); }
                    }
                    ex.sendResponseHeaders(200, -1);
                    ex.close();
                    return;
                }
                ex.sendResponseHeaders(200, 0);
                OutputStream o = ex.getResponseBody();
                o.write("{\"event\":\"open\"}\n".getBytes(StandardCharsets.UTF_8));
                o.flush();
                listeners.computeIfAbsent(path[1], k -> new CopyOnWriteArrayList<>()).add(o);
            });
            server.start();
        }
    }

    private static FakeService shared;

    /** One for all tests of this run. */
    static synchronized FakeService fake() throws IOException {
        if (shared == null) shared = new FakeService();
        System.setProperty("proliferate.signal", "http://127.0.0.1:" + shared.server.getAddress().getPort());
        return shared;
    }

    static void gameCode() throws Exception {
        FakeService fake = null;
        if (System.getenv("MEET_REAL") == null) {   // before Meet is first used
            fake = fake();
            fake.posted.clear();
        }
        Path decks = Files.createTempDirectory("proliferate-meet-test");
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(OnlineTests.freePort(), "127.0.0.1", "");
        OnlineHost on = app.online();
        try {
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'},{'kind':'ai'}],'lan':true,'online':false,'meet':true}"));
            check(h.get("ok").getAsBoolean() && h.has("meet"), "hosting with a game code: " + h);
            String game = h.getAsJsonObject("meet").get("code").getAsString(), room = h.get("code").getAsString();
            check(game.matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}"), "a game code: " + game);
            OnlineTests.waitFor(() -> "ready".equals(on.hostView().getAsJsonObject("meet").get("status").getAsString()), 20000, () -> "listening");

            // the friend: types the code, lower case and without dashes
            Meet.join(game.toLowerCase().replace("-", ""), false);
            OnlineTests.waitFor(() -> !"connecting".equals(state()), 90000, () -> "connecting: " + Meet.guestState());
            check("connected".equals(state()), "connected by the code alone: " + Meet.guestState());
            String invite = Meet.guestState().get("invite").getAsString();
            check(invite.endsWith("/" + room), "and told where to join: " + invite);
            OnlineTests.Ws lobby = OnlineTests.Ws.open("ws://" + invite.replace("/" + room, "/r/" + room), "Origin", "http://127.0.0.1:7778");
            lobby.send(OnlineTests.obj("{'type':'hello','room':'" + room + "','name':'Gus','v':1}"));
            check(lobby.nextOfType("lobby", 15000) != null, "in the lobby");
            lobby.abort();
            if (fake != null) {
                check(fake.posted.size() == 2, "one message each way: " + fake.posted.size());
                for (String p : fake.posted) check(!p.contains("PLF1") && !p.contains(game) && !p.contains(game.replace("-", "")) && p.length() < 4000, "unreadable to the service, and small: " + p.length());
            }
            System.out.println("  joined with " + game + (fake == null ? " through ntfy.sh" : ""));

            // a wrong code finds nobody
            Meet.join("AAAA-BBBB-CCCC", false);
            OnlineTests.waitFor(() -> !"connecting".equals(state()), 90000, () -> "wrong code: " + Meet.guestState());
            check("failed".equals(state()), "a wrong code says so: " + Meet.guestState());
            on.stopHosting("test over");
            check(Meet.hostState() == null, "closing the room ends the game code");

            // 0.7.0: "Your last room": the same game code again, but never one that isn't a code
            String same = "{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'}],'lan':true,'online':false,'meet':true,'meetCode':'";
            check(game.equals(on.host(OnlineTests.obj(same + game + "'}")).getAsJsonObject("meet").get("code").getAsString()), "the last room keeps its game code");
            on.stopHosting("test over");
            check(on.host(OnlineTests.obj(same + "AAAA'}")).getAsJsonObject("meet").get("code").getAsString().length() == 14, "a damaged code: a new one");
        } finally {
            Meet.leave();
            on.stopHosting("test over");
            P2p.api("stop", null, null);
            // (the stand-in service stays: other tests of this run use it too)
        }
    }

    private static String state() { return Meet.guestState().get("state").getAsString(); }
}
