// Proliferate fork (0.7.1): reactions, the turn clock, and the list of games with friends. GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;

final class FriendsExtrasTests {
    private FriendsExtrasTests() {}

    static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static JsonObject o(String s) { return OnlineTests.obj(s); }

    /** At a real table: a word reaches everyone, nonsense nobody; the clock counts and starts again with each turn; the friend's app gets the result. */
    static void table() throws Exception {
        StandInTests.table(false, (on, host, friend, again) -> {
            friend.ws.send(o("{'type':'react','r':'nice'}"));
            JsonObject h = StandInTests.until(host, 30000, "the host never saw Gus's word", m -> StandInTests.is(m, "react"), friend);
            check("Gus".equals(ScriptPolicy.str(h, "by")) && "nice".equals(ScriptPolicy.str(h, "r")) && !h.get("mine").getAsBoolean(), "Gus says it: " + h);
            Thread.sleep(1600);
            for (String bad : new String[] {"'<b>x</b>'", "'nonsense'", "{}", "5"}) friend.ws.send(o("{'type':'react','r':" + bad + "}"));
            host.ws.send(o("{'type':'react','r':'gg'}"));
            host.ws.send(o("{'type':'react','r':'wow'}"));   // too quick
            int seen = 0;
            for (long end = System.currentTimeMillis() + 1500; System.currentTimeMillis() < end; ) {
                JsonObject m = host.read(50, false);
                if (m == null || !StandInTests.is(m, "react")) continue;
                seen++;
                check("gg".equals(ScriptPolicy.str(m, "r")) && m.get("mine").getAsBoolean(), "only the host's own word: " + m);
            }
            check(seen == 1, "one word in a moment: " + seen);

            check(on.hostClock(o("{'clock':1}")).get("clock").getAsInt() == 1, "the clock is on");
            JsonObject c = StandInTests.until(host, 30000, "no clock", m -> StandInTests.is(m, "clock") && m.get("on").getAsBoolean() && "Hana".equals(ScriptPolicy.str(m, "name")), friend);
            check(c.get("limit").getAsInt() == 60, "one minute: " + c);
            StandInTests.until(host, 30000, "no question", m -> StandInTests.is(m, "decision") && host.turn() > 0, friend);
            int turn = host.turn();
            Thread.sleep(1200);
            host.reply(host.open);
            JsonObject off = StandInTests.until(host, 5000, "the clock never stopped", m -> StandInTests.is(m, "clock") && !m.get("on").getAsBoolean() && "Hana".equals(ScriptPolicy.str(m, "name")));
            check(off.get("ms").getAsLong() >= 1100 && off.get("ms").getAsLong() < 60_000, "Hana's second counts: " + off);
            JsonObject fresh = StandInTests.until(host, 60000, "no next turn", m -> StandInTests.is(m, "clock") && host.turn() > turn && m.get("ms").getAsLong() < 1000, friend);
            check(fresh != null, "a new turn starts at zero");
            check(on.hostClock(o("{'clock':0}")).get("clock").getAsInt() == 0, "off again");
            StandInTests.until(host, 5000, "nobody hears that it is off", m -> StandInTests.is(m, "clock") && m.get("limit").getAsInt() == 0);

            host.ws.send(o("{'concede':true}"));
            JsonObject over = StandInTests.until(host, 20000, "no end", m -> StandInTests.is(m, "gameOver"), friend);
            check(over.getAsJsonArray("table").size() == 2 && over.has("gameId"), "who sat at the table: " + over.get("table"));
            JsonObject r = StandInTests.lobby.nextOfType("result", 10000);
            check(r != null && r.get("you").getAsInt() == 2 && r.getAsJsonObject("result").get("gameId").equals(over.get("gameId")), "the friend's app gets the result: " + r);

            Path dir = Files.createTempDirectory("proliferate-history-test");
            AppServer app = new AppServer(dir.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
            app.value.setRecords(dir.resolve("records.json"));
            r.add("deck", o("{'file':'Pirates.txt'}"));
            for (int i = 0; i < 2; i++) check(app.value.friendsGame(r).get("ok").getAsBoolean(), "filed");   // (twice: the lobby came back)
            JsonObject f = app.value.records.friends(10);
            JsonObject hana = f.getAsJsonArray("friends").get(0).getAsJsonObject(), game = f.getAsJsonArray("records").get(0).getAsJsonObject();
            check(f.get("total").getAsInt() == 1 && hana.get("name").getAsString().equals("Hana") && hana.get("you").getAsInt() == 1 && hana.get("they").getAsInt() == 0, "Gus won one against Hana: " + f);
            check(game.get("result").getAsString().equals("win") && game.getAsJsonObject("deck").get("key").getAsString().equals("file:Pirates.txt"), "with that deck: " + game);
            check(app.value.records.summary().getAsJsonObject("decks").has("file:Pirates.txt"), "it counts for the deck too");
        });
    }

    /** What the list makes of several games, and what is no game. */
    static void history() throws Exception {
        Path dir = Files.createTempDirectory("proliferate-history-test");
        RecordsStore s = new RecordsStore(dir.resolve("records.json"));
        String ana = "{'name':'Ana','deck':'a','friend':true}", ai = "{'name':'Ashling','deck':'x'}", bo = "{'name':'Bo','deck':'b','friend':true}";
        s.add(o("{'id':'g-1','result':'win','winner':'You','opponents':[" + ana + "," + ai + "]}"));
        s.add(o("{'id':'g-2','result':'loss','winner':'Ana','opponents':[" + ana + "," + bo + "]}"));
        s.add(o("{'id':'g-3','result':'loss','winner':'Ashling','opponents':[" + ana + "," + ai + "]}"));
        s.add(o("{'id':'g-4','result':'draw','opponents':[" + bo.replace("Bo", "BO") + "]}"));
        s.add(o("{'id':'g-5','result':'win','winner':'You','opponents':[" + ai + "]}"));   // no friend
        s.add(o("{'id':'g-4','result':'win','opponents':[" + bo + "]}"));                   // that one again
        JsonObject f = s.friends(2);
        JsonArray l = f.getAsJsonArray("friends");
        check(f.get("total").getAsInt() == 4 && f.getAsJsonArray("records").size() == 2 && l.size() == 2, "four games, two people: " + f);
        JsonObject b = l.get(0).getAsJsonObject(), a = l.get(1).getAsJsonObject();
        check(a.get("games").getAsInt() == 3 && a.get("you").getAsInt() == 1 && a.get("they").getAsInt() == 1, "Ana 1 - 1, one for the AI: " + a);
        check(b.get("games").getAsInt() == 2 && b.get("you").getAsInt() == 0 && b.get("they").getAsInt() == 0 && b.get("draws").getAsInt() == 1, "Bo, however it is written: " + b);

        AppServer app = new AppServer(dir.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.value.setRecords(dir.resolve("other.json"));
        String t = "'table':[{'name':'Hana','deck':'h','person':true},{'name':'Gus','deck':'g','person':true}]";
        for (String bad : new String[] {"{}", "{'you':1}", "{'you':3,'result':{'gameId':'g-77','eliminated':[]," + t + "}}", "{'you':0,'result':{'gameId':'g-77'," + t + "}}",
                "{'you':1,'result':{'gameId':'../x'," + t + "}}", "{'you':1,'result':{'gameId':'g-77','table':5}}"})
            check(!app.value.friendsGame(o(bad)).get("ok").getAsBoolean(), "no game: " + bad);
        check(app.value.records.friends(9).get("total").getAsInt() == 0, "nothing was filed");
    }
}
