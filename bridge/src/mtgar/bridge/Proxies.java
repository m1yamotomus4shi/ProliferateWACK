// Proliferate fork: "Convert to proxy": a player's own pictures for their cards (web/app/common/proxies.js). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * One picture for each card name, in the folder "proxies" beside the decks: the pictures as JPEG files and index.json (name -> file,
 * on). Only a picture: the rules engine never hears of it. A picture that is switched off (the player picked a printing again) stays,
 * so nobody loses an upload; deleting is a request of its own.
 */
final class Proxies {
    static final int MAX = 300;
    private record One(String file, boolean on, long at) { }
    private final Path dir;
    private Map<String, One> all;

    Proxies(Path dir) { this.dir = dir; }

    private Map<String, One> all() {
        if (all != null) return all;
        Map<String, One> m = new LinkedHashMap<>();
        try {
            Path f = dir.resolve("index.json");
            if (Files.isRegularFile(f)) for (var e : JsonParser.parseString(Files.readString(f)).getAsJsonObject().entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                String file = o.get("file").getAsString();
                if (file.matches("[0-9a-f]{8,64}\\.jpg") && Files.isRegularFile(dir.resolve(file))) m.put(e.getKey(), new One(file, o.get("on").getAsBoolean(), o.get("at").getAsLong()));
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[proxies] the list could not be read: " + e);
        }
        return all = m;
    }

    private void write() throws IOException {
        JsonObject o = new JsonObject();
        all().forEach((name, p) -> {
            JsonObject x = new JsonObject();
            x.addProperty("file", p.file);
            x.addProperty("on", p.on);
            x.addProperty("at", p.at);
            o.add(name, x);
        });
        Files.createDirectories(dir);
        Path tmp = dir.resolve("index.json.tmp");
        Files.writeString(tmp, o.toString());
        Files.move(tmp, dir.resolve("index.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    synchronized JsonObject list() {
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        JsonArray a = new JsonArray();
        all().forEach((name, p) -> {
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("on", p.on);
            o.addProperty("v", Long.toString(p.at, 36));
            a.add(o);
        });
        out.add("proxies", a);
        return out;
    }

    /** {"name","data": base64 JPEG} keeps a picture; {"name","op":"on"|"off"|"delete"} changes one. */
    synchronized JsonObject change(JsonObject req) throws IOException {
        String name = OnlineHost.str(req, "name").trim(), op = OnlineHost.str(req, "op"), data = OnlineHost.str(req, "data");
        One old = all().get(name);
        if (!data.isEmpty()) {
            if (name.isEmpty() || name.length() > 160) return AppServer.error("Which card is this picture for?");
            if (old == null && all().size() >= MAX) return AppServer.error("You have " + MAX + " proxies already. Delete one first.");
            if (data.length() > Looks.MAX_PROXY) return AppServer.error("That picture is too large.");
            try { Looks.checkJpeg(data); } catch (IllegalArgumentException e) { return AppServer.error(e.getMessage()); }
            String file = hash(name) + ".jpg";
            Files.createDirectories(dir);
            Path tmp = dir.resolve(file + ".tmp");
            Files.write(tmp, Base64.getDecoder().decode(data));
            Files.move(tmp, dir.resolve(file), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            all().put(name, new One(file, true, System.currentTimeMillis()));
        } else if (old == null) return AppServer.error("There is no proxy for that card.");
        else if (op.equals("delete")) { all().remove(name); Files.deleteIfExists(dir.resolve(old.file)); }
        else all().put(name, new One(old.file, op.equals("on"), old.at));
        write();
        return list();
    }

    /** The picture, or null. */
    synchronized byte[] picture(String name) throws IOException {
        One p = all().get(name);
        return p == null ? null : Files.readAllBytes(dir.resolve(p.file));
    }

    /** The pictures in use for these cards: name -> base64 (a room gets them: OnlineHost). */
    synchronized Map<String, String> used(Iterable<String> names) {
        Map<String, String> out = new LinkedHashMap<>();
        List<String> want = new ArrayList<>();
        names.forEach(want::add);
        for (String n : want) {
            One p = all().get(n);
            if (p != null && p.on && out.size() < Looks.MAX_PROXIES) try { out.put(n, Base64.getEncoder().encodeToString(Files.readAllBytes(dir.resolve(p.file)))); } catch (IOException e) { /* that card without */ }
        }
        return out;
    }

    private static String hash(String name) {
        try { return String.format("%064x", new java.math.BigInteger(1, MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8)))).substring(0, 32); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
