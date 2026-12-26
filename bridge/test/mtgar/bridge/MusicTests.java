// Proliferate fork: "music together" (Music.java) and the TURN settings (P2p.java). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** java bridge/Launcher.java test musicQueue musicRoom turnSettings */
final class MusicTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    private static final Music.Who HANA = new Music.Who("host", "Hana", true), GUS = new Music.Who("g1", "Gus", false), IDA = new Music.Who("g2", "Ida", false);

    private static JsonObject o(String s) { return OnlineTests.obj(s); }
    private static JsonObject add(String id) { return o("{'op':'add','id':'" + id + "','title':'Song " + id.charAt(0) + "'}"); }
    private static int n(Music m) { return m.view(HANA).getAsJsonObject("now").get("n").getAsInt(); }
    private static String playing(Music m) { JsonObject v = m.view(HANA); return v.has("now") ? v.getAsJsonObject("now").get("id").getAsString() : ""; }

    /** The queue on a clock of its own: who may do what, positions, and one song after the other. */
    static void queue() {
        AtomicLong t = new AtomicLong(1_000_000);
        AtomicInteger told = new AtomicInteger();
        Music m = new Music(t::get, told::incrementAndGet);
        check(m.apply(GUS, o("{'op':'add','id':'https://evil'}")) != null, "only a video id is taken");
        check(m.apply(GUS, o("{'op':'add','id':{}}")) != null && m.apply(GUS, o("{}")) != null, "nonsense is refused, not thrown");
        check(told.get() == 0, "refusals are not sent round");
        check(m.apply(GUS, add("aaaaaaaaaaa")) == null && playing(m).equals("aaaaaaaaaaa"), "the first song starts at once");
        m.apply(IDA, add("bbbbbbbbbbb"));
        m.apply(HANA, add("ccccccccccc"));
        t.addAndGet(30_000);
        check(m.view(GUS).get("pos").getAsLong() == 30_000, "everybody is told the same position");

        check(m.apply(IDA, o("{'op':'pause'}")) != null, "a friend can't pause");
        m.apply(HANA, o("{'op':'pause'}"));
        t.addAndGet(60_000);
        check(m.view(GUS).get("pos").getAsLong() == 30_000, "paused: the position stays");
        m.apply(HANA, o("{'op':'play'}"));
        t.addAndGet(5_000);
        check(m.view(GUS).get("pos").getAsLong() == 35_000, "and goes on from there");

        int first = n(m);
        check(m.apply(IDA, o("{'op':'skip','n':" + first + "}")) != null, "a friend can't skip somebody else's song");
        check(m.apply(GUS, o("{'op':'skip','n':" + first + "}")) == null && playing(m).equals("bbbbbbbbbbb"), "but can skip their own");
        m.apply(HANA, o("{'op':'skip','n':" + first + "}"));
        check(playing(m).equals("bbbbbbbbbbb"), "two people pressing Skip skip one song");

        m.apply(GUS, o("{'op':'length','n':" + n(m) + ",'seconds':10}"));
        m.apply(HANA, o("{'op':'length','n':" + n(m) + ",'seconds':200}"));
        m.apply(IDA, o("{'op':'length','n':" + n(m) + ",'seconds':5}"));
        check(m.view(HANA).getAsJsonObject("now").get("length").getAsLong() == 200_000, "the host's length counts");
        t.addAndGet(202_000);
        m.apply(GUS, o("{'op':'nothing'}"));
        check(playing(m).equals("ccccccccccc"), "the next song starts when one ends");

        m.apply(GUS, o("{'op':'failed','n':" + n(m) + "}"));
        check(playing(m).equals("ccccccccccc"), "one friend's trouble doesn't stop everybody's music");
        m.apply(HANA, o("{'op':'failed','n':" + n(m) + "}"));
        check(playing(m).isEmpty() && m.view(GUS).has("note"), "the host's does, and says so");

        for (int i = 0; i < Music.MAX_PER_FRIEND + 1; i++) check(m.apply(GUS, add("ddddddddddd")) == null, "song " + i);
        check(m.apply(GUS, add("ddddddddddd")) != null, "one friend can't fill the queue");
        check(m.apply(IDA, o("{'op':'open','on':true}")) != null, "only the host hands out control");
        m.apply(HANA, o("{'op':'open','on':true}"));
        check(m.apply(IDA, o("{'op':'pause'}")) == null, "then friends may pause");
        check(m.apply(GUS, o("{'op':'clear'}")) == null && m.view(HANA).getAsJsonArray("queue").isEmpty(), "with control everything that waits can be taken away");
        m.apply(HANA, o("{'op':'open','on':false}"));
        m.apply(IDA, add("eeeeeeeeeee"));
        JsonObject list = o("{'op':'addAll','songs':[{'id':'no'},{'title':'no id'}]}");
        for (int i = 0; i < Music.MAX_AT_ONCE + 20; i++) list.getAsJsonArray("songs").add(o("{'id':'fffffffffff','title':'Playlist " + i + "'}"));
        check(m.apply(GUS, list) == null && m.view(HANA).getAsJsonArray("queue").size() >= Music.MAX_AT_ONCE - 2, "a playlist goes in at once: " + m.view(HANA).getAsJsonArray("queue").size());
        check(m.apply(GUS, list) == null || m.view(HANA).getAsJsonArray("queue").size() <= Music.MAX_PER_FRIEND + 1, "and stops at a friend's limit");
        for (int i = 0; i < 4; i++) m.apply(HANA, list);
        check(m.view(HANA).getAsJsonArray("queue").size() == Music.MAX_QUEUE && m.apply(HANA, list) != null, "and at the queue's: " + m.view(HANA).getAsJsonArray("queue").size());
        check(m.apply(HANA, o("{'op':'addAll','songs':[]}")) != null, "an empty list is refused");
        m.apply(GUS, o("{'op':'clear'}"));
        boolean gus = false;
        for (var e : m.view(GUS).getAsJsonArray("queue")) gus |= e.getAsJsonObject().get("mine").getAsBoolean();
        check(!gus && m.view(GUS).getAsJsonArray("queue").size() > 0, "a friend clears only their own songs");
        m.apply(HANA, o("{'op':'clear'}"));
        check(m.view(HANA).getAsJsonArray("queue").isEmpty(), "the host clears them all");
        shuffled(m);
        check(Music.cleanTitle("a\n\u202eb  c" + "x".repeat(300)).length() == Music.MAX_TITLE, "titles are short and plain");
        m.close();
    }

    private static java.util.List<Integer> waiting(Music m) {
        java.util.List<Integer> ns = new java.util.ArrayList<>();
        for (var e : m.view(HANA).getAsJsonArray("queue")) ns.add(e.getAsJsonObject().get("n").getAsInt());
        return ns;
    }

    /** 0.7.1: shuffle mixes what waits, for everybody; off = the order the songs were added in. */
    private static void shuffled(Music m) {
        for (int i = 0; i < 40; i++) m.apply(HANA, add("ggggggggggg"));
        int now = n(m);
        var order = waiting(m);
        check(m.apply(GUS, o("{'op':'shuffle','on':true}")) != null && waiting(m).equals(order), "a friend can't shuffle the host's queue");
        check(m.apply(HANA, o("{'op':'shuffle','on':true}")) == null && m.view(GUS).get("shuffle").getAsBoolean(), "the host can, and friends see it");
        var mixed = waiting(m);
        check(!mixed.equals(order) && mixed.stream().sorted().toList().equals(order) && n(m) == now, "mixed, none lost or doubled, and the song that plays goes on");
        int before = mixed.size(), last = 0;
        for (int i = 0; i < 20; i++) { m.apply(GUS, add("hhhhhhhhhhh")); if (waiting(m).get(waiting(m).size() - 1) == java.util.Collections.max(waiting(m))) last++; }
        check(waiting(m).size() == before + 20 && last < 20, "songs added now land anywhere, not only at the end: " + last);
        int upNext = waiting(m).get(0);
        m.apply(HANA, o("{'op':'skip','n':" + now + "}"));
        check(n(m) == upNext, "the queue everybody sees is the order they play in");
        m.apply(HANA, o("{'op':'shuffle','on':false}"));
        check(waiting(m).equals(waiting(m).stream().sorted().toList()) && !m.view(GUS).get("shuffle").getAsBoolean(), "off: the order they were added in");
        m.apply(HANA, add("iiiiiiiiiii"));
        check(waiting(m).get(waiting(m).size() - 1).equals(java.util.Collections.max(waiting(m))), "and new songs go to the end again");
    }

    /** A real room: what the host adds reaches a friend's lobby, and the other way round; the end of a song by the timer. */
    static void room() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-music-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        try {
            JsonObject h = on.host(o("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'},{'kind':'ai'}],'lan':true,'online':false}"));
            check(h.get("ok").getAsBoolean(), "hosting: " + h);
            String code = h.get("code").getAsString();
            OnlineTests.Ws gus = OnlineTests.Ws.open("ws://127.0.0.1:" + lan + "/r/" + code);
            gus.send(o("{'type':'hello','room':'" + code + "','name':'Gus','v':1}"));
            JsonObject lobby = gus.nextOfType("lobby", 15000);
            check(lobby != null && lobby.has("music") && !lobby.getAsJsonObject("music").has("now"), "the lobby says there is no music yet");
            gus.send(o("{'type':'music','op':'add','id':'aaaaaaaaaaa','title':'One'}"));
            JsonObject m = gus.nextOfType("music", 5000);
            check(m != null && m.get("playing").getAsBoolean() && m.getAsJsonObject("now").get("mine").getAsBoolean() && !m.get("control").getAsBoolean(), "a friend's song plays: " + m);
            gus.send(o("{'type':'music','op':'pause'}"));
            check(gus.nextOfType("musicError", 5000) != null, "and pausing is refused");
            gus.send(o("{'type':'music','op':'add','id':'bbbbbbbbbbb','title':'Two'}"));
            check(gus.nextOfType("music", 5000).getAsJsonArray("queue").size() == 1, "the second waits");
            gus.send(o("{'type':'music','op':'length','n':1,'seconds':2}"));
            check(gus.nextOfType("music", 5000).getAsJsonObject("now").has("length"), "its length is known");
            m = gus.nextOfType("music", 8000);
            check(m != null && "bbbbbbbbbbb".equals(m.getAsJsonObject("now").get("id").getAsString()), "nobody asked, and the next song started: " + m);
            on.stopHosting("test over");
        } finally {
            on.stopHosting("test over");
        }
    }

    static void turnSettings() throws Exception {
        check(P2p.turnUrls("turn.example.org:3478").equals(java.util.List.of("turn:turn.example.org:3478")), "host:port is enough");
        check(P2p.turnUrls("turns:t.example.org:443?transport=tcp, turn:t.example.org").size() == 2, "several addresses");
        for (String bad : new String[] {"http://x.example", "turn:", "turn:a b;c", "stun:x.example:1"}) {
            boolean refused;
            try { P2p.turnUrls(bad); refused = false; } catch (java.io.IOException e) { refused = true; }
            check(refused, "refused: " + bad);
        }
        try {
            boolean refused;
            try { P2p.api("turn", o("{'url':'turn:x.example.org'}"), null); refused = false; } catch (java.io.IOException e) { refused = true; }
            check(refused, "a user name and password are needed");
            // TURN_TEST=<url>,<user>,<password>: a real server; the host may only use it, the friend knows nothing of it
            String real = System.getenv("TURN_TEST");
            if (real == null) return;
            String[] p = real.split(",");
            P2p.api("turn", o("{'url':'" + p[0] + "','user':'" + p[1] + "','password':'wrong'}"), null);
            boolean works;
            try { P2p.api("turntest", null, null); works = true; } catch (java.io.IOException e) { works = false; }
            check(!works, "a wrong password is noticed");
            P2p.api("turn", o("{'url':'" + p[0] + "','user':'" + p[1] + "','password':'" + p[2] + "'}"), null);
            P2p.api("turntest", null, null);
            System.setProperty("proliferate.ice.host", "relay");
            P2pTests.tunnel();
            System.out.println("  a whole game went through the TURN server");
        } finally {
            System.clearProperty("proliferate.ice.host");
            P2p.api("turn", new JsonObject(), null);
        }
    }
}
