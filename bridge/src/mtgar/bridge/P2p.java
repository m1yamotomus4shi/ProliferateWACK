// Proliferate fork: "connect with codes" (docs/MULTIPLAYER.md "Connect with codes"). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

/**
 * A WebRTC tunnel for the WebSocket between a friend's table and the host's friends' port. The game, the lobby and the
 * friends' port are unchanged: they see an ordinary WebSocket on this computer at each end.
 *
 *   friend's page -> 127.0.0.1:<random> (GuestListener) == data channel == HostEnd -> 127.0.0.1:<friends' port>/r/<CODE>
 *
 * There is no signalling server: the friend sends the host a code (the WebRTC offer), the host sends one back (the
 * answer and the room code). Each socket is one data channel. Message on a channel: one byte (MORE, LAST or CLOSE) and
 * UTF-8 bytes, so a long game message is cut into pieces a data channel takes.
 *
 * Since 0.8.5 the same tunnel mostly runs through the meeting point instead (Tunnel.java, tunnelFriend and tunnelled below).
 *
 * The PC and the Android app share this file; only the WebRTC library differs (Rtc), and the socket to the room (Net).
 */
final class P2p {
    private P2p() {}

    static final String PREFIX = "PLF1-";
    private static final byte MORE = 0, LAST = 1, CLOSE = 2;
    private static final int CHUNK = 16 * 1024, MAX_FROM_FRIEND = 128 * 1024, MAX_FROM_HOST = 4 * 1024 * 1024;
    private static final int MAX_HOST_PEERS = 8, MAX_LINKS_PER_PEER = 4;

    /** STUN servers only tell each side its public address. -Dproliferate.stun= (empty) turns them off (tests). */
    private static final String STUN = System.getProperty("proliferate.stun",
            "stun:stun.l.google.com:19302,stun:stun.cloudflare.com:3478");

    /** Every socket and channel event runs here, one at a time and in order; native callbacks only hand over. */
    private static final ScheduledExecutorService LOOP = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "p2p");
        t.setDaemon(true);
        return t;
    });

    private static final Net.Client HTTP = Net.client(Duration.ofSeconds(5), false);
    private static final List<Peer> hostPeers = new ArrayList<>();
    private static String hostRoom = "";
    private static Peer guestPeer;
    private static String guestRoom = "";
    private static GuestListener listener;

    // ------------------------------------------------------------------ the app's API (/api/online/p2p/*)

    /** view = OnlineHost.hostView() for "reply", else null. */
    static synchronized JsonObject api(String action, JsonObject body, JsonObject view) throws Exception {
        String code = body != null && body.has("code") ? body.get("code").getAsString() : "";
        switch (action) {
            case "invite": return ok("code", invite());
            case "reply": return ok("code", reply(code, view));
            case "accept": return ok("invite", accept(code));
            case "status": {
                JsonObject o = ok("state", guestPeer == null ? "none" : guestPeer.state());
                if (guestPeer != null && !guestRoom.isEmpty()) o.addProperty("invite", guestInvite());
                return o;
            }
            case "stop": closeHostPeers(); return ok("state", "stopped");
            case "turn": return ok("state", turn(body) ? "on" : "off");
            case "turntest": testTurn(); return ok("state", "works");
            default: throw new IOException("Unknown request.");
        }
    }

    // ------------------------------------------------------------------ TURN: for networks that block a direct connection

    /**
     * A TURN server passes the (encrypted) packets on when the two computers can't reach each other. ICE tries it last, so
     * direct connections stay direct. One side having it is enough: the host sets it, friends need nothing.
     */
    private record Turn(List<String> urls, String user, String password) {}
    private static Turn turn;

    static List<String> turnUrls(String text) throws IOException {
        List<String> out = new ArrayList<>();
        for (String u : (text == null ? "" : text).trim().split("[\\s,]+")) {
            if (u.isEmpty()) continue;
            if (!u.matches("(?i)turns?:.*")) u = "turn:" + u;   // providers often show only host:port
            if (u.length() > 200 || !u.matches("(?i)turns?:[A-Za-z0-9.-]+(:\\d{1,5})?(\\?transport=(udp|tcp))?"))
                throw new IOException("A TURN address looks like turn:turn.example.org:3478.");
            out.add(u);
        }
        if (out.size() > 4) throw new IOException("Use at most 4 TURN addresses.");
        return out;
    }

    /** {url, user, password}; no url = off. For connections made from now on. */
    private static boolean turn(JsonObject o) throws IOException {
        List<String> urls = turnUrls(field(o, "url"));
        if (urls.isEmpty()) { turn = null; return false; }
        if (field(o, "user").isEmpty() || field(o, "password").isEmpty())
            throw new IOException("A TURN server needs its user name and password too.");
        turn = new Turn(urls, field(o, "user"), field(o, "password"));
        return true;
    }

    /** The servers that help two devices find a way to each other (also for DeckCopy). */
    static List<Rtc.Server> servers() {
        List<Rtc.Server> servers = new ArrayList<>();
        for (String url : STUN.split(",")) if (!url.isBlank()) servers.add(new Rtc.Server(List.of(url.trim()), null, null));
        Turn t = turn;
        if (t != null) servers.add(new Rtc.Server(t.urls(), t.user(), t.password()));
        return servers;
    }

    private static String field(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString().trim() : "";
    }

    /** Asks the TURN server for an address, as a real connection would. */
    private static void testTurn() throws Exception {
        if (turn == null) throw new IOException("No TURN server is set.");
        Peer p = new Peer(false, true);
        try {
            p.pc.open("test");
            if (!p.describe(true).contains(" typ relay"))
                throw new IOException("The TURN server didn't accept this. Check the address, user name and password.");
        } finally {
            p.close();
        }
    }

    private static JsonObject ok(String key, String value) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty(key, value);
        return o;
    }

    /** Friend, step 1: a new connection attempt and the code to send to the host. */
    private static String invite() throws Exception {
        if (listener == null) listener = new GuestListener();   // kept: a reconnect with new codes keeps the same address
        if (guestPeer != null) guestPeer.close();
        guestRoom = "";
        Peer p = new Peer(false);
        guestPeer = p;
        // a first channel, so that the offer asks for data channels at all
        p.pc.open("hello");
        JsonObject o = new JsonObject();
        o.addProperty("t", "offer");
        o.addProperty("sdp", p.describe(true));
        return encode(o);
    }

    /** Host: the friend's code in, the reply code out. */
    private static String reply(String code, JsonObject view) throws Exception {
        JsonObject lan = view != null && view.has("lan") ? view.getAsJsonObject("lan") : null;
        if (lan == null || !lan.get("listening").getAsBoolean())
            throw new IOException("Open a room with Home network ticked first: friends who use codes come in through it.");
        JsonObject in = decode(code, "offer");
        String room = view.get("code").getAsString();
        if (!room.equals(hostRoom)) closeHostPeers();
        hostRoom = room;
        for (Peer old : new ArrayList<>(hostPeers)) if (old.dead()) { old.close(); hostPeers.remove(old); }
        if (hostPeers.size() >= MAX_HOST_PEERS) hostPeers.remove(0).close();
        Peer p = new Peer(true);
        p.target = URI.create("ws://127.0.0.1:" + lan.get("port").getAsInt() + "/r/" + room);
        try {
            p.remote(true, in.get("sdp").getAsString());
            JsonObject o = new JsonObject();
            o.addProperty("t", "answer");
            o.addProperty("room", room);
            o.addProperty("sdp", p.describe(false));
            hostPeers.add(p);
            return encode(o);
        } catch (Exception e) {
            p.close();
            throw e;
        }
    }

    /** Friend, step 2: the host's reply in; returns the address to join (this computer's end of the tunnel). */
    private static String accept(String code) throws Exception {
        JsonObject in = decode(code, "answer");
        if (guestPeer == null || guestPeer.dead() || guestPeer.answered)
            throw new IOException("That reply doesn't fit any more. Make a new code and send it to your host.");
        String room = in.get("room").getAsString();
        if (!room.matches("[A-Z0-9]{4,12}")) throw new IOException("That code is damaged.");
        guestPeer.remote(false, in.get("sdp").getAsString());
        guestPeer.answered = true;
        guestRoom = room;
        return guestInvite();
    }

    /** Host: a friend came in through the meeting point and knows the game code. (Not under this class's lock: Tunnel's thread may not wait.) */
    static void tunnelFriend(Tunnel.Pipe pipe, URI target) {
        new Peer(true, pipe).target = target;
    }

    /** Friend: connected through the meeting point; returns the address to join, as accept(). */
    static synchronized String tunnelled(Tunnel.Pipe pipe) throws Exception {
        if (!pipe.room.matches("[A-Z0-9]{4,12}")) { pipe.close(); throw new IOException("That code is damaged."); }
        if (listener == null) listener = new GuestListener();
        if (guestPeer != null) guestPeer.close();
        guestPeer = new Peer(false, pipe);
        guestPeer.answered = true;
        guestRoom = pipe.room;
        return guestInvite();
    }

    /** Friend: left the room. The line to the meeting point goes once no page uses it any more (they may come right back to watch). */
    static synchronized void untunnel() {
        Peer p = guestPeer;
        if (p != null && p.pc instanceof Tunnel.Pipe) LOOP.schedule(() -> letGo(p), 120, TimeUnit.SECONDS);
    }

    private static void letGo(Peer p) {
        if (p.dead()) return;
        if (p.links.isEmpty()) p.close(); else LOOP.schedule(() -> letGo(p), 20, TimeUnit.SECONDS);
    }

    private static String guestInvite() {
        return "127.0.0.1:" + listener.port + "/" + guestRoom;
    }

    private static void closeHostPeers() {
        hostPeers.forEach(Peer::close);
        hostPeers.clear();
    }

    // ------------------------------------------------------------------ codes

    static String encode(JsonObject o) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(out, new Deflater(Deflater.BEST_COMPRESSION))) {
            z.write(o.toString().getBytes(StandardCharsets.UTF_8));
        }
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }

    static JsonObject decode(String text, String type) throws IOException {
        String s = text == null ? "" : text.replaceAll("[\\s`]", "");   // chat apps wrap lines and add code marks
        if (!s.startsWith(PREFIX) || s.length() > 12_000) throw new IOException("That isn't a whole code. It starts with " + PREFIX + ".");
        JsonObject o;
        try (InflaterInputStream z = new InflaterInputStream(new java.io.ByteArrayInputStream(Base64.getUrlDecoder().decode(s.substring(PREFIX.length()))))) {
            byte[] b = IoCompat.readUpTo(z, 64 * 1024);
            o = JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException | IOException e) {
            throw new IOException("That code is damaged or cut off. Copy the whole code again.");
        }
        if (!o.has("t") || !o.has("sdp") || !type.equals(o.get("t").getAsString()) || "answer".equals(type) && !o.has("room"))
            throw new IOException("offer".equals(type) ? "That is a host's reply, not a friend's code." : "That is your own kind of code, not the host's reply.");
        return o;
    }

    // ------------------------------------------------------------------ one WebRTC connection

    private static final class Peer implements Rtc.PeerEvents {
        final boolean host;
        final Rtc.Peer pc;
        final CompletableFuture<Void> gathered = new CompletableFuture<>();
        final Set<Link> links = ConcurrentHashMap.newKeySet();
        volatile Rtc.State connection = Rtc.State.WAITING;
        volatile boolean closed, answered;
        URI target;

        Peer(boolean host) throws IOException {
            this(host, "relay".equals(System.getProperty("proliferate.ice." + (host ? "host" : "friend"))));   // tests: only TURN
        }

        Peer(boolean host, boolean onlyTurn) throws IOException {
            this.host = host;
            pc = Platform.rtc().connect(servers(), onlyTurn, this);
        }

        /** Through the meeting point: connected from the start. */
        Peer(boolean host, Tunnel.Pipe pipe) {
            this.host = host;
            pc = pipe;
            connection = Rtc.State.CONNECTED;
            pipe.listen(this);
        }

        boolean dead() {
            return closed || connection == Rtc.State.FAILED || connection == Rtc.State.CLOSED;
        }

        String state() {
            return dead() ? "failed" : connection == Rtc.State.CONNECTED ? "connected" : "waiting";
        }

        String describe(boolean offer) throws Exception {
            pc.describe(offer).get(15, TimeUnit.SECONDS);
            try {
                gathered.get(6, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                // many network cards: the addresses found so far are in the description
            }
            return pc.local();
        }

        void remote(boolean offer, String sdp) throws Exception {
            try {
                pc.remote(offer, sdp).get(10, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                throw new IOException("That code is damaged or too old.");
            }
        }

        @Override public void gathered() { gathered.complete(null); }

        @Override public void state(Rtc.State state) {
            connection = state;
            if (state == Rtc.State.FAILED || state == Rtc.State.CLOSED)
                LOOP.execute(() -> links.forEach(l -> l.end(1001, "The connection was lost.")));
        }

        /** Host only: each data channel the friend opens is one socket to the friends' port. */
        @Override public void channel(Rtc.Channel channel) {
            if (!host || !"ws".equals(channel.label())) return;
            if (links.size() >= MAX_LINKS_PER_PEER) {
                LOOP.execute(channel::close);
                return;
            }
            Link link = new Link(this, channel, MAX_FROM_FRIEND);
            link.connectHost(target);
        }

        void close() {
            closed = true;
            LOOP.execute(() -> {
                links.forEach(l -> l.end(1001, "The connection was closed."));
                // a moment for the close messages to leave
                LOOP.schedule(pc::close, 500, TimeUnit.MILLISECONDS);
            });
        }
    }

    // ------------------------------------------------------------------ one socket <-> one data channel

    /** The WebSocket at this end. */
    private interface End {
        void text(String s);
        void close(int code, String reason);
    }

    private static final class Link implements Rtc.ChannelEvents {
        final Peer peer;
        final Rtc.Channel channel;
        final int max;
        private final ByteArrayOutputStream in = new ByteArrayOutputStream();
        private final List<byte[]> waiting = new ArrayList<>();   // sent before the channel opened
        private End end;
        private boolean open, done;

        Link(Peer peer, Rtc.Channel channel, int max) {
            this.peer = peer;
            this.channel = channel;
            this.max = max;
            peer.links.add(this);
            channel.listen(this);
            LOOP.execute(this::checkState);
        }

        void connectHost(URI target) {
            LOOP.execute(() -> {
                end = new HostEnd(this, HTTP.webSocket(target, Duration.ofSeconds(5), new HostSocket(this)));
            });
        }

        /** From the socket at this end to the other computer. LOOP only. */
        void send(String text) {
            if (done) return;
            byte[] b = text.getBytes(StandardCharsets.UTF_8);
            int at = 0;
            do {
                int n = Math.min(CHUNK, b.length - at);
                byte[] part = new byte[n + 1];
                part[0] = at + n < b.length ? MORE : LAST;
                System.arraycopy(b, at, part, 1, n);
                put(part);
                at += n;
            } while (at < b.length);
        }

        /** The socket at this end closed: tell the other computer. LOOP only. */
        void closedHere(int code, String reason) {
            if (done) return;
            byte[] b = (code + ":" + (reason == null ? "" : reason)).getBytes(StandardCharsets.UTF_8);
            byte[] part = new byte[b.length + 1];
            part[0] = CLOSE;
            System.arraycopy(b, 0, part, 1, b.length);
            put(part);
            finish();
        }

        /** The connection is over: close the socket at this end. LOOP only. */
        void end(int code, String reason) {
            if (done) return;
            if (end != null) end.close(code, reason);
            finish();
        }

        private void finish() {
            done = true;
            peer.links.remove(this);
            // only after the other side had time to read the close message
            LOOP.schedule(() -> { if (channel.isOpen()) channel.close(); }, 2, TimeUnit.SECONDS);
        }

        private void put(byte[] part) {
            if (!open) {
                if (waiting.size() < 64) waiting.add(part);
                return;
            }
            try {
                channel.send(part);
            } catch (Exception e) {
                end(1001, "The connection was lost.");
            }
        }

        private void checkState() {
            if (!open && channel.isOpen()) {
                open = true;
                List<byte[]> queued = new ArrayList<>(waiting);
                waiting.clear();
                queued.forEach(this::put);
            } else if (channel.isClosed()) {
                end(1001, "The connection was closed.");
            }
        }

        @Override public void changed() {
            LOOP.execute(this::checkState);
        }

        @Override public void message(byte[] part) {
            LOOP.execute(() -> received(part));
        }

        private void received(byte[] part) {
            if (done || part.length == 0) return;
            if (part[0] == CLOSE) {
                String s = new String(part, 1, part.length - 1, StandardCharsets.UTF_8);
                int colon = s.indexOf(':');
                int code = 1000;
                try { code = Integer.parseInt(s.substring(0, Math.max(colon, 0))); } catch (NumberFormatException e) { /* 1000 */ }
                end(code, s.substring(colon + 1));
                return;
            }
            if (in.size() + part.length - 1 > max) {
                closedHere(1009, "Message too big.");
                if (end != null) end.close(1009, "Message too big.");
                return;
            }
            in.write(part, 1, part.length - 1);
            if (part[0] != LAST) return;
            String text = new String(in.toByteArray(), StandardCharsets.UTF_8);   // Android's stream has no toString(Charset) before 13
            in.reset();
            if (end != null) end.text(text);
        }
    }

    /** Codes a WebSocket may send in a close frame. */
    private static int sendable(int code) {
        return code == 1000 || code >= 3000 && code < 5000 || code == 1001 || code == 1008 || code == 1009 ? code : 1000;
    }

    private static String shortReason(String reason) {
        if (reason == null) return "";
        while (reason.getBytes(StandardCharsets.UTF_8).length > 120) reason = reason.substring(0, reason.length() - 1);
        return reason;
    }

    // ------------------------------------------------------------------ host end: a client of the friends' port

    private static final class HostEnd implements End {
        final Link link;
        private CompletableFuture<Net.WebSocket> chain;   // one send at a time, in order

        HostEnd(Link link, CompletableFuture<Net.WebSocket> socket) {
            this.link = link;
            this.chain = socket;
            socket.whenComplete((w, e) -> { if (e != null) LOOP.execute(() -> link.closedHere(1001, "The room isn't open.")); });
        }

        @Override public void text(String s) {
            chain = chain.thenCompose(w -> w.sendText(s).thenApply(x -> w));
        }

        @Override public void close(int code, String reason) {
            chain = chain.thenCompose(w -> w.sendClose(sendable(code), shortReason(reason)).thenApply(x -> w));
        }
    }

    private record HostSocket(Link link) implements Net.WsListener {
        @Override public void onText(Net.WebSocket w, String text) { LOOP.execute(() -> link.send(text)); }
        @Override public void onClose(Net.WebSocket w, int code, String reason) { LOOP.execute(() -> link.closedHere(code, reason)); }
        @Override public void onError(Net.WebSocket w, Throwable error) { LOOP.execute(() -> link.closedHere(1001, "The connection to the room broke.")); }
    }

    // ------------------------------------------------------------------ friend end: a WebSocket on this computer only

    private static final class GuestListener {
        final int port;

        GuestListener() throws Exception {
            var group = new NioEventLoopGroup(1, r -> {
                Thread t = new Thread(r, "p2p-local");
                t.setDaemon(true);
                return t;
            });
            var server = new ServerBootstrap().group(group).channel(NioServerSocketChannel.class)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override protected void initChannel(SocketChannel ch) {
                            ch.pipeline().addLast(new HttpServerCodec(), new HttpObjectAggregator(16 * 1024), new OriginCheck(),
                                    new WebSocketServerProtocolHandler("/", null, true, MAX_FROM_FRIEND, false, true),
                                    new WebSocketFrameAggregator(MAX_FROM_FRIEND), new LocalFrames());
                        }
                    }).bind(new InetSocketAddress("127.0.0.1", 0)).sync().channel();
            port = ((InetSocketAddress) server.localAddress()).getPort();
        }
    }

    /** Only the app's own page may use the tunnel: another web site's Origin is refused. */
    private static final class OriginCheck extends SimpleChannelInboundHandler<FullHttpRequest> {
        OriginCheck() { super(false); }

        @Override protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
            if (localOrigin(req.headers().get("Origin"))) {
                ctx.fireChannelRead(req);
                return;
            }
            req.release();
            ctx.writeAndFlush(new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.FORBIDDEN))
                    .addListener(ChannelFutureListener.CLOSE);
        }
    }

    static boolean localOrigin(String origin) {
        if (origin == null) return false;
        try {
            String h = URI.create(origin).getHost();
            return "127.0.0.1".equals(h) || "localhost".equals(h) || "[::1]".equals(h);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static final class LocalFrames extends SimpleChannelInboundHandler<WebSocketFrame> {
        private Link link;

        @Override public void userEventTriggered(ChannelHandlerContext ctx, Object event) throws Exception {
            if (event instanceof WebSocketServerProtocolHandler.HandshakeComplete) {
                io.netty.channel.Channel socket = ctx.channel();
                LOOP.execute(() -> open(socket));
            }
            super.userEventTriggered(ctx, event);
        }

        private void open(io.netty.channel.Channel socket) {
            End end = new End() {
                @Override public void text(String s) { socket.writeAndFlush(new TextWebSocketFrame(s)); }
                @Override public void close(int code, String reason) {
                    socket.writeAndFlush(new CloseWebSocketFrame(sendable(code), shortReason(reason))).addListener(ChannelFutureListener.CLOSE);
                }
            };
            Peer p = guestPeer;
            if (p == null || p.dead() || !p.answered || p.links.size() >= MAX_LINKS_PER_PEER) {
                end.close(1001, "No connection to your host. Join again with the game code.");
                return;
            }
            Link l = new Link(p, p.pc.open("ws"), MAX_FROM_HOST);
            l.end = end;
            link = l;
        }

        @Override protected void channelRead0(ChannelHandlerContext ctx, WebSocketFrame frame) {
            if (frame instanceof TextWebSocketFrame t) {
                String s = t.text();
                LOOP.execute(() -> { if (link != null) link.send(s); });
            }
        }

        @Override public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            LOOP.execute(() -> { if (link != null) link.closedHere(1000, ""); });
            super.channelInactive(ctx);
        }
    }
}
