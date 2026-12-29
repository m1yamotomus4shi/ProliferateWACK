// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import forge.deck.DeckFormat;

/**
 * Deck Builder: does the reason beside each card say what the card does FOR THIS DECK? tools/builder-reasons.sh runs it.
 *   dump <bridge> <price folder> <out.tsv> <names.txt ...>   builds a Bracket 3 deck for the names and for 200 random commanders and writes every card with its reason
 *   judge <new.tsv> [old.tsv]                                 counts the reasons that have nothing to do with the plan; with an old file: the decks must hold the same cards
 */
public final class BuilderReasonTests {
    private BuilderReasonTests() {}

    public static void main(String[] a) throws Exception {
        if (a[0].equals("judge")) { boolean ok = judge(Path.of(a[1])); if (a.length > 2) ok &= same(Path.of(a[1]), Path.of(a[2])); System.exit(ok ? 0 : 1); }
        LiveGame.initForge();
        LiveTests.bridge = Path.of(a[1]);
        CurveStats.appDir = LiveTests.bridge.resolve("web").resolve("app");
        ScryfallBulk.setDir(Path.of(a[2]));
        BracketAnalyzer.Data data = OptimizerTests.data();
        BuilderPool.warm();
        List<String> who = new ArrayList<>();
        for (int i = 4; i < a.length; i++) for (String l : Files.readAllLines(Path.of(a[i]))) {
            String n = l.replaceFirst(" \\|.*", "").trim();
            if (l.contains(" | ") && !n.equalsIgnoreCase("Commander") && BuilderPool.find(n) != null && !who.contains(n)) who.add(n);
        }
        List<BuilderPool.Card> all = new ArrayList<>();
        for (BuilderPool.Card c : BuilderPool.cards()) if (DeckFormat.Commander.isLegalCommander(c.rules) && !c.rules.canBeBackground() && !who.contains(c.name)) all.add(c);
        all.sort(java.util.Comparator.comparing(c -> c.name));
        Collections.shuffle(all, new Random(1224));
        for (int i = 0; i < 200; i++) who.add(all.get(i).name);
        try (PrintWriter w = new PrintWriter(a[3], "UTF-8")) {
            for (String n : who) {
                JsonObject q = new JsonObject();
                JsonArray c = new JsonArray();
                c.add(n);
                q.add("commanders", c);
                q.addProperty("bracket", 3);
                DeckBuilder.State s = DeckBuilder.solve(BuilderApi.req(q, data, null));
                JsonObject o = BuilderAnswer.of(s);
                List<String> plan = new ArrayList<>();
                plan.add(s.style.id());
                if (s.style2 != null) plan.add(s.style2.id());
                for (BuilderPool.Feature f : s.wants.features) plan.add("f:" + f.id());
                List<String> types = new ArrayList<>(s.wants.tribes);
                if (s.tribe != null) types.add(s.tribe);
                for (JsonElement e : o.getAsJsonArray("cards")) {
                    JsonObject x = e.getAsJsonObject();
                    BuilderPool.Card k = BuilderPool.find(x.get("name").getAsString());
                    w.println(String.join("\t", n, String.join(",", plan), String.join(",", types), s.cmdName(), x.get("pile").getAsString(), s.plan.get(k.id) ? "style" : s.text.get(k.id) ? "text" : "-",
                            k.name, x.get("count").getAsString(), x.get("why").getAsString(), k.hay.replaceAll("\\([^)]*\\)", "").replaceAll("\\s*\\n+\\s*", " / ")));
                }
            }
        }
        System.exit(0);
    }

    // ------------------------------------------------------------------ judging

    /** The words a reason must hold to be about a plan. Written from the plans, not from the reasons. */
    private static final Map<String, Pattern> ABOUT = new HashMap<>();
    private static void about(String ids, String words) { for (String i : ids.split(" ")) ABOUT.put(i, Pattern.compile(words, Pattern.CASE_INSENSITIVE)); }
    static {
        about("spellslinger f:spells tricks targets f:targets f:xspells f:magecraft", "\\bspells?\\b|\\binstant|\\bsorcer|target|\\bX\\b|flash ?back|all your mana");
        about("burn f:burn", "damage|hurts|burn|life");
        about("lifegain f:lifegain f:paylife f:drain", "\\blife\\b|hurts|drain");
        about("tokens f:makestokens f:tokens", "tokens?|creatures?|army|crowd|\\bboard\\b|\\bteam\\b|bodies");
        about("voltron auras f:auras f:equipment alone", "\\bauras?\\b|equip|\\bgear\\b|carr(?:y|ies)|attacker|attacks alone|creature it is on|hits?\\b|protect|safe|blockers?|blocked|one creature");
        about("aristocrats f:sacrifice f:dies", "\\blife\\b|sacrific|\\bdies?\\b|\\bdeath|dying|dead|comes? back");
        about("counters f:plus f:counters f:minus f:w", "counters?");
        about("reanimator f:reanimate graveyard f:yourgrave f:landsback", "graveyard|comes? back|brings? back|back into play|\\bdies\\b");
        about("landfall f:landfall f:landsback", "\\blands?\\b");
        about("artifacts f:artifacts", "artifacts?|treasure|clue|food|equipment|vehicle");
        about("enchantress f:enchantments f:saga", "enchantments?|\\bauras?\\b|saga");
        about("blink f:blink f:enters", "enters?\\b|blink|leaves and");
        about("combo", "finds?|untap|wins?\\b|cop(?:y|ies)|again");
        about("control", "stops?|answers?|gets rid|clears?|late|draws?|slows?|sends|taps|steal|takes|flyer|walker|big");
        about("grouphug f:gifts wheels f:theydraw", "attack|every(?:body|one)|each player|whole table|hand\\b|draws?|opponents?");
        about("stax f:taxes", "slows?|cost|opponents?|every(?:body|one)|locks?");
        about("tempo", "blocked|blockers?|gets? (?:past|through)|taps?|untaps?|slows?|air|flies|flash|hits?|hand\\b|any time|others' turn|combat damage");
        about("poison f:poison", "poison|proliferat|another counter|counters?");
        about("discard f:youdiscard cycling f:cycling", "discard|cycl|throw|graveyard");
        about("handattack f:theydiscard", "discard|hands?\\b|sacrific|give up");
        about("draw f:draw f:topdeck", "draws?|cards?|hand\\b|library");
        about("attack f:attack f:extracombat f:connect", "attack|hits?\\b|blockers?|blocked|through|combat|haste|right away");
        about("exile f:exilecast", "exile|from the top|extra cards|other than your hand|later|for free");
        about("big f:big cheat f:cheat f:costly", "\\bbig|power|huge|for free|without paying|costs? a lot|expensive|onto the battlefield|into play|stronger");
        about("bigmana f:untap", "\\bmana\\b|untap");
        about("gifts", "gives?|giv|present|swap|away|opponent");
        about("steal f:steal", "takes?|steal|opponents?'?|their (?:own )?cards|control");
        about("mill f:mill", "librar|graveyard|mill");
        about("walkers f:walkers", "planeswalker|counter|loyalty");
        about("vehicles f:vehicle", "vehicle|crew|drive");
        about("legends f:legends", "legend");
        about("energy f:energy", "energy");
        about("facedown f:facedown", "face[- ]down|face up|turned up|hidden");
        about("flash f:offturn", "any time|turns?\\b|instant|opponent plays|flash|before it happens");
        about("copy f:copy", "cop(?:y|ies)");
        about("treasure f:treasure f:clue", "treasure|food|clue|artifact|sacrific|blood");
        about("goad f:goad", "attack|somebody else|each other");
        about("walls f:walls", "toughness|wall|block|defen");
        about("creatures f:castcreatures", "creatures?|enters|again");
        about("monarch f:monarch", "monarch|crown|attack|blocks?");
        about("flyers f:flyers", "fl(?:y|ies|ying|yers?)|\\bair\\b");
        about("f:small", "small|low power|power 2");
        about("f:colorless", "colou?rless|eldrazi");
        about("f:multi", "colou?rs");
        about("f:party", "party");
        about("f:outlaws", "outlaw");
        about("f:dungeon", "dungeon|initiative");
        about("f:foods?", "food"); about("f:blood tokens?", "blood"); about("f:maps?", "map"); about("f:roles?", "role"); about("f:mutate", "mutate"); about("f:kick(?:er|ed)", "kick"); about("f:snow", "snow"); about("f:shrines?", "shrine");
        about("f:gates?", "gate"); about("f:explores?", "explor"); about("f:crimes?", "crime|target"); about("f:adventures?", "adventure|twice"); about("f:rooms?", "room"); about("f:modified", "modified|counter|gear|equip|aura"); about("f:cascade", "cascade|for free");
        ABOUT.put("f:time counters?", Pattern.compile("time counter|later")); ABOUT.put("f:the ring tempts", Pattern.compile("(?i)ring")); ABOUT.put("f:experience counters?", Pattern.compile("experience|counter"));
        about("f:flip", "coin"); about("f:connives?", "conniv|discard"); about("f:suspect", "suspect"); about("f:powerstones?", "powerstone"); about("f:lessons?", "lesson"); about("f:exhaust", "exhaust|once"); about("f:bend", "bend");
        about("f:spacecraft|station", "spacecraft|station"); about("f:ongoing|sieges?|battles?\\b(?!field)", "battle|siege"); about("f:landwalk|swampwalk|islandwalk|forestwalk", "block");
    }

    /** null = the reason speaks of the plan, else what is wrong with it. */
    private static String wrong(String[] r) {
        String why = r[8];
        if (why.startsWith("A solid ") && !why.contains(";")) return "only a body";
        if (why.startsWith("Supports the plan")) return "says nothing";
        if (why.contains(r[3])) return null;   // says what the card does with the commander
        for (String t : r[2].split(",")) for (String u : t.split(" and ")) if (!u.isEmpty() && (BuilderPool.names(u).matcher(why).find() || why.contains(DeckBuilder.many(u)) || why.contains("every creature type") || why.contains("creature type you"))) return null;
        for (String p : r[1].split(",")) { Pattern x = ABOUT.get(p); if (x != null && x.matcher(why).find()) return null; }
        return "not about the plan";
    }

    private static List<String[]> read(Path f) throws Exception { List<String[]> l = new ArrayList<>(); for (String x : Files.readAllLines(f)) l.add(x.split("\t", -1)); return l; }

    private static boolean judge(Path f) throws Exception {
        int plan = 0, bad = 0, same = 0, most = 0, late = 0, lengthy = 0, all = 0;
        Map<String, Integer> kinds = new TreeMap<>(), by = new TreeMap<>(), says = new HashMap<>();
        Map<String, Map<String, Integer>> decks = new LinkedHashMap<>();
        List<String> examples = new ArrayList<>();
        for (String[] r : read(f)) {
            if (r[4].equals("lands")) continue;
            all++;
            String s = r[8].replaceFirst("; an? [A-Z][^;]*\\.$", ".");
            decks.computeIfAbsent(r[0], k -> new HashMap<>()).merge(s, 1, Integer::sum);
            if (r[8].length() > 76) { lengthy++; examples.add("LONG " + r[8].length() + " " + r[6] + ": " + r[8]); }
            if (!r[4].equals("plan") && !r[4].equals("win") || r[5].equals("-")) continue;
            plan++;
            String w = wrong(r);
            if (w == null) continue;
            bad++;
            kinds.merge(w, 1, Integer::sum);
            by.merge(r[1].split(",")[0], 1, Integer::sum);
            says.merge(r[8], 1, Integer::sum);
            examples.add("OFF " + r[0] + " [" + r[1] + "] " + r[6] + ": " + r[8] + "  <<" + r[9] + ">>");
        }
        for (Map<String, Integer> d : decks.values()) for (int n : d.values()) { if (n > 6) { same++; late += n - 6; } most = Math.max(most, n); }
        System.out.printf("%d decks, %d cards besides lands, %d plan cards; reason not about the plan: %d (%.1f%%) %s%n", decks.size(), all, plan, bad, 100.0 * bad / Math.max(1, plan), kinds);
        System.out.println("by plan: " + by);
        System.out.println("sentences used more than 6 times in a deck: " + same + " (" + late + " cards over), most " + most + "; reasons over 76 letters: " + lengthy);
        says.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(12).forEach(e -> System.out.println("  " + e.getValue() + "x " + e.getKey()));
        Files.write(Path.of(f + ".off.txt"), examples);
        return 100.0 * bad / Math.max(1, plan) < 5;
    }

    private static boolean same(Path a, Path b) throws Exception {
        Map<String, Map<String, String>> x = new LinkedHashMap<>(), y = new LinkedHashMap<>();
        for (String[] r : read(a)) x.computeIfAbsent(r[0], k -> new TreeMap<>()).put(r[6], r[4] + r[7]);
        for (String[] r : read(b)) y.computeIfAbsent(r[0], k -> new TreeMap<>()).put(r[6], r[4] + r[7]);
        int other = 0;
        for (String k : y.keySet()) if (!y.get(k).equals(x.get(k))) { other++; if (other < 6) System.out.println("OTHER CARDS: " + k); }
        System.out.println((x.size() == y.size() && other == 0 ? "PASS" : "FAIL") + " the same cards: " + (y.size() - other) + " of " + y.size() + " decks (" + x.size() + " now)");
        return x.size() == y.size() && other == 0;
    }
}
