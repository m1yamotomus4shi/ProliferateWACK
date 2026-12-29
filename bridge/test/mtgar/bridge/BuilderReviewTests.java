// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Deck Builder after the review of Dec 25, 2026: how easy a commander is, creature types in groups, numbers that keep their word, cards Scryfall calls by another name. Argument: the bridge folder. */
public final class BuilderReviewTests {
    private static int ok, bad;
    private static BracketAnalyzer.Data data;
    private static CollectionState cards = new CollectionState();
    private static void check(String what, boolean yes, Object got) { if (yes) ok++; else { bad++; System.out.println("FAIL " + what + ": " + got); } }
    private static JsonObject q(String json) { return JsonParser.parseString(json.replace('\'', '"')).getAsJsonObject(); }
    private static JsonObject call(String route, JsonObject q) { return BuilderApi.call(route, q, data, () -> cards); }
    private static int n(JsonObject o, String k) { return o.get(k).getAsInt(); }

    /** The level somebody who knows these commanders wrote down before the score existed; the weights were set with them. */
    private static final String KNOWN = """
            Krenko, Mob Boss|1; Ghalta, Primal Hunger|1; Isamaru, Hound of Konda|1; Goreclaw, Terror of Qal Sisma|1; Gishath, Sun's Avatar|1; Giada, Font of Hope|1; Adeline, Resplendent Cathar|1;
            Xenagos, God of Revels|1; Zetalpa, Primal Dawn|1; Radha, Heart of Keld|2; Lathril, Blade of the Elves|2; Kaalia of the Vast|2; Talrand, Sky Summoner|2; Elenda, the Dusk Rose|2;
            Heliod, Sun-Crowned|2; Arahbo, Roar of the World|2; Trostani, Selesnya's Voice|2; Rhys the Redeemed|2; Edgar Markov|2; The Ur-Dragon|2; Miirym, Sentinel Wyrm|2; Wilhelt, the Rotcleaver|2;
            Sram, Senior Edificer|2; Omnath, Locus of Rage|2; Ezuri, Renegade Leader|1; Rafiq of the Many|1; Etali, Primal Storm|1; Purphoros, God of the Forge|2; Isshin, Two Heavens as One|2;
            Pantlaza, Sun-Favored|2; Vito, Thorn of the Dusk Rose|2; Wyleth, Soul of Steel|2; Oloro, Ageless Ascetic|2; Syr Konrad, the Grim|2; Syr Gwyn, Hero of Ashvale|2; Sheoldred, the Apocalypse|1;
            Aesi, Tyrant of Gyre Strait|2; Tatyova, Benthic Druid|2; Varina, Lich Queen|3; Nekusar, the Mindrazer|3; Meren of Clan Nel Toth|3; Atraxa, Praetors' Voice|3; Prosper, Tome-Bound|3;
            Korvold, Fae-Cursed King|3; Teysa Karlov|3; Chulane, Teller of Tales|3; Yuriko, the Tiger's Shadow|3; Sythis, Harvest's Hand|3; Kykar, Wind's Fury|3; Alela, Artful Provocateur|3;
            Lord Windgrace|3; Animar, Soul of Elements|4; Niv-Mizzet, Parun|3; Rashmi, Eternities Crafter|3; Vivi Ornitier|3; Tergrid, God of Fright|3; Yarok, the Desecrated|3; Queen Marchesa|3;
            Winota, Joiner of Forces|3; Chatterfang, Squirrel General|3; Light-Paws, Emperor's Voice|3; Toxrill, the Corrosive|2; Muldrotha, the Gravetide|4; Brago, King Eternal|4;
            Feather, the Redeemed|4; Kess, Dissident Mage|4; Zedruu the Greathearted|4; Grand Arbiter Augustin IV|4; Derevi, Empyrial Tactician|4; Breya, Etherium Shaper|4; Zur the Enchanter|4;
            Kinnan, Bonder Prodigy|4; Najeela, the Blade-Blossom|3; Thrasios, Triton Hero|4; Sakashima of a Thousand Faces|4; Karador, Ghost Chieftain|4; Riku of Two Reflections|4;
            Shorikai, Genesis Engine|4; Selvala, Heart of the Wilds|4; Jhoira, Weatherlight Captain|4; Magda, Brazen Outlaw|4; Memnarch|4; Azami, Lady of Scrolls|4; Kenrith, the Returned King|4;
            Sen Triplets|4; Slimefoot and Squee|4; Zada, Hedron Grinder|4; Baral, Chief of Compliance|4; Hinata, Dawn-Crowned|4; Veyran, Voice of Duality|4; Anje Falkenrath|4; Kalamax, the Stormsire|5;
            Obeka, Brute Chronologist|5; Urza, Lord High Artificer|5; The Gitrog Monster|5; Emry, Lurker of the Loch|5; Krark, the Thumbless|5; Teferi, Temporal Archmage|5; Ghave, Guru of Spores|5;
            Mairsil, the Pretender|5; Marchesa, the Black Rose|5; Sisay, Weatherlight Captain|5; K'rrik, Son of Yawgmoth|5; Stella Lee, Wild Card|5; Arcum Dagsson|5; Muxus, Goblin Grandee|1;
            Marwyn, the Nurturer|2; Kalemne, Disciple of Iroas|1; Gisela, Blade of Goldnight|1; Aurelia, the Warleader|1; Atarka, World Render|1; Sigarda, Host of Herons|1; Karlach, Fury of Avernus|2;
            Jodah, the Unifier|2; Kodama of the West Tree|2; Ayara, First of Locthwain|2; Yahenni, Undying Partisan|2; Zurgo Helmsmasher|1; Mayael the Anima|2; Shalai, Voice of Plenty|1;
            Liesa, Shroud of Dusk|2; Hakbal of the Surging Soul|2; Dragonlord Ojutai|2; Maelstrom Wanderer|2; Roon of the Hidden Realm|4; Aminatou, the Fateshifter|4; Daretti, Scrap Savant|4;
            Gonti, Lord of Luxury|2; Elsha of the Infinite|5; The Locust God|3; The Scarab God|3; Osgir, the Reconstructor|4; Tasigur, the Golden Fang|4; Varolz, the Scar-Striped|3;
            Gluntch, the Bestower|3; Lonis, Cryptozoologist|3; Tivit, Seller of Secrets|3; Raffine, Scheming Seer|3; Godo, Bandit Warlord|3; Inalla, Archmage Ritualist|5; Yidris, Maelstrom Wielder|4;
            Rionya, Fire Dancer|4; Codie, Vociferous Codex|5; Rielle, the Everwise|3; Zaxara, the Exemplary|3; Zacama, Primal Calamity|3; Nethroi, Apex of Death|4; Tymna the Weaver|3;
            Ezuri, Claw of Progress|3; Gaddock Teeg|4; Tayam, Luminous Enigma|5; Sidisi, Undead Vizier|4; Norin the Wary|4; Selvala, Explorer Returned|4; Jhoira of the Ghitu|4; Gargos, Vicious Watcher|1;
            Ghired, Conclave Exile|2; Tuvasa the Sunlit|2; Estrid, the Masked|4; Yarus, Roar of the Old Gods|3; Sliver Overlord|3; The First Sliver|3; Sliver Hivelord|1; Mikaeus, the Unhallowed|3;
            Lynde, Cheerful Tormentor|4;
            """;
    /** Written down as well, but looked at only once, after the weights were final. */
    private static final String BLIND = """
            Zurzoth, Chaos Rider|2; Ruric Thar, the Unbowed|2; Kresh the Bloodbraided|2; Thalisse, Reverent Medium|2; Trynn, Champion of Freedom|1; Tajic, Legion's Edge|1; Bruse Tarl, Boorish Herder|1;
            Yargle, Glutton of Urborg|1; Baird, Steward of Argive|2; Ishkanah, Grafwidow|2; Nikya of the Old Ways|2; Neheb, the Eternal|2; Lyra Dawnbringer|1; Dina, Soul Steeper|2;
            Karametra, God of Harvests|2; Hanna, Ship's Navigator|3; Daxos of Meletis|2; Nine-Fingers Keene|2; Roxanne, Starfall Savant|3; Sidar Kondo of Jamuraa|2; Ob Nixilis, Captive Kingpin|3;
            Braids, Arisen Nightmare|3; Phenax, God of Deception|3; Kambal, Consul of Allocation|2; Wort, the Raidmother|4; Mizzix of the Izmagnus|4; Melek, Izzet Paragon|4; Naru Meha, Master Wizard|4;
            Rubinia Soulsinger|3; Kethis, the Hidden Hand|4; Tatsunari, Toad Rider|3; Hidetsugu and Kairi|3; Alesha, Who Smiles at Death|3; Saskia the Unyielding|2; Atla Palani, Nest Tender|2;
            Kaervek the Merciless|2; Momir Vig, Simic Visionary|4; Vannifar, Evolved Enigma|3; Prime Speaker Vannifar|5; Yisan, the Wanderer Bard|4; Captain Sisay|3; Zhulodok, Void Gorger|2;
            Traxos, Scourge of Kroog|2; Karn, Silver Golem|4; Hope of Ghirapur|4; Brudiclad, Telchor Engineer|3; Satya, Aetherflux Genius|3; Lavinia, Azorius Renegade|4;
            """;

    private static int[] hits(String list) {
        int exact = 0, near = 0, n = 0;
        for (String x : list.split(";")) {
            if (x.isBlank()) continue;
            String[] p = x.trim().split("\\|");
            BuilderPool.Card c = BuilderPool.find(p[0]);
            check("known: " + p[0], c != null && CommanderList.lead(c) != null, null);
            if (c == null) continue;
            int d = Math.abs(CommanderList.lead(c).level.level() - Integer.parseInt(p[1]));
            n++; if (d == 0) exact++; if (d <= 1) near++;
        }
        return new int[] { exact, near, n };
    }

    private static void levels() {
        int[] a = hits(KNOWN), b = hits(BLIND);
        System.out.println("  level as expected: " + a[0] + " of " + a[2] + ", at most one step off " + a[1] + "; the blind list " + b[0] + " of " + b[2] + " and " + b[1]);
        check("the known commanders are at most one step off, nine of ten", a[1] * 10 >= a[2] * 9, a[1] + " of " + a[2]);
        check("and those never used for the weights, five of six", b[1] * 6 >= b[2] * 5, b[1] + " of " + b[2]);
        JsonObject o = call("commanders", q("{}"));
        int all = n(o, "total"), sum = 0;
        for (JsonElement e : o.getAsJsonArray("levels")) { sum += e.getAsInt(); check("every level has plenty", e.getAsInt() > all / 16, o.get("levels")); }
        check("everybody has one level", sum == all, sum + " of " + all);
        for (int l = 1; l <= 5; l++) {
            JsonObject r = call("commanders", q("{'level':" + l + ",'size':100}"));
            final int want = l;
            check("level " + l + " lists only that level", n(r, "total") == o.getAsJsonArray("levels").get(l - 1).getAsInt() && r.getAsJsonArray("commanders").asList().stream().allMatch(e -> n(e.getAsJsonObject(), "level") == want), r.get("total"));
        }
        for (String c : List.of("W", "U", "B", "R", "G", "WU", "UB", "BR", "RG", "WG", "WB", "UR", "BG", "WR", "UG")) for (JsonElement e : call("commanders", q("{'colours':'" + c + "'}")).getAsJsonArray("levels"))
            check("every level has somebody in " + c, e.getAsInt() > 0, call("commanders", q("{'colours':'" + c + "'}")).get("levels"));
        JsonObject few = call("commanders", q("{'level':1,'colours':'WUB','size':100}"));   // hardly anybody: the neighbours come after, never an empty page
        int at = n(few, "atLevel");
        check("too few: neighbours after them", n(few, "total") > at && at < CommanderList.FEW, few.get("total"));
        List<Integer> l = few.getAsJsonArray("commanders").asList().stream().map(e -> n(e.getAsJsonObject(), "level")).toList();
        check("exactly this level first, then one step", l.stream().allMatch(x -> x <= 2) && l.subList(0, at).stream().allMatch(x -> x == 1), l);
        check("pages before 0.3.6 still ask for easy", n(call("commanders", q("{'easy':true}")), "total") == o.getAsJsonArray("levels").get(0).getAsInt() + o.getAsJsonArray("levels").get(1).getAsInt(), "");
        check("level 9 is refused", call("commanders", q("{'level':9}")).has("cant"), "");
        for (JsonElement e : call("commanders", q("{'level':5,'size':100}")).getAsJsonArray("commanders")) check("a hard one says why: " + e.getAsJsonObject().get("name"), e.getAsJsonObject().has("levelWhy"), e);
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) call("commanders", q("{'level':3,'page':" + i + "}"));
        long ms = (System.nanoTime() - t0) / 20_000_000;
        check("the list stays quick", ms < 60, ms + " ms");
    }

    private static void types() {
        JsonObject o = BuilderApi.call("options", new JsonObject(), data);
        for (int i = 0; i < 100 && !o.has("typeGroups"); i++) { try { Thread.sleep(200); } catch (InterruptedException e) { break; } o = BuilderApi.call("options", new JsonObject(), data); }   // the first call only starts the reading
        Set<String> groups = new HashSet<>(), faces = new HashSet<>();
        for (JsonElement e : o.getAsJsonArray("typeGroups")) { JsonObject g = e.getAsJsonObject(); groups.add(g.get("id").getAsString()); check("a picture for " + g.get("name"), BuilderPool.find(g.get("face").getAsString()) != null && ScryfallBulk.card(g.get("face").getAsString()) != null, g.get("face")); }
        JsonArray types = o.getAsJsonArray("types");
        Map<String, Integer> size = new HashMap<>();
        for (JsonElement e : types) {
            JsonObject t = e.getAsJsonObject();
            List<String> in = t.getAsJsonArray("in").asList().stream().map(JsonElement::getAsString).toList();
            check("in a group that exists, in none twice: " + t.get("id"), !in.isEmpty() && groups.containsAll(in) && new HashSet<>(in).size() == in.size(), in);
            size.merge(in.get(0), 1, Integer::sum);
            if (t.has("face")) check("nobody stands for two types: " + t.get("face"), faces.add(t.get("face").getAsString()), t.get("id"));
        }
        check("no type is lost", size.values().stream().mapToInt(x -> x).sum() == types.size() && types.size() > 200, size);
        check("no group is empty and none is a wall", size.size() == groups.size() && size.values().stream().allMatch(x -> x >= 3 && x <= 45), size);
        for (String[] w : new String[][] { { "Dragon", "dragons" }, { "Cat", "animals" }, { "Knight", "fighters" }, { "Wizard", "wise" }, { "Elf", "folk" }, { "Zombie", "undead" }, { "Angel", "holy" }, { "Treefolk", "nature" }, { "Myr", "machines" }, { "Vulcan", "trek" }, { "Time Lord", "worlds" } })
            check(w[0] + " is where one looks", BuilderTypes.home(w[0], Map.of()).id().equals(w[1]), BuilderTypes.home(w[0], Map.of()).id());
        // a type of a set to come
        check("a new people with jobs", BuilderTypes.home("Blorb", Map.of("Warrior", 5, "Wizard", 4, "Beast", 1)).id().equals("folk"), "");
        check("a new people of heroes", BuilderTypes.home("Blorb", Map.of("Hero", 5, "Scientist", 4)).id().equals("worlds"), "");
        check("a new monster", BuilderTypes.home("Blorb", Map.of("Dragon", 5, "Human", 7)).id().equals("dragons"), "");
        check("nothing known about it", BuilderTypes.home("Blorb", Map.of()).id().equals("odd"), "");
        // the number beside a type is what a click on it gives
        for (String wish : List.of("{}", "{'colours':'BR','level':3}", "{'style':'lifegain'}")) {
            long t0 = System.nanoTime();
            JsonObject c = call("types", q(wish)).getAsJsonObject("counts");
            long ms = (System.nanoTime() - t0) / 1_000_000;
            check("the numbers come at once", ms < 400, ms + " ms");
            for (int i = 0; i < types.size(); i += wish.equals("{}") ? 7 : 11) {
                String t = types.get(i).getAsJsonObject().get("id").getAsString();
                JsonObject w = q(wish); w.addProperty("tribe", t);
                int is = n(call("commanders", w), "total");
                check("the number beside " + t + " with " + wish, n(c, t) == is, n(c, t) + ", really " + is);
            }
        }
    }

    private static CollectionState some(int n, long seed) {
        List<BuilderPool.Card> l = new ArrayList<>(BuilderPool.cards());
        Random r = new Random(seed);
        Map<BuilderPool.Card, Double> k = new HashMap<>();
        for (BuilderPool.Card c : l) k.put(c, -Math.log(r.nextDouble()) / Math.pow(0.02 + Math.max(0, c.pop), 2.5));
        l.sort(Comparator.comparingDouble(k::get));
        CollectionState s = new CollectionState();
        for (BuilderPool.Card c : l.subList(0, n)) if (!c.basic) s.add(new CollectionState.Pile(new CollectionState.Card(c.name, c.paper.getEdition(), c.paper.getCollectorNumber(), "", "", "", "", true, ""), "", 0, 0), 1);
        s.add(new CollectionState.Pile(new CollectionState.Card("Swamp", "FDN", "1", "", "", "", "", true, ""), "", 0, 0), 6);
        return s;
    }

    /** What a deck is made of, counted from the finished deck as the page counts it. */
    private static String made(JsonObject deck) {
        int yours = 0, buy = 0, basics = 0;
        double cost = 0;
        List<JsonElement> l = new ArrayList<>(deck.getAsJsonArray("cards").asList());
        l.addAll(deck.getAsJsonArray("commanders").asList());
        for (JsonElement e : l) {
            JsonObject c = e.getAsJsonObject();
            int all = c.has("count") ? n(c, "count") : 1, have = 0;
            if (c.has("from")) for (JsonElement f : c.getAsJsonArray("from")) if (!Set.of("buy", "any").contains(f.getAsJsonObject().get("place").getAsString())) have += n(f.getAsJsonObject(), "count");
            yours += have;
            if (c.get("type").getAsString().startsWith("Basic")) basics += all - have;
            else if (have < all) { buy += all - have; if (c.has("price") && !c.get("price").isJsonNull()) cost += c.get("price").getAsDouble(); }
        }
        return yours + " yours, " + buy + " to buy for " + Math.round(cost) + ", " + basics + " basic lands";
    }
    private static String promised(JsonObject c) { return n(c, "yours") + n(c, "ticked") + " yours, " + n(c, "buy") + " to buy for " + Math.round(c.get("cost").getAsDouble()) + ", " + n(c, "basics") + " basic lands"; }

    /** 20 commanders, three strengths, the best way to play: the number on the tile is that of the deck. Now and then with a budget or other wishes. */
    private static void promises() {
        cards = some(3000, 5);
        int n = 0, off = 0, moved = 0;
        for (String name : List.of("Vivi Ornitier", "Krenko, Mob Boss", "Atraxa, Praetors' Voice", "Edgar Markov", "The Ur-Dragon", "Meren of Clan Nel Toth", "Talrand, Sky Summoner", "Lathril, Blade of the Elves", "Kaalia of the Vast", "Heliod, Sun-Crowned",
                "Kozilek, the Great Distortion", "Muldrotha, the Gravetide", "Yuriko, the Tiger's Shadow", "Prosper, Tome-Bound", "Aesi, Tyrant of Gyre Strait", "Isshin, Two Heavens as One", "Ghalta, Primal Hunger", "Brago, King Eternal", "Syr Gwyn, Hero of Ashvale", "Eleven, the Mage")) {
            Set<String> three = new TreeSet<>();
            JsonObject first = new JsonObject();
            first.addProperty("commander", name);
            JsonObject st = call("build", first).getAsJsonObject("style");
            String way = st.get("id").getAsString() + "|" + (st.has("tribe") && !st.get("tribe").isJsonNull() ? st.get("tribe").getAsString() : "") + "|" + (st.has("also") && !st.get("also").isJsonNull() ? st.get("also").getAsString() : "");
            for (int b = 2; b <= 4; b++) {
                JsonObject w = new JsonObject();
                w.addProperty("commander", name); w.addProperty("collection", true); w.addProperty("bracket", b);
                if (n % 5 == 1) w.addProperty("budget", 40);
                if (n % 5 == 3) { w.addProperty("budget", 0); w.add("never", JsonParser.parseString("[\"Sol Ring\"]")); }
                if (n % 7 == 2) { w.addProperty("cap", 5); w.add("slots", JsonParser.parseString("{\"lands\":34}")); }
                JsonObject c = w.deepCopy();
                JsonArray l = new JsonArray(); l.add(way);
                c.add("ways", l);
                String[] p = (way + "||").split("\\|", -1);
                w.addProperty("style", p[0]); if (!p[1].isEmpty()) w.addProperty("tribe", p[1]); if (!p[2].isEmpty()) w.addProperty("style2", p[2]);
                JsonObject tile = call("counts", c).getAsJsonObject("counts").getAsJsonObject(way);
                String says = promised(tile), is = made(call("build", w));
                n++; if (!says.equals(is)) { off++; System.out.println("  " + name + ", " + b + ": says " + says + ", is " + is); }
                three.add(says);
                check("three cards for the tile", tile.getAsJsonArray("cards").size() == 3, tile);
            }
            if (three.size() > 1) moved++;
        }
        check("promised is what is built", off == 0, off + " of " + n);
        check("the strength moves the numbers", moved >= 15, moved + " of 20 commanders");
        // "From my cards": the number on the picture is that of the deck of own cards
        for (int b : new int[] { 2, 4 }) {
            JsonObject w = q("{'commanders':['Krenko, Mob Boss','Meren of Clan Nel Toth'],'collection':true,'budget':0,'bracket':" + b + "}"), y = call("yours", w);
            for (JsonElement e : y.getAsJsonArray("yours")) {
                JsonObject d = w.deepCopy(); d.remove("commanders"); d.add("commander", e.getAsJsonObject().get("name"));
                check("the number on " + e.getAsJsonObject().get("name"), made(call("build", d)).startsWith(n(e.getAsJsonObject(), "have") + " yours"), e + " " + made(call("build", d)));
            }
        }
        System.out.println("  promised and built: " + n + " decks, " + off + " different; " + moved + " of 20 commanders have other numbers at another strength");
    }

    private static void twins() {
        int none = 0, here = 0;
        List<String> l = new ArrayList<>();
        for (BuilderPool.Card c : BuilderPool.cards()) if (ScryfallBulk.card(c.name) == null) { none++; l.add(c.name); }
        System.out.println("  cards nobody knows a picture for: " + none + " " + l);
        check("hardly a card without a picture", none <= 3, l);
        for (String[] w : new String[][] { { "Eleven, the Mage", "Cecily, Haunted Mage" }, { "Rick, Steadfast Leader", "Greymond, Avacyn's Stalwart" }, { "All Good Things . . .", "All Good Things..." } }) {
            BuilderPool.Card c = BuilderPool.find(w[0]);
            ScryfallBulk.Info i = c == null ? null : ScryfallBulk.card(c.name);
            check(w[0] + " is " + w[1], i != null && i.name().equals(w[1]), i);
            if (i == null) continue;
            JsonObject o = new JsonObject();
            BuilderPage.facts(o, c);
            check("a picture and a price for " + w[0], o.has("priceSet") && o.has("priceNumber") && OptimizerPrices.quote(c.name) != null, o);
        }
        JsonObject o = new JsonObject();
        BuilderPage.facts(o, BuilderPool.find("Eleven, the Mage"));
        check("the picture that says Eleven", o.get("priceSet").getAsString().equals("sld"), o);
        check("the card's own page too", CardLookup.card("Eleven, the Mage").get("set").getAsString().equals("SLD"), CardLookup.card("Eleven, the Mage").get("set"));
        check("a name nobody has stays unknown", ScryfallBulk.card("Blorb the Unheard") == null, "");
    }

    public static void main(String[] a) throws Exception {
        LiveGame.initForge();
        LiveTests.bridge = Path.of(a[0]);
        CurveStats.appDir = LiveTests.bridge.resolve("web").resolve("app");
        data = OptimizerTests.data();
        if (a.length > 1) { OptimizerPrices.setDir(Path.of(a[1])); ScryfallBulk.setDir(Path.of(a[1])); }   // a folder with scryfall-cards.json.gz: without it the pictures can't be checked
        BuilderPool.warm();
        levels(); types(); promises();
        if (ScryfallBulk.card("Sol Ring") != null) twins(); else System.out.println("  no Scryfall file here: pictures not checked");
        System.out.println(bad == 0 ? "ALL " + ok + " REVIEW CHECKS PASSED" : bad + " FAILED, " + ok + " passed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
