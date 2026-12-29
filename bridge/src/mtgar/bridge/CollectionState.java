// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * My Collection: what the player owns. The one rule: a physical card is in exactly ONE place, a binder / the bulk or one owned
 * deck. It can't be broken by a sum that is off, because no sum is stored: a pile (Pile) is "n equal copies at this place", and
 * "you own 7" is always counted from the piles. A copy changes its place only through move(). check() proves it after a change.
 */
final class CollectionState {
    /**
     * Which card and which copy of it. set + number may be empty (not known; then id may hold the Scryfall ID). finish "" | "foil"
     * | "etched"; notes = altered, proxy, signed ... in a fixed order; sure = false: "version not sure".
     */
    record Card(String name, String set, String number, String finish, String cond, String lang, String notes, boolean sure, String id) {
        boolean samePrint(Card o) {
            if (!name.equals(o.name)) return false;
            if (!id.isEmpty() && id.equals(o.id)) return true;
            return !set.isEmpty() && set.equals(o.set) && !number.isEmpty() && CollectionCards.num(number).equals(CollectionCards.num(o.number));
        }
    }

    /**
     * Equal copies at one place. deck = 0: free, in this binder ("" = bulk); else in that owned deck (binder = where a copy goes back to).
     * from: LIST = in the imported list; HAND = added here by the player (a newer list never drops it silently); DECK = its deck
     * brought it (only in a deck; when it is let go, the player has a card that is in no list: HAND).
     */
    record Pile(Card card, String binder, int deck, int from) {
        Pile to(int d) { return d == 0 && from == DECK ? new Pile(card, "", 0, HAND) : new Pile(card, binder, d, from); }
    }
    static final int LIST = 0, HAND = 1, DECK = 2;

    /** One line of an owned deck's list. */
    record Want(Card card, int count, boolean commander) {}

    static final class Deck {
        int id;
        String name = "", file = "", precon = "";   // file: its file in My Decks
        boolean locked = true;
        String how = "in";       // "in" its copies are from the list | "out" it brought its own | "ask" waiting for the player's answer
        String by = "app";       // who decided: "app" | "you" | "file"
        String likely = "";      // for "ask": the answer we think is right
        String source = "";      // "" | "list": came as a deck inside a collection file, that file knows it
        int have, of, same;      // the numbers of the comparison (without basic lands)
        long at;
        List<Want> wants = new ArrayList<>();

        Deck copy() {
            Deck d = new Deck();
            d.id = id; d.name = name; d.file = file; d.precon = precon; d.locked = locked; d.how = how; d.by = by; d.likely = likely; d.source = source;
            d.have = have; d.of = of; d.same = same; d.at = at; d.wants = new ArrayList<>(wants);
            return d;
        }
        int size() { return wants.stream().mapToInt(Want::count).sum(); }
        Map<String, Integer> names() {
            Map<String, Integer> m = new LinkedHashMap<>();
            for (Want w : wants) m.merge(w.card().name(), w.count(), Integer::sum);
            return m;
        }
    }

    long rev;
    int nextId = 1;
    /** Card name -> its piles. */
    final Map<String, Map<Pile, Integer>> cards = new LinkedHashMap<>();
    final Map<Integer, Deck> decks = new LinkedHashMap<>();
    final List<JsonObject> imports = new ArrayList<>();    // newest last
    final List<JsonObject> problems = new ArrayList<>();   // lines not recognised, kept until fixed or dismissed
    final Map<String, String> ids = new HashMap<>();       // Scryfall ID -> "name|SET|number", learned from files that had all of it

    /** Card name -> when a copy of it last came in (seconds); a card from before this was kept has none. Only for "newest first". */
    final Map<String, Long> added = new HashMap<>();

    CollectionState copy() {
        CollectionState s = new CollectionState();
        s.rev = rev;
        s.nextId = nextId;
        cards.forEach((n, m) -> s.cards.put(n, new LinkedHashMap<>(m)));
        decks.forEach((i, d) -> s.decks.put(i, d.copy()));
        s.imports.addAll(imports);     // their objects are never changed after they are added
        s.problems.addAll(problems);
        s.ids.putAll(ids);
        s.added.putAll(added);
        return s;
    }

    /** Every card the player has more copies of than before came in now. */
    void noteAdded(CollectionState before, long at) {
        for (String n : cards.keySet()) if (owned(n) > before.owned(n)) added.put(n, at);
        added.keySet().retainAll(cards.keySet());
    }

    // ------------------------------------------------------------------ changing places

    void add(Pile p, int n) {
        if (n < 0) throw new IllegalStateException("negative count");
        if (n > 0) cards.computeIfAbsent(p.card().name(), k -> new LinkedHashMap<>()).merge(p, n, Integer::sum);
    }

    void remove(Pile p, int n) {
        Map<Pile, Integer> m = cards.get(p.card().name());
        int has = m == null ? 0 : m.getOrDefault(p, 0);
        if (n < 0 || n > has) throw new IllegalStateException("only " + has + " of " + n + " copies there: " + p);
        if (n == has) m.remove(p); else m.put(p, has - n);
        if (m.isEmpty()) cards.remove(p.card().name());
    }

    void move(Pile from, Pile to, int n) { remove(from, n); add(to, n); }

    /** Every pile for which test is true, as a list that may be changed while it is read. */
    List<Map.Entry<Pile, Integer>> piles(Predicate<Pile> test) {
        List<Map.Entry<Pile, Integer>> out = new ArrayList<>();
        for (Map<Pile, Integer> m : cards.values()) for (var e : m.entrySet()) if (test.test(e.getKey())) out.add(Map.entry(e.getKey(), e.getValue()));
        return out;
    }

    List<Map.Entry<Pile, Integer>> held(Deck d) {
        List<Map.Entry<Pile, Integer>> out = new ArrayList<>();
        for (String n : d.names().keySet()) for (var e : cards.getOrDefault(n, Map.of()).entrySet()) if (e.getKey().deck() == d.id) out.add(Map.entry(e.getKey(), e.getValue()));
        return out;
    }

    int count(String name, Predicate<Pile> test) {
        int n = 0;
        for (var e : cards.getOrDefault(name, Map.of()).entrySet()) if (test.test(e.getKey())) n += e.getValue();
        return n;
    }

    int owned(String name) { return count(name, p -> true); }
    int free(String name) { return count(name, p -> p.deck() == 0); }
    int total(Predicate<Pile> test) {
        int n = 0;
        for (Map<Pile, Integer> m : cards.values()) for (var e : m.entrySet()) if (test.test(e.getKey())) n += e.getValue();
        return n;
    }

    // ------------------------------------------------------------------ owned decks

    /** Set aside up to n free copies for the deck: the same version first, then the same set, then any. Returns how many there were. */
    int reserve(Deck d, Card c, int n) {
        int got = 0;
        List<Map.Entry<Pile, Integer>> free = new ArrayList<>();
        for (var e : cards.getOrDefault(c.name(), Map.of()).entrySet()) if (e.getKey().deck() == 0) free.add(Map.entry(e.getKey(), e.getValue()));
        free.sort(java.util.Comparator.comparingInt(e -> rank(e.getKey().card(), c)));
        for (var e : free) {
            if (got == n) break;
            int k = Math.min(n - got, e.getValue());
            move(e.getKey(), e.getKey().to(d.id), k);
            got += k;
        }
        return got;
    }

    private static int rank(Card has, Card want) {
        int r = has.samePrint(want) ? 0 : !want.set().isEmpty() && has.set().equals(want.set()) ? 4 : 8;
        if (!has.finish().equals(want.finish())) r += 2;
        return has.sure() ? r : r + 1;
    }

    /** The deck lets go of its cards: its reserved copies are free again; the ones it brought itself are gone, or free too (keepOwn). */
    void letGo(Deck d, boolean keepOwn) {
        for (var e : held(d)) {
            if (e.getKey().from() == DECK && !keepOwn) remove(e.getKey(), e.getValue());
            else move(e.getKey(), e.getKey().to(0), e.getValue());
        }
    }

    /**
     * Give the deck its cards. how "out": it is on top of the list, so it brings every card itself. "in": its cards are in the list, so
     * those copies are set aside; a card that isn't there at all comes with the deck, unless another owned deck already took the
     * copy: that is missing, and said (missing()). "ask": the careful way until the player answers: only set aside, nothing added.
     */
    void settle(Deck d, String how, CollectionCards db) {
        letGo(d, false);
        d.how = how;
        // exact versions first over the whole deck, so a deck with two lines of one card can't take the other line's copy
        for (Want w : d.wants) {
            int need = w.count();
            if (!how.equals("out")) need -= reserve(d, w.card(), need);
            if (need == 0 || how.equals("ask")) continue;
            if (how.equals("in") && !db.basic(w.card().name()) && count(w.card().name(), p -> p.deck() != 0 && p.deck() != d.id && p.from() != DECK) > 0) continue;
            add(new Pile(w.card(), "", d.id, DECK), need);
        }
    }

    /** Cards on the deck's list that it has no copy of: name -> how many. */
    Map<String, Integer> missing(Deck d) {
        Map<String, Integer> m = new LinkedHashMap<>();
        d.names().forEach((n, want) -> {
            int has = count(n, p -> p.deck() == d.id);
            if (has < want) m.put(n, want - has);
        });
        return m;
    }

    Deck newDeck(String name, Collection<Want> wants) {
        Deck d = new Deck();
        d.id = nextId++;
        d.name = name;
        d.at = System.currentTimeMillis();
        d.wants.addAll(wants);
        decks.put(d.id, d);
        return d;
    }

    // ------------------------------------------------------------------ the proof

    /** Throws when a pile is empty or negative, stands under a wrong name or in a deck that isn't there, or a deck holds more than its list. */
    void check() {
        for (var c : cards.entrySet()) {
            if (c.getValue().isEmpty()) throw new IllegalStateException("empty entry: " + c.getKey());
            Map<Integer, Integer> inDeck = new HashMap<>();
            for (var e : c.getValue().entrySet()) {
                Pile p = e.getKey();
                if (e.getValue() <= 0) throw new IllegalStateException("count " + e.getValue() + ": " + p);
                if (!p.card().name().equals(c.getKey())) throw new IllegalStateException("filed under " + c.getKey() + ": " + p);
                if (p.from() < LIST || p.from() > DECK || p.deck() == 0 && p.from() == DECK) throw new IllegalStateException("where does it come from? " + p);
                if (p.deck() == 0) continue;
                if (!decks.containsKey(p.deck())) throw new IllegalStateException("in a deck that isn't there: " + p);
                inDeck.merge(p.deck(), e.getValue(), Integer::sum);
            }
            for (var e : inDeck.entrySet()) {
                int want = 0;
                for (Want w : decks.get(e.getKey()).wants) if (w.card().name().equals(c.getKey())) want += w.count();
                if (e.getValue() > want) throw new IllegalStateException(decks.get(e.getKey()).name + " holds " + e.getValue() + " " + c.getKey() + ", its list has " + want);
            }
        }
    }

    // ------------------------------------------------------------------ file

    JsonObject json() {
        JsonObject o = new JsonObject();
        o.addProperty("version", 1);
        o.addProperty("rev", rev);
        o.addProperty("nextId", nextId);
        JsonArray c = new JsonArray();
        for (var e : piles(p -> true)) {
            JsonArray a = json(e.getKey().card());
            a.add(e.getKey().binder());
            a.add(e.getKey().deck());
            a.add(e.getKey().from());
            a.add(e.getValue());
            c.add(a);
        }
        o.add("cards", c);
        JsonArray ds = new JsonArray();
        for (Deck d : decks.values()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", d.id);
            j.addProperty("name", d.name);
            j.addProperty("file", d.file);
            j.addProperty("precon", d.precon);
            j.addProperty("locked", d.locked);
            j.addProperty("how", d.how);
            j.addProperty("by", d.by);
            j.addProperty("likely", d.likely);
            j.addProperty("source", d.source);
            j.addProperty("have", d.have);
            j.addProperty("of", d.of);
            j.addProperty("same", d.same);
            j.addProperty("at", d.at);
            JsonArray w = new JsonArray();
            for (Want x : d.wants) {
                JsonArray a = json(x.card());
                a.add(x.commander() ? 1 : 0);
                a.add(x.count());
                w.add(a);
            }
            j.add("wants", w);
            ds.add(j);
        }
        o.add("decks", ds);
        o.add("imports", array(imports));
        o.add("problems", array(problems));
        JsonObject i = new JsonObject();
        ids.forEach(i::addProperty);
        o.add("ids", i);
        java.util.TreeMap<Long, JsonArray> when = new java.util.TreeMap<>();   // {time: [names]}: an import is one time
        added.forEach((n, t) -> when.computeIfAbsent(t, k -> new JsonArray()).add(n));
        JsonObject a = new JsonObject();
        when.forEach((t, n) -> a.add("" + t, n));
        o.add("added", a);
        return o;
    }

    private static JsonArray array(List<JsonObject> l) {
        JsonArray a = new JsonArray();
        l.forEach(a::add);
        return a;
    }

    private static JsonArray json(Card c) {
        JsonArray a = new JsonArray();
        for (String s : new String[] {c.name(), c.set(), c.number(), c.finish(), c.cond(), c.lang(), c.notes()}) a.add(s);
        a.add(c.sure() ? 1 : 0);
        a.add(c.id());
        return a;
    }

    private static Card card(JsonArray a) {
        return new Card(a.get(0).getAsString(), a.get(1).getAsString(), a.get(2).getAsString(), a.get(3).getAsString(), a.get(4).getAsString(),
                a.get(5).getAsString(), a.get(6).getAsString(), a.get(7).getAsInt() == 1, a.get(8).getAsString());
    }

    /** Throws on a file that isn't ours, is cut off, or breaks the rule. */
    static CollectionState read(JsonObject o) {
        if (o.get("version").getAsInt() > 1) throw new IllegalStateException("this collection was saved by a newer Nenuco");
        CollectionState s = new CollectionState();
        s.rev = o.get("rev").getAsLong();
        s.nextId = o.get("nextId").getAsInt();
        for (JsonElement e : o.getAsJsonArray("cards")) {
            JsonArray a = e.getAsJsonArray();
            s.add(new Pile(card(a), a.get(9).getAsString(), a.get(10).getAsInt(), a.get(11).getAsInt()), a.get(12).getAsInt());
        }
        for (JsonElement e : o.getAsJsonArray("decks")) {
            JsonObject j = e.getAsJsonObject();
            Deck d = new Deck();
            d.id = j.get("id").getAsInt();
            d.name = j.get("name").getAsString();
            d.file = j.get("file").getAsString();
            d.precon = j.get("precon").getAsString();
            d.locked = j.get("locked").getAsBoolean();
            d.how = j.get("how").getAsString();
            d.by = j.get("by").getAsString();
            d.likely = j.get("likely").getAsString();
            d.source = j.get("source").getAsString();
            d.have = j.get("have").getAsInt();
            d.of = j.get("of").getAsInt();
            d.same = j.get("same").getAsInt();
            d.at = j.get("at").getAsLong();
            for (JsonElement w : j.getAsJsonArray("wants")) {
                JsonArray a = w.getAsJsonArray();
                d.wants.add(new Want(card(a), a.get(10).getAsInt(), a.get(9).getAsInt() == 1));
            }
            s.decks.put(d.id, d);
        }
        for (JsonElement e : o.getAsJsonArray("imports")) s.imports.add(e.getAsJsonObject());
        for (JsonElement e : o.getAsJsonArray("problems")) s.problems.add(e.getAsJsonObject());
        for (var e : o.getAsJsonObject("ids").entrySet()) s.ids.put(e.getKey(), e.getValue().getAsString());
        // a file from before this was kept, or one an older version wrote since, has none: that is no reason to refuse it
        if (o.has("added") && o.get("added").isJsonObject()) for (var e : o.getAsJsonObject("added").entrySet())
            if (e.getKey().matches("\\d{1,12}") && e.getValue().isJsonArray()) for (JsonElement n : e.getValue().getAsJsonArray()) if (s.cards.containsKey(n.getAsString())) s.added.put(n.getAsString(), Long.parseLong(e.getKey()));
        s.check();
        return s;
    }

    /** The same cards at the same places, the same decks, imports and open lines (all but the running number of the save). */
    boolean same(CollectionState o) {
        return cards.equals(o.cards) && imports.equals(o.imports) && problems.equals(o.problems) && ids.equals(o.ids) && json().get("decks").equals(o.json().get("decks"));
    }
}
