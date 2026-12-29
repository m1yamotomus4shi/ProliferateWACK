// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * My Collection on the disk, on this computer only: the folder "collection" beside records.json (updates of the app never touch it).
 *   collection.json.gz       now. Written to a temp file, forced to the disk, then swapped in one move
 *   before-import.json.gz    everything as it was before the last import, for Undo (also after a restart)
 *   before-last.json.gz      ... before the last change of any kind
 *   backups/                 the first state of each day and the one before each import; the newest 30 stay
 * A change works on a copy, is proved (CollectionState.check), saved, and only then becomes the collection: when anything fails, nothing changed.
 */
final class CollectionStore {
    static final int KEEP = 30;
    private final Path dir;   // null = memory only (a test server without a data folder)
    private CollectionState now;
    private JsonArray log = new JsonArray();   // the last changes: {at, rev, what, import}
    private long stamp = -1;
    private JsonObject memImport, memLast;
    /** Set when the saved file was damaged and a backup is used: one plain sentence for the page. */
    String notice;

    CollectionStore(Path dir) { this.dir = dir; }

    synchronized CollectionState state() throws IOException {
        Path f = dir == null ? null : dir.resolve("collection.json.gz");
        long disk = f == null || !Files.isRegularFile(f) ? 0 : Files.getLastModifiedTime(f).toMillis() * 31 + Files.size(f);
        if (now != null && (f == null || disk == stamp || disk == 0)) return now;
        if (disk == 0) {
            now = new CollectionState();
            log = new JsonArray();
            if (dir != null && Files.isDirectory(dir.resolve("backups")) && !backups().isEmpty()) fallback(null);
            return now;
        }
        try {
            take(read(f));
        } catch (Exception bad) {   // also a cut-off file: the zip's own check fails
            fallback(bad);
        }
        stamp = disk;
        return now;
    }

    private void take(JsonObject o) {
        now = CollectionState.read(o.getAsJsonObject("state"));
        log = o.getAsJsonArray("log");
    }

    /** The saved file can't be read (a power cut, a full disk): the newest state that can. The damaged file stays for a look. */
    private void fallback(Exception why) throws IOException {
        if (why != null) {
            System.err.println("Collection: " + why);
            Files.copy(dir.resolve("collection.json.gz"), dir.resolve("collection.damaged.json.gz"), StandardCopyOption.REPLACE_EXISTING);
        }
        List<Path> all = new ArrayList<>();
        for (String n : List.of("before-last.json.gz", "before-import.json.gz")) if (Files.isRegularFile(dir.resolve(n))) all.add(dir.resolve(n));
        for (JsonObject b : backupList()) all.add(dir.resolve("backups").resolve(b.get("name").getAsString()));
        CollectionState best = null;
        for (Path p : all) {
            try {
                JsonObject o = read(p);
                CollectionState s = CollectionState.read(o.getAsJsonObject("state"));
                if (best == null || s.rev > best.rev) { best = s; log = o.getAsJsonArray("log"); }
            } catch (Exception next) {
                System.err.println("Collection: " + p.getFileName() + ": " + next);
            }
        }
        if (best == null && why != null) throw new IOException("Your collection file is damaged and there is no backup. It is kept as " + dir.resolve("collection.damaged.json.gz") + ".");
        now = best == null ? new CollectionState() : best;
        if (best != null) notice = "Your collection file was damaged or missing (a power cut can do that), so Nenuco uses its newest backup. Your last change may be missing.";
    }

    // ------------------------------------------------------------------ changes

    /** Runs a change on a copy and saves it. what = what the player did, in words ("Imported ManaBox.csv"). */
    synchronized CollectionState change(String what, boolean isImport, Consumer<CollectionState> run) throws IOException {
        CollectionState before = state(), next = before.copy();
        run.accept(next);
        commit(before, next, what, isImport);
        return next;
    }

    synchronized void commit(CollectionState before, CollectionState next, String what, boolean isImport) throws IOException {
        if (before != state()) throw new IOException("the collection was changed meanwhile; try again");
        next.check();
        next.rev = before.rev + 1;
        if (!what.startsWith("Took back") && !what.startsWith("Put back") && !what.startsWith("Went back")) next.noteAdded(before, System.currentTimeMillis() / 1000);   // an undo brings nothing new
        JsonObject old = wrap(before, log);
        JsonArray newLog = log.deepCopy();
        JsonObject l = new JsonObject();
        l.addProperty("at", System.currentTimeMillis());
        l.addProperty("rev", next.rev);
        l.addProperty("what", what);
        if (isImport) l.addProperty("import", true);
        newLog.add(l);
        while (newLog.size() > 60) newLog.remove(0);
        if (dir != null) {
            Files.createDirectories(dir.resolve("backups"));
            Path main = dir.resolve("collection.json.gz");
            // the undo files first: when the last write fails, they describe the present state and state() still finds the old one
            write(dir.resolve("before-last.json.gz"), old);
            if (isImport) write(dir.resolve("before-import.json.gz"), old);
            if (Files.isRegularFile(main)) backup(main, isImport);
            write(main, wrap(next, newLog));
            stamp = Files.getLastModifiedTime(main).toMillis() * 31 + Files.size(main);
        } else {
            memLast = old;
            if (isImport) memImport = old;
        }
        now = next;
        log = newLog;
        notice = null;
    }

    private static JsonObject wrap(CollectionState s, JsonArray log) {
        JsonObject o = new JsonObject();
        o.add("state", s.json());
        o.add("log", log);
        return o;
    }

    /** A backup of this very moment, as before an import: for "Earlier backups" once Undo is used up. */
    synchronized void keepNow() throws IOException {
        state();
        Path main = dir == null ? null : dir.resolve("collection.json.gz");
        if (main == null || !Files.isRegularFile(main)) return;
        Files.createDirectories(dir.resolve("backups"));
        backup(main, true);
    }

    private void backup(Path main, boolean isImport) throws IOException {
        java.util.Date d = new java.util.Date();
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd").format(d);
        String name = isImport ? "collection-" + day + new java.text.SimpleDateFormat("-HHmmss").format(d) + "-before-import.json.gz" : "collection-" + day + ".json.gz";
        Path b = dir.resolve("backups").resolve(name);
        if (Files.exists(b)) return;
        Files.copy(main, b);
        List<JsonObject> all = backupList();
        for (int i = KEEP; i < all.size(); i++) Files.deleteIfExists(dir.resolve("backups").resolve(all.get(i).get("name").getAsString()));
    }

    // ------------------------------------------------------------------ undo and backups

    /** What Undo would take back: {ok, what, at, alsoUndoes: [...]}; import = the last import, else the last change. */
    synchronized JsonObject undoInfo(boolean isImport) throws IOException {
        JsonObject b = before(isImport), out = new JsonObject();
        out.addProperty("ok", b != null);
        if (b == null) { out.addProperty("error", isImport ? "There is no import to undo." : "There is nothing to undo."); return out; }
        long rev = b.getAsJsonObject("state").get("rev").getAsLong();
        JsonArray also = new JsonArray();
        for (var e : log) {
            JsonObject l = e.getAsJsonObject();
            if (l.get("rev").getAsLong() == rev + 1) { out.add("what", l.get("what")); out.add("at", l.get("at")); }
            else if (l.get("rev").getAsLong() > rev + 1) also.add(l.get("what"));
        }
        out.add("alsoUndoes", also);
        return out;
    }

    private JsonObject before(boolean isImport) throws IOException {
        CollectionState s = state();
        JsonObject b = isImport ? memImport : memLast;
        if (dir != null) {
            Path f = dir.resolve(isImport ? "before-import.json.gz" : "before-last.json.gz");
            if (!Files.isRegularFile(f)) return null;
            try { b = read(f); } catch (Exception e) { return null; }
        }
        return b == null || b.getAsJsonObject("state").get("rev").getAsLong() >= s.rev ? null : b;
    }

    /** What an undo of this change is called: an undo is itself undone by the next one, so the words go back and forth and never pile up. */
    static String undone(String what) {
        boolean gone = false;
        for (;;) {
            if (what.startsWith("Took back: ")) { gone = !gone; what = what.substring(11); }
            else if (what.startsWith("Put back: ")) what = what.substring(10);
            else return (gone ? "Put back: " : "Took back: ") + what;
        }
    }

    synchronized CollectionState undo(boolean isImport) throws IOException {
        JsonObject b = before(isImport);
        if (b == null) throw new IOException(isImport ? "There is no import to undo." : "There is nothing to undo.");
        JsonObject info = undoInfo(isImport);
        CollectionState s = CollectionState.read(b.getAsJsonObject("state"));
        commit(state(), s, undone(info.has("what") ? info.get("what").getAsString() : "the last change"), false);
        if (dir != null) { if (isImport) Files.deleteIfExists(dir.resolve("before-import.json.gz")); } else if (isImport) memImport = null;
        return s;
    }

    synchronized JsonArray backups() throws IOException {
        JsonArray a = new JsonArray();
        backupList().forEach(a::add);
        return a;
    }

    /** Newest first: {name, at, size}. */
    private List<JsonObject> backupList() throws IOException {
        List<JsonObject> out = new ArrayList<>();
        Path d = dir == null ? null : dir.resolve("backups");
        if (d == null || !Files.isDirectory(d)) return out;
        try (var s = Files.list(d)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (!p.getFileName().toString().matches("collection-[0-9-]+(before-import)?\\.json\\.gz")) continue;
                JsonObject o = new JsonObject();
                o.addProperty("name", p.getFileName().toString());
                o.addProperty("at", Files.getLastModifiedTime(p).toMillis());
                o.addProperty("size", Files.size(p));
                out.add(o);
            }
        }
        out.sort(java.util.Comparator.comparingLong((JsonObject o) -> o.get("at").getAsLong()).reversed());
        return out;
    }

    synchronized CollectionState restore(String name) throws IOException {
        if (!name.matches("collection-[0-9-]+(before-import)?\\.json\\.gz") || dir == null || !Files.isRegularFile(dir.resolve("backups").resolve(name))) throw new IOException("There is no such backup.");
        CollectionState s;
        try { s = CollectionState.read(read(dir.resolve("backups").resolve(name)).getAsJsonObject("state")); }
        catch (RuntimeException e) { throw new IOException("That backup can't be read."); }
        commit(state(), s, "Went back to a backup", false);
        return s;
    }

    // ------------------------------------------------------------------ files

    private static JsonObject read(Path p) throws IOException {
        try (InputStream in = new GZIPInputStream(new java.io.BufferedInputStream(Files.newInputStream(p)))) {
            return JsonParser.parseString(new String(IoCompat.readAll(in), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void write(Path file, JsonObject o) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            try (OutputStream raw = Files.newOutputStream(tmp); OutputStream out = new GZIPOutputStream(raw, 65536)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
            try (var ch = java.nio.channels.FileChannel.open(tmp, StandardOpenOption.WRITE)) { ch.force(true); }   // on the disk before the swap
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
