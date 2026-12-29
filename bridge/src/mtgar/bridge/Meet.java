// Proliferate fork: "game codes" (docs/MULTIPLAYER.md "Game codes"). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/**
 * Carries P2p's two connection codes for the players, so a friend only types the host's game code. They travel through a
 * public publish/subscribe service (ntfy.sh), encrypted with a key made from the game code: the service sees a random
 * looking topic and unreadable text. Only this introduction goes through it; the game goes directly (P2p).
 *
 * Messages: friend -> {k:"o", id, c:offer}; host -> {k:"r", id, c:reply} or {k:"e", id, m:why}.
 *
 * Since 0.8.5, in a version with a meeting point, this is the second way: the game goes through the meeting point (Tunnel.java), and only when that
 * can't be reached the players are introduced here and connect directly.
 *
 * The PC and the Android app share this file.
 */
final class Meet {
    private Meet() {}

    private static String base() {   // -Dproliferate.signal=<address>: another ntfy server (tests, self-hosting)
        return System.getProperty("proliferate.signal", "https://ntfy.sh").replaceAll("/+$", "");
    }
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Net.Client HTTP = Net.client(Duration.ofSeconds(10), false);
    private static final int MAX_OFFERS = 30;                   // answered in any 5 minutes
    private static final long QUIET_MS = 120_000;               // the service says "keepalive" more often than this

    private static final ScheduledExecutorService WATCH = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "meet-watch"));

    private static volatile Host host;
    private static volatile Guest guest;

    static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    // ------------------------------------------------------------------ the game code

    static String newCode() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i == 4 || i == 8) b.append('-');
            b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return b.toString();
    }

    /** The topic and the key that belong to a game code. */
    record Secret(String topic, SecretKeySpec key) {
        static Secret of(String code) throws IOException {
            return of(code, "A game code has 12 letters and numbers, like K7QM-4TXP-9RBD.");
        }

        static Secret of(String code, String wrong) throws IOException {
            String c = code == null ? "" : code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
            if (c.length() != 12) throw new IOException(wrong);
            try {
                byte[] b = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(c.toCharArray(),
                        "proliferate-meet-v1".getBytes(StandardCharsets.UTF_8), 200_000, 384)).getEncoded();
                StringBuilder topic = new StringBuilder("plf");
                for (int i = 0; i < 16; i++) topic.append(String.format("%02x", b[i]));
                return new Secret(topic.toString(), new SecretKeySpec(b, 16, 32, "AES"));
            } catch (GeneralSecurityException e) {
                throw new IOException(e);
            }
        }

        String seal(JsonObject o) throws IOException {
            try {
                byte[] iv = new byte[12];
                RANDOM.nextBytes(iv);
                Cipher c = cipher(Cipher.ENCRYPT_MODE, iv);
                byte[] sealed = c.doFinal(o.toString().getBytes(StandardCharsets.UTF_8));
                byte[] all = Arrays.copyOf(iv, 12 + sealed.length);
                System.arraycopy(sealed, 0, all, 12, sealed.length);
                return Base64.getUrlEncoder().withoutPadding().encodeToString(all);
            } catch (GeneralSecurityException e) {
                throw new IOException(e);
            }
        }

        /** null = not ours, or damaged. */
        JsonObject open(String text) {
            try {
                byte[] all = Base64.getUrlDecoder().decode(text);
                Cipher c = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(all, 12));
                return JsonParser.parseString(new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (GeneralSecurityException | RuntimeException e) {
                return null;
            }
        }

        private Cipher cipher(int mode, byte[] iv) throws GeneralSecurityException {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, key, new GCMParameterSpec(128, iv));
            c.updateAAD(topic.getBytes(StandardCharsets.UTF_8));
            return c;
        }
    }

    // ------------------------------------------------------------------ one topic of the service

    /** Listens to a topic until closed, reconnecting by itself. */
    static final class Topic {
        final Secret secret;
        private final java.util.function.Consumer<JsonObject> onMessage;
        final CountDownLatch listening = new CountDownLatch(1);
        volatile boolean closed, up;
        private volatile Net.Response stream;
        private volatile long heard;
        private String since = "30s";   // a friend who asked just before the host was listening is not lost
        private final ScheduledFuture<?> watchdog;

        Topic(Secret secret, java.util.function.Consumer<JsonObject> onMessage) {
            this.secret = secret;
            this.onMessage = onMessage;
            daemon(this::listen, "meet-listen").start();
            watchdog = WATCH.scheduleWithFixedDelay(() -> {
                if (up && System.currentTimeMillis() - heard > QUIET_MS) drop();   // a dead connection: open a new one
            }, 30, 30, TimeUnit.SECONDS);
        }

        private void listen() {
            int failures = 0;
            while (!closed) {
                try {
                    Net.Response res = HTTP.send(Net.Request.get(base() + "/" + secret.topic() + "/json?since=" + since)
                            .header("User-Agent", "Nenuco").header("Accept-Encoding", "identity").timeout(Duration.ofMillis(QUIET_MS)));
                    stream = res;
                    if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode());
                    heard = System.currentTimeMillis();
                    up = true;
                    failures = 0;
                    listening.countDown();
                    BufferedReader r = new BufferedReader(new InputStreamReader(res.body(), StandardCharsets.UTF_8));
                    String line;
                    while (!closed && (line = r.readLine()) != null) {
                        heard = System.currentTimeMillis();
                        try {
                            JsonObject e = JsonParser.parseString(line).getAsJsonObject();
                            if (!"message".equals(e.get("event").getAsString())) continue;
                            since = e.get("id").getAsString().replaceAll("[^A-Za-z0-9]", "");
                            JsonObject m = secret.open(e.get("message").getAsString());
                            if (m != null) onMessage.accept(m);
                        } catch (RuntimeException bad) {
                            // not a message of ours
                        }
                    }
                } catch (IOException | InterruptedException e) {
                    if (!closed) System.err.println("Game code service: " + e.getMessage());
                }
                up = false;
                drop();
                if (closed) return;
                try { Thread.sleep(Math.min(60_000, 2000L << Math.min(failures++, 5))); } catch (InterruptedException e) { return; }
            }
        }

        void send(JsonObject m) throws IOException {
            try {
                int answer;
                try (Net.Response res = HTTP.send(Net.Request.get(base() + "/" + secret.topic()).timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "Nenuco").post(secret.seal(m)))) { answer = res.statusCode(); }
                if (answer == 429) throw new IOException("The game code service is busy. Wait a few minutes, or use manual codes.");
                if (answer != 200) throw new IOException("The game code service answered " + answer + ". Use manual codes.");
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        }

        private void drop() {
            Net.Response s = stream;
            stream = null;
            // on a thread of its own: closing may wait for the read that is going on
            if (s != null) daemon(() -> { try { s.close(); } catch (IOException | RuntimeException e) { /* gone */ } }, "meet-close").start();
        }

        void close() {
            closed = true;
            watchdog.cancel(false);
            drop();
        }
    }

    static JsonObject message(String kind, String id, String key, String value) {
        JsonObject o = new JsonObject();
        o.addProperty("k", kind);
        o.addProperty("id", id);
        o.addProperty(key, value);
        return o;
    }

    private static JsonObject body(String code) {
        JsonObject o = new JsonObject();
        o.addProperty("code", code);
        return o;
    }

    static String text(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : "";
    }

    // ------------------------------------------------------------------ host

    private static final class Host {
        final String room, code;
        final OnlineHost on;
        final Set<String> answered = new HashSet<>();
        final Deque<Long> recent = new ArrayDeque<>();
        final ExecutorService work = Executors.newSingleThreadExecutor(r -> daemon(r, "meet-host"));
        Topic topic;
        final Tunnel.Host line;   // the meeting point; null = this version has none

        Host(OnlineHost on, String room, String code) throws IOException {
            this.on = on;
            this.room = room;
            this.code = code == null || code.isEmpty() ? newCode() : code;
            Secret secret = Secret.of(this.code);
            String base = OnlineHost.cleanRelay(OnlineHost.meetingPoint());
            int port = base == null ? 0 : on.hostView().getAsJsonObject("lan").get("port").getAsInt();
            line = base == null ? null : new Tunnel.Host(base, Tunnel.Keys.of(secret), room, port);
            topic = new Topic(secret, m -> work.execute(() -> offer(m)));
        }

        private void offer(JsonObject m) {
            String id = text(m, "id");
            if (!"o".equals(text(m, "k")) || id.isEmpty() || topic.closed || !answered.add(id)) return;
            long now = System.currentTimeMillis();
            while (!recent.isEmpty() && now - recent.peekFirst() > 300_000) recent.removeFirst();
            if (recent.size() >= MAX_OFFERS) return;
            recent.add(now);
            try {
                try {
                    // strangers from the open list don't get our internet address: they come in through the meeting point
                    if (on.strangers() && line != null) throw new IOException("Your host takes players only through the meeting point. Check your internet, and try again in a moment.");
                    String reply = P2p.api("reply", body(text(m, "c")), on.hostView()).get("code").getAsString();
                    topic.send(message("r", id, "c", reply));
                } catch (Exception e) {
                    topic.send(message("e", id, "m", String.valueOf(e.getMessage())));
                }
            } catch (IOException e) {
                System.err.println("Game code: could not answer a friend: " + e.getMessage());
            }
        }
    }

    // The room is open: answer friends who type its game code. The same room keeps its code.
    /** code = the one a continued game had: the friends still have it ("" = a new one). */
    static synchronized void host(OnlineHost on, String room, String code) throws IOException {
        if (host != null && host.room.equals(room)) return;
        stopHost();
        host = new Host(on, room, code);
    }

    static synchronized void stopHost() {
        if (host == null) return;
        host.topic.close();
        if (host.line != null) host.line.close();
        host.work.shutdown();
        host = null;
    }

    /** For the host's screen: the game code, and whether friends can reach it now. null = none. */
    static JsonObject hostState() {
        Host h = host;
        if (h == null) return null;
        JsonObject o = new JsonObject();
        o.addProperty("code", h.code);
        o.addProperty("status", h.topic.up || h.line != null && h.line.up ? "ready" : "connecting");
        o.addProperty("via", h.line == null ? "direct" : h.line.up ? "meeting" : "connecting");
        return o;
    }

    // ------------------------------------------------------------------ friend

    private static final class Guest {
        final String code;
        final Secret secret;
        final boolean only;            // through the meeting point or not at all
        private boolean tunnel;        // the way that worked last
        private long lostAt;
        volatile String state = "connecting", invite = "", error = "";
        volatile boolean stopped;

        Guest(String code, boolean only) throws IOException {
            this.code = code;
            this.only = only;
            this.secret = Secret.of(code);
            daemon(this::run, "meet-guest").start();
        }

        /** Connects, then stays: a lost direct connection is made again without anybody doing anything. */
        private void run() {
            boolean once = false;
            while (!stopped) {
                try {
                    connect();
                    once = true;
                    state = "connected";
                    while (!stopped && !"failed".equals(p2pState())) Thread.sleep(2000);
                    lostAt = System.currentTimeMillis();
                    if (!stopped) state = "reconnecting";
                } catch (InterruptedException e) {
                    return;
                } catch (Exception e) {
                    error = e.getMessage() == null ? "Couldn't connect." : e.getMessage();
                    if (!once) {
                        state = "failed";
                        synchronized (Meet.class) { if (guest == this) Platform.hold("guest", false); }
                        return;
                    }
                    state = "reconnecting";
                    try { Thread.sleep(patient() ? 3000 : 15_000); } catch (InterruptedException x) { return; }
                }
            }
        }

        /** The host's line is mostly back within seconds: no other way is tried in the first minute. */
        private boolean patient() { return tunnel && System.currentTimeMillis() - lostAt < 60_000; }

        private void connect() throws Exception {
            String base = OnlineHost.cleanRelay(OnlineHost.meetingPoint());
            if (base != null) {
                try {
                    Tunnel.Pipe pipe = Tunnel.join(base, Tunnel.Keys.of(secret));
                    if (stopped) { pipe.close(); return; }
                    invite = P2p.tunnelled(pipe);
                    tunnel = true;
                    return;
                } catch (IOException e) {
                    if (only || patient()) throw e;
                    System.err.println("Game code: not through the meeting point (" + e.getMessage() + "); trying a direct connection");
                }
            }
            if (stopped) return;
            tunnel = false;
            String id = Long.toHexString(RANDOM.nextLong());
            String offer = P2p.api("invite", null, null).get("code").getAsString();
            CompletableFuture<JsonObject> answer = new CompletableFuture<>();
            Topic topic = new Topic(secret, m -> {
                if (id.equals(text(m, "id")) && !"o".equals(text(m, "k"))) answer.complete(m);
            });
            JsonObject m;
            try {
                if (!topic.listening.await(15, TimeUnit.SECONDS))
                    throw new IOException("Can't reach the game code service. Check your internet, or use manual codes.");
                topic.send(message("o", id, "c", offer));
                m = answer.get(30, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                throw new IOException("Nobody answered that code. Check it, and that your host's room is still open.");
            } finally {
                topic.close();
            }
            if (stopped) return;
            if ("e".equals(text(m, "k"))) throw new IOException(text(m, "m"));
            invite = P2p.api("accept", body(text(m, "c")), null).get("invite").getAsString();
            for (int i = 0; i < 60 && !stopped; i++) {
                String s = p2pState();
                if ("connected".equals(s)) return;
                if ("failed".equals(s)) break;
                Thread.sleep(500);
            }
            if (!stopped) throw new IOException("Found your host, but your networks block a direct connection. Your host can fix this with a TURN server (Play with friends > Connection help), or you can both use Tailscale.");
        }

        private static String p2pState() throws Exception {
            return P2p.api("status", null, null).get("state").getAsString();
        }
    }

    /** only = through the meeting point or not at all: the host is a stranger and must not learn our internet address. */
    static synchronized void join(String code, boolean only) throws IOException {
        leave();
        guest = new Guest(code, only && OnlineHost.hasMeetingPoint());
        Platform.hold("guest", true);   // 0.7.0: a phone stays in the room with another app in front
    }

    static synchronized void leave() {
        if (guest != null) { guest.stopped = true; P2p.untunnel(); }
        guest = null;
        Platform.hold("guest", false);
    }

    /** state: none | connecting | connected (invite = where to join) | reconnecting | failed (error = why). */
    static JsonObject guestState() {
        Guest g = guest;
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("state", g == null ? "none" : g.state);
        if (g != null && "connected".equals(g.state)) o.addProperty("invite", g.invite);
        if (g != null && "failed".equals(g.state)) o.addProperty("error", g.error);
        return o;
    }
}
