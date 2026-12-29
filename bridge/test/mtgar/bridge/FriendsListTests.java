// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE). Changed in this fork (Nenuco): our own meeting point, game codes instead of rooms.
package mtgar.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;

/**
 * Friends list and open tables (Friends.java, OnlineHost, tools/meeting-cloudflare), whole apps on one meeting point:
 *   friendsHidden  a build without a meeting point: nothing of it is offered or started
 *   friendsList    two apps: request by code, yes, who is there, invite, no thanks, the line breaks, the app starts again, remove, block
 *   openTables     three apps: on the list, knock, no, let in with the game code, full, the room closes
 *   friendsKey     the key and the list outlive a busy file; a broken key is put aside; nobody answers at the door
 * All but the first need the meeting point's own program: "npm install" in tools/meeting-cloudflare and node 22 or newer.
 */
public class FriendsListTests {
    private static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static boolean ok(JsonObject o) { return o != null && (!o.has("ok") || o.get("ok").getAsBoolean()); }
    private static String str(JsonObject o, String k) { return OnlineHost.str(o, k); }


    /** The meeting point on this computer, and a stand-in for the game code service. Null = it can't run here. */
    static Process point(int port) throws Exception {
        Path home = LiveTests.bridge.toAbsolutePath().resolveSibling("tools").resolve("meeting-cloudflare");
        if (!Files.isDirectory(home.resolve("node_modules"))) { System.out.println("  (needs npm install in tools/meeting-cloudflare; not run)"); return null; }
        MeetTests.fake();
        System.setProperty("proliferate.meeting", "ws://127.0.0.1:" + port);
        Process p = new ProcessBuilder(System.getenv().getOrDefault("MEETING_NODE", "node"), home.resolve("test/serve.mjs").toString(), "--port", String.valueOf(port))
                .redirectErrorStream(true).redirectOutput(Files.createTempFile("meeting", ".log").toFile()).start();
        for (int i = 0; i < 150; i++) {
            try {
                var res = java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + "/health")).timeout(java.time.Duration.ofSeconds(1)).build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 200) return p;
            } catch (java.io.IOException e) { /* not yet */ }
            Thread.sleep(150);
        }
        stop(p);
        throw new AssertionError("the meeting point did not start");
    }

    static void stop(Process p) throws Exception {
        List<ProcessHandle> children = new ArrayList<>(p.descendants().toList());   // node's own child does the work
        p.destroy();
        children.forEach(ProcessHandle::destroy);
        p.waitFor(5, TimeUnit.SECONDS);
    }

    /** One installed app with its own data folder. */
    static final class App implements AutoCloseable {
        final String name;
        final Path tmp;
        AppServer app;
        OnlineHost on;

        App(String name) throws Exception { this.name = name; tmp = Files.createTempDirectory("friends-" + name); start(); }

        void start() throws Exception {
            Files.createDirectories(tmp.resolve("my-decks"));
            app = new AppServer(tmp.resolve("my-decks").toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
            app.prefs = null;
            app.configureOnline(OnlineTests.freePort(), "127.0.0.1", "");
            on = app.online();
            on.friendsDir = tmp.resolve("friends");
        }

        JsonObject open() throws Exception {
            does("open", "{'name':'" + name + "'}");
            OnlineTests.waitFor(() -> "ready".equals(str(view(), "status")), 20000, () -> name + "'s line: " + view());
            return view();
        }

        JsonObject view() { return on.friends().api("", new JsonObject(), ""); }
        JsonObject ask(String what, String body) { return on.friendsApi(what, OnlineTests.obj(body)); }
        void does(String what, String body) { JsonObject r = ask(what, body); check(ok(r), name + " " + what + ": " + r.get("error")); }
        String no(String what, String body) { JsonObject r = ask(what, body); check(!ok(r), name + " " + what + " is refused: " + r); return str(r, "error"); }

        /** The entry of this name in one of the lists, or null. */
        JsonObject in(String list, String who) {
            for (var e : view().getAsJsonArray(list)) if (who.equals(str(e.getAsJsonObject(), "name"))) return e.getAsJsonObject();
            return null;
        }
        String id(String list, String who) { return str(in(list, who), "id"); }
        String state(String who) { JsonObject f = in("friends", who); return f == null ? "no friend" : str(f, "state"); }
        void sees(String who, String state) throws Exception { OnlineTests.waitFor(() -> state(who).equals(state), 15000, () -> name + " sees " + who + " " + state + ": " + view()); }
        JsonObject gets(String list, String who) throws Exception { OnlineTests.waitFor(() -> in(list, who) != null, 15000, () -> name + " has " + who + " in " + list + ": " + view()); return in(list, who); }
        void loses(String list, String who) throws Exception { OnlineTests.waitFor(() -> in(list, who) == null, 15000, () -> name + " has " + who + " no more in " + list + ": " + view()); }
        void knocks(String state) throws Exception { OnlineTests.waitFor(() -> view().has("knock") && state.equals(str(view().getAsJsonObject("knock"), "state")), 12000, () -> name + " at the door, " + state + ": " + view().get("knock")); }

        /** Opens a room and waits for its game code. */
        String host(String seats) throws Exception {
            JsonObject h = on.host(OnlineTests.obj("{'name':'" + name + "','format':'commander','deck':{'random':true},'lan':true,'online':false,'meet':true,'seats':[" + seats + "]}"));
            check(ok(h), name + " hosts: " + h);
            OnlineTests.waitFor(() -> "ready".equals(str(on.hostView().getAsJsonObject("meet"), "status")), 20000, "the game code works");
            return str(on.hostView().getAsJsonObject("meet"), "code").replace("-", "");
        }

        void quit() { if (on.hosting()) on.stopHosting("The host closed the app."); on.friends().end(); app.stop("over"); }
        @Override public void close() { quit(); }
    }

    /** Two apps become friends. */
    private static void friends(App a, App b) throws Exception {
        a.does("add", "{'code':'" + str(b.view(), "code").replaceAll("(.{4})(?=.)", "$1-").toLowerCase() + "'}");
        b.does("accept", "{'id':'" + str(b.gets("asks", a.name), "id") + "'}");
        a.sees(b.name, "online");
        b.sees(a.name, "online");
    }

    static void friendsHidden() throws Exception {
        String was = System.getProperty("proliferate.meeting");
        System.setProperty("proliferate.meeting", "");
        try (App ann = new App("Ann")) {
            check(!ann.on.info().has("meeting"), "the page is not told of a friends list");
            check(ann.on.friendsNews() == null && !OnlineHost.hasMeetingPoint(), "no news, no line");
            check(!Files.exists(ann.tmp.resolve("friends")), "nothing is written");
            System.setProperty("proliferate.meeting", "wss://nenuco.example.org");
            check(ann.on.info().has("meeting") && ann.on.friendsNews() == null && !Files.exists(ann.tmp.resolve("friends")), "with one: offered, but nothing starts before somebody opens the page");
        } finally {
            if (was == null) System.clearProperty("proliferate.meeting"); else System.setProperty("proliferate.meeting", was);
        }
    }

    static void friendsList() throws Exception {
        int port = OnlineTests.freePort();
        Process point = point(port);
        if (point == null) return;
        try (App ann = new App("Ann"); App ben = new App("Ben")) {
            String mine = str(ann.open(), "code");
            check(mine.matches("[A-HJ-NP-Z2-9]{12}"), "a friend code: " + mine);
            check(ann.no("add", "{'code':'" + mine + "'}").contains("your own"), "my own code");
            check(ann.no("add", "{'code':'K7QP'}").contains("12 letters"), "half a code: what one looks like");
            String key = Files.readString(ann.tmp.resolve("friends/key"));
            check(!ann.view().toString().contains(key.substring(0, 40)) && !Files.readString(ann.tmp.resolve("friends/friends.json")).contains(key.substring(0, 40)), "the key stays in its own file");
            ben.open();
            friends(ann, ben);
            check(ann.view().getAsJsonArray("wants").isEmpty() && ben.view().getAsJsonArray("asks").isEmpty(), "nothing is open any more");
            check(ann.no("add", "{'code':'" + str(ben.view(), "code") + "'}").contains("already"), "already friends");
            ann.does("state", "{'playing':true}");
            ben.sees("Ann", "game");
            ann.does("state", "{'playing':false}");
            ben.sees("Ann", "online");

            String annsBen = ann.id("friends", "Ben"), bensAnn = ben.id("friends", "Ann");
            check(ann.no("invite", "{'id':'" + annsBen + "'}").contains("Open a room"), "no room, no invite");
            String game = ann.host("{'kind':'friend'},{'kind':'ai'}");
            ann.does("invite", "{'id':'" + annsBen + "'}");
            JsonObject inv = ben.gets("invites", "Ann");
            check(str(inv, "code").equals(game) && inv.get("free").getAsInt() == 2 && "commander".equals(str(inv, "format")), "the invite brings the game code; an AI's seat counts as free: " + inv);
            check(ben.on.friendsNews().getAsJsonArray("invites").size() == 1, "every page of Ben's window hears of it (/api/status)");
            ben.does("answer", "{'id':'" + bensAnn + "','ok':false}");
            OnlineTests.waitFor(() -> "no".equals(str(ann.in("friends", "Ben"), "invited")), 5000, "Ben says no thanks");
            ann.does("invite", "{'id':'" + annsBen + "'}");
            ben.gets("invites", "Ann");
            ann.does("uninvite", "{'id':'" + annsBen + "'}");
            ben.loses("invites", "Ann");
            ann.does("invite", "{'id':'" + annsBen + "'}");
            ben.gets("invites", "Ann");
            ann.on.stopHosting("closed");
            ben.loses("invites", "Ann");

            // the line breaks; the app starts again; the list is kept, without anybody opening the page
            stop(point);
            ann.sees("Ben", "offline");
            point = point(port);
            OnlineTests.waitFor(() -> { ann.on.friendsNews(); ben.on.friendsNews(); return ann.state("Ben").equals("online") && ben.state("Ann").equals("online"); }, 40000, "back by itself");
            ann.quit();
            ben.sees("Ann", "offline");
            ann.start();
            check(ann.on.friendsNews() != null, "the list is there");
            OnlineTests.waitFor(() -> { ann.on.friendsNews(); return ann.state("Ben").equals("online"); }, 20000, "Ann sees Ben again");
            check(mine.equals(str(ann.view(), "code")), "still the same person");

            // remove, no thanks, block
            ann.does("remove", "{'id':'" + annsBen + "'}");
            ben.loses("friends", "Ann");
            ann.does("add", "{'code':'" + str(ben.view(), "code") + "','name':'Ben'}");
            ben.does("refuse", "{'id':'" + str(ben.gets("asks", "Ann"), "id") + "'}");
            ann.loses("wants", "Ben");
            ben.does("add", "{'code':'" + mine + "'}");
            ann.does("accept", "{'id':'" + str(ann.gets("asks", "Ben"), "id") + "'}");
            ben.sees("Ann", "online");
            ben.does("block", "{'id':'" + bensAnn + "'}");
            ann.sees("Ben", "offline");
            check(ben.in("friends", "Ann") == null && ben.in("blocked", "Ann") != null, "blocked: out of the list");
            ann.does("remove", "{'id':'" + annsBen + "'}");
            ann.does("add", "{'code':'" + str(ben.view(), "code") + "','name':'Ben'}");
            Thread.sleep(800);
            check(ben.view().getAsJsonArray("asks").isEmpty() && ann.in("wants", "Ben") != null, "a blocked one can't ask, and isn't told");
            ben.does("unblock", "{'code':'" + mine + "'}");
            ben.gets("asks", "Ann");
        } finally { stop(point); }
    }

    static void openTables() throws Exception {
        Process point = point(OnlineTests.freePort());
        if (point == null) return;
        try (App ann = new App("Ann"); App ben = new App("Ben"); App cat = new App("Cat")) {
            ann.open(); ben.open(); cat.open();
            check(ann.no("table", "{'on':true}").contains("Open a room"), "no room, no table");
            String game = ann.host("{'kind':'friend'}");
            ben.does("look", "{'on':true}");
            cat.does("look", "{'on':true}");
            OnlineTests.waitFor(() -> ben.view().has("looked"), 5000, "Ben looks");
            check(ben.view().getAsJsonArray("tables").isEmpty() && !ann.on.hostView().has("anyone"), "a room is for friends only by itself");
            ann.does("table", "{'on':true}");
            JsonObject t = ben.gets("tables", "Ann");
            check(!t.toString().contains(game) && !ben.view().toString().contains(game), "the list never says the game code: " + t);
            check(ann.on.hostView().has("anyone") && t.get("free").getAsInt() == 1 && t.get("people").getAsInt() == 2, "one seat free of two: " + t);
            OnlineTests.waitFor(() -> "listed".equals(str(ann.view(), "tableSays")), 5000, "Ann reads that it is on the list");

            String table = "{'table':'" + str(t, "id") + "'";
            ben.does("knock", table + ",'deck':{'random':true}}");
            JsonObject k = ann.gets("knocks", "Ben");
            check(ann.on.friendsNews().getAsJsonArray("knocks").size() == 1 && ann.on.hostView().getAsJsonArray("seats").size() == 2, "asked, and nobody sits down yet: " + k);
            ann.does("let", "{'id':'" + str(k, "id") + "','ok':false}");
            ben.knocks("no");
            check(!ben.view().toString().contains(game), "no code with a no");
            ben.does("knock", table + "}");
            ann.does("let", "{'id':'" + str(ann.gets("knocks", "Ben"), "id") + "','ok':true}");
            ben.knocks("in");
            check(game.equals(str(ben.view().getAsJsonObject("knock"), "code")), "let in: here is the game code");
            check(ann.no("let", "{'id':'" + str(k, "id") + "','ok':true}").contains("gone"), "once is enough");
            check(ann.no("let", "{'id':'nobody','ok':true}").contains("gone"), "who never knocked is not let in");

            cat.does("knock", table + "}");
            ann.gets("knocks", "Cat");
            ann.does("table", "{'on':false}");
            cat.loses("tables", "Ann");
            cat.knocks("gone");
            ann.does("table", "{'on':true}");
            cat.gets("tables", "Ann");
            ann.on.stopHosting("closed");
            cat.loses("tables", "Ann");
            ben.does("block", "{'code':'" + str(ann.view(), "code") + "','name':'Ann'}");
            ann.host("{'kind':'friend'}");
            check(!ann.on.hostView().has("anyone"), "a new room is for friends only again");
            ann.does("table", "{'on':true}");
            cat.gets("tables", "Ann");
            Thread.sleep(300);
            check(ben.in("tables", "Ann") == null, "Ben never sees a table of somebody he blocked");
        } finally { stop(point); }
    }

    static void friendsKey() throws Exception {
        Process point = point(OnlineTests.freePort());
        if (point == null) return;
        long knock = Friends.KNOCK_MS;
        try (App ann = new App("Ann"); App ben = new App("Ben")) {
            ann.open();
            ben.open();
            String anns = str(ann.view(), "code"), bens = str(ben.view(), "code");
            ann.does("add", "{'code':'" + bens + "'}");
            ben.gets("asks", "Ann");
            ann.does("forget", "{'code':'" + bens + "'}");
            ben.loses("asks", "Ann");
            friends(ann, ben);
            // the key's file and the list's are busy at the start: we stay who we are
            ann.quit();
            Path k = ann.tmp.resolve("friends/key"), l = ann.tmp.resolve("friends/friends.json");
            try (var ch = java.nio.channels.FileChannel.open(k, java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE); var lock = ch.lock();
                 var ch2 = java.nio.channels.FileChannel.open(l, java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE); var lock2 = ch2.lock()) {
                ann.start();
                ann.ask("open", "{'name':'Ann'}");   // (Windows says it is busy; Linux lets us read it)
            }
            ann.open();
            check(anns.equals(str(ann.view(), "code")), "the same friend code as before");
            ann.sees("Ben", "online");
            check(!Files.exists(ann.tmp.resolve("friends/key.bad")), "nothing was put aside");
            // a broken one is kept
            ann.quit();
            Files.writeString(k, "nonsense");
            ann.start();
            ann.open();
            check(!anns.equals(str(ann.view(), "code")) && Files.readString(ann.tmp.resolve("friends/key.bad")).equals("nonsense"), "a broken key: a new one, the old file is kept");
            // nobody answers at the door
            Friends.KNOCK_MS = 1500;
            ben.host("{'kind':'friend'}");
            ben.does("table", "{'on':true}");
            ann.does("look", "{'on':true}");
            ann.does("knock", "{'table':'" + str(ann.gets("tables", "Ben"), "id") + "'}");
            ann.knocks("late");
            ben.loses("knocks", "Ann");
        } finally { Friends.KNOCK_MS = knock; stop(point); }
    }
}
