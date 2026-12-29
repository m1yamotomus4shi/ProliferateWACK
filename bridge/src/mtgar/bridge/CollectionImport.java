// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * My Collection: puts what CollectionReader read into the collection. It works on a copy (CollectionStore), so a preview is the
 * same run without the save. This is where a card could be counted twice, so every way in is here: a list on top of the old one
 * ("add"), a newer list instead of the old one ("replace"), decks inside the list, decks beside it, decks owned before the list came.
 */
final class CollectionImport {
    static final class Opts {
        boolean replace, again;                             // again: yes, a second time
        String added = "";                                  // cards added by hand: "" = keep what the new list doesn't have | "drop" (replace) | "more" (first list: they are other copies)
        Map<String, String> answers = Map.of();             // deck name -> "in" | "out"
    }

    private final CollectionState s;
    private final CollectionCards db;
    private final CollectionReader.Read r;
    private final Opts o;
    private final List<String> said = new ArrayList<>();
    private final JsonArray sameDecks = new JsonArray();
    /** Decks to compare with the list now, and what to do with the verdict. */
    private final Map<CollectionState.Deck, java.util.function.Function<CollectionMatch.Verdict, String>> open = new LinkedHashMap<>();

    CollectionImport(CollectionState s, CollectionCards db, CollectionReader.Read r, Opts o) { this.s = s; this.db = db; this.r = r; this.o = o; }

    /** Changes s. ok = false: nothing was done, and the text says what to answer. */
    JsonObject run() {
        if (!r.balanced()) throw new IllegalStateException("copies lost while reading: " + r.cards + " in the file, " + (r.rowCards() + r.deckCards() + r.bad() + r.out()) + " accounted for");
        String print = fingerprint();
        if (r.rowCards() + r.deckCards() + r.bad() == 0) return no("empty", r.out() > 0 ? "Only lists that don't count as owned cards were in there (" + String.join(", ", r.leftOut.keySet()) + ")." : r.notes.isEmpty() ? "No cards found in there." : String.join(" ", r.notes));
        if (!o.again && !o.replace) {
            for (JsonObject i : s.imports) if (i.get("print").getAsString().equals(print)) {
                JsonObject no = no("sameFile", "You already added this list on " + day(i.get("at").getAsLong()) + " (" + cards(i.get("imported").getAsInt()) + "). Nothing was added again.");
                no.addProperty("at", i.get("at").getAsLong());
                return no;
            }
            int[] n = overlap();
            if (r.rowCards() > 0 && n[1] >= 100 && n[0] >= 0.5 * n[1] && n[0] >= 0.5 * n[2]) {   // most of the old list, too: a booster box on top of a big list is no copy of it
                JsonObject no = no("newer", fmt(n[0]) + " of the " + fmt(n[1]) + " cards in this list are in your collection already. It looks like a newer copy of the same list. Replace the old list with it, or add every card a second time?");
                no.addProperty("have", n[0]);
                no.addProperty("of", n[1]);
                return no;
            }
        }
        int before = s.total(p -> true);
        JsonObject added = r.ours ? null : handAdded();
        r.ids.forEach(s.ids::putIfAbsent);
        if (o.replace) dropList();
        for (CollectionReader.Row x : r.rows) s.add(new CollectionState.Pile(x.card(), x.binder(), 0, x.from()), x.count());
        if (added != null) settleAdded();
        decksInFile();
        if (o.replace && r.ours) said.add("Your collection is exactly as in this file now.");
        else decksBefore();
        CollectionMatch.decide(s, db, new ArrayList<>(open.keySet()), (d, v) -> open.get(d).apply(v));
        problems();
        JsonObject i = new JsonObject();
        i.addProperty("id", s.nextId++);
        i.addProperty("at", System.currentTimeMillis());
        i.addProperty("print", print);
        i.addProperty("mode", o.replace ? "replace" : "add");
        i.addProperty("app", r.app);
        JsonArray files = new JsonArray();
        r.files.forEach(files::add);
        i.add("files", files);
        i.addProperty("cards", r.cards);
        i.addProperty("imported", r.rowCards() + r.deckCards());
        i.addProperty("notRecognised", r.bad() - r.tokens());
        i.addProperty("tokens", r.tokens());
        i.addProperty("leftOut", r.out());
        s.imports.add(i);
        s.check();

        JsonObject out = i.deepCopy();
        out.remove("print");
        out.addProperty("ok", true);
        out.addProperty("bulk", r.rowCards());
        out.addProperty("inDeckLists", r.deckCards());
        JsonObject left = new JsonObject();
        r.leftOut.forEach(left::addProperty);
        out.add("leftOutLists", left);
        out.addProperty("notSure", r.rows.stream().filter(x -> !x.card().sure()).mapToInt(CollectionReader.Row::count).sum() + r.decks.stream().flatMap(d -> d.rows.stream()).filter(x -> !x.card().sure()).mapToInt(CollectionReader.Row::count).sum());
        out.addProperty("before", before);
        out.addProperty("after", s.total(p -> true));
        if (added != null) out.add("added", added);
        out.add("lists", counts(r.lists));
        out.add("folderDecks", counts(r.folderDecks));
        out.add("sameDecks", sameDecks);
        JsonArray notes = new JsonArray();
        r.notes.forEach(notes::add);
        said.forEach(notes::add);
        out.add("notes", notes);
        out.addProperty("text", fmt(r.cards) + (r.cards == 1 ? " card" : " cards") + " in your file, " + fmt(r.rowCards() + r.deckCards()) + " imported"
                + (r.bad() > r.tokens() ? ", " + fmt(r.bad() - r.tokens()) + " not recognized" : "") + (r.tokens() > 0 ? ", " + fmt(r.tokens()) + (r.tokens() == 1 ? " token" : " tokens") + " (not kept)" : "") + (r.out() > 0 ? ", " + fmt(r.out()) + " left out (" + String.join(", ", r.leftOut.keySet()) + ")" : "") + ".");
        return out;
    }

    private static JsonArray counts(Map<String, Integer> m) {
        JsonArray a = new JsonArray();
        m.forEach((n, c) -> { JsonObject x = new JsonObject(); x.addProperty("name", n); x.addProperty("cards", c); a.add(x); });
        return a;
    }

    private static JsonObject no(String why, String text) {
        JsonObject n = new JsonObject();
        n.addProperty("ok", false);
        n.addProperty("why", why);
        n.addProperty("error", text);
        return n;
    }

    // ------------------------------------------------------------------ the same list again?

    private String fingerprint() {
        TreeMap<String, Integer> all = new TreeMap<>();
        for (CollectionReader.Row x : r.rows) all.merge(x.card() + "|" + x.binder(), x.count(), Integer::sum);
        for (CollectionReader.DeckIn d : r.decks) for (CollectionReader.Row x : d.rows) all.merge(x.card() + "|deck " + d.name, x.count(), Integer::sum);
        for (CollectionReader.Problem p : r.problems) all.merge("?" + p.text(), p.count(), Integer::sum);
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(all.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new java.math.BigInteger(1, java.util.Arrays.copyOf(h, 12)).toString(16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String version(CollectionState.Card c) { return c.name() + (c.set().isEmpty() ? "" : "|" + c.set() + "|" + CollectionCards.num(c.number())); }

    /** {copies of this list we have already, copies in this list, copies of the lists before}. */
    private int[] overlap() {
        Map<String, Integer> have = new HashMap<>(), here = new HashMap<>();
        int old = 0;
        for (var e : s.piles(p -> true)) { have.merge(version(e.getKey().card()), e.getValue(), Integer::sum); if (e.getKey().from() == CollectionState.LIST || e.getKey().deck() != 0 && s.decks.get(e.getKey().deck()).source.equals("list")) old += e.getValue(); }
        for (CollectionReader.Row x : r.rows) here.merge(version(x.card()), x.count(), Integer::sum);
        for (CollectionReader.DeckIn d : r.decks) if (d.fromList) for (CollectionReader.Row x : d.rows) here.merge(version(x.card()), x.count(), Integer::sum);
        int all = 0, twice = 0;
        for (var e : here.entrySet()) { all += e.getValue(); twice += Math.min(e.getValue(), have.getOrDefault(e.getKey(), 0)); }
        return new int[] {twice, all, old};
    }

    // ------------------------------------------------------------------ replace

    /** The old list goes, also the copies decks had taken from it (decksBefore gives them the new ones). Cards added by hand stay (settleAdded). */
    private void dropList() {
        if (r.ours) {   // our own file has everything: nothing of the old state stays
            Map<String, Integer> here = new HashMap<>();
            for (CollectionReader.Row x : r.rows) here.merge(x.card().name(), x.count(), Integer::sum);
            for (CollectionReader.DeckIn d : r.decks) for (CollectionReader.Row x : d.rows) here.merge(x.card().name(), x.count(), Integer::sum);
            int gone = 0;
            for (String n : s.cards.keySet()) gone += Math.max(0, s.owned(n) - here.getOrDefault(n, 0));
            if (gone > 0) said.add(cards(gone) + " you have now " + (gone == 1 ? "isn't" : "aren't") + " in this file and " + (gone == 1 ? "goes" : "go") + " with the old list.");
            s.cards.clear();
            s.decks.clear();
        }
        for (var e : s.piles(p -> p.from() == CollectionState.LIST)) s.remove(e.getKey(), e.getValue());
        s.imports.clear();
        s.problems.clear();
    }

    /** Card name -> copies added by hand that the new list has as well. */
    private final Map<String, Integer> covered = new HashMap<>();

    /**
     * Cards the player added here by hand, when a list takes the old one's place or is the first one. A copy the list has more of than
     * the old one had is that same card, written down there too: it counts once. The others stay, unless the player says no. null = no such cards.
     */
    private JsonObject handAdded() {
        boolean first = !o.replace && s.total(p -> p.from() == CollectionState.LIST) == 0 && r.rowCards() > 0;
        if (!o.replace && !first) return null;
        Map<String, Integer> now = new HashMap<>();
        for (CollectionReader.Row x : r.rows) now.merge(x.card().name(), x.count(), Integer::sum);
        for (CollectionReader.DeckIn d : r.decks) if (d.fromList) for (CollectionReader.Row x : d.rows) now.merge(x.card().name(), x.count(), Integer::sum);
        int all = 0, both = 0;
        for (String n : s.cards.keySet()) {
            int hand = s.count(n, p -> p.from() == CollectionState.HAND);
            if (hand == 0) continue;
            int same = Math.min(hand, Math.max(0, now.getOrDefault(n, 0) - s.count(n, p -> p.from() == CollectionState.LIST)));
            all += hand;
            both += same;
            if (same > 0) covered.put(n, same);
        }
        if (all == 0 || first && both == 0) return null;
        JsonObject a = new JsonObject();
        a.addProperty("cards", all);
        a.addProperty("inList", both);
        a.addProperty("others", all - both);
        a.addProperty("first", first);
        boolean drop = o.replace && o.added.equals("drop"), more = first && o.added.equals("more");
        a.addProperty("answer", drop ? "drop" : more ? "more" : "");
        if (more) covered.clear();
        else if (both > 0) said.add(cards(both) + " you had added by hand " + (both == 1 ? "is" : "are") + " in this list too, so " + (both == 1 ? "it counts" : "they count") + " once.");
        if (o.replace && all > both) said.add(cards(all - both) + " you had added by hand " + (all - both == 1 ? "isn't" : "aren't") + " in the new list and " + (drop ? "went out with the old one." : all - both == 1 ? "stays." : "stay."));
        return a;
    }

    /** The list's rows are in: the copies it has as well go; one that sits in a deck is swapped for the list's copy there. */
    private void settleAdded() {
        boolean drop = o.replace && o.added.equals("drop");
        for (String n : new ArrayList<>(s.cards.keySet())) {
            int go = drop ? Integer.MAX_VALUE : covered.getOrDefault(n, 0);
            if (go == 0) continue;
            List<Map.Entry<CollectionState.Pile, Integer>> hand = new ArrayList<>(s.cards.get(n).entrySet().stream().filter(e -> e.getKey().from() == CollectionState.HAND).map(e -> Map.entry(e.getKey(), e.getValue())).toList());
            List<CollectionState.Card> list = s.cards.get(n).keySet().stream().filter(p -> p.from() == CollectionState.LIST).map(CollectionState.Pile::card).toList();
            // the same version first, a free copy before one in a deck
            hand.sort(java.util.Comparator.comparingInt(e -> (list.stream().anyMatch(c -> c.samePrint(e.getKey().card())) ? 0 : 2) + (e.getKey().deck() == 0 ? 0 : 1)));
            for (var e : hand) {
                int k = Math.min(go, e.getValue());
                if (k == 0) break;
                s.remove(e.getKey(), k);
                if (go != Integer.MAX_VALUE) go -= k;
                if (e.getKey().deck() != 0) s.reserve(s.decks.get(e.getKey().deck()), e.getKey().card(), k);
            }
        }
    }

    // ------------------------------------------------------------------ decks

    private static List<CollectionState.Want> wants(CollectionReader.DeckIn d) {
        Map<CollectionState.Card, int[]> m = new LinkedHashMap<>();
        for (CollectionReader.Row x : d.rows) { int[] n = m.computeIfAbsent(x.card(), k -> new int[2]); n[0] += x.count(); if (x.commander()) n[1] = 1; }
        for (CollectionState.Want w : d.missing) { int[] n = m.computeIfAbsent(w.card(), k -> new int[2]); n[0] += w.count(); if (w.commander()) n[1] = 1; }
        List<CollectionState.Want> out = new ArrayList<>();
        m.forEach((c, n) -> out.add(new CollectionState.Want(c, n[0], n[1] == 1)));
        return out;
    }

    /** The share of cards (without basic lands) two decks have in common, of the bigger one. */
    static double alike(CollectionCards db, List<CollectionState.Want> a, List<CollectionState.Want> b) {
        Map<String, Integer> x = new HashMap<>(), y = new HashMap<>();
        for (var w : a) if (!db.basic(w.card().name())) x.merge(w.card().name(), w.count(), Integer::sum);
        for (var w : b) if (!db.basic(w.card().name())) y.merge(w.card().name(), w.count(), Integer::sum);
        int both = 0, nx = x.values().stream().mapToInt(n -> n).sum(), ny = y.values().stream().mapToInt(n -> n).sum();
        for (var e : x.entrySet()) both += Math.min(e.getValue(), y.getOrDefault(e.getKey(), 0));
        return Math.max(nx, ny) == 0 ? 0 : (double) both / Math.max(nx, ny);
    }

    private void decksInFile() {
        List<CollectionState.Deck> was = new ArrayList<>(s.decks.values()), seen = new ArrayList<>();
        for (CollectionReader.DeckIn in : r.decks) {
            List<CollectionState.Want> wants = wants(in);
            CollectionState.Deck same = null, twin = null;
            for (CollectionState.Deck d : was) {
                if (seen.contains(d)) continue;
                double a = alike(db, d.wants, wants);
                if (d.name.equalsIgnoreCase(in.name) && a >= 0.5) same = d;
                else if (a >= 0.95 && twin == null) twin = d;
            }
            boolean told = o.answers.containsKey(in.name);
            if (same == null && twin != null && o.replace && twin.source.equals("list") && in.fromList) { said.add("\"" + twin.name + "\" is now called \"" + in.name + "\"."); twin.name = in.name; same = twin; }
            if (same == null && twin != null && !told && !o.again) {
                JsonObject t = new JsonObject();
                t.addProperty("name", in.name);
                t.addProperty("like", twin.name);
                sameDecks.add(t);
                said.add("\"" + in.name + "\" has the same cards as your deck \"" + twin.name + "\", so it was not counted a second time. Do you own two of them? Then add it again and say so.");
                continue;
            }
            if (same != null) {
                seen.add(same);
                boolean exactly = alike(db, same.wants, wants) == 1;
                if (!(o.replace && in.fromList)) {
                    if (exactly) said.add("\"" + same.name + "\" is one of your decks already. Its cards were not counted again.");
                    else change(same, wants, said);
                    continue;
                }
                s.letGo(same, false);   // a newer list with this deck in it: the file knows its cards
                same.wants = wants;
                same.source = "list";
                fromFile(same, in);
                continue;
            }
            String name = in.name.isBlank() ? "Deck" : in.name, base = name;
            for (int k = 2; nameTaken(name); k++) name = base + " " + k;
            CollectionState.Deck d = s.newDeck(name, wants);
            seen.add(d);
            d.source = in.fromList ? "list" : "";
            d.locked = !in.open;
            d.file = in.linked;
            if (in.prior.equals("exact")) {
                d.by = "file";
                int brought = in.rows.stream().filter(x -> x.from() == CollectionState.DECK && !db.basic(x.card().name())).mapToInt(CollectionReader.Row::count).sum(), listed = in.rows.stream().filter(x -> x.from() != CollectionState.DECK).mapToInt(CollectionReader.Row::count).sum();
                d.how = brought > listed ? "out" : "in";
                for (CollectionReader.Row x : in.rows) s.add(new CollectionState.Pile(x.card(), x.binder(), d.id, x.from()), x.count());
            } else fromFile(d, in);
        }
        if (!o.replace || !r.listKnowsDecks) return;
        for (CollectionState.Deck d : was) {
            if (seen.contains(d) || !d.source.equals("list")) continue;
            s.letGo(d, false);
            s.decks.remove(d.id);
            said.add("The new list has no deck \"" + d.name + "\" any more, so it isn't an owned deck here either.");
        }
    }

    private boolean nameTaken(String n) { return s.decks.values().stream().anyMatch(d -> d.name.equalsIgnoreCase(n)); }

    private void fromFile(CollectionState.Deck d, CollectionReader.DeckIn in) {
        String answer = o.answers.get(in.name);
        if (answer == null && d.by.equals("you")) answer = d.how;
        String how = answer;
        if (how != null && (how.equals("in") || how.equals("out"))) { d.by = "you"; open.put(d, v -> how); return; }
        d.by = "app";
        // ManaBox: binder and deck rows are different copies. Only when all of the deck also lies in a binder somebody has to say so
        if (in.prior.equals("own")) open.put(d, v -> { if (!v.how().equals("in")) return "out"; d.likely = "out"; return "ask"; });
        else open.put(d, CollectionMatch.Verdict::how);
    }

    /** Owned decks that were there before this list: does the new list hold their cards too? */
    private void decksBefore() {
        Map<String, Integer> here = new HashMap<>();
        for (CollectionReader.Row x : r.rows) here.merge(x.card().name(), x.count(), Integer::sum);
        for (CollectionState.Deck d : new ArrayList<>(s.decks.values())) {
            if (open.containsKey(d) || d.by.equals("file") && r.ours) continue;
            int of = 0, got = 0;
            for (var e : d.names().entrySet()) if (!db.basic(e.getKey())) { of += e.getValue(); got += Math.min(e.getValue(), here.getOrDefault(e.getKey(), 0)); }
            double part = of == 0 ? 0 : (double) got / of;
            String was = d.how, by = d.by;
            int had = d.have;
            String told = o.answers.get(d.name);
            if (told != null && (told.equals("in") || told.equals("out")) && (o.replace || part >= 0.5)) {   // answered in the preview
                s.letGo(d, false);
                d.by = "you";
                open.put(d, v -> told);
                continue;
            }
            if (o.replace) {
                // the deck's copies from the old list are gone: give it the new list's, and what isn't in there stays with the deck
                double grown = of == 0 ? 0 : (double) (got - had) / of;
                boolean inBefore = was.equals("in");
                s.letGo(d, false);
                open.put(d, v -> {
                    if (inBefore) return v.how().equals("out") ? "out" : "in";
                    if (was.equals("ask")) return v.how();
                    if (v.how().equals("in")) return by.equals("you") ? "ask" : "in";
                    return v.how().equals("ask") && grown > 0.15 ? "ask" : "out";
                });
            } else if (!was.equals("in") && part >= 0.5) {
                s.letGo(d, false);
                open.put(d, v -> by.equals("you") ? v.how().equals("in") && part >= 0.8 ? "ask" : "out" : v.how());
            }
        }
    }

    /**
     * The deck in paper is this list now. Cards that left it are free again (they are still owned); new ones come from the free cards, and
     * only what isn't there comes with the deck.
     */
    private void change(CollectionState.Deck d, List<CollectionState.Want> wants, List<String> said) { said.add(change(s, db, d, wants)); }

    static String change(CollectionState s, CollectionCards db, CollectionState.Deck d, List<CollectionState.Want> wants) {
        Map<String, Integer> old = d.names();
        List<Map.Entry<CollectionState.Pile, Integer>> held = s.held(d);
        d.wants = new ArrayList<>(wants);
        Map<String, Integer> now = d.names(), left = new HashMap<>(now);
        for (var e : held) {
            int keep = Math.min(e.getValue(), left.getOrDefault(e.getKey().card().name(), 0));
            left.merge(e.getKey().card().name(), -keep, Integer::sum);
            if (e.getValue() > keep) s.move(e.getKey(), e.getKey().to(0), e.getValue() - keep);
        }
        fill(s, db, d, !d.how.equals("ask"));
        int in = 0, out = 0;
        for (var e : now.entrySet()) in += Math.max(0, e.getValue() - old.getOrDefault(e.getKey(), 0));
        for (var e : old.entrySet()) out += Math.max(0, e.getValue() - now.getOrDefault(e.getKey(), 0));
        return "\"" + d.name + "\" was brought up to date: " + in + " in, " + out + " out" + (out > 0 ? " (back to your free cards)" : "") + ".";
    }

    /** Gives a deck what it still lacks: free copies first; bring = the rest comes with the deck unless another deck took the listed copy. */
    static void fill(CollectionState s, CollectionCards db, CollectionState.Deck d, boolean bring) {
        for (var e : s.missing(d).entrySet()) {
            int need = e.getValue();
            for (CollectionState.Want w : d.wants) {
                if (need == 0 || !w.card().name().equals(e.getKey())) continue;
                need -= s.reserve(d, w.card(), Math.min(need, w.count()));
                if (need == 0 || !bring) continue;
                if (!db.basic(e.getKey()) && s.count(e.getKey(), p -> p.deck() != 0 && p.deck() != d.id && p.from() != CollectionState.DECK) > 0) break;
                int k = Math.min(need, w.count());
                s.add(new CollectionState.Pile(w.card(), "", d.id, CollectionState.DECK), k);
                need -= k;
            }
        }
    }

    // ------------------------------------------------------------------ lines not recognised

    private void problems() {
        for (CollectionReader.Problem p : r.problems) {
            JsonObject x = new JsonObject();
            x.addProperty("id", s.nextId++);
            x.addProperty("file", p.file());
            x.addProperty("line", p.line());
            x.addProperty("text", p.text().length() > 300 ? p.text().substring(0, 300) : p.text());
            x.addProperty("count", p.count());
            x.addProperty("kind", p.kind());
            x.addProperty("reason", p.reason());
            if (p.name() != null) x.addProperty("name", p.name());
            if (p.rest() != null) {
                CollectionState.Card c = p.rest().card();
                String[] f = {"set", c.set(), "number", c.number(), "finish", c.finish(), "cond", c.cond(), "lang", c.lang(), "notes", c.notes(), "id0", c.id(), "binder", p.rest().binder()};
                for (int i = 0; i < f.length; i += 2) if (!f[i + 1].isEmpty()) x.addProperty(f[i], f[i + 1]);
            }
            s.problems.add(x);
        }
    }

    static String fmt(int n) { return String.format(java.util.Locale.US, "%,d", n); }
    static String cards(int n) { return fmt(n) + (n == 1 ? " card" : " cards"); }
    static String day(long at) { return new java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US).format(new java.util.Date(at)); }
}
