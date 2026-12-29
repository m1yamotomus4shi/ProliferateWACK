// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.card.CardType;
import forge.deck.DeckFormat;
import forge.item.PaperCard;

/**
 * Deck Builder, what the page needs besides decks: the facts it draws a card with, the creature types to choose from, a card by the first
 * letters of its name, and who can lead a deck together with a commander.
 */
final class BuilderPage {
    private BuilderPage() {}

    // ------------------------------------------------------------------ one card

    private static final java.util.regex.Pattern PRODUCT = java.util.regex.Pattern.compile("product(?:%2F|/)(\\d+)");

    /** mana "{2}{G}", type "Creature - Elf Druid", colors "G" (the card's own), ci "GW" (what a commander must allow), tcg = its product number at TCGplayer, priceSet and priceNumber = the printing that is (the one the price is for). */
    static void facts(JsonObject o, BuilderPool.Card c) {
        o.addProperty("mana", c.rules.getMainPart().getManaCost() == null || c.land() ? "" : c.rules.getMainPart().getManaCost().toString().replace("no cost", ""));
        o.addProperty("type", c.rules.getMainPart().getType().toString());
        o.addProperty("colors", BuilderAnswer.letters(c.rules.getColor().getColor() & 31));
        o.addProperty("ci", BuilderAnswer.letters(c.mask));
        ScryfallBulk.Info i = ScryfallBulk.card(c.name);
        if (i == null && c.name.contains(" // ")) i = ScryfallBulk.card(c.name.substring(0, c.name.indexOf(" // ")));
        String buy = i == null ? null : i.buy().get("tcgplayer");
        if (buy != null) { java.util.regex.Matcher m = PRODUCT.matcher(buy); if (m.find()) o.addProperty("tcg", Long.parseLong(m.group(1))); }
        PaperCard twin = i == null || i.name().isEmpty() || CardLookup.key(i.name()).startsWith(CardLookup.key(c.rules.getMainPart().getName())) ? null : Printings.ownName(c.paper);
        if (twin != null && !twin.getFunctionalVariant().isEmpty()) twin = null;
        if (twin != null) {   // Scryfall has it under another name: the picture is the printing with this name on it, the price is that of the same card
            o.addProperty("priceSet", ScryfallBulk.setCode(twin));
            o.addProperty("priceNumber", twin.getCollectorNumber());
        }
        else if (i != null && i.set() != null) {   // the picture beside a price must be the same printing
            o.addProperty("priceSet", i.set());
            o.addProperty("priceNumber", i.number());
            if (i.borderless()) o.addProperty("borderless", true);
        }
        CommanderList.Lead lead = CommanderList.lead(c);
        if (lead != null) lead.tell(o);
        if (c.rules.canBePartnerCommander() && !c.rules.canBeBackground() && DeckFormat.Commander.isLegalCommander(c.rules)) o.addProperty("pair", true);
    }

    /** A card outside of any deck. */
    private static JsonObject card(DeckBuilder.State s, BuilderPool.Card c) { return BuilderAnswer.card(s, c, c.pile(), 1, BuilderWords.does(c) + "."); }

    /** Just enough of a build to say what a card costs and whose it is. */
    private static DeckBuilder.State only(DeckBuilder.Req q) {
        DeckBuilder.State s = new DeckBuilder.State();
        s.req = q;
        s.all = BuilderPool.cards();
        s.prices = new double[s.all.size()];
        for (String n : q.commanders) { BuilderPool.Card c = BuilderPool.find(n); if (c != null) { s.commanders.add(c); s.mask |= c.mask; } }
        for (BuilderPool.Card c : s.all) if (DeckBuilder.named(q.data.gameChangers, c.name)) s.gcs.set(c.id);
        return s;
    }

    // ------------------------------------------------------------------ creature types

    private static volatile JsonArray types;
    private static volatile Map<String, Set<CommanderList.Lead>> leads;   // type -> the commanders that suit it

    /** Every creature type a commander can be chosen by: {id "Elf", name "Elves", n = commanders that suit}. The same rule as in "commanders". */
    static JsonArray types() {
        JsonArray a = types;
        if (a != null) return a;
        Map<String, Set<CommanderList.Lead>> m = new java.util.TreeMap<>();
        Set<CommanderList.Lead> chosen = new HashSet<>();   // "the chosen type": right for every one
        for (CommanderList.Lead x : CommanderList.all()) {
            for (String t : x.c.rules.getType().getCreatureTypes()) m.computeIfAbsent(t, k -> new HashSet<>()).add(x);
            for (String t : x.wants.tribes) m.computeIfAbsent(t, k -> new HashSet<>()).add(x);
            if (BuilderPool.CHOSEN_TYPE.matcher(x.c.hay).find()) chosen.add(x);
        }
        a = new JsonArray();
        Map<String, Set<CommanderList.Lead>> kept = new java.util.HashMap<>();
        for (Map.Entry<String, Set<CommanderList.Lead>> e : m.entrySet()) {
            if (!e.getKey().equals(DeckBuilder.type(e.getKey())) || BuilderPool.tribeCreatures(e.getKey()).cardinality() < 12) continue;
            Set<CommanderList.Lead> all = new HashSet<>(e.getValue());
            all.addAll(chosen);
            JsonObject o = new JsonObject();
            o.addProperty("id", e.getKey());
            o.addProperty("name", DeckBuilder.many(e.getKey()));
            o.addProperty("n", all.size());
            kept.put(e.getKey(), all);
            a.add(o);
        }
        BuilderTypes.tell(a);
        leads = kept;
        types = a;
        return a;
    }

    /** How many commanders each type would leave with the other choices as they are now: the number the list shows after a click on it. */
    static JsonObject typeCounts(DeckBuilder.Req q, String colours, int level, String text, boolean have) {
        JsonObject n = new JsonObject(), o = new JsonObject();
        int want = CommanderPick.mask(colours);
        List<CommanderList.Kind> with = CommanderList.kinds(q);
        List<CommanderList.Lead> base = CommanderList.base(q, have).stream().filter(CommanderList.words(text)).filter(x -> with.stream().allMatch(x::suits)).toList();
        for (com.google.gson.JsonElement e : types()) {
            String id = e.getAsJsonObject().get("id").getAsString();
            n.addProperty(id, CommanderList.pick(base, leads.get(id), want, level).size());
        }
        o.addProperty("ok", true);
        o.add("counts", n);
        return o;
    }

    // ------------------------------------------------------------------ a card by its name

    /** text = the first letters or any words of the name; only cards this commander allows. none = why a card with that very name isn't among them. */
    static JsonObject cards(DeckBuilder.Req q, String text, int n) {
        String t = text == null ? "" : CardLookup.key(text);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        JsonArray a = new JsonArray();
        o.add("cards", a);
        if (t.length() < 2) return o;
        DeckBuilder.State s = only(q);
        String[] words = t.split(" ");
        Map<BuilderPool.Card, Double> v = new HashMap<>();
        BuilderPool.Card foreign = null;
        for (BuilderPool.Card c : s.all) {
            String name = norms().get(c.id), front = c.name.contains(" // ") ? CardLookup.key(c.name.substring(0, c.name.indexOf(" // "))) : name;
            double x = front.equals(t) || name.equals(t) ? 9 : name.startsWith(t) ? 4 : (" " + name).contains(" " + t) ? 2 : name.contains(t) ? 1 : -1;
            if (x < 0) { boolean all = true; for (String w : words) all &= (" " + name).contains(" " + w); if (all) x = 1; }
            if (x < 0 || s.commanders.contains(c)) continue;
            if (!s.commanders.isEmpty() && !s.allows(c)) { if (x >= 2 && (foreign == null || c.pop > foreign.pop || x == 9)) foreign = c; continue; }
            v.put(c, x + Math.max(0, c.pop) + (s.req.owned != null && s.owns(c) ? 0.2 : 0));
        }
        List<BuilderPool.Card> l = new ArrayList<>(v.keySet());
        l.sort(Comparator.comparingDouble((BuilderPool.Card c) -> -v.get(c)).thenComparingInt(c -> c.name.length()).thenComparing(c -> c.name));
        for (BuilderPool.Card c : l.subList(0, Math.min(n, l.size()))) a.add(card(s, c));
        boolean exact = !l.isEmpty() && (norms().get(l.get(0).id).equals(t) || v.get(l.get(0)) >= 9);
        PaperCard p = exact || t.length() < 4 ? null : BuilderPool.printed(text.trim());
        if (p != null && !CardLookup.key(p.getName()).equals(t)) p = null;
        if (l.isEmpty() || p != null) {
            if (foreign != null && (p == null || p.getName().equals(foreign.name))) o.addProperty("none", foreign.name + " is " + BuilderWords.colours(foreign.mask) + ", and " + s.cmdName() + " only allows " + BuilderWords.colours(s.mask) + " cards.");
            else {
                forge.game.GameFormat f = forge.model.FModel.getFormats().get("Commander");
                o.addProperty("none", p == null ? "I don't know a card with that name." : f != null && f.getBannedCardNames().contains(p.getName()) ? p.getName() + " is banned in Commander." : p.getName() + " can't be played in a paper Commander deck.");
            }
        }
        return o;
    }

    private static volatile List<String> norms;
    private static List<String> norms() {
        List<String> l = norms;
        if (l == null) { l = new ArrayList<>(); for (BuilderPool.Card c : BuilderPool.cards()) l.add(CardLookup.key(c.name)); norms = l; }
        return l;
    }

    // ------------------------------------------------------------------ a second commander

    /** Who can lead together with this commander (Partner, "Partner with ...", a Background, a Doctor's companion ...), the most played first. */
    static JsonObject partners(DeckBuilder.Req q, String text, int page, int size) {
        DeckBuilder.State s = only(q);
        if (s.commanders.isEmpty()) throw new DeckBuilder.Cant("Choose a commander first.");
        BuilderPool.Card lead = s.commanders.get(0);
        List<BuilderPool.Card> l = new ArrayList<>();
        String t = text == null ? "" : CardLookup.key(text);
        int all = 0;
        boolean backgrounds = false;
        if (lead.rules.canBePartnerCommander()) for (BuilderPool.Card c : s.all) {
            if (c == lead || c.land() || !DeckFormat.Commander.isLegalCommander(c.rules)) continue;
            if (!lead.rules.canBePartnerCommanders(c.rules) && !c.rules.canBePartnerCommanders(lead.rules)) continue;
            all++;
            backgrounds |= c.rules.canBeBackground();
            if (t.isEmpty() || norms().get(c.id).contains(t)) l.add(c);
        }
        l.sort(Comparator.comparingDouble((BuilderPool.Card c) -> -c.pop - (s.req.owned != null && s.owns(c) ? 1 : 0)).thenComparing(c -> c.name));
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("commander", lead.name);
        o.addProperty("total", l.size());
        o.addProperty("all", all);
        o.addProperty("kind", all == 0 ? "" : backgrounds ? "background" : "partner");
        o.addProperty("pages", (l.size() + size - 1) / size);
        JsonArray a = new JsonArray();
        for (BuilderPool.Card c : l.subList(Math.min(l.size(), page * size), Math.min(l.size(), (page + 1) * size))) {
            JsonObject x = BuilderAnswer.card(s, c, "commander", 1, BuilderAnswer.commanderWhy(c));
            if (c.rules.canBeBackground()) x.addProperty("why", BuilderWords.does(c) + ".");
            x.addProperty("colours", BuilderAnswer.letters(c.mask | lead.mask));   // of the whole deck then
            a.add(x);
        }
        o.add("partners", a);
        return o;
    }

    /** The kinds that suit a commander, the best first (at most nine): "Good with ..." on the page. */
    static JsonArray good(List<DeckBuilder.Suits> suits) {
        JsonArray a = new JsonArray();
        for (DeckBuilder.Suits x : suits) if (a.size() < 9 && x.fit() >= 0.3 && !x.style().id().equals(OptimizerStyles.GOOD)) a.add(x.style().id());
        return a;
    }
}
