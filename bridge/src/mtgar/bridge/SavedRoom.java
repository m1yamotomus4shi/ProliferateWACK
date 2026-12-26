// Proliferate (fork). Copyright (C) 2026 WACK Version contributors. GPL-3.0-or-later (see NOTICE.md).
package mtgar.bridge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;

/**
 * The file that lets a host continue a friends' game (SavedGame): friends-game.json next to records.json. It holds the room
 * (its codes and the friends' seat keys, so the same friends get the same seats), everybody's deck and the last turn. One
 * game at a time: the next one takes its place, and a game played to its end takes it away. It never leaves the computer.
 */
final class SavedRoom {
    static final int VERSION = 1;
    private final Path file;
    private final ExecutorService disk = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "save-game"); t.setDaemon(true); return t; });

    /** null = a server that keeps no files: nothing is saved. */
    SavedRoom(Path file) { this.file = file; }

    /** null = nothing to continue (or a file this version can't read). */
    synchronized JsonObject load() {
        try {
            if (file == null || !Files.isRegularFile(file)) return null;
            JsonObject o = JsonParser.parseString(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)).getAsJsonObject();
            return o.get("v").getAsInt() == VERSION && o.has("game") ? o : null;
        } catch (IOException | RuntimeException e) {
            System.err.println("[save] the saved game can't be read: " + e);
            return null;
        }
    }

    synchronized void forget() {
        try { if (file != null) Files.deleteIfExists(file); } catch (IOException e) { System.err.println("[save] " + e); }
    }

    private synchronized void write(String json) {
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);   // whole or not at all: the app may close right now
        } catch (IOException e) {
            System.err.println("[save] this turn was not saved: " + e);
        }
    }

    /** room = everything but the turn. from = the turn a continued game begins with (null = a new game). */
    AppServer.Saves saves(java.util.function.Supplier<JsonObject> room, JsonObject from) {
        if (file == null) return null;
        return new AppServer.Saves() {
            @Override public JsonObject from() { return from; }
            @Override public void turn(JsonObject state) {
                JsonObject o = new JsonObject();
                o.addProperty("v", VERSION);
                o.addProperty("savedAt", System.currentTimeMillis());
                o.add("room", room.get());
                o.add("game", state);
                disk.execute(() -> write(o.toString()));   // the state is this turn's own: nobody changes it any more
            }
            @Override public void over() { disk.execute(SavedRoom.this::forget); }
        };
    }

    // ------------------------------------------------------------------ decks

    static JsonObject deck(Deck d) {
        JsonObject o = new JsonObject(), sections = new JsonObject();
        o.addProperty("name", d.getName());
        for (java.util.Map.Entry<DeckSection, CardPool> s : d) {
            if (s.getValue().isEmpty()) continue;
            JsonArray lines = new JsonArray();
            for (String line : s.getValue().toCardList("\n").split("\n")) lines.add(line);
            sections.add(s.getKey().name(), lines);
        }
        o.add("sections", sections);
        return o;
    }

    static Deck deck(JsonObject o) {
        Deck d = new Deck(o.get("name").getAsString());
        for (java.util.Map.Entry<String, JsonElement> s : o.getAsJsonObject("sections").entrySet()) {
            List<String> lines = new java.util.ArrayList<>();
            for (JsonElement e : s.getValue().getAsJsonArray()) lines.add(e.getAsString());
            d.putSection(DeckSection.valueOf(s.getKey()), CardPool.fromCardList(lines));
        }
        return d;
    }
}
