// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Deck Builder, around the deck: the list of commanders, two plans at once, the ways to play one, what goes for a new card, what changed, how much is owned. */
public final class BuilderMoreTests {
    private BuilderMoreTests() {}
    private static int ok, bad;
    private static BracketAnalyzer.Data data;
    private static void check(String what, boolean yes, Object got) { if (yes) ok++; else { bad++; String g = String.valueOf(got); System.out.println("FAIL " + what + ": " + g.substring(0, Math.min(600, g.length()))); } }
    private static JsonObject q(String json) { return JsonParser.parseString(json.replace('\'', '"').replace('`', '\'')).getAsJsonObject(); }
    private static JsonObject call(String route, String json) { return BuilderApi.call(route, q(json), data); }
    private static List<JsonObject> list(JsonObject o, String k) { List<JsonObject> l = new ArrayList<>(); if (o.has(k)) for (JsonElement e : o.getAsJsonArray(k)) l.add(e.getAsJsonObject()); return l; }
    private static String s(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsString() : ""; }
    private static List<String> names(JsonObject o, String k) { return list(o, k).stream().map(x -> s(x, "name")).toList(); }
    private static JsonObject deck(JsonObject o) { JsonObject d = new JsonObject(); for (JsonObject c : list(o, "cards")) d.add(s(c, "name"), c.get("count")); return d; }
    private static void cant(String route, String json, String word) { JsonObject o = call(route, json); check(route + " " + json + " is refused", o.has("cant") && s(o, "error").contains(word), o); }

    /** Every commander, page by page, none twice, none lost; the numbers on the buttons are what a press really gives. */
    private static void commanders() {
        JsonObject o = call("commanders", "{}");
        int total = o.get("total").getAsInt(), pages = o.get("pages").getAsInt();
        check("all commanders", total > 2800 && pages == (total + 19) / 20, o.get("total"));
        Set<String> seen = new HashSet<>();
        int n = 0;
        for (int p = 0; p < (total + 99) / 100; p++) for (JsonObject c : list(call("commanders", "{'size':100,'page':" + p + "}"), "commanders")) {
            n++;
            seen.add(s(c, "name"));
            if (s(c, "why").isEmpty() || !c.has("easy") || !c.has("cost")) check("a full line for " + s(c, "name"), false, c);
        }
        check("every page together is the whole list", n == total && seen.size() == total, n + ", different " + seen.size() + " of " + total);
        check("past the last page: empty, no error", list(call("commanders", "{'page':999}"), "commanders").isEmpty(), "");
        for (String wish : List.of("'style':'tokens'", "'style':'lifedrain','colours':'B'", "'tribe':'Vampire','style':'lifegain'", "'easy':true,'colours':'WU'", "'colours':'C'")) {
            o = call("commanders", "{" + wish + "}");
            String have = q("{" + wish + "}").has("colours") ? s(q("{" + wish + "}"), "colours") : "";
            for (String c : "WUBRGC".split("")) {
                String now = c.equals("C") ? have.equals("C") ? "" : "C" : have.contains(c) ? have.replace(c, "") : have.replace("C", "") + c;
                JsonObject x = q("{" + wish + "}");
                x.addProperty("colours", now);
                JsonObject r = BuilderApi.call("commanders", x, data);
                int says = o.getAsJsonObject("next").get(c).getAsInt(), is = r.get("exact").getAsBoolean() ? r.get("total").getAsInt() : 0;
                check("the number on button " + c + " with " + wish, says == is, says + ", really " + is);
            }
            if (o.has("also")) for (String k : List.of("aristocrats", "lifegain", "voltron", "stax")) if (o.getAsJsonObject("also").has(k)) {
                JsonObject x = q("{" + wish + "}");
                x.addProperty(x.has("style") ? "style2" : "style", k);
                int is = BuilderApi.call("commanders", x, data).get("total").getAsInt(), says = o.getAsJsonObject("also").get(k).getAsInt();
                check("the number beside " + k + " with " + wish, says == is, says + ", really " + is);
            }
        }
        // two plans: everybody on the list suits both
        o = call("commanders", "{'style':'tokens','style2':'aristocrats','size':100}");
        Set<String> a = new HashSet<>(all("'style':'tokens'")), b = new HashSet<>(all("'style':'aristocrats'"));
        a.retainAll(b);
        check("two plans: those who suit both", o.get("total").getAsInt() == a.size() && a.containsAll(names(o, "commanders")) && a.size() > 50, o.get("total") + " and " + a.size());
        check("the order of the plans doesn't matter", names(o, "commanders").equals(names(call("commanders", "{'style':'aristocrats','style2':'tokens','size':100}"), "commanders")), "");
        check("exactly these colours", list(call("commanders", "{'colours':'BG','size':100}"), "commanders").stream().allMatch(c -> s(c, "colours").equals("BG")), "");
        o = call("commanders", "{'colours':'WUBR','style':'walls'}");
        check("nobody has exactly these colours: those with more, and it says so", !o.get("exact").getAsBoolean() && list(o, "commanders").stream().allMatch(c -> s(c, "colours").contains("WUBR")), o);
        check("a name", s(list(call("commanders", "{'text':'KRENKO, M'}"), "commanders").get(0), "name").equals("Krenko, Mob Boss"), "");
        check("a plan in plain words", names(call("commanders", "{'text':'raise the dead','size':100}"), "commanders").size() > 20, "");
        check("a creature type in the plural", names(call("commanders", "{'text':'elves','size':100}"), "commanders").contains("Lathril, Blade of the Elves"), "");
        o = call("commanders", "{'text':'xyzzy'}");
        check("nothing found is an empty list", o.get("ok").getAsBoolean() && o.get("total").getAsInt() == 0, o);
        check("a refused commander stays away", !all("'never':['Krenko, Mob Boss'],'tribe':'Goblin'").contains("Krenko, Mob Boss"), "");
        cant("commanders", "{'style':'nonsense'}", "nonsense");
        cant("commanders", "{'page':'x'}", "whole number");
        // suggest with two plans
        o = call("suggest", "{'style':'tokens','style2':'aristocrats'}");
        check("suggest: two plans", list(o, "commanders").size() == 5 && a.containsAll(names(o, "commanders")), names(o, "commanders"));
        check("suggest: the second plan alone counts too", list(call("suggest", "{'style2':'lifegain'}"), "commanders").size() == 5, "");
    }
    private static List<String> all(String wish) { List<String> l = new ArrayList<>(); for (int p = 0; ; p++) { List<String> x = names(call("commanders", "{" + wish + ",'size':100,'page':" + p + "}"), "commanders"); l.addAll(x); if (x.size() < 100) return l; } }

    private static int on(JsonObject deck, String style) { BitSet b = BuilderPool.onPlan(BuilderStyles.byId(style), null, Set.of()); int n = 0; for (String c : names(deck, "cards")) if (b.get(BuilderPool.find(c).id)) n++; return n; }

    /** The three plans that were missing make decks that are full of them. */
    private static void styles() {
        String[][] want = { { "lifedrain", "Vito, Thorn of the Dusk Rose", "26" }, { "lifedrain", "Kambal, Consul of Allocation", "24" }, { "recursion", "Meren of Clan Nel Toth", "20" }, { "recursion", "Muldrotha, the Gravetide", "20" },
                { "gravehate", "Anafenza, the Foremost", "18" }, { "gravehate", "Kunoros, Hound of Athreos", "20" }, { "lifedrain", "Krenko, Mob Boss", "10" }, { "recursion", "Krenko, Mob Boss", "10" }, { "gravehate", "Krenko, Mob Boss", "9" } };
        for (String[] w : want) {
            JsonObject o = BuilderApi.call("build", q("{'commander':'" + w[1] + "','style':'" + w[0] + "'}"), data);
            check(w[1] + " " + w[0], s(o, "total").equals("100") && on(o, w[0]) >= Integer.parseInt(w[2]), o.has("cards") ? on(o, w[0]) + " cards" : o);
        }
        JsonObject o = call("build", "{'commander':'Edgar Markov','tribe':'Vampires','style':'lifegain'}");
        int vampires = 0;
        for (String c : names(o, "cards")) if (BuilderPool.find(c).rules.getType().getCreatureTypes().contains("Vampire")) vampires++;
        check("Vampires + Lifegain is both", s(o.getAsJsonObject("style"), "id").equals("tribal") && s(o.getAsJsonObject("style"), "also").equals("lifegain") && vampires >= 15 && on(o, "lifegain") >= 12, vampires + " Vampires, " + on(o, "lifegain") + " for life");
        check("said in plain words", s(o.getAsJsonObject("style"), "name").equals("Vampires and lifegain"), o.get("style"));
        Set<String> groups = new HashSet<>();
        for (JsonObject c : list(o, "cards")) groups.add(s(c, "group"));
        check("few piles", groups.equals(Set.of("plan", "mana", "draw", "answers", "lands")), groups);
        for (JsonElement e : BuilderStyles.catalog()) { JsonObject x = e.getAsJsonObject(); check("plain words for " + s(x, "id"), !s(x, "name").isEmpty() && !s(x, "says").isEmpty() && !s(x, "group").equals("More") && !s(x, "name").matches("(?i).*(?:aristocrats|stax|voltron|tribal|payoff).*"), x); }
    }

    private static void ways() {
        for (String c : List.of("Krenko, Mob Boss", "Meren of Clan Nel Toth", "Atraxa, Praetors` Voice", "Isamaru, Hound of Konda", "Talrand, Sky Summoner", "Kozilek, the Great Distortion")) {
            JsonObject o = call("ways", "{'commander':'" + c + "'}");
            List<JsonObject> w = list(o, "ways");
            Set<String> names = new HashSet<>();
            for (JsonObject x : w) names.add(s(x, "name"));
            check("ways for " + c, w.size() >= 2 && w.size() <= 5 && names.size() == w.size(), o);
            for (int i = 0; i < w.size(); i++) check(c + " as " + s(w.get(i), "name"), list(w.get(i), "cards").size() == 3 && !s(w.get(i), "why").isEmpty() && !s(w.get(i), "says").isEmpty() && w.get(i).get("best").getAsBoolean() == (i == 0), w.get(i));
            // the way that is offered can be built, and is the one that was shown
            JsonObject x = w.get(w.size() - 1), wish = q("{'commander':'" + c + "'}");
            wish.add("style", x.get("id"));
            JsonObject d = BuilderApi.call("build", wish, data);
            check("the way shown is the deck built", names(d, "cards").containsAll(names(x, "cards")), names(x, "cards"));
        }
        check("the plan the player chose comes first", s(list(call("ways", "{'commander':'Krenko, Mob Boss','style':'burn'}"), "ways").get(0), "id").equals("burn"), "");
        cant("ways", "{}", "commander");
        cant("ways", "{'commander':'Shock'}", "Shock");
    }

    private static void cuts() {
        JsonObject d = call("build", "{'commander':'Krenko, Mob Boss'}"), deck = deck(d);
        for (String add : List.of("Lightning Bolt", "Shivan Dragon", "Ancient Tomb", "Mind Stone", "Mountain")) {
            if (deck.has(add) && !add.equals("Mountain")) continue;
            JsonObject w = q("{'commander':'Krenko, Mob Boss','keep':['Goblin Lackey','Skirk Prospector']}");
            w.add("deck", deck.deepCopy()); w.addProperty("add", add);
            JsonObject o = BuilderApi.call("cuts", w, data);
            List<String> c = names(o, "cuts");
            check("three choices for " + add, c.size() == 3 && new HashSet<>(c).size() == 3 && c.stream().allMatch(deck::has) && !c.contains("Goblin Lackey") && !c.contains("Skirk Prospector"), o);
            check("and why, for " + add, list(o, "cuts").stream().allMatch(x -> s(x, "because").endsWith(".")) && !s(o.getAsJsonObject("add"), "why").isEmpty() && o.get("full").getAsBoolean(), o);
            boolean land = add.equals("Ancient Tomb") || add.equals("Mountain");
            if (land) check("a land for a land", list(o, "cuts").stream().allMatch(x -> s(x, "group").equals("lands")), c);
            else check("one that does the same job as " + add, list(o, "cuts").stream().anyMatch(x -> s(x, "pile").equals(s(o.getAsJsonObject("add"), "pile"))), o);
        }
        JsonObject few = deck.deepCopy();
        few.remove(list(d, "cards").get(0).get("name").getAsString());
        JsonObject w = q("{'commander':'Krenko, Mob Boss','add':'Lightning Bolt'}");
        w.add("deck", few);
        check("with 99 cards nothing has to go", !BuilderApi.call("cuts", w, data).get("full").getAsBoolean(), "");
        cant("cuts", "{'commander':'Krenko, Mob Boss'}", "\"add\"");
        cant("cuts", "{'commander':'Krenko, Mob Boss','deck':{'Shock':1},'add':'No Such Card'}", "No Such Card");
        cant("cuts", "{'commander':'Krenko, Mob Boss','deck':{'Shock':1},'add':'Counterspell'}", "color");
        cant("cuts", "{'commander':'Krenko, Mob Boss','deck':{'Shock':1},'add':'Shock'}", "already");
        cant("cuts", "{'commander':'Krenko, Mob Boss','deck':{'Shock':1},'add':'Krenko, Mob Boss'}", "leads");
        cant("cuts", "{'commander':'Krenko, Mob Boss','deck':{'Shock':1},'keep':['Shock'],'add':'Lightning Bolt'}", "keep");
    }

    private static JsonObject compare(String a, String b) {
        JsonObject x = call("build", a), y = call("build", b), w = q(b);
        w.add("before", deck(x)); w.add("after", deck(y));
        JsonObject o = BuilderApi.call("compare", w, data);
        // the pairs and the rest, put onto the old deck, give the new one
        JsonObject now = deck(x);
        for (JsonObject p : list(o, "pairs")) { now.remove(s(p.getAsJsonObject("out"), "name")); now.addProperty(s(p.getAsJsonObject("in"), "name"), 1); check("why " + p.getAsJsonObject("in").get("name"), s(p, "why").endsWith("."), p); }
        for (String n : names(o, "out")) now.remove(n);
        for (String n : names(o, "in")) now.addProperty(n, 1);
        if (o.has("basics")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("basics").entrySet()) { int n = (now.has(e.getKey()) ? now.get(e.getKey()).getAsInt() : 0) + e.getValue().getAsInt(); if (n == 0) now.remove(e.getKey()); else now.addProperty(e.getKey(), n); }
        check("the old deck and what changed is the new deck: " + b, now.equals(deck(y)), now.size() + " and " + deck(y).size());
        return o;
    }
    private static boolean why(JsonObject o, String word) { return list(o, "pairs").stream().anyMatch(p -> s(p, "why").contains(word)); }

    private static void compared() {
        JsonObject o = compare("{'commander':'Krenko, Mob Boss'}", "{'commander':'Krenko, Mob Boss','version':1}");
        check("another version", o.get("changed").getAsInt() >= 5, o.get("changed"));
        o = compare("{'commander':'Krenko, Mob Boss'}", "{'commander':'Krenko, Mob Boss','slots':{'draw':14}}");
        check("more card draw is the reason", why(o, "Card draw"), o);
        o = compare("{'commander':'Krenko, Mob Boss'}", "{'commander':'Krenko, Mob Boss','keep':['Shivan Dragon'],'never':['Sol Ring']}");
        check("asked for, not wanted", why(o, "asked for") && why(o, "didn't want Sol Ring"), o);
        o = compare("{'commander':'Meren of Clan Nel Toth'}", "{'commander':'Meren of Clan Nel Toth','bracket':4}");
        check("a stronger deck", why(o, "strongest cards"), o);
        o = compare("{'commander':'Krenko, Mob Boss'}", "{'commander':'Krenko, Mob Boss'}");
        check("nothing changed", o.get("changed").getAsInt() == 0 && list(o, "pairs").isEmpty(), o);
        o = compare("{'commander':'Edgar Markov','style':'tribal'}", "{'commander':'Edgar Markov','style':'tokens'}");
        check("another plan", o.get("changed").getAsInt() > 15, o.get("changed"));
        cant("compare", "{'commander':'Krenko, Mob Boss'}", "both decks");
    }

    /** "89 of 100 are yours": the quick number, the exact one, and that it is kept. */
    private static void yours() {
        java.util.Random r = new java.util.Random(5);
        JsonObject own = new JsonObject();
        List<BuilderPool.Card> all = BuilderPool.cards();
        for (int i = 0; i < 1800; ) { BuilderPool.Card c = all.get(r.nextInt(all.size())); if (r.nextDouble() > 0.02 + c.pop * c.pop) continue; own.addProperty(c.name, 1); i++; }
        for (String b : List.of("Plains", "Island", "Swamp", "Mountain", "Forest")) own.addProperty(b, 40);
        JsonObject w = q("{'mine':true,'size':20}");
        w.add("owned", own);
        long t = System.nanoTime();
        JsonObject o = BuilderApi.call("commanders", w, data);
        long first = System.nanoTime() - t;
        t = System.nanoTime();
        BuilderApi.call("commanders", w, data);
        System.out.println("  the whole list with a collection: " + first / 1_000_000 + " ms, again " + (System.nanoTime() - t) / 1_000_000 + " ms");
        check("quick the second time", System.nanoTime() - t < 700_000_000L, "");
        List<JsonObject> l = list(o, "commanders");
        check("every line says how much is yours", l.size() == 20 && l.stream().allMatch(x -> x.has("yours") && x.has("owned") && !x.getAsJsonObject("yours").get("exact").getAsBoolean()), l.get(0));
        Map<String, Integer> colours = new HashMap<>();
        for (JsonObject x : l) colours.merge(s(x, "colours"), 1, Integer::sum);
        check("one of every colour first", colours.size() == 20, colours);
        JsonObject z = new JsonObject();
        z.add("owned", own);
        com.google.gson.JsonArray who = new com.google.gson.JsonArray();
        for (JsonObject x : l.subList(0, 8)) who.add(s(x, "name"));
        z.add("commanders", who);
        JsonObject y = BuilderApi.call("yours", z, data);
        check("exact numbers for those shown", list(y, "yours").size() == 8, y);
        double off = 0;
        for (int i = 0; i < 8; i++) {
            int have = list(y, "yours").get(i).get("have").getAsInt();
            off += Math.abs(have - l.get(i).getAsJsonObject("yours").get("have").getAsInt()) / 8.0;
            if (i < 3) {
                JsonObject b = new JsonObject();
                b.add("owned", own); b.add("commander", who.get(i));
                JsonObject d = BuilderApi.call("build", b, data);
                int n = 0;
                for (JsonObject c : list(d, "commanders")) if (c.get("owned").getAsBoolean()) n++;   // of all 100, the commander too; basic lands only when they were counted
                for (JsonObject c : list(d, "cards")) if (c.get("owned").getAsBoolean() && (!s(c, "type").startsWith("Basic") || own.has(s(c, "name")))) n += c.get("count").getAsInt();
                check("the exact number is that of the deck", n == have, n + " and " + have);
                check("marks", list(d, "cards").stream().allMatch(c -> s(c, "mark").equals(c.get("owned").getAsBoolean() ? "yours" : "get")), "");
            }
        }
        System.out.println("  the quick number is off by " + Math.round(off * 10) / 10.0 + " of 100 on average");
        check("the quick number is near", off < 10, off);
        t = System.nanoTime();
        check("asked again: the same", BuilderApi.call("yours", z, data).equals(y) && System.nanoTime() - t < 200_000_000L, "");
        w.addProperty("size", 100);
        int exact = 0;
        for (int p = 0; p < 40 && exact < 8; p++) { w.addProperty("page", p); for (JsonObject x : list(BuilderApi.call("commanders", w, data), "commanders")) if (x.getAsJsonObject("yours").get("exact").getAsBoolean()) exact++; }
        check("the list knows the exact ones now", exact == 8, exact);
        cant("yours", "{'commander':'Krenko, Mob Boss'}", "collection");
        quick(1800, 0, false); quick(1800, 40, false); quick(400, 0, false); quick(1800, 0, true); quick(1800, 40, true);
    }

    /** fb-0378: the quick number of a commander whose own text bars cards (Nikya: creatures only) counts what its deck does. With cards to buy only "too high" is this bug: too low is how far any single deck can be off. */
    private static void barred() {
        java.util.Random r = new java.util.Random(11);
        JsonObject own = new JsonObject();
        List<BuilderPool.Card> all = BuilderPool.cards();
        for (int i = 0; i < 1200; ) { BuilderPool.Card c = all.get(r.nextInt(all.size())); if (c.basic || c.rules.getType().isCreature() && r.nextInt(12) > 0 || r.nextDouble() > 0.02 + c.pop * c.pop) continue; own.addProperty(c.name, 1); i++; }   // few creatures
        for (boolean only : new boolean[] { true, false }) for (String who : List.of("Nikya of the Old Ways", "Gaddock Teeg")) {
            JsonObject z = q(only ? "{'budget':0}" : "{}"), w = q("{'mine':true,'size':20,'text':'" + who + "'" + (only ? ",'budget':0" : "") + "}");
            z.add("owned", own); w.add("owned", own);
            com.google.gson.JsonArray l = new com.google.gson.JsonArray(); l.add(who); z.add("commanders", l);
            int quick = list(BuilderApi.call("commanders", w, data), "commanders").stream().filter(x -> s(x, "name").equals(who)).findFirst().orElseThrow().getAsJsonObject("yours").get("have").getAsInt();
            int exact = list(BuilderApi.call("yours", z, data), "yours").get(0).get("have").getAsInt();
            System.out.println("  " + who + (only ? ", only my cards" : "") + ": quick/exact " + quick + "/" + exact);
            check("the quick number of " + who + (only ? " with only my cards" : "") + " is near", quick - exact <= 12 && (!only || exact - quick <= 12), quick + "/" + exact);
        }
    }

    /** The quick number against decks really built, for the first commanders of three, four and five colors, at most five each (with two each one odd deck decided it): once 28 too high with cards to buy, and without the basic lands written down. */
    private static void quick(int size, int basics, boolean only) {
        java.util.Random r = new java.util.Random(size + 7);
        JsonObject own = new JsonObject();
        List<BuilderPool.Card> all = BuilderPool.cards();
        for (int i = 0; i < size; ) { BuilderPool.Card c = all.get(r.nextInt(all.size())); if (c.basic || r.nextDouble() > 0.02 + c.pop * c.pop) continue; own.addProperty(c.name, 1); i++; }
        if (basics > 0) for (String b : List.of("Plains", "Island", "Swamp", "Mountain", "Forest")) own.addProperty(b, basics);
        JsonObject w = q("{'mine':true,'size':32" + (only ? ",'budget':0" : "") + "}"), z = q(only ? "{'budget':0}" : "{}");
        w.add("owned", own); z.add("owned", own);
        int[] n = new int[6];
        Map<String, Integer> guess = new HashMap<>();
        com.google.gson.JsonArray who = new com.google.gson.JsonArray();
        for (JsonObject x : list(BuilderApi.call("commanders", w, data), "commanders")) {
            int c = s(x, "colours").replaceAll("[^WUBRG]", "").length();
            if (c < 3 || n[c]++ >= 5) continue;
            who.add(s(x, "name")); guess.put(s(x, "name"), x.getAsJsonObject("yours").get("have").getAsInt());
        }
        z.add("commanders", who);
        double off = 0, high = 0;
        StringBuilder b = new StringBuilder();
        List<JsonObject> l = list(BuilderApi.call("yours", z, data), "yours");
        for (JsonObject x : l) { int g = guess.get(s(x, "name")), h = x.get("have").getAsInt(); off += Math.abs(g - h) / (double) l.size(); high += (g - h) / (double) l.size(); b.append(' ').append(g).append('/').append(h); }
        String what = size + " cards, " + (basics > 0 ? "basic lands written down, " : "") + (only ? "only my cards" : "cards to buy");
        System.out.println("  three to five colors, " + what + ": quick/exact" + b + ", off by " + Math.round(off * 10) / 10.0);
        check("the quick number for three to five colors is near: " + what, l.size() >= 4 && off < 10 && Math.abs(high) < 9, b);
    }

    /** Only my cards, and hardly one of them is what the plan is about: nothing may promise more than the deck has. */
    private static void honest() {
        java.util.Random r = new java.util.Random(11);
        List<BuilderPool.Card> all = new ArrayList<>(BuilderPool.cards());
        java.util.Collections.shuffle(all, r);
        JsonObject few = new JsonObject();
        for (BuilderPool.Card c : all) if (few.size() < 700 && !BuilderPool.tribeCreatures("Dragon").get(c.id) && !(c.hay.contains("Dragon") && c.hay.contains("reate"))) few.addProperty(c.name, 1);
        for (String n : List.of("Dragonspeaker Shaman", "Dragonlord's Servant", "Dragon's Hoard")) few.addProperty(n, 1);
        JsonObject w = q("{'commander':'The Ur-Dragon','style':'tribal','budget':0,'bracket':2}");
        w.add("owned", few);
        JsonObject o = BuilderApi.call("build", w, data), st = o.getAsJsonObject("style");
        check("no Dragons is said", s(st, "thin").equals("no Dragons") && st.get("thinMain").getAsBoolean(), st);
        check("no Dragons in the name and in how it wins", s(o, "name").equals("The Ur-Dragon Deck") && !s(o.getAsJsonObject("plan"), "wins").contains("Play Dragons") && s(o.getAsJsonObject("plan"), "wins").startsWith("Your cards bring no Dragons, so"), s(o, "name") + ": " + o.get("plan"));
        check("no card is there for the Dragons", list(o, "cards").stream().noneMatch(c -> s(c, "why").contains("our Dragons")), list(o, "cards").stream().filter(c -> s(c, "why").contains("our Dragons")).toList());
        // and the other way round: with every card to choose from no plan of theirs is ever called empty
        int n = 0;
        for (JsonObject c : list(call("commanders", "{'size':40}"), "commanders")) {
            JsonObject b = call("build", "{'commander':'" + s(c, "name").replace('\'', '`') + "','bracket':3}");
            if (b.has("style") ) { n++; check("any card, " + s(c, "name"), !b.getAsJsonObject("style").has("thin"), b.get("style")); }
        }
        check("forty of them looked at", n > 35, n);
    }

    /** A page that asks while everything is still being loaded: nobody may wait for somebody who waits for him. Needs a fresh start. */
    private static void early() throws Exception {
        List<Thread> l = new ArrayList<>();
        java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
        long t = System.nanoTime();
        List<Runnable> jobs = new ArrayList<>(List.of(BuilderPool::warm));
        for (String c : List.of("Krenko, Mob Boss", "Edgar Markov", "Meren of Clan Nel Toth")) { jobs.add(() -> call("build", "{'commander':'" + c + "'}")); jobs.add(() -> call("ways", "{'commander':'" + c + "'}")); }
        jobs.add(() -> call("suggest", "{'tribe':'elves'}")); jobs.add(() -> call("commanders", "{'style':'tokens','style2':'aristocrats'}"));
        jobs.add(() -> { List<OptimizerStyles.Style> x = new ArrayList<>(BuilderStyles.ALL); java.util.Collections.reverse(x); BuilderPool.cards(); for (OptimizerStyles.Style s : x) BuilderPool.onPlan(s, null, Set.of()); });
        for (Runnable j : jobs) { Thread x = new Thread(() -> { j.run(); done.incrementAndGet(); }); x.setDaemon(true); x.start(); l.add(x); }
        for (Thread x : l) x.join(Math.max(1, 45_000 - (System.nanoTime() - t) / 1_000_000));
        System.out.println("  " + jobs.size() + " at once from a cold start: " + (System.nanoTime() - t) / 1_000_000 + " ms");
        for (Thread x : l) if (x.isAlive()) for (StackTraceElement e : x.getStackTrace()) if (e.getClassName().startsWith("mtgar")) { System.out.println("  stuck (" + x.getState() + ") in " + e); break; }
        check("asked while it is still loading: everybody gets an answer", done.get() == jobs.size(), done + " of " + jobs.size());
    }

    public static void main(String[] a) throws Exception {
        LiveGame.initForge();
        LiveTests.bridge = Path.of(a[0]);
        CurveStats.appDir = LiveTests.bridge.resolve("web").resolve("app");
        if (a.length > 2) { OptimizerPrices.setDir(Path.of(a[2])); ScryfallBulk.setDir(Path.of(a[2])); }
        data = OptimizerTests.data();
        String part = a.length > 1 ? a[1] : "all";
        if (part.matches("all|3")) early();
        BuilderPool.warm();
        if (part.matches("all|1")) { commanders(); styles(); }
        if (part.matches("all|2")) { ways(); cuts(); compared(); yours(); barred(); }
        if (part.matches("all|4")) honest();
        System.out.println(bad == 0 ? "ALL " + ok + " CHECKS AROUND THE DECK PASSED" : bad + " FAILED, " + ok + " passed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
