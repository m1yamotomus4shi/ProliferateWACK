// Proliferate fork: "music together" (docs/MULTIPLAYER.md "Music together"). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * The music of a room: which YouTube video is on, how far in it is, and what comes next. It lives on the host, so
 * everybody hears the same thing. No sound and no YouTube traffic here: each player's own page plays the video in
 * YouTube's player (web/app/common/musicbox.js) and keeps to the position it is told.
 *
 * Everyone may add songs and skip or remove their own. The host may do everything, and so may friends while "open" is on.
 */
final class Music {
    static final int MAX_QUEUE = 200, MAX_PER_FRIEND = 100, MAX_AT_ONCE = 100, MAX_TITLE = 100;
    private static final long MAX_LENGTH_MS = 6 * 3600_000L;
    /** The next song starts this long after the end of the last one: players run a little behind each other. */
    private static final long GAP_MS = 1000;

    record Who(String id, String name, boolean host) {}

    private static final class Song {
        final int n;
        final String id, title;
        final Who by;
        long lengthMs;          // 0 = not known yet (a player tells us once the video has loaded), or a live stream
        boolean hostLength;

        Song(int n, String id, String title, Who by) { this.n = n; this.id = id; this.title = title; this.by = by; }
    }

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "music");
        t.setDaemon(true);
        return t;
    });

    private final LongSupplier clock;   // milliseconds
    private final Runnable changed;     // never called with this object's lock held
    private final List<Song> queue = new ArrayList<>();
    private Song now;
    private final java.util.Random mix = new java.util.Random();
    private boolean playing, open;
    private boolean shuffle;            // 0.7.1: the waiting songs are mixed; the queue everybody sees is the real order
    private long startedAt, pausedAt;   // when position 0 was (playing); the position (paused)
    private int next = 1;
    private String note = "";
    private ScheduledFuture<?> end;

    Music(LongSupplier clock, Runnable changed) {
        this.clock = clock;
        this.changed = changed;
    }

    /** One request ({"op":"add"...}) of a player. null = done, else why not, in words for them. */
    String apply(Who who, JsonObject m) {
        String problem;
        boolean moved;
        synchronized (this) {
            moved = advance();
            try {
                problem = change(who, m);
            } catch (RuntimeException e) {   // a field of the wrong kind
                problem = "That did not work.";
            }
            schedule();
        }
        if (moved || problem == null) changed.run();
        return problem;
    }

    private String change(Who who, JsonObject m) {
        String op = m.has("op") ? m.get("op").getAsString() : "";
        boolean control = who.host() || open;
        int n = m.has("n") ? m.get("n").getAsInt() : 0;
        switch (op) {
            case "add": {
                String id = m.has("id") ? m.get("id").getAsString() : "";
                if (!id.matches("[A-Za-z0-9_-]{11}")) return "That is not a YouTube video.";
                if (queue.size() >= MAX_QUEUE) return "The queue is full.";
                if (!who.host() && queue.stream().filter(s -> s.by.id().equals(who.id())).count() >= MAX_PER_FRIEND)
                    return "You already have " + MAX_PER_FRIEND + " songs waiting.";
                enqueue(new Song(next++, id, cleanTitle(m.has("title") ? m.get("title").getAsString() : ""), who));
                note = "";
                if (now == null) startNext();
                return null;
            }
            case "addAll": {   // a playlist: as many of its songs as still fit
                JsonArray songs = m.getAsJsonArray("songs");
                long mine = queue.stream().filter(s -> s.by.id().equals(who.id())).count();
                int added = 0;
                for (int i = 0; i < songs.size() && i < MAX_AT_ONCE; i++) {
                    JsonObject s = songs.get(i).getAsJsonObject();
                    String id = s.has("id") ? s.get("id").getAsString() : "";
                    if (!id.matches("[A-Za-z0-9_-]{11}")) continue;
                    if (queue.size() >= MAX_QUEUE || !who.host() && mine + added >= MAX_PER_FRIEND) break;
                    enqueue(new Song(next++, id, cleanTitle(s.has("title") ? s.get("title").getAsString() : ""), who));
                    added++;
                }
                if (added == 0) return "The queue is full.";
                note = "";
                if (now == null) startNext();
                return null;
            }
            case "clear":   // the host: everything that waits; a friend: their own songs
                queue.removeIf(s -> control || s.by.id().equals(who.id()));
                return null;
            case "skip":
                if (now == null || now.n != n) return null;   // somebody else was faster: don't skip the next song too
                if (!control && !now.by.id().equals(who.id())) return "Only the host can skip other players' songs.";
                note = "";
                startNext();
                return null;
            case "remove": {
                Song s = queue.stream().filter(x -> x.n == n).findFirst().orElse(null);
                if (s == null) return null;
                if (!control && !s.by.id().equals(who.id())) return "Only the host can remove other players' songs.";
                queue.remove(s);
                return null;
            }
            case "pause":
                if (!control) return "Only the host can pause the music.";
                if (now != null && playing) { pausedAt = position(); playing = false; }
                return null;
            case "play":
                if (!control) return "Only the host can start the music.";
                if (now != null && !playing) { startedAt = clock.getAsLong() - pausedAt; playing = true; }
                return null;
            case "shuffle":   // on: mix what waits; off: back to the order it was added in
                if (!control) return "Only the host can shuffle the queue.";
                shuffle = m.get("on").getAsBoolean();
                if (shuffle) java.util.Collections.shuffle(queue, mix);
                else queue.sort(java.util.Comparator.comparingInt(s -> s.n));
                return null;
            case "open":
                if (!who.host()) return "Only the host can change that.";
                open = m.get("on").getAsBoolean();
                return null;
            case "length": {   // a player's page knows how long the video is; the host's word counts over a friend's
                long ms = Math.round(m.get("seconds").getAsDouble() * 1000);
                if (now == null || now.n != n || ms < 1000 || ms > MAX_LENGTH_MS) return null;
                if (now.lengthMs > 0 && (now.hostLength || !who.host())) return null;
                now.lengthMs = ms;
                now.hostLength = who.host();
                return null;
            }
            case "failed":   // YouTube refuses to play it here; one friend's trouble doesn't stop everybody's music
                if (now == null || now.n != n || !who.host() && !now.by.id().equals(who.id())) return null;
                note = (now.title.isEmpty() ? "A video" : "\"" + now.title + "\"") + " can't be played outside YouTube, so it was skipped.";
                startNext();
                return null;
            default:
                return "Unknown request.";
        }
    }

    /** At the end, or anywhere among the waiting songs while shuffle is on. */
    private void enqueue(Song s) { queue.add(shuffle ? mix.nextInt(queue.size() + 1) : queue.size(), s); }

    static String cleanTitle(String raw) {
        String t = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").replaceAll("\\s+", " ").trim();
        return t.length() > MAX_TITLE ? t.substring(0, MAX_TITLE).trim() : t;
    }

    private void startNext() {
        now = queue.isEmpty() ? null : queue.remove(0);
        playing = now != null;
        startedAt = clock.getAsLong();
        pausedAt = 0;
    }

    private long position() {
        return now == null ? 0 : playing ? clock.getAsLong() - startedAt : pausedAt;
    }

    /** The song ended: on to the next. True = something changed. */
    private boolean advance() {
        if (now == null || !playing || now.lengthMs == 0 || position() < now.lengthMs + GAP_MS) return false;
        startNext();
        return true;
    }

    private void schedule() {
        if (end != null) end.cancel(false);
        end = now == null || !playing || now.lengthMs == 0 ? null
                : TIMER.schedule(this::ended, Math.max(50, now.lengthMs + GAP_MS - position()), TimeUnit.MILLISECONDS);
    }

    private void ended() {
        boolean moved;
        synchronized (this) {
            moved = advance();
            schedule();
        }
        if (moved) changed.run();
    }

    /** What one player sees. "pos" is the position at this moment, so nobody's clock needs to be right. */
    synchronized JsonObject view(Who who) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "music");
        o.addProperty("playing", playing);
        o.addProperty("pos", position());
        o.addProperty("open", open);
        o.addProperty("shuffle", shuffle);
        o.addProperty("host", who.host());
        o.addProperty("control", who.host() || open);
        if (!note.isEmpty()) o.addProperty("note", note);
        if (now != null) o.add("now", song(now, who));
        JsonArray q = new JsonArray();
        for (Song s : queue) q.add(song(s, who));
        o.add("queue", q);
        return o;
    }

    private static JsonObject song(Song s, Who who) {
        JsonObject o = new JsonObject();
        o.addProperty("n", s.n);
        o.addProperty("id", s.id);
        o.addProperty("title", s.title);
        o.addProperty("by", s.by.name());
        o.addProperty("mine", s.by.id().equals(who.id()));
        if (s.lengthMs > 0) o.addProperty("length", s.lengthMs);
        return o;
    }

    synchronized void close() {
        queue.clear();
        now = null;
        playing = false;
        schedule();
    }
}
