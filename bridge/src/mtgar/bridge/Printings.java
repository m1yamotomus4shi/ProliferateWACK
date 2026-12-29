// Proliferate fork: every printing of a card the game knows, for "Change art" (web/app/common/printings.js). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.StaticData;
import forge.card.CardEdition;
import forge.item.PaperCard;
import forge.model.FModel;

/**
 * GET /api/deck/printings?name=Sol Ring -> {"ok":true,"name":"Sol Ring","printings":[{"set":"C21","scry":"c21","setName":"Commander 2021",
 * "year":2021,"number":"263","art":1,"rarity":"Uncommon"}, ...]}, newest first. Only printings a deck line can name so that it is read
 * back as the same one ("1 Sol Ring (C21) 263"): what somebody picks is what everybody sees at the table.
 */
final class Printings {
    private Printings() { }

    private record One(JsonObject json, long date) { }

    static JsonObject of(String name) {
        LiveGame.initForge();
        JsonObject out = new JsonObject();
        PaperCard any = name == null || name.isBlank() ? null : DeckImport.find(name.trim(), null, false);
        out.addProperty("ok", any != null);
        if (any == null) { out.addProperty("error", "The game doesn't know a card with that name."); return out; }
        out.addProperty("name", any.getName());
        List<One> all = new ArrayList<>();
        for (PaperCard pc : FModel.getMagicDb().getCommonCards().getAllCards(any.getName())) {
            String set = pc.getEdition(), number = pc.getCollectorNumber();
            boolean numbered = number != null && number.matches("[^\\s*\\[\\](){}#^<>|]+") && !number.equals("N.A.");
            if (pc.isFoil() || !set.matches("[A-Za-z0-9]{2,6}")) continue;
            PaperCard back = DeckImport.find(any.getName(), set, numbered ? number : null, false);
            if (back == null || !back.getEdition().equals(set) || back.getArtIndex() != pc.getArtIndex() || !java.util.Objects.equals(back.getCollectorNumber(), number)) continue;
            CardEdition ed = StaticData.instance().getEditions().get(set);
            JsonObject o = new JsonObject();
            o.addProperty("set", set);
            long date = 0;
            if (ed != null) {
                o.addProperty("scry", ed.getScryfallCode());
                o.addProperty("setName", ed.getName());
                if (ed.getDate() != null) {
                    date = ed.getDate().getTime();
                    o.addProperty("year", ed.getDate().toInstant().atZone(java.time.ZoneOffset.UTC).getYear());
                }
            }
            if (numbered) o.addProperty("number", number);
            o.addProperty("art", pc.getArtIndex());
            if (pc.getRarity() != null) o.addProperty("rarity", pc.getRarity().getLongName());
            all.add(new One(o, date));
        }
        all.sort(Comparator.comparingLong(One::date).reversed());   // (stable: within a set as the game lists them)
        JsonArray a = new JsonArray();
        for (One o : all) a.add(o.json);
        out.add("printings", a);
        return out;
    }

    /** The printing with the card's own name on it: the usual one of "Eleven, the Mage" is the one that says "Cecily, Haunted Mage". */
    static PaperCard ownName(PaperCard p) {
        if (p == null || p.getFunctionalVariant() == null || p.getFunctionalVariant().isEmpty()) return p;
        for (PaperCard q : FModel.getMagicDb().getCommonCards().getAllCards(p.getName())) if (q.getFunctionalVariant() == null || q.getFunctionalVariant().isEmpty()) return q;
        return p;
    }
}
