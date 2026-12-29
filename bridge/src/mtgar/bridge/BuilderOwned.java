// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Deck Builder + My Collection: which paper cards a new deck may use, and where each one lies. Only reads: nothing is ever moved or
 * set aside here. Free copies first (bulk, then binders), then copies in the owned decks the player ticked. A locked deck is never used,
 * even when it is ticked. Every pile of the collection is one place, so a copy can't be counted twice.
 */
final class BuilderOwned {
    /** Copies of one version at one place. deck = 0: free. */
    record Place(int deck, String deckName, String binder, CollectionState.Card card, int count) {}

    final Map<String, List<Place>> places = new HashMap<>();
    final Map<String, Integer> counts = new HashMap<>();
    private final Map<String, Set<String>> kept = new HashMap<>();   // card -> the decks that stay whole and hold a copy
    final Map<Integer, CollectionState.Deck> decks = new LinkedHashMap<>();
    private final Map<Integer, Integer> sizes = new HashMap<>();   // deck -> paper cards in it
    final List<String> changed = new ArrayList<>();
    private Set<Integer> ticked;
    private boolean open;
    private CollectionState from;
    private static volatile BuilderOwned last;    // the same collection and decks as a moment ago: no need to sort 40,000 cards again

    private BuilderOwned() {}

    /** ticked = ids of owned decks that may be used, open = every unlocked one. */
    static BuilderOwned of(CollectionState s, Collection<Integer> ticked, boolean open) {
        Set<Integer> want = new TreeSet<>(ticked);
        BuilderOwned o = last;
        if (o != null && o.from == s && o.open == open && o.ticked.equals(want)) return o;
        o = new BuilderOwned();
        o.from = s; o.ticked = want; o.open = open;
        if (open) for (CollectionState.Deck d : s.decks.values()) if (!d.locked) o.decks.put(d.id, d);
        for (int id : want) {
            CollectionState.Deck d = s.decks.get(id);
            if (d == null) o.changed.add("One of the decks you ticked isn't in your collection any more, so I left it out.");
            else if (d.locked) o.changed.add("\"" + d.name + "\" is locked, so I took no card out of it.");
            else o.decks.put(id, d);
        }
        for (Map.Entry<String, Map<CollectionState.Pile, Integer>> e : s.cards.entrySet()) {
            BuilderPool.Card c = BuilderPool.find(e.getKey());
            String k = BuilderPool.key(c == null ? e.getKey() : c.name);
            for (Map.Entry<CollectionState.Pile, Integer> p : e.getValue().entrySet()) {
                int d = p.getKey().deck();
                if (d != 0) o.sizes.merge(d, p.getValue(), Integer::sum);
                if (d != 0 && (!o.decks.containsKey(d) || c != null && c.basic)) {   // nobody breaks a deck up for basic lands
                    if (c != null && !c.basic && s.decks.containsKey(d)) o.kept.computeIfAbsent(k, x -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER)).add(s.decks.get(d).name);
                    continue;
                }
                o.places.computeIfAbsent(k, x -> new ArrayList<>()).add(new Place(d, d == 0 ? "" : o.decks.get(d).name, p.getKey().binder(), p.getKey().card(), p.getValue()));
                o.counts.merge(k, p.getValue(), Integer::sum);
            }
        }
        for (List<Place> l : o.places.values()) l.sort((a, b) -> a.deck != b.deck ? Integer.compare(a.deck, b.deck) : Boolean.compare(!a.binder.isEmpty(), !b.binder.isEmpty()));
        last = o;
        return o;
    }

    /** Its only copies lie in another deck of the player's. */
    boolean onlyInDecks(BuilderPool.Card c) { List<Place> l = places.get(BuilderPool.key(c.name)); return l != null && l.get(0).deck != 0; }

    /** "elsewhere": the player has this card, but only in decks that stay whole (not ticked, or locked). It counts as one to buy, and the page says why. */
    void tellElsewhere(JsonObject o, BuilderPool.Card c) {
        String k = BuilderPool.key(c.name);
        if (counts.getOrDefault(k, 0) > 0 || !kept.containsKey(k)) return;
        JsonArray a = new JsonArray();
        kept.get(k).forEach(a::add);
        o.add("elsewhere", a);
    }

    /** The first n copies, place by place; fewer when there are fewer. */
    List<Place> take(BuilderPool.Card c, int n) {
        List<Place> out = new ArrayList<>();
        for (Place p : places.getOrDefault(BuilderPool.key(c.name), List.of())) {
            if (n <= 0) break;
            int k = Math.min(n, p.count);
            out.add(new Place(p.deck, p.deckName, p.binder, p.card, k));
            n -= k;
        }
        return out;
    }

    /** "from" and "where" of a card in the answer. price: what one more costs, NaN = not known. */
    void tell(JsonObject o, BuilderPool.Card c, int n, double price) {
        JsonArray a = new JsonArray();
        List<String> words = new ArrayList<>();
        int have = 0;
        for (Place p : take(c, n)) {
            JsonObject x = new JsonObject();
            x.addProperty("place", p.deck != 0 ? "deck" : p.binder.isEmpty() ? "bulk" : "binder");
            x.addProperty("count", p.count);
            if (p.deck != 0) { x.addProperty("deck", p.deck); x.addProperty("deckName", p.deckName); }
            else if (!p.binder.isEmpty()) x.addProperty("binder", p.binder);
            if (!p.card.set().isEmpty()) x.addProperty("set", p.card.set());
            if (!p.card.number().isEmpty()) x.addProperty("number", p.card.number());
            if (!p.card.finish().isEmpty()) x.addProperty("finish", p.card.finish());
            a.add(x);
            String w = p.deck != 0 ? "in your deck \"" + p.deckName + "\"" : p.binder.isEmpty() ? "in your bulk" : "in your binder \"" + p.binder + "\"";
            if (!words.contains(w)) words.add(w);
            have += p.count;
        }
        if (have < n) {
            JsonObject x = new JsonObject();
            x.addProperty("place", c.basic ? "any" : "buy");
            x.addProperty("count", n - have);
            a.add(x);
            words.add(c.basic ? (have == 0 ? "any basic lands you have" : n - have + " more: any you have") : "to get" + (Double.isNaN(price) ? "" : ", about " + BuilderWords.money(price)));
        }
        String s = String.join("; ", words);
        o.add("from", a);
        o.addProperty("where", Character.toUpperCase(s.charAt(0)) + s.substring(1) + ".");
    }

    /** What the new deck would take out of other decks if it were built in paper: [{deck, deckName, count, left, cards, text}]. */
    JsonArray takes(DeckBuilder.State s, List<BuilderPool.Card> all) {
        Map<Integer, List<String>> m = new LinkedHashMap<>();
        for (BuilderPool.Card c : all) if (!c.basic) for (Place p : take(c, 1)) if (p.deck != 0) m.computeIfAbsent(p.deck, x -> new ArrayList<>()).add(c.name);
        JsonArray a = new JsonArray();
        for (Map.Entry<Integer, List<String>> e : m.entrySet()) {
            CollectionState.Deck d = decks.get(e.getKey());
            JsonObject x = new JsonObject();
            int n = e.getValue().size(), left = sizes.getOrDefault(d.id, 0);
            x.addProperty("deck", d.id);
            x.addProperty("deckName", d.name);
            x.addProperty("count", n);
            x.addProperty("left", left - n);
            JsonArray cards = new JsonArray();
            e.getValue().forEach(cards::add);
            x.add("cards", cards);
            x.addProperty("text", "Uses " + CollectionImport.cards(n) + " from \"" + d.name + "\"; " + (left - n) + " would be left there. Nothing is moved until you say so.");
            a.add(x);
        }
        return a;
    }
}
