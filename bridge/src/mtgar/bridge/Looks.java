// Proliferate fork: everyone's card sleeves, playmats and foils at one table. GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What each player of a room chose for their cards. Held in memory only while the room is open: nothing is written to the
 * host's disk. A picture arrives in parts (a lobby message is at most 64 KB) as base64 and must be a small JPEG: a player's
 * page draws the chosen picture anew before sending it, which also drops what a photo says about where it was taken.
 *   {"type":"look","kind":"sleeve"|"mat","part":0,"of":3,"data":"..."}    of 0 = none any more
 *   {"type":"look","kind":"style","foil":"off|marked|cmd|all","finish":"rainbow|galaxy|etched","tag":"..."}   sent last
 */
final class Looks {
    static final int MAX_SLEEVE = 160 * 1024, MAX_MAT = 480 * 1024, MAX_PARTS = 16, MAX_SIDE = 2048;   // base64 characters; pixels
    private static final Pattern FOIL = Pattern.compile("off|marked|cmd|all"), FINISH = Pattern.compile("rainbow|galaxy|etched"),
            TAG = Pattern.compile("[A-Za-z0-9.-]{0,40}"), BASE64 = Pattern.compile("[A-Za-z0-9+/]*={0,2}");

    static final class Look {
        String name, foil = "marked", finish = "rainbow", tag = "";
        int matY = 50;   // 0.7.1: which part of the playmat shows where the frame is lower than the picture: 0 = its top, 100 = its bottom
        final Map<String, String> pictures = new LinkedHashMap<>();   // "sleeve", "mat" -> base64
        final Map<String, String[]> parts = new LinkedHashMap<>();
        int rev;
    }

    private final Map<String, Look> looks = new LinkedHashMap<>();
    private int rev;

    /** Raised with every change (the host's page asks for the looks again when it moved). */
    synchronized int rev() { return rev; }
    synchronized String tag(String id) { Look l = looks.get(id); return l == null ? "" : l.tag; }
    synchronized void remove(String id) { if (looks.remove(id) != null) rev++; }

    /** One message from that player. Returns the kind that is complete now ("sleeve", "mat", "style"), or null; throws with the text for the player. */
    synchronized String apply(String id, String name, JsonObject m) {
        String kind = OnlineHost.str(m, "kind");
        Look l = looks.computeIfAbsent(id, k -> new Look());
        l.name = name;
        if (kind.equals("style")) {
            String foil = OnlineHost.str(m, "foil"), finish = OnlineHost.str(m, "finish"), tag = OnlineHost.str(m, "tag");
            if (FOIL.matcher(foil).matches()) l.foil = foil;
            if (FINISH.matcher(finish).matches()) l.finish = finish;
            if (TAG.matcher(tag).matches()) l.tag = tag;
            int y = number(m, "matY");
            l.matY = y >= 0 && y <= 100 ? y : 50;
            l.rev = ++rev;
            return kind;
        }
        int max = kind.equals("sleeve") ? MAX_SLEEVE : kind.equals("mat") ? MAX_MAT : 0;
        if (max == 0) throw new IllegalArgumentException("Unknown picture.");
        int of = number(m, "of"), part = number(m, "part");
        if (of == 0) {
            l.parts.remove(kind);
            l.pictures.remove(kind);
            l.rev = ++rev;
            return kind;
        }
        String data = OnlineHost.str(m, "data");
        if (of < 0 || of > MAX_PARTS || part < 0 || part >= of || !BASE64.matcher(data).matches()) throw new IllegalArgumentException("That picture did not arrive in one piece.");
        String[] parts = l.parts.get(kind);
        if (part == 0 || parts == null || parts.length != of) l.parts.put(kind, parts = new String[of]);
        parts[part] = data;
        int size = 0;
        for (String p : parts) size += p == null ? 0 : p.length();
        if (size > max) { l.parts.remove(kind); throw new IllegalArgumentException("That picture is too large."); }
        for (String p : parts) if (p == null) return null;
        l.parts.remove(kind);
        String all = String.join("", parts);
        checkJpeg(all);
        l.pictures.put(kind, all);
        l.rev = ++rev;
        return kind;
    }

    /** What the others get of this player's look: one message for each kind asked for (null = all of them). */
    synchronized List<JsonObject> messages(String id, String only) {
        List<JsonObject> out = new ArrayList<>();
        Look l = looks.get(id);
        if (l == null) return out;
        for (String kind : new String[] {"style", "sleeve", "mat"}) {
            if (only != null && !only.equals(kind)) continue;
            JsonObject o = new JsonObject();
            o.addProperty("type", "look");
            o.addProperty("who", l.name);
            o.addProperty("kind", kind);
            if (kind.equals("style")) {
                o.addProperty("foil", l.foil);
                o.addProperty("finish", l.finish);
                o.addProperty("matY", l.matY);
            } else {
                String p = l.pictures.get(kind);
                if (p == null && only == null) continue;
                o.addProperty("data", p == null ? "" : p);
            }
            out.add(o);
        }
        return out;
    }

    /** Every look but one player's own. */
    synchronized List<JsonObject> others(String id) {
        List<JsonObject> out = new ArrayList<>();
        for (String k : looks.keySet()) if (!k.equals(id)) out.addAll(messages(k, null));
        return out;
    }

    synchronized JsonObject view(String id) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("rev", rev);
        JsonArray a = new JsonArray();
        others(id).forEach(a::add);
        o.add("looks", a);
        return o;
    }

    private static int number(JsonObject m, String key) {
        try { return m.get(key).getAsInt(); } catch (RuntimeException e) { return -1; }
    }

    /** A JPEG of a sane size, by its own header: a page of the others opens it, so nothing else is passed on. */
    static void checkJpeg(String base64) {
        byte[] b;
        try { b = Base64.getDecoder().decode(base64); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("That picture did not arrive in one piece."); }
        int[] size = jpegSize(b);
        if (size == null) throw new IllegalArgumentException("That is not a JPEG picture.");
        if (size[0] < 1 || size[1] < 1 || size[0] > MAX_SIDE || size[1] > MAX_SIDE) throw new IllegalArgumentException("That picture is too large.");
    }

    /** {width, height} from the frame header, or null. */
    static int[] jpegSize(byte[] b) {
        if (b.length < 12 || (b[0] & 255) != 0xFF || (b[1] & 255) != 0xD8) return null;
        for (int i = 2; i + 9 < b.length; ) {
            if ((b[i] & 255) != 0xFF) return null;
            int marker = b[i + 1] & 255;
            if (marker == 0xFF) { i++; continue; }
            if (marker == 0xDA || marker == 0xD9) return null;   // the picture itself, and no size before it
            int length = (b[i + 2] & 255) << 8 | b[i + 3] & 255;
            if (length < 2) return null;
            if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC)
                return new int[] {(b[i + 7] & 255) << 8 | b[i + 8] & 255, (b[i + 5] & 255) << 8 | b[i + 6] & 255};
            i += 2 + length;
        }
        return null;
    }
}
