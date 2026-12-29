// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * My Collection without Forge: a small made-up card list, the real reader, import, storage and server calls. Runs alone
 * ("java ... mtgar.bridge.CollectionTests [name ...]", a few seconds) and in LiveTests. The files here are made up in the layouts of
 * the programs' real exports.
 */
public final class CollectionTests {
    private CollectionTests() {}

    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static void same(Object got, Object want, String what) { if (!String.valueOf(got).equals(String.valueOf(want))) throw new AssertionError(what + ": " + got + ", expected " + want); }

    interface Test { void run() throws Exception; }
    static final Map<String, Test> ALL = new java.util.LinkedHashMap<>();
    static {
        ALL.put("collectionFormats", CollectionTests::formats);
        ALL.put("collectionOddFiles", CollectionTests::oddFiles);
        ALL.put("collectionForeignNames", CollectionTests::foreignNames);
        ALL.put("collectionNames", CollectionTests::names);
        ALL.put("collectionDeckLists", CollectionTests::deckLists);
        ALL.put("collectionManaBoxDecks", CollectionTests::manaBoxDecks);
        ALL.put("collectionDoubleCheck", CollectionTests::doubleCheck);
        ALL.put("collectionTwoDecksOneCard", CollectionTests::twoDecksOneCard);
        ALL.put("collectionAgain", CollectionTests::again);
        ALL.put("collectionReplace", CollectionTests::replace);
        ALL.put("collectionByHand", CollectionTests::byHand);
        ALL.put("collectionStorage", CollectionTests::storage);
        ALL.put("collectionExport", CollectionTests::export);
        ALL.put("collectionCalls", CollectionTests::calls);
        ALL.put("collectionFind", CollectionTests::find);
        ALL.put("collectionGroups", CollectionTests::groups);
        ALL.put("collectionSameDeck", CollectionTests::sameDeck);
        ALL.put("collectionOldFile", CollectionTests::oldFile);
        ALL.put("collectionEmptied", CollectionTests::emptied);
        ALL.put("collectionRandom", CollectionTests::random);
        ALL.put("collectionSpeed", CollectionTests::speed);
    }

    public static void main(String[] a) {
        int bad = 0;
        runs = 12;
        for (var t : ALL.entrySet()) {
            if (a.length > 0 && !List.of(a).contains(t.getKey())) continue;
            long t0 = System.currentTimeMillis();
            try { t.getValue().run(); System.out.println("PASS " + t.getKey() + " (" + (System.currentTimeMillis() - t0) + " ms)"); }
            catch (Throwable e) { bad++; System.out.println("FAIL " + t.getKey() + ": " + e); for (var s : e.getStackTrace()) if (s.getClassName().contains("Collection")) System.out.println("    at " + s); }
        }
        System.exit(bad == 0 ? 0 : 1);
    }

    /** "Empty my collection" in one go (fb-0465): asked first, everything gone, Undo brings all of it back, and a backup of that moment stays when Undo is used up. */
    private static void emptied() throws Exception {
        CollectionApi a = api(Files.createTempDirectory("collection-empty"), Map.of());
        call(a, "import", "{'text':'3 Sol Ring\\n2 Forest\\n1 No Such Card At All'}");
        call(a, "add", "{'name':'Command Tower','count':2,'to':'Trade'}");
        CollectionState before = store(a).state().copy();
        check(a.call("empty", JsonParser.parseString("{}").getAsJsonObject()).has("error") && store(a).state().same(before), "nothing goes without the yes");
        JsonObject o = call(a, "empty", "{'confirm':true}");
        same(o.get("text").getAsString(), "Your collection is empty. " + before.total(p -> true) + " cards removed.", "in words");
        JsonObject s = call(a, "", "{}");
        same(s.get("owned") + " " + s.get("ownedDecks") + " " + s.get("notRecognised") + " " + s.getAsJsonArray("imports").size(), "0 0 0 0", "everything is gone");
        same(s.getAsJsonObject("undoLast").get("what").getAsString(), "Emptied the collection", "what Undo takes back");
        call(a, "undo", "{'last':true,'confirm':true}");
        check(store(a).state().same(before), "Undo brings every card back");
        call(a, "empty", "{'confirm':true}");
        call(a, "add", "{'name':'Sol Ring'}");   // Undo is used up now
        CollectionState now = store(a).state();
        boolean found = false;
        for (var b : store(a).backups()) { store(a).restore(b.getAsJsonObject().get("name").getAsString()); if (store(a).state().same(before)) found = true; }
        check(found && !now.same(before), "a backup of the moment before is there");
    }

    // ------------------------------------------------------------------ the card list

    private static CollectionCards cards;

    /** Some real names with what makes them hard, and 3,000 plain ones ("Plain Card 17") in 12 sets. */
    static synchronized CollectionCards db() {
        if (cards != null) return cards;
        CollectionCards c = new CollectionCards();
        var lea = c.addSet("LEA", "Limited Edition Alpha", "LEA");
        var cmr = c.addSet("CMR", "Commander Legends", "CMR");
        var c21 = c.addSet("C21", "Commander 2021", "C21");
        var ltr = c.addSet("LTR", "The Lord of the Rings: Tales of Middle-earth", "LTR");
        var all = c.addSet("ALL", "Alliances", "ALL", "AL");
        var list = c.addSet("PLST", "The List", "PLST");
        var znr = c.addSet("ZNR", "Zendikar Rising", "ZNR");
        c.addPrint(lea, "270", "Sol Ring");
        c.addPrint(cmr, "472", "Sol Ring");
        c.addPrint(c21, "263", "Sol Ring");
        c.addPrint(c21, "264", "Arcane Signet");
        c.addPrint(cmr, "297", "Arcane Signet");
        c.addPrint(cmr, "350", "Command Tower");
        c.addPrint(c21, "281", "Command Tower");
        c.addPrint(ltr, "192", "Aragorn, the Uniter");
        c.addPrint(ltr, "741", "Aragorn, the Uniter");
        c.addPrint(all, "107", "Lim-D\u00FBl's Vault");
        c.addPrint(all, "64a", "Agent of Stromgald");
        c.addPrint(all, "64b", "Agent of Stromgald");
        c.addPrint(list, "C16-177", "Abzan Charm");
        c.addPrint(cmr, "7", "\u00C6ther Vial".replace("\u00C6", "Ae"));
        c.addPrint(znr, "120", "Akoum Warrior");
        c.addFace("Akoum Teeth", "Akoum Warrior");
        c.addPrint(c21, "50", "Fire // Ice");
        c.addPrint(c21, "51", "Reanimate");
        c.addPrint(znr, "85", "Grave Researcher");
        c.addPrint(cmr, "1", "Atraxa, Praetors' Voice");
        c.addPrint(cmr, "2", "Krenko, Mob Boss");
        for (String b : List.of("Plains", "Island", "Swamp", "Mountain", "Forest")) for (var s : List.of(lea, cmr, c21, znr)) c.addPrint(s, "" + (900 + b.length() * 7 + b.charAt(0)), b);
        c.extras();
        CollectionCards.CardSet[] sets = new CollectionCards.CardSet[12];
        for (int i = 0; i < 12; i++) sets[i] = c.addSet("S" + (char) ('A' + i) + "T", "Test Set " + (char) ('A' + i), "s" + (char) ('A' + i) + "t");
        for (int i = 0; i < 3000; i++) for (int k = 0; k <= i % 5; k++) c.addPrint(sets[(i + k * 5) % 12], "" + (1 + i), "Plain Card " + i);
        for (int i = 0; i < 40; i++) { c.addStaple("Sol Ring"); c.addStaple("Command Tower"); if (i > 5) c.addStaple("Arcane Signet"); }
        return cards = c;
    }

    static CollectionReader.Read read(String name, String text) {
        CollectionReader.Read r = new CollectionReader.Read();
        new CollectionReader(db()).read(r, name, text);
        check(r.balanced(), name + ": " + r.cards + " in the file, " + r.rowCards() + " + " + r.deckCards() + " + " + r.bad() + " + " + r.out());
        return r;
    }

    private static String row(CollectionReader.Row r) {
        CollectionState.Card c = r.card();
        return r.count() + " " + c.name() + "|" + c.set() + "|" + c.number() + "|" + c.finish() + "|" + c.cond() + "|" + c.lang() + (c.notes().isEmpty() ? "" : "|" + c.notes()) + (c.sure() ? "" : "|?") + (r.binder().isEmpty() ? "" : "|@" + r.binder());
    }

    private static void rows(CollectionReader.Read r, String... want) {
        List<String> got = new ArrayList<>();
        for (CollectionReader.Row x : r.rows) got.add(row(x));
        same(String.join("\n", got), String.join("\n", want), r.app);
    }

    static final String ID = "e98d5321-ec09-456c-a9ea-c8ca2cfc6205";

    static void formats() {
        CollectionReader.Read r = read("a.csv", "Quantity,Name,Finish,Condition,Date Added,Language,Purchase Price,Tags,Edition Name,Edition Code,Multiverse Id,Scryfall ID,Collector Number\n"
                + "2,\"Aragorn, the Uniter\",Normal,NM,2026-05-15,EN,,,The Lord of the Rings: Tales of Middle-earth,ltr,617022," + ID + ",192\n1,\"Aragorn, the Uniter\",Etched,LP,2026-05-15,DE,,,The Lord of the Rings: Tales of Middle-earth,ltr,0,,741z\n");
        same(r.app, "Archidekt", "app");
        rows(r, "2 Aragorn, the Uniter|LTR|192||NM|", "1 Aragorn, the Uniter|LTR|741z|etched|LP|de");
        same(r.ids.get(ID), "Aragorn, the Uniter|LTR|192", "a Scryfall ID is learned");
        r = read("m.csv", "\"Count\",\"Tradelist Count\",\"Name\",\"Edition\",\"Condition\",\"Language\",\"Foil\",\"Tags\",\"Last Modified\",\"Collector Number\",\"Alter\",\"Proxy\",\"Purchase Price\"\n"
                + "\"3\",\"3\",\"Sol Ring\",\"cmr\",\"Near Mint\",\"English\",\"foil\",\"\",\"2026\",\"472\",\"False\",\"False\",\"\"\n\"1\",\"0\",\"Akoum Warrior // Akoum Teeth\",\"znr\",\"Played\",\"Japanese\",\"\",\"\",\"2026\",\"120\",\"True\",\"True\",\"1.00\"\n");
        // the owner's own list, Dec 24 2026: everything but "Nonfoil" came in as foil
        for (String w : new String[] {"Unspecified", "Nonfoil", "Finish not stated", "Borderless nonfoil", "Borderless nonfoil (unconfirmed)", "Showcase/full art; foil unspecified", "Full-art (unconfirmed); finish unspecified", "Shattered mirror nonfoil", "Non-Foil", "not foil", "Normal", "Regular", "Borderless", "Unknown", "No", "0", ""}) same(CollectionReader.finish(w, ""), "", "not foil: " + w);
        for (String w : new String[] {"Foil", "foil", "Borderless foil", "Full-art foil", "Foil; art unconfirmed", "Double Rainbow Foil", "Surge", "Cold Foil", "Holofoil", "true", "Yes", "x", "1", "2", "Premium", "Foil (unconfirmed)"}) same(CollectionReader.finish(w, ""), "foil", "foil: " + w);
        same(CollectionReader.finish("Foil Etched", ""), "etched", "etched");
        same(r.app, "Moxfield", "app");
        rows(r, "3 Sol Ring|CMR|472|foil|NM|", "1 Akoum Warrior|ZNR|120||PL|ja|altered, proxy");
        same(r.cards, 4, "the trade count isn't added");
        r = read("mb.csv", "Name,Set code,Set name,Collector number,Foil,Rarity,Quantity,ManaBox ID,Scryfall ID,Purchase price,Misprint,Altered,Condition,Language,Purchase price currency\nLim-D\u00FBl's Vault,ALL,Alliances,107,normal,uncommon,2,1,,1.0,false,false,near_mint,zh_CN,EUR\n");
        same(r.app, "ManaBox", "app");
        rows(r, "2 Lim-D\u00FBl's Vault|ALL|107||NM|zhs");
        r = read("ds.csv", "\"sep=,\"\r\nFolder Name,Quantity,Trade Quantity,Card Name,Set Code,Set Name,Card Number,Condition,Printing,Language,Price Bought,Date Bought,LOW,MID,MARKET\r\n"
                + "Red,1,1,Sol Ring,C21,Commander 2021,263,NearMint,Double Rainbow Foil,English,0.00,2026-05-15,,,\r\nWishlist,4,0,Sol Ring,LEA,Limited Edition Alpha,270,NearMint,Normal,English,,,,,\r\n");
        same(r.app, "Dragon Shield", "app");
        rows(r, "1 Sol Ring|C21|263|foil|NM||@Red");
        same(r.leftOut, "{wish list \"Wishlist\"=4}", "a wish list isn't owned");
        r = read("db.csv", "Count,Tradelist Count,Name,Edition,Edition Code,Card Number,Condition,Language,Foil,Signed,Artist Proof,Altered Art,Misprint,Promo,Textless,Printing Id,Printing Note,Tags,My Price,Cost,Rarity,Price,TcgPlayer ID,Scryfall ID\n1,0,Sol Ring,Commander Legends,cmr,472,Good (Lightly Played),English,foil,signed,,,,,,1,,\"\",$0.00,{1},Uncommon,$1,1,\n1,0,Clue,Extras: Modern Horizons 2,ex_127,14,Near Mint,English,,,,,,,,1,,\"\",$0.00,,Common,$0.00,,\n");
        same(r.app, "Deckbox", "app");
        rows(r, "1 Sol Ring|CMR|472|foil|LP||signed");
        same(r.problems.get(0).kind(), "token", "a token is said as one");
        r = read("dbold.csv", "Count,Name,Edition,Condition,Foil\n1,Sol Ring,Commander 2021,Near Mint,\n1,Agent of Stromgald,Alliances,,\n");   // an older one: Edition is a name, no number
        rows(r, "1 Sol Ring|C21|263||NM|", "1 Agent of Stromgald|ALL|||||?");
        r = read("tcg.csv", "Quantity,Name,Simple Name,Set,Card Number,Set Code,Printing,Condition,Language,Rarity,Product ID,SKU\n1,Sol Ring (Extended Art),Sol Ring,Commander Legends,472,CMR,Foil,Near Mint Foil,English,U,1,1\n1,Abzan Charm,Abzan Charm,The List Reprints,C16-177,LIST,Normal,Near Mint,English,Uncommon,1,1\n");
        same(r.app, "TCGplayer", "app");
        rows(r, "1 Sol Ring|CMR|472|foil|NM|", "1 Abzan Charm|PLST|C16-177||NM|");
        r = read("delver.csv", "QuantityX\tName\tEdition\tCollector's number\tIs Commander?\tCondition\tFoil\tScryfall ID\n3x\tAgent of Stromgald\tAlliances\t64a\t\tNear Mint\t\t4a7506f8-cf09-46ca-ad80-3c398c487ae2\n");
        same(r.app, "Delver Lens", "app");
        rows(r, "3 Agent of Stromgald|ALL|64a||NM|");
        r = read("deckstats.csv", "amount,card_name,is_foil,is_pinned,is_signed,set_id,set_code,collector_number,language,condition,comment,added\n5,\"Sol Ring\",1,,,\"7\",\"CMR\",,,,,2022-07-30\n");
        same(r.app, "Deckstats", "app");
        rows(r, "5 Sol Ring|CMR|472|foil||");
        r = read("archidekt deck.csv", "Quantity,Name,Edition code,Category,Collector number,Scryfall ID\n1,\"Krenko, Mob Boss\",cmr,Commander,2,\n1,Sol Ring,cmr,Artifact,472,\n1,Reanimate,c21,Maybeboard,51,\n");
        same(r.decks.size() + " " + r.decks.get(0).name + " " + r.decks.get(0).size() + " " + r.decks.get(0).rows.get(0).commander(), "1 archidekt deck 2 true", "a deck's own file");
        r = read("", "3 Sol Ring\n1 Sol Ring (CMR) 472 *F*\n1x Lim-Dul's Vault\nSol Ring x2\n2 Fire/Ice [C21]\nCreatures (12)\n4 Not A Card\n1 Sol Ring|C21|[263]\n");
        rows(r, "3 Sol Ring||||||?", "1 Sol Ring|CMR|472|foil||", "1 Lim-D\u00FBl's Vault|ALL|107|||", "2 Sol Ring||||||?", "2 Fire // Ice|C21|50|||", "1 Sol Ring|C21|263|||");
        same(r.problems.size() + " " + r.problems.get(0).line() + " " + r.problems.get(0).count(), "1 7 4", "the line that is no card");
    }

    static void oddFiles() throws Exception {
        String t = "Quantity;Name;Set Code;Collector Number\r\n1;Lim-D\u00FBl's Vault;ALL;107\r\n";
        for (var e : Map.of("UTF-8", t.getBytes(StandardCharsets.UTF_8), "UTF-8 with its mark", ("\uFEFF" + t).getBytes(StandardCharsets.UTF_8), "UTF-16LE with its mark", ("\uFEFF" + t).getBytes(StandardCharsets.UTF_16LE),
                "UTF-16BE with its mark", ("\uFEFF" + t).getBytes(StandardCharsets.UTF_16BE), "UTF-16LE without", t.getBytes(StandardCharsets.UTF_16LE), "Windows", t.getBytes("windows-1252")).entrySet())
            { CollectionReader.Read r = read(e.getKey(), CollectionReader.decode(e.getValue())); same(r.rows.size() + " " + r.bad() + " " + r.rows.get(0).card().name(), "1 0 Lim-D\u00FBl's Vault", e.getKey()); }
        CollectionReader.Read r = read("excel.csv", "Quantity,Name,Set Code,Collector Number\n1,Sol Ring,CMR,0472\n1,Sol Ring,CMR,472.0\n1,Sol Ring,CMR,\"=\"\"472\"\"\"\n1,Sol Ring,CMR,Feb-72\n\"1,204\",Sol Ring,CMR,472\n4x,Sol Ring,CMR,472\n");
        same(r.rows.stream().allMatch(x -> x.card().number().equals("472") && x.card().sure()) + " " + r.cards, "true 1212", "numbers Excel has damaged");
        r = read("bad.csv", "Quantity,Name,Set Code\n1,\"Sol Ring,CMR\n1,Reanimate,C21\n,Sol Ring,CMR\n-3,Sol Ring,CMR\nmany,Sol Ring,CMR\n1,,CMR\n0,Sol Ring,CMR\n\n1,Reanimate\n1,Nobody Knows This,CMR,extra,columns\n");
        same(r.rowCards() + " " + r.problems.size() + " " + r.cards, "3 5 8", "bad lines are listed, good ones come in");   // 3 counts, no name, unknown; the open quote is just a sign
        check(r.notes.toString().contains("0 copies"), "0 copies is said");
        r = read("quote.csv", "Quantity,Name,Note\n1,Sol Ring,\"two\nlines, and \"\"quotes\"\"\"\n1,Reanimate,\n");
        same(r.rowCards() + " " + r.rows.get(1).line(), "2 4", "a line break inside quotes");
        r = read("columns.csv", "Foil Quantity,Number of ears,card name,QUANTITY,set_name\n1,2,Sol Ring,2,Commander 2021\n");
        rows(r, "2 Sol Ring|C21|263|||", "1 Sol Ring|C21|263|foil||");
        r = read("two.csv", "Name,Quantity\nSol Ring,1\nName,Quantity\nReanimate,1\n");
        same(r.rowCards() + " " + r.bad(), "2 0", "two exports pasted together");
        r = read("x.xlsx", "PK\u0003\u0004\0\0");
        check(r.notes.toString().contains("CSV") && r.cards == 0, "an Excel file: say what to do");
        r = read("excel.txt", "2\tSol Ring\tCMR\n1\tReanimate\n");
        rows(r, "2 Sol Ring|CMR|472|||", "1 Reanimate|C21|51|||");
        r = read("scry.csv", "Quantity,Name,Scryfall ID\n1,Sol Ring," + ID + "\n");
        same(r.rows.get(0).card().sure() + " " + r.rows.get(0).card().id(), "true " + ID, "only a Scryfall ID: kept, the version is known by it");
    }

    /** fb-0374: names in other languages are found by set and number, in a file and in a plain list. */
    static void foreignNames() {
        String swamp = "\u6CBC\u6CFD";   // the Chinese Swamp
        String no = "" + (900 + 5 * 7 + 'S');
        String h = "Quantity,Name,Set Code,Set Name,Collector Number,Language\n";
        CollectionReader.Read r = read("mythic.csv", h + "1,Chercheuse de tombes,ZNR,Zendikar Rising,85,French\n2," + swamp + ",C21,Commander 2021," + no + ",Simplified Chinese\n1," + swamp + ",,Commander 2021,0" + no + ",\n");
        rows(r, "1 Grave Researcher|ZNR|85|||fr", "2 Swamp|C21|" + no + "|||zhs", "1 Swamp|C21|" + no + "|||");
        same(r.problems.size(), 0, "nothing is left over");
        check(r.notes.equals(List.of("Names in another language, found by their set and number: Chercheuse de tombes is Grave Researcher; " + swamp + " is Swamp.")), "and it says what it took them for: " + r.notes);
        r = read("rest.csv", h + "1,Soldier,ZNR,Zendikar Rising,85,English\n1,Chercheuse de tombes,ZNR,Zendikar Rising,,French\n1,Chercheuse de tombes,ZNR,Zendikar Rising,9999,French\n1,Treasure,ZNR,Zendikar Rising,85,\n1,Chercheuse,TZNR,Zendikar Rising Tokens,85,French\n");
        rows(r);
        same(r.problems.size(), 5, "an English name nobody knows, no number, a number nobody knows and tokens stay questions");
        r = read("", "2 Chercheuse de tombes (ZNR) 85\n1 " + swamp + " [C21] #" + no + "\n1 [ZNR:85] Chercheuse de tombes\n1 " + swamp + "|C21|[" + no + "]\n1 Chercheuse de tombes\n");
        rows(r, "2 Grave Researcher|ZNR|85|||", "1 Swamp|C21|" + no + "|||", "1 Grave Researcher|ZNR|85|||", "1 Swamp|C21|" + no + "|||");
        same(r.problems.size(), 1, "a foreign name alone is still asked about");
    }

    static void names() {
        CollectionCards c = db();
        for (String[] x : new String[][] {{"sol ring", "Sol Ring"}, {"Sol Ring (Extended Art)", "Sol Ring"}, {"Sol Ring (Borderless) (0472)", "Sol Ring"}, {"Sol Ring [Showcase]", "Sol Ring"}, {"Lim-Dul's Vault", "Lim-D\u00FBl's Vault"},
                {"\u00C6ther Vial", "Aether Vial"}, {"Akoum Teeth", "Akoum Warrior"}, {"Akoum Warrior // Akoum Teeth", "Akoum Warrior"}, {"Fire", "Fire // Ice"}, {"Grave Researcher // Reanimate", "Grave Researcher"}, {"Atraxa, Praetors\u2019 Voice", "Atraxa, Praetors' Voice"}})
            same(c.name(x[0]), x[1], x[0]);
        for (String x : List.of("Fire // Reanimate", "Sol Rin", "", "(Extended Art)")) same(c.name(x), null, x);
        same(c.print("Sol Ring", "CMR", "", "472", false), "Print[set=CMR, number=472, sure=true]", "exact");
        same(c.print("Sol Ring", "CMR", "", "350", false), "Print[set=CMR, number=472, sure=false]", "the number is another card's: not sure");
        same(c.print("Sol Ring", "XYZ", "", "12", false), "Print[set=XYZ, number=12, sure=false]", "a set we don't know is kept as written");
        same(c.print("Reanimate", "", "", "", false), "Print[set=C21, number=51, sure=true]", "a card with one version");
        same(c.print("Sol Ring", "", "", "", false), "Print[set=, number=, sure=false]", "nothing is guessed");
    }

    /** A deck of 100: a commander, staples, 62 plain cards from the seed on, lands. sets: with versions. */
    static String deck(int seed, boolean sets) {
        StringBuilder b = new StringBuilder("Commander\n1 Krenko, Mob Boss" + (sets ? " (CMR) 2" : "") + "\n\nDeck\n1 Sol Ring\n1 Arcane Signet\n1 Command Tower\n");
        for (int i = 0; i < 62; i++) b.append(plain(seed + i, 1, sets)).append('\n');
        return b.append("34 Mountain\n").toString();
    }

    static String plain(int i, int n, boolean set) {
        i %= 3000;
        return n + " Plain Card " + i + (set ? " (S" + (char) ('A' + i % 12) + "T) " + (1 + i) : "");
    }

    static void deckLists() {
        CollectionReader.Read r = read("Krenko.txt", deck(0, true));
        same(r.decks.size() + " " + r.decks.get(0).name + " " + r.deckCards() + " " + r.rowCards(), "1 Krenko 100 0", "a deck list");
        r = read("", "My Goblins\n" + deck(0, true) + "\nMaybeboard\n1 Reanimate\n\nSecond one\n" + deck(100, false) + "\n// Deck: Third\n" + deck(200, false));
        same(r.decks.stream().map(d -> d.name + " " + d.size()).toList(), "[My Goblins 100, Second one 100, Third 100]", "three decks in one paste");
        same(r.leftOut, "{cards outside the deck (maybeboard, tokens)=1}", "the maybeboard");
        same(read("", deck(0, false).replaceAll("Commander\n|Deck\n|\n(?=\n)", "")).decks.size(), 1, "exactly 100 cards without headings is a deck");
        same(read("", "3 Sol Ring\n" + deck(0, false).replaceAll("Commander\n|Deck\n|\n(?=\n)", "")).decks.size(), 0, "103 cards are a collection");
        r = read("d.dck", "[metadata]\nName=Forge Deck\n[Commander]\n1 Krenko, Mob Boss|CMR|1\n[Main]\n1 Sol Ring|C21|1\n5 Mountain\n");
        same(r.decks.get(0).name + " " + r.deckCards() + " " + r.decks.get(0).rows.get(1).card().set(), "Forge Deck 7 C21", "Forge's own file");
        StringBuilder ds = new StringBuilder("Folder Name,Quantity,Trade Quantity,Card Name,Set Code\nOther,3,0,Sol Ring,CMR\n");
        for (int i = 0; i < 99; i++) ds.append("My Deck,1,0,Plain Card ").append(i).append(",\n");
        r = read("ds.csv", ds.toString());
        same(r.folderDecks, "{My Deck=99}", "a folder that looks like a deck is offered");
        CollectionReader x = new CollectionReader(db());
        x.foldersAsDecks = java.util.Set.of("My Deck");
        r = new CollectionReader.Read();
        x.read(r, "ds.csv", ds.toString());
        same(r.decks.size() + " " + r.deckCards() + " " + r.rowCards() + " " + r.balanced(), "1 99 3 true", "... and taken as one");
    }

    // ------------------------------------------------------------------ the double check

    static JsonObject put(CollectionState s, String name, String text, boolean replace, String... answers) {
        CollectionImport.Opts o = new CollectionImport.Opts();
        o.replace = replace;
        o.answers = new HashMap<>();
        for (int i = 0; i + 1 < answers.length; i += 2) if (answers[i].equals("again")) o.again = true; else o.answers.put(answers[i], answers[i + 1]);
        CollectionReader.Read r = new CollectionReader.Read();
        CollectionReader x = new CollectionReader(db());
        x.knownIds = s.ids;
        x.read(r, name, text);
        CollectionState next = s.copy();
        JsonObject j = new CollectionImport(next, db(), r, o).run();
        if (j.get("ok").getAsBoolean()) { s.cards.clear(); s.cards.putAll(next.cards); s.decks.clear(); s.decks.putAll(next.decks); s.imports.clear(); s.imports.addAll(next.imports); s.problems.clear(); s.problems.addAll(next.problems); s.ids.putAll(next.ids); s.nextId = next.nextId; }
        s.check();
        return j;
    }

    static int all(CollectionState s) { return s.total(p -> true); }
    static int free(CollectionState s) { return s.total(p -> p.deck() == 0); }
    static CollectionState.Deck deck(CollectionState s, String name) { return s.decks.values().stream().filter(d -> d.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no deck " + name + " in " + s.decks.values().stream().map(d -> d.name).toList())); }

    /** A bulk of n cards from the plain ones, none of 0-399 (so the test decks aren't in it by chance). */
    static String bulk(int n, long seed) {
        Random r = new Random(seed);
        StringBuilder b = new StringBuilder("3 Sol Ring (CMR) 472\n2 Arcane Signet (CMR) 297\n2 Command Tower (CMR) 350\n");
        for (int i = 0; i < n; i++) b.append(plain(400 + r.nextInt(2600), 1, true)).append('\n');
        return b.toString();
    }

    private static final String HEAD = "Binder Name,Binder Type,Name,Set code,Set name,Collector number,Foil,Rarity,Quantity,ManaBox ID,Scryfall ID,Purchase price,Misprint,Altered,Condition,Language,Purchase price currency\n";
    private static String mb(String binder, String type, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) b.append(binder).append(',').append(type).append(",Plain Card ").append(i).append(",S").append((char) ('A' + i % 12)).append("T,,").append(1 + i).append(",normal,common,1,1,,0,false,false,near_mint,en,EUR\n");
        return b.toString();
    }

    static void manaBoxDecks() {
        CollectionState s = new CollectionState();
        JsonObject j = put(s, "ManaBox.csv", HEAD + mb("Box", "binder", 1000, 1200) + mb("Elves", "deck", 0, 99) + mb("Maybe later", "list", 5, 9), false);
        same(all(s) + " " + free(s) + " " + deck(s, "Elves").how, "299 200 out", "binder + deck = what is owned");
        same(j.getAsJsonArray("lists"), "[{\"name\":\"Maybe later\",\"cards\":4}]", "a list: the player is asked");
        same(j.get("text").getAsString(), "303 cards in your file, 299 imported, 4 left out (list \"Maybe later\").", "the first line");
        // a newer export of the same app with half as many cards again: added on top it would count the old ones twice
        same(put(s, "ManaBox2.csv", HEAD + mb("Box", "binder", 1000, 1200) + mb("Box", "binder", 2000, 2080) + mb("Elves", "deck", 0, 99) + mb("Orcs", "deck", 200, 299), false).get("why").getAsString() + " " + all(s), "newer 299", "asked first");
        // the newer export: one deck changed, one is new, the old one renamed
        j = put(s, "ManaBox2.csv", HEAD + mb("Box", "binder", 1000, 1100) + mb("Elves 2", "deck", 0, 99) + mb("Orcs", "deck", 200, 299), true);
        same(all(s) + " " + s.decks.values().stream().map(d -> d.name).toList(), "298 [Elves 2, Orcs]", "replaced, nothing twice: " + j.get("notes"));
        j = put(s, "ManaBox3.csv", HEAD + mb("Box", "binder", 1000, 1100) + mb("Orcs", "deck", 200, 299), true);
        same(all(s) + " " + s.decks.size(), "199 1", "a deck the list has no more is no owned deck any more");
        // all of the deck lies in a binder too
        s = new CollectionState();
        put(s, "ManaBox.csv", HEAD + mb("Box", "binder", 0, 99) + mb("Box", "binder", 1000, 1200) + mb("Elves", "deck", 0, 99), false);
        same(deck(s, "Elves").how + " " + deck(s, "Elves").likely + " " + all(s), "ask out 299", "asked; until then nothing is counted twice");
        s.settle(deck(s, "Elves"), "out", db());
        same(all(s) + " " + free(s), "398 299", "\"no, these are other copies\"");
        // Sorted: deck rows repeat the folder
        String head = "\"sep=,\"\nList Type,List Name,Collection,Format,Board,Quantity,Card Name,Set Code,Set Name,Card Number,Condition,Printing,Rarity,Language\n";
        StringBuilder b = new StringBuilder(head);
        for (int i = 0; i < 300; i++) b.append("Folder,Imported,mtg,,,1,Plain Card ").append(i).append(",S").append((char) ('A' + i % 12)).append("T,,").append(1 + i).append(",NearMint,Normal,common,en\n");
        for (int i = 0; i < 99; i++) b.append("Deck,Mine,mtg,commander,Main Deck,1,Plain Card ").append(i).append(",S").append((char) ('A' + i % 12)).append("T,,").append(1 + i).append(",NearMint,Normal,common,en\n");
        s = new CollectionState();
        put(s, "sorted.csv", b.toString(), false);
        same(all(s) + " " + free(s) + " " + deck(s, "Mine").how, "300 201 in", "the same cards once");
    }

    static void doubleCheck() {
        for (boolean sets : new boolean[] {true, false}) {
            String way = sets ? "with versions" : "names only";
            // the list has the deck in it
            String with = bulk(2000, 1) + deck(0, true).replaceAll("Commander\n|Deck\n", "").replace("1 Krenko", "\n1 Krenko");
            CollectionState a = new CollectionState(), b = new CollectionState();
            put(a, "", with, false);
            put(a, "Krenko.txt", deck(0, sets), false);
            put(b, "Krenko.txt", deck(0, sets), false);
            same(all(b) + " " + free(b), "100 0", "a deck without a list brings its cards");
            put(b, "", with, false);
            for (CollectionState s : List.of(a, b)) same(all(s) + " " + free(s) + " " + deck(s, "Krenko").how + " " + s.missing(deck(s, "Krenko")), "2107 2007 in {}", "list with the deck, " + way + (s == a ? ", list first" : ", deck first"));
            // the list doesn't
            a = new CollectionState();
            b = new CollectionState();
            put(a, "", bulk(2000, 1), false);
            put(a, "Krenko.txt", deck(0, sets), false);
            put(b, "Krenko.txt", deck(0, sets), false);
            put(b, "", bulk(2000, 1), false);
            for (CollectionState s : List.of(a, b)) same(all(s) + " " + free(s) + " " + deck(s, "Krenko").how, "2107 2007 out", "list without the deck, " + way + (s == a ? ", list first" : ", deck first"));
            // half of it: one question, nothing twice before the answer, and both answers can be changed later
            StringBuilder half = new StringBuilder(bulk(800, 1));
            for (int i = 0; i < 34; i++) half.append(plain(i, 1, true)).append('\n');
            a = new CollectionState();
            put(a, "", half.toString(), false);
            put(a, "Krenko.txt", deck(0, sets), false);
            CollectionState.Deck d = deck(a, "Krenko");
            same(d.how + " " + all(a), "ask 841", "half of it: asked, " + way);
            check(!a.missing(d).isEmpty() && d.have == 37 && d.of == 66, "the numbers: " + d.have + " of " + d.of);
            a.settle(d, "in", db());
            same(all(a) + " " + a.missing(d), "904 {}", "in: 37 set aside, 63 came with the deck");
            a.settle(d, "out", db());
            same(all(a) + " " + free(a), "941 841", "out: all 100 came with it");
            a.settle(d, "in", db());
            a.check();
            same(all(a), "904", "and back");
        }
        CollectionState s = new CollectionState();
        put(s, "", bulk(2000, 1), false);
        put(s, "Krenko.txt", deck(0, true), false, "Krenko", "in");
        same(deck(s, "Krenko").by + " " + deck(s, "Krenko").how, "you in", "an answer given with the import wins");
    }

    static void twoDecksOneCard() {
        CollectionState s = new CollectionState();
        String a = deck(0, true), b = deck(200, true);
        // both decks are in the list, but it has one Sol Ring
        String list = bulk(500, 3).replace("3 Sol Ring", "1 Sol Ring") + a.replaceAll("Commander\n|Deck\n|1 (Sol|Arc|Comm).*\n", "") + "\n" + b.replaceAll("Commander\n|Deck\n|1 (Sol|Arc|Comm).*\n", "");
        put(s, "", list, false);
        put(s, "A.txt", a, false);
        put(s, "B.txt", b, false);
        same(deck(s, "A").how + deck(s, "B").how + " " + s.owned("Sol Ring") + " " + s.free("Sol Ring"), "inin 1 0", "one Sol Ring stays one");
        same(s.missing(deck(s, "A")).toString() + s.missing(deck(s, "B")), "{}{Sol Ring=1}", "the second deck lacks it, and that is said");
        // two editions of one deck, one of them in the list
        s = new CollectionState();
        put(s, "", bulk(500, 3) + a.replaceAll("Commander\n|Deck\n", ""), false);
        put(s, "A.txt", a, false);
        JsonObject j = put(s, "Twin.txt", a, false);
        same(j.getAsJsonArray("sameDecks").size() + " " + s.decks.size(), "1 1", "the same deck under another name is asked about");
        put(s, "Twin.txt", a, false, "again", "1");
        same(s.decks.size() + " " + all(s) + " " + deck(s, "Twin").how, "2 707 out", "really two of them: the second brings its own");
    }

    static void again() {
        CollectionState s = new CollectionState();
        String b = bulk(1000, 5);
        put(s, "a.txt", b, false);
        JsonObject j = put(s, "b.txt", b, false);
        same(j.get("ok") + " " + j.get("why").getAsString() + " " + all(s), "false sameFile 1007", "the same list twice: " + j.get("error"));
        j = put(s, "c.txt", b + "\n1 Reanimate\n", false);
        same(j.get("ok") + " " + j.get("why").getAsString() + " " + all(s), "false newer 1007", "a newer copy of it: " + j.get("error"));
        put(s, "c.txt", b, false, "again", "1");
        same(all(s), 2014, "\"yes, add it a second time\"");
        s = new CollectionState();
        put(s, "a.txt", b, false);
        same(put(s, "booster.txt", bulk(15, 9), false).get("ok") + " " + all(s), "true 1029", "new cards are added");
        put(s, "Krenko.txt", deck(0, true), false);
        int n = all(s);
        j = put(s, "Krenko.txt", deck(0, true), false, "again", "1");
        same(all(s) + " " + s.decks.size(), n + " 1", "a deck that is there already: " + j.get("notes"));
        j = put(s, "Krenko.txt", deck(3, true), false);
        same(all(s) + " " + s.decks.size(), (n + 3) + " 1", "... with 3 other cards: brought up to date, the old three are free: " + j.get("notes"));
        check(j.get("notes").toString().contains("3 in, 3 out"), "" + j.get("notes"));
    }

    static void replace() {
        String a = deck(0, true), lands = "34 Mountain\n";
        String inList = a.replaceAll("Commander\n|Deck\n", "");
        CollectionState s = new CollectionState();
        put(s, "", bulk(1000, 5) + inList, false);
        put(s, "Krenko.txt", a, false);
        put(s, "Orcs.txt", deck(200, true), false);
        same(deck(s, "Krenko").how + deck(s, "Orcs").how + " " + all(s), "inout 1207", "one deck in the list, one on top");
        put(s, "", bulk(1100, 6) + inList, true);
        same(deck(s, "Krenko").how + deck(s, "Orcs").how + " " + all(s) + " " + s.missing(deck(s, "Krenko")), "inout 1307 {}", "a newer list: both decks whole, nothing twice");
        put(s, "", bulk(1100, 6) + inList.replace(lands, "").replace(plain(5, 1, true) + "\n", ""), true);
        same(all(s) + " " + s.missing(deck(s, "Krenko")), "1307 {}", "a card that isn't in the newer list stays with its deck");
        put(s, "", bulk(1100, 6), true);
        same(deck(s, "Krenko").how + " " + all(s), "out 1307", "the newer list has no decks in it: the deck keeps its cards");
        put(s, "", bulk(1100, 6) + inList + deck(200, true).replaceAll("Commander\n|Deck\n", ""), true);
        same(deck(s, "Krenko").how + deck(s, "Orcs").how + " " + all(s), "inin 1307", "now it has both");
        deck(s, "Orcs").by = "you";
        s.settle(deck(s, "Orcs"), "out", db());
        put(s, "", bulk(1100, 7) + inList + deck(200, true).replaceAll("Commander\n|Deck\n", ""), true);
        same(deck(s, "Orcs").how, "ask", "the player had said \"on top\", the new list says otherwise: ask, never decide over them");
    }

    /** Cards added by hand: a newer list never drops them without a word and never counts them twice. */
    static void byHand() throws Exception {
        CollectionApi a = api(null, new HashMap<>(Map.of("Krenko.txt", deck(0, true))));
        String list = bulk(400, 5);
        call(a, "import", "{\"text\":" + q(list) + "}");
        call(a, "add", "{'name':'Reanimate','count':2}");
        call(a, "add", "{'name':'Atraxa, Praetors\u2019 Voice','count':3}");
        call(a, "add", "{'name':'Sol Ring','count':1}");
        CollectionState before = store(a).state();
        // the newer list has one more Sol Ring (3 -> 4) and one Reanimate; Atraxa isn't in it
        String newer = list.replace("3 Sol Ring", "4 Sol Ring") + "1 Reanimate\n";
        JsonObject o = call(a, "preview", "{\"mode\":\"replace\",\"text\":" + q(newer) + "}");
        same(o.get("added"), "{\"cards\":6,\"inList\":2,\"others\":4,\"first\":false,\"answer\":\"\"}", "the question has its numbers");
        same(o.get("owned"), 413, "409 + the 4 that aren't in it");
        call(a, "import", "{\"mode\":\"replace\",\"text\":" + q(newer) + "}");
        same(all(store(a).state()) + " " + store(a).state().owned("Sol Ring") + " " + store(a).state().owned("Reanimate") + " " + store(a).state().owned("Atraxa, Praetors' Voice"), "413 4 2 3", "kept, and none of them twice");
        call(a, "import", "{\"mode\":\"replace\",\"text\":" + q(newer) + "}");
        same(all(store(a).state()), 413, "the same list again: the same cards");
        call(a, "undo", "{'last':true,'confirm':true}");
        a = api(null, new HashMap<>(Map.of("Krenko.txt", deck(0, true))));
        call(a, "import", "{\"text\":" + q(list) + "}");
        call(a, "add", "{'name':'Atraxa, Praetors\u2019 Voice','count':3}");
        before = store(a).state();
        o = call(a, "import", "{\"mode\":\"replace\",\"added\":\"drop\",\"text\":" + q(newer) + "}");
        same(o.get("owned") + " " + o.get("notes").toString().contains("3 cards you had added by hand aren't in the new list and went out"), "409 true", "the player said no");
        call(a, "undo", "{'confirm':true}");
        check(store(a).state().same(before), "undo brings every one of them back");
        // an owned deck had taken a card added by hand: changing the answer must not lose it
        a = api(null, new HashMap<>(Map.of("Krenko.txt", deck(0, true))));
        call(a, "add", "{'name':'Krenko, Mob Boss'}");
        o = call(a, "deck/own", "{'file':'Krenko.txt','answer':'in'}");
        same(o.get("owned") + " " + o.get("fromList"), "100 1", "the card added by hand is the deck's");
        o = call(a, "deck/answer", "{'deck':" + o.get("id") + ",'answer':'out'}");
        same(o.get("owned") + " " + o.get("free"), "101 1", "on top: it is free again, not gone");
        o = call(a, "deck/release", "{'deck':" + o.get("id") + ",'cards':'gone'}");
        same(o.get("owned"), 1, "and stays when the deck goes");
        // the very first list after a few cards by hand
        a = api(null, new HashMap<>());
        call(a, "add", "{'name':'Sol Ring'}");
        call(a, "add", "{'name':'Reanimate'}");
        o = call(a, "preview", "{\"text\":" + q(list) + "}");
        same(o.get("owned") + " " + o.getAsJsonObject("added").get("inList"), "408 1", "the Sol Ring is in the list, Reanimate isn't");
        same(call(a, "import", "{\"added\":\"more\",\"text\":" + q(list) + "}").get("owned"), 409, "\"no, other copies\"");
        same(call(a, "names", "{'q':'sol r'}").get("names"), "[{\"name\":\"Sol Ring\",\"owned\":4}]", "typed letters");
        call(a, "add", "{'name':'Atraxa, Praetors\u2019 Voice'}");
        same(call(a, "cards", "{'q':'r'}").getAsJsonArray("cards").get(0).getAsJsonObject().get("name"), "\"Reanimate\"", "a name that begins so comes before Atraxa");
        // tokens are said apart
        o = call(a, "preview", "{\"text\":" + q("Quantity,Name,Set Name\n2,Clue,Extras: Test\n3,Nobody Knows This,\n1,Reanimate,\n") + "}");
        same(o.get("text").getAsString(), "6 cards in your file, 1 imported, 3 not recognized, 2 tokens (not kept).", "tokens apart from unknown cards");
    }

    // ------------------------------------------------------------------ disk

    static Path tmp() throws Exception { return Files.createTempDirectory("collection"); }

    static void storage() throws Exception {
        Path dir = tmp();
        CollectionStore st = new CollectionStore(dir);
        st.change("Imported a", true, s -> put(s, "", bulk(500, 1), false));
        CollectionState one = new CollectionStore(dir).state();
        check(one.same(st.state()) && one.total(p -> true) == 507, "read back as saved");
        st.change("Imported b", true, s -> { put(s, "", bulk(100, 2), false); put(s, "Krenko.txt", deck(0, true), false); });
        st.change("Locked", false, s -> deck(s, "Krenko").locked = false);
        st = new CollectionStore(dir);   // a restart
        same(st.undoInfo(true).get("what").getAsString() + " " + st.undoInfo(true).get("alsoUndoes"), "Imported b [\"Locked\"]", "what Undo takes back");
        check(st.undo(true).same(one), "undo of the import: exactly the state before, after a restart too");
        check(new CollectionStore(dir).state().same(one), "... and on the disk");
        check(!st.undoInfo(true).get("ok").getAsBoolean(), "no import left to undo");
        same(st.undo(false).decks.size(), 1, "undo of the undo");
        same(st.undoInfo(false).get("what").getAsString(), "Put back: Imported b", "its words");
        st.undo(false);
        same(st.undoInfo(false).get("what").getAsString(), "Took back: Imported b", "and once more: never a row of them");
        st.undo(false);
        check(st.backups().size() >= 2, "backups: " + st.backups());
        // nothing changes when a change fails
        CollectionState before = st.state();
        CollectionStore s2 = st;
        try { s2.change("bad", false, s -> { s.add(new CollectionState.Pile(new CollectionState.Card("Sol Ring", "", "", "", "", "", "", true, ""), "", 99, 0), 1); }); check(false, "a copy in no deck must be refused"); } catch (IllegalStateException e) { /* right */ }
        try { s2.change("bad", false, s -> s.remove(s.piles(p -> true).get(0).getKey(), 999_999)); check(false, "more than there is must be refused"); } catch (IllegalStateException e) { /* right */ }
        check(st.state() == before && new CollectionStore(dir).state().same(before), "nothing changed");
        // damage: a cut-off file
        Path f = dir.resolve("collection.json.gz");
        byte[] b = Files.readAllBytes(f);
        Files.write(f, java.util.Arrays.copyOf(b, b.length / 2));
        st = new CollectionStore(dir);
        check(!st.state().cards.isEmpty() && st.notice != null && Files.exists(dir.resolve("collection.damaged.json.gz")), "a damaged file: the newest backup, said, the damaged one kept");
        st.change("Locked", false, s -> { });
        check(st.notice == null && new CollectionStore(dir).state().same(st.state()), "goes on from there");
        // a crash between the undo files and the collection itself
        st = new CollectionStore(dir);
        Files.write(dir.resolve("before-last.json.gz"), Files.readAllBytes(f));
        check(!st.undoInfo(false).get("ok").getAsBoolean(), "an undo file of the present state is no undo");
        String old = st.backups().get(st.backups().size() - 1).getAsJsonObject().get("name").getAsString();
        check(st.restore(old).total(p -> true) == 507, "back to a backup");
        try { st.restore("../x"); check(false, "only names from the list"); } catch (java.io.IOException e) { /* right */ }
        CollectionStore none = new CollectionStore(null);
        none.change("Imported a", true, s -> put(s, "", bulk(50, 1), false));
        same(none.undo(true).cards.size(), 0, "a server without a data folder keeps it in memory");
    }

    static Map<String, Integer> places(CollectionState s) {
        Map<String, Integer> m = new TreeMap<>();
        for (var e : s.piles(p -> true)) {
            CollectionState.Pile p = e.getKey();
            m.merge(p.card() + " @" + p.binder() + (p.deck() == 0 ? "" : " in " + s.decks.get(p.deck()).name + s.decks.get(p.deck()).locked) + p.from(), e.getValue(), Integer::sum);
        }
        for (CollectionState.Deck d : s.decks.values()) s.missing(d).forEach((n, k) -> m.put("missing in " + d.name + ": " + n, k));
        return m;
    }

    static void export() {
        CollectionState s = new CollectionState();
        put(s, "x.csv", "Quantity,Name,Set Code,Collector Number,Foil,Condition,Language,Scryfall ID,Folder,Altered\n2,\"Aragorn, the Uniter\",LTR,192,foil,excellent,de," + ID + ",\"Red, \"\"big\"\" #1; x=y\",true\n1,Sol Ring,,,etched,,," + ID.replace('e', 'f') + ",,\n1,Agent of Stromgald,ALL,,,,,,,\n1,Fire // Ice,C21,50,,,,,,\n3,Sol Ring,XYZ,12a,,Strange Condition,elvish,,,\n", false);
        put(s, "", deck(0, true).replaceAll("Commander\n|Deck\n|1 Sol.*\n|34 .*\n", ""), false);
        put(s, "Krenko.txt", deck(0, true), false);
        put(s, "Orcs, wild.txt", deck(200, true), false, "Orcs, wild", "out");
        deck(s, "Krenko").locked = false;
        for (boolean text : new boolean[] {false, true}) {
            String out = text ? CollectionReader.text(s, db()) : CollectionReader.csv(s, db());
            CollectionState back = new CollectionState();
            JsonObject j = put(back, "export", out, true);
            same(places(back), places(s), "our own " + (text ? "text" : "CSV") + " reads back in without loss");
            same(j.get("notRecognised"), 0, "all of it");
            String again = text ? CollectionReader.text(back, db()) : CollectionReader.csv(back, db());
            same(again.lines().sorted().toList(), out.lines().sorted().toList(), "and gives the same file again");
        }
    }

    // ------------------------------------------------------------------ server calls

    static CollectionApi api(Path dir, Map<String, String> files) {
        CollectionApi a = new CollectionApi(new File("no such folder"), dir, CollectionTests::db);
        a.deckImport = null;
        a.deckText = (f, p) -> { String t = files.get(p.isEmpty() ? f : p); if (t == null) throw new java.io.IOException("no such deck file: " + f); return t; };
        return a;
    }

    static JsonObject call(CollectionApi a, String route, String json) {
        JsonObject o = a.call(route, JsonParser.parseString(json.replace('\'', '"')).getAsJsonObject());
        check(o != null, "no such call: " + route);
        return o;
    }

    static String q(String s) { return new com.google.gson.JsonPrimitive(s).toString(); }

    static void calls() throws Exception {
        Path dir = tmp();
        Map<String, String> files = new HashMap<>(Map.of("Krenko.txt", deck(0, true), "Orcs.txt", deck(200, false)));
        CollectionApi a = api(dir, files);
        check(call(a, "", "{}").get("text").getAsString().contains("No account"), "the empty page");
        String list = "{\"files\":[{\"name\":\"list.txt\",\"base64\":" + q(Base64.getEncoder().encodeToString((bulk(1000, 1) + "4 Not A Card\n").getBytes(StandardCharsets.UTF_8))) + "}]}";
        JsonObject o = call(a, "preview", list);
        same(o.get("text").getAsString() + " " + call(a, "", "{}").get("owned"), "1,011 cards in your file, 1,007 imported, 4 not recognized. 0", "a preview saves nothing");
        o = call(a, "import", list);
        same(o.get("saved") + " " + o.get("owned") + " " + o.getAsJsonArray("problems").size(), "true 1007 1", "import");
        same(call(a, "import", list).get("why").getAsString(), "sameFile", "again");
        o = call(a, "deck/own", "{'file':'Krenko.txt'}");
        same(o.get("how").getAsString() + " " + o.get("locked") + " " + o.get("owned") + " " + o.get("free"), "out true 1107 1007", "I own this deck");
        String id = o.get("id").getAsString();
        check(call(a, "deck/own", "{'file':'Krenko.txt'}").get("error").getAsString().contains("already"), "only once");
        o = call(a, "card", "{'name':'sol ring'}");
        same(o.get("text").getAsString(), "You own 4. In decks: 1 (Krenko 1). Free: 3.", "in words");
        same(call(a, "deck/lock", "{'deck':" + id + ",'locked':false}").get("ok") + " " + call(a, "card", "{'name':'Sol Ring'}").get("inOpenDecks"), "true 1", "may be broken down");
        o = call(a, "deck/answer", "{'deck':" + id + ",'answer':'in'}");
        same(o.get("owned") + " " + o.get("decidedBy").getAsString(), "1104 you", "3 staples were in the list");
        o = call(a, "deck/answer", "{'deck':" + id + ",'answer':'out'}");
        same(o.get("owned"), "1107", "changed again");
        files.put("Krenko.txt", deck(2, true));
        check(call(a, "deck", "{'deck':" + id + "}").get("listChanged").getAsBoolean(), "the list was edited");
        call(a, "deck/update", "{'deck':" + id + "}");
        same(call(a, "", "{}").get("owned") + " " + call(a, "deck", "{'deck':" + id + "}").get("listChanged"), "1109 false", "the two cards that left are free");
        a.renamed("Krenko.txt", "Goblins.txt");
        same(call(a, "deck", "{'deck':" + id + "}").get("name").getAsString(), "Goblins", "a renamed deck");
        call(a, "add", "{'name':'Reanimate','count':2,'binder':'Trade'}");
        call(a, "move", "{'name':'Reanimate','count':1,'to':'Red'}");
        check(call(a, "remove", "{'name':'Reanimate','count':3}").get("error").getAsString().startsWith("Only 2"), "more than there is");
        same(call(a, "remove", "{'name':'Reanimate','count':1,'from':'Red'}").get("text").getAsString(), "You own 1. Free: 1.", "sold one");
        check(call(a, "remove", "{'name':'Krenko, Mob Boss'}").get("error").getAsString().contains("Copies in decks stay"), "a deck's card isn't taken");
        same(call(a, "cards", "{'q':'reani'}").getAsJsonArray("cards").size() + " " + call(a, "cards", "{'place':'binder:Trade'}").get("copies"), "1 1", "search");
        String line = call(a, "problems", "{}").getAsJsonArray("problems").get(0).getAsJsonObject().get("id").getAsString();
        call(a, "problems/fix", "{'id':" + line + ",'name':'Reanimate'}");
        same(call(a, "card", "{'name':'Reanimate'}").get("owned") + " " + call(a, "problems", "{}").get("lines"), "5 0", "a line is fixed");
        int before = call(a, "", "{}").get("owned").getAsInt();
        o = call(a, "deck/release", "{'deck':" + id + ",'cards':'free'}");
        same(o.get("owned") + " " + o.get("inDecks"), before + " 0", "taken apart: the cards are free");
        call(a, "undo", "{'last':true,'confirm':true}");
        o = call(a, "deck/release", "{'deck':" + id + ",'cards':'gone'}");
        same(o.get("owned") + " " + o.get("inDecks"), (before - 100) + " 0", "marked by mistake: its own cards go");
        o = call(a, "undo", "{}");
        check(o.get("what").getAsString().startsWith("Imported list.txt") && o.getAsJsonArray("alsoUndoes").size() > 5, "undo says what else goes: " + o);
        same(call(a, "undo", "{'confirm':true}").get("owned"), "0", "undo of the import");
        o = call(a, "import", "{'text':" + q("Binder Name,Binder Type,Name,Quantity,ManaBox ID\nW,list,Sol Ring,1,1\nB,binder,Sol Ring,1,1\n") + ",'countLists':['W']}");
        same(o.get("owned"), "2", "a list that is owned after all");
        check(call(a, "export", "{'format':'csv'}").get("text").getAsString().contains("Sol Ring"), "export");
        same(call(a, "backups", "{}").get("ok"), "true", "backups");
        same(a.call("nothing", new JsonObject()), null, "an unknown call");
    }

    // ------------------------------------------------------------------ the proof: thousands of random steps

    /** Copies in the saved file, counted from its raw lines (not with the collection's own code). */
    private static int[] raw(JsonObject state) {
        int[] n = new int[2];
        for (JsonElement e : state.getAsJsonArray("cards")) { JsonArray c = e.getAsJsonArray(); check(c.get(12).getAsInt() > 0, "a pile of " + c); n[c.get(10).getAsInt() == 0 ? 0 : 1] += c.get(12).getAsInt(); }
        return n;
    }

    /** Sequences of 400 steps: 4 among the other tests, 12 when this class runs alone. */
    static int runs = 4;

    static void random() throws Exception {
        Map<String, Integer> done = new TreeMap<>();
        for (int run = 0; run < runs; run++) {
            Random r = new Random(77 + run);
            Path dir = run < 2 ? tmp() : null;   // two runs on the disk, the others in memory (faster)
            Map<String, String> files = new HashMap<>();
            for (int i = 0; i < 6; i++) files.put("D" + i + ".txt", deck(r.nextInt(500), r.nextBoolean()));
            CollectionApi a = api(dir, files);
            CollectionState model = null;
            for (int step = 0; step < 400; step++) {
                JsonObject was = call(a, "", "{}");
                int owned = was.get("owned").getAsInt();
                JsonArray decks = call(a, "decks", "{}").getAsJsonArray("decks");
                String deck = decks.isEmpty() ? "0" : decks.get(r.nextInt(decks.size())).getAsJsonObject().get("id").getAsString();
                int k = r.nextInt(16), n = 1 + r.nextInt(4), c = r.nextInt(700);
                String route, req;
                Integer want = null;   // how many are owned afterwards, when that is certain
                String list = r.nextInt(3) == 0 ? deck(r.nextInt(500), true).replaceAll("Commander\n|Deck\n", "") + plain(c, n, true) : bulk(20 + r.nextInt(200), r.nextLong());
                switch (k) {
                    case 0, 1 -> { route = "import"; req = "{'text':" + q(list) + ",'as':'collection'}"; }
                    case 2 -> { route = "import"; req = "{'text':" + q(list) + ",'as':'collection','mode':'replace','added':'" + (r.nextBoolean() ? "" : "drop") + "'}"; }
                    case 3 -> { route = "import"; req = "{'files':[{'name':'E" + r.nextInt(4) + ".txt','text':" + q(deck(r.nextInt(500), r.nextBoolean())) + "}],'again':" + r.nextBoolean() + "}"; }
                    case 4, 5 -> { route = "deck/own"; req = "{'file':'D" + r.nextInt(6) + ".txt','again':" + r.nextBoolean() + (r.nextBoolean() ? "" : ",'answer':'" + (r.nextBoolean() ? "in" : "out") + "'") + "}"; }
                    case 6, 7 -> { route = "deck/answer"; req = "{'deck':" + deck + ",'answer':'" + (r.nextBoolean() ? "in" : "out") + "'}"; }
                    case 8 -> { boolean keep = r.nextBoolean(); route = "deck/release"; req = "{'deck':" + deck + ",'cards':'" + (keep ? "free" : "gone") + "'}"; if (keep) want = owned; }
                    case 9 -> { route = "deck/update"; req = "{'deck':" + deck + ",'text':" + q(deck(r.nextInt(500), true)) + "}"; }
                    case 10 -> { route = "add"; req = "{'name':'Plain Card " + c + "','count':" + n + ",'binder':'" + (r.nextBoolean() ? "Red" : "") + "'}"; want = owned + n; }
                    case 11 -> { route = "remove"; req = "{'name':'Plain Card " + c + "','count':" + n + "}"; want = owned - n; }
                    case 12 -> { route = "move"; req = "{'name':'Sol Ring','count':" + n + ",'to':'Blue'}"; want = owned; }
                    case 13 -> { route = "deck/fill"; req = "{'deck':" + deck + "}"; }
                    case 14 -> { route = "undo"; req = "{'confirm':true" + (r.nextBoolean() ? ",'last':true" : "") + "}"; }
                    default -> { route = "deck/lock"; req = "{'deck':" + deck + ",'locked':" + r.nextBoolean() + "}"; want = owned; }
                }
                CollectionState before = store(a).state().copy();
                JsonObject o = call(a, route, req);
                boolean ok = o.get("ok").getAsBoolean();
                String at = "run " + run + " step " + step + " " + route + " " + (req.length() > 150 ? req.substring(0, 150) : req) + ": ";
                check(ok || !o.get("error").getAsString().contains("went wrong"), at + o);
                CollectionState now = store(a).state();
                now.check();
                if (!ok) { check(now.same(before), at + "refused, but something changed"); continue; }
                done.merge(route, 1, Integer::sum);
                int[] raw = raw(JsonParser.parseString(now.json().toString()).getAsJsonObject());
                JsonObject is = call(a, "", "{}");
                same(is.get("owned") + " " + is.get("free") + " " + is.get("inDecks"), (raw[0] + raw[1]) + " " + raw[0] + " " + raw[1], at + "the sum of the places is what is owned");
                if (want != null) same(is.get("owned"), want, at + "owned");
                // a deck just answered or marked has its whole list, but for listed copies another deck has
                if (route.equals("deck/answer") || route.equals("deck/own")) {
                    CollectionState.Deck d = now.decks.get(o.get("id").getAsInt());
                    if (!d.how.equals("ask")) for (String m : now.missing(d).keySet()) check(now.free(m) == 0 && now.count(m, p -> p.deck() != 0 && p.deck() != d.id && p.from() != CollectionState.DECK) > 0, at + d.name + " lacks " + m + " and no other deck has it: " + now.cards.get(m) + " wants " + d.names().get(m) + " how " + d.how + " " + o);
                }
                if (step % 5 == 0 && !route.equals("undo")) {   // undo gives exactly what was there
                    CollectionState b = store(a).undo(false);
                    check(b.same(before), at + "undo isn't exactly the state before");
                    store(a).undo(false);   // and the undo is undone
                    check(store(a).state().same(now), at + "undo of the undo");
                }
                if (dir != null && step % 25 == 0) check(new CollectionStore(dir.resolve("collection")).state().same(store(a).state()), at + "the disk has something else");
            }
        }
        System.out.println("  steps done: " + done);
        check(done.values().stream().mapToInt(x -> x).sum() > runs * 200 && done.size() == 11, "every kind of change was tried: " + done);
    }

    private static CollectionStore store(CollectionApi a) {
        try {
            var f = CollectionApi.class.getDeclaredField("store");
            f.setAccessible(true);
            return (CollectionStore) f.get(a);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    // ------------------------------------------------------------------ filters, order, groups

    /** Card facts made up here: name -> identity, types, creature types, mana value, lead, role, rules text. */
    private static CollectionFind.Facts fact(String n) {
        return switch (n) {
            case "Sol Ring" -> f("", "Artifact", "", 1, "", "ramp", "{t}: add {c}{c}.");
            case "Krenko, Mob Boss" -> f("R", "Creature", "Goblin Warrior", 4, "commander", "", "create a number of 1/1 red goblin creature tokens");
            case "Reanimate" -> f("B", "Sorcery", "", 1, "", "", "put target creature card from a graveyard onto the battlefield under your control.");
            default -> !n.startsWith("Plain Card ") ? null : Integer.parseInt(n.substring(11)) % 2 == 0 ? f("W", "Creature", "Angel", Integer.parseInt(n.substring(11)) % 9, "", "", "flying")
                    : f("WU", "Artifact Creature", "Golem", 3, "", "draw", "when this enters, draw a card.");
        };
    }
    private static CollectionFind.Facts f(String ci, String types, String subs, int mv, String lead, String role, String text) {
        return new CollectionFind.Facts(CollectionFind.mask(ci), List.of(types.split(" ")), subs.isEmpty() ? List.of() : List.of(subs.split(" ")), mv, lead, role.isEmpty() ? java.util.Set.of() : java.util.Set.of(role), (types + " " + subs).toLowerCase(), text);
    }
    private static CollectionApi findApi(Map<String, String> files) throws Exception {
        CollectionApi a = api(tmp(), files);
        a.facts = CollectionTests::fact;
        a.price = n -> n.equals("Sol Ring") ? Double.valueOf(1.5) : n.startsWith("Krenko") ? Double.valueOf(12) : null;
        return a;
    }
    private static String names(JsonObject o) {
        List<String> l = new ArrayList<>();
        check(o.get("ok").getAsBoolean(), "" + o.get("error"));
        for (JsonElement e : o.getAsJsonArray("cards")) l.add(e.getAsJsonObject().get("name").getAsString() + "x" + e.getAsJsonObject().get("count"));
        return String.join(", ", l);
    }
    private static String facet(JsonObject o, String k) { return o.getAsJsonObject("facets").getAsJsonArray(k).toString().replace("\"", ""); }

    static void find() throws Exception {
        CollectionApi a = findApi(new HashMap<>(Map.of("Krenko.txt", "Commander\n1 Krenko, Mob Boss\n\nDeck\n1 Sol Ring\n1 Plain Card 2\n")));
        call(a, "import", "{'text':'Quantity,Name,Set Code,Collector Number,Foil,Folder\\n2,Sol Ring,CMR,472,,Trade\\n1,Sol Ring,LEA,270,foil,\\n1,Krenko^ Mob Boss,,,,\\n1,Reanimate,,,,\\n6,Plain Card 2,,,,\\n1,Plain Card 3,,,,\\n'}".replace("Krenko^ Mob Boss", "\\\"Krenko, Mob Boss\\\""));
        same(names(call(a, "cards", "{}")), "Krenko, Mob Bossx1, Plain Card 2x6, Plain Card 3x1, Reanimatex1, Sol Ringx3", "all");
        same(names(call(a, "cards", "{'f':{'lead':true}}")), "Krenko, Mob Bossx1", "commanders");
        same(names(call(a, "cards", "{'f':'{\\\"colors\\\":\\\"W\\\"}'}")), "Plain Card 2x6, Sol Ringx3", "fits a white deck, the filter as text (GET)");
        same(names(call(a, "cards", "{'f':{'colors':'WU','exact':true}}")), "Plain Card 3x1", "exactly white and blue");
        same(names(call(a, "cards", "{'f':{'types':['Artifact'],'subs':['Golem']}}")), "Plain Card 3x1", "filters add up");
        same(names(call(a, "cards", "{'f':{'types':['Artifact','Sorcery']}}")), "Plain Card 3x1, Reanimatex1, Sol Ringx3", "inside one filter any is enough");
        same(names(call(a, "cards", "{'f':{'roles':['ramp','draw']}}")), "Plain Card 3x1, Sol Ringx3", "what it does");
        same(names(call(a, "cards", "{'f':{'mv':['1']}}")) + " | " + names(call(a, "cards", "{'f':{'copies':5}}")) + " | " + names(call(a, "cards", "{'f':{'from':2,'to':20}}")), "Reanimatex1, Sol Ringx3 | Plain Card 2x6 | Krenko, Mob Bossx1", "mana value, copies, price");
        // set, foil and place belong to a copy: there is a foil Sol Ring and one from CMR, but no foil one from CMR
        same(names(call(a, "cards", "{'f':{'foil':true}}")) + " | " + names(call(a, "cards", "{'f':{'foil':true,'sets':['CMR']}}")) + " | " + names(call(a, "cards", "{'f':{'sets':['CMR']},'place':'binder:Trade'}")), "Sol Ringx1 |  | Sol Ringx2", "one copy must fit all of them");
        same(names(call(a, "cards", "{'q':'graveyard onto the battle'}")) + " | " + names(call(a, "cards", "{'q':'goblin creature'}")) + " | " + names(call(a, "cards", "{'q':'sol'}")), "Reanimatex1 | Krenko, Mob Bossx1 | Sol Ringx3", "rules text, type line, name");
        JsonObject o = call(a, "cards", "{'f':{'types':['Creature']},'facets':'1'}");
        same(facet(o, "types") + facet(o, "lead") + facet(o, "copies"), "[[Artifact,2],[Creature,3],[Sorcery,1]][[yes,1]][[2,1],[5,1]]", "how many each value would leave: its own filter aside, the others count");
        same(names(call(a, "cards", "{'sort':'price'}")).split(", Plain")[0] + " | " + names(call(a, "cards", "{'sort':'count'}")).split(", ")[0] + " | " + names(call(a, "cards", "{'sort':'name','dir':'back'}")).split(", ")[0], "Krenko, Mob Bossx1, Sol Ringx3 | Plain Card 2x6 | Sol Ringx3", "order");
        o = call(a, "cards", "{'group':'type'}");
        same(o.get("groups").toString().replace("\"", ""), "[{key:0,label:Creatures,names:3,copies:8,value:12.0},{key:5,label:Sorceries,names:1,copies:1},{key:6,label:Artifacts,names:1,copies:3,value:4.5}]", "groups with their own numbers");
        same(names(call(a, "cards", "{'group':'type','offset':3,'limit':1}")), "Reanimatex1", "a page in the middle");
        o = call(a, "cards", "{'group':'set','sort':'name'}");
        same(o.get("names") + " " + o.get("rows"), "5 6", "a card from two sets stands in both");
        call(a, "deck/own", "{'file':'Krenko.txt','answer':'in'}");
        o = call(a, "cards", "{'group':'deck'}");
        same(o.getAsJsonArray("groups").toString().replaceAll(".*label\":\"([^\"]*)\",\"names\":3.*", "$1") + " " + o.getAsJsonArray("groups").size(), "Krenko 2", "by deck");
        Thread.sleep(1100);
        call(a, "add", "{'name':'Reanimate'}");
        same(names(call(a, "cards", "{'sort':'new'}")).split(", ")[0], "Reanimatex2", "newest first");
        same(call(a, "cards", "{'only':'names','f':{'types':['Artifact']}}").get("all").toString(), "[\"Plain Card 3\",\"Sol Ring\"]", "all of them, to choose");
        check(call(a, "cards", "{'f':'nonsense'}").has("error"), "a broken filter is said, not a crash");
    }

    static void groups() throws Exception {
        CollectionApi a = findApi(new HashMap<>(Map.of("Krenko.txt", "Commander\n1 Krenko, Mob Boss\n\nDeck\n1 Sol Ring\n1 Plain Card 2\n")));
        call(a, "import", "{'text':'4 Sol Ring\\n1 Krenko, Mob Boss\\n1 Reanimate\\n3 Plain Card 2\\n'}");
        call(a, "deck/own", "{'file':'Krenko.txt','answer':'in'}");
        int owned = call(a, "", "{}").get("owned").getAsInt();
        JsonObject o = call(a, "group", "{'names':['Sol Ring','Reanimate','Krenko, Mob Boss'],'to':' Lend  to Sam '}");
        same(o.get("text").getAsString() + " " + o.get("owned") + " " + o.get("inDecks"), "Put 4 cards in \"Lend to Sam\". 1 is only in decks and stays there. " + owned + " 3", "many at once; the deck keeps its cards");
        same(names(call(a, "cards", "{'place':'binder:Lend to Sam'}")), "Reanimatex1, Sol Ringx3", "there they are");
        same(call(a, "group", "{'names':['Sol Ring'],'to':'Trade','each':'one','place':'binder:Lend to Sam'}").get("text").getAsString(), "Put 1 card in \"Trade\".", "one of each");
        check(call(a, "group", "{'names':['Plain Card 2'],'to':'Trade','place':'binder:Lend to Sam'}").has("error"), "only what is shown moves");
        call(a, "undo", "{'last':true,'confirm':true}");
        same(names(call(a, "cards", "{'place':'binder:Lend to Sam'}")), "Reanimatex1, Sol Ringx3", "one step back for all of them");
        call(a, "group", "{'parts':[{'names':['Plain Card 2']},{'names':['Sol Ring'],'place':'binder:Nowhere'}],'to':'Trade'}");
        same(names(call(a, "cards", "{'place':'binder:Trade'}")), "Plain Card 2x2", "chosen in two views: each with its own copies");
        call(a, "undo", "{'last':true,'confirm':true}");
        call(a, "group/rename", "{'from':'Lend to Sam','to':'Sam'}");
        same(names(call(a, "cards", "{'place':'binder:Sam'}")), "Reanimatex1, Sol Ringx3", "a new name");
        call(a, "group/rename", "{'from':'Sam','to':''}");
        same(call(a, "", "{}").get("owned") + " " + call(a, "", "{}").getAsJsonArray("binders").size(), owned + " 1", "the group is gone, no card is");
        check(call(a, "group", "{'names':[],'to':'x'}").has("error") && call(a, "group/rename", "{'from':'Nobody','to':'x'}").has("error"), "nothing chosen, no such group");
    }

    /** A deck that came inside a collection file and is saved in the app too is one deck. */
    static void sameDeck() throws Exception {
        Map<String, String> files = new HashMap<>(Map.of("Goblins!.txt", deck(0, true), "Other.txt", deck(500, true)));
        CollectionApi a = findApi(files);
        a.same.files = () -> List.copyOf(files.keySet());
        List<String> asked = new ArrayList<>();
        a.same.bracket = d -> { asked.add("" + d.keySet()); return JsonParser.parseString("{'ok':true,'bracket':3,'name':'Clash','label':'x','gameChangers':[],'fastMana':[],'rules':'r'}".replace('\'', '"')).getAsJsonObject(); };
        call(a, "import", "{'files':[{'name':'mb.csv','text':" + q("Binder Name,Binder Type,Name,Quantity\n" + deck(0, false).lines().filter(l -> l.matches("\\d+ .+")).map(l -> "Red,deck,\"" + l.substring(l.indexOf(' ') + 1) + "\"," + l.substring(0, l.indexOf(' ')) + "\n").collect(java.util.stream.Collectors.joining())) + "}]}");
        JsonObject d = call(a, "decks", "{}").getAsJsonArray("decks").get(0).getAsJsonObject();
        check(d.has("match"), "no list found for it: " + d + " " + CollectionImport.alike(db(), a.now().decks.values().iterator().next().wants, a.same.wants("Goblins!.txt")));
        same(d.get("name").getAsString() + " " + d.get("file").getAsString() + "/" + d.get("match").getAsString(), "Red /Goblins!.txt", "found by its cards; the saved collection isn't changed for it");
        check(asked.isEmpty(), "its bracket is the file's, asked for nowhere else: " + asked);
        JsonObject h = call(a, "have", "{}").getAsJsonObject("decks");
        same(h.getAsJsonObject("Goblins!.txt").get("have") + " of " + h.getAsJsonObject("Goblins!.txt").get("of"), "100 of 100", "all of it is owned");
        same(call(a, "about", "{'file':'Other.txt'}").getAsJsonArray("places").toString().replaceAll(",\"cards\":\\[[^\\]]*\\]", "").replace("\"", ""), "[{deck:1,name:Red,count:4},{missing:true,count:62}]", "where its cards lie; basic lands aside");
        check(h.getAsJsonObject("Other.txt").get("have").getAsInt() < 100, "the other one: " + h);
        same(call(a, "about", "{'file':'Goblins!.txt'}").get("deck"), d.get("id"), "asked by its file it is the owned deck");
        files.remove("Goblins!.txt");
        d = call(a, "decks", "{}").getAsJsonArray("decks").get(0).getAsJsonObject();
        same(d.has("match") + " " + d.getAsJsonObject("bracket").get("bracket"), "false 3", "saved nowhere: the bracket of its own list");
        JsonObject w = CollectionDecks.words(JsonParser.parseString("{'style':{'label':'Tokens','blurb':'Go wide.'},'rings':[{'id':'draw','word':'Low'},{'id':'ramp','word':'Strong'},{'id':'wipes','word':'Strong'},{'id':'lands','word':'OK'},{'id':'synergy','word':'Low'}]}".replace('\'', '"')).getAsJsonObject());
        same(w.get("text").getAsString(), "Go wide. Strong on ramp and board wipes. Low on card draw.", "how it plays, in the Optimize tab's words");
    }

    /** A file as 0.3.6's first test version wrote it (no "added"): it loads unchanged, and nothing of it is lost by the next save. */
    static void oldFile() throws Exception {
        String old = "{\"state\":{\"version\":1,\"rev\":7,\"nextId\":3,\"cards\":[[\"Sol Ring\",\"CMR\",\"472\",\"\",\"NM\",\"en\",\"\",1,\"\",\"Trade\",0,0,3],[\"Sol Ring\",\"\",\"\",\"foil\",\"\",\"\",\"signed\",0,\"abc\",\"Trade\",2,0,1],[\"Krenko, Mob Boss\",\"\",\"\",\"\",\"\",\"\",\"\",0,\"\",\"\",2,2,1]],"
                + "\"decks\":[{\"id\":2,\"name\":\"Goblins\",\"file\":\"Goblins.txt\",\"precon\":\"\",\"locked\":false,\"how\":\"in\",\"by\":\"you\",\"likely\":\"in\",\"source\":\"\",\"have\":1,\"of\":2,\"same\":0,\"at\":1766500000000,\"wants\":[[\"Krenko, Mob Boss\",\"\",\"\",\"\",\"\",\"\",\"\",0,\"\",1,1],[\"Sol Ring\",\"\",\"\",\"\",\"\",\"\",\"\",0,\"\",0,1]]}],"
                + "\"imports\":[{\"file\":\"a.csv\",\"cards\":4,\"at\":1766500000000}],\"problems\":[{\"id\":1,\"text\":\"1 Nobody\",\"count\":1,\"kind\":\"unknown\",\"reason\":\"x\"}],\"ids\":{\"abc\":\"Sol Ring|CMR|472\"}},\"log\":[]}";
        Path dir = tmp(), f = Files.createDirectories(dir.resolve("collection")).resolve("collection.json.gz");
        try (var z = new java.util.zip.GZIPOutputStream(Files.newOutputStream(f))) { z.write(old.getBytes(StandardCharsets.UTF_8)); }
        CollectionApi a = api(dir, Map.of());
        JsonObject was = JsonParser.parseString(old).getAsJsonObject().getAsJsonObject("state"), now = a.now().json();
        check(now.remove("added") != null, "the new part");
        same(now, was, "read as it was");
        call(a, "add", "{'name':'Reanimate'}");
        CollectionState s = new CollectionStore(dir.resolve("collection")).state();
        same(s.owned("Sol Ring") + " " + s.free("Sol Ring") + " " + s.decks.get(2).name + " " + s.problems.size() + " " + s.imports.size() + " " + s.added.keySet(), "4 3 Goblins 1 1 [Reanimate]", "after the next save");
        was = JsonParser.parseString(s.json().toString()).getAsJsonObject();
        was.addProperty("added", "nonsense");
        check(CollectionState.read(was).same(s), "a broken part of no weight is no reason to refuse the file");
    }

    // ------------------------------------------------------------------ 40,000 cards, 80 decks

    static void speed() throws Exception {
        Path dir = tmp();
        Map<String, String> files = new HashMap<>();
        for (int i = 0; i < 80; i++) files.put("D" + i + ".txt", deck(i * 35, true));
        CollectionApi a = api(dir, files);
        Random r = new Random(1);
        StringBuilder b = new StringBuilder("Quantity,Name,Set Code,Collector Number,Condition,Language,Folder\n");
        for (int i = 0; i < 40_000; i++) { int c = r.nextInt(3000); b.append("1,Plain Card ").append(c).append(",S").append((char) ('A' + c % 12)).append("T,").append(1 + c).append(r.nextBoolean() ? ",Near Mint," : ",Played,").append(r.nextInt(9) == 0 ? "German," : "English,").append("Box ").append(r.nextInt(12)).append('\n'); }
        long t = System.nanoTime();
        JsonObject o = call(a, "import", "{\"text\":" + q(b.toString()) + "}");
        long imp = ms(t);
        same(o.get("owned"), "40000", "all of them");
        t = System.nanoTime();
        for (int i = 0; i < 80; i++) check(call(a, "deck/own", "{'file':'D" + i + ".txt','again':true,'answer':'in'}").get("ok").getAsBoolean(), "deck " + i);
        long own = ms(t) / 80;
        t = System.nanoTime();
        for (int i = 0; i < 1000; i++) call(a, "card", "{'name':'Plain Card " + r.nextInt(3000) + "'}");
        double ask = ms(t) / 1000.0;
        t = System.nanoTime();
        call(a, "cards", "{'q':'card 12','limit':100}");
        long find = ms(t);
        t = System.nanoTime();
        call(a, "", "{}");
        call(a, "decks", "{}");
        long page = ms(t);
        a.facts = CollectionTests::fact;
        t = System.nanoTime();
        for (int i = 0; i < 20; i++) call(a, "cards", "{'q':'card " + i + "','group':'type','sort':'value','facets':'1','f':{'types':['Creature'],'colors':'W'}}");
        long filter = ms(t) / 20;
        System.out.println("  filter + group + counts over 3,000 names, 40,000 cards: " + filter + " ms");
        check(filter < 150, "filters too slow: " + filter);
        t = System.nanoTime();
        JsonObject again = call(a, "import", "{\"text\":" + q(b + "1,Sol Ring,CMR,472,,,\n") + ",\"mode\":\"replace\"}");
        long rep = ms(t);
        t = System.nanoTime();
        CollectionState s = new CollectionStore(dir.resolve("collection")).state();
        long load = ms(t);
        System.out.println("  40,000 cards (" + s.piles(p -> true).size() + " piles), 80 decks: import " + imp + " ms, mark a deck " + own + " ms, one card " + ask + " ms, search " + find + " ms, summary + decks " + page + " ms, replace the list " + rep + " ms, open " + load + " ms, file " + Files.size(dir.resolve("collection/collection.json.gz")) / 1024 + " KB");
        same(again.get("ok"), "true", "replaced");
        check(imp < 15_000 && ask < 15 && find < 1500 && rep < 40_000 && load < 6000, "too slow");   // an old Intel Mac needs 13 s to replace the list
    }

    private static long ms(long t) { return (System.nanoTime() - t) / 1_000_000; }
}
