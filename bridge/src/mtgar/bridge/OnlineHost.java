// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import forge.deck.Deck;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;

/**
 * R10 "Play with friends" (docs/MULTIPLAYER.md): the host side. One player's Proliferate hosts a room; friends join it
 * from their own Proliferate (or, on a home network, from a plain browser) with a short room code, pick their own deck,
 * and play in the host's game. Forge runs on the host's computer only; friends' seats are ordinary bridge seats of the
 * game's WebSocketServer, reached through this class.
 *
 * Security (the threat model is in docs/MULTIPLAYER.md):
 *  - The app's HTTP server (decks, settings, quit...) stays on 127.0.0.1 and never sees a friend. Friends only ever talk
 *    to this class's guest endpoint, which exists only while hosting is on: the home-network listener (bind:port,
 *    default 0.0.0.0:7780) and/or the outgoing relay link (tools/relay, no port forwarding).
 *  - The guest endpoint speaks only the lobby protocol and, once the game started, the game protocol for the friend's
 *    OWN seat: a WebSocket path /r/<room code> (the relay checks the code itself), then {"type":"join","token":...} with
 *    the per-seat token handed out in the lobby. Plain joins, other seats' tokens, "newGame", files, /api/* and /pic
 *    are refused. Each message is re-serialised from parsed JSON and forwarded to the game's own local socket.
 *  - Limits: 64 KB per message, deck text 32 KB / 300 lines / 250 cards, decks checked by Forge (unknown cards refused;
 *    format legality shown, or required with "strict"), message and join rate limits per connection and per address,
 *    at most MAX_GUEST_CONNS guest connections.
 *  - A plain browser on the home network may load the static table files (bridge/web/app/table, common, assets, join.html)
 *    from the listener; nothing else.
 *
 * Host API (127.0.0.1 only, through AppServer): GET /api/online/info, POST /api/online/host, GET /api/online/lobby,
 * POST /api/online/start | stop | kick | chat | seats | watch. Guest protocol: docs/MULTIPLAYER.md.
 */
final class OnlineHost {
    /**
     * Fork: a friend whose connection drops keeps their seat until they are back (ten years = no limit; upstream concedes
     * after 180 s). The game pauses at their decision; the host can still remove them (their seat then concedes).
     */
    static final long GRACE_SECONDS = 10L * 365 * 24 * 3600;
    /** After the host's own table joined, how long the game waits for the friends' tables before it starts anyway. */
    static final long JOIN_WAIT_MS = 60_000;
    static final int MAX_FRAME = 64 * 1024, MAX_DECK_TEXT = 32 * 1024, MAX_DECK_LINES = 300, MAX_DECK_CARDS = 250;
    // R15 live-friends: 12 per address (was 8): a plain browser holds the lobby and table sockets plus up to 6 parallel
    // file requests, and a reconnect overlaps the old socket for a moment
    // fork: room for the spectators' lobby and table sockets too; everyone who came in with a game code has the same address here (this computer)
    static final int MAX_GUEST_CONNS = 100, MAX_CONNS_PER_IP = 12, MAX_LOCAL_CONNS = 80, MAX_SEATS = 6, MAX_CHAT = 200, MAX_WATCHERS = 6;
    static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String[] AI_NAMES = {"Aria", "Bram", "Cyra", "Dorn", "Esme"};
    /**
     * R15 live-friends (M3): the lobby/guest protocol version. The friend's hello carries it as "v" (and its app version as
     * "app"); the lobby message carries the host's ("protocol", "app"). Different protocols can't play together: the friend
     * is refused with a clear "update" message (and lobby.js refuses a host with another protocol itself). Raise it
     * whenever a lobby or guest message changes in a way an older side would misread.
     */
    static final int PROTOCOL = 1;
    /** R15 live-friends (M4): a friend deciding for longer than this is shown as idle (host lobby, tables). */
    static final long IDLE_WARN_SECONDS = 120;

    private final AppServer app;
    private final int lanPort;
    private final String bind, relayFlag;
    private final SecureRandom rnd = new SecureRandom();
    private final Net.Client http = Net.client(Duration.ofSeconds(8), false);   // R21 android: Net (was java.net.http; JDK or Netty WebSockets)
    private volatile Room room;   // null = not hosting
    /** Is a room open (fork: AppServer never starts the engine again by itself then)? */
    boolean hosting() { return room != null; }
    /** R16 upnp: asks the home router to forward the friends' port ("Let friends join over the internet"). */
    final Upnp upnp = new Upnp();

    OnlineHost(AppServer app, int lanPort, String bind, String relayFlag) {
        this.app = app;
        this.lanPort = lanPort;
        this.bind = bind;
        this.relayFlag = relayFlag;
    }

    // ------------------------------------------------------------------ configuration

    /** The relay's address: --relay, else release.properties "relay=" (empty = online rooms are off). */
    String defaultRelay() { return relayFlag != null ? relayFlag.trim() : releaseLine("relay"); }

    /** fork: the meeting point for the friends list and open tables (tools/meeting-cloudflare), "" = this build has none: nothing of them is shown. */
    static String meetingPoint() {
        String own = System.getProperty("proliferate.meeting", System.getenv("PROLIFERATE_MEETING"));
        return own != null ? own.trim() : releaseLine("meeting");
    }

    private static String releaseLine(String key) {
        try {
            java.util.Properties p = new java.util.Properties();
            String text = null;
            try (var in = Release.class.getResourceAsStream("release.properties")) {
                if (in != null) text = new String(IoCompat.readAll(in), StandardCharsets.UTF_8);   // R21 android: IoCompat (Android 8-12)
            }
            if (text == null) {
                Path f = Release.findUp("release.properties");
                if (f != null) text = Files.readString(f);
            }
            if (text != null) p.load(new java.io.StringReader(text));
            return p.getProperty(key, "").trim();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** ws:// or wss:// address without a trailing slash, or null if it is not one. */
    static String cleanRelay(String url) {
        if (url == null) return null;
        String u = url.trim().replaceAll("/+$", "");
        if (u.isEmpty() || u.length() > 200 || !u.matches("(?i)wss?://[A-Za-z0-9.\\-\\[\\]:]+(/[A-Za-z0-9._~\\-/]*)?")) return null;
        return u;
    }

    /**
     * R15 live-friends (S8): this computer's Tailscale addresses (100.64.0.0/10, the range Tailscale gives out). Java does
     * not count them as private, so lanAddresses() leaves them out; friends on the host's Tailscale network join with them.
     */
    static List<String> tailscaleAddresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && isTailscale(a.getHostAddress()) && !out.contains(a.getHostAddress())) out.add(a.getHostAddress());
                }
            }
        } catch (IOException | RuntimeException e) {
            // none shown
        }
        return out;
    }

    /** 100.64.0.0 - 100.127.255.255 (shared address space, used by Tailscale for its devices). */
    static boolean isTailscale(String ip) {
        String[] p = ip == null ? new String[0] : ip.split("\\.");
        if (p.length != 4) return false;
        try {
            int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
            return a == 100 && b >= 64 && b <= 127;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** This computer's home-network (private) IPv4 addresses, best first. */
    static List<String> lanAddresses() {
        List<String> out = new ArrayList<>(), other = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String n = (ni.getName() + " " + ni.getDisplayName()).toLowerCase();
                if (isCellular(ni.getName())) continue;   // R21 connect: a phone's mobile-data address (carriers hand out 10.x) is unreachable for friends
                boolean virtualish = n.contains("vmware") || n.contains("virtualbox") || n.contains("hyper-v") || n.contains("vethernet")
                        || n.contains("docker") || n.contains("wsl") || n.contains("tailscale") || n.contains("zerotier");
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    (virtualish ? other : out).add(a.getHostAddress());
                }
            }
        } catch (IOException | RuntimeException e) {
            // no list: the page says so
        }
        out.addAll(other);
        return out;
    }

    /** R21 connect: Android's mobile-data interfaces (rmnet*, ccmni* on MediaTek, pdp*, wwan*, clat v4-*, seth_* on Spreadtrum). */
    static boolean isCellular(String name) {
        String n = name == null ? "" : name.toLowerCase();
        return n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("wwan") || n.startsWith("v4-")
                || n.startsWith("seth_") || n.startsWith("rev_rmnet");
    }

    // ------------------------------------------------------------------ room state

    private static final class SeatPlan {
        final String kind;        // "friend" or "ai"
        final JsonElement deck;   // AI: deck spec ({"random":true}, {"precon":..}); friend: null, or that of the AI that had the seat
        final boolean lent;       // fork: a friend took an AI's place (its deck is kept): the AI is back when they go
        SeatPlan(String kind, JsonElement deck) { this(kind, deck, false); }
        SeatPlan(String kind, JsonElement deck, boolean lent) { this.kind = kind; this.deck = deck; this.lent = lent; }
        boolean friend() { return kind.equals("friend"); }
    }

    final class Guest {
        final String id, key, token;
        Guest() { id = randomId(6); key = randomId(18); token = randomId(24); }
        /** fork: a friend of a saved game: the same secrets, so their app gets the same seat back. */
        Guest(JsonObject o) { id = str(o, "id"); key = str(o, "key"); token = str(o, "token"); name = str(o, "name"); }
        String name, deckName, commander, legality, via;
        /** 2026-12-17: "Contains 2 banned cards (allowed by house rules): X, Y" (null = none). */
        String bannedNote;
        /** fork: their deck's estimated bracket (ValuePack.briefOf), null = none. */
        JsonObject bracket;
        Deck deck;
        boolean ready, inGame;
        /** fork: only watches: no seat, no deck (Room.watchers), and whether their page can show a game that way. */
        boolean watch, canWatch;
        /** fork: pressed Leave during the game: the seat is free once it ends. */
        boolean left;
        int seat;   // seat number in the game (2...), 0 = not in a game
        Session lobby;
        final long joinedAt = System.currentTimeMillis();
        /** R15 live-friends: the friend's app version (from its hello; "" = unknown, e.g. a plain browser). */
        String app = "";
        /** R15 live-friends (M4): since when the game waits for this friend's answer (0 = it doesn't). */
        volatile long decisionSince;
        /** 0.7.0: how long a message takes there and back (ms), the middle one of the last five; -1 = not measured yet. */
        volatile int ms = -1;
        private final int[] took = new int[5];
        private int measured;
        private long askedAt, askedN;

        /** The question goes out; the number comes back with the answer. */
        synchronized long ask(long now) { askedAt = now; return ++askedN; }

        /** An answer; true when the connection now counts as better or worse than before. */
        synchronized boolean answered(long n, long now) {
            if (n != askedN || askedAt == 0) return false;
            took[measured++ % took.length] = (int) Math.min(60000, now - askedAt);
            askedAt = 0;
            int[] s = java.util.Arrays.copyOf(took, Math.min(measured, took.length));
            java.util.Arrays.sort(s);
            int was = ms;
            ms = s[s.length / 2];
            return was < 0 || grade(was) != grade(ms);
        }
    }

    /** 0.7.0: 0 = good, 1 = all right, 2 = slow (the same limits in views/online.js). */
    static int grade(int ms) { return ms < 150 ? 0 : ms < 400 ? 1 : 2; }

    /** 0.7.0: while the room is open, every friend in it is asked for a sign of life now and then (lobby.js answers "rtt"). */
    private void measure(Room r) {
        Thread t = new Thread(() -> {
            try {
                while (room == r) {
                    List<Guest> all;
                    synchronized (this) { all = r.everyone(); }
                    for (Guest g : all) {
                        Session s = g.lobby;
                        if (s == null || g.inGame) continue;
                        JsonObject m = new JsonObject();
                        m.addProperty("type", "rtt");
                        m.addProperty("n", g.ask(System.currentTimeMillis()));
                        s.sendJson(m);
                    }
                    Thread.sleep(2500);
                }
            } catch (InterruptedException e) {
                // the app ends
            } catch (RuntimeException e) {
                System.err.println("Online: the connection check stopped: " + e);
            }
        }, "online-rtt");
        t.setDaemon(true);
        t.start();
    }

    final class Room {
        String code, key = randomId(18);
        /** fork: a saved game this room continues (SavedRoom's file), null = none; the game code friends already have. */
        JsonObject resume;
        String meetCode;
        /** What the running game's save says about the room (replaced, never changed: the save is written on another thread). */
        volatile JsonObject saving;
        boolean commander = true, strict = false, strongAi = false, lan = true, online = false;
        /** 2026-12-17: the host's "Allow banned cards" house rule (only the host sets it; every friend sees it in the lobby). */
        boolean houseRules = false;
        /** fork: this table is on the list of open tables: anybody with the app may ask to join (Friends). */
        boolean open;
        /** fork: it was on the open list at least once: people we don't know may have the game code. */
        volatile boolean strangers;
        /** fork: the bracket the host picked for the table (2-5, 0 = any). Decks above it are marked, not refused: it is an estimate. */
        int bracket;
        JsonObject hostSpec;   // 0.7.1: {"file"} or {"precon"} of the host's deck, null = pasted or random
        int clock;   // 0.7.1: the turn clock in minutes, 0 = off (WebSocketServer.setClock)
        JsonObject hostBracket;
        String hostName = "Host", hostDeckName, hostCommander, relayUrl, hostBannedNote;
        Deck hostDeck;
        List<SeatPlan> plan = new ArrayList<>();
        final Map<String, Guest> guests = new LinkedHashMap<>();
        /** fork: who only watches. Not in guests: those are the seats, in order. */
        final Map<String, Guest> watchers = new LinkedHashMap<>();
        List<Guest> everyone() { List<Guest> all = new ArrayList<>(guests.values()); all.addAll(watchers.values()); return all; }
        final Deque<Said> chat = new ArrayDeque<>();
        boolean started;
        /** fork: which game of this room is running: the end of an older one changes nothing. */
        int games;
        long createdAt = System.currentTimeMillis();
        LanListener listener;
        String lanError;
        LanDiscovery.Responder discovery;   // R22 p2p: answers "Games on your Wi-Fi" (null = not answering)
        String discoveryError;
        RelayLink relay;
        volatile String relayStatus = "off", relayError;
        // R16 upnp: "Let friends join over the internet" (Upnp). netStatus: off | opening | ready | refused | shared |
        // noRouter | error (the friends' port itself could not open). netGen: a newer request makes an older answer stale.
        boolean internet = false;
        volatile String netStatus = "off", netIp;
        volatile int netPort;
        volatile Upnp.Mapping netMapping;
        int netGen;
        final List<Session> sessions = Collections.synchronizedList(new ArrayList<>());
        final Looks looks = new Looks();   // fork: sleeves, playmats, foils
        final Music music = new Music(System::currentTimeMillis, () -> broadcastMusic(this));   // fork: music together

        int friendSlots() { int n = 0; for (SeatPlan p : plan) if (p.kind.equals("friend")) n++; return n; }
    }

    String randomId(int bytes) {
        byte[] b = new byte[bytes];
        rnd.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    String newCode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(CODE_CHARS.charAt(rnd.nextInt(CODE_CHARS.length())));
        return sb.toString();
    }

    static String cleanName(String raw, String fallback) {
        String n = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}<>\"`\\\\]", "").replaceAll("\\s+", " ").trim();
        if (n.length() > 24) n = n.substring(0, 24).trim();
        // 0.3.3 (CO-12: a seat named "You" was mixed up with yourself in the log and notices, "You's Sol Ring"): not a name
        return n.isEmpty() || n.equalsIgnoreCase("You") ? fallback : n;
    }

    static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static boolean bool(JsonObject o, String k, boolean def) {
        try { return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsBoolean() : def; } catch (RuntimeException e) { return def; }
    }

    private static JsonObject error(String text) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", text);
        return o;
    }

    private static JsonObject body(HttpCall ex) throws IOException {
        byte[] b = IoCompat.readUpTo(ex.getRequestBody(), 256 * 1024);   // R21 android: IoCompat (Android 8-12)
        String s = new String(b, StandardCharsets.UTF_8);
        if (s.isBlank()) return new JsonObject();
        JsonElement e = JsonParser.parseString(s);
        return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    // ------------------------------------------------------------------ host API (127.0.0.1 only, via AppServer)

    JsonObject api(HttpCall ex, String path, String method) throws Exception {
        boolean post = method.equals("POST");
        if (path.equals("/api/online/friends")) return friends().api("", new JsonObject(), meetingPoint());
        if (path.startsWith("/api/online/friends/")) return post ? friendsApi(path.substring(20), body(ex)) : null;
        switch (path) {
            case "/api/online/info": return info();
            case "/api/online/lobby": return hostView();
            case "/api/online/host": return post ? host(body(ex)) : null;
            case "/api/online/start": return post ? start(body(ex)) : null;
            case "/api/online/stop": {
                if (!post) return null;
                JsonObject stopped = stopHosting("The host closed the room.");
                try { p2p("stop", null); } catch (Exception e) { /* no WebRTC in this build */ }
                return stopped;
            }
            case "/api/online/kick": return post ? kick(str(body(ex), "id")) : null;
            case "/api/online/seats": return post ? hostSeats(body(ex)) : null;   // fork: seats, while the room is open
            case "/api/online/watch": return post ? hostMoves(body(ex)) : null;   // fork: a friend: from their seat to watching, and back
            case "/api/online/away": return post ? away(body(ex)) : null;   // 0.7.0: a friend's connection is gone
            case "/api/online/chat": return post ? hostChat(str(body(ex), "text")) : null;
            case "/api/online/internet": return post ? internet(bool(body(ex), "on", false)) : null;   // R16 upnp
            case "/api/online/saved": return post ? forgetSaved() : savedInfo();   // fork: continue a game (SavedRoom.java)
            case "/api/online/resume": return post ? resume(body(ex)) : null;
            case "/api/online/deck": return post ? hostDeck(body(ex)) : null;   // 0.7.0: the host's deck, while the room is open
            case "/api/online/clock": return post ? hostClock(body(ex)) : null;   // 0.7.1: the turn clock
            case "/api/online/bracket": return post ? hostBracket(body(ex)) : null;   // fork: the table's bracket
            case "/api/online/music": return post ? hostMusic(body(ex)) : musicView(null);   // fork: music together (Music.java)
            case "/api/online/looks": return post ? hostLook(body(ex)) : hostLooks(since(AppServer.query(ex, "since")));   // fork: sleeves, playmats, foils (Looks.java)
            case "/api/online/p2p/turn": return post ? p2p("turn", body(ex)) : null;   // fork: the fallback for blocked direct connections
            case "/api/online/p2p/turntest": return post ? p2p("turntest", null) : null;
            case "/api/online/p2p/invite": return post ? p2p("invite", null) : null;   // fork: connect with codes (P2p.java)
            case "/api/online/p2p/reply": return post ? p2p("reply", body(ex)) : null;
            case "/api/online/p2p/accept": return post ? p2p("accept", body(ex)) : null;
            case "/api/online/p2p/status": return p2p("status", null);
            case "/api/online/meet/join": return post ? meetJoin(body(ex)) : null;   // fork: game codes (Meet.java)
            case "/api/online/meet/status": return (JsonObject) meet("guestState");
            case "/api/online/meet/leave": {
                if (!post) return null;
                meet("leave");
                return (JsonObject) meet("guestState");
            }
            case "/api/online/discover": return discover();   // R22 p2p: games on this Wi-Fi (LanDiscovery)
            default: return null;
        }
    }

    /** Fork: Meet by name, as p2p below. */
    private static Object meet(String method, Object... args) throws IOException {
        try {
            for (var m : Class.forName("mtgar.bridge.Meet").getDeclaredMethods())
                if (m.getName().equals(method)) return m.invoke(null, args);
            throw new IOException("Unknown request.");
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause() instanceof IOException x ? x : new IOException(e.getCause());
        } catch (ClassNotFoundException | IllegalAccessException | LinkageError e) {
            throw new IOException("This build can't use game codes.");
        }
    }

    /** {game, stranger}: stranger = a table from the open list. */
    private JsonObject meetJoin(JsonObject b) throws IOException {
        meet("join", str(b, "game"), bool(b, "stranger", false));
        return (JsonObject) meet("guestState");
    }

    /** Fork: P2p by name, so a build without it (Android, or the WebRTC jar missing) still runs. */
    private JsonObject p2p(String action, JsonObject body) throws Exception {
        try {
            var m = Class.forName("mtgar.bridge.P2p").getDeclaredMethod("api", String.class, JsonObject.class, JsonObject.class);
            return (JsonObject) m.invoke(null, action, body, "reply".equals(action) ? hostView() : null);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof LinkageError) throw new IOException("Connecting with codes doesn't work on this computer.");
            throw c instanceof Exception x ? x : new IOException(c);
        } catch (ClassNotFoundException | NoClassDefFoundError e) {
            throw new IOException("This build can't connect with codes.");
        }
    }

    // ------------------------------------------------------------------ fork: friends list, invites, open tables (Friends.java)

    private volatile Friends friends;   // made at the first use
    java.nio.file.Path friendsDir = Friends.folder();   // (tests give each app its own)

    Friends friends() {
        Friends f = friends;
        if (f == null) synchronized (this) { f = friends; if (f == null) friends = f = new Friends(friendsDir, Net.client(java.time.Duration.ofSeconds(10), false), this::syncTable); }
        return f;
    }

    /** Fork: people from the open list may know this room's game code. */
    boolean strangers() { Room r = room; return r != null && r.strangers; }

    static boolean hasMeetingPoint() { return cleanRelay(meetingPoint()) != null; }

    /** For /api/status: invites and requests, shown on every page. Null = none of it is in use. */
    JsonObject friendsNews() {
        if (!hasMeetingPoint() || friends == null && !Friends.used(friendsDir)) return null;
        Friends f = friends();
        f.tick();
        return f.news();
    }

    /** The game code of our room, "" while there is none (or it doesn't work yet). */
    private String gameCode() {
        try { return meet("hostState") instanceof JsonObject m && str(m, "status").equals("ready") ? str(m, "code").replace("-", "") : ""; }
        catch (IOException e) { return ""; }
    }

    private String power(Room r) { return r.commander ? "commander" : "constructed"; }

    /** POST /api/online/friends/<what>. Inviting, letting in and the open table need the room, everything else is the list's own (Friends.api). */
    JsonObject friendsApi(String what, JsonObject b) {
        String no = null;
        switch (what) {
            case "invite" -> {
                String code = gameCode();
                Friends f = friends();
                synchronized (this) {
                    Room r = room;
                    if (r == null) no = "Open a room first, then invite.";
                    else if (code.isEmpty()) no = "Your game code is not ready yet. Try again in a moment. (\"Friends anywhere\" has to be on for this room.)";
                    else if (playing(r)) no = "Your game is running. Invite them when it is over; with the game code they can watch now.";
                    else if (freeSeats(r) < 1) no = "Every seat is taken by a player. Add a seat first.";
                    else no = f.invite(str(b, "id"), code, Math.min(5, freeSeats(r)), power(r), r.commander ? r.bracket : 0, r.plan.size() + 1);
                }
            }
            case "uninvite" -> friends().uninvite(str(b, "id"));
            case "table" -> {
                boolean on = bool(b, "on", false);
                String code = gameCode();
                friends();
                synchronized (this) {
                    Room r = room;
                    if (r == null) no = "Open a room first.";
                    else if (on && code.isEmpty()) no = "Your game code is not ready yet. Try again in a moment. (\"Friends anywhere\" has to be on for this room.)";
                    else { r.open = on; r.strangers |= on; }
                }
                syncTable();
            }
            case "let" -> {
                boolean ok = bool(b, "ok", false);
                Friends f = friends();
                synchronized (this) {
                    Room r = room;
                    if (r == null) no = "Your room is closed.";
                    else if (ok && freeSeats(r) < 1) no = "Every seat is taken by a player. Add a seat first.";
                    else if (f.letIn(str(b, "id"), ok) == null) no = "They are gone already.";
                }
            }
            case "knock", "deck" -> {
                if (what.equals("knock") && room != null) { no = "You have a room of your own. Close it first, then ask at another table."; break; }
                announced(b);
                return friends().api(what, b, meetingPoint());
            }
            default -> { return friends().api(what, b, meetingPoint()); }
        }
        JsonObject o = friends().view();
        if (no != null) { o.addProperty("ok", false); o.addProperty("error", no); }
        return o;
    }

    /** "deck" of a request, a deck spec -> what the host is told of it: {bracket, commander: [names]}, never the list. Away when nothing can be said. */
    private void announced(JsonObject b) {
        JsonElement spec = b.remove("deck");
        if (spec == null || !spec.isJsonObject() || spec.getAsJsonObject().has("random") || !LiveGame.forgeReady()) return;
        try {
            Deck d = app.resolveDeck(spec, true, new Random(), "You");
            JsonObject o = new JsonObject(), a = BracketAnalyzer.analyze(BracketAnalyzer.cardsOf(d), app.value.data());
            if (bool(a, "applies", false) && a.has("bracket")) o.add("bracket", a.get("bracket"));
            JsonArray names = new JsonArray();
            if (d.getCommanders() != null) d.getCommanders().stream().limit(2).forEach(c -> names.add(c.getName()));
            o.add("commander", names);
            b.add("deck", o);
        } catch (Exception e) { /* the room says what is wrong with the deck when it is there */ }
    }

    /** The open list says what is true now: on it while anybody may ask to join, the game code works and no game runs. */
    void syncTable() {
        Friends f = friends;
        if (f == null) return;
        String code = room == null ? "" : gameCode();
        JsonObject t = null;
        synchronized (this) {
            Room r = room;
            if (r != null && r.open && !playing(r)) {
                if (code.isEmpty()) return;   // (connecting again: the table keeps its place meanwhile)
                t = new JsonObject();
                t.addProperty("code", code);
                t.addProperty("format", power(r));
                if (r.commander && r.bracket > 0) t.addProperty("bracket", r.bracket);
                t.addProperty("people", r.plan.size() + 1);
                t.addProperty("free", freeSeats(r));
                t.addProperty("v", PROTOCOL);
            }
        }
        f.table(t);
    }

    JsonObject info() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        if (cleanRelay(meetingPoint()) != null) o.addProperty("meeting", true);   // fork: friends list and open tables
        String relay = defaultRelay();
        o.addProperty("relayDefault", relay);
        o.addProperty("relayConfigured", cleanRelay(relay) != null);
        o.addProperty("lanPort", lanPort);
        o.addProperty("bind", bind);
        JsonArray a = new JsonArray();
        lanAddresses().forEach(a::add);
        o.add("addresses", a);
        o.addProperty("ready", LiveGame.forgeReady());
        o.addProperty("hosting", room != null);
        o.addProperty("graceSeconds", GRACE_SECONDS);
        // R15 live-friends: version check (M3), idle warning (M4), Tailscale addresses (S8)
        o.addProperty("appVersion", Release.current());
        o.addProperty("protocol", PROTOCOL);
        o.addProperty("idleWarnSeconds", IDLE_WARN_SECONDS);
        JsonArray ts = new JsonArray();
        tailscaleAddresses().forEach(ts::add);
        o.add("tailscale", ts);
        return o;
    }

    /**
     * POST /api/online/host {"name","format":"commander|constructed","deck":<spec as for /api/game/start>,
     * "seats":[{"kind":"friend"},{"kind":"ai","deck":{"random":true}},...] (the other seats, max 5),
     * "lan":true,"online":true,"relay":"wss://...","strict":false,"strongAi":false}
     * Starts hosting (or, before the game started, changes the room: same code, friends keep their seats).
     */
    synchronized JsonObject host(JsonObject req) {
        if (!LiveGame.forgeReady()) return error("The card database is still loading; try again in a few seconds.");
        boolean commander = !"constructed".equalsIgnoreCase(str(req, "format"));
        JsonArray seats = req.has("seats") && req.get("seats").isJsonArray() ? req.getAsJsonArray("seats") : new JsonArray();
        if (seats.isEmpty()) return error("Add at least one friend or AI seat.");
        if (seats.size() + 1 > MAX_SEATS) return error("At most " + MAX_SEATS + " players in a game.");
        List<SeatPlan> plan = new ArrayList<>();
        for (JsonElement e : seats) {
            JsonObject s = e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
            boolean friend = !"ai".equals(str(s, "kind"));
            plan.add(new SeatPlan(friend ? "friend" : "ai", friend ? null : s.has("deck") ? s.get("deck") : JsonParser.parseString("{\"random\":true}")));
        }
        String name = cleanName(str(req, "name"), "Host");
        boolean houseRules = bool(req, "houseRules", false);   // 2026-12-17: only the host's own API can set it
        Deck hostDeck;
        List<String> hostBanned;
        try {
            Random hr = new Random();
            hostDeck = app.resolveDeck(req.get("deck"), commander, hr, name);
            hostBanned = HouseRules.banned(commander ? "commander" : "constructed", hostDeck);
            // 0.3.3: the host's own "random precon" is drawn again when it holds a banned card, as a friend's is (0.3.2):
            // the suite's upnpListenerLimits hit Trade Secrets
            boolean randomDeck = req.has("deck") && req.get("deck").isJsonObject() && req.getAsJsonObject("deck").has("random");
            for (int tries = 0; tries < 12 && randomDeck && !houseRules && !hostBanned.isEmpty(); tries++) {
                hostDeck = app.resolveDeck(req.get("deck"), commander, hr, name);
                hostBanned = HouseRules.banned(commander ? "commander" : "constructed", hostDeck);
            }
        } catch (Exception e) {
            return error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
        if (!hostBanned.isEmpty() && !houseRules) return error(HouseRules.refusal("Your deck", hostBanned));
        Room r = room;
        boolean fresh = r == null || r.started || r.resume != null;   // fork: a room that continues a game is not changed
        if (!fresh && bool(req, "keepSeats", false)) plan = r.plan;   // fork: only the rules change; the seats are changed by /api/online/seats
        if (r != null && fresh) stopHosting("The host opened a new room.");
        if (fresh) {
            r = new Room();
            r.code = newCode();
        }
        r.commander = commander;
        // 2026-12-17: a change of the house rule asks every friend to ready up again (they see it before they do); turned
        // off, a friend's deck with banned cards must be picked again
        if (r.houseRules != houseRules) {
            for (Guest g : r.guests.values()) {
                g.ready = false;
                if (!houseRules && g.deck != null && !HouseRules.banned(commander ? "commander" : "constructed", g.deck).isEmpty()) {
                    g.deck = null; g.deckName = null; g.commander = null; g.legality = null; g.bannedNote = null; g.bracket = null;
                    if (g.lobby != null) g.lobby.sendJson(simple("deckError", "The host turned house rules off: your deck has banned cards, so pick a deck again."));
                } else if (g.lobby != null) {
                    g.lobby.sendJson(simple("notice", houseRules ? "The host turned on house rules: banned cards are allowed in this game. Ready up again if that is fine with you."
                            : "The host turned house rules off: banned cards are not allowed. Ready up again."));
                }
            }
        }
        r.houseRules = houseRules;
        r.hostBannedNote = hostBanned.isEmpty() ? null : HouseRules.warning(hostBanned);
        r.strict = bool(req, "strict", false);
        r.strongAi = bool(req, "strongAi", false);
        r.hostName = name;
        r.hostDeck = hostDeck;
        hostProxies(r);
        r.hostSpec = savedDeck(req.get("deck"));
        r.hostDeckName = hostDeck.getName();
        r.hostCommander = commanderNames(hostDeck);
        r.hostBracket = commander ? app.value.briefOf(hostDeck) : null;
        r.plan = plan;
        if (req.has("clock")) r.clock = clockMinutes(req);
        setBracket(r, !commander ? 0 : req.has("bracket") ? tableBracket(req) : r.bracket);
        // fork: friends beyond the new number of friend seats watch (latest first); they were thrown out of the room
        List<Guest> gs = new ArrayList<>(r.guests.values());
        for (int i = gs.size() - 1; i >= 0 && r.guests.size() > r.friendSlots(); i--) {
            Guest g = gs.get(i);
            r.guests.remove(g.id);
            toWatchers(r, g, "The host changed the table: there is no seat for you right now, so you watch.");
        }
        // a format change makes every friend's deck check stale
        for (Guest g : r.guests.values()) {
            if (g.deck != null && (commander != (g.deck.getCommanders() != null && !g.deck.getCommanders().isEmpty()))) {
                g.deck = null; g.deckName = null; g.commander = null; g.bracket = null; g.ready = false;
                if (g.lobby != null) g.lobby.sendJson(simple("deckError", "The host changed the format: pick your deck again."));
            }
        }
        return open(r, req, fresh);
    }

    /** The ways in: home network, game code, router, relay. */
    private JsonObject open(Room r, JsonObject req, boolean fresh) {
        boolean wantLan = bool(req, "lan", true);
        boolean wantNet = bool(req, "internet", false);   // R16 upnp: internet friends come in through the same listener
        String relayUrl = cleanRelay(req.has("relay") && !str(req, "relay").isBlank() ? str(req, "relay") : defaultRelay());
        boolean wantOnline = bool(req, "online", relayUrl != null) && relayUrl != null;
        room = r;
        if (fresh) measure(r);   // 0.7.0
        String again = str(req, "meetCode").toUpperCase(java.util.Locale.ROOT);   // 0.7.0: the last room again: friends keep their code
        if (fresh && r.meetCode == null && again.matches("([A-HJKMNP-TV-Z2-9]{4}-?){3}")) r.meetCode = again;
        Awake.start();   // fork: a sleeping host ends the game for everyone
        Platform.hold("host", true);
        // home-network listener (R16 upnp: also for internet friends: the router forwards them to it)
        if ((wantLan || wantNet) && r.listener == null) {
            try {
                r.listener = new LanListener(r);
                r.listener.start();
                r.lanError = null;
            } catch (Exception e) {
                r.listener = null;
                r.lanError = "Could not open port " + lanPort + " for your home network (" + (e.getMessage() == null ? e : e.getMessage())
                        + "). Is another Nenuco hosting?";
            }
        } else if (!wantLan && !wantNet && r.listener != null) {
            r.listener.stop();
            r.listener = null;
        }
        r.lan = wantLan;
        updateDiscovery(r);   // R22 p2p: answer "Games on your Wi-Fi" while the room is open for the home network
        setInternet(r, wantNet);
        try {   // fork: game codes: friends anywhere come in through the home-network listener (Meet.java, P2p.java)
            if (bool(req, "meet", false) && r.listener != null) meet("host", this, r.code, r.meetCode == null ? "" : r.meetCode);
            else meet("stopHost");
        } catch (IOException e) {
            System.err.println("Online: no game code: " + e.getMessage());
        }
        // relay
        if (wantOnline && (r.relay == null || !relayUrl.equals(r.relayUrl))) {
            if (r.relay != null) r.relay.close();
            r.relayUrl = relayUrl;
            r.relay = new RelayLink(r, relayUrl);
            r.relay.connect();
        } else if (!wantOnline && r.relay != null) {
            r.relay.close();
            r.relay = null;
            r.relayStatus = "off";
        }
        r.online = wantOnline;
        if (fresh) System.err.println("Online: hosting room " + r.code + (wantLan ? " (home network port " + lanPort + ")" : "") + (wantOnline ? " (online via relay)" : "")
                + (wantNet ? " (internet through the router)" : ""));
        broadcastLobby();
        return hostView();
    }

    static String commanderNames(Deck d) {
        if (d == null || d.getCommanders() == null || d.getCommanders().isEmpty()) return null;
        List<String> n = new ArrayList<>();
        d.getCommanders().forEach(c -> n.add(c.getName()));
        return String.join(" & ", n);
    }

    synchronized JsonObject stopHosting(String reason) {
        Room r = room;
        if (r == null) {
            JsonObject o = new JsonObject();
            o.addProperty("ok", true);
            o.addProperty("hosting", false);
            return o;
        }
        room = null;
        Awake.stop();   // fork
        Platform.hold("host", false);
        try { meet("stopHost"); } catch (IOException e) { /* no game codes in this build */ }
        List<Session> all;
        synchronized (r.sessions) { all = new ArrayList<>(r.sessions); }
        for (Session s : all) {
            if ("lobby".equals(s.kind)) s.sendJson(simple("closed", reason));
            s.conn.close(4001, "ended");
            s.onClose();
        }
        r.music.close();   // fork
        stopInternet(r);   // R16 upnp: the router stops forwarding the friends' port
        if (friends != null) { friends.roomOver(); syncTable(); }   // fork
        updateDiscovery(r);   // R22 p2p: (room is null now) no more answers to "Games on your Wi-Fi"
        if (r.listener != null) r.listener.stop();
        if (r.relay != null) r.relay.close();
        // a running game with these friends ends too (their seats would only wait and then concede)
        for (Guest g : r.guests.values()) {
            if (g.inGame && app.gameHasToken(g.token)) { app.stop(reason); break; }
        }
        System.err.println("Online: room " + r.code + " closed");
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("hosting", false);
        return o;
    }

    /** 0.7.0: {"seat":2,"do":"ai"|"remove"}: what the host chose at the table while the game waits for a friend to come back. */
    JsonObject away(JsonObject b) {
        int seat = b.has("seat") && b.get("seat").isJsonPrimitive() ? b.get("seat").getAsInt() : 0;
        if ("ai".equals(str(b, "do"))) {
            String why = app.standIn(seat);
            if (why != null) return error(why);
            JsonObject o = new JsonObject();
            o.addProperty("ok", true);
            return o;
        }
        Room r = room;
        String token = app.seatToken(seat);
        if (r != null && token != null) for (Map.Entry<String, Guest> e : r.guests.entrySet()) if (token.equals(e.getValue().token)) return kick(e.getKey());
        return error("No such player at the table.");
    }

    synchronized JsonObject kick(String id) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        Guest g = r.guests.get(id);
        if (g == null && r.watchers.containsKey(id)) return dismiss(r, r.watchers.get(id));   // fork
        if (g == null) return error("No such player in the room.");
        boolean playing = g.inGame && app.gameHasToken(g.token);
        // R15 live-friends (M4): a friend who stays connected but stops answering used to stall the game for good (the
        // 3-minute concede covers dropped connections only). The host may now remove a player mid-game: their seat
        // concedes, their table is told why, and their seat token never joins again.
        if (playing && !app.forfeitSeat(g.token, "The host removed you from the game.")) return error("Could not remove that player from the game; try again.");
        if (r.resume != null) {   // fork: the AI takes over that seat of the saved game
            int friend = new ArrayList<>(r.guests.keySet()).indexOf(id);
            for (int i = 0; i < r.plan.size(); i++) if (r.plan.get(i).kind.equals("friend") && friend-- == 0) r.plan.set(i, aiSeat(g.deckName));
            r.resume = withoutFriend(r.resume, "room", id);
        } else if (r.saving != null) {
            JsonObject o = new JsonObject();
            o.add("room", r.saving);
            r.saving = withoutFriend(o, "room", id).getAsJsonObject("room");
        }
        leaveSeat(r, g);
        r.looks.remove(id);
        g.inGame = false;
        g.decisionSince = 0;
        if (g.lobby != null) {
            g.lobby.sendJson(simple("kicked", playing ? "The host removed you from the game; your seat conceded." : "The host removed you from the room."));
            g.lobby.conn.close(1000, "removed");
        }
        if (playing) {
            List<Session> all;
            synchronized (r.sessions) { all = new ArrayList<>(r.sessions); }
            for (Session s : all) if (s.guest == g && "game".equals(s.kind)) s.conn.close(4001, "The host removed you from the game.");
            System.err.println("Online: the host removed " + g.name + " from the game in room " + r.code + " (the seat concedes)");
        }
        broadcastLobby();
        return hostView();
    }

    // ------------------------------------------------------------------ R16 upnp: internet friends through the router

    /** POST /api/online/internet {"on":true|false}: switch "Let friends join over the internet" while the room is open. */
    synchronized JsonObject internet(boolean on) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        if (on && r.listener == null) {
            try {
                r.listener = new LanListener(r);
                r.listener.start();
                r.lanError = null;
            } catch (Exception e) {
                r.listener = null;
                r.lanError = "Could not open port " + lanPort + " for your friends (" + (e.getMessage() == null ? e : e.getMessage()) + "). Is another Nenuco hosting?";
            }
        }
        // switching it off keeps the listener: friends who already joined stay connected (it still needs the room code)
        setInternet(r, on);
        updateDiscovery(r);   // R22 p2p
        return hostView();
    }

    // ------------------------------------------------------------------ R22 p2p: games on your Wi-Fi (LanDiscovery)

    /** Answers LAN discovery while this room is open and "Home network" is on (its listener is up); else stops answering. */
    private void updateDiscovery(Room r) {
        boolean want = room == r && r.lan && r.listener != null;
        if (want && r.discovery == null) {
            try {
                r.discovery = new LanDiscovery.Responder(() -> announce(r));
                r.discoveryError = null;
            } catch (IOException | RuntimeException e) {
                r.discoveryError = String.valueOf(e.getMessage() == null ? e : e.getMessage());
                System.err.println("Online: Wi-Fi discovery is off (UDP port " + LanDiscovery.port + ": " + r.discoveryError + "); friends type the invite instead");
            }
        } else if (!want && r.discovery != null) {
            r.discovery.close();
            r.discovery = null;
        }
    }

    /** The discovery answer for room r: its host's display name, the code, the friends' port, seats free. null = not open. */
    JsonObject announce(Room r) {
        synchronized (this) {
            if (room != r || !r.lan || r.listener == null) return null;
            JsonObject o = new JsonObject();
            o.addProperty("name", r.hostName);
            o.addProperty("code", r.code);
            o.addProperty("port", lanPort);
            if (!"0.0.0.0".equals(bind) && !"::".equals(bind)) o.addProperty("address", bind);
            o.addProperty("app", Release.current());
            o.addProperty("protocol", PROTOCOL);
            o.addProperty("format", r.commander ? "commander" : "constructed");
            o.addProperty("open", freeSeats(r));   // fork: an AI gives its seat to a friend
            o.addProperty("watch", true);          // fork: this host has room for spectators
            o.addProperty("started", r.started && anyInGame(r));
            return o;
        }
    }

    /** GET /api/online/discover: rooms answering on this network (not our own), {ok, games:[{name, code, invite...}]}. */
    JsonObject discover() {
        Room own = room;
        com.google.gson.JsonArray games = new com.google.gson.JsonArray();
        for (JsonObject g : LanDiscovery.browse(1200)) {
            if (own != null && own.code.equals(g.get("code").getAsString())) continue;
            JsonObject c = g.deepCopy();
            c.addProperty("compatible", c.get("protocol").getAsInt() == PROTOCOL);
            games.add(c);
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.add("games", games);
        return o;
    }

    /** On: ask the router (again, unless it is ready or asking now). Off: the router stops forwarding the port. */
    private void setInternet(Room r, boolean want) {
        if (want && (!r.internet || !("ready".equals(r.netStatus) || "opening".equals(r.netStatus)))) {
            stopInternet(r);
            r.internet = true;
            startInternet(r);
        } else if (!want && r.internet) {
            stopInternet(r);
            r.internet = false;
        }
    }

    private void startInternet(Room r) {
        int gen = ++r.netGen;
        r.netIp = null;
        r.netPort = 0;
        if (r.listener == null) { r.netStatus = "error"; return; }
        r.netStatus = "opening";
        Thread t = new Thread(() -> {
            Upnp.Result res;
            try {
                res = upnp.open(lanPort);
            } catch (RuntimeException e) {
                res = Upnp.Result.of("refused", e.toString());
            }
            Upnp.Mapping stale = null;
            synchronized (OnlineHost.this) {
                if (room == r && r.internet && r.netGen == gen) {
                    r.netStatus = res.outcome;
                    r.netIp = "ready".equals(res.outcome) ? res.externalIp : null;
                    r.netPort = res.externalPort;
                    r.netMapping = res.mapping;
                } else {
                    stale = res.mapping;   // the room closed or the switch went off meanwhile
                }
            }
            if (stale != null) upnp.close(stale);
            // the public address is not logged (logs go into bug reports); the host's screen shows it
            System.err.println("Internet: " + res.outcome + ("ready".equals(res.outcome) ? " (external port " + res.externalPort + ")" : "") + ": " + res.detail);
        }, "internet-port");
        t.setDaemon(true);
        t.start();
    }

    private void stopInternet(Room r) {
        r.netGen++;
        Upnp.Mapping m = r.netMapping;
        r.netMapping = null;
        r.netStatus = "off";
        r.netIp = null;
        r.netPort = 0;
        if (m != null) {
            Thread t = new Thread(() -> upnp.close(m), "internet-port-close");
            t.setDaemon(true);
            t.start();
        }
    }

    /** "home" for this house (private, loopback, link-local, Tailscale), else "internet" (a friend through the router). */
    static String viaFor(String ip) {
        if (ip == null || !Upnp.ipv4(ip)) return "home";
        return Upnp.shared(ip) || ip.startsWith("169.254.") ? "home" : "internet";
    }

    synchronized JsonObject hostChat(String text) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        JsonObject problem = write(r, "host", text, null);
        return problem == null ? hostView() : error(str(problem, "text"));
    }

    // ------------------------------------------------------------------ fork: the table's bracket

    private static int tableBracket(JsonObject req) {
        try { int b = req.get("bracket").getAsInt(); return b >= 2 && b <= 5 ? b : 0; } catch (RuntimeException e) { return 0; }
    }

    /** POST /api/online/bracket {"bracket":3} (0 = any). */
    /** 0.7.0: the host brings another deck, or an edited one. The answer is hostView, with "changed" = its name if it differs. */
    synchronized JsonObject hostDeck(JsonObject req) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        if (r.started || r.resume != null) return error("The game has started: change your deck before the next one.");
        Deck d;
        try {
            d = app.resolveDeck(req.get("deck"), r.commander, new Random(), r.hostName);
        } catch (Exception e) {
            return error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
        List<String> banned = HouseRules.banned(r.commander ? "commander" : "constructed", d);
        if (!banned.isEmpty() && !r.houseRules) return error(HouseRules.refusal("Your deck", banned));
        boolean same = d.getName().equals(r.hostDeckName) && SavedRoom.deck(d).equals(SavedRoom.deck(r.hostDeck));
        r.hostSpec = savedDeck(req.get("deck"));
        if (!same) {
            r.hostDeck = d;
            hostProxies(r);
            r.hostDeckName = d.getName();
            r.hostCommander = commanderNames(d);
            r.hostBannedNote = banned.isEmpty() ? null : HouseRules.warning(banned);
            r.hostBracket = r.commander ? app.value.briefOf(d) : null;
            broadcastLobby();
        }
        JsonObject o = hostView();
        if (!same) o.addProperty("changed", d.getName());
        return o;
    }

    private static JsonObject savedDeck(JsonElement spec) {
        if (!(spec instanceof JsonObject d)) return null;
        for (String k : new String[] {"file", "precon"}) if (!str(d, k).isEmpty()) { JsonObject o = new JsonObject(); o.addProperty(k, str(d, k)); return o; }
        return null;
    }

    private static int clockMinutes(JsonObject req) {
        try { return Math.max(0, Math.min(15, req.get("clock").getAsInt())); } catch (RuntimeException e) { return 0; }
    }

    /** 0.7.1: POST /api/online/clock {"clock":2}: minutes, 0 = off. Also while a game runs. */
    synchronized JsonObject hostClock(JsonObject req) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        r.clock = clockMinutes(req);
        if (r.started) app.turnClock(r.clock);
        broadcastLobby();
        return hostView();
    }

    synchronized JsonObject hostBracket(JsonObject req) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        if (r.commander) setBracket(r, tableBracket(req));
        broadcastLobby();
        return hostView();
    }

    /** A friend whose deck is above the new bracket has to say "ready" again; the others only see it change. */
    private void setBracket(Room r, int b) {
        if (r.bracket == b) return;
        r.bracket = b;
        for (Guest g : r.guests.values()) {
            boolean over = b > 0 && g.bracket != null && g.bracket.get("bracket").getAsInt() > b;
            if (over && !g.inGame) g.ready = false;
            if (g.lobby != null) g.lobby.sendJson(simple("notice", b == 0 ? "The host allows any bracket now."
                    : "The host set the table to Bracket " + b + (over ? ". Your deck looks stronger: pick another, or ready up again." : ".")));
        }
        if (b > 0) try { app.value.preconBrackets(false); } catch (IOException e) { /* asked again when the game starts */ }
    }

    /** The AI's random precon comes from the brackets closest to the table's. */
    private static JsonElement aiDeck(Room r, JsonElement spec) {
        JsonObject d = spec != null && spec.isJsonObject() ? spec.getAsJsonObject().deepCopy() : JsonParser.parseString("{\"random\":true}").getAsJsonObject();
        if (r.commander && r.bracket > 0 && d.has("random")) d.addProperty("bracket", r.bracket);
        return d;
    }

    /** POST /api/online/start {"force":false}: start the game. Friends not ready (or seats nobody took) get an AI. */
    synchronized JsonObject start(JsonObject req) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        if (r.started) {
            if (playing(r)) return error("The game is already running.");
            r.started = false;   // the last game ended: a new one from the same room
            for (Guest g : r.everyone()) { g.inGame = false; g.seat = 0; }
        }
        boolean force = bool(req, "force", false);
        if (r.resume != null) return resumeStart(r, force);   // fork
        List<Guest> ready = new ArrayList<>(), waiting = new ArrayList<>();
        for (Guest g : r.guests.values()) (g.ready && g.deck != null && g.lobby != null ? ready : waiting).add(g);
        if (!waiting.isEmpty() && !force) {
            List<String> n = new ArrayList<>();
            waiting.forEach(g -> n.add(g.name));
            JsonObject o = error(String.join(", ", n) + (n.size() == 1 ? " is" : " are") + " not ready yet.");
            o.addProperty("notReady", true);
            return o;
        }
        List<String> names = new ArrayList<>(), tokens = new ArrayList<>();
        List<Deck> decks = new ArrayList<>();
        names.add(r.hostName);
        decks.add(r.hostDeck);
        tokens.add(null);
        int fi = 0, ai = 0;
        Random random = new Random();
        List<Guest> playing = new ArrayList<>();
        java.util.Set<String> taken = new java.util.HashSet<>();   // fork: two AIs never bring the same precon
        try {
            for (SeatPlan p : r.plan) {
                if (p.kind.equals("friend") && fi < ready.size()) {
                    Guest g = ready.get(fi++);
                    names.add(unique(g.name, names));
                    decks.add(g.deck);
                    tokens.add(g.token);
                    g.seat = names.size();
                    playing.add(g);
                } else {
                    String n = unique(AI_NAMES[ai++ % AI_NAMES.length], names);
                    names.add(n);
                    decks.add(app.resolveDeck(aiDeck(r, p.deck), r.commander, random, n, taken));
                    tokens.add(null);
                }
            }
        } catch (Exception e) {
            return error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
        // 2026-12-17: the banned list once more for every person's deck (the flag may have changed since a deck was sent)
        if (!r.houseRules) {
            String fmt = r.commander ? "commander" : "constructed";
            List<String> hb = HouseRules.banned(fmt, r.hostDeck);
            if (!hb.isEmpty()) return error(HouseRules.refusal("Your deck", hb));
            for (Guest g : playing) {
                List<String> gb = HouseRules.banned(fmt, g.deck);
                if (!gb.isEmpty()) return error(HouseRules.refusal(g.name + "'s deck", gb));
            }
        }
        int aiThink = r.strongAi ? 3 : 2;
        r.saving = roomJson(r, names, decks, tokens);   // fork: saved every turn
        JsonObject out = app.startOnline(names, decks, tokens, r.commander, r.strongAi, aiThink, r.houseRules,
                saved().saves(() -> r.saving, null), whenOver(r));
        if (!out.has("ok") || !out.get("ok").getAsBoolean()) return out;
        r.started = true;
        for (Guest g : playing) {
            g.inGame = true;
            sendStart(g);
        }
        for (Guest g : waiting) {
            if (g.lobby != null) g.lobby.sendJson(simple("notice", "The game started without you (you were not ready). You can watch it, or wait for the next one."));
        }
        for (Guest g : r.watchers.values()) letWatch(r, g);
        return running(r, out, "started a game: " + names);
    }

    /** fork: the game is gone: the room is open again. Nobody is taken along: everyone says once more that they are ready. */
    private Runnable whenOver(Room r) {
        int n = ++r.games;
        return () -> {
            synchronized (this) {
                if (room != r || r.games != n || r.resume != null) return;
                r.started = false;
                JsonObject result = forHistory(app.friendsResult(), r.commander);
                for (Guest g : new ArrayList<>(r.guests.values())) {
                    if (result != null && g.inGame && g.seat > 0 && g.lobby != null) {
                        result.addProperty("you", g.seat);
                        g.lobby.sendJson(result);
                    }
                    g.inGame = g.ready = false;
                    g.seat = 0;
                    g.decisionSince = 0;
                    if (g.left) { leaveSeat(r, g); r.looks.remove(g.id); }
                }
                for (Guest g : new ArrayList<>(r.watchers.values())) {   // fork
                    g.inGame = false;
                    if (g.left) { r.watchers.remove(g.id); r.looks.remove(g.id); }
                }
                broadcastLobby();
            }
        };
    }

    /** 0.7.1: the game that just ended, for each friend's own list of games: {"type":"result","you":<seat>,"result":{...}}. */
    private static JsonObject forHistory(JsonObject result, boolean commander) {
        if (result == null || !result.has("table")) return null;
        JsonObject r = new JsonObject();
        for (String k : ValuePack.HISTORY) if (result.has(k)) r.add(k, result.get(k));
        JsonObject o = new JsonObject();
        o.addProperty("type", "result");
        if (!r.has("format")) r.addProperty("format", commander ? "commander" : "constructed");
        o.add("result", r);
        return o;
    }

    private JsonObject running(Room r, JsonObject out, String what) {
        app.turnClock(r.clock);
        app.hostPlays(r.hostSpec);
        System.err.println("Online: room " + r.code + " " + what);
        broadcastLobby();
        JsonObject view = hostView();
        view.addProperty("ws", out.get("ws").getAsString());
        view.add("players", out.get("players"));
        return view;
    }

    // ------------------------------------------------------------------ fork: continue a game after the app closed (SavedRoom)

    private SavedRoom saved;
    private synchronized SavedRoom saved() {
        if (saved == null) saved = new SavedRoom(app.value.dataFile("friends-game.json"));
        return saved;
    }

    /** Everything a room needs to open again with the same friends in the same seats. */
    private JsonObject roomJson(Room r, List<String> names, List<Deck> decks, List<String> tokens) {
        JsonObject o = new JsonObject();
        o.addProperty("code", r.code);
        try { if (meet("hostState") instanceof JsonObject m) o.addProperty("meet", str(m, "code")); } catch (IOException e) { /* no game codes */ }
        o.addProperty("commander", r.commander);
        o.addProperty("strict", r.strict);
        o.addProperty("strongAi", r.strongAi);
        o.addProperty("houseRules", r.houseRules);
        o.addProperty("bracket", r.bracket);
        o.addProperty("clock", r.clock);
        if (r.hostSpec != null) o.add("hostSpec", r.hostSpec);
        JsonArray seats = new JsonArray();
        for (int i = 0; i < names.size(); i++) {
            JsonObject s = new JsonObject();
            s.addProperty("name", names.get(i));
            s.add("deck", SavedRoom.deck(decks.get(i)));
            for (Guest g : r.guests.values()) {
                if (!g.token.equals(tokens.get(i))) continue;
                JsonObject f = new JsonObject();
                f.addProperty("id", g.id);
                f.addProperty("key", g.key);
                f.addProperty("token", g.token);
                f.addProperty("name", g.name);
                s.add("friend", f);
            }
            seats.add(s);
        }
        o.add("seats", seats);
        return o;
    }

    private static JsonObject withoutFriend(JsonObject o, String key, String id) {
        JsonObject c = o.deepCopy();
        for (JsonElement s : c.getAsJsonObject(key).getAsJsonArray("seats"))
            if (s.getAsJsonObject().has("friend") && id.equals(str(s.getAsJsonObject().getAsJsonObject("friend"), "id"))) s.getAsJsonObject().remove("friend");
        return c;
    }

    /** GET /api/online/saved: {"ok":true,"saved":null | {"turn","savedAt","players":[{"name","kind":"you|friend|ai","out"}]}}. */
    synchronized JsonObject savedInfo() {
        JsonObject o = new JsonObject(), file = room == null ? saved().load() : null;   // hosting: nothing to offer
        o.addProperty("ok", true);
        if (file == null) { o.add("saved", com.google.gson.JsonNull.INSTANCE); return o; }
        o.add("saved", resumeJson(file));
        return o;
    }

    private static JsonObject resumeJson(JsonObject file) {
        JsonObject s = new JsonObject(), game = file.getAsJsonObject("game");
        s.addProperty("turn", game.get("turn").getAsInt());
        s.addProperty("savedAt", file.get("savedAt").getAsLong());
        JsonArray players = new JsonArray(), seats = file.getAsJsonObject("room").getAsJsonArray("seats");
        for (int i = 0; i < seats.size(); i++) {
            JsonObject p = new JsonObject();
            p.addProperty("name", str(seats.get(i).getAsJsonObject(), "name"));
            p.addProperty("kind", i == 0 ? "you" : seats.get(i).getAsJsonObject().has("friend") ? "friend" : "ai");
            if (game.getAsJsonArray("players").get(i).getAsJsonObject().has("out")) p.addProperty("out", true);
            players.add(p);
        }
        s.add("players", players);
        return s;
    }

    /** POST /api/online/saved: forget it. */
    private synchronized JsonObject forgetSaved() {
        if (room != null) return error("Close your room first.");
        saved().forget();
        return savedInfo();
    }

    /** POST /api/online/resume {"lan","meet","internet","online","relay"}: open the room of the saved game again. */
    synchronized JsonObject resume(JsonObject req) {
        if (!LiveGame.forgeReady()) return error("The card database is still loading; try again in a few seconds.");
        if (room != null) return error("Close your room first.");
        JsonObject file = saved().load();
        if (file == null) return error("There is no game to continue.");
        Room r = new Room();
        try {
            JsonObject s = file.getAsJsonObject("room");
            r.code = str(s, "code");
            r.meetCode = str(s, "meet");
            r.commander = bool(s, "commander", true);
            r.strict = bool(s, "strict", false);
            r.strongAi = bool(s, "strongAi", false);
            r.houseRules = bool(s, "houseRules", false);
            r.bracket = s.get("bracket").getAsInt();
            r.clock = clockMinutes(s);
            r.hostSpec = savedDeck(s.get("hostSpec"));
            JsonArray seats = s.getAsJsonArray("seats");
            for (int i = 0; i < seats.size(); i++) {
                JsonObject seat = seats.get(i).getAsJsonObject();
                Deck d = SavedRoom.deck(seat.getAsJsonObject("deck"));
                if (i == 0) {
                    r.hostName = str(seat, "name");
                    r.hostDeck = d;
                    hostProxies(r);
                    r.hostDeckName = d.getName();
                    r.hostCommander = commanderNames(d);
                    r.hostBracket = r.commander ? app.value.briefOf(d) : null;
                } else if (seat.has("friend")) {
                    Guest g = new Guest(seat.getAsJsonObject("friend"));
                    g.deck = d;
                    g.deckName = d.getName();
                    g.commander = commanderNames(d);
                    g.bracket = r.commander ? app.value.briefOf(d) : null;
                    r.guests.put(g.id, g);
                    r.plan.add(new SeatPlan("friend", null));
                } else r.plan.add(aiSeat(d.getName()));
            }
        } catch (RuntimeException e) {
            System.err.println("[save] the saved room can't be opened: " + e);
            return error("This saved game can't be opened any more.");
        }
        r.resume = file;
        return open(r, req, true);
    }

    private static SeatPlan aiSeat(String deckName) {
        JsonObject d = new JsonObject();
        d.addProperty("precon", deckName);
        return new SeatPlan("ai", d);
    }

    /** The seats are the saved ones; a friend who is not back is played by the AI (force). */
    private JsonObject resumeStart(Room r, boolean force) {
        JsonArray seats = r.resume.getAsJsonObject("room").getAsJsonArray("seats");
        JsonArray players = r.resume.getAsJsonObject("game").getAsJsonArray("players");
        List<String> names = new ArrayList<>(), tokens = new ArrayList<>(), away = new ArrayList<>();
        List<Deck> decks = new ArrayList<>();
        List<Guest> playing = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++) {
            JsonObject seat = seats.get(i).getAsJsonObject();
            Guest g = seat.has("friend") ? r.guests.get(str(seat.getAsJsonObject("friend"), "id")) : null;
            names.add(str(seat, "name"));
            decks.add(SavedRoom.deck(seat.getAsJsonObject("deck")));
            boolean here = g != null && g.lobby != null;
            tokens.add(here ? g.token : null);
            if (here) { g.seat = i + 1; playing.add(g); }
            else if (g != null && !players.get(i).getAsJsonObject().has("out")) away.add(g.name);
        }
        if (!away.isEmpty() && !force) {
            JsonObject o = error(String.join(", ", away) + (away.size() == 1 ? " is" : " are") + " not back yet.");
            o.addProperty("notReady", true);
            return o;
        }
        r.saving = r.resume.getAsJsonObject("room");   // the friends keep their seats, also one the AI plays for now
        JsonObject out = app.startOnline(names, decks, tokens, r.commander, r.strongAi, r.strongAi ? 3 : 2, r.houseRules,
                saved().saves(() -> r.saving, r.resume.getAsJsonObject("game")), whenOver(r));
        if (!bool(out, "ok", false)) return out;
        r.resume = null;
        r.started = true;
        for (Guest g : playing) { g.inGame = true; sendStart(g); }
        for (Guest g : r.watchers.values()) letWatch(r, g);
        return running(r, out, "continues a game: " + names);
    }

    private void sendStart(Guest g) {
        if (g.lobby == null) return;
        JsonObject s = new JsonObject();
        s.addProperty("type", "start");
        s.addProperty("seat", g.seat);
        s.addProperty("name", g.name);
        s.addProperty("token", g.token);
        if (g.watch) s.addProperty("watch", true);
        g.lobby.sendJson(s);
    }

    // ------------------------------------------------------------------ fork: seats while the room is open, and spectators

    /** The room's game runs: also one that only AIs and spectators are left in. */
    private boolean playing(Room r) { return r.started && app.watchKey() != null; }

    /** Seats a friend can have now: the empty ones, and the AIs'. */
    private static int freeSeats(Room r) { return r.resume != null ? 0 : Math.max(0, r.plan.size() - r.guests.size()); }

    /** Which entry of the plan this friend sits at: friends fill the friends' seats in order. */
    private static int planOf(Room r, Guest g) {
        int n = new ArrayList<>(r.guests.values()).indexOf(g);
        for (int i = 0; n >= 0 && i < r.plan.size(); i++) if (r.plan.get(i).friend() && n-- == 0) return i;
        return -1;
    }

    /** A friend gives their seat up. One that was an AI's is the AI's again; any other stays free. */
    private static void leaveSeat(Room r, Guest g) {
        int i = r.resume == null ? planOf(r, g) : -1;
        r.guests.remove(g.id);
        if (i >= 0 && r.plan.get(i).lent) r.plan.set(i, new SeatPlan("ai", r.plan.get(i).deck));
    }

    /** A friend sits down: on a free seat, else in the place of the last AI. False = every seat has a person. */
    private static boolean takeSeat(Room r, Guest g) {
        if (freeSeats(r) == 0) return false;
        g.watch = g.ready = false;
        if (r.guests.size() < r.friendSlots()) { r.guests.put(g.id, g); return true; }
        int at = r.plan.size() - 1, before = 0;
        while (r.plan.get(at).friend()) at--;
        for (int i = 0; i < at; i++) if (r.plan.get(i).friend()) before++;
        r.plan.set(at, new SeatPlan("friend", r.plan.get(at).deck, true));
        List<Guest> order = new ArrayList<>(r.guests.values());   // nobody else changes places
        order.add(before, g);
        r.guests.clear();
        for (Guest x : order) r.guests.put(x.id, x);
        return true;
    }

    private void toWatchers(Room r, Guest g, String why) {
        g.watch = true;
        g.ready = false;
        g.seat = 0;
        r.watchers.put(g.id, g);
        if (g.lobby != null && why != null) g.lobby.sendJson(simple("notice", why));
    }

    /** The game runs: this spectator's page opens the table. */
    private void letWatch(Room r, Guest g) {
        if (!playing(r) || g.lobby == null) return;
        if (!g.canWatch) { g.lobby.sendJson(simple("notice", "Update Nenuco to watch the game.")); return; }
        g.inGame = true;
        sendStart(g);
    }

    /** Room for one more spectator? Those whose connection is long gone make place. */
    private boolean roomToWatch(Room r) {
        for (Guest x : new ArrayList<>(r.watchers.values())) if (r.watchers.size() >= MAX_WATCHERS && x.lobby == null) { r.watchers.remove(x.id); r.looks.remove(x.id); }
        return r.watchers.size() < MAX_WATCHERS;
    }

    /** The host shows a spectator out. */
    private JsonObject dismiss(Room r, Guest g) {
        r.watchers.remove(g.id);
        r.looks.remove(g.id);
        if (g.lobby != null) { g.lobby.sendJson(simple("kicked", "The host removed you from the room.")); g.lobby.conn.close(1000, "removed"); }
        closeTables(r, g, "The host removed you from the room.");
        broadcastLobby();
        return hostView();
    }

    private void closeTables(Room r, Guest g, String why) {
        List<Session> all;
        synchronized (r.sessions) { all = new ArrayList<>(r.sessions); }
        for (Session s : all) if (s.guest == g && "game".equals(s.kind)) {
            JsonObject over = simple("ended", "");
            over.addProperty("reason", why);
            s.sendJson(over);
            s.conn.close(4001, "ended");
        }
    }

    /**
     * POST /api/online/seats: {"op":"add","kind":"ai"|"friend","deck":{..}?} | {"op":"remove","seat":3} | {"op":"set","seat":3,
     * "kind":"ai"|"friend","deck":{..}?}. Seats are numbered as in hostView (2...). A friend who sits there is not moved: see
     * /api/online/watch and /api/online/kick.
     */
    synchronized JsonObject hostSeats(JsonObject req) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        if (playing(r)) return error("The game is running: change the seats before the next one.");
        if (r.resume != null) return error("This room continues a saved game: its seats stay as they were.");
        String op = str(req, "op"), kind = "friend".equals(str(req, "kind")) ? "friend" : "ai";
        JsonElement deck = req.has("deck") && req.get("deck").isJsonObject() ? req.get("deck") : null;
        if (op.equals("add")) {
            if (r.plan.size() + 1 >= MAX_SEATS) return error("At most " + MAX_SEATS + " players in a game.");
            r.plan.add(new SeatPlan(kind, deck));
        } else {
            int i;
            try { i = req.get("seat").getAsInt() - 2; } catch (RuntimeException e) { i = -1; }
            if (i < 0 || i >= r.plan.size()) return error("There is no such seat.");
            int friendsBefore = 0;
            for (int k = 0; k < i; k++) if (r.plan.get(k).friend()) friendsBefore++;
            if (r.plan.get(i).friend() && friendsBefore < r.guests.size()) return error("Somebody sits there. Let them watch or remove them first.");
            if (op.equals("remove")) {
                if (r.plan.size() < 2) return error("A game needs at least two players.");
                r.plan.remove(i);
            } else if (op.equals("set")) {
                r.plan.set(i, new SeatPlan(kind, deck != null ? deck : r.plan.get(i).deck));
            } else return error("Unknown request.");
        }
        broadcastLobby();
        return hostView();
    }

    /** POST /api/online/watch {"id":..,"watch":true|false}: the host moves a friend from their seat to the spectators, or back. */
    synchronized JsonObject hostMoves(JsonObject req) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        Guest g = r.guests.containsKey(str(req, "id")) ? r.guests.get(str(req, "id")) : r.watchers.get(str(req, "id"));
        if (g == null) return error("No such player in the room.");
        String problem = move(r, g, bool(req, "watch", true), true);
        return problem == null ? hostView() : error(problem);
    }

    /** From a seat to watching, or back. Null = done, else why not. Hold the lock. */
    private String move(Room r, Guest g, boolean watch, boolean byHost) {
        if (watch == g.watch) return null;
        if (r.resume != null) return "This room continues a saved game: its seats stay as they were.";
        boolean now = playing(r);
        if (watch) {
            if (g.inGame && now) return byHost ? g.name + " is in the game." : "You are in the game.";
            if (!roomToWatch(r)) return "There are already " + MAX_WATCHERS + " spectators.";
            leaveSeat(r, g);
            toWatchers(r, g, byHost ? "The host moved you to the spectators." : null);
            if (now) letWatch(r, g);
        } else {
            if (now) return byHost ? "The game is running: change the seats before the next one." : "The game is running. You can take a seat when it is over.";
            if (freeSeats(r) == 0) return byHost ? "Every seat is taken by a player. Add a seat first." : "Every seat is taken by a player. The host can add one.";
            r.watchers.remove(g.id);
            takeSeat(r, g);
            if (byHost && g.lobby != null) g.lobby.sendJson(simple("notice", "The host gave you a seat: pick your deck."));
        }
        broadcastLobby();
        return null;
    }

    private JsonArray watchersJson(Room r, Guest viewer, boolean forHost) {
        JsonArray a = new JsonArray();
        for (Guest g : r.watchers.values()) {
            if (g.lobby == null) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", g.name);
            if (g == viewer) o.addProperty("you", true);
            if (forHost) o.addProperty("id", g.id);
            if (g.inGame) o.addProperty("inGame", true);
            if (g.ms >= 0) o.addProperty("ms", g.ms);
            a.add(o);
        }
        return a;
    }

    private static String unique(String name, List<String> taken) {
        String n = name;
        for (int i = 2; taken.contains(n); i++) n = name + " (" + i + ")";
        return n;
    }

    // ------------------------------------------------------------------ lobby views

    /** What the host's own screen shows (GET /api/online/lobby): everything but the friends' secrets. */
    synchronized JsonObject hostView() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        Room r = room;
        o.addProperty("hosting", r != null);
        if (r == null) return o;
        o.addProperty("code", r.code);
        try { if (meet("hostState") instanceof JsonObject m) o.add("meet", m); } catch (IOException e) { /* no game codes */ }
        o.addProperty("format", r.commander ? "commander" : "constructed");
        o.addProperty("strict", r.strict);
        o.addProperty("houseRules", r.houseRules);   // 2026-12-17
        o.addProperty("clock", r.clock);
        o.addProperty("bracket", r.bracket);   // fork
        if (r.resume != null) o.add("resume", resumeJson(r.resume));   // fork
        o.addProperty("started", r.started && (anyInGame(r) || playing(r)));
        JsonObject lan = new JsonObject();
        lan.addProperty("enabled", r.lan);
        lan.addProperty("listening", r.listener != null);
        lan.addProperty("port", lanPort);
        if (r.lanError != null) lan.addProperty("error", r.lanError);
        lan.addProperty("discovery", r.discovery != null ? "on" : r.discoveryError != null ? "error" : "off");   // R22 p2p
        JsonArray addrs = new JsonArray();
        List<String> list = "0.0.0.0".equals(bind) || "::".equals(bind) ? lanAddresses() : List.of(bind);
        for (String a : list) addrs.add(a + ":" + lanPort);
        lan.add("addresses", addrs);
        if (!list.isEmpty()) {
            lan.addProperty("invite", list.get(0) + ":" + lanPort + "/" + r.code);
            lan.addProperty("link", "http://" + list.get(0) + ":" + lanPort + "/r/" + r.code);
        }
        o.add("lan", lan);
        JsonObject on = new JsonObject();
        on.addProperty("enabled", r.online);
        on.addProperty("status", r.online ? r.relayStatus : "off");
        if (r.relayUrl != null) on.addProperty("relay", r.relayUrl);
        if (r.relayError != null) on.addProperty("error", r.relayError);
        if (r.online && "ready".equals(r.relayStatus)) on.addProperty("code", r.code);
        o.add("online", on);
        // R16 upnp: the internet invite (address:port/CODE), or why there is none
        JsonObject net = new JsonObject();
        net.addProperty("enabled", r.internet);
        net.addProperty("status", r.internet ? r.netStatus : "off");
        net.addProperty("port", lanPort);
        if (r.internet && "ready".equals(r.netStatus) && r.netIp != null) {
            String a = r.netIp + ":" + r.netPort;
            net.addProperty("address", a);
            net.addProperty("invite", a + "/" + r.code);
            net.addProperty("link", "http://" + a + "/r/" + r.code);
        }
        if (r.internet && "error".equals(r.netStatus)) net.addProperty("error", r.lanError != null ? r.lanError : "The friends' port is not open.");
        o.add("internet", net);
        o.add("seats", seatsJson(r, null, true));
        o.add("watchers", watchersJson(r, null, true));   // fork
        o.addProperty("maxSeats", MAX_SEATS);
        if (r.strangers) o.addProperty("strangers", true);
        if (r.open) o.addProperty("anyone", true);   // fork: on the list of open tables
        o.add("chat", chatJson(r, "host"));
        return o;
    }

    private boolean anyInGame(Room r) {
        for (Guest g : r.guests.values()) if (g.inGame && app.gameHasToken(g.token)) return true;
        return playing(r);   // fork: also when only AIs and spectators are left
    }

    /** The table of seats: host, friends (joined or open), AI. hostView adds deck problems for the host. */
    private JsonArray seatsJson(Room r, Guest viewer, boolean forHost) {
        JsonArray a = new JsonArray();
        JsonObject h = new JsonObject();
        h.addProperty("seat", 1);
        h.addProperty("kind", "host");
        h.addProperty("name", r.hostName);
        h.addProperty("deck", r.hostDeckName);
        if (r.hostCommander != null) h.addProperty("commander", r.hostCommander);
        if (r.hostBannedNote != null) h.addProperty("banned", r.hostBannedNote);   // 2026-12-17
        if (r.hostBracket != null) h.add("bracket", r.hostBracket);   // fork
        h.addProperty("ready", true);
        a.add(h);
        List<Guest> gs = new ArrayList<>(r.guests.values());
        int gi = 0, n = 2, ai = 0;
        for (SeatPlan p : r.plan) {
            JsonObject s = new JsonObject();
            s.addProperty("seat", n++);
            if (p.kind.equals("friend")) {
                if (gi < gs.size()) {
                    Guest g = gs.get(gi++);
                    s.addProperty("kind", "friend");
                    s.addProperty("name", g.name);
                    if (g.deckName != null) s.addProperty("deck", g.deckName);
                    if (g.commander != null) s.addProperty("commander", g.commander);
                    s.addProperty("ready", g.ready);
                    s.addProperty("connected", g.lobby != null);
                    s.addProperty("via", g.via);
                    if (g.ms >= 0 && g.lobby != null) s.addProperty("ms", g.ms);   // 0.7.0
                    if (g.legality != null) s.addProperty("legality", g.legality);
                    if (g.bannedNote != null) s.addProperty("banned", g.bannedNote);   // 2026-12-17
                    if (g.bracket != null) s.add("bracket", g.bracket);   // fork
                    if (viewer == g) s.addProperty("you", true);
                    if (forHost) s.addProperty("id", g.id);
                    if (g.inGame) s.addProperty("inGame", true);
                    // R15 live-friends: how long the game has waited for this friend (M4), and their app version (M3)
                    long since = g.decisionSince;
                    if (forHost && g.inGame && since > 0) s.addProperty("deciding", Math.max(0, (System.currentTimeMillis() - since) / 1000));
                    if (forHost && !g.app.isEmpty()) s.addProperty("app", g.app);
                } else {
                    s.addProperty("kind", "open");
                }
            } else {
                s.addProperty("kind", "ai");
                s.addProperty("name", AI_NAMES[ai++ % AI_NAMES.length]);
                JsonElement d = p.deck;
                s.addProperty("deck", d != null && d.isJsonObject() && d.getAsJsonObject().has("precon")
                        ? d.getAsJsonObject().get("precon").getAsString() : r.bracket > 0 ? "Random precon near Bracket " + r.bracket : "Random precon");
            }
            a.add(s);
        }
        return a;
    }

    /** What was said, as this person ("host" or a guest's id) may read it: everything written to everybody, and their own whispers. */
    private JsonArray chatJson(Room r, String who) {
        JsonArray a = new JsonArray();
        synchronized (r.chat) { for (Said c : r.chat) if (c.reads(who)) a.add(c.as(who)); }
        return a;
    }

    private JsonObject lobbyFor(Room r, Guest g) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "lobby");
        o.addProperty("room", r.code);
        o.addProperty("format", r.commander ? "commander" : "constructed");
        o.addProperty("strict", r.strict);
        o.addProperty("houseRules", r.houseRules);   // 2026-12-17: every friend sees it before they ready up
        o.addProperty("clock", r.clock);             // 0.7.1
        o.addProperty("bracket", r.bracket);         // fork: the table's bracket (0 = any)
        if (r.resume != null) o.addProperty("resumeTurn", r.resume.getAsJsonObject("game").get("turn").getAsInt());   // fork
        o.addProperty("host", r.hostName);
        o.addProperty("you", g.id);
        o.addProperty("name", g.name);
        o.addProperty("key", g.key);
        o.addProperty("started", r.started && g.inGame);
        o.addProperty("protocol", PROTOCOL);          // R15 live-friends (M3)
        o.addProperty("app", Release.current());
        o.add("seats", seatsJson(r, g, false));
        o.add("watchers", watchersJson(r, g, false));   // fork: a host that sends this list can have spectators
        if (g.watch) { o.addProperty("watching", true); o.addProperty("canSit", freeSeats(r) > 0 && !playing(r)); }
        if (playing(r)) o.addProperty("playing", true);
        o.add("chat", chatJson(r, g.id));
        o.add("music", r.music.view(listener(g)));   // fork: older friends ignore it
        o.addProperty("looks", r.looks.tag(g.id));   // fork: which of this friend's looks the host has ("" = none yet)
        o.addProperty("faces", true);   // fork: this host takes profile pictures
        o.addProperty("proxies", true);   // fork: and proxies
        return o;
    }

    // ------------------------------------------------------------------ fork: music together (Music.java)

    private static Music.Who listener(Guest g) { return new Music.Who(g.id, g.name, false); }

    private void broadcastMusic(Room r) {
        synchronized (this) {
            if (room != r) return;
            for (Guest g : r.everyone()) if (g.lobby != null) g.lobby.sendJson(r.music.view(listener(g)));
        }
    }

    /** The host's own page asks for this every 2 seconds. */
    private JsonObject musicView(String problem) {
        Room r = room;
        JsonObject o = new JsonObject();
        o.addProperty("ok", problem == null);
        if (problem != null) o.addProperty("error", problem);
        o.addProperty("hosting", r != null);
        if (r != null) {
            o.add("music", r.music.view(new Music.Who("host", r.hostName, true)));
            o.addProperty("looks", r.looks.rev());
            o.addProperty("look", r.looks.tag("host"));
        }
        return o;
    }

    private JsonObject hostMusic(JsonObject req) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        return musicView(r.music.apply(new Music.Who("host", r.hostName, true), req));
    }

    // ------------------------------------------------------------------ fork: sleeves, playmats and foils (Looks.java)

    /** Part of a player's look came in: when it is complete, everybody else gets it. */
    private String look(Room r, String id, String name, JsonObject msg) {
        String kind;
        try { kind = r.looks.apply(id, name, msg); } catch (IllegalArgumentException e) { return e.getMessage(); }
        if (kind == null) return null;
        List<JsonObject> out = r.looks.messages(id, kind);
        synchronized (this) {
            for (Guest g : r.everyone()) if (g.lobby != null && !g.id.equals(id)) for (JsonObject o : out) g.lobby.sendJson(o);
        }
        return null;
    }

    /** fork: the host's own pictures for the cards of their deck, to everybody in the room. */
    private void hostProxies(Room r) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        if (r.hostDeck != null) for (var section : r.hostDeck) for (var e : section.getValue()) names.add(e.getKey().getName());
        if (!r.looks.proxies("host", r.hostName, app.proxies.used(names))) return;
        JsonObject none = new JsonObject();
        none.addProperty("type", "look");
        none.addProperty("who", r.hostName);
        none.addProperty("kind", "proxy");
        none.addProperty("card", "");
        for (Guest g : r.everyone()) if (g.lobby != null) {
            g.lobby.sendJson(none);
            for (JsonObject o : r.looks.messages("host", null)) if ("proxy".equals(str(o, "kind"))) g.lobby.sendJson(o);
        }
    }
    /** They changed one. */
    synchronized void proxiesChanged() { Room r = room; if (r != null) hostProxies(r); }

    /** Everybody's look, for the host's own page. */
    JsonObject hostLooks() { return hostLooks(0); }
    private static long since(String s) { return s.matches("\\d{1,18}") ? Long.parseLong(s) : 0; }
    JsonObject hostLooks(long since) {
        Room r = room;
        return r == null ? error("You are not hosting a room.") : r.looks.view("host", since);
    }

    private JsonObject hostLook(JsonObject msg) {
        Room r = room;
        if (r == null) return error("You are not hosting a room.");
        String problem = look(r, "host", r.hostName, msg);
        if (problem != null) return error(problem);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        return o;
    }

    private void broadcastLobby() {
        Room r = room;
        if (r == null) return;
        syncTable();   // fork: the open list hears it too
        for (Guest g : r.everyone()) if (g.lobby != null) g.lobby.sendJson(lobbyFor(r, g));
    }

    /**
     * One chat message. by, to: "host", a guest's id, or null for by an AI (TableTalk), to everybody. A whisper (to != null) is
     * only ever sent to these two: not to the spectators, not to the host's page, not in anybody else's log.
     */
    record Said(JsonObject message, String by, String to, boolean whisper) {
        boolean reads(String who) { return !whisper || who.equals(by) || who.equals(to); }
        JsonObject as(String who) {
            if (!who.equals(by)) return message;
            JsonObject m = message.deepCopy();
            m.addProperty("mine", true);
            return m;
        }
    }

    static String cleanChat(String text) {
        String t = text == null ? "" : text.replaceAll("[\\p{Cntrl}\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]", " ").trim();
        return t.length() > MAX_CHAT ? t.substring(0, MAX_CHAT) : t;
    }

    static JsonObject chatMessage(String from, String text, String to, boolean ai) {
        JsonObject c = new JsonObject();
        c.addProperty("type", "chat");
        c.addProperty("from", from);
        c.addProperty("text", text);
        if (to != null) c.addProperty("to", to);   // a whisper: who reads it
        if (ai) c.addProperty("ai", true);
        c.addProperty("at", System.currentTimeMillis());
        return c;
    }

    private void pass(Room r, Said c) {
        synchronized (r.chat) {
            r.chat.addLast(c);
            while (r.chat.size() > 40) r.chat.removeFirst();
        }
        List<Session> all;
        synchronized (r.sessions) { all = new ArrayList<>(r.sessions); }
        for (Session s : all) if (s.kind != null && s.guest != null && c.reads(s.guest.id)) s.sendJson(c.as(s.guest.id));   // lobby pages and friends' tables
        if (c.reads("host")) app.tellHostTable(c.as("host"));
    }

    /** Who can be spoken to: "host" and the guests' ids -> the name they have in the running game, or in the room. Any thread. */
    private Map<String, String> present(Room r) {
        boolean on = playing(r);
        for (int i = 0; ; i++) try {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("host", r.hostName);
            for (Guest g : on ? new ArrayList<>(r.guests.values()) : r.everyone()) {
                String n = on && g.inGame && g.seat > 0 ? app.nameAt(g.seat) : null;
                m.put(g.id, n != null ? n : g.name);
            }
            return m;
        } catch (java.util.ConcurrentModificationException e) { if (i > 20) throw e; }   // somebody comes in this very moment
    }

    /** who writes: "host" or a guest's id; to: a name, for a whisper ("/w Name ..." in the text does the same). Null = done, else what went wrong. */
    private JsonObject write(Room r, String who, String text, String to) {   // not synchronized: see tableChat
        String t = cleanChat(text);
        if (t.isEmpty()) return null;
        Map<String, String> present = present(r);
        TableTalk talk = playing(r) ? app.talk() : null;
        List<String> names = new ArrayList<>(present.values());
        if (talk != null) names.addAll(talk.ais());
        TableTalk.Whisper w = to != null && !to.isEmpty() ? new TableTalk.Whisper(to, t) : TableTalk.whisper(t, names);
        String from = present.getOrDefault(who, "Friend");
        if (w == null) {
            pass(r, new Said(chatMessage(from, t, null, false), who, null, false));
            if (talk != null) talk.heard(from, t, null);
            return null;
        }
        if (w.to() == null || !names.contains(w.to())) return simple("info", "A whisper starts with a name: /w Name and your message.");
        if (w.text().isEmpty()) return simple("info", "A whisper starts with a name: /w Name and your message.");
        if (w.to().equals(from)) return simple("info", "That is you.");
        boolean ai = talk != null && talk.isAi(w.to());
        String id = null;
        for (var e : present.entrySet()) if (e.getValue().equals(w.to()) && !e.getKey().equals(who)) id = e.getKey();
        pass(r, new Said(chatMessage(from, w.text(), w.to(), false), who, ai ? null : id, true));
        if (ai) talk.heard(from, w.text(), w.to());
        return null;
    }

    /** An AI of the running game says something: to everybody, or only to the player with that name. */
    void aiSays(String ai, String text, String to) {
        Room r = room;
        if (r == null) return;
        String id = null;
        if (to != null) {
            for (var e : present(r).entrySet()) if (e.getValue().equals(to)) id = e.getKey();
            if (id == null) return;
        }
        pass(r, new Said(chatMessage(ai, text, to, true), null, id, to != null));
    }

    private JsonObject chatLog(Room r, String who) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "chatLog");
        o.add("chat", chatJson(r, who));
        TableTalk talk = playing(r) ? app.talk() : null;
        if (talk != null && talk.bound() && !isWatcher(r, who)) o.add("talk", talk.view(present(r).get(who)));
        return o;
    }

    private static boolean isWatcher(Room r, String who) { return r.watchers.containsKey(who); }

    /** 0.7.0: the host writes at the game table (WebSocketServer), or asks what was said before. Returns the answer, or null. */
    JsonObject tableChat(JsonObject msg) {   // not synchronized: the game's network thread never waits for a room that is starting
        Room r = room;
        if (r == null) return null;
        if (bool(msg, "log", false)) return chatLog(r, "host");
        return write(r, "host", str(msg, "text"), str(msg, "to"));
    }

    static JsonObject simple(String type, String text) {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("text", text);
        if (type.equals("error") || type.equals("deckError") || type.equals("refused")) o.addProperty("error", text);
        return o;
    }

    // ------------------------------------------------------------------ guest connections (any transport)

    /** One guest connection, home network or relay. */
    interface Conn {
        void send(String text);
        void close(int code, String reason);
        String via();      // "home" or "online"
        String address();  // for per-address limits (the relay hides it: "relay")
    }

    /** Token bucket: rate per second, burst. */
    static final class Bucket {
        final double rate, burst;
        double tokens;
        long last = System.nanoTime();
        Bucket(double rate, double burst) { this.rate = rate; this.burst = burst; this.tokens = burst; }
        synchronized boolean take() {
            long now = System.nanoTime();
            tokens = Math.min(burst, tokens + (now - last) / 1e9 * rate);
            last = now;
            if (tokens < 1) return false;
            tokens -= 1;
            return true;
        }
    }

    /** The state of one guest connection: unknown, then "lobby" (a hello) or "game" (a join with a seat token). */
    final class Session {
        final Conn conn;
        final Room r;
        volatile String kind;
        Guest guest;
        Upstream up;
        final Bucket messages = new Bucket(20, 60), lookups = new Bucket(3, 10), chats = new Bucket(1.5, 10), decks = new Bucket(0.2, 3),
                songs = new Bucket(2, 15), looks = new Bucket(6, 80);
        /**
         * R15 live-friends: a seat's answers come as fast as the game asks (a mana payment or a long chain of quick
         * questions: 70+ in two seconds in the online test). Over the lobby's 20 a second the answer was DROPPED silently
         * and the game waited for it (the test's "both friends decide" timeout; a real table only recovers with its 10 s
         * resend). Game connections get a budget sized for that; floods are still cut (strikes).
         */
        final Bucket gameMessages = new Bucket(60, 300);
        int strikes = 0;

        Session(Conn conn, Room r) {
            this.conn = conn;
            this.r = r;
            r.sessions.add(this);
        }

        void sendJson(JsonObject o) { conn.send(o.toString()); }

        void refuse(String text) {
            refuse(text, false);
        }

        /** watch (fork): "canWatch":true: there is no seat, but they may come in to watch. */
        void refuse(String text, boolean watch) {
            JsonObject o = simple("refused", text);
            if (watch) o.addProperty("canWatch", true);
            sendJson(o);
            conn.close(1008, "refused");
        }

        void onText(String text) {
            if (text.length() > MAX_FRAME) { conn.close(1009, "too big"); return; }
            if (!("game".equals(kind) ? gameMessages : messages).take()) {
                if (++strikes > 20) conn.close(1008, "too many messages");
                return;
            }
            JsonObject msg;
            try {
                JsonElement e = JsonParser.parseString(text);
                if (!e.isJsonObject()) throw new IllegalArgumentException();
                msg = e.getAsJsonObject();
            } catch (RuntimeException e) {
                sendJson(simple("error", "not a JSON object"));
                return;
            }
            String type = str(msg, "type");
            try {
                if (kind == null) first(type, msg);
                else if (kind.equals("lobby")) lobbyMessage(type, msg);
                else gameMessage(type, msg);
            } catch (RuntimeException e) {
                System.err.println("Online: a guest message failed: " + e);
                sendJson(simple("error", "The host could not handle that message."));
            }
        }

        private void first(String type, JsonObject msg) {
            if (room != r) { refuse("This room is closed."); return; }
            if (type.equals("hello")) {
                if (!r.code.equalsIgnoreCase(str(msg, "room"))) { refuse("Wrong room code."); return; }
                String mismatch = versionMismatch(msg);
                if (mismatch != null) { refuse(mismatch); return; }
                hello(msg);
            } else if (type.equals("join")) {
                String tok = str(msg, "token");
                Guest g = null;
                synchronized (OnlineHost.this) {
                    for (Guest x : r.everyone()) if (java.security.MessageDigest.isEqual(x.token.getBytes(), tok.getBytes())) g = x;
                }
                String watchKey = g != null && g.watch ? app.watchKey() : null;   // fork
                // fork: the game ended while they were away, or this seat is from before the host restarted: back to the room, no endless reconnecting
                if (!tok.isEmpty() && watchKey == null && (g == null || !app.gameHasToken(tok))) {
                    JsonObject over = simple("ended", "");
                    over.addProperty("reason", g == null ? "You have no seat in this game any more." : "That game is over.");
                    over.addProperty("room", true);
                    sendJson(over);
                    conn.close(4001, "ended");
                    return;
                }
                if (g == null || !g.inGame) {
                    // the table asks again with a plain join after this; that is refused the same way
                    sendJson(simple("error", "This seat is not in a running game. Join the room again from Play with friends."));
                    return;
                }
                guest = g;
                kind = "game";
                up = new Upstream(this);
                if (watchKey != null) up.watch(watchKey, g.name); else up.open(g.token);
            } else {
                sendJson(simple("error", "Say hello first (Play with friends)."));
            }
        }

        private void hello(JsonObject msg) {
            synchronized (OnlineHost.this) {
                String key = str(msg, "key");
                Guest g = null;
                if (!key.isEmpty()) for (Guest x : r.everyone()) if (java.security.MessageDigest.isEqual(x.key.getBytes(), key.getBytes())) g = x;
                boolean watch = bool(msg, "watch", false);   // fork: they come to watch
                String said = cleanName(str(msg, "name"), "");
                // fork: a saved game's friend on another device or in another browser: their name gives the seat back
                if (g == null && r.resume != null && !watch) for (Guest x : r.guests.values()) if (x.lobby == null && x.name.equalsIgnoreCase(said)) g = x;
                if (g == null && r.resume != null && !watch) {
                    List<String> free = new ArrayList<>();
                    for (Guest x : r.guests.values()) if (x.lobby == null) free.add(x.name);
                    refuse(free.isEmpty() ? "The room is full." : "This room continues a saved game. Join with the name you had: " + String.join(", ", free) + ".", roomToWatch(r));
                    return;
                }
                if (g == null) {
                    if (watch && !roomToWatch(r)) { refuse("There are already " + MAX_WATCHERS + " spectators."); return; }
                    if (!watch && r.started && anyInGame(r)) { refuse("The game has already started. You can watch it, or wait for the next one.", roomToWatch(r)); return; }
                    if (!watch && freeSeats(r) == 0) { refuse("Every seat is taken by a player. You can watch, or ask the host to add a seat.", roomToWatch(r)); return; }
                    g = new Guest();
                    List<String> taken = new ArrayList<>();
                    taken.add(r.hostName);
                    for (Guest x : r.everyone()) taken.add(x.name);
                    for (String a : AI_NAMES) taken.add(a);
                    g.name = unique(cleanName(str(msg, "name"), "Friend"), taken);
                    if (watch) toWatchers(r, g, null); else takeSeat(r, g);   // fork: an AI gives its seat to a friend
                    System.err.println("Online: " + g.name + (watch ? " watches room " : " joined room ") + r.code + " (" + conn.via() + ")");
                } else if (g.lobby != null && g.lobby != this) {
                    g.lobby.sendJson(simple("closed", "You opened the room in another window."));
                    g.lobby.conn.close(4000, "replaced");
                }
                g.lobby = this;
                g.left = false;
                g.via = conn.via();
                g.app = cleanVersion(str(msg, "app"));
                g.canWatch = watch || bool(msg, "canWatch", false);
                if (r.resume != null && !g.watch) g.ready = true;   // fork: the deck is the saved game's, there is nothing to choose
                guest = g;
                kind = "lobby";
                sendJson(lobbyFor(r, g));
                for (JsonObject o : r.looks.others(g.id)) sendJson(o);   // fork: the others' sleeves and playmats
                if (g.watch) letWatch(r, g);   // fork: also in the middle of a game
                else if (g.inGame && app.gameHasToken(g.token)) sendStart(g);   // a reloaded page goes back to its table
                broadcastLobby();
            }
        }

        private void lobbyMessage(String type, JsonObject msg) {
            Guest g = guest;
            if (r.resume != null && (type.equals("deck") || type.equals("ready"))) return;   // fork: as it was saved
            if (g.watch) {   // fork: spectators watch and point at cards; the music and what is said while a game runs is the players'
                if (type.equals("deck") || type.equals("ready")) return;
                if (type.equals("music")) {
                    if (msg.has("op") && !java.util.Set.of("length", "failed", "ended").contains(str(msg, "op"))) sendJson(simple("musicError", "Spectators can only listen."));
                    return;
                }
                if (type.equals("chat") && playing(r)) { sendJson(simple("notice", "Spectators can't write while the game runs.")); return; }
            }
            switch (type) {
                case "deck" -> {
                    if (!decks.take()) { sendJson(simple("deckError", "One deck at a time, please; try again in a few seconds.")); return; }
                    deck(g, msg);
                }
                case "ready" -> {
                    synchronized (OnlineHost.this) {
                        boolean want = bool(msg, "ready", true);
                        if (want && g.deck == null) { sendJson(simple("deckError", "Pick your deck first.")); return; }
                        g.ready = want;
                        broadcastLobby();
                    }
                }
                case "chat" -> {
                    if (chats.take()) {
                        JsonObject problem = write(r, g.id, str(msg, "text"), str(msg, "to"));
                        if (problem != null) sendJson(simple("notice", str(problem, "text")));
                    } else sendJson(simple("notice", "That was a lot of messages at once: the last one was not sent."));
                }
                case "music" -> {   // fork
                    String problem = songs.take() ? r.music.apply(listener(g), msg) : "One moment, please.";
                    if (problem != null) sendJson(simple("musicError", problem));
                }
                case "look" -> {   // fork
                    String problem = looks.take() ? look(r, g.id, g.name, msg) : "One moment, please: too many pictures at once.";
                    if (problem != null) sendJson(simple("notice", problem));
                }
                case "watch" -> {   // fork: from their seat to the spectators, or back
                    String problem;
                    synchronized (OnlineHost.this) { problem = move(r, g, bool(msg, "watch", true), false); }
                    if (problem != null) sendJson(simple("notice", problem));
                }
                case "leave" -> {
                    synchronized (OnlineHost.this) {
                        if (g.watch) { r.watchers.remove(g.id); r.looks.remove(g.id); closeTables(r, g, "You left the room."); }   // fork
                        else if (!g.inGame && r.resume == null) { leaveSeat(r, g); r.looks.remove(g.id); }
                        g.left = true;
                        g.lobby = null;
                        broadcastLobby();
                    }
                    conn.close(1000, "left");
                }
                case "ping" -> sendJson(simple("pong", ""));
                case "rtt" -> {   // 0.7.0
                    long n = msg.has("n") && msg.get("n").isJsonPrimitive() && msg.get("n").getAsJsonPrimitive().isNumber() ? msg.get("n").getAsLong() : -1;
                    if (g.answered(n, System.currentTimeMillis())) synchronized (OnlineHost.this) { broadcastLobby(); }
                }
                default -> sendJson(simple("error", "unknown lobby message"));
            }
        }

        private void gameMessage(String type, JsonObject msg) {
            if (guest.watch) {   // fork: only the board again, pointing at a card, and reading what was said
                if (type.equals("join") || type.equals("resend")) { String k = app.watchKey(); if (k != null) up.watch(k, guest.name); return; }
                if (type.equals("chat")) { if (bool(msg, "log", false) && chats.take()) sendJson(chatLog(r, guest.id)); return; }
                if (!type.equals("ping") && !type.equals("lookup")) return;
            }
            switch (type) {
                case "", "resend" -> {
                    if (type.isEmpty() && guest != null) guest.decisionSince = 0;   // R15 live-friends: an answer
                    up.send(msg.toString());
                }
                case "join" -> {   // the table joins again on the same connection: only ever with its own seat token
                    JsonObject j = new JsonObject();
                    j.addProperty("type", "join");
                    j.addProperty("token", guest.token);
                    up.send(j.toString());
                }
                case "react" -> {   // 0.7.1: the game server knows the words and the pace
                    if (!(msg.get("r") instanceof com.google.gson.JsonPrimitive w) || w.getAsString().length() > 12) return;
                    JsonObject j = new JsonObject();
                    j.addProperty("type", "react");
                    j.addProperty("r", w.getAsString());
                    up.send(j.toString());
                }
                case "lookup" -> { if (lookups.take()) up.send(msg.toString()); }
                case "ping" -> {   // fork: point at a card; the game server checks it and rate-limits it
                    if (!(msg.get("card") instanceof com.google.gson.JsonPrimitive id) || !id.isNumber()) return;
                    JsonObject j = new JsonObject();
                    j.addProperty("type", "ping");
                    j.addProperty("card", id.getAsInt());
                    up.send(j.toString());
                }
                case "chat" -> {
                    if (!chats.take()) sendJson(simple("info", "That was a lot of messages at once: the last one was not sent."));
                    else if (bool(msg, "log", false)) sendJson(chatLog(r, guest.id));
                    else {
                        JsonObject problem = write(r, guest.id, str(msg, "text"), str(msg, "to"));
                        if (problem != null) sendJson(problem);
                    }
                }
                default -> { /* "newGame" and anything else: the host decides; dropped */ }
            }
        }

        void onClose() {
            r.sessions.remove(this);
            if (up != null) up.close();
            Guest g = guest;
            if (g != null && "lobby".equals(kind)) {
                synchronized (OnlineHost.this) {
                    if (g.lobby == this) {
                        g.lobby = null;
                        // before the game: a friend who closes the page keeps the seat for a reload (same key), but is no longer ready
                        if (!g.inGame) g.ready = false;
                        broadcastLobby();
                    }
                }
            }
        }
    }

    /** {"type":"deck","name","text","commanders":[...]} | {"type":"deck","precon":"Name"} | {"type":"deck","random":true}. */
    private void deck(Guest g, JsonObject msg) {
        Room r = room;
        if (r == null || g == null) return;
        if (!LiveGame.forgeReady()) { g.lobby.sendJson(simple("deckError", "The host's card database is still loading; try again in a few seconds.")); return; }
        Deck d;
        String legality = null;
        List<String> banned = List.of();
        try {
            if (msg.has("text")) {
                String text = str(msg, "text");
                if (text.length() > MAX_DECK_TEXT) throw new IllegalArgumentException("That deck list is too long (max " + MAX_DECK_TEXT / 1024 + " KB).");
                if (text.split("\n", -1).length > MAX_DECK_LINES) throw new IllegalArgumentException("That deck list has too many lines (max " + MAX_DECK_LINES + ").");
                JsonObject req = new JsonObject();
                req.addProperty("name", cleanDeckName(str(msg, "name")));
                req.addProperty("text", text);
                if (msg.has("commanders") && msg.get("commanders").isJsonArray()) {
                    JsonArray cs = new JsonArray();
                    for (JsonElement e : msg.getAsJsonArray("commanders")) {
                        if (cs.size() < 2 && e.isJsonPrimitive() && e.getAsString().length() <= 120) cs.add(e.getAsString());
                    }
                    req.add("commanders", cs);
                }
                DeckImport.Result res = TesterServer.parsePasted(req, r.commander);
                if (!res.ok()) {
                    List<String> p = res.problems().size() > 8 ? new ArrayList<>(res.problems().subList(0, 8)) : res.problems();
                    throw new IllegalArgumentException(String.join("; ", p) + (res.problems().size() > 8 ? "; ..." : ""));
                }
                d = res.deck();
                legality = res.legality();
            } else if (msg.has("precon")) {
                String n = str(msg, "precon");
                if (n.length() > 120 || n.contains("/") || n.contains("\\") || n.contains("..")) throw new IllegalArgumentException("Unknown precon.");
                JsonObject spec = new JsonObject();
                spec.addProperty("precon", n);
                d = app.resolveDeck(spec, r.commander, new Random(), g.name);
            } else if (bool(msg, "random", false)) {
                // 0.3.2: "random precon" never hands a friend a deck the lobby then refuses: 2 of 184 precons hold a card
                // now on the Commander banned list (Dockside Extortionist, Trade Secrets); without house rules those are
                // drawn again (the suite's online tests failed now and then on exactly that)
                Random rnd = new Random();
                d = app.resolveDeck(aiDeck(r, null), r.commander, rnd, g.name);
                for (int tries = 0; tries < 12 && !r.houseRules && !HouseRules.banned(r.commander ? "commander" : "constructed", d).isEmpty(); tries++)
                    d = app.resolveDeck(aiDeck(r, null), r.commander, rnd, g.name);
            } else {
                throw new IllegalArgumentException("Send a deck list, a precon name or random.");
            }
            int cards = d.getAllCardsInASinglePool().countAll();
            if (cards < 1 || cards > MAX_DECK_CARDS) throw new IllegalArgumentException("A deck needs 1 to " + MAX_DECK_CARDS + " cards (this one has " + cards + ").");
            // 2026-12-17 house rules: banned cards only when the host allows them; then legality leaves the banned list out
            banned = HouseRules.banned(r.commander ? "commander" : "constructed", d);
            if (!banned.isEmpty() && !r.houseRules) throw new IllegalArgumentException(HouseRules.refusal("Your deck", banned));
            if (legality == null && r.commander) legality = forge.deck.DeckFormat.Commander.getDeckConformanceProblem(d);
            if (r.strict && legality != null) throw new IllegalArgumentException("Not legal for this format: " + legality + " (the host only allows legal decks).");
        } catch (Exception e) {
            g.lobby.sendJson(simple("deckError", e.getMessage() == null ? e.toString() : e.getMessage()));
            return;
        }
        JsonObject bracket = r.commander ? app.value.briefOf(d) : null;   // fork
        synchronized (this) {
            g.deck = d;
            g.bracket = bracket;
            g.deckName = d.getName();
            g.commander = commanderNames(d);
            g.legality = legality;
            g.bannedNote = banned.isEmpty() ? null : HouseRules.warning(banned);
            g.ready = false;
            JsonObject ok = new JsonObject();
            ok.addProperty("type", "deckOk");
            ok.addProperty("name", g.deckName);
            if (g.commander != null) ok.addProperty("commander", g.commander);
            ok.addProperty("cards", d.getAllCardsInASinglePool().countAll());
            if (legality != null) ok.addProperty("legality", legality);
            if (g.bannedNote != null) ok.addProperty("banned", g.bannedNote);   // 2026-12-17
            if (g.bracket != null) ok.add("bracket", g.bracket);   // fork
            g.lobby.sendJson(ok);
            broadcastLobby();
        }
    }

    /** R15 live-friends: "0.2.1" style, at most 40 characters, nothing else. */
    static String cleanVersion(String raw) {
        String v = raw == null ? "" : raw.replaceAll("[^0-9A-Za-z.\\-+]", "");
        return v.length() > 40 ? v.substring(0, 40) : v;
    }

    /**
     * R15 live-friends (M3): null when this friend's Proliferate can play with ours, else the friendly refusal. The hello's
     * "v" is the guest protocol (old friends send 1); "app" its app version, only quoted in the message.
     */
    static String versionMismatch(JsonObject hello) {
        int v = 1;
        try { if (hello.has("v")) v = hello.get("v").getAsInt(); } catch (RuntimeException e) { v = -1; }
        if (v == PROTOCOL) return null;
        String theirs = cleanVersion(str(hello, "app")), ours = Release.current();
        String yours = theirs.isEmpty() ? "" : " (" + theirs + ")", host = ours.isEmpty() ? "" : " (" + ours + ")";
        return v < PROTOCOL
                ? "Your Nenuco" + yours + " is older than your host's" + host + ", so you can't play together. Update Nenuco, then join again."
                : "Your host's Nenuco" + host + " is older than yours" + yours + ", so you can't play together. Ask your host to update, then join again.";
    }

    static String cleanDeckName(String raw) {
        String n = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}<>\"`\\\\/]", "").trim();
        if (n.length() > 60) n = n.substring(0, 60).trim();
        return n.isEmpty() ? "Friend's deck" : n;
    }

    // ------------------------------------------------------------------ the friend's seat: a local connection to the game

    /** Forwards a friend's table to the game's own WebSocket (127.0.0.1:wsPort) and back. */
    final class Upstream implements Net.WsListener {
        final Session s;
        private Net.WebSocket ws;
        private final List<String> early = new ArrayList<>();
        private CompletableFuture<?> chain = CompletableFuture.completedFuture(null);
        private volatile boolean closed;

        Upstream(Session s) { this.s = s; }

        /** fork: to watch. The first time it connects; later it only asks for the board again. */
        void watch(String key, String name) {
            JsonObject j = new JsonObject();
            j.addProperty("type", "watch");
            j.addProperty("key", key);
            j.addProperty("name", name);
            boolean first;
            synchronized (this) { first = !asked; asked = true; if (first) early.add(0, j.toString()); }
            if (first) connect(1); else send(j.toString());
        }

        private boolean asked;

        void open(String token) {
            JsonObject j = new JsonObject();
            j.addProperty("type", "join");
            j.addProperty("token", token);
            synchronized (this) { early.add(0, j.toString()); }
            connect(1);
        }

        /** R15 coordinator: a busy PC can drop one loopback connect; try three times, a second apart, before giving up. */
        private void connect(int attempt) {
            http.webSocket(URI.create("ws://127.0.0.1:" + app.wsPort() + "/"), Duration.ofSeconds(5), this)
                    .whenComplete((w, e) -> {
                        if (e != null && attempt < 3 && !closed) {
                            Thread retry = new Thread(() -> {   // R21 android: was CompletableFuture.delayedExecutor (Android 12+ only)
                                try { Thread.sleep(1000); } catch (InterruptedException ie) { return; }
                                connect(attempt + 1);
                            }, "friend-retry");
                            retry.setDaemon(true);
                            retry.start();
                            return;
                        }
                        if (e != null) {
                            s.sendJson(simple("error", "The host's game is not reachable right now."));
                            s.conn.close(1011, "game unreachable");
                            return;
                        }
                        List<String> q;
                        synchronized (this) {
                            ws = w;
                            q = new ArrayList<>(early);
                            early.clear();
                        }
                        if (closed) { w.abort(); return; }
                        for (String t : q) send(t);
                    });
        }

        void send(String text) {
            synchronized (this) {
                if (ws == null) { if (early.size() < 50) early.add(text); return; }
                Net.WebSocket w = ws;
                chain = chain.thenCompose(v -> w.sendText(text, true)).exceptionally(t -> null);
            }
        }

        void close() {
            closed = true;
            Net.WebSocket w;
            synchronized (this) { w = ws; }
            if (w == null) return;
            synchronized (this) {
                chain = chain.thenCompose(v -> w.sendClose(Net.WebSocket.NORMAL_CLOSURE, "friend left")).exceptionally(t -> { w.abort(); return null; });
            }
        }

        @Override
        public void onText(Net.WebSocket w, String t) {   // R21 android: whole messages (Net joins the fragments)
            {
                Guest g = s.guest;   // R15 live-friends (M4): the game now waits for this friend's answer (cheap prefix test)
                if (g != null && g.decisionSince == 0 && t.startsWith("{\"type\":\"decision\"")) g.decisionSince = System.currentTimeMillis();
                else if (g != null && t.startsWith("{\"type\":\"gameOver\"")) g.decisionSince = 0;
                s.conn.send(t);
            }
        }

        @Override
        public void onClose(Net.WebSocket w, int code, String reason) {
            if (!closed) s.conn.close(code, reason);
        }

        @Override
        public void onError(Net.WebSocket w, Throwable error) {
            if (!closed) s.conn.close(1011, "game connection lost");
        }
    }

    // ------------------------------------------------------------------ home network: a listener for friends only

    private final Map<String, Integer> perIp = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> attempts = new ConcurrentHashMap<>(), fileRequests = new ConcurrentHashMap<>();
    private final Map<String, Long> blockedUntil = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger guestConns = new java.util.concurrent.atomic.AtomicInteger();

    /** Rate limit for game/lobby socket attempts (WebSocket upgrades) per address. False = refuse. */
    boolean allowAttempt(String ip) {
        return !blocked(ip) && withinRate(attempts, ip, local(ip) ? 90 : 30);   // at most 30 socket attempts a minute from one address (fork: everybody with a game code comes from here)
    }

    /**
     * R15 live-friends: any connection (file requests included). Each static file is its own connection (no keep-alive),
     * and the table alone is ~26 modules plus styles and pictures, so the old 30-a-minute limit for every connection made
     * a plain-browser friend's table fail to load (an empty screen) right when the game started.
     */
    boolean allowConnection(String ip) {
        sweepLimits();
        return !blocked(ip) && withinRate(fileRequests, ip, local(ip) ? 3000 : 600);   // (fork: this computer itself)
    }

    /**
     * R16 upnp: with the port open to the internet, scanners from thousands of addresses reach it; the per-address
     * entries were never forgotten. Once a minute, entries with nothing in the last minute (and ended blocks) go.
     */
    private volatile long lastSweep = System.currentTimeMillis();
    void sweepLimits() {
        long now = System.currentTimeMillis();
        if (now - lastSweep < 60_000) return;
        lastSweep = now;
        sweepAt(now);
    }

    /** Forget per-address entries idle at time now (tests pass a later time). */
    void sweepAt(long now) {
        blockedUntil.values().removeIf(t -> t < now);
        for (Map<String, Deque<Long>> m : List.of(attempts, fileRequests)) {
            m.entrySet().removeIf(e -> { Deque<Long> d = e.getValue(); synchronized (d) { return d.isEmpty() || now - d.peekLast() > 60_000; } });
        }
        if (wrongCodes.size() > 10_000) wrongCodes.clear();
    }

    /** Test hook: entries kept for the per-address limits. */
    int limitEntries() { return attempts.size() + fileRequests.size() + blockedUntil.size() + wrongCodes.size(); }

    boolean blocked(String ip) {
        Long until = blockedUntil.get(ip);
        return until != null && until > System.currentTimeMillis();
    }

    private static boolean withinRate(Map<String, Deque<Long>> map, String ip, int perMinute) {
        Deque<Long> d = map.computeIfAbsent(ip, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        synchronized (d) {
            while (!d.isEmpty() && now - d.peekFirst() > 60_000) d.removeFirst();
            d.addLast(now);
            return d.size() <= perMinute;
        }
    }

    private final Map<String, Integer> wrongCodes = new ConcurrentHashMap<>();

    void wrongCode(String ip) {
        int n = wrongCodes.merge(ip, 1, Integer::sum);
        if (n >= 10) {   // ten wrong room codes: that address waits 10 minutes
            blockedUntil.put(ip, System.currentTimeMillis() + 10 * 60_000);
            wrongCodes.remove(ip);
        }
    }

    final class LanListener {
        final Room r;
        EventLoopGroup boss, workers;
        io.netty.channel.Channel server;

        LanListener(Room r) { this.r = r; }

        void start() throws Exception {
            boss = new NioEventLoopGroup(1);
            workers = new NioEventLoopGroup(2);
            try {
                server = new ServerBootstrap().group(boss, workers).channel(NioServerSocketChannel.class)
                        .childHandler(new ChannelInitializer<SocketChannel>() {
                            @Override
                            protected void initChannel(SocketChannel ch) {
                                ch.pipeline().addLast(new HttpServerCodec(4096, 8192, 8192),
                                        new HttpObjectAggregator(16 * 1024),
                                        new GateHandler(r));
                                // R15 wire: permessage-deflate when the friend's browser asks for it (WireSize); inbound
                                // messages stay limited to MAX_FRAME after inflating
                                if (WireSize.DEFLATE) ch.pipeline().addLast(WireSize.deflateHandler(MAX_FRAME));
                                ch.pipeline().addLast(new WebSocketServerProtocolHandler("/", null, WireSize.DEFLATE, MAX_FRAME),
                                        new WebSocketFrameAggregator(MAX_FRAME),
                                        new GuestFrameHandler(r));
                            }
                        }).bind(new InetSocketAddress(bind, lanPort)).sync().channel();
            } catch (Exception e) {
                stop();
                throw e;
            }
        }

        void stop() {
            if (server != null) server.close();
            if (boss != null) boss.shutdownGracefully();
            if (workers != null) workers.shutdownGracefully();
        }
    }

    /**
     * R16 upnp (security): an internet-facing port must not let idle sockets pile up. A connection has HANDSHAKE_SECONDS
     * to send its request (a slowloris that trickles headers is cut), and a friend's socket has FIRST_MESSAGE_SECONDS to
     * say hello or join after the WebSocket opened.
     */
    static int HANDSHAKE_SECONDS = 10, FIRST_MESSAGE_SECONDS = 30;
    private static final io.netty.util.AttributeKey<Boolean> UPGRADED = io.netty.util.AttributeKey.valueOf("proliferate.upgraded");

    /** fork: this computer itself: friends who came in with a game code, or a second window. */
    private static boolean local(String ip) { return ip.startsWith("127.") || ip.equals("0:0:0:0:0:0:0:1") || ip.equals("::1"); }

    private static String ipOf(ChannelHandlerContext ctx) {
        var a = ctx.channel().remoteAddress();
        return a instanceof InetSocketAddress i && i.getAddress() != null ? i.getAddress().getHostAddress() : "?";
    }

    /** Lets through only "GET /r/<room code>" WebSocket upgrades; plain GETs may load the static table files. */
    private final class GateHandler extends SimpleChannelInboundHandler<FullHttpRequest> {
        final Room r;
        boolean counted;

        GateHandler(Room r) { super(false); this.r = r; }

        @Override
        public void channelActive(ChannelHandlerContext ctx) throws Exception {
            String ip = ipOf(ctx);
            if (!allowConnection(ip) || guestConns.get() >= MAX_GUEST_CONNS || perIp.getOrDefault(ip, 0) >= (local(ip) ? MAX_LOCAL_CONNS : MAX_CONNS_PER_IP)) {
                ctx.close();
                return;
            }
            counted = true;
            guestConns.incrementAndGet();
            perIp.merge(ip, 1, Integer::sum);
            // R16 upnp: no request (or no finished WebSocket handshake) in time: closed
            ctx.executor().schedule(() -> { if (ctx.channel().isActive() && !Boolean.TRUE.equals(ctx.channel().attr(UPGRADED).get())) ctx.close(); },
                    HANDSHAKE_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
            super.channelActive(ctx);
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            if (counted) {
                counted = false;
                guestConns.decrementAndGet();
                perIp.computeIfPresent(ipOf(ctx), (k, v) -> v <= 1 ? null : v - 1);
            }
            super.channelInactive(ctx);
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) throws Exception {
            String path = req.uri().replaceAll("[?#].*", "");
            boolean upgrade = "websocket".equalsIgnoreCase(req.headers().get("Upgrade"));
            String code = path.matches("/r/[A-Za-z0-9]{4,12}/?") ? path.replaceAll("^/r/|/$", "") : null;
            boolean codeOk = code != null && room == r && r.code.equalsIgnoreCase(code);
            if (upgrade) {
                if (!allowAttempt(ipOf(ctx))) {   // R15 live-friends: the strict limit is for sockets only
                    req.release();
                    respond(ctx, HttpResponseStatus.TOO_MANY_REQUESTS, "text/plain; charset=utf-8", "Slow down.".getBytes(StandardCharsets.UTF_8), false);
                    return;
                }
                if (!codeOk) {
                    wrongCode(ipOf(ctx));
                    req.release();
                    respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain; charset=utf-8", "No such room.".getBytes(StandardCharsets.UTF_8), false);
                    return;
                }
                req.setUri("/");
                ctx.fireChannelRead(req);   // the WebSocket handshake
                return;
            }
            try {
                if (!req.method().name().equals("GET") && !req.method().name().equals("HEAD")) {
                    respond(ctx, HttpResponseStatus.METHOD_NOT_ALLOWED, "text/plain", new byte[0], false);
                } else if (code != null) {
                    if (!codeOk) { wrongCode(ipOf(ctx)); respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain; charset=utf-8", "No such room.".getBytes(StandardCharsets.UTF_8), false); }
                    else serveStatic(ctx, "join.html");
                } else if (path.startsWith("/app/")) {
                    serveStatic(ctx, path.substring("/app/".length()));
                } else if (path.equals("/pic")) {
                    respond(ctx, HttpResponseStatus.NO_CONTENT, "image/jpeg", new byte[0], true);   // friends' pictures come from Scryfall
                } else {
                    respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain; charset=utf-8", "Not found.".getBytes(StandardCharsets.UTF_8), false);
                }
            } finally {
                req.release();
            }
        }
    }

    /** Static files a friend's plain browser needs for the table; nothing else from the app folder. */
    static boolean staticAllowed(String rel) {
        if (rel.isEmpty() || rel.contains("..") || rel.contains("\\") || rel.contains(":") || rel.contains("\0") || rel.contains("//")) return false;
        if (rel.startsWith("table/fixtures/") || rel.equals("table/standalone.html")) return false;
        return rel.equals("join.html") || rel.equals("app.css") || rel.equals("online.css")
                || rel.startsWith("table/") || rel.startsWith("common/") || rel.startsWith("assets/");
    }

    private void serveStatic(ChannelHandlerContext ctx, String rel) throws IOException {
        Path root = app.appDir();
        Path f = root.resolve(rel).normalize();
        if (!staticAllowed(rel) || !f.startsWith(root) || !Files.isRegularFile(f)) {
            respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain; charset=utf-8", "Not found.".getBytes(StandardCharsets.UTF_8), false);
            return;
        }
        String type = AppServer.type(f.getFileName().toString());
        boolean audio = type.startsWith("audio/");
        respond(ctx, HttpResponseStatus.OK, type, Files.readAllBytes(f), audio || rel.startsWith("assets/look/"));
    }

    private static void respond(ChannelHandlerContext ctx, HttpResponseStatus status, String type, byte[] body, boolean cache) {
        FullHttpResponse resp = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(body));
        resp.headers().set("Content-Type", type);
        resp.headers().set("Content-Length", body.length);
        resp.headers().set("Cache-Control", cache ? "max-age=3600" : "no-store");
        resp.headers().set("X-Content-Type-Options", "nosniff");
        resp.headers().set("Referrer-Policy", "no-referrer");
        // R15 live-friends: say that the connection closes after this answer; without it a client could reuse the
        // closing connection for its next request (seen: an online test request that never got an answer)
        resp.headers().set("Connection", "close");
        ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE);
    }

    /** A friend's WebSocket on the home-network listener. */
    private final class GuestFrameHandler extends SimpleChannelInboundHandler<WebSocketFrame> {
        final Room r;
        Session session;

        GuestFrameHandler(Room r) { this.r = r; }

        @Override
        public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
            if (evt instanceof WebSocketServerProtocolHandler.HandshakeComplete) {
                io.netty.channel.Channel ch = ctx.channel();
                String ip = ipOf(ctx);
                session = new Session(new Conn() {
                    @Override public void send(String text) { if (ch.isActive()) { WireSize.noteSize("friend (home network)", text); ch.writeAndFlush(new TextWebSocketFrame(text)); } }   // R15 wire
                    @Override public void close(int code, String reason) {
                        if (!ch.isActive()) return;
                        int c = code == 1005 || code == 1006 || code < 1000 ? 1000 : code;
                        ch.writeAndFlush(new CloseWebSocketFrame(c, reason == null ? "" : reason)).addListener(ChannelFutureListener.CLOSE);
                    }
                    @Override public String via() { return viaFor(ip); }   // R16 upnp: "internet" for a friend through the router
                    @Override public String address() { return ip; }
                }, r);
                // R16 upnp: the socket is open; it must say hello (lobby) or join (table) soon
                ch.attr(UPGRADED).set(true);
                Session s0 = session;
                ctx.executor().schedule(() -> { if (ch.isActive() && s0.kind == null) ch.close(); }, FIRST_MESSAGE_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
            }
            super.userEventTriggered(ctx, evt);
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, WebSocketFrame frame) {
            if (!(frame instanceof TextWebSocketFrame t)) { ctx.close(); return; }
            if (session != null) session.onText(t.text());
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            if (session != null) session.onClose();
            session = null;
            super.channelInactive(ctx);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            ctx.close();   // too big, bad frame, broken connection: the friend's table reconnects
        }
    }

    // ------------------------------------------------------------------ online: the outgoing link to the relay

    /**
     * The host's link to the relay (tools/relay/Relay.java, docs/MULTIPLAYER.md). Text frames, first letter = kind:
     *   host -> relay  "H<room>:<key>" register (the key lets the same host take its room back after a drop),
     *                  "M<id>:<text>" to friend id, "C<id>:<code>:<reason>" close friend id
     *   relay -> host  "K<room>" registered, "E<reason>" refused (e.g. "Etaken"), "O<id>" a friend connected,
     *                  "M<id>:<text>" from friend id, "C<id>" friend id left
     * The relay only forwards; it stores nothing. A dropped link is retried with backoff while hosting.
     */
    final class RelayLink implements Net.WsListener {
        final Room r;
        final String base;
        private volatile Net.WebSocket ws;
        private CompletableFuture<?> chain = CompletableFuture.completedFuture(null);
        private final Map<Integer, Session> sessions = new ConcurrentHashMap<>();
        private volatile boolean closed;
        /** R15 live-friends: the relay refused this room for good (traffic limit, too many rooms): no more retries. */
        private volatile boolean refused;
        private int backoff = 2;

        RelayLink(Room r, String base) { this.r = r; this.base = base; }

        void connect() {
            if (closed) return;
            r.relayStatus = "connecting";
            http.webSocket(URI.create(base + "/host"), Duration.ofSeconds(10), this)
                    .whenComplete((w, e) -> {
                        if (e != null) {
                            r.relayError = "Could not reach the relay (" + rootCause(e) + ").";
                            r.relayStatus = "error";
                            retry();
                        }
                    });
        }

        private String rootCause(Throwable e) {
            Throwable t = e;
            while (t.getCause() != null) t = t.getCause();
            return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        }

        private void retry() {
            if (closed || refused || room != r) return;
            int wait = backoff;
            backoff = Math.min(30, backoff * 2);
            Thread t = new Thread(() -> {
                try { Thread.sleep(wait * 1000L); } catch (InterruptedException ie) { return; }
                connect();
            }, "relay-retry");
            t.setDaemon(true);
            t.start();
        }

        void send(String text) {
            Net.WebSocket w = ws;
            if (w == null) return;
            synchronized (this) {
                chain = chain.thenCompose(v -> w.sendText(text, true)).exceptionally(t -> null);
            }
        }

        void close() {
            closed = true;
            for (Session s : sessions.values()) s.onClose();
            sessions.clear();
            Net.WebSocket w = ws;
            if (w != null) synchronized (this) { chain = chain.thenCompose(v -> w.sendClose(Net.WebSocket.NORMAL_CLOSURE, "closed")).exceptionally(t -> { w.abort(); return null; }); }
        }

        @Override
        public void onOpen(Net.WebSocket w) {
            ws = w;
            send("H" + r.code + ":" + r.key);
        }

        @Override
        public void onText(Net.WebSocket w, String t) {   // R21 android: whole messages (Net joins the fragments)
            try { handle(t); } catch (RuntimeException e) { System.err.println("Online: relay message failed: " + e); }
        }

        private void handle(String t) {
            if (t.isEmpty()) return;
            char k = t.charAt(0);
            String rest = t.substring(1);
            switch (k) {
                case 'K' -> { r.relayStatus = "ready"; r.relayError = null; backoff = 2; System.err.println("Online: room " + r.code + " is open on the relay"); }
                case 'E' -> {
                    if (rest.startsWith("taken")) {
                        synchronized (OnlineHost.this) {
                            if (r.guests.isEmpty()) {   // nobody has the code yet: take another one
                                r.code = newCode();
                                send("H" + r.code + ":" + r.key);
                                return;
                            }
                        }
                    }
                    r.relayStatus = "error";
                    // R15 live-friends: the relay's traffic budget (M5) and other refusals in plain words
                    if (rest.startsWith("limit") || rest.startsWith("toomany")) refused = true;
                    r.relayError = rest.startsWith("limit") ? "The online relay's traffic limit for this room was reached, so online play stopped. Friends on your home network can still join; for online play, open a new room later."
                            : rest.startsWith("toomany") ? "The online relay allows only a few rooms from one internet address at a time. Close another room, then open this one again."
                            : rest.startsWith("full") ? "The online relay is full right now; it tries again by itself."
                            : "The relay refused the room: " + rest;
                }
                case 'O' -> {
                    int id = Integer.parseInt(rest.trim());
                    Session s = new Session(new Conn() {
                        @Override public void send(String text) { RelayLink.this.send("M" + id + ":" + WireSize.fitForRelay(text)); }   // R15 wire: never over the relay's 2 MB frame limit
                        @Override public void close(int code, String reason) {
                            if (sessions.remove(id) == null) return;
                            int c = code == 1005 || code == 1006 || code < 1000 ? 1000 : code;
                            RelayLink.this.send("C" + id + ":" + c + ":" + (reason == null ? "" : reason.replace(':', ' ')));
                        }
                        @Override public String via() { return "online"; }
                        @Override public String address() { return "relay"; }
                    }, r);
                    sessions.put(id, s);
                }
                case 'M' -> {
                    int c = rest.indexOf(':');
                    if (c < 0) return;
                    Session s = sessions.get(Integer.parseInt(rest.substring(0, c)));
                    if (s != null) s.onText(rest.substring(c + 1));
                }
                case 'C' -> {
                    int c = rest.indexOf(':');
                    Session s = sessions.remove(Integer.parseInt(c < 0 ? rest.trim() : rest.substring(0, c)));
                    if (s != null) s.onClose();
                }
                default -> { /* unknown: ignore (newer relay) */ }
            }
        }

        @Override
        public void onClose(Net.WebSocket w, int code, String reason) {
            lost("the relay closed the link" + (reason == null || reason.isEmpty() ? "" : ": " + reason));
        }

        @Override
        public void onError(Net.WebSocket w, Throwable error) {
            lost(rootCause(error));
        }

        private void lost(String why) {
            ws = null;
            for (Session s : sessions.values()) s.onClose();
            sessions.clear();
            if (closed || refused) return;   // R15 live-friends: a refusal keeps its message
            r.relayStatus = "connecting";
            r.relayError = "Reconnecting to the relay (" + why + ")...";
            retry();
        }
    }
}
