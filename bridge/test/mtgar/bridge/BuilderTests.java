// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Deck Builder: wishes that can't work, odd input, the player's own choices, swaps. No game, no network, no price data needed. */
public final class BuilderTests {
    private BuilderTests() {}
    private static int ok, bad;
    private static BracketAnalyzer.Data data;

    private static void check(String what, boolean yes, Object got) { if (yes) ok++; else { bad++; System.out.println("FAIL " + what + ": " + got); } }
    private static JsonObject call(String route, String json) { return BuilderApi.call(route, JsonParser.parseString(json.replace('\'', '"').replace('`', '\'')).getAsJsonObject(), data); }
    private static void cant(String what, String json, String word) {
        JsonObject o = call("build", json);
        boolean yes = !o.get("ok").getAsBoolean() && o.has("cant") && o.get("error").getAsString().toLowerCase().contains(word.toLowerCase());
        check(what, yes, o.has("error") ? o.get("error") : "a deck");
        if (yes) System.out.println("  " + what + " -> " + o.get("error").getAsString());
    }
    /** A deck all the same, and one sentence that says what is different. */
    private static JsonObject changed(String what, String json, String word) {
        JsonObject o = call("build", json);
        String said = o.has("changed") ? o.get("changed").toString() : "" + o.get("error");
        check(what, total(o) == 100 && said.toLowerCase().contains(word.toLowerCase()), total(o) + " cards: " + said);
        System.out.println("  " + what + " -> " + said);
        return o;
    }
    // ------------------------------------------------------------------ what a commander does, in one sentence

    private static void says(String name, String word, String never) {
        BuilderPool.Card c = BuilderPool.find(name);
        String s = c == null ? "no such card" : CommanderPick.sentence(c);
        check(name + " says \"" + word + "\"", s.contains(word) && (never.isEmpty() || !s.contains(never)), s);
    }

    private static void tribe(String name, String type, boolean yes) {
        java.util.Set<String> t = BuilderPool.wants(List.of(BuilderPool.find(name).rules)).tribes;
        check(name + (yes ? " wants " : " doesn't want ") + type, t.contains(type) == yes, t);
    }

    private static void sentences() {
        says("Krenko, Mob Boss", "Helps Goblins and makes more of them", "tapped");
        says("Avacyn, Angel of Hope", "Makes your team impossible to destroy", "fighter");
        says("Nikya of the Old Ways", "Makes extra mana", "instants");
        says("Michiko Konda, Truth Seeker", "Makes opponents sacrifice", "your own");
        says("Vito, Thorn of the Dusk Rose", "gaining life and makes opponents lose life", "");
        says("Sram, Senior Edificer", "Likes Auras, Equipment and Vehicles", "");
        says("Muldrotha, the Gravetide", "Plays cards from your graveyard", "");
        says("Talrand, Sky Summoner", "makes Drake tokens", "");
        says("Isamaru, Hound of Konda", "A 2/2 fighter", "");
        tribe("Mikaeus, the Unhallowed", "Human", false);     // "whenever a Human deals damage to you, destroy it"
        tribe("Jirina, Dauntless General", "Human", true);    // the plural of Human is not Humen
        tribe("Amy Pond", "Doctor", false);                   // "Doctor's companion"
        tribe("Krenko, Mob Boss", "Goblin", true);
        tribe("Sarkhan, Dragon Ascendant", "Dragon", true);   // no Dragon himself, and Dragons are the whole point
        tribe("Captain Jonathan Archer", "Archer", false);    // his name
        int n = 0, plain = 0;
        for (BuilderPool.Card c : BuilderPool.cards()) if (!c.land() && forge.deck.DeckFormat.Commander.isLegalCommander(c.rules)) {
            String s = CommanderPick.sentence(c);
            n++;
            if (s.contains(" fighter")) plain++;
            if (s.length() > 130 || s.contains("$") || s.contains("null") || !s.endsWith(".") || !Character.isUpperCase(s.charAt(0))) check("sentence of " + c.name, false, s);
        }
        check("nearly every commander has something to say", n > 3000 && plain < n / 25, plain + " of " + n);
    }

    // ------------------------------------------------------------------ My Collection

    private static CollectionState.Card paper(String name, String set) { return new CollectionState.Card(name, set, "1", "", "", "", "", true, ""); }

    /** Free cards, a binder, a locked deck and an open one. Every card must say where it is, and no copy may be used twice. */
    private static void owned() throws Exception {
        CollectionState s = new CollectionState();
        CollectionState.Deck locked = s.newDeck("Safe deck", List.of()), open = s.newDeck("Old Goblins", List.of());
        open.locked = false;
        s.add(new CollectionState.Pile(paper("Krenko, Mob Boss", "M13"), "", 0, 0), 1);
        s.add(new CollectionState.Pile(paper("Goblin Chieftain", "M10"), "Trades", 0, 0), 2);
        s.add(new CollectionState.Pile(paper("Goblin Warchief", "SCG"), "", open.id, 0), 1);
        s.add(new CollectionState.Pile(paper("Skirk Prospector", "ONS"), "", open.id, 0), 1);
        s.add(new CollectionState.Pile(paper("Goblin Matron", "USG"), "", locked.id, 0), 1);
        s.add(new CollectionState.Pile(paper("Sol Ring", "CMR"), "", locked.id, 0), 1);
        s.add(new CollectionState.Pile(paper("Mountain", "LEA"), "", 0, 0), 7);
        s.add(new CollectionState.Pile(paper("Mountain", "LEB"), "", locked.id, 0), 20);
        String before = s.json().toString();
        JsonObject o = mine("{'commander':'Krenko, Mob Boss','budget':0,'collection':true,'decks':[" + open.id + "," + locked.id + ",99],'keep':['Goblin Chieftain','Goblin Warchief','Skirk Prospector','Goblin Matron','Sol Ring']}", s);
        java.util.Map<String, JsonObject> c = new java.util.HashMap<>();
        for (JsonElement e : o.getAsJsonArray("cards")) c.put(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject());
        check("deck from the collection", total(o) == 100, o.get("error"));
        check("bulk", o.getAsJsonArray("commanders").get(0).getAsJsonObject().get("where").getAsString().equals("In your bulk."), o.get("commanders"));
        check("binder", c.get("Goblin Chieftain").get("where").getAsString().equals("In your binder \"Trades\"."), c.get("Goblin Chieftain"));
        check("open deck", c.get("Goblin Warchief").get("where").getAsString().equals("In your deck \"Old Goblins\"."), c.get("Goblin Warchief"));
        check("a locked deck's cards count as cards to get", c.get("Goblin Matron").get("where").getAsString().startsWith("To get") && !c.get("Sol Ring").get("owned").getAsBoolean(), c.get("Goblin Matron"));
        check("... and it says which deck keeps the player's own", c.get("Goblin Matron").getAsJsonArray("elsewhere").toString().equals("[\"Safe deck\"]") && c.get("Sol Ring").has("elsewhere")
                && !c.get("Goblin Warchief").has("elsewhere") && !c.get("Goblin Chieftain").has("elsewhere") && !c.get("Mountain").has("elsewhere"), c.get("Sol Ring"));
        check("own basics first, never those of a deck", c.get("Mountain").getAsJsonArray("from").get(0).getAsJsonObject().get("count").getAsInt() == 7 && c.get("Mountain").get("where").getAsString().contains("more: any you have"), c.get("Mountain"));
        check("what it takes out of a deck", o.getAsJsonArray("takes").size() == 1 && o.getAsJsonArray("takes").get(0).getAsJsonObject().get("count").getAsInt() == 2 && o.getAsJsonArray("takes").get(0).getAsJsonObject().get("left").getAsInt() == 0, o.get("takes"));
        check("a locked deck that was ticked is said, a gone one too", o.get("changed").toString().contains("is locked") && o.get("changed").toString().contains("any more"), o.get("changed"));
        check("the shopping list has what is missing, and only that", o.getAsJsonObject("money").get("list").getAsString().split("\n").length == o.getAsJsonObject("money").get("missing").getAsInt() && !o.getAsJsonObject("money").get("list").getAsString().contains("Chieftain"), o.get("money"));
        check("building changes nothing in the collection", before.equals(s.json().toString()), "");
        o = mine("{'commander':'Krenko, Mob Boss','collection':true}", s);
        check("no deck ticked: only free cards", o.getAsJsonArray("takes").isEmpty() && !used(o).contains("Old Goblins"), o.get("takes"));
        o = mine("{'commander':'Krenko, Mob Boss','collection':true,'decks':'open'}", s);
        check("every open deck", o.getAsJsonArray("takes").size() == 1 && !used(o).contains("Safe deck"), o.get("takes"));
        System.out.println("  " + o.getAsJsonArray("takes").get(0).getAsJsonObject().get("text").getAsString());
    }
    /** The answer without the decks it only names because they stay whole. */
    private static String used(JsonObject o) { JsonObject c = o.deepCopy(); for (String l : List.of("cards", "commanders")) for (JsonElement e : c.getAsJsonArray(l)) e.getAsJsonObject().remove("elsewhere"); return c.toString(); }
    private static JsonObject mine(String json, CollectionState s) { return BuilderApi.call("build", JsonParser.parseString(json.replace('\'', '"')).getAsJsonObject(), data, () -> s); }

    private static List<String> names(JsonObject o) { List<String> l = new ArrayList<>(); for (JsonElement e : o.getAsJsonArray("cards")) l.add(e.getAsJsonObject().get("name").getAsString()); return l; }
    private static int total(JsonObject o) { return o.has("total") ? o.get("total").getAsInt() : -1; }

    public static void main(String[] a) throws Exception {
        LiveGame.initForge();
        LiveTests.bridge = Path.of(a[0]);
        CurveStats.appDir = LiveTests.bridge.resolve("web").resolve("app");
        data = OptimizerTests.data();
        BuilderPool.warm();
        sentences();
        // plain refusals
        cant("no commander", "{}", "commander");
        cant("unknown commander", "{'commander':'Krenkoo Mob Bosss'}", "Krenkoo");
        cant("not a commander", "{'commander':'Llanowar Elves'}", "Llanowar Elves");
        cant("two that can't lead together", "{'commanders':['Krenko, Mob Boss','Talrand, Sky Summoner']}", "together");
        changed("banned card kept", "{'commander':'Krenko, Mob Boss','keep':['Black Lotus']}", "Black Lotus");
        changed("kept card in another colour", "{'commander':'Krenko, Mob Boss','keep':['Counterspell']}", "Counterspell");
        changed("too many slots", "{'commander':'Krenko, Mob Boss','slots':{'lands':40,'ramp':30,'draw':30,'removal':30}}", "lowered");
        changed("only my cards, none there", "{'commander':'Krenko, Mob Boss','budget':0,'owned':{}}", "still empty");
        changed("only my cards, a few there", "{'commander':'Krenko, Mob Boss','budget':0,'owned':{'Krenko, Mob Boss':1,'Sol Ring':1,'Shock':1,'Goblin King':1}}", "ones to get");
        cant("bracket 9", "{'commander':'Krenko, Mob Boss','bracket':9}", "bracket");
        cant("words for a number", "{'commander':'Krenko, Mob Boss','slots':{'ramp':'many'}}", "ramp");
        cant("unknown slot", "{'commander':'Krenko, Mob Boss','slots':{'tutors':4}}", "tutors");
        cant("unknown type", "{'commander':'Krenko, Mob Boss','style':'tribal','tribe':'Blorbs'}", "Blorb");
        JsonObject ring = changed("game changers over the bracket", "{'commander':'Krenko, Mob Boss','bracket':2,'keep':['The One Ring']}", "The One Ring");
        check("the card that breaks the bracket stays out", !names(ring).contains("The One Ring"), "");
        JsonObject ga = changed("the commander is a Game Changer", "{'commander':'Grand Arbiter Augustin IV','bracket':2}", "Bracket 3 deck, not 2");
        check("its bracket", ga.getAsJsonObject("bracket").get("bracket").getAsInt() == 3 && ga.getAsJsonObject("bracket").get("asked").getAsInt() == 2, ga.get("bracket"));
        ga = call("build", "{'commander':'Grand Arbiter Augustin IV','bracket':3}");
        check("and a Bracket 3 deck needs no excuse", total(ga) == 100 && ga.getAsJsonArray("changed").isEmpty() && ga.getAsJsonObject("bracket").get("bracket").getAsInt() == 3, ga.get("changed"));
        // High power keeps its word: fast mana is in it, and lands leave only for fast mana
        for (String c : new String[] { "Krenko, Mob Boss", "Lathril, Blade of the Elves", "Edgar Markov", "Meren of Clan Nel Toth", "Talrand, Sky Summoner" }) {
            JsonObject hi = call("build", "{'commander':'" + c + "','bracket':4}");
            List<String> l = names(hi);
            int lands = 0, fast = 0;
            for (JsonElement e : hi.getAsJsonArray("cards")) if (e.getAsJsonObject().get("pile").getAsString().equals("lands")) lands += e.getAsJsonObject().get("count").getAsInt();
            for (String f : List.of("Mana Vault", "Grim Monolith", "Ancient Tomb")) if (l.contains(f)) fast++;
            check("High power " + c + " is Bracket 4 and has fast mana", total(hi) == 100 && l.contains("Mana Vault") && hi.getAsJsonObject("bracket").get("bracket").getAsInt() == 4, hi.get("bracket"));
            check("High power " + c + " has the lands it needs", lands + fast >= 36, lands + " lands, " + fast + " fast mana");
            check("no fast mana below High power: " + c, !names(call("build", "{'commander':'" + c + "','bracket':3}")).contains("Mana Vault"), "");
        }
        changed("more wipes than removal", "{'commander':'Krenko, Mob Boss','slots':{'removal':2,'wipes':5}}", "wipes");
        changed("four lands", "{'commander':'Krenko, Mob Boss','slots':{'lands':4}}", "20 lands");
        changed("a type nobody supports", "{'commander':'Teferi, Temporal Archmage','style':'tribal'}", "Tribal");
        changed("more ramp than exists among own cards", "{'commander':'Krenko, Mob Boss','budget':0,'slots':{'ramp':9},'owned':{'Sol Ring':1}}", "");
        // the player's own choices
        JsonObject o = call("build", "{'commander':'krenko, mob boss','keep':['Shivan Dragon','Lava Spike'],'never':['Sol Ring','Goblin King'],'slots':{'lands':34,'ramp':8}}");
        check("kept cards are in, refused ones aren't", total(o) == 100 && names(o).contains("Shivan Dragon") && names(o).contains("Lava Spike") && !names(o).contains("Sol Ring") && !names(o).contains("Goblin King"), o.has("error") ? o : names(o));
        JsonObject again = call("build", "{'commander':'krenko, mob boss','keep':['Shivan Dragon','Lava Spike'],'never':['Sol Ring','Goblin King'],'slots':{'lands':34,'ramp':8}}");
        check("the same wishes give the same deck", o.get("text").equals(again.get("text")), "");
        JsonObject v1 = call("build", "{'commander':'Krenko, Mob Boss'}"), v2 = call("build", "{'commander':'Krenko, Mob Boss','version':1}");
        List<String> both = names(v1); both.retainAll(names(v2));
        check("another version is another deck", total(v2) == 100 && both.size() < names(v1).size() - 5, both.size() + " of " + names(v1).size() + " the same");
        System.out.println("  version 2 keeps " + both.size() + " of " + names(v1).size() + " names");
        // special commanders
        for (String c : new String[] { "'commanders':['Thrasios, Triton Hero','Tymna the Weaver']", "'commander':'Kozilek, the Great Distortion'", "'commander':'Jasmine Boreal'", "'commander':'Esika, God of the Tree'", "'commander':'Grist, the Hunger Tide'" }) {
            JsonObject p = call("build", "{" + c + "}");
            check("a deck for " + c, total(p) == 100, p.get("error"));
        }
        // replacements
        boolean three = true, fresh = true;
        for (JsonElement e : v1.getAsJsonArray("cards")) { if (e.getAsJsonObject().getAsJsonArray("instead").size() < 3) System.out.println("  fewer than three: " + e.getAsJsonObject().get("name")); three &= e.getAsJsonObject().getAsJsonArray("instead").size() == 3 || e.getAsJsonObject().get("name").getAsString().equals("Mountain"); for (JsonElement i : e.getAsJsonObject().getAsJsonArray("instead")) fresh &= !names(v1).contains(i.getAsJsonObject().get("name").getAsString()); }
        check("three replacements for every card", three, "fewer somewhere");
        check("replacements aren't in the deck yet", fresh, "");
        JsonObject q = new JsonObject(), deck = new JsonObject();
        for (JsonElement e : v1.getAsJsonArray("cards")) deck.add(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject().get("count"));
        q.addProperty("commander", "Krenko, Mob Boss"); q.add("deck", deck); q.addProperty("out", "Sol Ring");
        JsonObject s = BuilderApi.call("swap", q, data);
        check("swap", s.has("instead") && s.getAsJsonArray("instead").size() == 3, s);
        System.out.println("  instead of Sol Ring: " + s.get("instead"));
        check("unknown call", BuilderApi.call("nothing", q, data) == null, "");
        // suggestions
        for (String c : new String[] { "{}", "{'colours':'W','style':'lifegain'}", "{'tribe':'elves'}", "{'colours':'C'}", "{'colours':'WUBRG','style':'voltron','bracket':3}", "{'beginner':true}" }) {
            JsonObject p = call("suggest", c);
            check("suggest " + c, p.has("commanders") && p.getAsJsonArray("commanders").size() == 5, p);
            StringBuilder b = new StringBuilder("  suggest " + c + ":");
            if (p.has("commanders")) for (JsonElement e : p.getAsJsonArray("commanders")) b.append("\n     ").append(e.getAsJsonObject().get("name").getAsString()).append(" - ").append(e.getAsJsonObject().get("why").getAsString());
            System.out.println(b);
        }
        JsonObject none = call("suggest", "{'budget':0,'owned':{'Shock':4}}");
        check("no legend of one's own: commanders to get", none.has("commanders") && none.get("changed").toString().contains("to get"), none);
        owned();
        System.out.println(bad == 0 ? "ALL " + ok + " DECK BUILDER CHECKS PASSED" : bad + " FAILED, " + ok + " passed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
