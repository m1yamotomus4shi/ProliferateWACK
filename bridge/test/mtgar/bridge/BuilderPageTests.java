// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Deck Builder, what its page asks besides decks: a finished deck with other numbers, a card by its name, creature types, a second commander. */
public final class BuilderPageTests {
    private BuilderPageTests() {}
    private static int ok, bad;
    private static BracketAnalyzer.Data data;
    private static void check(String what, boolean yes, Object got) { if (yes) ok++; else { bad++; String g = String.valueOf(got); System.out.println("FAIL " + what + ": " + g.substring(0, Math.min(400, g.length()))); } }
    private static JsonObject q(String json) { return JsonParser.parseString(json.replace('\'', '"').replace('`', '\'')).getAsJsonObject(); }
    private static JsonObject call(String route, JsonObject o) { return BuilderApi.call(route, o, data); }
    private static JsonObject call(String route, String json) { return call(route, q(json)); }
    private static List<JsonObject> list(JsonObject o, String k) { List<JsonObject> l = new ArrayList<>(); if (o.has(k)) for (JsonElement e : o.getAsJsonArray(k)) l.add(e.getAsJsonObject()); return l; }
    private static String s(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsString() : ""; }
    private static JsonObject deck(JsonObject o) { JsonObject d = new JsonObject(); for (JsonObject c : list(o, "cards")) d.add(s(c, "name"), c.get("count")); return d; }
    private static int pile(JsonObject o, String... p) { int n = 0; for (JsonObject c : list(o, "cards")) if (List.of(p).contains(s(c, "pile"))) n += c.get("count").getAsInt(); return n; }
    private static int apart(JsonObject a, JsonObject b) { int n = 0; for (Map.Entry<String, JsonElement> e : a.entrySet()) n += Math.max(0, e.getValue().getAsInt() - (b.has(e.getKey()) ? b.get(e.getKey()).getAsInt() : 0)); return n; }
    private static JsonObject with(String wish, JsonObject deck, String more) { JsonObject o = q("{" + wish + more + "}"); o.add("deck", deck); return o; }

    private static void adjust() {
        for (String wish : List.of("'commander':'Krenko, Mob Boss','style':'tribal','tribe':'Goblin','bracket':3", "'commander':'Meren of Clan Nel Toth','style':'aristocrats','bracket':2", "'commander':'Atraxa, Praetors` Voice','style':'counters','bracket':3,'budget':80",
                "'commanders':['Tymna the Weaver','Thrasios, Triton Hero'],'style':'goodstuff','bracket':4")) {
            JsonObject b = call("build", "{" + wish + "}"), d = deck(b), same = call("adjust", with(wish, d, ""));
            check("built " + wish, b.get("total").getAsInt() == 100, b);
            check("nothing asked: the same deck " + wish, same.has("total") && same.get("total").getAsInt() == 100 && deck(same).equals(sorted(d, deck(same))), apart(d, deck(same)) + " " + same.get("error"));
            check("the same facts", same.getAsJsonObject("bracket").get("bracket").equals(b.getAsJsonObject("bracket").get("bracket")) && same.getAsJsonObject("bracket").getAsJsonArray("gameChangers").size() == b.getAsJsonObject("bracket").getAsJsonArray("gameChangers").size() && same.getAsJsonObject("money").get("cost").equals(b.getAsJsonObject("money").get("cost")), same.get("bracket") + " " + b.get("bracket"));
            int lands = pile(b, "lands"), ramp = pile(b, "ramp"), draw = pile(b, "draw"), rem = pile(b, "removal"), wip = pile(b, "wipes"), prot = pile(b, "protection");
            // two more lands, one card draw less, one wipe more: exactly that, and the plan gives the rest
            String slots = ",'slots':{'lands':" + (lands + 2) + ",'ramp':" + ramp + ",'draw':" + (draw - 1) + ",'removal':" + (rem + wip + 1) + ",'wipes':" + (wip + 1) + ",'protection':" + prot + "}";
            JsonObject n = call("adjust", with(wish, d, slots));
            check("the numbers are met " + wish, pile(n, "lands") == lands + 2 && pile(n, "ramp") == ramp && pile(n, "draw") == draw - 1 && pile(n, "removal") == rem && pile(n, "wipes") == wip + 1 && pile(n, "protection") == prot && n.get("total").getAsInt() == 100,
                    List.of(pile(n, "lands"), pile(n, "ramp"), pile(n, "draw"), pile(n, "removal"), pile(n, "wipes"), pile(n, "protection")) + " wanted " + slots + " " + n.get("changed"));
            check("and nothing else is touched", apart(d, deck(n)) <= 4, apart(d, deck(n)));
            if (wish.contains("budget")) check("inside the budget", n.getAsJsonObject("money").get("cost").getAsDouble() <= 80.01, n.get("money"));
            // a card nobody wants, one that must be in, a limit per card
            String gone = s(list(b, "cards").get(3), "name"), in = wish.contains("Krenko") ? "Lightning Bolt" : wish.contains("Meren") ? "Doom Blade" : "Negate";
            n = call("adjust", with(wish, d, ",'keep':['" + in + "'],'never':['" + gone.replace('\'', '`') + "']"));
            check("never and keep", deck(n).has(in) && !deck(n).has(gone) && n.get("total").getAsInt() == 100 && apart(d, deck(n)) <= 2, deck(n).has(in) + " " + deck(n).has(gone) + " " + apart(d, deck(n)));
            n = call("adjust", with(wish, d, ",'cap':3,'gameChangers':false"));
            int over = 0, gc = 0, was = 0;
            for (JsonObject c : list(n, "cards")) { if (c.has("price") && !c.get("price").isJsonNull() && c.get("price").getAsDouble() > 3) over++; if (c.has("gameChanger")) gc++; }
            for (JsonObject c : list(b, "cards")) if (c.has("gameChanger") || c.has("price") && (c.get("price").isJsonNull() || c.get("price").getAsDouble() > 3)) was++;
            check("a price limit and no Game Changers", over == 0 && gc == 0 && n.get("total").getAsInt() == 100 && apart(d, deck(n)) <= was + 8, over + " too dear, " + gc + " Game Changers, " + apart(d, deck(n)) + " changed for " + was + " " + n.get("changed"));
            for (String p : List.of("ramp", "draw", "removal", "wipes", "protection")) check("the jobs stay filled: " + p, pile(n, p) == pile(b, p), pile(n, p) + ", before " + pile(b, p));
        }
        JsonObject b = call("build", "{'commander':'Krenko, Mob Boss','cap':2,'gameChangers':false,'bracket':3}");
        check("built under a price limit", list(b, "cards").stream().allMatch(c -> !c.has("gameChanger") && (!c.has("price") || !c.get("price").isJsonNull() && c.get("price").getAsDouble() <= 2)), b.get("changed"));
        // 98 cards, 103 cards: 100 again
        JsonObject d = deck(b), few = d.deepCopy(), many = d.deepCopy();
        few.remove(s(list(b, "cards").get(0), "name")); few.remove(s(list(b, "cards").get(9), "name"));
        for (String x : List.of("Shock", "Lava Spike", "Fists of Flame")) many.addProperty(x, 1);
        check("two missing: filled", call("adjust", with("'commander':'Krenko, Mob Boss'", few, "")).get("total").getAsInt() == 100, "");
        check("three too many: out", call("adjust", with("'commander':'Krenko, Mob Boss'", many, "")).get("total").getAsInt() == 100, "");
        check("no deck", call("adjust", "{'commander':'Krenko, Mob Boss'}").has("cant"), "");
    }
    /** The same entries as x, in the order of y, so that equals() compares what is in them. */
    private static JsonObject sorted(JsonObject x, JsonObject y) { JsonObject o = new JsonObject(); for (String k : y.keySet()) if (x.has(k)) o.add(k, x.get(k)); for (String k : x.keySet()) if (!o.has(k)) o.add(k, x.get(k)); return o; }

    private static void names() {
        JsonObject o = call("cards", "{'commander':'Krenko, Mob Boss','text':'lightning b'}");
        check("lightning b", list(o, "cards").stream().anyMatch(c -> s(c, "name").equals("Lightning Bolt")) && list(o, "cards").stream().allMatch(c -> s(c, "ci").matches("R?")), o);
        JsonObject bolt = list(call("cards", "{'commander':'Krenko, Mob Boss','text':'lightning bolt'}"), "cards").get(0);
        check("the facts of a card", s(bolt, "name").equals("Lightning Bolt") && s(bolt, "mana").equals("{R}") && s(bolt, "type").equals("Instant") && s(bolt, "pile").equals("removal") && !s(bolt, "why").isEmpty(), bolt);
        check("its product number", !ScryfallBulk.hasCards() || bolt.has("tcg"), bolt);
        check("a card of another colour says why", s(call("cards", "{'commander':'Krenko, Mob Boss','text':'counterspell'}"), "none").contains("Krenko only allows red"), call("cards", "{'commander':'Krenko, Mob Boss','text':'counterspell'}"));
        check("banned", s(call("cards", "{'commander':'Krenko, Mob Boss','text':'Black Lotus'}"), "none").contains("banned"), call("cards", "{'commander':'Krenko, Mob Boss','text':'Black Lotus'}"));
        check("nonsense", s(call("cards", "{'text':'qqqqzz'}"), "none").contains("don't know"), "");
        check("accents and commas don't matter", list(call("cards", "{'text':'lim duls va'}"), "cards").stream().anyMatch(c -> s(c, "name").contains("Vault")), "");
        check("one letter: nothing", list(call("cards", "{'text':'l'}"), "cards").isEmpty(), "");
        long t = System.nanoTime();
        for (String x : List.of("so", "sol r", "dragon", "the", "e")) call("cards", "{'commander':'Krenko, Mob Boss','text':'" + x + "'}");
        check("quick enough for typing", System.nanoTime() - t < 1_500_000_000L, (System.nanoTime() - t) / 1_000_000 + " ms for five");
    }

    private static void types() {
        JsonArray l = call("options", "{}").has("types") ? call("options", "{}").getAsJsonArray("types") : BuilderPage.types();
        Set<String> seen = new HashSet<>();
        for (JsonElement e : l) seen.add(s(e.getAsJsonObject(), "id"));
        check("many types, the famous ones too", l.size() > 80 && seen.containsAll(List.of("Dragon", "Vampire", "Zombie", "Elf", "Goblin", "Angel", "Sliver", "Merfolk")), l.size() + " " + seen);
        for (JsonElement e : l) {
            JsonObject t = e.getAsJsonObject();
            if (!List.of("Dragon", "Elf", "Sliver", "Human").contains(s(t, "id"))) continue;
            int n = call("commanders", "{'tribe':'" + s(t, "id") + "'}").get("total").getAsInt();
            check("the number beside " + s(t, "name"), n == t.get("n").getAsInt(), t + ", really " + n);
        }
        JsonObject w = call("ways", "{'commander':'Meren of Clan Nel Toth'}");
        check("what it is good at", w.has("good") && w.getAsJsonArray("good").size() >= 2 && w.getAsJsonArray("good").size() <= 9 && !w.get("good").toString().contains("blink"), w.get("good"));
        JsonObject own = call("commanders", "{'have':true,'owned':{'Krenko, Mob Boss':1,'Meren of Clan Nel Toth':1,'Sol Ring':3}}");
        check("only commanders I own", own.get("total").getAsInt() == 2 && own.get("mine").getAsInt() == 2, own.get("total"));
    }

    private static void partners() {
        JsonObject o = call("partners", "{'commander':'Tymna the Weaver','size':200}");
        check("Tymna has partners", o.get("total").getAsInt() > 40 && s(o, "kind").equals("partner"), o.get("total"));
        o = call("partners", "{'commander':'Wilson, Refined Grizzly','size':200}");
        check("Wilson takes a Background", o.get("total").getAsInt() > 15 && s(o, "kind").equals("background") && list(o, "partners").stream().allMatch(c -> s(c, "type").contains("Background")), o.get("total"));
        check("Krenko leads alone", call("partners", "{'commander':'Krenko, Mob Boss'}").get("all").getAsInt() == 0, "");
        o = call("partners", "{'commander':'Pir, Imaginative Rascal'}");
        check("Partner with: only that one", o.get("all").getAsInt() == 1 && s(list(o, "partners").get(0), "name").startsWith("Toothy"), o);
        for (String lead : List.of("Tymna the Weaver", "Wilson, Refined Grizzly", "Pir, Imaginative Rascal", "The Tenth Doctor")) {
            JsonObject p = call("partners", "{'commander':'" + lead + "'}");
            for (JsonObject c : list(p, "partners").stream().limit(2).toList()) {
                JsonObject b = q("{}"); JsonArray two = new JsonArray(); two.add(lead); two.add(s(c, "name")); b.add("commanders", two);
                JsonObject d = call("build", b);
                check("a deck with " + two, d.has("total") && d.get("total").getAsInt() == 100 && list(d, "commanders").size() == 2 && s(d, "colours").equals(s(c, "colours")), d.get("error") + " " + s(d, "colours") + " " + s(c, "colours"));
            }
            check("some for " + lead, !list(p, "partners").isEmpty(), p);
        }
    }

    /** Maular lets creatures of 7 mana and more of any colour in: when the player asks for them, by the same check as the Deck Lab. */
    private static void rulebreakers() {
        String maular = "'commander':'Maular, the Next Evolution'", avacyn = "Avacyn, Angel of Hope", serra = "Serra Angel";
        JsonObject o = call("build", "{" + maular + ",'bracket':3,'keep':['" + avacyn + "','" + serra + "']}");
        check("Maular: Avacyn stays in the deck", o.get("total").getAsInt() == 100 && list(o, "cards").stream().anyMatch(c -> s(c, "name").equals(avacyn)), o.get("changed"));
        check("Serra Angel (5 mana) doesn't, and it is said", list(o, "cards").stream().noneMatch(c -> s(c, "name").equals(serra)) && o.get("changed").toString().contains(serra), o.get("changed"));
        check("what the builder picks by itself is green", list(o, "cards").stream().allMatch(c -> s(c, "name").equals(avacyn) || s(c, "ci").replace("G", "").isEmpty()), list(o, "cards").stream().filter(c -> !s(c, "ci").replace("G", "").isEmpty()).map(c -> s(c, "name")).toList());
        JsonObject deck = new JsonObject();
        for (JsonObject c : list(o, "cards")) if (!s(c, "name").equals(avacyn)) deck.addProperty(s(c, "name"), c.get("count").getAsInt());
        check("add it by hand", call("cuts", with(maular, deck, ",'add':'" + avacyn + "'")).has("cuts"), "");
        check("not Serra Angel", call("cuts", with(maular, deck, ",'add':'" + serra + "'")).has("error"), "");
        check("found by name", list(call("cards", "{" + maular + ",'text':'avacyn, ang'}"), "cards").stream().anyMatch(c -> s(c, "name").equals(avacyn)), "");
        JsonObject dear = call("build", "{'commanders':['Akiri, Line-Slinger','Sakashima of a Thousand Faces'],'collection':true,'decks':[],'budget':25,'style':'artifacts','bracket':3}");
        if (dear.has("money") && dear.getAsJsonObject("money").has("cost") && dear.getAsJsonObject("money").get("cost").getAsDouble() > 26) {
            JsonObject more = call("adjust", with("'commanders':['Akiri, Line-Slinger','Sakashima of a Thousand Faces'],'collection':true,'decks':[],'budget':25,'style':'artifacts','bracket':3", deck(dear), ",'slots':{'draw':12}"));
            check("over the budget after a change of numbers: it is said", more.get("changed").toString().contains("more than your budget"), more.get("changed"));
        } else System.out.println("  (no prices here: the sentence about the budget wasn't checked)");
        check("not for Krenko", list(call("cards", "{'commander':'Krenko, Mob Boss','text':'avacyn, ang'}"), "cards").isEmpty(), "");
    }

    /** The page the browser is sent to with a shopping list; and the printing a price belongs to. */
    private static void stores() {
        String tcg = "https://www.tcgplayer.com/massentry?productline=Magic&c=1%20Sol%20Ring%7C%7C1%20Fire%20%2F%2F%20Ice";
        check("TCGplayer's page", String.valueOf(store("tcgplayer", "url", tcg)).contains("productline=Magic&amp;c=1%20Sol%20Ring"), store("tcgplayer", "url", tcg));
        for (String u : new String[] { "https://evil.example/massentry?productline=Magic&c=1", "https://www.tcgplayer.com/massentry?productline=Magic&c=\"><script>", "http://www.tcgplayer.com/massentry?productline=Magic&c=1", "" }) check("refused: " + u, store("tcgplayer", "url", u) == null, u);
        String ck = store("cardkingdom", "c", "1 \"Lifetime\" Pass Holder||1 <b>");
        check("Card Kingdom's form", ck.contains("value=\"1 &quot;Lifetime&quot; Pass Holder||1 &lt;b&gt;\"") && ck.contains("action=\"https://www.cardkingdom.com/builder\""), ck);
        check("no other store", store("other", "c", "1 Sol Ring") == null, "");
        JsonObject c = list(call("cards", "{'commander':'Krenko, Mob Boss','text':'sol ring'}"), "cards").get(0);
        ScryfallBulk.Info i = ScryfallBulk.card("Sol Ring");
        check("the printing the price is for", i == null || i.set() == null ? !c.has("priceSet") : s(c, "priceSet").equals(i.set()) && s(c, "priceNumber").equals(i.number()), c);
    }
    private static String store(String store, String key, String value) { JsonObject q = new JsonObject(); q.addProperty("store", store); q.addProperty(key, value); return TesterServer.storePage(q); }

    public static void main(String[] a) throws Exception {
        LiveGame.initForge();
        LiveTests.bridge = Path.of(a[0]);
        CurveStats.appDir = LiveTests.bridge.resolve("web").resolve("app");
        if (a.length > 1) { OptimizerPrices.setDir(Path.of(a[1])); ScryfallBulk.setDir(Path.of(a[1])); }
        data = OptimizerTests.data();
        BuilderPool.warm();
        adjust(); names(); types(); partners(); rulebreakers(); stores();
        System.out.println(bad == 0 ? "ALL " + ok + " CHECKS OF THE BUILDER PAGE'S CALLS PASSED" : bad + " FAILED, " + ok + " passed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
