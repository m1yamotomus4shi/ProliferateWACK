// Proliferate fork: games through the meeting point (docs/MULTIPLAYER.md "Games through the meeting point"). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * The host's app and a friend's app both connect OUT to the meeting point (tools/meeting-cloudflare, tables.js), and it passes on what they say.
 * So nobody needs UPnP, an open port or a network that allows direct connections, and neither learns the other's internet address.
 *
 * What it passes on it can't read or change. The game code (which it never gets) proves both sides to each other, and each connection has keys of
 * its own that nobody can work out later, not even with the game code:
 *
 *   friend -> host   sealed with the code's key: a fresh P-256 key
 *   host -> friend   sealed with the code's key, bound to the friend's: a fresh P-256 key, and the room
 *   then             AES-256-GCM, one key for each direction, numbered: a record left out, repeated or moved ends the connection
 *
 * To P2p a Pipe is one more Rtc.Peer: the sockets, their limits and the friends' port are the same as for a direct connection.
 */
final class Tunnel {
    private Tunnel() {}

    /** What is said within this time goes out together: the free plan counts messages, and a turn's updates come in bursts. */
    private static final int PAUSE_MS = 30;
    private static final int RECORD = 64 * 1024, MESSAGE = 600_000, MAX_BEHIND = 16 * 1024 * 1024;
    static final int MAX_FRIENDS = 12;
    private static final int MAX_CHANNELS = 8, OPENS = 30;   // (OPENS: a minute for each friend; the friends' port counts all of them together)
    private static final long ASK_MS = 45_000, SILENT_MS = 100_000, HELLO_MS = 20_000;

    /** Everything here happens on this thread, in order. Nothing on it may wait. */
    private static final ScheduledExecutorService T = Executors.newSingleThreadScheduledExecutor(r -> Meet.daemon(r, "tunnel"));
    private static final Net.Client HTTP = Net.client(Duration.ofSeconds(10), false);
    private static final SecureRandom RANDOM = new SecureRandom();

    // ------------------------------------------------------------------ keys

    /** From a game code: the room's number for the meeting point (says nothing about the code), and the key both players prove themselves with. */
    record Keys(String room, byte[] psk) {
        static Keys of(Meet.Secret s) throws IOException {
            byte[] k = s.key().getEncoded(), n = hmac(k, ascii("nenuco-table-room-v1"));
            StringBuilder room = new StringBuilder();
            for (int i = 0; i < 16; i++) room.append(String.format("%02x", n[i]));
            return new Keys(room.toString(), hmac(k, ascii("nenuco-table-key-v1")));
        }
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    private static byte[] hmac(byte[] key, byte[]... parts) throws IOException {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            for (byte[] p : parts) m.update(p);
            return m.doFinal();
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    private static byte[] gcm(int mode, byte[] key, byte[] nonce, byte[] about, byte[] data, int from) throws IOException {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            c.updateAAD(about);
            return c.doFinal(data, from, data.length - from);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IOException("not for us, or changed on the way");
        }
    }

    /** One direction of a connection. Its key is used for this alone, so counting makes every nonce new. */
    static final class Box {
        private final byte[] key;
        private long n;

        Box(byte[] key) { this.key = key; }

        private byte[] nonce() { return ByteBuffer.allocate(12).putInt(0).putLong(n++).array(); }

        byte[] seal(byte[] plain) throws IOException { return gcm(Cipher.ENCRYPT_MODE, key, nonce(), new byte[0], plain, 0); }

        byte[] open(byte[] sealed) throws IOException { return gcm(Cipher.DECRYPT_MODE, key, nonce(), new byte[0], sealed, 0); }
    }

    private static byte[] sealHello(byte[] psk, byte[] about, byte[] plain) throws IOException {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        return join(nonce, gcm(Cipher.ENCRYPT_MODE, hmac(psk, ascii("hello")), nonce, about, plain, 0));
    }

    private static byte[] openHello(byte[] psk, byte[] about, byte[] all) throws IOException {
        if (all.length < 28) throw new IOException("too short");
        return gcm(Cipher.DECRYPT_MODE, hmac(psk, ascii("hello")), Arrays.copyOf(all, 12), about, all, 12);
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    private static KeyPair fresh() throws IOException {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            return g.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    private static byte[] raw(KeyPair k) {
        ECPoint w = ((ECPublicKey) k.getPublic()).getW();
        byte[] raw = new byte[65];
        raw[0] = 4;
        Friends.put(w.getAffineX().toByteArray(), raw, 1);
        Friends.put(w.getAffineY().toByteArray(), raw, 33);
        return raw;
    }

    /** {friend to host, host to friend} */
    private static Box[] agree(Keys keys, KeyPair mine, byte[] theirs, byte[] friend, byte[] host) throws IOException {
        try {
            if (theirs.length != 65 || theirs[0] != 4) throw new IOException("not a key");
            ECParameterSpec curve = ((ECPublicKey) mine.getPublic()).getParams();
            BigInteger x = new BigInteger(1, Arrays.copyOfRange(theirs, 1, 33)), y = new BigInteger(1, Arrays.copyOfRange(theirs, 33, 65));
            BigInteger p = ((ECFieldFp) curve.getCurve().getField()).getP();
            BigInteger right = x.modPow(BigInteger.valueOf(3), p).add(curve.getCurve().getA().multiply(x)).add(curve.getCurve().getB()).mod(p);
            if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0 || !y.multiply(y).mod(p).equals(right)) throw new IOException("not a point of the curve");
            KeyAgreement a = KeyAgreement.getInstance("ECDH");
            a.init(mine.getPrivate());
            a.doPhase(KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), curve)), true);
            byte[] all = hmac(keys.psk(), a.generateSecret(), friend, host, ascii(keys.room()));
            return new Box[] {new Box(hmac(all, ascii("friend to host"))), new Box(hmac(all, ascii("host to friend")))};
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    // ------------------------------------------------------------------ one friend's connection

    /** What carries a Pipe: the host's line or the friend's own. */
    private interface Way {
        void dirty();
        void drop(Pipe p);
    }

    /** Inside a record, one after the other: channel (2 bytes), kind, length (4 bytes), bytes. */
    static final class Pipe implements Rtc.Peer {
        private static final byte OPEN = 0, DATA = 1, SHUT = 2;
        private final boolean host;
        private final Keys keys;
        private final Way way;
        private final Map<Integer, Pipe.Chan> channels = new HashMap<>();
        private final Deque<byte[]> frames = new ArrayDeque<>();
        private final List<String> hellos = new ArrayList<>();
        private final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger(1);
        private KeyPair mine;
        private byte[] hello;
        private Box in, out;
        private long behind, minute;
        private int opens;
        private boolean over;
        private volatile Rtc.PeerEvents events;
        /** The host's room (friend's side), once the host has proved itself. */
        String room = "";
        private Consumer<Pipe> onReady;

        private Pipe(boolean host, Keys keys, Way way, Consumer<Pipe> onReady) {
            this.host = host;
            this.keys = keys;
            this.way = way;
            this.onReady = onReady;
        }

        /** Before anything arrives. */
        void listen(Rtc.PeerEvents e) { events = e; }

        private void askHost() throws IOException {
            mine = fresh();
            hello = raw(mine);
            hellos.add(b64(sealHello(keys.psk(), ascii("friend " + keys.room()), hello)));
            way.dirty();
        }

        private void received(String text, String myRoom) {
            if (over) return;
            try {
                byte[] b = Base64.getUrlDecoder().decode(text);
                if (in != null) { record(in.open(b)); return; }
                if (host) {
                    byte[] friend = openHello(keys.psk(), ascii("friend " + keys.room()), b);
                    mine = fresh();
                    byte[] me = raw(mine);
                    Box[] k = agree(keys, mine, friend, friend, me);
                    hellos.add(b64(sealHello(keys.psk(), join(ascii("host " + keys.room()), friend), join(me, ascii(myRoom)))));
                    in = k[0];
                    out = k[1];
                    way.dirty();
                } else {
                    byte[] answer = openHello(keys.psk(), join(ascii("host " + keys.room()), hello), b);
                    if (answer.length < 66) throw new IOException("too short");
                    byte[] theirs = Arrays.copyOf(answer, 65);
                    Box[] k = agree(keys, mine, theirs, hello, theirs);
                    room = new String(answer, 65, answer.length - 65, StandardCharsets.US_ASCII);
                    in = k[1];
                    out = k[0];
                }
                mine = null;   // nobody can work the keys out again
                onReady.accept(this);
            } catch (IOException | RuntimeException e) {
                fail();
            }
        }

        private void record(byte[] all) throws IOException {
            ByteBuffer b = ByteBuffer.wrap(all);
            while (b.hasRemaining() && !over) {
                if (b.remaining() < 7) throw new IOException("cut off");
                int id = b.getShort() & 0xffff;
                byte kind = b.get();
                int n = b.getInt();
                if (n < 0 || n > b.remaining()) throw new IOException("cut off");
                byte[] data = new byte[n];
                b.get(data);
                Chan c = channels.get(id);
                if (kind == OPEN) {
                    if (!host || c != null || channels.size() >= MAX_CHANNELS) throw new IOException("no more channels");
                    long now = System.currentTimeMillis();
                    if (now - minute > 60_000) { minute = now; opens = 0; }
                    if (++opens > OPENS) throw new IOException("too many new channels");
                    c = new Chan(id, new String(data, StandardCharsets.UTF_8));
                    channels.put(id, c);
                    events.channel(c);
                } else if (c != null && kind == DATA) {
                    if (c.events != null) c.events.message(data);
                } else if (c != null && kind == SHUT) {
                    c.end();
                }
            }
        }

        /** For the other side, in order. On T. */
        private void put(int id, byte kind, byte[] data) {
            if (over) return;
            frames.add(ByteBuffer.allocate(7 + data.length).putShort((short) id).put(kind).putInt(data.length).put(data).array());
            behind += data.length;
            if (behind > MAX_BEHIND) { fail(); return; }
            way.dirty();
        }

        /** Everything that waits, sealed. On T. */
        private List<String> take() {
            List<String> l = new ArrayList<>(hellos);
            hellos.clear();
            try {
                while (out != null && !frames.isEmpty()) {
                    ByteArrayOutputStream o = new ByteArrayOutputStream();
                    do { byte[] f = frames.poll(); o.write(f, 0, f.length); } while (!frames.isEmpty() && o.size() + frames.peek().length <= RECORD);
                    l.add(b64(out.seal(o.toByteArray())));
                }
            } catch (IOException e) {
                fail();
            }
            behind = 0;
            return l;
        }

        /** Lost, broken or closed. On T. */
        private void fail() {
            if (over) return;
            over = true;
            frames.clear();
            in = out = null;
            for (Chan c : new ArrayList<>(channels.values())) c.end();
            if (events != null) events.state(Rtc.State.FAILED);
            way.drop(this);
        }

        @Override public Rtc.Channel open(String label) {
            Chan c = new Chan(next.getAndIncrement() & 0xffff, label);
            T.execute(() -> {
                if (over || channels.size() >= MAX_CHANNELS) { c.end(); return; }
                channels.put(c.id, c);
                put(c.id, OPEN, label.getBytes(StandardCharsets.UTF_8));
            });
            return c;
        }

        /** What was said before still goes out. */
        @Override public void close() { T.schedule(this::fail, 2 * PAUSE_MS, TimeUnit.MILLISECONDS); }

        // (a direct connection's introduction: not needed here)
        @Override public CompletableFuture<Void> describe(boolean offer) { throw new UnsupportedOperationException(); }
        @Override public String local() { throw new UnsupportedOperationException(); }
        @Override public CompletableFuture<Void> remote(boolean offer, String sdp) { throw new UnsupportedOperationException(); }

        private final class Chan implements Rtc.Channel {
            final int id;
            final String label;
            volatile boolean closed;
            volatile Rtc.ChannelEvents events;

            Chan(int id, String label) { this.id = id; this.label = label; }

            private void end() {
                channels.remove(id);
                if (closed) return;
                closed = true;
                if (events != null) events.changed();
            }

            @Override public String label() { return label; }
            @Override public boolean isOpen() { return !closed; }
            @Override public boolean isClosed() { return closed; }
            @Override public void listen(Rtc.ChannelEvents e) { events = e; }
            @Override public void send(byte[] data) throws IOException {
                if (closed) throw new IOException("closed");
                T.execute(() -> { if (!closed) put(id, DATA, data); });
            }
            @Override public void close() {
                T.execute(() -> { if (!closed) { put(id, SHUT, new byte[0]); end(); } });
            }
        }
    }

    private static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    // ------------------------------------------------------------------ a line to the meeting point

    private abstract static class Line implements Net.WsListener, Way {
        private final URI at;
        private Net.WebSocket ws;
        private CompletableFuture<?> chain = CompletableFuture.completedFuture(null);
        private long heard, asked, behind;
        private boolean soon;
        private ScheduledFuture<?> watch;
        volatile boolean closed;

        Line(String base) { at = URI.create(base + "/table"); }

        abstract String first();
        abstract void text(String t);
        /** What waits to be said now. */
        abstract List<String> flush();
        /** The line is gone (code 0: there never was one). */
        abstract void gone(int code);

        final void open() {
            if (closed) return;
            HTTP.webSocket(at, Duration.ofSeconds(10), this).whenComplete((w, e) -> { if (e != null) T.execute(() -> { if (ws == null) gone(0); }); });
        }

        @Override public final void onOpen(Net.WebSocket w) {
            T.execute(() -> {
                if (closed) { w.abort(); return; }
                ws = w;
                chain = CompletableFuture.completedFuture(null);
                behind = 0;
                heard = asked = System.currentTimeMillis();
                say(first());
                watch = T.scheduleWithFixedDelay(this::look, 10, 10, TimeUnit.SECONDS);
            });
        }

        private void look() {
            long now = System.currentTimeMillis();
            if (now - heard > SILENT_MS) { Net.WebSocket w = ws; lost(w, 1006); if (w != null) w.abort(); }
            else if (now - asked > ASK_MS) { asked = now; say("P"); }
        }

        final void say(String t) {
            Net.WebSocket w = ws;
            if (w == null) return;
            behind += t.length();
            if (behind > MAX_BEHIND) { lost(w, 1013); w.abort(); return; }
            chain = chain.thenCompose(v -> w.sendText(t)).handle((v, e) -> {
                T.execute(() -> { if (ws == w) { behind -= t.length(); if (e != null) lost(w, 1006); } });
                return null;
            });
        }

        @Override public final void dirty() {
            if (soon) return;
            soon = true;
            T.schedule(() -> { soon = false; if (ws != null) flush().forEach(this::say); }, PAUSE_MS, TimeUnit.MILLISECONDS);
        }

        @Override public final void onText(Net.WebSocket w, String t) {
            T.execute(() -> {
                if (ws != w) return;
                heard = System.currentTimeMillis();
                if (!t.equals("P")) text(t);
            });
        }

        @Override public final void onClose(Net.WebSocket w, int code, String reason) { T.execute(() -> lost(w, code)); }
        @Override public final void onError(Net.WebSocket w, Throwable e) { T.execute(() -> lost(w, 1006)); }

        private void lost(Net.WebSocket w, int code) {
            if (w == null || ws != w) return;
            ws = null;
            watch.cancel(false);
            gone(code);
        }

        /** Says what still waits, then hangs up. */
        void close() {
            T.execute(() -> {
                if (closed) return;
                closed = true;
                Net.WebSocket w = ws;
                if (w == null) return;
                flush().forEach(this::say);
                ws = null;
                watch.cancel(false);
                chain.thenCompose(v -> w.sendClose(Net.WebSocket.NORMAL_CLOSURE, "")).exceptionally(e -> { w.abort(); return null; });
            });
        }
    }

    // ------------------------------------------------------------------ host

    /** While the room is open: one line for all friends. It comes back by itself. */
    static final class Host extends Line {
        private final Keys keys;
        private final String room, key;
        private final URI target;
        private final Map<Integer, Pipe> pipes = new LinkedHashMap<>();
        private int failures;
        /** Friends can come in this way now. */
        volatile boolean up;

        /** port = the friends' port of this app, room = its room. */
        Host(String base, Keys keys, String room, int port) {
            super(base);
            this.keys = keys;
            this.room = room;
            target = URI.create("ws://127.0.0.1:" + port + "/r/" + room);
            byte[] b = new byte[24];
            RANDOM.nextBytes(b);
            key = b64(b);
            open();
        }

        @Override String first() { return "H1 " + keys.room() + " " + key; }

        @Override void text(String t) {
            if (t.equals("K")) { up = true; failures = 0; return; }
            int colon = t.indexOf(':'), n;
            try { n = Integer.parseInt(t.substring(1, colon < 0 ? t.length() : colon)); } catch (RuntimeException e) { return; }
            Pipe p = pipes.get(n);
            switch (t.charAt(0)) {
                case 'O' -> {
                    if (p != null || pipes.size() >= MAX_FRIENDS) { say("C" + n); return; }
                    Pipe made = new Pipe(true, keys, this, x -> P2p.tunnelFriend(x, target));
                    pipes.put(n, made);
                    T.schedule(() -> { if (made.in == null) made.fail(); }, HELLO_MS, TimeUnit.MILLISECONDS);
                }
                case 'M' -> { if (p != null) p.received(t.substring(colon + 1), room); }
                case 'C' -> { if (p != null) { pipes.remove(n); p.fail(); } }
                default -> { }
            }
        }

        /** All friends' news in as few messages as possible. */
        @Override List<String> flush() {
            List<String> all = new ArrayList<>();
            StringBuilder b = new StringBuilder();
            for (Map.Entry<Integer, Pipe> e : new ArrayList<>(pipes.entrySet())) for (String t : e.getValue().take()) {
                if (b.length() > 0 && b.length() + t.length() > MESSAGE) { all.add(b.toString()); b.setLength(0); }
                b.append(b.length() == 0 ? 'M' : '\n').append(e.getKey()).append(':').append(t);
            }
            if (b.length() > 0) all.add(b.toString());
            return all;
        }

        @Override public void drop(Pipe p) {
            pipes.entrySet().removeIf(e -> { if (e.getValue() != p) return false; say("C" + e.getKey()); return true; });
        }

        @Override void gone(int code) {
            up = false;
            List<Pipe> all = new ArrayList<>(pipes.values());
            pipes.clear();
            all.forEach(Pipe::fail);
            if (closed) return;
            long wait = Math.min(60_000, code == 4409 || code == 4429 ? 30_000 : 1000L << Math.min(failures++, 6));
            T.schedule(this::open, wait + RANDOM.nextInt(1000), TimeUnit.MILLISECONDS);
        }

        @Override void close() {
            up = false;
            super.close();
            T.execute(() -> { List<Pipe> all = new ArrayList<>(pipes.values()); pipes.clear(); all.forEach(Pipe::fail); });
        }
    }

    // ------------------------------------------------------------------ friend

    /** Why there is no connection: a close code of tables.js, 0 = the meeting point can't be reached. */
    static final class Refused extends IOException {
        final int code;

        Refused(int code) {
            super(code == 4404 || code == 4410 ? "Nobody answered that code. Check it, and that your host's room is still open."
                    : code == 0 || code == 1006 ? "Can't reach the meeting point. Check your internet, and try again in a moment."
                    : "The meeting point is full right now. Try again later.");
            this.code = code;
        }
    }

    private static final class Guest extends Line {
        final CompletableFuture<Pipe> ready = new CompletableFuture<>();
        final Pipe pipe;

        Guest(String base, Keys keys) {
            super(base);
            pipe = new Pipe(false, keys, this, ready::complete);
            ready.whenComplete((p, e) -> { if (e != null) close(); });
            open();
        }

        @Override String first() { return "G1 " + pipe.keys.room(); }

        @Override void text(String t) {
            if (!t.equals("K")) { pipe.received(t, ""); return; }
            try { pipe.askHost(); } catch (IOException e) { ready.completeExceptionally(e); }
        }

        @Override List<String> flush() { return pipe.take(); }

        @Override public void drop(Pipe p) {
            ready.completeExceptionally(new Refused(4404));   // (the host's answer was not made with this code)
            close();
        }

        @Override void gone(int code) {
            ready.completeExceptionally(new Refused(code));
            closed = true;
            pipe.fail();
        }
    }

    /** Connects a friend to the host of these keys. Waits at most 20 seconds. */
    static Pipe join(String base, Keys keys) throws IOException, InterruptedException {
        Guest g = new Guest(base, keys);
        try {
            return g.ready.get(20, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IOException x ? x : new IOException(e.getCause());
        } catch (TimeoutException e) {
            g.close();
            throw new Refused(0);
        }
    }
}
