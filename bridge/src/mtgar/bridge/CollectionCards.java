// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

import forge.model.FModel;

/**
 * My Collection: every card name, set and printing, as the import and the double check need them. Filled from Forge's own
 * set lists (forge()), or by a test from a few lines (addSet / addPrint), so all of the collection's logic runs without Forge.
 * The set lists also name cards Forge has no rules for yet: owning a card has nothing to do with the game knowing it.
 */
final class CollectionCards {
    /** One set. nums: collector number (normalised) -> {number as printed, card name}; names: card name -> its numbers there. */
    static final class CardSet {
        final String code, name, scryfall;
        final Map<String, String[]> nums = new HashMap<>();
        final Map<String, List<String>> names = new HashMap<>();
        CardSet(String code, String name, String scryfall) { this.code = code; this.name = name; this.scryfall = scryfall; }
    }

    /** A version of a card. sure = false: the file didn't say clearly which one ("version not sure"). */
    record Print(String set, String number, boolean sure) {}

    private final Map<String, CardSet> setByCode = new HashMap<>(), setByName = new HashMap<>();
    private final Map<String, String> exact = new HashMap<>(), byKey = new HashMap<>(), faces = new HashMap<>();
    private final Map<String, Integer> printings = new LinkedHashMap<>(), staples = new HashMap<>();
    private final Map<String, String> rarities = new HashMap<>();   // the newest version's, for a card whose version isn't known
    private final Map<String, String[]> only = new HashMap<>();   // the one version of a card that has only one
    private final Map<String, String> typed = new java.util.concurrent.ConcurrentHashMap<>();
    /** Names these lists lack (a card newer than this Forge): the real name, or null. */
    UnaryOperator<String> more = n -> null;

    // ------------------------------------------------------------------ filling

    /** Several codes may mean one set; an earlier set keeps a code that two sets claim. */
    CardSet addSet(String code, String name, String scryfall, String... other) {
        CardSet s = new CardSet(code.toUpperCase(Locale.ROOT), name == null ? code : name, scryfall == null || scryfall.isBlank() ? code.toUpperCase(Locale.ROOT) : scryfall.toUpperCase(Locale.ROOT));
        CardSet same = setByCode.get(s.code);
        if (same == null || !same.code.equals(s.code)) setByCode.put(s.code, s);   // its own code beats another set's second code
        setByCode.putIfAbsent(s.scryfall, s);
        for (String o : other) if (o != null && !o.isBlank()) setByCode.putIfAbsent(o.toUpperCase(Locale.ROOT), s);
        setByName.putIfAbsent(CardLookup.key(s.name), s);
        return s;
    }

    void addPrint(CardSet s, String number, String name) { addPrint(s, number, name, ""); }

    /** rarity: "M", "R", "U", "C", "S" (special), "L" (basic land) as in Forge's set lists; "" = not known. */
    void addPrint(CardSet s, String number, String name, String rarity) {
        addName(name);
        String num = number == null ? "" : number.trim();
        s.nums.putIfAbsent(num(num), new String[] {num, name, rarity});
        if (!rarity.isEmpty()) rarities.put(name, rarity);
        s.names.computeIfAbsent(name, k -> new ArrayList<>(1)).add(num);
        if (printings.merge(name, 1, Integer::sum) == 1) only.put(name, new String[] {s.code, num});
        else only.remove(name);
    }

    void addName(String name) {
        exact.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
        String k = CardLookup.key(name);
        if (!k.isEmpty() && !name.contains("_")) byKey.putIfAbsent(k, name);
        int cut = name.indexOf(" // ");
        if (cut > 0) { addFace(name.substring(0, cut), name); addFace(name.substring(cut + 4), name); }
    }

    /** A second name of a card: its back, a half, a name printed on one version only. A real card of that name goes first. */
    void addFace(String face, String card) {
        String k = CardLookup.key(face);
        if (!k.isEmpty()) faces.putIfAbsent(k, card);
    }

    /** How many precon decks hold this card: the measure for "nearly everybody owns it". */
    void addStaple(String name) { staples.merge(name, 1, Integer::sum); }

    // ------------------------------------------------------------------ asking

    /** The card's name as we keep it, or null. Capitals, accents and punctuation don't matter; "Front // Back", "Name (Extended Art)". */
    String name(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String hit = typed.get(raw);
        if (hit == null) {
            hit = find(raw.trim());
            if (typed.size() > 200_000) typed.clear();
            typed.put(raw, hit == null ? "" : hit);
        }
        return hit == null || hit.isEmpty() ? null : hit;
    }

    private String find(String n) {
        String c = whole(n);
        if (c != null) return c;
        String s = n;
        for (int i = 0; i < 4; i++) {   // "Name (Extended Art) (0472)", "Name [Borderless]", "Name - Foil"
            String cut = s.replaceFirst("\\s*(?:\\([^()]*\\)|\\[[^\\[\\]]*\\])\\s*$", "").replaceFirst("(?i)\\s+-\\s+(?:foil|etched foil|borderless|extended art|showcase|retro frame|\\d+)$", "").trim();
            if (cut.equals(s) || cut.isEmpty()) break;
            s = cut;
            c = whole(s);
            if (c != null) return c;
        }
        return more.apply(n);
    }

    private String whole(String n) {
        n = n.replace("\u00C6", "Ae").replace("\u00E6", "ae");
        String c = exact.get(n.toLowerCase(Locale.ROOT));
        if (c != null) return c;
        String k = CardLookup.key(n);
        if (k.isEmpty()) return null;
        c = byKey.get(k);
        if (c != null) return c;
        String[] half = n.split("\\s*/{1,2}\\s*", 2);
        if (half.length == 2 && !half[0].isBlank() && !half[1].isBlank()) {   // the front, when the second half isn't another card's
            String a = one(half[0]), b = one(half[1]);
            // "Grave Researcher // Reanimate" is Grave Researcher; "Start // Ice" is nothing: Start is only half of a card itself
            return a != null && (b == null || b.equals(a) || !a.contains(" // ")) ? a : null;
        }
        return faces.get(k);
    }

    private String one(String n) {
        String k = CardLookup.key(n), c = byKey.get(k);
        return c != null ? c : faces.get(k);
    }

    /** A set by its code or by its name, or null. */
    CardSet set(String codeOrName) {
        if (codeOrName == null || codeOrName.isBlank()) return null;
        CardSet s = setByCode.get(codeOrName.trim().toUpperCase(Locale.ROOT));
        if (s != null) return s;
        String k = CardLookup.key(codeOrName);
        s = setByName.get(k);
        if (s == null && k.startsWith("the list")) s = setByCode.get("PLST");
        return s;
    }

    /**
     * Which version a file means. What the file says is kept even when our lists don't have it; nothing is guessed without
     * a mark: no set, a number that belongs to another card, or several versions in that set = not sure.
     * exactId: the row has a Scryfall ID, so somebody's program did know the version.
     */
    Print print(String name, String set, String setName, String number, boolean exactId) {
        String no = num(number);
        CardSet s = set(set);
        if (s == null) s = set(setName);
        if (s == null) {
            if (set != null && !set.isBlank() && set.trim().length() <= 8) return new Print(set.trim().toUpperCase(Locale.ROOT), number == null ? "" : number.trim(), exactId && !no.isEmpty());
            if (set == null || set.isBlank()) {
                String[] one = setName == null || setName.isBlank() ? only.get(name) : null;
                if (one != null) return new Print(one[0], one[1], true);
            }
            return new Print("", "", false);
        }
        if (s.code.equals("PLST") && set(setName) == s) no = no.replace(' ', '-');
        // a hand-kept list's "41 or 442", "379/179", "382-384 (dash)": the first of them that is this card, marked not sure
        if (!s.code.equals("PLST") && !no.isEmpty() && s.nums.get(no) == null && MESSY.matcher(no).find()) {
            for (String part : MESSY.split(no)) {
                String[] one = s.nums.get(num(part));
                if (one != null && one[1].equals(name)) return new Print(s.code, one[0], false);
            }
            no = "";
            number = "";
        }
        String[] at = no.isEmpty() ? null : s.nums.get(no);
        if (at != null && at[1].equals(name)) return new Print(s.code, at[0], true);
        if (at == null && !no.isEmpty()) {   // "40s", "125p", "741z": a promo or special version of that number
            String[] plain = s.nums.get(no.replaceFirst("(?<=\\d)[a-z]$", ""));
            if (plain != null && plain[1].equals(name)) return new Print(s.code, number.trim(), true);
        }
        if (at == null && !no.isEmpty()) return new Print(s.code, number.trim().replaceAll("^=?\"|\"$", ""), exactId);   // a version newer than our lists
        List<String> here = s.names.getOrDefault(name, List.of());
        return here.size() == 1 ? new Print(s.code, here.get(0), no.isEmpty()) : new Print(s.code, "", false);
    }

    /**
     * fb-0374: the card with this number in this set, or null. For a name we can't read ("Fouille du Cellier", a Chinese Swamp):
     * set and number are the same in every language.
     */
    String at(String set, String setName, String number) {
        CardSet s = set(set);
        if (s == null) s = set(setName);
        String no = num(number);
        if (s == null || no.isEmpty()) return null;
        String[] at = s.nums.get(no);
        if (at == null) at = s.nums.get(no.replaceFirst("(?<=\\d)[a-z]$", ""));   // "47p": the promo of 47
        return at == null ? null : at[1];
    }

    private static final java.util.regex.Pattern MESSY = java.util.regex.Pattern.compile("[\\s;,/\u2013\u2014]+");

    /** "007" = "7", "7.0" = "7", ="007" = "7"; what Excel turned into a date is no number at all. */
    static String num(String n) {
        if (n == null) return "";
        String s = n.trim().toLowerCase(Locale.ROOT).replaceAll("^=?\"?|\"$", "").replaceFirst("^#", "").trim();
        if (s.matches("\\d+\\.0+")) s = s.substring(0, s.indexOf('.'));
        if (DATE.matcher(s).matches()) return "";
        return s.replaceFirst("^0+(?=[0-9])", "");
    }

    private static final java.util.regex.Pattern DATE = java.util.regex.Pattern.compile(
            "(?:\\d{1,2}[-/. ])?(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|mai|okt|dez)[a-z]*\\.?(?:[-/. ]\\d{1,4})?|\\d{1,4}/\\d{1,2}/\\d{1,4}|\\d(?:\\.\\d+)?e[+-]\\d+");

    boolean basic(String name) {
        return switch (name) {
            case "Plains", "Island", "Swamp", "Mountain", "Forest", "Wastes", "Snow-Covered Plains", "Snow-Covered Island", "Snow-Covered Swamp",
                 "Snow-Covered Mountain", "Snow-Covered Forest", "Snow-Covered Wastes" -> true;
            default -> false;
        };
    }

    /** The rarity of this version; when it isn't known which one, that of its set, else of the newest version. "" = not known. */
    String rarity(String name, String set, String number) {
        CardSet s = set.isEmpty() ? null : setByCode.get(set);
        if (s != null) {
            String[] at = number.isEmpty() ? null : s.nums.get(num(number));
            if (at == null || !at[1].equals(name)) { List<String> here = s.names.get(name); at = here == null ? null : s.nums.get(num(here.get(0))); }
            if (at != null && at[1].equals(name) && !at[2].isEmpty()) return at[2];
        }
        return rarities.getOrDefault(name, "");
    }

    int printings(String name) { return printings.getOrDefault(name, 1); }
    int staple(String name) { return staples.getOrDefault(name, 0); }
    Iterable<String> names() { return printings.keySet(); }
    int size() { return printings.size(); }

    /** The set's code as other programs write it (Scryfall's). */
    String outCode(String code) {
        CardSet s = setByCode.get(code);
        return s == null || set(s.scryfall) != s ? code : s.scryfall;   // two of Forge's sets may be one of Scryfall's: then our own code, so it reads back
    }

    String setName(String code) {
        CardSet s = setByCode.get(code);
        return s == null ? "" : s.name;
    }

    // ------------------------------------------------------------------ Forge

    private static volatile CollectionCards loaded;

    /** Forge's set lists; built once, on first use (Forge must be loaded). */
    static CollectionCards forge() {
        CollectionCards c = loaded;
        if (c != null) return c;
        synchronized (CollectionCards.class) {
            if (loaded != null) return loaded;
            c = new CollectionCards();
            var db = FModel.getMagicDb();
            // a set may list a card under the other name printed on it ("Goben, Gene-Splice Savant" in OM1 is Norman Osborn)
            Map<String, String> otherName = new HashMap<>();
            for (forge.item.PaperCard pc : db.getCommonCards().getAllCards())
                if (!pc.getDisplayName().equals(pc.getName())) otherName.put(pc.getEdition() + "|" + pc.getDisplayName(), pc.getName());
            for (forge.card.CardEdition e : db.getEditions().getOrderedEditions()) {
                if (e.getCode() == null || e.getCode().equals(forge.card.CardEdition.UNKNOWN_CODE)) continue;
                CardSet s = c.addSet(e.getCode(), e.getName(), e.getScryfallCode(), e.getCode2(), e.getAlias());
                for (forge.card.CardEdition.EditionEntry x : e.getAllCardsInSet()) {
                    String real = otherName.get(e.getCode() + "|" + x.name());
                    c.addPrint(s, x.collectorNumber(), real == null ? x.name() : real, x.rarity() == null || x.rarity().toString().equals("?") ? "" : x.rarity().toString());
                    if (real != null) c.addFace(x.name(), real);
                    String flavor = x.getFlavorName();
                    if (flavor != null && !flavor.isBlank()) c.addFace(flavor, x.name());
                }
            }
            for (forge.item.PaperCard pc : db.getCommonCards().getUniqueCards()) {
                c.addName(pc.getName());
                var back = pc.getRules().getOtherPart();
                if (back != null) c.addFace(back.getName(), pc.getName());
            }
            java.io.File[] precons = new java.io.File(LiveGame.PRECONS).listFiles((d, f) -> f.endsWith(".dck"));
            if (precons != null) for (java.io.File f : precons) c.addPrecon(f);
            c.extras();
            CollectionCards done = c;
            c.more = n -> {
                String real = DeckImportFlavorNames.realName(CardLookup.key(n));
                if (real != null) return done.whole(real) != null ? done.whole(real) : real;
                ScryfallBulk.Info i = ScryfallBulk.card(n);
                return i == null ? null : i.name();
            };
            return loaded = c;
        }
    }

    /** Codes some programs write that no set list has. */
    void extras() {
        CardSet list = setByCode.get("PLST");
        if (list != null) { setByCode.putIfAbsent("LIST", list); setByName.putIfAbsent("the list reprints", list); }
    }

    /** Counts the cards of one precon file (staples). */
    void addPrecon(java.io.File f) {
        try {
            for (String l : java.nio.file.Files.readAllLines(f.toPath())) {
                if (!l.matches("\\d+ .+")) continue;
                String n = name(l.substring(l.indexOf(' ') + 1).split("\\|")[0].replaceFirst("\\+$", ""));
                if (n != null) addStaple(n);
            }
        } catch (java.io.IOException e) {
            System.err.println("Collection: precon " + f.getName() + " skipped: " + e);
        }
    }

    // ------------------------------------------------------------------ tests: the same lists straight from Forge's set files

    /** Reads res/editions and the precons without starting Forge (tests, simulation). */
    static CollectionCards fromFiles(java.io.File res) throws java.io.IOException {
        CollectionCards c = new CollectionCards();
        List<Object[]> all = new ArrayList<>();
        for (java.io.File f : new java.io.File(res, "editions").listFiles((d, n) -> n.endsWith(".txt"))) {
            Map<String, String> meta = new HashMap<>();
            List<String[]> cards = new ArrayList<>();
            String sec = "";
            for (String l : java.nio.file.Files.readAllLines(f.toPath())) {
                l = l.trim();
                if (l.startsWith("[")) { sec = l; continue; }
                if (sec.equals("[metadata]")) { int q = l.indexOf('='); if (q > 0) meta.put(l.substring(0, q), l.substring(q + 1).trim()); continue; }
                if (sec.equals("[tokens]") || sec.equals("[other]")) continue;
                java.util.regex.Matcher m = LINE.matcher(l);
                if (!m.matches()) continue;
                java.util.regex.Matcher fl = FLAVOR.matcher(l);
                cards.add(new String[] {m.group(1), m.group(3).trim(), fl.find() ? fl.group(1) : null, m.group(2)});
            }
            if (meta.get("Code") != null) all.add(new Object[] {meta, cards});
        }
        all.sort(java.util.Comparator.comparing(o -> String.valueOf(((Map<?, ?>) o[0]).get("Date"))));
        for (Object[] o : all) {
            @SuppressWarnings("unchecked") Map<String, String> m = (Map<String, String>) o[0];
            CardSet s = c.addSet(m.get("Code"), m.get("Name"), m.get("ScryfallCode"), m.get("Code2"), m.get("Alias"));
            @SuppressWarnings("unchecked") List<String[]> cards = (List<String[]>) o[1];
            for (String[] x : cards) {
                c.addPrint(s, x[0], x[1], x[3]);
                if (x[2] != null) c.addFace(x[2], x[1]);
            }
        }
        java.io.File[] precons = new java.io.File(res, "quest/commanderprecons").listFiles((d, n) -> n.endsWith(".dck"));
        if (precons != null) for (java.io.File f : precons) c.addPrecon(f);
        c.extras();
        return c;
    }

    private static final java.util.regex.Pattern LINE = java.util.regex.Pattern.compile("(\\S+) ([A-Z]) ([^@$]+).*"),
            FLAVOR = java.util.regex.Pattern.compile("\"flavorName\": \"([^\"]*)\"");
}
