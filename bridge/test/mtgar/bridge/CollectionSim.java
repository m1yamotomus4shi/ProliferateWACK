// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Measures the double check (CollectionMatch): made-up players with a bulk and real precon decks, some of them in the list, some
 * on top. Not part of the suite; no Forge start needed:
 *   CollectionSim <res folder> <scryfall-cards.json.gz> <people> <first seed>
 * Bulk: booster packs of real sets by rarity (newer sets more often), single cards by popularity, and other precons taken apart.
 * The popularity ranks are only used to make the players; the check itself never sees them.
 */
public final class CollectionSim {
    record P(String name, String set, String num, char rarity) {}

    static CollectionCards db;
    static final List<List<P>> SETS = new ArrayList<>();
    static final List<Double> SET_W = new ArrayList<>();
    static final Map<String, List<P>> PRINTS = new HashMap<>();
    static final List<String> RANKED = new ArrayList<>();
    static double[] cum;
    static final List<List<P>> PRECONS = new ArrayList<>();
    static final Map<String, int[]> TABLE = new TreeMap<>();   // case -> right, asked, wrong, asked with the wrong answer chosen
    static final List<String> WRONG = new ArrayList<>();

    public static void main(String[] a) throws Exception {
        File res = new File(a[0]);
        CollectionMatch.MORE = Double.parseDouble(System.getProperty("more", "" + CollectionMatch.MORE));   // to try other limits
        CollectionMatch.MORE_SAME = Double.parseDouble(System.getProperty("moreSame", "" + CollectionMatch.MORE_SAME));
        CollectionMatch.IN = Double.parseDouble(System.getProperty("in", "" + CollectionMatch.IN));
        CollectionMatch.OUT = Double.parseDouble(System.getProperty("out", "" + CollectionMatch.OUT));
        CollectionMatch.OUT_SHARE = Double.parseDouble(System.getProperty("outShare", "" + CollectionMatch.OUT_SHARE));
        CollectionMatch.IN_SHARE = Double.parseDouble(System.getProperty("inShare", "" + CollectionMatch.IN_SHARE));
        db = CollectionCards.fromFiles(res);
        load(res, new File(a[1]));
        int people = Integer.parseInt(a[2]);
        long seed = Long.parseLong(a[3]);
        long t0 = System.nanoTime();
        for (int i = 0; i < people; i++) person(new Random(new java.util.SplittableRandom(seed + i).nextLong()));   // neighbouring seeds of Random start alike
        System.out.printf("%d players, %.0f s; limits IN %.0f (share %.2f) OUT %.0f (share %.2f)%n", people, (System.nanoTime() - t0) / 1e9, CollectionMatch.IN, CollectionMatch.IN_SHARE, CollectionMatch.OUT, CollectionMatch.OUT_SHARE);
        System.out.printf("%-46s %6s %7s %7s %7s  %s%n", "case", "decks", "right", "asked", "wrong", "asked, with the wrong answer chosen");
        TABLE.forEach((k, v) -> { double n = v[0] + v[1] + v[2]; System.out.printf("%-46s %6.0f %6.1f%% %6.1f%% %6.2f%%  %.1f%%%n", k, n, 100 * v[0] / n, 100 * v[1] / n, 100 * v[2] / n, 100 * v[3] / n); });
        WRONG.stream().limit(40).forEach(System.out::println);
    }

    static void load(File res, File ranks) throws Exception {
        for (File f : new File(res, "editions").listFiles((d, n) -> n.endsWith(".txt"))) {
            String code = "", type = "", date = "1993-01-01";
            List<P> cards = new ArrayList<>();
            boolean in = false;
            for (String l : Files.readAllLines(f.toPath())) {
                if (l.startsWith("[")) { in = l.startsWith("[cards]"); continue; }
                if (l.startsWith("Code=")) code = l.substring(5).trim();
                if (l.startsWith("Type=")) type = l.substring(5).trim();
                if (l.startsWith("Date=")) date = l.substring(5).trim();
                var m = java.util.regex.Pattern.compile("(\\S+) ([A-Z]) ([^@$]+).*").matcher(l.trim());
                if (in && m.matches()) {
                    P p = new P(m.group(3).trim(), code.toUpperCase(), m.group(1), m.group(2).charAt(0));
                    cards.add(p);
                    if (!type.equals("Online")) PRINTS.computeIfAbsent(p.name, k -> new ArrayList<>()).add(p);
                }
            }
            if (!List.of("Core", "Expansion", "Draft", "Reprint").contains(type) || cards.size() < 100) continue;
            SETS.add(cards);
            int y = Integer.parseInt(date.substring(0, 4));
            SET_W.add(y >= 2020 ? 6.0 : y >= 2012 ? 3.0 : y >= 2003 ? 1.0 : 0.3);
        }
        try (var in = new java.util.zip.GZIPInputStream(Files.newInputStream(ranks.toPath()))) {
            JsonObject o = JsonParser.parseString(new String(in.readAllBytes(), "UTF-8")).getAsJsonObject();
            TreeMap<Integer, String> by = new TreeMap<>();
            for (var e : o.getAsJsonArray("cards")) {
                JsonArray c = e.getAsJsonArray();
                String n = db.name(c.get(0).getAsString());
                if (n != null && PRINTS.containsKey(n) && !db.basic(n)) by.putIfAbsent(c.get(2).getAsInt(), n);
            }
            RANKED.addAll(by.values());
        }
        cum = new double[RANKED.size()];
        double s = 0;
        for (int i = 0; i < cum.length; i++) cum[i] = s += 1 / Math.pow(i + 60, 0.9);
        for (File f : new File(res, "quest/commanderprecons").listFiles((d, n) -> n.endsWith(".dck"))) {
            List<P> d = new ArrayList<>();
            for (String l : Files.readAllLines(f.toPath())) {
                if (!l.matches("\\d+ .+")) continue;
                String[] p = l.substring(l.indexOf(' ') + 1).split("\\|");
                String n = db.name(p[0].replaceFirst("\\+$", ""));
                if (n == null) continue;
                List<P> all = PRINTS.getOrDefault(n, List.of(new P(n, "", "", 'C')));
                P hit = all.stream().filter(x -> p.length > 1 && x.set.equals(p[1])).findFirst().orElse(all.get(0));
                for (int i = Integer.parseInt(l.substring(0, l.indexOf(' '))); i > 0; i--) d.add(hit);
            }
            // two editions of one precon can't be told apart, and which of them is in the list makes no difference to any number
            java.util.Set<String> names = new java.util.HashSet<>(d.stream().map(P::name).toList());
            if (d.size() >= 95 && PRECONS.stream().noneMatch(x -> x.stream().map(P::name).distinct().filter(names::contains).count() > 0.8 * names.size())) PRECONS.add(d);
        }
        System.out.println(db.size() + " cards, " + SETS.size() + " booster sets, " + PRECONS.size() + " precons, " + RANKED.size() + " ranked");
    }

    static P popular(Random r) {
        int i = java.util.Arrays.binarySearch(cum, r.nextDouble() * cum[cum.length - 1]);
        String n = RANKED.get(Math.min(cum.length - 1, i < 0 ? -i - 1 : i));
        List<P> all = PRINTS.get(n);
        return all.get(r.nextInt(all.size()));
    }

    static void packs(List<P> bulk, int n, Random r) {
        int kinds = 1 + r.nextInt(Math.max(2, n / 400));
        double w = SET_W.stream().mapToDouble(x -> x).sum();
        for (int k = 0; k < kinds; k++) {
            double x = r.nextDouble() * w;
            int i = 0;
            while (i < SETS.size() - 1 && (x -= SET_W.get(i)) > 0) i++;
            Map<Character, List<P>> by = new HashMap<>();
            for (P p : SETS.get(i)) by.computeIfAbsent(p.rarity == 'M' ? 'R' : p.rarity, z -> new ArrayList<>()).add(p);
            for (int j = 0; j < n / kinds; j++) {
                List<P> l = by.get(j % 14 < 10 ? 'C' : j % 14 < 13 ? 'U' : 'R');
                if (l != null) bulk.add(l.get(r.nextInt(l.size())));
            }
        }
    }

    static CollectionState.Card card(P p, int codes, Random r) {
        boolean known = codes == 2 || codes == 1 && r.nextBoolean();
        return known ? new CollectionState.Card(p.name, p.set, p.num, "", "", "", "", true, "") : new CollectionState.Card(p.name, "", "", "", "", "", "", false, "");
    }

    static void person(Random r) {
        int size = (int) (500 * Math.pow(80, r.nextDouble()));
        List<P> bulk = new ArrayList<>();
        double singles = 0.1 + 0.35 * r.nextDouble();
        packs(bulk, (int) (size * (1 - singles)), r);
        while (bulk.size() < size) bulk.add(popular(r));
        List<List<P>> pre = new ArrayList<>(PRECONS);
        Collections.shuffle(pre, r);
        if (r.nextInt(3) == 0) for (int i = r.nextInt(4); i > 0; i--) bulk.addAll(pre.remove(0));   // precons taken apart long ago
        int n = 1 + (int) (40 * Math.pow(r.nextDouble(), 2));
        int style = r.nextInt(20), codes = r.nextDouble() < 0.7 ? 2 : r.nextInt(2);   // set codes in the list: all, half, none
        double pIn = style < 8 ? 1 : style < 15 ? 0 : 0.5;
        CollectionState s = new CollectionState();
        List<CollectionState.Deck> decks = new ArrayList<>();
        Map<Integer, String[]> truth = new HashMap<>();
        for (int i = 0; i < n; i++) {
            List<P> deck = new ArrayList<>(pre.get(i));
            java.util.Set<P> late = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            boolean stale = r.nextInt(4) == 0;   // the list was made before the deck was changed: the new cards aren't in it
            int changed = r.nextInt(3) == 0 ? 0 : r.nextInt(3) > 0 ? 1 + r.nextInt(12) : 12 + r.nextInt(30);
            for (int k = 0; k < changed; k++) {   // swapped: the old card went to the bulk (or away), the new one is popular
                int at = r.nextInt(deck.size());
                if (db.basic(deck.get(at).name)) continue;
                if (r.nextInt(10) < 7) bulk.add(deck.get(at));
                P x = popular(r);
                if (deck.stream().noneMatch(y -> y.name.equals(x.name))) { P one = new P(x.name, x.set, x.num, x.rarity); deck.set(at, one); if (stale) late.add(one); }
            }
            boolean in = r.nextDouble() < pIn, part = r.nextInt(25) == 0;
            double share = part ? 0.35 + 0.3 * r.nextDouble() : in ? 1 : 0;
            boolean otherPrints = in && r.nextInt(10) == 0;   // typed into the list by name, the program chose a version
            for (P p : deck) if (!late.contains(p) && r.nextDouble() < share) bulk.add(otherPrints && r.nextBoolean() ? any(p, r) : p);
            // the deck's list in the app: as it is, or some cards behind; with its versions, without, or with versions some program chose
            List<P> shown = new ArrayList<>(deck);
            if (r.nextInt(5) == 0) for (int k = 1 + r.nextInt(8); k > 0; k--) shown.set(r.nextInt(shown.size()), popular(r));
            int v = r.nextInt(4);
            List<CollectionState.Want> wants = new ArrayList<>();
            for (P p : shown) wants.add(new CollectionState.Want(card(v == 3 ? any(p, r) : p, v == 2 ? 0 : 2, r), 1, false));
            CollectionState.Deck d = s.newDeck("Deck " + i, wants);
            decks.add(d);
            truth.put(d.id, new String[] {part ? "half" : in ? "in" : "out", "deck list " + (v < 2 ? "right versions" : v == 2 ? "names only" : "other versions"), changed == 0 ? "unchanged" : (changed < 12 ? "1-11 changed" : "12-41 changed") + (stale && in ? " after the list" : "")});
        }
        for (P p : bulk) s.add(new CollectionState.Pile(card(p, codes, r), "", 0, CollectionState.LIST), 1);
        CollectionMatch.decide(s, db, decks, (d, v) -> {
            String[] t = truth.get(d.id);
            // half in the list: "in" is right (sets aside what is there, adds the rest); "out" would count that half twice
            String right = t[0].equals("out") ? "out" : "in";
            int col = v.how().equals("ask") ? 1 : v.how().equals(right) ? 0 : 2;
            boolean bad = col == 1 && !v.likely().equals(right);
            String big = size < 2000 ? "a 500-2,000" : size < 10000 ? "b 2,000-10,000" : "c 10,000-40,000";
            for (String k : List.of("0 ALL", "1 truth: " + t[0], "2 bulk " + big + ", " + t[0], "3 " + t[1] + ", " + t[0], "4 list codes " + (codes == 2 ? "all" : codes == 1 ? "half" : "none") + ", " + t[0], "5 " + t[2] + ", " + t[0])) {
                int[] c = TABLE.computeIfAbsent(k, z -> new int[4]);
                c[col]++;
                if (bad) c[3]++;
            }
            if (col == 2) WRONG.add("  WRONG " + v.how() + ", truth " + t[0] + ": bulk " + size + " codes " + codes + " " + t[1] + " " + t[2] + " " + v);
            return v.how().equals("ask") ? v.likely() : v.how();
        });
        s.check();
    }

    static P any(P p, Random r) {
        List<P> all = PRINTS.getOrDefault(p.name, List.of(p));
        return all.get(r.nextInt(all.size()));
    }
}
