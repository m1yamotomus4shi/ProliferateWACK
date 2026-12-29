// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * My Collection: a deck on paper and a deck saved in the app seen as one. Which saved list an owned deck is, how many cards of a saved deck
 * the player owns, and how a deck plays. Bracket, price and plan are the ones the Deck Library and the Deck Lab show (BracketAnalyzer,
 * OptimizerOnline.value, Optimizer): nothing is worked out a second way here. Only reads.
 */
final class CollectionDecks {
    interface Ask { JsonObject of(JsonObject deck) throws Exception; }   // {file} | {precon} | {text, name}
    interface Wants { List<CollectionState.Want> of(String name, String file) throws IOException; }

    /** The deck files of the player's; the bracket and the plan as other screens get them. Replaced in tests. */
    java.util.function.Supplier<List<String>> files;
    Ask bracket = d -> null, study = d -> null;
    private final File myDecks;
    private final Wants read;

    CollectionDecks(File myDecks, Wants read) {
        this.myDecks = myDecks;
        this.read = read;
        files = () -> {
            String[] l = myDecks == null ? null : myDecks.list((d, n) -> !n.startsWith(".") && n.matches("(?i).+\\.(txt|dck|dec)$") && !n.equalsIgnoreCase("README.txt"));
            return l == null ? List.of() : List.of(l);
        };
    }

    // ------------------------------------------------------------------ the saved lists

    private record Kept(long at, long size, List<CollectionState.Want> wants) {}
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();

    /** The cards of a saved deck; read again only when the file changed. Empty = not readable as a deck. */
    List<CollectionState.Want> wants(String file) {
        File f = new File(myDecks, file);
        Kept k = kept.get(file);
        if (k != null && k.at == f.lastModified() && k.size == f.length()) return k.wants;
        List<CollectionState.Want> w;
        long at = f.lastModified(), size = f.length();
        try { w = read.of(CollectionReader.title(file), file); } catch (IOException | RuntimeException e) { w = List.of(); }
        if (kept.size() > 1000) kept.clear();
        kept.put(file, new Kept(at, size, w));
        return w;
    }

    /** Owned deck -> its saved list: the file it was marked from, else one with the same cards that no other owned deck has. */
    Map<Integer, String> links(CollectionState s, CollectionCards db) {
        Map<Integer, String> out = new HashMap<>();
        List<String> all = files.get();
        Set<String> taken = new HashSet<>();
        List<CollectionState.Deck> open = new ArrayList<>();
        for (CollectionState.Deck d : s.decks.values()) {
            String f = d.file.isEmpty() ? null : all.stream().filter(x -> x.equalsIgnoreCase(d.file)).findFirst().orElse(null);
            if (f != null) { out.put(d.id, f); taken.add(f); } else open.add(d);
        }
        for (CollectionState.Deck d : open) {
            String best = null;
            double most = 0.95;
            for (String f : all) {
                if (taken.contains(f)) continue;
                double a = CollectionImport.alike(db, d.wants, wants(f));
                if (a > most || a == most && best == null || a == most && CollectionReader.title(f).equalsIgnoreCase(d.name)) { most = a; best = f; }
            }
            if (best != null) { out.put(d.id, best); taken.add(best); }
        }
        return out;
    }

    // ------------------------------------------------------------------ how many of its cards there are, and their price

    /** {of, have, free, value}: have counts every copy the player owns wherever it is, free only those in no deck; basic lands are always there. */
    static JsonObject have(CollectionState s, CollectionCards db, List<CollectionState.Want> wants) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (CollectionState.Want w : wants) m.merge(w.card().name(), w.count(), Integer::sum);
        int of = 0, have = 0, free = 0;
        for (var e : m.entrySet()) {
            boolean basic = db.basic(e.getKey());
            of += e.getValue();
            have += basic ? e.getValue() : Math.min(e.getValue(), s.owned(e.getKey()));
            free += basic ? e.getValue() : Math.min(e.getValue(), s.free(e.getKey()));
        }
        JsonObject o = new JsonObject();
        o.addProperty("of", of);
        o.addProperty("have", have);
        o.addProperty("free", free);
        JsonObject v = OptimizerOnline.value(m, false, null);
        if (v.get("priced").getAsInt() > 0) o.addProperty("value", v.get("total").getAsDouble());
        return o;
    }

    /** Where the cards of a deck that is no paper deck lie: [{binder | deck + name | missing: true, count, cards: [names]}], free ones first; basic lands aside. */
    static JsonArray places(CollectionState s, CollectionCards db, List<CollectionState.Want> wants) {
        Map<String, Integer> need = new LinkedHashMap<>();
        for (CollectionState.Want w : wants) if (!db.basic(w.card().name())) need.merge(w.card().name(), w.count(), Integer::sum);
        Map<String, JsonObject> at = new LinkedHashMap<>();
        for (boolean free : new boolean[] {true, false}) for (var n : need.entrySet()) for (var e : s.cards.getOrDefault(n.getKey(), Map.of()).entrySet()) {
            CollectionState.Pile p = e.getKey();
            int k = Math.min(e.getValue(), n.getValue());
            if (k < 1 || (p.deck() == 0) != free) continue;
            n.setValue(n.getValue() - k);
            JsonObject o = at.computeIfAbsent(free ? "b" + p.binder() : "d" + p.deck(), x -> { JsonObject y = new JsonObject(); if (p.deck() == 0) y.addProperty("binder", p.binder()); else { y.addProperty("deck", p.deck()); y.addProperty("name", s.decks.get(p.deck()).name); } return y; });
            put(o, n.getKey(), k);
        }
        JsonObject none = new JsonObject();
        none.addProperty("missing", true);
        need.forEach((n, k) -> { if (k > 0) put(none, n, k); });
        JsonArray out = new JsonArray();
        at.values().stream().sorted(java.util.Comparator.comparing((JsonObject o) -> o.has("deck")).thenComparing(o -> -o.get("count").getAsInt())).forEach(out::add);
        if (none.has("count")) out.add(none);
        return out;
    }
    private static void put(JsonObject o, String name, int k) {
        o.addProperty("count", (o.has("count") ? o.get("count").getAsInt() : 0) + k);
        if (!o.has("cards")) o.add("cards", new JsonArray());
        o.getAsJsonArray("cards").add(k > 1 ? k + " " + name : name);
    }

    private volatile CollectionState haveOf;
    private final Map<String, JsonObject> haves = new ConcurrentHashMap<>();

    /** Every saved deck: {"decks": {file: {of, have, free, value?}}}. */
    JsonObject all(CollectionState s, CollectionCards db) {
        if (haveOf != s) { haves.clear(); haveOf = s; }
        JsonObject out = new JsonObject(), decks = new JsonObject();
        for (String f : files.get()) {
            List<CollectionState.Want> w = wants(f);
            if (w.isEmpty()) continue;
            File at = new File(myDecks, f);
            decks.add(f, haves.computeIfAbsent(f + "|" + at.lastModified() + "|" + ScryfallBulk.cardsAt(), k -> have(s, db, w)));
        }
        out.add("decks", decks);
        return out;
    }

    // ------------------------------------------------------------------ how it plays

    private final Map<String, JsonObject> plays = new ConcurrentHashMap<>();

    /** q = {file} | {precon} | {text, name}: {bracket: as on the tiles, plays: {plan, about, strong, low, text}}. */
    JsonObject about(JsonObject q) throws Exception {
        File f = q.has("file") ? new File(myDecks, CollectionApi.str(q, "file")) : null;
        String key = q + (f == null ? "" : "|" + f.lastModified() + "|" + f.length());
        JsonObject o = plays.get(key);
        if (o == null) {
            o = new JsonObject();
            JsonObject b = bracket.of(q.deepCopy());
            if (b != null && b.has("bracket")) o.add("bracket", BracketAnalyzer.brief(b));
            JsonObject r = study.of(q.deepCopy());
            if (r != null && r.has("rings")) o.add("plays", words(r));
            if (plays.size() > 300) plays.clear();
            if (o.size() > 0) plays.put(key, o);
        }
        return o.deepCopy();
    }

    private static final Map<String, String> RING = Map.of("draw", "card draw", "ramp", "ramp", "lands", "lands", "interaction", "removal", "wipes", "board wipes", "protection", "protection", "curve", "cheap early plays");

    /** The Optimize tab's answer (its style and its rings: Strong, OK, Low) in two plain sentences. */
    static JsonObject words(JsonObject r) {
        JsonObject o = new JsonObject(), st = r.getAsJsonObject("style");
        String about = CollectionApi.str(st, "blurb");
        List<String> strong = new ArrayList<>(), low = new ArrayList<>();
        for (JsonElement e : r.getAsJsonArray("rings")) {
            JsonObject x = e.getAsJsonObject();
            String name = RING.get(CollectionApi.str(x, "id")), word = CollectionApi.str(x, "word");
            if (name == null) continue;
            if (word.equals("Strong")) strong.add(name); else if (word.equals("Low")) low.add(name);
        }
        o.addProperty("plan", CollectionApi.str(st, "label"));
        o.addProperty("about", about);
        o.add("strong", array(strong));
        o.add("low", array(low));
        String t = about;
        if (!strong.isEmpty()) t += " Strong on " + list(strong) + ".";
        if (!low.isEmpty()) t += " Low on " + list(low) + ".";
        o.addProperty("text", t.trim());
        return o;
    }
    private static JsonArray array(List<String> l) { JsonArray a = new JsonArray(); l.forEach(a::add); return a; }
    private static String list(List<String> l) { return l.size() == 1 ? l.get(0) : String.join(", ", l.subList(0, l.size() - 1)) + " and " + l.get(l.size() - 1); }
}
