// Proliferate fork: the AIs talk at the table and keep their word (TableTalk), whispers (OnlineHost.write). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import forge.game.GameType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** java bridge/Launcher.java test talkWords talkLines talkDeal talkRoom */
final class TableTalkTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static JsonObject o(String s) { return OnlineTests.obj(s); }

    /** Says yes whenever it could. */
    private static Random willing() {
        return new Random(1) {
            @Override public double nextDouble() { return 0; }
            @Override public int nextInt(int n) { return 0; }
        };
    }

    private static final class Heard implements TableTalk.Out {
        final List<String> said = Collections.synchronizedList(new ArrayList<>());
        volatile JsonObject table;
        @Override public void say(String ai, String text, String to) { said.add(ai + (to == null ? "" : ">" + to) + ": " + text); }
        @Override public void table(String person, JsonObject talk) { table = talk; }
        /** The next line somebody says, "" = nobody says anything. */
        String next() throws InterruptedException {
            for (long end = System.currentTimeMillis() + 400; System.currentTimeMillis() < end; Thread.sleep(5)) if (!said.isEmpty()) return said.remove(0);
            return "";
        }
    }

    /** Which kind of line that is: "Aria>Ann: truce". */
    private static String kind(String line) {
        int c = line.indexOf(": ");
        if (c < 0) return line;
        for (var e : TableTalk.LINES.entrySet()) for (String l : e.getValue())
            if (line.substring(c + 2).matches(("\\Q" + l + "\\E").replace("%1", "\\E.+\\Q").replace("%2", "\\E.+\\Q"))) return line.substring(0, c + 2) + e.getKey();
        return line;
    }

    private static TableTalk table(Heard out) {
        TableTalk t = new TableTalk(List.of("Aria", "Bram"), List.of("Ann", "José Luis"), out, willing(), 0);
        t.bound = true;
        t.seen = new TableTalk.Seen(8, "Ann", List.of(s("Ann", 30, 10), s("José Luis", 30, 10), s("Aria", 30, 10), s("Bram", 30, 11)));
        return t;
    }
    private static TableTalk.Standing s(String n, int life, double strength) { return new TableTalk.Standing(n, life, strength); }

    static void words() throws Exception {
        String[][] all = {
            // said to one AI, in private: from Ann
            {"truce?", "Aria>Ann: truce"}, {"Let's not fight. Peace?", "Aria>Ann: truce"}, {"please don't attack me", "Aria>Ann: truce"}, {"want to team up?", "Aria>Ann: truce"},
            {"¿tregua?", "Aria>Ann: truce"}, {"hagamos una alianza", "Aria>Ann: truce"}, {"no me ataques por favor", "Aria>Ann: truce"}, {"¿somos aliados?", "Aria>Ann: truce"},
            {"attack Bram", "Aria>Ann: target"}, {"let's kill bram together!", "Aria>Ann: target"}, {"help me against Bram", "Aria>Ann: target"}, {"vamos a por Bram", "Aria>Ann: target"},
            {"ataquemos a jose luis", "Aria>Ann: target"}, {"can you focus José?", "Aria>Ann: target"}, {"attack yourself, Aria", ""}, {"mata a Aria", ""},
            {"hello!", "Aria>Ann: hello"}, {"hola", "Aria>Ann: hello"}, {"gg", "Aria>Ann: gg"}, {"buen juego", "Aria>Ann: gg"}, {"who is winning?", "Aria>Ann: threat"}, {"¿quién va ganando?", "Aria>Ann: threat"},
            {"what do you have in your hand?", "Aria>Ann: hand"}, {"you are stupid", "Aria>Ann: rude"}, {"thanks", "Aria>Ann: thanks"}, {"gracias", "Aria>Ann: thanks"}, {"the weather is nice today", "Aria>Ann: nice"},
            {"blue cheese tastes of blue", "Aria>Ann: what"}, {"are you a robot", "Aria>Ann: how"}, {"call it off", "Aria>Ann: noDeal"},
        };
        for (String[] a : all) {
            if (a[1].isEmpty()) continue;
            Heard h = new Heard();
            TableTalk t = table(h);
            t.heard("Ann", a[0], "Aria");
            String got = kind(h.next());
            check(got.equals(a[1]), "\"" + a[0] + "\" -> " + got + (got.equals(a[1]) ? "" : ", not " + a[1]));
            check(h.next().isEmpty(), "and one answer is enough");
            t.close();
        }

        // what comes of it
        Heard h = new Heard();
        TableTalk t = table(h);
        List<String> rivals = List.of("Ann", "José Luis", "Bram");
        check(t.wants("Aria", "Ann", rivals) == 0, "no deal, no difference");
        t.heard("Ann", "Aria, truce? Let's kill Bram", null);
        check(kind(h.next()).equals("Aria: truce") && kind(h.next()).equals("Aria: target"), "two things in one sentence, in front of everybody");
        check(t.wants("Aria", "Ann", rivals) == forge.ai.SmartAi.SPARE && t.wants("Aria", "Bram", rivals) == TableTalk.TARGET && t.wants("Bram", "Ann", rivals) == 0, "Aria spares Ann and goes after Bram; Bram promised nothing");
        check(t.wants("Aria", "Ann", List.of("Ann")) == 0, "with only Ann left there is nothing to keep");
        check(h.table.getAsJsonArray("deals").size() == 2 && h.table.toString().contains("\"until\":17"), "Ann's table shows both: " + h.table);
        t.heard("Ann", "do we still have a truce?", "Aria");
        Set<String> both = Set.of(kind(h.next()), kind(h.next()));
        check(both.equals(Set.of("Aria>Ann: stillTruce", "Aria>Ann: stillTarget")), "it remembers both: " + both);
        t.heard("José Luis", "attack Ann", "Aria");
        check(kind(h.next()).equals("Aria>José Luis: myAlly"), "and doesn't turn on who it has a truce with");
        t.heard("José Luis", "truce", "Aria");
        check(kind(h.next()).equals("Aria>José Luis: truce"), "a second truce");
        t.heard("Ann", "the deal is off", "Aria");
        check(kind(h.next()).equals("Aria>Ann: calledOff") && t.wants("Aria", "Ann", rivals) == 0 && h.table.getAsJsonArray("deals").isEmpty(), "called off");
        t.heard("Ann", "let's all attack Bram", null);
        check(kind(h.next()).equals("Aria: target"), "to everybody: only Aria can");
        t.heard("Ann", "Good luck, have fun", null);
        check(!h.next().isEmpty() && h.next().isEmpty(), "one of them answers, not all");
        t.close();

        for (String[] w : new String[][] {{"/w aria truce?", "Aria|truce?"}, {"/whisper jose luis hi", "José Luis|hi"}, {"/susurrar José: hola", "José Luis|hola"}, {"/W Bram", "Bram|"}, {"/w nobody hi", "null|nobody hi"}, {"/w A hi", "null|A hi"}, {"/w @Aria, now!", "Aria|now!"}}) {
            TableTalk.Whisper x = TableTalk.whisper(w[0], List.of("Aria", "Bram", "Ann", "José Luis"));
            check((x.to() + "|" + x.text()).equals(w[1]), w[0] + " -> " + x);
        }
        check(TableTalk.whisper("w/ Aria and friends", List.of("Aria")) == null && TableTalk.whisper("/wow", List.of("Aria")) == null, "no whisper");
    }

    /** Whatever an AI can say is there in Spanish too. */
    static void lines() throws Exception {
        Set<String> known = new HashSet<>();
        for (String l : Files.readAllLines(LiveTests.bridge.resolve("web/app/assets/lang/es/app.txt"))) if (l.indexOf('\t') > 0) known.add(l.substring(0, l.indexOf('\t')));
        List<String> missing = new ArrayList<>();
        for (List<String> ls : TableTalk.LINES.values()) for (String l : ls) if (!known.contains(l)) missing.add(l);
        check(missing.isEmpty(), "every line has its Spanish one; missing: " + missing);
    }

    private record Talking(Channel in, TableTalk talk) implements Channel {
        @Override public void send(JsonObject m) { in.send(m); }
        @Override public JsonObject receive() { return in.receive(); }
        @Override public JsonObject takeSaid() { return in.takeSaid(); }
    }

    /** The same board four times: Opponent has the creatures, Ann and Cora nothing to block with; whom does it attack? */
    private static String attacked(String... said) throws Exception {
        List<String> board = new ArrayList<>(List.of("turn=1", "activeplayer=p1", "activephase=UPKEEP", "removesummoningsickness=true", "p1battlefield=Serra Angel;Hill Giant;Craw Wurm", "p1hand="));
        for (int i = 0; i < 3; i++) { board.add("p" + i + "life=40"); board.add("p" + i + "library=" + BoardsQaTests.many("Wastes", 12)); }
        board.addAll(List.of("p0hand=", "p2hand=", "p0battlefield=Plains;Plains", "p2battlefield=Island;Island"));
        Heard h = new Heard();
        TableTalk t = new TableTalk(List.of("Bram", "Cora"), List.of("Ann"), h, willing(), 0);
        StringBuilder log = new StringBuilder();
        QueueChannel[] pair = QueueChannel.pair();
        ScriptPolicy p = LiveTests.policy();
        boolean[] first = {true};
        LiveTests.runClient(pair[1], new ScriptPolicy(List.of()) {
          @Override public JsonObject onMessage(JsonObject m) {
            if (m.has("log")) synchronized (log) { log.append(m.get("log")); }
            if ("decision".equals(ScriptPolicy.str(m, "type")) && first[0]) {   // before anything happens on this board
                first[0] = false;
                for (String s : said) t.heard("Ann", s, "Bram");
                try { Thread.sleep(400); } catch (InterruptedException e) { return null; }
            }
            return p.onMessage(m);
          }
        });
        LiveGame.play(LiveTests.decksDir(), List.of(new LiveGame.Seat("Ann", "mono-green.dck", new Talking(pair[0], t)), new LiveGame.Seat("Bram", "mono-red.dck", null), new LiveGame.Seat("Cora", "mono-red.dck", null)),
                42, board, GameType.Constructed, 5);
        t.close();
        Set<String> who = new java.util.TreeSet<>();
        var m = java.util.regex.Pattern.compile("Bram assigned [^\"]*? to attack (Ann|Cora)").matcher(log);
        while (m.find()) who.add(m.group(1));
        System.out.println("  " + List.of(said) + " -> " + who + " " + h.said.stream().limit(6).toList());
        check(!h.said.isEmpty() || said.length == 0, "Bram answers");
        return String.join(" ", who);
    }

    static void deal() throws Exception {
        String plain = attacked();
        check(!plain.isEmpty(), "Bram attacks somebody: " + plain);
        check(attacked("truce?").equals("Cora"), "with a truce it never attacks Ann");
        check(attacked("attack Cora").equals("Cora"), "with a common enemy it goes after Cora");
    }

    /** A real room: whispers reach only the two of them, the AIs answer, and the spectators read neither. */
    static void room() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-talk-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        OnlineTests.Ws host = null;
        try {
            JsonObject h = on.host(o("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'ai'},{'kind':'ai'},{'kind':'friend'}],'lan':true,'online':false}"));
            String code = h.get("code").getAsString(), url = "ws://127.0.0.1:" + lan + "/r/" + code;
            OnlineTests.Ws gus = hello(url, code, "Gus", ""), ida = hello(url, code, "Ida", ",'watch':true");
            gus.send(o("{'type':'deck','random':true}"));
            check(gus.nextOfType("deckOk", 20000) != null, "Gus has a deck");
            gus.send(o("{'type':'chat','text':'/w hana I will go after the AI'}"));
            OnlineTests.waitFor(() -> on.hostView().toString().contains("go after the AI"), 5000, "the host reads the whisper");
            JsonObject echo = gus.nextOfType("chat", 5000);
            check(echo.get("mine").getAsBoolean() && "Hana".equals(ScriptPolicy.str(echo, "to")) && "I will go after the AI".equals(ScriptPolicy.str(echo, "text")), "and Gus sees it was sent: " + echo);
            check(ida.nextOfType("chat", 500) == null, "Ida doesn't");
            ida.send(o("{'type':'chat','text':'/whisper Gus good luck'}"));
            check("good luck".equals(ScriptPolicy.str(gus.nextOfType("chat", 5000), "text")) && !on.hostView().toString().contains("good luck"), "nor does the host's page show what Ida whispers to Gus");
            gus.send(o("{'type':'chat','text':'/w Nobody hello'}"));
            check(gus.nextOfType("notice", 5000) != null && !on.hostView().toString().contains("Nobody"), "a wrong name spoils nothing");

            gus.send(o("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "ready");
            JsonObject st = on.start(new JsonObject());
            check(st.has("ws"), "the game starts: " + st);
            JsonObject play = gus.nextOfType("start", 8000), go = ida.nextOfType("start", 8000);
            host = OnlineTests.Ws.open(st.get("ws").getAsString());
            host.send(o("{'type':'join','seat':1}"));
            OnlineTests.Ws friend = OnlineTests.Ws.open(url), watcher = OnlineTests.Ws.open(url);
            friend.send(o("{'type':'join','token':'" + play.get("token").getAsString() + "'}"));
            watcher.send(o("{'type':'join','token':'" + go.get("token").getAsString() + "'}"));
            check(friend.nextOfType("welcome", 15000) != null && watcher.nextOfType("welcome", 15000) != null && host.nextOfType("welcome", 15000) != null, "all three tables are open");
            OnlineTests.waitFor(() -> app.talk() != null && app.talk().bound(), 15000, "the AIs talk");

            friend.send(o("{'type':'chat','text':'/w Aria are you a robot?'}"));
            JsonObject mine = chat(friend, "robot"), answer = chat(friend, "\"to\":\"Gus\"");
            check(mine != null && mine.get("mine").getAsBoolean() && !mine.has("ai"), "my whisper: " + mine);
            check(answer != null && "Aria".equals(ScriptPolicy.str(answer, "from")) && answer.get("ai").getAsBoolean() && !answer.has("mine"), "Aria's answer, for Gus alone: " + answer);
            host.send(o("{'type':'chat','text':'Bram, attack Hana? No, truce!','to':'Bram'}"));
            JsonObject b = chat(host, "\"to\":\"Hana\"");
            check(b != null && "Bram".equals(ScriptPolicy.str(b, "from")), "Bram answers the host: " + b);
            host.send(o("{'type':'chat','text':'hello Aria'}"));
            JsonObject open = chat(host, "\"from\":\"Aria\"");
            check(open != null && !open.has("to"), "said aloud, answered aloud: " + open);
            StringBuilder others = new StringBuilder();
            for (String t; (t = watcher.next(300)) != null; ) if (t.contains("\"chat\"")) others.append(t);
            check(others.toString().contains("hello Aria") && !others.toString().contains("robot") && !others.toString().contains("\"to\"") && !others.toString().contains("\"talk\""), "a spectator reads only what is said aloud");
            for (OnlineTests.Ws w : List.of(friend, host, watcher)) w.send(o("{'type':'chat','log':true}"));
            JsonObject f = friend.nextOfType("chatLog", 5000), hh = host.nextOfType("chatLog", 5000), i = watcher.nextOfType("chatLog", 5000);
            check(f.toString().contains("robot") && f.has("talk") && f.getAsJsonObject("talk").getAsJsonArray("ais").size() == 2, "Gus's own log keeps his whispers, and knows the AIs: " + f.get("talk"));
            check(!hh.toString().contains("robot") && hh.toString().contains("No, truce!") && !i.toString().contains("robot") && !i.has("talk"), "nobody else's does");
        } finally {
            if (host != null) host.abort();
            on.stopHosting("test over");
            app.stop("test over");
        }
    }

    private static OnlineTests.Ws hello(String url, String code, String name, String more) {
        OnlineTests.Ws w = OnlineTests.Ws.open(url);
        w.send(o("{'type':'hello','room':'" + code + "','name':'" + name + "','v':1,'canWatch':true" + more + "}"));
        return w;
    }

    private static JsonObject chat(OnlineTests.Ws w, String with) throws InterruptedException {
        for (long end = System.currentTimeMillis() + 9000; System.currentTimeMillis() < end; ) {
            JsonObject m = w.nextOfType("chat", 3000);
            if (m != null && m.toString().contains(with)) return m;
        }
        return null;
    }
}
