// Proliferate fork: sleeves, playmats and foils (Looks.java, DeckImport's *F*). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/** java bridge/Launcher.java test looksPictures looksRoom foilMarks */
final class LooksTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static JsonObject o(String s) { return OnlineTests.obj(s); }

    /** A picture of that size: only its header is real. */
    private static String jpeg(int w, int h, int bytes) {
        byte[] b = new byte[Math.max(bytes, 40)];
        int[] head = {0xFF, 0xD8, 0xFF, 0xE0, 0, 4, 1, 1, 0xFF, 0xC0, 0, 11, 8, h >> 8, h & 255, w >> 8, w & 255, 1, 1, 0x11, 0};
        for (int i = 0; i < head.length; i++) b[i] = (byte) head[i];
        return Base64.getEncoder().encodeToString(b);
    }
    private static JsonObject part(String kind, int part, int of, String data) {
        JsonObject m = o("{'type':'look','kind':'" + kind + "','part':" + part + ",'of':" + of + "}");
        m.addProperty("data", data);
        return m;
    }
    private static String refused(Looks l, JsonObject m) {
        try { l.apply("g1", "Gus", m); return null; } catch (IllegalArgumentException e) { return e.getMessage(); }
    }

    /** What is taken from a player, and what isn't. */
    static void pictures() {
        Looks l = new Looks();
        String pic = jpeg(400, 560, 9000);
        int half = pic.length() / 2;
        check(l.apply("g1", "Gus", part("sleeve", 0, 2, pic.substring(0, half))) == null, "half a picture is not one yet");
        check(l.messages("g1", null).stream().noneMatch(m -> m.has("data")), "and is not shown to anybody");
        check("sleeve".equals(l.apply("g1", "Gus", part("sleeve", 1, 2, pic.substring(half)))), "both halves are");
        check(l.messages("g1", "sleeve").get(0).get("data").getAsString().equals(pic), "the same picture goes to the others");
        check(l.others("g1").isEmpty() && !l.others("host").isEmpty(), "not back to its owner");
        String png = Base64.getEncoder().encodeToString("\u0089PNG not a jpeg, whatever it says it is".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        String svg = Base64.getEncoder().encodeToString("<svg onload=alert(1)></svg>          ".getBytes());
        for (JsonObject bad : new JsonObject[] {part("mat", 0, 1, png), part("mat", 0, 1, svg), part("mat", 0, 1, "\"><script>"), part("mat", 0, 1, jpeg(9000, 9000, 900)),
                part("mat", 5, 2, pic), part("mat", 0, 9999, pic), part("mat", -1, 1, pic), part("face", 0, 1, pic), part("sleeve", 0, 1, jpeg(400, 560, 200_000)), o("{'kind':'mat'}")})
            check(refused(l, bad) != null, "refused: " + bad.toString().substring(0, Math.min(80, bad.toString().length())));
        check(l.messages("g1", "mat").get(0).get("data").getAsString().isEmpty(), "nothing of it is kept");
        l.apply("g1", "Gus", o("{'kind':'style','foil':'all','finish':'<b>','tag':'t-1'}"));
        JsonObject style = l.messages("g1", "style").get(0);
        check(style.get("foil").getAsString().equals("all") && style.get("finish").getAsString().equals("rainbow") && l.tag("g1").equals("t-1"), "known words only: " + style);
        l.apply("g1", "Gus", part("sleeve", 0, 0, ""));
        check(l.messages("g1", null).stream().noneMatch(m -> m.has("data")), "taken off again");
        l.remove("g1");
        check(l.others("host").isEmpty(), "gone with the player");
    }

    /** In a room: a friend's sleeve reaches the host and the other friend, who may join later. */
    static void room() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-looks-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        try {
            JsonObject h = on.host(o("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'},{'kind':'friend'}],'lan':true,'online':false}"));
            String url = "ws://127.0.0.1:" + lan + "/r/", code = h.get("code").getAsString(), pic = jpeg(400, 560, 60_000);
            OnlineTests.Ws gus = OnlineTests.Ws.open(url + code);
            gus.send(o("{'type':'hello','room':'" + code + "','name':'Gus','v':1}"));
            check(gus.nextOfType("lobby", 15000).get("looks").getAsString().isEmpty(), "the host has nothing of Gus yet");
            for (int i = 0, n = 3, step = pic.length() / 3 + 1; i < n; i++) gus.send(part("sleeve", i, n, pic.substring(i * step, Math.min(pic.length(), (i + 1) * step))));
            gus.send(o("{'type':'look','kind':'style','foil':'all','finish':'galaxy','tag':'v1'}"));
            JsonObject seen = null;
            for (long end = System.currentTimeMillis() + 8000; System.currentTimeMillis() < end; Thread.sleep(50)) {
                seen = on.hostLooks();
                if (seen.toString().contains("galaxy") && seen.toString().contains(pic)) break;
            }
            check(seen != null && seen.toString().contains(pic) && seen.toString().contains("\"who\":\"Gus\""), "the host's table has Gus's sleeve");
            OnlineTests.Ws ida = OnlineTests.Ws.open(url + code);
            ida.send(o("{'type':'hello','room':'" + code + "','name':'Ida','v':1}"));
            boolean style = false, sleeve = false;
            for (int i = 0; i < 4 && !(style && sleeve); i++) {
                JsonObject m = ida.nextOfType("look", 8000);
                if (m == null) break;
                style |= "style".equals(ScriptPolicy.str(m, "kind")) && "galaxy".equals(ScriptPolicy.str(m, "finish"));
                sleeve |= pic.equals(ScriptPolicy.str(m, "data")) && "Gus".equals(ScriptPolicy.str(m, "who"));
            }
            check(style && sleeve, "a friend who comes later gets them too");
            ida.send(part("mat", 0, 1, "bm90IGEgcGljdHVyZSwgbm90IGF0IGFsbCwgcmVhbGx5"));
            check(gus.nextOfType("look", 1200) == null, "what is no picture is not passed on");
        } finally {
            on.stopHosting("test over");
        }
    }

    /** The table's bracket: everyone sees it and each deck's own; a stronger deck is marked and asked once more, not refused. */
    static void bracket() throws Exception {
        Path decks = Files.createTempDirectory("proliferate-bracket-test");
        int lan = OnlineTests.freePort();
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(lan, "127.0.0.1", "");
        OnlineHost on = app.online();
        try {
            JsonObject h = on.host(o("{'name':'Hana','format':'commander','bracket':4,'deck':{'precon':'Mutant Menace'},'seats':[{'kind':'friend'},{'kind':'ai','deck':{'random':true}}],'lan':true,'online':false}"));
            check(h.get("bracket").getAsInt() == 4, "the room is Bracket 4");
            int host = h.getAsJsonArray("seats").get(0).getAsJsonObject().getAsJsonObject("bracket").get("bracket").getAsInt();
            check(host >= 2 && host <= 5, "the host's deck has a bracket: " + host);
            check(h.getAsJsonArray("seats").get(2).toString().contains("Bracket 4"), "the AI seat says which precon it gets");
            String code = h.get("code").getAsString();
            OnlineTests.Ws gus = OnlineTests.Ws.open("ws://127.0.0.1:" + lan + "/r/" + code);
            gus.send(o("{'type':'hello','room':'" + code + "','name':'Gus','v':1}"));
            check(gus.nextOfType("lobby", 15000).get("bracket").getAsInt() == 4, "a friend sees it before choosing");
            JsonObject deck = o("{'type':'deck','name':'Three wishes'}");
            deck.addProperty("text", "Commander\n1 Okaun, Eye of Chaos\n\nDeck\n1 Jeska's Will\n1 Underworld Breach\n97 Mountain");
            gus.send(deck);
            JsonObject ok = gus.nextOfType("deckOk", 15000);
            check(ok != null && ok.getAsJsonObject("bracket").get("bracket").getAsInt() == 3 && ok.getAsJsonObject("bracket").get("gc").getAsInt() == 2, "two Game Changers read as Bracket 3: " + ok);
            gus.send(o("{'type':'ready','ready':true}"));
            JsonObject seat = null;
            for (long end = System.currentTimeMillis() + 8000; System.currentTimeMillis() < end; Thread.sleep(50)) {
                seat = on.hostView().getAsJsonArray("seats").get(1).getAsJsonObject();
                if (seat.get("ready").getAsBoolean()) break;
            }
            check(seat.get("ready").getAsBoolean() && seat.has("bracket"), "ready, and the host sees the bracket");
            check(ready(on.hostBracket(o("{'bracket':3}"))), "Bracket 3 still fits: nobody has to ready up again");
            check(!ready(on.hostBracket(o("{'bracket':2}"))), "Bracket 2 doesn't: Gus is asked again");
            gus.send(o("{'type':'ready','ready':true}"));
            for (long end = System.currentTimeMillis() + 8000; System.currentTimeMillis() < end && !ready(on.hostView()); Thread.sleep(50)) { }
            check(ready(on.hostView()), "and may play it anyway");
            check(on.hostBracket(o("{'bracket':99}")).get("bracket").getAsInt() == 0, "nonsense is any bracket");
        } finally {
            on.stopHosting("test over");
        }
    }
    private static boolean ready(JsonObject view) { return view.getAsJsonArray("seats").get(1).getAsJsonObject().get("ready").getAsBoolean(); }

    /** "1 Sol Ring (C21) 263 *F*": the same card to the rules, foil on the table and after saving. */
    static void marks() {
        DeckImport.Result r = DeckImport.parse("foils", "Commander\n1 Okaun, Eye of Chaos *F*\n\nDeck\n1 Sol Ring *F*\n1 Arcane Signet *E*\n1 Krark's Thumb\n96 Mountain", true);
        String text = String.valueOf(r.parsed());
        forge.deck.CardPool main = r.parsed().getMain();
        for (var e : main) {
            boolean foil = e.getKey().isFoil(), want = java.util.List.of("Sol Ring", "Arcane Signet").contains(e.getKey().getName());
            check(foil == want, e.getKey().getName() + (want ? " is foil" : " is not foil"));
        }
        check(main.countByName("Sol Ring") == 1 && main.countByName("Mountain") == 96, "the cards are the same ones: " + text);
        check(r.parsed().getCommanders().size() == 1 && r.parsed().getCommanders().get(0).isFoil(), "a foil commander is still the commander");
    }
}
