// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * My Collection: reads whatever a player drops in, without asking what it is: the collection file of Archidekt, Moxfield, ManaBox,
 * Dragon Shield / Sorted, Deckbox, TCGplayer, Delver Lens, Deckstats and others (columns by their NAME, any order, unknown ones
 * ignored), plain lines, one or several deck lists, and our own two exports. One bad line never stops the rest, and none is
 * dropped in silence: copies in the file = cards + deck cards + not recognised + left out (Read.balanced).
 */
final class CollectionReader {
    /** One line that is a card. binder: where the file says it lies ("" = nothing said). own / missing: only our own export says it. */
    record Row(CollectionState.Card card, int count, String binder, int line, int from, boolean commander) {}

    /** A line we could not read. kind: "unknown" | "token" | "count" | "empty". */
    record Problem(String file, int line, String text, int count, String kind, String reason, String name, Row rest) {}

    static final class DeckIn {
        String name = "", file = "";
        /** "check": compare with the list. "own": the file keeps its decks' copies apart from the binders (ManaBox). "exact": our own export. */
        String prior = "check";
        String linked = "";        // our own export: its My Decks file
        boolean fromList, open;    // came as a deck inside a collection file; our own export: may be broken down
        final List<Row> rows = new ArrayList<>();
        final List<CollectionState.Want> missing = new ArrayList<>();   // our own export only
        int size() { return rows.stream().mapToInt(Row::count).sum(); }
    }

    static final class Read {
        String app = "";                                       // "ManaBox" ..., for the page
        boolean ours;                                          // our own export: places are taken as written
        boolean listKnowsDecks;                                // the file has a column that names decks
        int cards;                                             // copies in the file(s)
        final List<Row> rows = new ArrayList<>();
        final List<DeckIn> decks = new ArrayList<>();
        final List<Problem> problems = new ArrayList<>();
        final Map<String, Integer> leftOut = new LinkedHashMap<>();   // "wish list \"Blight Curse Future\"" -> copies
        final Map<String, Integer> lists = new LinkedHashMap<>();     // lists that may be wish lists (ManaBox): the player is asked
        final Map<String, Integer> folderDecks = new LinkedHashMap<>();   // folders that look like a Commander deck
        final List<String> notes = new ArrayList<>();
        final Map<String, String> foreign = new LinkedHashMap<>();   // a name in another language -> the card its set and number name
        final List<JsonObject> files = new ArrayList<>();
        final Map<String, String> ids = new HashMap<>();
        int rowCards() { return rows.stream().mapToInt(Row::count).sum(); }
        int deckCards() { return decks.stream().mapToInt(DeckIn::size).sum(); }
        int bad() { return problems.stream().mapToInt(Problem::count).sum(); }
        int tokens() { return problems.stream().filter(p -> p.kind().equals("token")).mapToInt(Problem::count).sum(); }
        int out() { return leftOut.values().stream().mapToInt(x -> x).sum(); }
        boolean balanced() { return cards == rowCards() + deckCards() + bad() + out(); }
    }

    private final CollectionCards db;
    /** Reads a deck list: (name, text) -> DeckImport's lines [{line, ok, name, count, section}]; null = read it with our own few rules (tests). */
    BiFunction<String, String, JsonArray> deckImport;
    /** The player's answers: lists that count as owned ("*" = all), folders to take as decks. */
    Set<String> countLists = Set.of(), foldersAsDecks = Set.of();
    /** "" = find out, "deck", "collection": the player said what a text without columns is. */
    String as = "";
    Map<String, String> knownIds = Map.of();

    CollectionReader(CollectionCards db) { this.db = db; }

    // ------------------------------------------------------------------ files

    /** Bytes as text: UTF-8 with or without its mark, UTF-16 with or without, else Windows' own. */
    static String decode(byte[] b) {
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        int even = 0, odd = 0, n = Math.min(b.length, 2000);
        for (int i = 0; i < n; i++) if (b[i] == 0) { if (i % 2 == 0) even++; else odd++; }
        if (odd > n / 4) return new String(b, StandardCharsets.UTF_16LE);
        if (even > n / 4) return new String(b, StandardCharsets.UTF_16BE);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString();
        } catch (java.nio.charset.CharacterCodingException notUtf8) {
            return new String(b, java.nio.charset.Charset.forName("windows-1252"));
        }
    }

    void read(Read out, String file, String text) {
        text = text.replaceAll("[\\uFEFF\\u200B-\\u200D\\u2060]", "").replaceAll("[\\u00A0\\u2000-\\u200A\\u202F\\u205F\\u3000]", " ");
        int before = out.cards, rows = out.rows.size(), decks = out.decks.size(), bad = out.bad(), left = out.out();
        String kind;
        if (text.indexOf('\0') >= 0 || text.startsWith("PK\u0003\u0004") || text.startsWith("%PDF")) {
            kind = "unreadable";
            out.notes.add((file.isBlank() ? "That" : file) + " isn't a text or CSV file. In Excel, use Save as > CSV and take that file.");
        } else if (text.startsWith(OURS)) {
            kind = "collection";
            ourText(out, file, text);
        } else {
            Object[] head = header(text);
            if (head != null) kind = table(out, file, text, (char) head[0], (int) head[1]);
            else kind = plain(out, file, text);
        }
        JsonObject f = new JsonObject();
        f.addProperty("name", file);
        f.addProperty("kind", kind);
        f.addProperty("app", out.app);
        f.addProperty("cards", out.cards - before);
        f.addProperty("lines", out.rows.size() - rows);
        f.addProperty("decks", out.decks.size() - decks);
        f.addProperty("notRecognised", out.bad() - bad);
        f.addProperty("leftOut", out.out() - left);
        out.files.add(f);
    }

    // ------------------------------------------------------------------ tables

    /** What a column is, by its name without capitals, spaces and signs. */
    private static final Map<String, String> COLUMNS = new HashMap<>();
    static {
        for (String s : new String[] {"qty:quantity,count,qty,quantityx,amount,copies,quantityowned,numberofcopies,anzahl,menge", "foilqty:foilquantity,quantityfoil,foilqty,foilcount",
                "simple:simplename", "name:name,cardname,card,englishname", "code:setcode,editioncode,setabbreviation", "setname:setname,editionname", "set:set,edition,expansion,setid",
                "num:collectornumber,cardnumber,collectorsnumber,collectorno,number,collector,collectornum", "foil:foil,isfoil,finish,printing,premium,foilstatus",
                "cond:condition,cardcondition", "lang:language,lang,cardlanguage", "sid:scryfallid,scryfall", "id:id",
                "binder:bindername,foldername,listname,folder,binder", "type:bindertype,listtype", "board:board", "category:category,categories", "cmd:iscommander,commander",
                "misprint:misprint", "altered:altered,alter,alteredart", "signed:signed,issigned", "proxy:proxy,playtestcard", "artist proof:artistproof",
                "deck:deckname,deck", "version:version", "source:proliferatesource", "lock:deckstatus", "deckfile:deckfile", "missing:missing", "notes:cardnotes"}) {
            String[] p = s.split(":");
            for (String n : p[1].split(",")) COLUMNS.put(n, p[0]);
        }
    }

    private static String colKey(String h) { return h.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""); }

    /** The first line that names columns: {separator, index where the rows begin}, or null. */
    private Object[] header(String text) {
        int from = 0;
        for (int i = 0; i < 6 && from < text.length(); i++) {
            int end = text.indexOf('\n', from);
            if (end < 0) end = text.length();
            String l = text.substring(from, end);
            for (char sep : new char[] {'\t', ';', ',', '|'}) {
                if (l.indexOf(sep) < 0) continue;
                List<String> h = split(l.trim(), sep);
                java.util.Set<String> k = new java.util.HashSet<>();
                for (String c : h) { String t = COLUMNS.get(colKey(c)); if (t != null) k.add(t); }
                if ((k.contains("name") || k.contains("simple")) && k.size() >= 2) return new Object[] {sep, from};
            }
            from = end + 1;
        }
        return null;
    }

    private static List<String> split(String line, char sep) {
        List<List<String>> r = new ArrayList<>();
        rows(line, 0, sep, (l, c, raw) -> r.add(c));
        return r.isEmpty() ? List.of() : r.get(0);
    }

    interface RowTaker { void take(int line, List<String> cells, String raw); }

    /** The rows of a CSV text. A quote that is never closed within 3 lines is just a sign (it would swallow the rest of the file). */
    static void rows(String t, int from, char sep, RowTaker to) {
        int line = 1;
        for (int i = 0; i < from; i++) if (t.charAt(i) == '\n') line++;
        int i = from, n = t.length();
        while (i < n) {
            int start = i, first = line;
            List<String> cells = new ArrayList<>();
            boolean end = false;
            while (!end) {
                StringBuilder b = new StringBuilder();
                int q = i < n && t.charAt(i) == '"' ? close(t, i, sep) : -1;
                if (q > 0) {
                    for (int k = i + 1; k < q; k++) { char c = t.charAt(k); if (c == '"') k++; if (c == '\n') line++; b.append(c); }
                    i = q + 1;
                    while (i < n && t.charAt(i) == ' ') i++;
                } else {
                    while (i < n && t.charAt(i) != sep && t.charAt(i) != '\n' && t.charAt(i) != '\r') b.append(t.charAt(i++));
                }
                cells.add(b.toString().trim());
                if (i < n && t.charAt(i) == sep) { i++; continue; }
                if (i < n && t.charAt(i) == '\r') i++;
                if (i < n && t.charAt(i) == '\n') i++;
                end = true;
            }
            String raw = t.substring(start, Math.min(n, i)).trim();
            if (!raw.isEmpty()) to.take(first, cells, raw);
            line++;
        }
    }

    /** Where the quoted field that opens at i closes, or -1. */
    private static int close(String t, int i, char sep) {
        int breaks = 0;
        for (int k = i + 1; k < t.length(); k++) {
            char c = t.charAt(k);
            if (c == '\n' && ++breaks > 3) return -1;
            if (c != '"') continue;
            if (k + 1 < t.length() && t.charAt(k + 1) == '"') { k++; continue; }
            int e = k + 1;
            while (e < t.length() && t.charAt(e) == ' ') e++;
            return e >= t.length() || t.charAt(e) == sep || t.charAt(e) == '\n' || t.charAt(e) == '\r' ? k : -1;
        }
        return -1;
    }

    private String table(Read out, String file, String text, char sep, int from) {
        List<String> head = new ArrayList<>();
        Map<String, Integer> col = new HashMap<>();
        Map<String, DeckIn> decks = new LinkedHashMap<>();
        Map<String, List<Row>> folders = new LinkedHashMap<>();
        List<Row> mine = new ArrayList<>();
        boolean[] any = {false};
        rows(text, from, sep, (line, cells, raw) -> {
            if (head.isEmpty()) {
                head.addAll(cells);
                for (int i = 0; i < cells.size(); i++) { String k = COLUMNS.get(colKey(cells.get(i))); if (k != null) col.putIfAbsent(k, i); }
                String app = app(cells);
                out.app = out.app.isEmpty() || out.app.equals(app) ? app : "several programs";
                out.ours |= col.containsKey("source");
                List<String> aside = cells.stream().filter(c -> !c.isBlank() && !COLUMNS.containsKey(colKey(c))).toList();
                if (!aside.isEmpty() && !col.containsKey("source"))
                    out.notes.add("Columns we don't use were left aside: " + String.join(", ", aside.subList(0, Math.min(8, aside.size()))) + (aside.size() > 8 ? " and " + (aside.size() - 8) + " more" : "") + ".");
                return;
            }
            any[0] = true;
            row(out, file, line, cells, raw, col, head, decks, mine);
        });
        boolean deckFile = !col.containsKey("source") && (col.containsKey("category") || mine.stream().anyMatch(Row::commander)) && !col.containsKey("cond")
                || col.containsKey("cmd") && mine.stream().anyMatch(Row::commander) && mine.stream().mapToInt(Row::count).sum() <= 110;
        if (deckFile && !as.equals("collection") || as.equals("deck")) {   // one deck's own file (Archidekt: Quantity, Name, ..., Category)
            DeckIn d = new DeckIn();
            d.name = title(file);
            d.file = file;
            d.rows.addAll(mine);
            if (!mine.isEmpty()) out.decks.add(d);
            return "deck";
        }
        for (Row r : mine) if (!r.binder().isEmpty()) folders.computeIfAbsent(r.binder(), k -> new ArrayList<>()).add(r);
        if (!out.ours && !out.listKnowsDecks) folders.forEach((n, l) -> {
            if (!foldersAsDecks.contains(n)) {
                if (looksLikeDeck(l)) out.folderDecks.put(n, l.stream().mapToInt(Row::count).sum());
                return;
            }
            DeckIn d = deck(decks, n, "own");   // the folder's cards ARE the deck's cards
            for (Row r : l) d.rows.add(new Row(r.card(), r.count(), "", r.line(), 0, false));
            mine.removeAll(l);
        });
        out.rows.addAll(mine);
        out.decks.addAll(decks.values());
        if (!any[0]) out.notes.add((file.isBlank() ? "The list" : file) + " has column names but no cards.");
        return decks.isEmpty() ? "collection" : "collection and decks";
    }

    /** 90 to 105 cards, no card twice but basic lands. */
    private boolean looksLikeDeck(List<Row> l) {
        Map<String, Integer> n = new HashMap<>();
        int all = 0;
        for (Row r : l) { all += r.count(); if (!db.basic(r.card().name())) n.merge(r.card().name(), r.count(), Integer::sum); }
        return all >= 85 && all <= 105 && n.size() >= 50 && n.values().stream().filter(x -> x > 1).count() <= 2;
    }

    private static DeckIn deck(Map<String, DeckIn> decks, String name, String prior) {
        return decks.computeIfAbsent(name, k -> { DeckIn d = new DeckIn(); d.name = k; d.prior = prior; d.fromList = true; return d; });
    }

    private static String app(List<String> head) {
        java.util.Set<String> h = new java.util.HashSet<>();
        for (String s : head) h.add(colKey(s));
        if (h.contains("proliferatesource")) return "Nenuco";
        if (h.contains("manaboxid")) return "ManaBox";
        if (h.contains("listtype") && h.contains("listname")) return "Sorted";
        if (h.contains("foldername") && h.contains("tradequantity")) return "Dragon Shield";
        if (h.contains("printingid") || h.contains("deckscountbuilt") || h.contains("artistproof")) return "Deckbox";
        if (h.contains("tradelistcount")) return "Moxfield";
        if (h.contains("simplename") || h.contains("sku")) return "TCGplayer";
        if (h.contains("quantityx") || h.contains("collectorsnumber")) return "Delver Lens";
        if (h.contains("cardname") && h.contains("isfoil")) return "Deckstats";
        if (h.contains("multiverseid") || h.contains("editioncode") && h.contains("collectornumber")) return "Archidekt";
        return "";
    }

    private void row(Read out, String file, int line, List<String> cells, String raw, Map<String, Integer> col, List<String> head, Map<String, DeckIn> decks, List<Row> mine) {
        java.util.function.Function<String, String> g = k -> { Integer i = col.get(k); return i == null || i >= cells.size() ? "" : cells.get(i); };
        if (cells.stream().allMatch(String::isBlank)) return;
        if (cells.equals(head)) return;   // two exports pasted one after the other
        String name = g.apply("name").isBlank() ? g.apply("simple") : g.apply("name"), simple = g.apply("simple");
        int[] n = {count(g.apply("qty"), !col.containsKey("qty"))};
        int foils = col.containsKey("foilqty") ? Math.max(0, count(g.apply("foilqty"), false)) : 0;
        int missing = Math.max(0, count(g.apply("missing").isBlank() ? "0" : g.apply("missing"), false));
        if (n[0] < 0) {
            out.cards++;
            out.problems.add(new Problem(file, line, raw, 1, "count", g.apply("qty").isBlank() ? "This line says no number of copies." : "\"" + g.apply("qty") + "\" is not a number of copies.", db.name(name), null));
            return;
        }
        if (n[0] + foils == 0 && missing == 0) {
            String k = "lines with 0 copies";
            if (out.notes.stream().noneMatch(x -> x.contains(k))) out.notes.add("Some " + k + " were skipped: a file can list a card you don't own any more.");
            return;
        }
        out.cards += n[0] + foils;
        String type = g.apply("type").toLowerCase(Locale.ROOT), place = g.apply("binder");
        boolean deckRow = type.equals("deck");
        if (deckRow) out.listKnowsDecks = true;
        String wish = wishList(type, place, out.app);
        if (wish != null && !(countLists.contains("*") || countLists.contains(place))) {
            out.leftOut.merge(wish + (place.isBlank() ? "" : " \"" + place + "\""), n[0] + foils, Integer::sum);
            if (type.equals("list")) out.lists.merge(place, n[0] + foils, Integer::sum);
            return;
        }
        String board = g.apply("board").toLowerCase(Locale.ROOT), cat = g.apply("category");
        if (board.contains("maybe") || cat.toLowerCase(Locale.ROOT).matches("maybeboard.*|considering.*")) {
            out.leftOut.merge("maybeboard cards", n[0] + foils, Integer::sum);
            return;
        }
        String card = simple.isBlank() ? null : db.name(simple);
        if (card == null) card = db.name(name);
        Row rest = null;
        String finish = finish(g.apply("foil"), g.apply("cond"));
        String sid = uuid(g.apply("sid").isBlank() ? g.apply("id") : g.apply("sid"));
        String extra = notes(g, name);
        if (card == null && !sid.isEmpty() && knownIds.containsKey(sid)) card = knownIds.get(sid).split("\\|")[0];
        String set = g.apply("code"), setName = g.apply("setname"), num = g.apply("num");
        if (set.isBlank() && !g.apply("set").isBlank()) {   // "Edition" is a code in one program and a name in the next
            String s = g.apply("set");
            if (db.set(s) != null || !s.matches("[A-Za-z0-9_-]{2,6}") && setName.isBlank()) { if (db.set(s) != null) set = s; else setName = s; }
            else if (s.matches("[A-Za-z0-9_-]{2,6}") && !s.matches("\\d+") && setName.isBlank()) set = s;
        }
        if (card == null && !name.isBlank() && !token(name, set, setName) && foreign(name, g.apply("lang"))) card = byNumber(out, name, set, setName, num);
        if (card == null || token(name, set, setName)) {
            boolean tok = token(name, set, setName);
            rest = new Row(new CollectionState.Card("", set, num, finish, cond(g.apply("cond")), lang(g.apply("lang")), extra, false, sid), n[0] + foils, deckRow ? "" : place, line, 0, false);
            out.problems.add(new Problem(file, line, raw, n[0] + foils, name.isBlank() ? "empty" : tok ? "token" : "unknown", name.isBlank() ? "This line has no card name."
                    : tok ? "A token or an extra card: the collection keeps real cards only." : "No card is called \"" + name + "\".", name.isBlank() ? null : name, rest));
            return;
        }
        CollectionState.Card c;
        if (!g.apply("source").isBlank()) {   // our own export: exactly as it was
            c = new CollectionState.Card(card, set(set), num, finish, g.apply("cond"), g.apply("lang"), g.apply("notes"), !g.apply("version").equals("not sure"), set.isBlank() || num.isBlank() ? sid : "");
            if (!sid.isEmpty() && c.id().isEmpty()) out.ids.put(sid, card + "|" + c.set() + "|" + c.number());
        } else c = make(out, card, set, setName, num, sid, finish, cond(g.apply("cond")), lang(g.apply("lang")), extra);
        boolean cmd = !g.apply("cmd").isBlank() && !no(g.apply("cmd")) || cat.matches("(?i)commanders?");
        String deck = col.containsKey("source") ? g.apply("deck") : deckRow ? place.isBlank() ? "Deck" : place : "";
        int own = Math.max(0, SOURCE.indexOf(g.apply("source")));
        List<Row> to = mine;
        String binder = deckRow ? "" : place;
        if (!deck.isBlank()) {
            DeckIn d = deck(decks, deck, col.containsKey("source") ? "exact" : out.app.equals("ManaBox") ? "own" : "check");
            d.fromList = !col.containsKey("source");
            if (col.containsKey("source")) { d.open = g.apply("lock").equals("may be broken down"); d.linked = g.apply("deckfile"); }
            to = d.rows;
            if (missing > 0) d.missing.add(new CollectionState.Want(c, missing, cmd));
        }
        if (n[0] > 0) to.add(new Row(c, n[0], binder, line, own, cmd));
        if (foils > 0) to.add(new Row(new CollectionState.Card(c.name(), c.set(), c.number(), "foil", c.cond(), c.lang(), c.notes(), c.sure(), c.id()), foils, binder, line, own, cmd));
    }

    /** Not a name that has to be English: another language is said, or none is, or its letters aren't Latin ones. */
    private static boolean foreign(String name, String lang) {
        return lang.isBlank() || !lang(lang).isEmpty() || name.codePoints().anyMatch(c -> Character.isLetter(c) && Character.UnicodeScript.of(c) != Character.UnicodeScript.LATIN);
    }

    private static final String FOREIGN = "Names in another language, found by their set and number: ";

    /** fb-0374: a name in another language: the card by its set and number, and a word about it so the player can look it over. */
    private String byNumber(Read out, String typed, String set, String setName, String num) {
        String card = db.at(set, setName, num);
        if (card != null && out.foreign.put(typed, card) == null) {   // one note for all of them
            out.notes.removeIf(x -> x.startsWith(FOREIGN));
            String all = out.foreign.entrySet().stream().limit(12).map(e -> e.getKey() + " is " + e.getValue()).collect(java.util.stream.Collectors.joining("; "));
            out.notes.add(FOREIGN + all + (out.foreign.size() > 12 ? "; and " + (out.foreign.size() - 12) + " more" : "") + ".");
        }
        return card;
    }

    private String set(String code) { return code.isBlank() || db.set(code) == null ? code.toUpperCase(Locale.ROOT) : db.set(code).code; }

    private CollectionState.Card make(Read out, String name, String set, String setName, String num, String sid, String finish, String cond, String lang, String notes) {
        CollectionCards.Print p = db.print(name, set, setName, num, !sid.isEmpty());
        String known = sid.isEmpty() ? null : knownIds.getOrDefault(sid, out.ids.get(sid));
        if (known != null && known.startsWith(name + "|") && (p.set().isEmpty() || p.number().isEmpty())) {
            String[] k = known.split("\\|", -1);
            p = new CollectionCards.Print(k[1], k[2], true);
        }
        boolean full = !p.set().isEmpty() && !p.number().isEmpty();
        if (full && p.sure() && !sid.isEmpty()) out.ids.put(sid, name + "|" + p.set() + "|" + p.number());
        return new CollectionState.Card(name, p.set(), p.number(), finish, cond, lang, notes, p.sure() || !full && !sid.isEmpty(), full ? "" : sid);
    }

    /** What to call a list that isn't owned cards, or null. ManaBox's "list" may be one: the player can say it isn't. */
    private static String wishList(String type, String place, String app) {
        String p = place.toLowerCase(Locale.ROOT).trim();
        if (type.contains("wish") || type.contains("want") || p.matches("(my )?(wish ?-?list|wants?|want ?list|buy ?list|wunschliste)")) return "wish list";
        if (type.contains("trade")) return "trade list";
        return type.equals("list") ? "list" : null;
    }

    private boolean token(String name, String set, String setName) {
        if (setName.matches("(?i).*\\b(tokens|art series|minigames)$|extras: .*")) return true;
        if (set.matches("(?i)[TMA][A-Z0-9]{3,5}") && db.set(set) == null && db.set(set.substring(1)) != null) return true;
        return db.name(name) == null && name.matches("(?i).*\\b(token|emblem|checklist|art card)\\b.*|treasure|clue|food|blood|map|powerstone|incubator|junk|faerie rogue|the monarch|the initiative|city's blessing");
    }

    /** "4", "4x", "x4", "4.0", "1,204"; -1 = not a number of copies. none: the file has no such column = one per line. */
    static int count(String s, boolean none) {
        if (none) return 1;
        String t = s.trim().toLowerCase(Locale.ROOT).replaceAll("^=?\"|\"$", "").replaceFirst("^x\\s*", "").replaceFirst("\\s*x$", "").replaceFirst("[.,]0+$", "");
        if (t.matches("\\d{1,3}([.,]\\d{3})+")) t = t.replaceAll("[.,]", "");
        if (!t.matches("\\d{1,6}") || Integer.parseInt(t) > 100_000) return -1;
        return Integer.parseInt(t);
    }

    private static boolean no(String s) { return s.isBlank() || s.matches("(?i)\\s*(no|n|false|0|none|null|-)\\s*"); }

    private static String uuid(String s) { return s.trim().matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}") ? s.trim().toLowerCase(Locale.ROOT) : ""; }

    static String finish(String s, String cond) {
        String t = s.toLowerCase(Locale.ROOT).trim();
        if (t.contains("etch")) return "etched";
        if (no(t)) return cond.toLowerCase(Locale.ROOT).matches(".*\\b(foil|holofoil)$") ? "foil" : "";
        // own words count too ("Borderless nonfoil", "Finish not stated", "Showcase; foil unspecified"): foil only when the list says so
        t = t.replaceAll("\\b(non|not|no|without)[- _]*(a[- _]+)?(holo)?foil", " ").replaceAll("(holo)?foil\\s*(status\\s*)?(is\\s*)?(\\?|:?\\s*(unspecified|unknown|unclear|unconfirmed|not (stated|sure|known|given)))", " ");
        return t.matches("(?s).*(foil|foli|holo|premium|brillant|surge|rainbow|galaxy|textured).*") || t.matches("(yes|y|true|t|x|f|ja|j|oui|si|s\u00ED|sim|\\*f\\*|[1-9]\\d*)") ? "foil" : "";
    }

    /** One word for each condition, all of them kept apart (a round trip must not lose "excellent"). */
    static String cond(String s) {
        String t = s.toLowerCase(Locale.ROOT).replaceAll("\\b(foil|holofoil)\\b", "").replaceAll(".*\\((.+)\\).*", "$1").replaceAll("[^a-z]", "");
        return switch (t) {
            case "" -> "";
            case "m", "mint", "mt" -> "M";
            case "nm", "nearmint" -> "NM";
            case "ex", "excellent" -> "EX";
            case "gd", "good" -> "GD";
            case "lp", "sp", "lightplayed", "lightlyplayed", "slightlyplayed" -> "LP";
            case "mp", "moderatelyplayed", "moderateplayed" -> "MP";
            case "pl", "played" -> "PL";
            case "hp", "heavilyplayed", "heavyplayed" -> "HP";
            case "d", "dmg", "po", "poor", "damaged" -> "D";
            default -> s.trim();
        };
    }

    static String lang(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        return switch (t) {
            case "", "en", "eng", "english" -> "";   // English is the usual one and stays unsaid
            case "de", "german", "deutsch" -> "de";
            case "fr", "french" -> "fr";
            case "it", "italian" -> "it";
            case "es", "sp", "spanish" -> "es";
            case "pt", "portuguese", "portuguese (brazil)" -> "pt";
            case "ja", "jp", "japanese" -> "ja";
            case "ko", "kr", "korean" -> "ko";
            case "ru", "russian" -> "ru";
            case "zhs", "zh-cn", "zh", "cs", "chinese", "simplified chinese", "chinese simplified" -> "zhs";
            case "zht", "zh-tw", "ct", "traditional chinese", "chinese traditional" -> "zht";
            case "ph", "phyrexian" -> "ph";
            default -> t;
        };
    }

    private static String notes(java.util.function.Function<String, String> g, String name) {
        TreeSet<String> n = new TreeSet<>();
        for (String k : List.of("altered", "misprint", "proxy", "signed", "artist proof")) if (!no(g.apply(k))) n.add(k);
        return String.join(", ", n);
    }

    static String title(String file) { return file.replaceFirst(".*[/\\\\]", "").replaceFirst("(?i)\\.(csv|txt|tsv|dck|dec|dek|json)$", "").trim(); }

    // ------------------------------------------------------------------ plain lines and deck lists

    private static final Pattern COUNTED = Pattern.compile("^(?:[xX]\\s?)?(\\d{1,6})\\s*[xX]?\\s+(.+)$"), AFTER = Pattern.compile("^(.+?)\\s+\\(?[xX]\\s?(\\d{1,4})\\)?$"),
            SET = Pattern.compile("^(.*?)\\s*[(\\[]([A-Za-z0-9_]{2,6})[)\\]](?:\\s*#?(\\S+))?$"), LEAD = Pattern.compile("^\\[([A-Za-z0-9]{2,6})(?:[#:]([^\\]]*))?\\]\\s+(.+)$"),
            HEAD = Pattern.compile("^(?:/+\\s*)?\\[?(commanders?|companion|deck|main|mainboard|maindeck|main deck|sideboard|maybeboard|considering|metadata|about|partners?|oathbreaker)\\]?\\s*:?\\s*(?:\\(\\d+\\))?$", Pattern.CASE_INSENSITIVE),
            GROUP = Pattern.compile("^(?:/+\\s*)?[A-Za-z][A-Za-z0-9 &/,'+-]{0,40}?\\s*\\(\\d{1,4}\\):?$|^(?://|#).*|^[-=_*~]{2,}$|^(?i)(creatures?|lands?|instants?|sorcer(y|ies)|artifacts?|enchantments?|planeswalkers?|battles?):?$|^(?i)(https?://|www\\.)\\S*$|^SB:\\s*$");

    /** One plain line as count, name, set, number, finish; null = no card on it. */
    record Plain(int count, String name, String set, String number, String finish, boolean commander) {}

    Plain line(String raw) {
        String l = raw.trim().replaceFirst("^[-*\\u2022\\u00B7]\\s+", "").replaceFirst("^SB:\\s*", "");
        if (l.isEmpty()) return null;
        int n = 1;
        Matcher c = COUNTED.matcher(l), a = AFTER.matcher(l);
        if (c.matches() && !(c.group(1).length() == 4 && db.name(l) != null)) { n = Integer.parseInt(c.group(1)); l = c.group(2); }
        else if (a.matches()) { n = Integer.parseInt(a.group(2)); l = a.group(1); }
        boolean cmd = l.contains("*CMDR*") || l.matches("(?i).*\\[(?:[^\\]]*,)?\\s*commanders?(?:\\{[^}]*\\})*\\s*(?:,[^\\]]*)?\\].*");
        String finish = l.matches("(?i).*\\*E(TCHED)?\\*.*|.*\\*F-Etch\\*.*") ? "etched" : l.matches("(?i).*(\\*F(OIL)?\\*|\\(foil\\)|\\bfoil$).*") && db.name(l) == null ? "foil" : "";
        l = l.replaceAll("\\*[A-Za-z][A-Za-z-]*\\*", "").replaceAll("\\^[^^]*\\^", "").replaceAll("(?i)\\s*\\(foil\\)", "").replaceAll("(?<![)\\]])\\s+#.*$|\\s+#(?!\\d+[a-z]?\\s*$).*$", "")   // a comment, not the number in "(CLB) #47"
                .replaceFirst("\\s+(?:[$\\u20AC\\u00A3]\\s?\\d+(?:[.,]\\d{1,2})?|\\d+[.,]\\d{2}\\s?[$\\u20AC\\u00A3])$", "").trim();
        if (db.name(l) == null) l = l.replaceAll("\\s*\\[[^\\]]*[a-z ][^\\]]*\\]\\s*$", "").trim();   // Archidekt's [Category]
        if (finish.equals("foil") && db.name(l) == null) l = l.replaceFirst("(?i)\\s+foil$", "");
        String set = "", num = "";
        if (l.indexOf('|') > 0) {   // Forge: Sol Ring|C21|[263]
            String[] p = l.split("\\|");
            if (p[0].endsWith("+")) { finish = "foil"; p[0] = p[0].substring(0, p[0].length() - 1); }
            if (p.length > 2 && p[2].startsWith("[")) num = p[2].replaceAll("[\\[\\]]", "");
            return new Plain(n, p[0].trim(), p.length > 1 && !p[1].startsWith("[") ? p[1].trim() : "", num, finish, cmd);
        }
        Matcher lead = LEAD.matcher(l), m = SET.matcher(l);
        if (lead.matches()) return new Plain(n, lead.group(3).trim(), lead.group(1), lead.group(2) == null ? "" : lead.group(2), finish, cmd);
        if (m.matches() && !m.group(1).isBlank() && (db.set(m.group(2)) != null || db.name(l) == null)) {
            l = m.group(1).trim();
            set = m.group(2);
            num = m.group(3) == null ? "" : m.group(3);
        }
        return new Plain(n, l.trim(), set, num, finish, cmd);
    }

    private String plain(Read out, String file, String text) {
        List<String[]> parts = new ArrayList<>();   // {name, text, line number of its first line}
        boolean deck = as.equals("deck") || !as.equals("collection") && isDeck(text);
        if (deck) splitDecks(file, text, parts); else parts.add(new String[] {title(file), text, "0"});
        for (String[] p : parts) if (deck) deckList(out, file, p[0], p[1], Integer.parseInt(p[2])); else lines(out, file, p[1]);
        return deck ? parts.size() == 1 ? "deck" : "decks" : "collection";
    }

    private boolean isDeck(String text) {
        boolean cards = false;
        int all = 0, rows = 0, twice = 0;
        for (String raw : text.split("\\R")) {
            String l = raw.trim();
            if (HEAD.matcher(l).matches() || l.contains("*CMDR*") || l.startsWith("<Cards") || l.matches("(?i).*\\[commander\\{top\\}.*")) return true;
            if (l.isEmpty() || GROUP.matcher(l).matches()) continue;
            Plain p = line(l);
            if (p == null) continue;
            rows++;
            all += p.count();
            if (p.count() > 1 && !db.basic(p.name())) twice++;
        }
        return all >= 98 && all <= 101 && rows >= 55 && twice == 0;   // exactly a Commander deck
    }

    /** Several decks pasted one after the other: a new one begins at a second "Commander" (or [metadata], About), or at "// Deck: name". */
    private void splitDecks(String file, String text, List<String[]> out) {
        String[] l = text.split("\\R", -1);
        List<int[]> starts = new ArrayList<>();
        List<String> names = new ArrayList<>();
        boolean main = true;
        int cards = 0;
        String name = null;
        int nameAt = -1;
        for (int i = 0; i < l.length; i++) {
            String t = l[i].trim();
            Matcher named = Pattern.compile("(?i)^(?:/+|#+)\\s*(?:deck|name)\\s*[:=]\\s*(.+)$").matcher(t);
            Matcher h = HEAD.matcher(t);
            String w = h.matches() ? h.group(1).toLowerCase(Locale.ROOT) : "";
            boolean begin = named.matches() || w.equals("metadata") || w.equals("about") || w.startsWith("commander") && (cards == 0 || cards >= 40);
            if (begin && (starts.isEmpty() || cards > 0)) {
                starts.add(new int[] {nameAt >= 0 ? nameAt : i});
                names.add(named.matches() ? named.group(1).trim() : name);
                cards = 0;
            } else if (t.matches("(?i)name\\s*=?\\s+?.+|name=.+") && cards == 0 && !names.isEmpty() && db.name(t) == null) names.set(names.size() - 1, t.replaceFirst("(?i)^name\\s*=?\\s*", ""));
            name = null;
            nameAt = -1;
            if (t.isEmpty() || h.matches() || named.matches() || GROUP.matcher(t).matches() || t.contains("=")) continue;
            Plain p = line(t);
            // "My Goblins" on a line of its own above a Commander heading is that deck's name
            if (p != null && !t.matches("(?i)(x\\s?)?\\d+x?\\s.*") && !t.startsWith("<") && db.name(p.name()) == null) { name = t; nameAt = i; } else if (p != null) cards += p.count();
        }
        if (starts.isEmpty()) starts.add(new int[] {0}); else starts.get(0)[0] = 0;
        while (names.size() < starts.size()) names.add(null);
        for (int k = 0; k < starts.size(); k++) {
            int a = starts.get(k)[0], b = k + 1 < starts.size() ? starts.get(k + 1)[0] : l.length;
            String base = title(file).isEmpty() ? "Pasted deck" : title(file), n = names.get(k);
            out.add(new String[] {n != null && !n.isBlank() ? n : starts.size() == 1 ? base : base + " " + (k + 1), String.join("\n", java.util.Arrays.asList(l).subList(a, b)), "" + a});
        }
    }

    private void lines(Read out, String file, String text) {
        String[] all = text.split("\\R", -1);
        for (int i = 0; i < all.length; i++) {
            String l = all[i].trim();
            if (l.isEmpty() || GROUP.matcher(l).matches() && db.name(l) == null || HEAD.matcher(l).matches()) continue;
            if (l.indexOf('\t') > 0) l = tabs(l);
            Plain p = line(l);
            if (p == null) continue;
            take(out, file, i + 1, all[i].trim(), p, out.rows, false);
        }
    }

    /** Columns without names from a spreadsheet: number, name, set in the order they come. */
    private String tabs(String l) {
        String n = "", name = "", set = "", num = "";
        for (String c : l.split("\\t")) {
            String t = c.trim();
            if (t.isEmpty()) continue;
            if (name.isEmpty() && n.isEmpty() && t.matches("(?i)x?\\d{1,5}x?")) n = t.replaceAll("(?i)x", "");
            else if (name.isEmpty()) name = t;
            else if (n.isEmpty() && t.matches("\\d{1,4}")) n = t;
            else if (set.isEmpty() && db.set(t) != null) set = db.set(t).code;
            else if (num.isEmpty() && !set.isEmpty() && t.matches("\\d{1,4}[a-z]?")) num = t;
        }
        return (n.isEmpty() ? "1" : n) + " " + name + (set.isEmpty() ? "" : " (" + set + ") " + num);
    }

    private void take(Read out, String file, int line, String raw, Plain p, List<Row> to, boolean commander) {
        out.cards += p.count();
        String card = db.name(p.name());
        if (card == null && !token(p.name(), p.set(), "")) card = byNumber(out, p.name(), p.set(), "", p.number());
        if (card == null) {
            Row rest = new Row(new CollectionState.Card("", p.set(), p.number(), p.finish(), "", "", "", false, ""), p.count(), "", line, 0, false);
            boolean tok = p.name().matches("(?i).*\\btoken\\b.*");
            out.problems.add(new Problem(file, line, raw, p.count(), tok ? "token" : "unknown", tok ? "A token: the collection keeps real cards only." : "No card is called \"" + p.name() + "\".", p.name(), rest));
            return;
        }
        if (p.count() > 0) to.add(new Row(make(out, card, p.set(), "", p.number(), "", p.finish(), "", "", ""), p.count(), "", line, 0, commander));
    }

    /** One deck list; DeckImport says which lines are the deck, our own line reader adds the version it names. */
    private void deckList(Read out, String file, String name, String text, int offset) {
        DeckIn d = new DeckIn();
        d.name = name;
        d.file = file;
        String[] l = text.split("\\R", -1);
        Map<Integer, String> section = new HashMap<>();
        if (deckImport != null) {
            for (JsonElement e : deckImport.apply(name, text)) {
                JsonObject o = e.getAsJsonObject();
                section.put(o.get("line").getAsInt(), !o.has("section") ? o.get("ok").getAsBoolean() ? "main" : "?" : o.has("companion") ? "main" : o.get("section").getAsString());
            }
        } else {
            String now = "main";
            for (int i = 0; i < l.length; i++) {
                Matcher h = HEAD.matcher(l[i].trim());
                if (h.matches()) { String w = h.group(1).toLowerCase(Locale.ROOT); now = w.startsWith("commander") ? "commander" : w.startsWith("side") ? "sideboard" : w.startsWith("maybe") || w.startsWith("consider") || w.equals("metadata") || w.equals("about") ? "out" : "main"; continue; }
                if (!l[i].isBlank() && !GROUP.matcher(l[i].trim()).matches() && !now.equals("out")) section.put(i + 1, now);
            }
        }
        int main = 0;
        for (var e : section.entrySet()) if (!e.getValue().equals("sideboard")) { Plain p = parse(l[e.getKey() - 1]); if (p != null) main += p.count(); }
        boolean commander = main >= 80 || section.containsValue("commander");
        boolean outside = false;
        for (int i = 0; i < l.length; i++) {
            String raw = l[i].trim(), sec = section.get(i + 1);
            if (HEAD.matcher(raw).matches()) { outside = true; continue; }
            if (sec == null) {   // not a card of the deck: a maybeboard line is counted, a heading is not
                Plain p = outside && !raw.isEmpty() && !GROUP.matcher(raw).matches() && !raw.contains("=") ? parse(raw) : null;
                if (p != null && db.name(p.name()) != null) { out.cards += p.count(); out.leftOut.merge("cards outside the deck (maybeboard, tokens)", p.count(), Integer::sum); }
                continue;
            }
            Plain p = parse(raw);
            if (p == null) continue;
            if (sec.equals("sideboard") && commander) {
                out.cards += p.count();
                out.leftOut.merge("sideboard cards", p.count(), Integer::sum);
                continue;
            }
            take(out, file, offset + i + 1, raw, p, d.rows, sec.equals("commander") || p.commander());
        }
        if (d.size() > 0) out.decks.add(d);
        else out.notes.add("No cards found in " + (name.isBlank() ? "the deck list" : "\"" + name + "\"") + ".");
    }

    private Plain parse(String raw) {
        if (raw.trim().startsWith("<")) {   // MTGO's .dek
            Matcher q = Pattern.compile("\\bQuantity=\"(\\d+)\"").matcher(raw), n = Pattern.compile("\\bName=\"([^\"]*)\"").matcher(raw);
            return q.find() && n.find() ? new Plain(Integer.parseInt(q.group(1)), n.group(1).replace("&apos;", "'").replace("&quot;", "\"").replace("&amp;", "&"), "", "", "", false) : null;
        }
        return line(raw.indexOf('\t') > 0 ? tabs(raw.trim()) : raw);
    }

    // ------------------------------------------------------------------ our own export

    static final String OURS = "# Proliferate collection";
    /** CollectionState.LIST, HAND, DECK in our files. */
    private static final List<String> SOURCE = List.of("list", "added", "own");

    static String csv(CollectionState s, CollectionCards db) {
        StringBuilder b = new StringBuilder("Quantity,Name,Set Code,Set Name,Collector Number,Foil,Condition,Language,Scryfall ID,Card Notes,Version,Binder,Deck,Deck Status,Deck File,Commander,Missing,Proliferate Source\r\n");
        Map<String, String> ids = new HashMap<>();
        s.ids.forEach((id, k) -> ids.put(k, id));
        each(s, (p, n, d, cmd, miss) -> {
            CollectionState.Card c = p.card();
            String[] f = {"" + n, c.name(), db.outCode(c.set()), db.setName(c.set()), c.number(), c.finish(), c.cond(), c.lang(), c.id().isEmpty() ? ids.getOrDefault(c.name() + "|" + c.set() + "|" + c.number(), "") : c.id(), c.notes(),
                    c.sure() ? "" : "not sure", p.binder(), d == null ? "" : d.name, d == null ? "" : d.locked ? "locked" : "may be broken down", d == null ? "" : d.file, cmd ? "yes" : "", miss == 0 ? "" : "" + miss, SOURCE.get(p.from())};
            for (int i = 0; i < f.length; i++) b.append(i == 0 ? "" : ",").append(f[i].matches("(?s).*[,\"\\r\\n].*|\\s.*|.*\\s") ? "\"" + f[i].replace("\"", "\"\"") + "\"" : f[i]);
            b.append("\r\n");
        });
        return b.toString();
    }

    private interface Each { void take(CollectionState.Pile p, int n, CollectionState.Deck d, boolean commander, int missing); }

    /** Every pile, binders first, then deck by deck with what the deck lacks. */
    private static void each(CollectionState s, Each to) {
        List<Map.Entry<CollectionState.Pile, Integer>> free = s.piles(p -> p.deck() == 0);
        free.sort(java.util.Comparator.comparing((Map.Entry<CollectionState.Pile, Integer> e) -> e.getKey().binder()).thenComparing(e -> e.getKey().card().name()));
        for (var e : free) to.take(e.getKey(), e.getValue(), null, false, 0);
        for (CollectionState.Deck d : s.decks.values()) {
            Set<String> cmd = new java.util.HashSet<>();
            for (CollectionState.Want w : d.wants) if (w.commander()) cmd.add(w.card().name());
            for (var e : s.held(d)) to.take(e.getKey(), e.getValue(), d, cmd.contains(e.getKey().card().name()), 0);
            s.missing(d).forEach((name, n) -> {
                for (CollectionState.Want w : d.wants) if (w.card().name().equals(name)) { to.take(new CollectionState.Pile(w.card(), "", d.id, 0), 0, d, w.commander(), n); break; }
            });
        }
    }

    /** The same as text other programs read too: "3 Sol Ring (CMR) 472 *F*"; what they can't use stands after a #. */
    static String text(CollectionState s, CollectionCards db) {
        StringBuilder b = new StringBuilder(OURS + "\r\n");
        String[] place = {null};
        each(s, (p, n, d, cmd, miss) -> {
            CollectionState.Card c = p.card();
            String at = d == null ? "# Binder: " + p.binder() : "# Deck: " + d.name + " | " + (d.locked ? "locked" : "may be broken down") + " | " + d.file;
            if (!at.equals(place[0])) { b.append("\r\n").append(at).append("\r\n"); place[0] = at; }
            StringBuilder x = new StringBuilder();
            if (!c.cond().isEmpty()) x.append("; condition=").append(c.cond());
            if (!c.lang().isEmpty()) x.append("; language=").append(c.lang());
            if (!c.notes().isEmpty()) x.append("; notes=").append(c.notes());
            if (!c.sure()) x.append("; version not sure");
            if (!c.id().isEmpty()) x.append("; id=").append(c.id());
            if (d != null && !p.binder().isEmpty()) x.append("; binder=").append(p.binder());
            if (cmd) x.append("; commander");
            if (p.from() > 0) x.append("; ").append(SOURCE.get(p.from()));
            if (miss > 0) x.append("; missing");
            b.append(miss > 0 ? "# " : "").append(miss > 0 ? miss : n).append(' ').append(c.name());
            if (!c.set().isEmpty()) b.append(" (").append(db.outCode(c.set())).append(')');
            if (!c.number().isEmpty()) b.append(c.set().isEmpty() ? " () " : " ").append(c.number().replace(' ', '_'));
            b.append(c.finish().equals("foil") ? " *F*" : c.finish().equals("etched") ? " *E*" : "");
            if (x.length() > 0) b.append(" #").append(x.substring(1));
            b.append("\r\n");
        });
        return b.toString();
    }

    private void ourText(Read out, String file, String text) {
        out.ours = true;
        out.app = "Nenuco";
        Map<String, DeckIn> decks = new LinkedHashMap<>();
        DeckIn deck = null;
        String binder = "";
        String[] all = text.split("\\R");
        for (int i = 1; i < all.length; i++) {
            String l = all[i];
            if (l.isBlank()) continue;
            if (l.startsWith("# Binder: ") || l.equals("# Binder:")) { deck = null; binder = l.length() < 10 ? "" : l.substring(10); continue; }
            if (l.startsWith("# Deck: ")) {
                String[] p = l.substring(8).split(" \\| ", -1);
                deck = deck(decks, p[0], "exact");
                deck.fromList = false;
                deck.open = p.length > 1 && p[1].trim().equals("may be broken down");
                deck.linked = p.length > 2 ? p[2].trim() : "";
                continue;
            }
            String x = "";
            int cut = l.indexOf(" # ", 2);
            if (cut > 0) { x = l.substring(cut + 3); l = l.substring(0, cut); }
            String finish = l.endsWith(" *F*") ? "foil" : l.endsWith(" *E*") ? "etched" : "";
            if (!finish.isEmpty()) l = l.substring(0, l.length() - 4);
            boolean miss = l.startsWith("# ");
            Matcher m = Pattern.compile("(\\d+) (.+)").matcher(miss ? l.substring(2) : l);
            if (!m.matches()) { out.cards++; out.problems.add(new Problem(file, i + 1, all[i], 1, "unknown", "This line isn't a card.", null, null)); continue; }
            int n = Integer.parseInt(m.group(1));
            String name = m.group(2), set = "", num = "";
            Matcher v = Pattern.compile("^(.+) \\(([A-Za-z0-9_-]*)\\)(?: (\\S+))?$").matcher(name);
            if (v.matches()) { name = v.group(1); set = set(v.group(2)); num = v.group(3) == null ? "" : v.group(3).replace('_', ' '); }
            Map<String, String> o = new HashMap<>();
            for (String f : x.split("; ")) { int q = f.indexOf('='); o.put(q < 0 ? f.trim() : f.substring(0, q).trim(), q < 0 ? "" : f.substring(q + 1)); }
            String card = db.name(name);
            if (card == null) { if (!miss) { out.cards += n; out.problems.add(new Problem(file, i + 1, all[i], n, "unknown", "No card is called \"" + name + "\".", name, null)); } continue; }
            CollectionState.Card c = new CollectionState.Card(card, set, num, finish, o.getOrDefault("condition", ""), o.getOrDefault("language", ""), o.getOrDefault("notes", ""), !o.containsKey("version not sure"), o.getOrDefault("id", ""));
            if (miss) { if (deck != null) deck.missing.add(new CollectionState.Want(c, n, o.containsKey("commander"))); continue; }
            out.cards += n;
            (deck == null ? out.rows : deck.rows).add(new Row(c, n, deck == null ? binder : o.getOrDefault("binder", ""), i + 1, o.containsKey("own") ? 2 : o.containsKey("added") ? 1 : 0, o.containsKey("commander")));
        }
        out.decks.addAll(decks.values());
    }
}
