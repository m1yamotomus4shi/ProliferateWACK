// Proliferate fork (0.7.0): copies decks between a PC and a phone. GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * "Copy decks": the device that has the decks shows a code, the other one types it. The two find each other as with a game
 * code (Meet: encrypted, no ports to open), then the decks go directly from one to the other (WebRTC, always encrypted).
 *
 *   introduction   receiver -> {k:"d", id, c:offer}; sender -> {k:"r", id, c:answer} or {k:"e", id, m:why}
 *   channel        opened by the receiver. Sender -> pieces (MORE or LAST, then bytes) of a compressed
 *                  {"v":1,"decks":[{"file","text"}]}; receiver -> one byte when it has everything
 *
 * Nothing is saved before save(): the page first asks what to do with decks that are different here.
 */
final class DeckCopy {
    private DeckCopy() {}

    private static final byte MORE = 0, LAST = 1;
    private static final int CHUNK = 16 * 1024, MAX_SENT = 8 << 20, MAX_TEXT = 48 << 20, MAX_DECK = 1 << 20, MAX_DECKS = 5000;
    private static final long CODE_MS = 30 * 60_000;   // a forgotten code stops working

    private static final ScheduledExecutorService LOOP = Executors.newSingleThreadScheduledExecutor(r -> Meet.daemon(r, "deck-copy"));

    private static Sender sender;
    private static Receiver receiver;

    /** POST /api/online/decks/<action> (AppServer); null = not one of them. */
    static JsonObject api(AppServer app, File decks, String action, JsonObject body) throws IOException {
        switch (action) {
            case "send": return send(decks);
            case "receive": return receive(app, Meet.text(body, "code"));
            case "status": return status();
            case "save": return save(app, Meet.text(body, "different"));
            case "stop": stop(); return status();
            default: return null;
        }
    }

    private static synchronized JsonObject send(File dir) throws IOException {
        stop();
        JsonArray list = new JsonArray();
        File[] files = dir.listFiles(f -> f.isFile() && !f.getName().startsWith(".") && AppServer.isDeckName(f.getName()) && f.length() <= MAX_DECK);
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                JsonObject o = new JsonObject();
                o.addProperty("file", f.getName());
                o.addProperty("text", DeckImport.readText(f.toPath()));
                list.add(o);
            }
        }
        if (list.size() == 0) throw new IOException("There are no decks to copy yet.");
        if (list.size() > MAX_DECKS) throw new IOException("That's too many decks for one copy.");
        JsonObject all = new JsonObject();
        all.addProperty("v", 1);
        all.add("decks", list);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(out)) { z.write(all.toString().getBytes(StandardCharsets.UTF_8)); }
        if (out.size() > MAX_SENT) throw new IOException("Your decks are too big for one copy.");
        sender = new Sender(out.toByteArray(), list.size());
        return status();
    }

    private static synchronized JsonObject receive(AppServer app, String code) throws IOException {
        Meet.Secret secret = Meet.Secret.of(code, "The code has 12 letters and numbers, like K7QM-4TXP-9RBD.");
        stop();
        receiver = new Receiver(app, secret);
        return status();
    }

    private static synchronized JsonObject status() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        if (sender != null) {
            o.addProperty("state", sender.expired ? "expired" : sender.copied > 0 ? "sent" : sender.topic.up ? "ready" : "connecting");
            o.addProperty("code", sender.code);
            o.addProperty("decks", sender.decks);
            o.addProperty("copied", sender.copied);
        } else if (receiver != null) {
            o.addProperty("state", receiver.state);
            if ("failed".equals(receiver.state)) o.addProperty("error", receiver.error);
            if (receiver.found != null) o.add("found", receiver.found);
        } else {
            o.addProperty("state", "none");
        }
        return o;
    }

    private static JsonObject save(AppServer app, String different) throws IOException {
        List<AppServer.CopiedDeck> decks;
        synchronized (DeckCopy.class) {
            if (receiver == null || receiver.decks == null) throw new IOException("There are no decks waiting. Start again with a new code.");
            decks = receiver.decks;
        }
        JsonObject out = app.takeDecks(decks, different);
        stop();
        return out;
    }

    static synchronized void stop() {
        if (sender != null) sender.close();
        if (receiver != null) receiver.close();
        sender = null;
        receiver = null;
    }

    // ------------------------------------------------------------------ one connection

    /** Callbacks arrive on the library's threads; everything else here runs on LOOP. */
    private static class Conn implements Rtc.PeerEvents {
        final Rtc.Peer pc;
        final CompletableFuture<Void> gathered = new CompletableFuture<>();
        private boolean closed;

        Conn() throws IOException { pc = Platform.rtc().connect(P2p.servers(), false, this); }

        String describe(boolean offer) throws Exception {
            pc.describe(offer).get(15, TimeUnit.SECONDS);
            try { gathered.get(6, TimeUnit.SECONDS); } catch (TimeoutException e) { /* the addresses found so far will do */ }
            JsonObject o = new JsonObject();
            o.addProperty("t", offer ? "offer" : "answer");
            if (!offer) o.addProperty("room", "decks");
            o.addProperty("sdp", pc.local());
            return P2p.encode(o);
        }

        void remote(boolean offer, String code) throws Exception {
            pc.remote(offer, P2p.decode(code, offer ? "offer" : "answer").get("sdp").getAsString()).get(10, TimeUnit.SECONDS);
        }

        @Override public void gathered() { gathered.complete(null); }
        @Override public void state(Rtc.State s) { if (s == Rtc.State.FAILED || s == Rtc.State.CLOSED) LOOP.execute(this::lost); }
        @Override public void channel(Rtc.Channel c) {}
        void lost() {}

        /** later = a moment for the last message to leave. */
        void close(long later) {
            LOOP.schedule(() -> { if (!closed) { closed = true; pc.close(); } }, later, TimeUnit.MILLISECONDS);
        }
    }

    // ------------------------------------------------------------------ the device that has the decks

    private static final class Sender {
        final String code = Meet.newCode();
        final byte[] data;
        final int decks;
        final Meet.Topic topic;
        final Set<String> answered = new HashSet<>();
        final List<Conn> conns = new CopyOnWriteArrayList<>();
        final ExecutorService work = Executors.newSingleThreadExecutor(r -> Meet.daemon(r, "deck-copy-answer"));
        final ScheduledFuture<?> end;
        volatile int copied;
        volatile boolean expired, closed;

        Sender(byte[] data, int decks) throws IOException {
            this.data = data;
            this.decks = decks;
            topic = new Meet.Topic(Meet.Secret.of(code), m -> { if (!closed) work.execute(() -> answer(m)); });
            end = LOOP.schedule(() -> { expired = true; close(); }, CODE_MS, TimeUnit.MILLISECONDS);
        }

        private void answer(JsonObject m) {
            String kind = Meet.text(m, "k"), id = Meet.text(m, "id");
            if (!"d".equals(kind) && !"o".equals(kind) || id.isEmpty() || closed || !answered.add(id)) return;
            try {
                if ("o".equals(kind)) {   // typed under Play with friends
                    topic.send(Meet.message("e", id, "m", "That code copies decks. Type it in Deck Library > Copy from PC."));
                    return;
                }
                if (answered.size() > 20) return;
                Conn c = new Conn() { @Override public void channel(Rtc.Channel ch) { give(this, ch); } };
                conns.add(c);
                try {
                    c.remote(true, Meet.text(m, "c"));
                    topic.send(Meet.message("r", id, "c", c.describe(false)));
                } catch (Exception e) {
                    conns.remove(c);
                    c.close(0);
                    topic.send(Meet.message("e", id, "m", "The other device couldn't connect. Try again."));
                }
            } catch (IOException e) {
                System.err.println("Copy decks: could not answer: " + e.getMessage());
            }
        }

        private void give(Conn conn, Rtc.Channel ch) {
            if (!"decks".equals(ch.label())) return;
            ch.listen(new Rtc.ChannelEvents() {
                boolean sent, done;
                { LOOP.execute(this::go); }
                @Override public void changed() { LOOP.execute(this::go); }
                @Override public void message(byte[] b) {
                    LOOP.execute(() -> {
                        if (done) return;
                        done = true;
                        copied++;
                        conns.remove(conn);
                        conn.close(1000);
                    });
                }
                private void go() {
                    if (sent || closed || !ch.isOpen()) return;
                    sent = true;
                    try {
                        for (int at = 0; at < data.length; at += CHUNK) {
                            int n = Math.min(CHUNK, data.length - at);
                            byte[] part = new byte[n + 1];
                            part[0] = at + n < data.length ? MORE : LAST;
                            System.arraycopy(data, at, part, 1, n);
                            ch.send(part);
                        }
                    } catch (Exception e) {
                        System.err.println("Copy decks: " + e.getMessage());
                        conn.close(0);
                    }
                }
            });
        }

        void close() {
            closed = true;
            end.cancel(false);
            topic.close();
            work.shutdown();
            conns.forEach(c -> c.close(1000));
        }
    }

    // ------------------------------------------------------------------ the device that gets them

    private static final class Receiver {
        final AppServer app;
        final Meet.Secret secret;
        final ByteArrayOutputStream in = new ByteArrayOutputStream();
        final CompletableFuture<byte[]> all = new CompletableFuture<>();
        volatile String state = "connecting", error = "";
        volatile List<AppServer.CopiedDeck> decks;
        volatile JsonObject found;
        volatile boolean closed;
        private volatile Conn conn;

        Receiver(AppServer app, Meet.Secret secret) {
            this.app = app;
            this.secret = secret;
            Meet.daemon(this::run, "deck-copy-get").start();
        }

        private void run() {
            try {
                byte[] data = fetch();
                List<AppServer.CopiedDeck> got = read(data);
                JsonObject f = app.compareDecks(got);
                decks = got;
                found = f;
                state = "found";
            } catch (Exception e) {
                Throwable c = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                error = c instanceof IOException && c.getMessage() != null ? c.getMessage().replaceAll("(, or u| U)se manual codes", "").replace("game code", "code") : "That didn't work. Make a new code and try again.";
                if (!(c instanceof IOException)) System.err.println("Copy decks: " + c);
                state = "failed";
            } finally {
                if (conn != null) conn.close(1000);
            }
        }

        private byte[] fetch() throws Exception {
            conn = new Conn() {
                @Override void lost() { all.completeExceptionally(new IOException("The connection was lost. Try again.")); }
            };
            Rtc.Channel ch = conn.pc.open("decks");
            ch.listen(new Rtc.ChannelEvents() {
                @Override public void changed() {}
                @Override public void message(byte[] b) { LOOP.execute(() -> part(ch, b)); }
            });
            String id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            JsonObject offer = Meet.message("d", id, "c", conn.describe(true));
            CompletableFuture<JsonObject> answer = new CompletableFuture<>();
            Meet.Topic topic = new Meet.Topic(secret, m -> {
                if (id.equals(Meet.text(m, "id")) && !"d".equals(Meet.text(m, "k"))) answer.complete(m);
            });
            JsonObject m;
            try {
                if (!topic.listening.await(15, TimeUnit.SECONDS)) throw new IOException("Can't reach the code service. Check your internet.");
                topic.send(offer);
                m = answer.get(30, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                throw new IOException("Nobody answered that code. Check it, and keep the code open on the other device.");
            } finally {
                topic.close();
            }
            if ("e".equals(Meet.text(m, "k"))) throw new IOException(Meet.text(m, "m"));
            conn.remote(false, Meet.text(m, "c"));
            state = "copying";
            try {
                return all.get(60, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                throw new IOException("Found the other device, but couldn't connect to it. Put both on the same Wi-Fi and try again.");
            }
        }

        private void part(Rtc.Channel ch, byte[] b) {
            if (all.isDone() || b.length == 0) return;
            if (in.size() + b.length > MAX_SENT + CHUNK) { all.completeExceptionally(new IOException("That is too much for one copy.")); return; }
            in.write(b, 1, b.length - 1);
            if (b[0] != LAST) return;
            try { ch.send(new byte[] {LAST}); } catch (Exception e) { /* the decks are here all the same */ }
            all.complete(in.toByteArray());
        }

        void close() {
            closed = true;
            all.completeExceptionally(new IOException("Stopped."));
            if (conn != null) conn.close(1000);
        }
    }

    /** What the other device sent: only deck files with sensible names and sizes. */
    static List<AppServer.CopiedDeck> read(byte[] data) throws IOException {
        List<AppServer.CopiedDeck> out = new ArrayList<>();
        try (InflaterInputStream z = new InflaterInputStream(new ByteArrayInputStream(data))) {
            byte[] b = IoCompat.readUpTo(z, MAX_TEXT);
            Set<String> names = new HashSet<>();
            for (JsonElement e : JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("decks")) {
                String file = Meet.text(e.getAsJsonObject(), "file"), text = Meet.text(e.getAsJsonObject(), "text");
                if (!AppServer.isDeckName(file) || text.isBlank() || text.length() > MAX_DECK || out.size() >= MAX_DECKS) continue;
                String ext = file.substring(file.lastIndexOf('.')).toLowerCase(Locale.ROOT), name = AppServer.cleanDeckName(file);
                if (name.isEmpty()) name = "Deck";
                String free = name;   // two names can become the same one once cleaned
                for (int n = 2; !names.add((free + ext).toLowerCase(Locale.ROOT)); n++) free = name + " " + n;
                out.add(new AppServer.CopiedDeck(free, ext, text));
            }
        } catch (RuntimeException | IOException e) {
            throw new IOException("The decks arrived damaged. Try again.");
        }
        if (out.isEmpty()) throw new IOException("No decks arrived.");
        return out;
    }
}
