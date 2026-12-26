// Proliferate fork: "Copy decks" (DeckCopy.java, AppServer.takeDecks). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

/** java bridge/Launcher.java test copyDecks: what arrives is checked, and no deck here is ever lost. */
final class DeckCopyTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    private static byte[] pack(String... fileAndText) throws IOException {
        JsonArray a = new JsonArray();
        for (int i = 0; i < fileAndText.length; i += 2) {
            JsonObject o = new JsonObject();
            o.addProperty("file", fileAndText[i]);
            o.addProperty("text", fileAndText[i + 1]);
            a.add(o);
        }
        JsonObject all = new JsonObject();
        all.add("decks", a);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(out)) { z.write(all.toString().getBytes(StandardCharsets.UTF_8)); }
        return out.toByteArray();
    }

    static void copyDecks() throws Exception {
        // names from the other device can't leave the decks folder, and two that become the same one both stay
        List<String> names = DeckCopy.read(pack("../../evil.txt", "1 Sol Ring", "C:\\x\\y.TXT", "1 Sol Ring", "Elves!.txt", "1 Forest", "Elves?.txt", "2 Forest",
                "run.exe", "1 Sol Ring", "README.txt", "x", "empty.txt", " ", "Clavile\u00f1o.dck", "[metadata]")).stream().map(AppServer.CopiedDeck::file).toList();
        check(names.size() == 5 && names.stream().noneMatch(n -> n.contains("/") || n.contains("\\") || n.contains("..") || n.contains(":")), "clean names: " + names);
        check(names.contains("Elves.txt") && names.contains("Elves 2.txt") && names.contains("Clavile\u00f1o.dck"), "names kept: " + names);
        for (byte[] bad : new byte[][] {{1, 2, 3}, pack()}) {
            try { DeckCopy.read(bad); check(false, "damaged decks were taken"); } catch (IOException e) { /* good */ }
        }

        Path dir = Files.createTempDirectory("proliferate-copy-test");
        AppServer app = new AppServer(dir.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        Files.writeString(dir.resolve("Same.txt"), "1 Sol Ring\r\n99 Forest\r\n");
        Files.writeString(dir.resolve("elves.txt"), "mine");
        List<AppServer.CopiedDeck> got = DeckCopy.read(pack("Same.txt", "1 Sol Ring\n99 Forest", "Elves.txt", "theirs", "New.dck", "new"));
        check(app.compareDecks(got).toString().equals("{\"total\":3,\"new\":1,\"same\":1,\"different\":[\"Elves.txt\"]}"), "compared: " + app.compareDecks(got));

        check(app.takeDecks(got, "skip").toString().equals("{\"ok\":true,\"added\":1,\"replaced\":0,\"skipped\":1}"), "the new one goes in, mine stays");
        check(Files.readString(dir.resolve("elves.txt")).equals("mine") && Files.readString(dir.resolve("New.dck")).equals("new"), "on disk");
        check(app.takeDecks(got, "both").get("added").getAsInt() == 1 && Files.readString(dir.resolve("Elves 2.txt")).equals("theirs"), "keep both");
        check(app.compareDecks(got).get("same").getAsInt() == 3 && app.takeDecks(got, "both").get("added").getAsInt() == 0, "the same copy again adds nothing");

        got = DeckCopy.read(pack("Elves.txt", "newest"));
        check(app.takeDecks(got, "replace").get("replaced").getAsInt() == 1 && Files.readString(dir.resolve("elves.txt")).equals("newest"), "replaced");
        try (var trash = Files.list(dir.resolve(".trash"))) {
            List<Path> kept = trash.toList();
            check(kept.size() == 1 && kept.get(0).getFileName().toString().matches("\\d{8}-\\d{6}__elves\\.txt") && Files.readString(kept.get(0)).equals("mine"), "the old list is in .trash: " + kept);
        }
        check(!DeckCopy.api(app, dir.toFile(), "status", new JsonObject()).has("code"), "nothing is shared unless asked");
    }
}
