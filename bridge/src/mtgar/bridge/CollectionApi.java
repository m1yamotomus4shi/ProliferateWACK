// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * My Collection: the server calls (docs/APP-API.md "My Collection"). call(route, request) does the work and needs no server and no
 * Forge, so the tests use it as the page does; api() is the thin layer for HTTP.
 */
final class CollectionApi {
    private final File myDecks;
    private volatile CollectionStore store;
    private final Supplier<CollectionCards> cards;
    /** A list as DeckImport reads it, and a deck of the player's or a precon as text; replaced in tests without Forge. */
    java.util.function.BiFunction<String, String, JsonArray> deckImport = (name, text) -> DeckImport.parse(name, text, true).lines();
    interface DeckText { String get(String file, String precon) throws IOException; }
    DeckText deckText = this::textOf;
    /** What a card is and what it costs, for the filters; made-up in tests without Forge. */
    java.util.function.Function<String, CollectionFind.Facts> facts = CollectionFind::forge;
    java.util.function.Function<String, Double> price = CollectionFind::usd;
    /** The same deck on paper and in the app, how much of it is owned, how it plays. */
    final CollectionDecks same;

    CollectionApi(File myDecks, Path dir, Supplier<CollectionCards> cards) {
        this.myDecks = myDecks;
        this.cards = cards;
        same = new CollectionDecks(myDecks, (name, file) -> wants(name, deckText.get(file, "")));
        setDir(dir);
    }

    /** dir = the app's data folder (records.json lies there); null = keep nothing. */
    void setDir(Path dir) { store = new CollectionStore(dir == null ? null : dir.resolve("collection")); }

    /** The collection as it is, only to be read (Deck Builder). */
    CollectionState now() throws IOException { return store.state(); }

    JsonObject api(HttpCall ex, String path, String method) throws IOException {
        if (!LiveGame.forgeReady()) return AppServer.error("the card database is still loading; try again in a few seconds");
        String route = path.length() <= 16 ? "" : path.substring(16);   // after "/api/collection/"
        JsonObject req = new JsonObject();
        if (method.equals("POST")) {
            String body = new String(IoCompat.readAll(ex.getRequestBody()), StandardCharsets.UTF_8);
            try {
                if (!body.isBlank()) req = JsonParser.parseString(body).getAsJsonObject();
            } catch (RuntimeException e) {
                return AppServer.error("the body is not valid JSON");
            }
        } else {
            if (!READS.contains(route)) return AppServer.error("this call needs POST");
            for (String k : List.of("name", "q", "place", "deck", "sort", "offset", "limit", "format", "last", "dir", "group", "f", "facets", "only", "file", "precon")) { String v = AppServer.query(ex, k); if (v != null && !v.isEmpty()) req.addProperty(k, v); }
        }
        return call(route, req);
    }

    private static final Set<String> READS = Set.of("", "have", "about", "names", "card", "cards", "decks", "deck", "problems", "export", "undo", "backups");

    /** null = no such call. */
    JsonObject call(String route, JsonObject q) {
        try {
            JsonObject out = switch (route) {
                case "" -> summary();
                case "preview" -> importLists(q, false);
                case "import" -> importLists(q, true);
                case "names" -> names(str(q, "q"));
                case "card" -> card(str(q, "name"));
                case "cards" -> list(q);
                case "decks" -> decks();
                case "have" -> { JsonObject o = same.all(store.state(), cards.get()); o.addProperty("any", !store.state().cards.isEmpty()); yield o; }
                case "about" -> about(q);
                case "deck" -> deck(find(store.state(), q), true);
                case "problems" -> problems(q);
                case "export" -> export(str(q, "format"));
                case "empty" -> empty(q);
                case "undo" -> q.has("confirm") ? undo(q) : store.undoInfo(!q.has("last"));
                case "backups" -> backups();
                case "restore" -> done(store.restore(str(q, "name")), "Your collection is as it was then.");
                case "deck/own" -> own(q);
                case "deck/answer" -> answer(q);
                case "deck/lock" -> lock(q);
                case "deck/update" -> update(q);
                case "deck/fill" -> fillUp(q);
                case "deck/release" -> release(q);
                case "add" -> add(q);
                case "remove" -> remove(q);
                case "move" -> move(q);
                case "group" -> group(q);
                case "group/rename" -> renameGroup(q);
                case "problems/fix" -> fix(q);
                case "problems/dismiss" -> dismiss(q);
                default -> null;
            };
            if (out != null && !out.has("ok")) out.addProperty("ok", true);
            return out;
        } catch (Say | IllegalArgumentException e) {
            return AppServer.error(e.getMessage());
        } catch (IOException e) {
            return AppServer.error(Notices.blocked(e, myDecks.toPath().toAbsolutePath()) ? Notices.words(e, myDecks) : e.getMessage() == null ? "Not saved. Nothing was changed." : e.getMessage());
        } catch (IllegalStateException e) {   // check() found something: the change was not made
            System.err.println("Collection: " + route + ": " + e);
            return AppServer.error("Something went wrong there, so nothing was changed.");
        }
    }

    /** A plain sentence for the player; the change is not made. */
    private static final class Say extends RuntimeException {
        private static final long serialVersionUID = 1L;
        Say(String text) { super(text, null, false, false); }
    }

    static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }
    private static boolean yes(JsonObject o, String k) { return str(o, k).equals("true"); }
    private static int num(JsonObject o, String k, int none) {
        if (str(o, k).isEmpty()) return none;
        if (!str(o, k).matches("\\d{1,6}")) throw new Say("\"" + str(o, k) + "\" is not a number.");
        return Integer.parseInt(str(o, k));
    }

    // ------------------------------------------------------------------ what is there

    private volatile boolean warm;
    private JsonObject summary() throws IOException {
        CollectionState s = store.state();
        if (!warm && LiveGame.forgeReady() && !s.cards.isEmpty()) {   // the first look at every card's rules takes a second or two: begin while the page draws
            warm = true;
            Thread t = new Thread(() -> { for (String n : s.cards.keySet()) facts.apply(n); }, "collection-facts");
            t.setDaemon(true);
            t.start();
        }
        JsonObject o = new JsonObject();
        totals(s, o);
        o.addProperty("names", s.cards.size());
        o.addProperty("notSure", s.total(p -> !p.card().sure()));
        o.addProperty("ownedDecks", s.decks.size());
        o.addProperty("questions", s.decks.values().stream().filter(d -> d.how.equals("ask")).count());
        o.addProperty("notRecognised", s.problems.stream().filter(p -> !str(p, "kind").equals("token")).mapToInt(p -> p.get("count").getAsInt()).sum());
        o.addProperty("tokens", s.problems.stream().filter(p -> str(p, "kind").equals("token")).mapToInt(p -> p.get("count").getAsInt()).sum());
        o.addProperty("addedByHand", s.total(p -> p.from() == CollectionState.HAND));
        TreeMap<String, Integer> b = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (var e : s.piles(p -> p.deck() == 0)) b.merge(e.getKey().binder(), e.getValue(), Integer::sum);
        JsonArray binders = new JsonArray();
        b.forEach((n, c) -> { JsonObject x = new JsonObject(); x.addProperty("name", n); x.addProperty("cards", c); binders.add(x); });
        o.add("binders", binders);
        JsonArray imports = new JsonArray();
        for (int i = s.imports.size() - 1; i >= 0; i--) { JsonObject x = s.imports.get(i).deepCopy(); x.remove("print"); imports.add(x); }
        o.add("imports", imports);
        o.add("undoImport", store.undoInfo(true));
        o.add("undoLast", store.undoInfo(false));
        if (store.notice != null) o.addProperty("notice", store.notice);
        o.addProperty("text", s.cards.isEmpty() ? "Free. No account, no limit. Your cards stay on this computer." : CollectionImport.cards(s.total(p -> true)) + ": " + CollectionImport.fmt(s.total(p -> p.deck() == 0)) + " free, "
                + CollectionImport.fmt(s.total(p -> p.deck() != 0)) + " in " + s.decks.size() + (s.decks.size() == 1 ? " deck." : " decks."));
        return o;
    }

    private static void totals(CollectionState s, JsonObject o) {
        o.addProperty("owned", s.total(p -> true));
        o.addProperty("free", s.total(p -> p.deck() == 0));
        o.addProperty("inDecks", s.total(p -> p.deck() != 0));
    }

    private JsonObject done(CollectionState s, String text) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("saved", true);
        totals(s, o);
        o.addProperty("text", text);
        return o;
    }

    /** One card in words: "You own 7. In decks: 5 (Atraxa 1, Krenko 4). Free: 2." and every pile of it. */
    private JsonObject card(String raw) throws IOException {
        CollectionState s = store.state();
        String name = s.cards.containsKey(raw) ? raw : cards.get().name(raw);
        if (name == null) throw new Say("No card is called \"" + raw + "\".");
        JsonObject o = line(s, name);
        JsonArray at = new JsonArray();
        for (var e : s.cards.getOrDefault(name, Map.of()).entrySet()) {
            CollectionState.Pile p = e.getKey();
            JsonObject x = print(p.card());
            x.addProperty("count", e.getValue());
            x.addProperty("binder", p.binder());
            if (p.deck() != 0) { x.addProperty("deck", p.deck()); x.addProperty("deckName", s.decks.get(p.deck()).name); x.addProperty("locked", s.decks.get(p.deck()).locked); }
            at.add(x);
        }
        o.add("places", at);
        JsonArray lack = new JsonArray();
        for (CollectionState.Deck d : s.decks.values()) {
            int n = s.missing(d).getOrDefault(name, 0);
            if (n > 0) { JsonObject x = new JsonObject(); x.addProperty("deck", d.id); x.addProperty("deckName", d.name); x.addProperty("count", n); lack.add(x); }
        }
        o.add("missingIn", lack);
        return o;
    }

    private JsonObject line(CollectionState s, String name) {
        JsonObject o = new JsonObject();
        int all = s.owned(name), free = s.free(name), open = 0;
        LinkedHashMap<String, Integer> in = new LinkedHashMap<>();
        for (var e : s.cards.getOrDefault(name, Map.of()).entrySet()) if (e.getKey().deck() != 0) {
            CollectionState.Deck d = s.decks.get(e.getKey().deck());
            in.merge(d.name, e.getValue(), Integer::sum);
            if (!d.locked) open += e.getValue();
        }
        o.addProperty("name", name);
        o.addProperty("owned", all);
        o.addProperty("free", free);
        o.addProperty("inDecks", all - free);
        o.addProperty("inOpenDecks", open);   // in decks that may be broken down
        JsonArray decks = new JsonArray();
        in.forEach((d, n) -> { JsonObject x = new JsonObject(); x.addProperty("name", d); x.addProperty("count", n); decks.add(x); });
        o.add("decks", decks);
        StringBuilder t = new StringBuilder(all == 0 ? "You don't own this card." : "You own " + all + ".");
        if (!in.isEmpty()) {
            t.append(" In decks: ").append(all - free).append(" (");
            in.forEach((d, n) -> t.append(t.charAt(t.length() - 1) == '(' ? "" : ", ").append(d).append(' ').append(n));
            t.append(").");
        }
        if (all > 0) t.append(" Free: ").append(free).append('.');
        o.addProperty("text", t.toString());
        return o;
    }

    private JsonObject print(CollectionState.Card c) {
        JsonObject x = new JsonObject();
        CollectionCards db = cards.get();
        x.addProperty("set", c.set());
        if (!c.set().isEmpty()) { x.addProperty("setName", db.setName(c.set())); x.addProperty("scryfallSet", db.outCode(c.set()).toLowerCase(java.util.Locale.ROOT)); }
        x.addProperty("number", c.number());
        x.addProperty("finish", c.finish());
        x.addProperty("condition", c.cond());
        x.addProperty("language", c.lang());
        x.addProperty("notes", c.notes());
        if (!c.id().isEmpty()) x.addProperty("scryfallId", c.id());
        if (!c.sure()) x.addProperty("notSure", true);   // "version not sure"
        return x;
    }

    /** What a few typed letters may mean ("sol r"): names that begin so, then names with a word that does; the shortest first. */
    private JsonObject names(String typed) throws IOException {
        CollectionState s = store.state();
        String want = CardLookup.key(typed);
        List<String> begins = new ArrayList<>(), has = new ArrayList<>();
        if (want.length() > 1) for (String n : cards.get().names()) {
            String k = CollectionFind.key(n);
            if (k.startsWith(want)) begins.add(n); else if (k.contains(want)) has.add(n);
        }
        java.util.Comparator<String> short1 = java.util.Comparator.comparingInt(String::length).thenComparing(java.util.Comparator.naturalOrder());
        begins.sort(short1);
        has.sort(short1);
        begins.addAll(has.subList(0, Math.min(8, has.size())));
        JsonArray a = new JsonArray();
        for (String n : begins.subList(0, Math.min(8, begins.size()))) { JsonObject x = new JsonObject(); x.addProperty("name", n); x.addProperty("owned", s.owned(n)); a.add(x); }
        JsonObject o = new JsonObject();
        o.add("names", a);
        return o;
    }

    /**
     * One row per card, or per card and group: {q, place: "" | "free" | "decks" | "open" | "notsure" | "binder:Red" | "deck:3", f: the other filters,
     * sort, dir, group, offset, limit, facets, only: "names"} (CollectionFind.Ask).
     */
    private JsonObject list(JsonObject q) throws IOException {
        CollectionState s = store.state();
        CollectionFind.Ask a = CollectionFind.Ask.of(q);
        CollectionFind find = new CollectionFind(s, cards.get(), facts, price);
        if (str(q, "only").equals("names")) {   // "choose all of them"
            JsonObject o = new JsonObject();
            JsonArray n = new JsonArray();
            java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
            for (CollectionFind.Row r : find.find(a).rows) all.add(r.name());
            all.forEach(n::add);
            o.add("all", n);
            return o;
        }
        return find.answer(a, num(q, "offset", 0), Math.min(500, num(q, "limit", 100)), !str(q, "facets").isEmpty(), n -> line(s, n));
    }

    // ------------------------------------------------------------------ import

    /** {files:[{name, text | base64}] | text, mode: "add" | "replace", as, countLists, foldersAsDecks, answers, again, added}. */
    private JsonObject importLists(JsonObject q, boolean save) throws IOException {
        CollectionCards db = cards.get();
        CollectionReader reader = new CollectionReader(db);
        reader.deckImport = deckImport;
        reader.as = str(q, "as");
        reader.countLists = strings(q, "countLists");
        reader.foldersAsDecks = strings(q, "foldersAsDecks");
        CollectionState before = store.state();
        reader.knownIds = before.ids;
        CollectionReader.Read r = new CollectionReader.Read();
        List<String> names = new ArrayList<>();
        if (!str(q, "text").isBlank()) reader.read(r, "", str(q, "text"));
        if (q.has("files")) for (JsonElement e : q.getAsJsonArray("files")) {
            JsonObject f = e.getAsJsonObject();
            String text;
            try {
                text = f.has("base64") ? CollectionReader.decode(java.util.Base64.getMimeDecoder().decode(str(f, "base64"))) : str(f, "text");
            } catch (IllegalArgumentException bad) {
                throw new Say(str(f, "name") + " could not be read.");
            }
            reader.read(r, str(f, "name"), text);
            names.add(str(f, "name"));
        }
        if (r.files.isEmpty()) throw new Say("Paste your list or drop a file first.");
        CollectionImport.Opts o = new CollectionImport.Opts();
        o.replace = str(q, "mode").equals("replace");
        o.again = yes(q, "again");
        o.added = str(q, "added");
        o.answers = new HashMap<>();
        if (q.has("answers")) for (var e : q.getAsJsonObject("answers").entrySet()) o.answers.put(e.getKey(), e.getValue().getAsString());
        CollectionState next = before.copy();
        JsonObject out = new CollectionImport(next, db, r, o).run();
        out.addProperty("preview", !save);
        if (!out.get("ok").getAsBoolean()) return out;
        if (save) {
            store.commit(before, next, "Imported " + (names.isEmpty() ? "a pasted list" : String.join(", ", names)) + " (" + CollectionImport.cards(out.get("imported").getAsInt()) + ")", true);
            out.addProperty("saved", true);
        }
        totals(next, out);
        out.add("decks", decks(next, false));
        JsonArray bad = new JsonArray();
        for (JsonObject p : next.problems) if (bad.size() < 200) bad.add(p);
        out.add("problems", bad);
        return out;
    }

    private static Set<String> strings(JsonObject q, String k) {
        Set<String> s = new HashSet<>();
        if (q.has(k) && q.get(k).isJsonArray()) for (JsonElement e : q.getAsJsonArray(k)) s.add(e.getAsString());
        return s;
    }

    private JsonObject export(String format) throws IOException {
        CollectionState s = store.state();
        boolean text = format.equals("text");
        JsonObject o = new JsonObject();
        o.addProperty("name", "Nenuco collection " + new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date()) + (text ? ".txt" : ".csv"));
        o.addProperty("text", text ? CollectionReader.text(s, cards.get()) : CollectionReader.csv(s, cards.get()));
        o.addProperty("cards", s.total(p -> true));
        return o;
    }

    private JsonObject undo(JsonObject q) throws IOException {
        JsonObject info = store.undoInfo(!q.has("last"));
        if (!info.get("ok").getAsBoolean()) return info;
        return done(store.undo(!q.has("last")), CollectionStore.undone(info.has("what") ? info.get("what").getAsString() : "the last change").replaceFirst("^Took back", "Undone") + ".");
    }

    /** "Empty my collection" (fb-0465): every card, owned deck, import and open line goes; the lists in My Decks are other files and stay. A backup of this moment is made first. */
    private JsonObject empty(JsonObject q) throws IOException {
        if (!yes(q, "confirm")) throw new Say("Nothing was removed.");
        int n = store.state().total(p -> true);
        store.keepNow();
        CollectionState s = store.change("Emptied the collection", false, x -> { x.cards.clear(); x.decks.clear(); x.imports.clear(); x.problems.clear(); });
        return done(s, n == 0 ? "Your collection is empty." : "Your collection is empty. " + CollectionImport.cards(n) + " removed.");
    }

    private JsonObject backups() throws IOException {
        JsonObject o = new JsonObject();
        o.add("backups", store.backups());
        return o;
    }

    // ------------------------------------------------------------------ owned decks

    private JsonObject decks() throws IOException {
        JsonObject o = new JsonObject();
        o.add("decks", decks(store.state(), true));
        return o;
    }

    private JsonArray decks(CollectionState s, boolean withFiles) {
        JsonArray a = new JsonArray();
        Map<Integer, String> links = withFiles ? same.links(s, cards.get()) : Map.of();
        for (CollectionState.Deck d : s.decks.values()) {
            JsonObject o = deck(s, d, false, withFiles);
            if (withFiles) more(s, d, o, links.get(d.id));
            a.add(o);
        }
        return a;
    }

    /** What a deck tile shows besides: its saved list ("match", also for a deck that came with a file and is saved in the app too), colors, price. */
    private void more(CollectionState s, CollectionState.Deck d, JsonObject o, String file) {
        if (file != null) o.addProperty("match", file);
        List<CollectionState.Want> list = d.wants;
        if (file != null && list.stream().noneMatch(CollectionState.Want::commander)) {   // a collection file doesn't say who leads the deck; its saved list does
            list = same.wants(file);
            JsonArray cmd = new JsonArray();
            for (CollectionState.Want w : list) if (w.commander()) cmd.add(w.card().name());
            o.add("commanders", cmd);
        }
        colors(o, list);
        JsonObject h = CollectionDecks.have(s, cards.get(), d.wants);
        if (h.has("value")) o.add("value", h.get("value"));
        if (file == null && d.precon.isEmpty()) try {   // no other screen knows this list: its bracket by the same rules
            JsonObject b = same.about(text(d));
            if (b.has("bracket")) o.add("bracket", b.get("bracket"));
        } catch (Exception e) { System.err.println("Collection: bracket of " + d.name + ": " + e); }
    }

    private void colors(JsonObject o, List<CollectionState.Want> list) {
        int c = 0;
        boolean known = false;
        for (CollectionState.Want w : list) if (w.commander()) { CollectionFind.Facts f = facts.apply(w.card().name()); if (f != null && f.identity() >= 0) { c |= f.identity(); known = true; } }
        if (known) o.addProperty("colors", CollectionFind.letters(c));
    }

    private static JsonObject text(CollectionState.Deck d) {
        JsonObject q = new JsonObject();
        q.addProperty("name", d.name);
        q.addProperty("text", listOf(d));
        return q;
    }

    /** How a deck plays, its bracket, what it costs and how much of it is owned: {deck: id} | {file} | {precon}. */
    private JsonObject about(JsonObject q) throws IOException {
        CollectionState s = store.state();
        JsonObject ask = new JsonObject();
        List<CollectionState.Want> wants;
        String name;
        CollectionState.Deck own = null;
        Map<Integer, String> links = same.links(s, cards.get());
        if (!str(q, "deck").isEmpty()) own = find(s, q);
        else for (CollectionState.Deck d : s.decks.values()) if (!str(q, "file").isEmpty() && str(q, "file").equalsIgnoreCase(links.get(d.id)) || !str(q, "precon").isEmpty() && str(q, "precon").equals(d.precon)) { own = d; break; }
        String file = own != null && links.containsKey(own.id) ? links.get(own.id) : str(q, "file"), precon = own != null ? own.precon : str(q, "precon");
        if (!file.isEmpty()) ask.addProperty("file", file); else if (!precon.isEmpty()) ask.addProperty("precon", precon); else if (own != null) ask = text(own); else throw new Say("Which deck?");
        name = own != null ? own.name : precon.isEmpty() ? CollectionReader.title(file) : precon;
        wants = own != null ? own.wants : wants(name, deckText.get(file, file.isEmpty() ? precon : ""));
        JsonObject o = CollectionDecks.have(s, cards.get(), wants);
        o.addProperty("name", name);
        if (!file.isEmpty()) o.addProperty("file", file); else if (!precon.isEmpty()) o.addProperty("precon", precon);
        if (own != null) o.addProperty("have", own.size() - deck(s, own, false, false).get("missing").getAsInt());   // what lies in the paper deck; the tile says the same
        if (own == null) o.add("places", CollectionDecks.places(s, cards.get(), wants));
        if (own != null) o.addProperty("deck", own.id);
        JsonArray cmd = new JsonArray();
        List<CollectionState.Want> list = file.isEmpty() ? wants : same.wants(file);
        for (CollectionState.Want w : list) if (w.commander()) cmd.add(w.card().name());
        o.add("commanders", cmd);
        colors(o, list);
        o.addProperty("any", !s.cards.isEmpty());   // false: no cards in My Collection, so "you own 0 of 100" says nothing
        try {
            same.about(ask).entrySet().forEach(e -> o.add(e.getKey(), e.getValue()));
        } catch (Exception e) { System.err.println("Collection: about " + name + ": " + e); }
        return o;
    }

    private JsonObject deck(CollectionState.Deck d, boolean full) throws IOException { return deck(store.state(), d, full, true); }

    private JsonObject deck(CollectionState s, CollectionState.Deck d, boolean full, boolean withFile) {
        JsonObject o = new JsonObject();
        o.addProperty("id", d.id);
        o.addProperty("name", d.name);
        o.addProperty("file", d.file);
        o.addProperty("precon", d.precon);
        o.addProperty("locked", d.locked);
        o.addProperty("size", d.size());
        o.addProperty("how", d.how);
        o.addProperty("decidedBy", d.by);
        int fromList = 0, own = 0;
        for (var e : s.held(d)) if (e.getKey().from() == CollectionState.DECK) own += e.getValue(); else fromList += e.getValue();
        o.addProperty("fromList", fromList);
        o.addProperty("brought", own);
        JsonArray cmd = new JsonArray();
        for (CollectionState.Want w : d.wants) if (w.commander()) cmd.add(w.card().name());
        o.add("commanders", cmd);
        o.addProperty("inListCards", d.have);
        o.addProperty("ofCards", d.of);
        o.addProperty("sameVersion", d.same);
        Map<String, Integer> missing = s.missing(d);
        JsonArray lack = new JsonArray();
        int gone = 0, back = 0;
        for (var e : missing.entrySet()) {
            JsonObject x = new JsonObject();
            x.addProperty("name", e.getKey());
            x.addProperty("count", e.getValue());
            JsonArray other = new JsonArray();
            for (var p : s.cards.getOrDefault(e.getKey(), Map.of()).keySet()) if (p.deck() != 0 && p.deck() != d.id) { String n = s.decks.get(p.deck()).name; if (!other.contains(new com.google.gson.JsonPrimitive(n))) other.add(n); }
            x.add("alsoIn", other);
            x.addProperty("free", s.free(e.getKey()));
            back += Math.min(e.getValue(), s.free(e.getKey()));
            lack.add(x);
            gone += e.getValue();
        }
        o.addProperty("missing", gone);
        String said = d.how.equals("ask") ? "Is this deck already in your list? " + d.have + " of its " + d.of + " cards (without basic lands) are there" + (d.same > 0 ? ", " + d.same + " in the same version" : "") + "."
                : d.how.equals("out") ? "On top of your list: this deck brought its own cards." : "In your list: " + CollectionImport.cards(fromList) + " set aside for this deck" + (own > 0 ? ", " + own + " more came with it" : "") + ".";
        if (!d.how.equals("ask") && gone > 0) said += " " + gone + (gone == 1 ? " card is" : " cards are") + " missing" + (back == gone ? ", but you have " + (gone == 1 ? "it" : "them") + " free: add " + (gone == 1 ? "it" : "them") + " to this deck."
                : back > 0 ? ": " + back + " you have free, the rest " + (gone - back == 1 ? "is" : "are") + " in another of your decks or gone."
                : lack.asList().stream().allMatch(x -> x.getAsJsonObject().getAsJsonArray("alsoIn").size() > 0) ? ": another of your decks has the only copy." : ": you have no free copy.");
        o.addProperty("text", said);
        if (d.how.equals("ask")) {
            JsonObject a = new JsonObject();
            a.addProperty("likely", d.likely);
            a.addProperty("in", "Yes, my list already has this deck");
            a.addProperty("out", "No, this deck is on top of my list");
            o.add("question", a);
        }
        if (full || d.how.equals("ask") || gone > 0) o.add("missingCards", lack);
        if (withFile && !d.file.isEmpty()) {
            File f = new File(myDecks, d.file);
            o.addProperty("fileGone", !f.isFile());
        }
        if (full) {
            JsonArray w = new JsonArray();
            for (var e : s.held(d)) { JsonObject x = print(e.getKey().card()); x.addProperty("name", e.getKey().card().name()); x.addProperty("count", e.getValue()); x.addProperty("binder", e.getKey().binder()); x.addProperty("brought", e.getKey().from() == CollectionState.DECK); w.add(x); }
            o.add("cards", w);
            o.addProperty("list", listOf(d));
            String link = same.links(s, cards.get()).get(d.id);
            more(s, d, o, link);
            try {
                List<CollectionState.Want> file = d.file.isEmpty() ? null : wants(d.name, deckText.get(d.file, ""));
                if (file != null) o.addProperty("listChanged", !names(file).equals(d.names()));
            } catch (IOException | RuntimeException e) { /* the file is gone: fileGone says it */ }
        }
        return o;
    }

    private static String listOf(CollectionState.Deck d) {
        StringBuilder t = new StringBuilder();
        boolean any = d.wants.stream().anyMatch(CollectionState.Want::commander);
        for (boolean c : new boolean[] {true, false}) {
            if (any) t.append(c ? "Commander\n" : "\nDeck\n");
            for (CollectionState.Want x : d.wants) if (x.commander() == c) t.append(x.count()).append(' ').append(x.card().name())
                    .append(x.card().set().isEmpty() ? "" : " (" + x.card().set() + ")" + (x.card().number().isEmpty() ? "" : " " + x.card().number())).append(x.card().finish().equals("foil") ? " *F*" : "").append('\n');
        }
        return t.toString();
    }

    private static Map<String, Integer> names(List<CollectionState.Want> w) {
        Map<String, Integer> m = new HashMap<>();
        for (CollectionState.Want x : w) m.merge(x.card().name(), x.count(), Integer::sum);
        return m;
    }

    private static CollectionState.Deck find(CollectionState s, JsonObject q) {
        CollectionState.Deck d = str(q, "deck").matches("\\d{1,9}") ? s.decks.get(Integer.parseInt(str(q, "deck"))) : null;
        if (d == null && !str(q, "file").isEmpty()) for (CollectionState.Deck x : s.decks.values()) if (x.file.equalsIgnoreCase(str(q, "file"))) d = x;
        if (d == null) throw new Say("That deck isn't marked as owned.");
        return d;
    }

    /** A deck file of the player's (only from My Decks) or a precon, as text. */
    private String textOf(String file, String precon) throws IOException {
        if (!precon.isEmpty()) return withVersions(LiveGame.precon(precon));
        File f = AppServer.plainFileIn(myDecks, file);
        if (f == null || !AppServer.isDeckName(file) || !f.isFile()) throw new IOException("no such deck file: " + file);
        return f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".dck") ? withVersions(f) : DeckImport.readText(f.toPath());
    }

    /** A .dck as it is: its lines name the version ("1 Sol Ring|C21|1": art 1 of that set, not a collector number). */
    private static String withVersions(File f) throws IOException { return DeckImport.readText(f.toPath()); }

    private List<CollectionState.Want> wants(String name, String text) {
        CollectionReader reader = new CollectionReader(cards.get());
        reader.deckImport = deckImport;
        reader.as = "deck";
        CollectionReader.Read r = new CollectionReader.Read();
        reader.read(r, name, text);
        if (r.decks.isEmpty()) throw new Say("There are no cards in that deck.");
        if (r.bad() > 0) throw new Say("\"" + name + "\" has cards the app doesn't know: " + r.problems.get(0).text() + ". Fix the list first.");
        Map<CollectionState.Card, int[]> m = new LinkedHashMap<>();
        for (CollectionReader.DeckIn d : r.decks) for (CollectionReader.Row x : d.rows) { int[] n = m.computeIfAbsent(x.card(), k -> new int[2]); n[0] += x.count(); if (x.commander()) n[1] = 1; }
        List<CollectionState.Want> out = new ArrayList<>();
        m.forEach((c, n) -> out.add(new CollectionState.Want(c, n[0], n[1] == 1)));
        return out;
    }

    /** "I own this deck": {file | precon, locked, answer: "in" | "out", again}. */
    private JsonObject own(JsonObject q) throws IOException {
        String file = str(q, "file"), precon = str(q, "precon"), answer = str(q, "answer");
        String name = precon.isEmpty() ? CollectionReader.title(file) : precon;
        if (name.isEmpty()) throw new Say("Which deck?");
        List<CollectionState.Want> wants = wants(name, deckText.get(file, precon));
        CollectionCards db = cards.get();
        int[] id = {0};
        CollectionState s = store.change("Marked \"" + name + "\" as owned", false, x -> {
            for (CollectionState.Deck d : x.decks.values()) {
                if (!file.isEmpty() && d.file.equalsIgnoreCase(file)) throw new Say("\"" + d.name + "\" is marked as owned already.");
                if (CollectionImport.alike(db, d.wants, wants) < 0.95 || yes(q, "again")) continue;
                if (d.file.isEmpty() && !file.isEmpty()) { d.file = file; id[0] = d.id; return; }   // came with the list; now we know its file
                throw new Say("You own \"" + d.name + "\" already, and it has the same cards. If you own two of them, say so.");
            }
            CollectionState.Deck d = x.newDeck(name, wants);
            d.file = file;
            d.precon = precon;
            d.locked = !str(q, "locked").equals("false");
            if (answer.equals("in") || answer.equals("out")) d.by = "you";
            CollectionMatch.decide(x, db, List.of(d), (y, v) -> d.by.equals("you") ? answer : v.how());
            id[0] = d.id;
        });
        JsonObject o = deck(s, s.decks.get(id[0]), false, true);
        totals(s, o);
        return o;
    }

    /** The answer to the question, also later: {deck, answer: "in" | "out"}. */
    private JsonObject answer(JsonObject q) throws IOException {
        String a = str(q, "answer");
        if (!a.equals("in") && !a.equals("out")) throw new Say("Answer with yes or no.");
        int id = find(store.state(), q).id;
        CollectionState s = store.change("Answered for \"" + store.state().decks.get(id).name + "\"", false, x -> {
            CollectionState.Deck d = x.decks.get(id);
            d.by = "you";
            if (!d.how.equals(a)) x.settle(d, a, cards.get());
            else CollectionImport.fill(x, cards.get(), d, true);   // the same answer again: whatever has become free meanwhile
        });
        JsonObject o = deck(s, s.decks.get(id), false, true);
        totals(s, o);
        return o;
    }

    private JsonObject lock(JsonObject q) throws IOException {
        int id = find(store.state(), q).id;
        boolean locked = !str(q, "locked").equals("false");
        CollectionState s = store.change((locked ? "Locked \"" : "Unlocked \"") + store.state().decks.get(id).name + "\"", false, x -> x.decks.get(id).locked = locked);
        return done(s, locked ? "Locked: no card is ever taken out of this deck." : "This deck may be broken down for new decks.");
    }

    /** The deck in paper is the saved list now (after an edit). */
    private JsonObject update(JsonObject q) throws IOException {
        CollectionState.Deck was = find(store.state(), q);
        List<CollectionState.Want> wants = wants(was.name, q.has("text") ? str(q, "text") : deckText.get(was.file, was.file.isEmpty() ? was.precon : ""));
        String[] said = {""};
        CollectionState s = store.change("Changed \"" + was.name + "\"", false, x -> said[0] = CollectionImport.change(x, cards.get(), x.decks.get(was.id), wants));
        return done(s, said[0]);
    }

    /** "I do have a second copy": the deck's missing cards are added. */
    private JsonObject fillUp(JsonObject q) throws IOException {
        int id = find(store.state(), q).id;
        CollectionState s = store.change("Added the missing cards of \"" + store.state().decks.get(id).name + "\"", false, x -> {
            CollectionState.Deck d = x.decks.get(id);
            if (d.how.equals("ask")) throw new Say("Say first whether your list already has this deck.");
            CollectionImport.fill(x, cards.get(), d, false);
            for (var e : x.missing(d).entrySet()) for (CollectionState.Want w : d.wants) if (w.card().name().equals(e.getKey())) { x.add(new CollectionState.Pile(w.card(), "", id, CollectionState.DECK), e.getValue()); break; }
        });
        return done(s, "Added.");
    }

    /** Not an owned deck any more: {deck, cards: "free" (taken apart, I still have them) | "gone" (sold, or marked by mistake)}. */
    private JsonObject release(JsonObject q) throws IOException {
        CollectionState.Deck was = find(store.state(), q);
        boolean keep = str(q, "cards").equals("free");
        if (!keep && !str(q, "cards").equals("gone")) throw new Say("Do its cards go back to your free cards, or don't you have them?");
        int before = store.state().total(p -> true);
        CollectionState s = store.change((keep ? "Took \"" : "Removed \"") + was.name + (keep ? "\" apart" : "\" from the owned decks"), false, x -> {
            x.letGo(x.decks.get(was.id), keep);
            x.decks.remove(was.id);
        });
        int less = before - s.total(p -> true);
        return done(s, keep ? "All of its cards are free now." : less == 0 ? "Its cards are free again; they are part of your list." : "The " + CollectionImport.cards(less) + " this deck had brought " + (less == 1 ? "is" : "are") + " gone; cards from your list are free again.");
    }

    /** A My Decks file has a new name (or its name went to another deck). */
    void renamed(String from, String to) {
        try {
            if (store.state().decks.values().stream().noneMatch(d -> d.file.equalsIgnoreCase(from))) return;
            store.change("Renamed \"" + CollectionReader.title(from) + "\"", false, x -> {
                for (CollectionState.Deck d : x.decks.values()) if (d.file.equalsIgnoreCase(from)) {
                    if (d.name.equals(CollectionReader.title(from))) d.name = CollectionReader.title(to);
                    d.file = to;
                }
            });
        } catch (IOException | RuntimeException e) {
            System.err.println("Collection: rename " + from + " -> " + to + ": " + e);
        }
    }

    // ------------------------------------------------------------------ single cards

    /** {name, count, set, number, finish, condition, language, binder}. */
    private JsonObject add(JsonObject q) throws IOException {
        CollectionCards db = cards.get();
        String name = db.name(str(q, "name"));
        if (name == null) throw new Say("No card is called \"" + str(q, "name") + "\".");
        int n = num(q, "count", 1);
        if (n < 1 || n > 10_000) throw new Say("How many copies? 1 to 10,000.");
        CollectionCards.Print p = db.print(name, str(q, "set"), "", str(q, "number"), false);
        CollectionState.Card c = new CollectionState.Card(name, p.set(), p.number(), CollectionReader.finish(str(q, "finish"), ""), CollectionReader.cond(str(q, "condition")), CollectionReader.lang(str(q, "language")), "", p.sure(), "");
        CollectionState s = store.change("Added " + n + " " + name, false, x -> x.add(new CollectionState.Pile(c, str(q, "binder"), 0, CollectionState.HAND), n));
        JsonObject o = done(s, "");
        line(s, name).entrySet().forEach(e -> { if (!e.getKey().equals("free") && !e.getKey().equals("inDecks") && !e.getKey().equals("owned")) o.add(e.getKey(), e.getValue()); });
        return o;
    }

    /** Free piles of a card that fit the request; a copy in a deck is never touched. */
    private static List<Map.Entry<CollectionState.Pile, Integer>> freePiles(CollectionState s, String name, JsonObject q) {
        List<Map.Entry<CollectionState.Pile, Integer>> out = new ArrayList<>();
        for (var e : s.cards.getOrDefault(name, Map.of()).entrySet()) {
            CollectionState.Pile p = e.getKey();
            if (p.deck() != 0 || q.has("set") && !p.card().set().equalsIgnoreCase(str(q, "set")) || q.has("number") && !p.card().number().equals(str(q, "number"))
                    || q.has("finish") && !p.card().finish().equals(str(q, "finish")) || q.has("condition") && !p.card().cond().equals(str(q, "condition")) || q.has("language") && !p.card().lang().equals(str(q, "language"))
                    || q.has("from") && !p.binder().equals(str(q, "from"))) continue;
            out.add(Map.entry(p, e.getValue()));
        }
        return out;
    }

    private int take(CollectionState x, String name, JsonObject q, int n, java.util.function.BiConsumer<CollectionState.Pile, Integer> to) {
        List<Map.Entry<CollectionState.Pile, Integer>> all = freePiles(x, name, q);
        int have = all.stream().mapToInt(Map.Entry::getValue).sum(), left = n;
        if (have < n) throw new Say(have == 0 ? "No free copy of " + name + " fits. Copies in decks stay there: take the deck apart or change it first." : "Only " + have + (have == 1 ? " free copy" : " free copies") + " of " + name + " there.");
        for (var e : all) { int k = Math.min(left, e.getValue()); if (k > 0) { to.accept(e.getKey(), k); left -= k; } }
        return n;
    }

    /** Free copies that are sold or lost: {name, count, and any of set, number, finish, condition, language, from (binder)}. */
    private JsonObject remove(JsonObject q) throws IOException {
        String name = cards.get().name(str(q, "name"));
        if (name == null) throw new Say("No card is called \"" + str(q, "name") + "\".");
        int n = num(q, "count", 1);
        CollectionState s = store.change("Removed " + n + " " + name, false, x -> take(x, name, q, n, x::remove));
        return done(s, line(s, name).get("text").getAsString());
    }

    /** Free copies into another binder: like remove, plus {to}. */
    private JsonObject move(JsonObject q) throws IOException {
        String name = cards.get().name(str(q, "name"));
        if (name == null) throw new Say("No card is called \"" + str(q, "name") + "\".");
        int n = num(q, "count", 1);
        CollectionState s = store.change("Moved " + n + " " + name, false, x -> take(x, name, q, n, (p, k) -> x.move(p, new CollectionState.Pile(p.card(), str(q, "to"), 0, p.from()), k)));
        return done(s, "Moved.");
    }

    private static String groupName(String n) {
        String t = n.trim().replaceAll("\\s+", " ");
        if (t.length() > 60) throw new Say("Please use a shorter name, at most 60 letters.");
        return t;
    }

    /**
     * Many cards into one group at once: {names: [...], to: "Trade" ("" = in no group), each: "one" (one copy of each) | "" (all), and what was on
     * the screen when they were chosen: place, f}; or parts: [{names, place, f}, ...] when that changed in between. A group is a binder: a place
     * a free copy is in. Only copies that were shown move; copies in decks stay there.
     */
    private JsonObject group(JsonObject q) throws IOException {
        String to = groupName(str(q, "to"));
        Map<String, CollectionFind.Ask> names = new LinkedHashMap<>();   // card -> which of its copies
        for (JsonElement e : q.has("parts") ? q.getAsJsonArray("parts") : new JsonArray()) { CollectionFind.Ask a = CollectionFind.Ask.of(e.getAsJsonObject()); for (String n : strings(e.getAsJsonObject(), "names")) names.put(n, a); }
        if (q.has("names")) { CollectionFind.Ask a = CollectionFind.Ask.of(q); for (String n : strings(q, "names")) names.put(n, a); }
        if (names.isEmpty()) throw new Say("Choose some cards first.");
        boolean one = str(q, "each").equals("one");
        int[] moved = new int[4];   // copies, cards, cards without a free copy here, cards that were there already
        CollectionState s = store.change(to.isEmpty() ? "Took " + CollectionImport.cards(names.size()) + " out of a group" : "Put " + CollectionImport.cards(names.size()) + " in \"" + to + "\"", false, x -> {
            CollectionFind find = new CollectionFind(x, cards.get(), facts, price);
            for (String n : names.keySet()) {
                int got = 0, there = 0;
                for (var e : new ArrayList<>(x.cards.getOrDefault(n, Map.of()).entrySet())) {
                    CollectionState.Pile p = e.getKey();
                    if (p.deck() != 0 || !find.shows(names.get(n), p)) continue;
                    if (p.binder().equals(to)) { there++; continue; }
                    if (one && got + there > 0) continue;
                    int k = one ? 1 : e.getValue();
                    x.move(p, new CollectionState.Pile(p.card(), to, 0, p.from()), k);
                    got += k;
                }
                moved[0] += got;
                if (got > 0) moved[1]++; else if (there > 0) moved[3]++; else moved[2]++;
            }
            if (moved[0] == 0) throw new Say(moved[3] > 0 ? (moved[3] == 1 ? "It is" : "They are") + " in \"" + to + "\" already." : names.size() == 1 ? "All your copies of it are in decks. They stay there." : "All your copies of these cards are in decks. They stay there.");
        });
        String t = to.isEmpty() ? "Took " + CollectionImport.cards(moved[0]) + " out of the group." : "Put " + CollectionImport.cards(moved[0]) + " in \"" + to + "\".";
        if (moved[2] > 0) t += " " + CollectionImport.fmt(moved[2]) + (moved[2] == 1 ? " is" : " are") + " only in decks and stay" + (moved[2] == 1 ? "s" : "") + " there.";
        return done(s, t);
    }

    /** {from, to}: the group has another name; "" = the group is gone, its cards are in no group. */
    private JsonObject renameGroup(JsonObject q) throws IOException {
        String from = str(q, "from"), to = groupName(str(q, "to"));
        if (from.isEmpty()) throw new Say("Which group?");
        if (from.equals(to)) return done(store.state(), "");
        CollectionState s = store.change(to.isEmpty() ? "Dissolved the group \"" + from + "\"" : "Renamed the group \"" + from + "\"", false, x -> {
            var all = x.piles(p -> p.binder().equals(from));   // also what goes back there from a deck
            if (all.isEmpty()) throw new Say("There is no group \"" + from + "\".");
            for (var e : all) x.move(e.getKey(), new CollectionState.Pile(e.getKey().card(), to, e.getKey().deck(), e.getKey().from()), e.getValue());
        });
        return done(s, to.isEmpty() ? "The group is gone, its cards are still yours." : "Renamed.");
    }

    // ------------------------------------------------------------------ lines not recognised

    private JsonObject problems(JsonObject q) throws IOException {
        CollectionState s = store.state();
        int from = num(q, "offset", 0), max = Math.min(200, num(q, "limit", 50));
        JsonArray a = new JsonArray();
        s.problems.stream().sorted(java.util.Comparator.comparing(p -> str(p, "kind").equals("token"))).skip(from).limit(max).forEach(a::add);   // tokens last
        JsonObject o = new JsonObject();
        o.addProperty("lines", s.problems.size());
        o.addProperty("copies", s.problems.stream().mapToInt(p -> p.get("count").getAsInt()).sum());
        o.add("problems", a);
        return o;
    }

    /** {id, name, set, number, count}: that line is this card. */
    private JsonObject fix(JsonObject q) throws IOException {
        CollectionCards db = cards.get();
        String name = db.name(str(q, "name"));
        if (name == null) throw new Say("No card is called \"" + str(q, "name") + "\".");
        int id = num(q, "id", -1);
        CollectionState s = store.change("Fixed a line: " + name, false, x -> {
            JsonObject p = x.problems.stream().filter(y -> y.get("id").getAsInt() == id).findFirst().orElseThrow(() -> new Say("That line isn't in the list any more."));
            int n = q.has("count") ? num(q, "count", 1) : p.get("count").getAsInt();
            if (n < 1) throw new Say("How many copies?");
            CollectionCards.Print v = db.print(name, q.has("set") ? str(q, "set") : str(p, "set"), "", q.has("number") ? str(q, "number") : str(p, "number"), false);
            x.add(new CollectionState.Pile(new CollectionState.Card(name, v.set(), v.number(), str(p, "finish"), str(p, "cond"), str(p, "lang"), str(p, "notes"), v.sure(), ""), str(p, "binder"), 0, CollectionState.HAND), n);
            x.problems.remove(p);
        });
        return done(s, line(s, name).get("text").getAsString());
    }

    private JsonObject dismiss(JsonObject q) throws IOException {
        int id = num(q, "id", -1);
        CollectionState s = store.change("Dismissed " + (yes(q, "all") ? "the lines not recognized" : "a line"), false, x -> {
            if (yes(q, "all")) x.problems.clear();
            else if (!x.problems.removeIf(p -> p.get("id").getAsInt() == id)) throw new Say("That line isn't in the list any more.");
        });
        return done(s, "Removed from the list.");
    }
}
