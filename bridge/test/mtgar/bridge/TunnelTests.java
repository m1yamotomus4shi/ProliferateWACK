// Proliferate fork: games through the meeting point (Tunnel.java, tools/meeting-cloudflare/src/tables.js). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import com.google.gson.JsonObject;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiFunction;

/**
 *   tunnelSecrets  two apps and a dishonest meeting point: it learns nothing, and whatever it changes, repeats, drops or invents ends the connection
 *   tunnelRoom     a real room and a friend with only the game code, both going out to the real program; a wrong code; its restart
 *   tunnelBroken   no meeting point: the game code still works, directly; for a stranger's table it does not (that would show our address)
 * tunnelRoom needs "npm install" in tools/meeting-cloudflare and node 22 or newer.
 */
final class TunnelTests {
    private static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static String state() { return Meet.guestState().get("state").getAsString(); }

    /** A meeting point for one host and one friend that does with every message what the test wants. */
    private static final class Crooked implements AutoCloseable {
        final NioEventLoopGroup group = new NioEventLoopGroup(1);
        final int port;
        final List<String> seen = new CopyOnWriteArrayList<>();
        /** (from the host?, text) -> what the other one gets */
        volatile BiFunction<Boolean, String, List<String>> does = (h, t) -> List.of(t);
        volatile io.netty.channel.Channel host, friend;

        Crooked() throws Exception {
            io.netty.channel.Channel s = new ServerBootstrap().group(group).channel(NioServerSocketChannel.class).childHandler(new ChannelInitializer<SocketChannel>() {
                @Override protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(new HttpServerCodec(), new HttpObjectAggregator(65536), new WebSocketServerProtocolHandler("/table", null, false, 1 << 20),
                            new WebSocketFrameAggregator(1 << 20), new SimpleChannelInboundHandler<TextWebSocketFrame>() {
                                @Override protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame f) { said(ctx.channel(), f.text()); }
                                @Override public void channelInactive(ChannelHandlerContext ctx) { if (ctx.channel() == friend) { friend = null; if (host != null) say(host, "C1"); } }
                            });
                }
            }).bind(new InetSocketAddress("127.0.0.1", 0)).sync().channel();
            port = ((InetSocketAddress) s.localAddress()).getPort();
        }

        static void say(io.netty.channel.Channel c, String t) { c.writeAndFlush(new TextWebSocketFrame(t)); }

        private void said(io.netty.channel.Channel c, String t) {
            seen.add(t);
            if (t.equals("P")) say(c, "P");
            else if (t.startsWith("H1 ")) { host = c; say(c, "K"); }
            else if (t.startsWith("G1 ")) { friend = c; say(host, "O1"); say(c, "K"); }
            else if (c == host && t.startsWith("M")) { for (String l : t.substring(1).split("\n")) for (String x : does.apply(true, l.substring(2))) if (friend != null) say(friend, x); }
            else if (c == host && t.startsWith("C")) { if (friend != null) friend.close(); }
            else if (c == friend) for (String x : does.apply(false, t)) say(host, "M1:" + x);
        }

        @Override public void close() { group.shutdownGracefully(0, 1, TimeUnit.SECONDS); }
    }

    /** The host's own port: a room that says back what it hears. */
    private static final class Echo implements AutoCloseable {
        final NioEventLoopGroup group = new NioEventLoopGroup(1);
        final int port;
        final List<String> heard = new CopyOnWriteArrayList<>();

        Echo() throws Exception {
            port = ((InetSocketAddress) new ServerBootstrap().group(group).channel(NioServerSocketChannel.class).childHandler(new ChannelInitializer<SocketChannel>() {
                @Override protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(new HttpServerCodec(), new HttpObjectAggregator(65536), new WebSocketServerProtocolHandler("/r/ROOM42", null, false, 1 << 20),
                            new WebSocketFrameAggregator(1 << 20), new SimpleChannelInboundHandler<TextWebSocketFrame>() {
                                @Override protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame f) { heard.add(f.text()); Crooked.say(ctx.channel(), "back " + f.text()); }
                            });
                }
            }).bind(new InetSocketAddress("127.0.0.1", 0)).sync().channel().localAddress()).getPort();
        }

        @Override public void close() { group.shutdownGracefully(0, 1, TimeUnit.SECONDS); }
    }

    private static Tunnel.Keys keys(String code) throws Exception { return Tunnel.Keys.of(Meet.Secret.of(code)); }

    static void secrets() throws Exception {
        Tunnel.Host host = null;
        try (Crooked point = new Crooked(); Echo echo = new Echo()) {
            String base = "ws://127.0.0.1:" + point.port, code = "K7QM-4TXP-9RBD";
            Tunnel.Keys k = keys(code);
            check(k.room().matches("[0-9a-f]{32}") && !k.room().equals(Meet.Secret.of(code).topic().substring(3)), "the room's number is not the topic of the other service");
            host = new Tunnel.Host(base, k, "ROOM42", echo.port);
            Tunnel.Host h = host;
            OnlineTests.waitFor(() -> h.up, 10000, "the host's line");

            // an honest one first
            OnlineTests.Ws w = join(base, k);
            String big = "long message ".repeat(9000);   // 117 KB: many pieces, two records
            w.send("the secret hand");
            check("back the secret hand".equals(w.next(5000)), "there and back");
            w.send(big);
            check(("back " + big).equals(w.next(8000)), "a long one arrives whole");
            for (int i = 0; i < 200; i++) w.send("n" + i);
            for (int i = 0; i < 200; i++) check(("back n" + i).equals(w.next(5000)), "in order: " + i);
            OnlineTests.Ws two = OnlineTests.Ws.open("ws://127.0.0.1:" + lastPort + "/", "Origin", "http://127.0.0.1:7778");
            two.send("second"); w.send("first");
            check("back second".equals(two.next(5000)) && "back first".equals(w.next(5000)), "two sockets side by side");
            two.abort();
            String all = String.join("\n", point.seen);
            check(!all.contains(code) && !all.contains(code.replace("-", "")) && !all.contains("ROOM42") && !all.contains("secret"), "the meeting point sees neither code, room nor text");
            for (String s : point.seen) for (String l : (s.startsWith("M") ? s.substring(1) : "").split("\n")) if (l.contains(":"))
                check(!new String(Base64.getUrlDecoder().decode(l.substring(l.indexOf(':') + 1)), "ISO-8859-1").matches("(?s).*(ROOM42|secret|long message).*"), "nor inside the text");
            check(point.seen.size() < 200, "200 quick messages are bundled: " + point.seen.size());

            // whoever doesn't know the code gets nowhere, even with the room's number
            refused(() -> Tunnel.join(base, new Tunnel.Keys(k.room(), keys("AAAA-BBBB-CCCC").psk())), "another code's key");

            // and a meeting point that is not honest
            int before = echo.heard.size();
            Map<String, BiFunction<Boolean, String, List<String>>> tricks = new LinkedHashMap<>();
            tricks.put("changed", (fromHost, t) -> List.of(t.substring(0, t.length() - 3) + (t.charAt(t.length() - 3) == 'A' ? 'B' : 'A') + t.substring(t.length() - 2)));
            tricks.put("said twice", (fromHost, t) -> List.of(t, t));
            tricks.put("sent back to who said it", (fromHost, t) -> { Crooked.say(fromHost ? point.host : point.friend, fromHost ? "M1:" + t : t); return List.of(); });
            tricks.put("made up", (fromHost, t) -> List.of(Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[60])));
            tricks.put("not even text", (fromHost, t) -> List.of("***"));
            for (var trick : tricks.entrySet()) for (boolean hosts : new boolean[] {true, false}) {
                point.does = (h2, t) -> List.of(t);
                OnlineTests.Ws x = join(base, k);
                x.send("ok");
                check("back ok".equals(x.next(5000)), "connected");
                int heard = echo.heard.size();
                point.does = (h2, t) -> h2 == hosts ? trick.getValue().apply(h2, t) : List.of(t);
                x.send("attack");
                check(x.waitClosed(8000), trick.getKey() + (hosts ? " (from the host)" : " (from the friend)") + " ends the connection");
                List<String> got = new ArrayList<>(x.in);
                got.remove("back attack");   // (said twice: the first one was right)
                check(got.isEmpty() && echo.heard.subList(heard, echo.heard.size()).stream().allMatch("attack"::equals), "and nothing wrong arrives: " + trick.getKey() + " " + got);
            }
            // one left out: noticed with the next
            point.does = (h2, t) -> List.of(t);
            OnlineTests.Ws x = join(base, k);
            x.send("one"); x.next(5000);
            point.does = (h2, t) -> h2 ? List.of(t) : List.of();
            x.send("lost"); Thread.sleep(300);
            point.does = (h2, t) -> List.of(t);
            x.send("after");
            check(x.waitClosed(8000) && !echo.heard.contains("after") && !echo.heard.contains("lost"), "a message left out ends the connection");
            // an old friend's words said again to the host: a new key each time, so they are worth nothing
            List<String> old = point.seen.stream().filter(s -> !s.startsWith("M") && !s.startsWith("H1") && !s.startsWith("G1") && s.length() > 80).toList();
            int n = echo.heard.size();
            Crooked.say(point.host, "O7");
            for (String s : old.subList(0, 4)) Crooked.say(point.host, "M7:" + s);
            Thread.sleep(500);
            check(echo.heard.size() == n, "an old conversation can't be played again");
        } finally {
            if (host != null) host.close();
        }
    }

    private static int lastPort;

    /** A friend of these keys, and its page's socket. */
    private static OnlineTests.Ws join(String base, Tunnel.Keys k) throws Exception {
        String invite = P2p.tunnelled(Tunnel.join(base, k));
        check(invite.endsWith("/ROOM42"), "the host says its room: " + invite);
        lastPort = Integer.parseInt(invite.replaceAll(".*:(\\d+)/.*", "$1"));
        return OnlineTests.Ws.open("ws://127.0.0.1:" + lastPort + "/", "Origin", "http://127.0.0.1:7778");
    }

    private static void refused(Callable<?> c, String what) throws Exception {
        try { c.call(); } catch (Tunnel.Refused e) { return; }
        check(false, what + " must be refused");
    }

    // ------------------------------------------------------------------ the whole way

    private static AppServer app() throws Exception {
        AppServer app = new AppServer(Files.createTempDirectory("tunnel-test").toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.configureOnline(OnlineTests.freePort(), "127.0.0.1", "");
        return app;
    }

    private static final String ROOM = "{'name':'Hana','format':'commander','deck':{'random':true},'seats':[{'kind':'friend'},{'kind':'ai'}],'lan':true,'online':false,'meet':true}";

    private static String via(OnlineHost on) { return OnlineHost.str(on.hostView().getAsJsonObject("meet"), "via"); }

    private static OnlineTests.Ws lobby(String room, String key) throws Exception {
        OnlineTests.waitFor(() -> !state().equals("connecting") && !state().equals("reconnecting"), 60000, () -> "joining: " + Meet.guestState());
        check(state().equals("connected"), "connected: " + Meet.guestState());
        OnlineTests.Ws l = OnlineTests.Ws.open("ws://" + Meet.guestState().get("invite").getAsString().replace("/" + room, "/r/" + room), "Origin", "http://127.0.0.1:7778");
        l.send(OnlineTests.obj("{'type':'hello','room':'" + room + "','name':'Gus','v':1" + (key == null ? "" : ",'key':'" + key + "'") + "}"));
        return l;
    }

    static void room() throws Exception {
        int port = OnlineTests.freePort();
        Process p = FriendsListTests.point(port);
        if (p == null) return;
        OnlineHost on = app().online();
        WebSocketClientChannel hostTable = null;
        OnlineTests.Table friend = null;
        try {
            MeetTests.fake().posted.clear();
            JsonObject h = on.host(OnlineTests.obj(ROOM));
            String game = h.getAsJsonObject("meet").get("code").getAsString(), room = h.get("code").getAsString();
            OnlineTests.waitFor(() -> via(on).equals("meeting"), 15000, () -> "the host's line: " + on.hostView().get("meet"));
            Meet.join(game, false);
            OnlineTests.Ws lobby = lobby(room, null);
            JsonObject l = lobby.nextOfType("lobby", 15000);
            check(l != null, "in the lobby");
            check(MeetTests.fake().posted.isEmpty(), "the other service was not needed");
            lobby.send(OnlineTests.obj("{'type':'deck','random':true}"));
            check(lobby.nextOfType("deckOk", 15000) != null, "deck accepted");
            lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(on, "Gus") != null && OnlineTests.hostSeat(on, "Gus").get("ready").getAsBoolean(), 8000, "ready");
            JsonObject st = on.start(new JsonObject());
            check(st.has("ws"), "the game started: " + st);
            String token = lobby.nextOfType("start", 10000).get("token").getAsString();
            RandomPolicy hostPolicy = new RandomPolicy(7);
            hostTable = new WebSocketClientChannel(st.get("ws").getAsString(), 1);
            WebSocketClientChannel ht = hostTable;
            Meet.daemon(() -> { JsonObject m; while ((m = ht.receive()) != null) { JsonObject r = hostPolicy.onMessage(m); if (r != null && !r.has("concede")) ht.send(r); } }, "host-table").start();
            String url = "ws://" + Meet.guestState().get("invite").getAsString().replace("/" + room, "/r/" + room);
            OnlineTests.Table t = friend = new OnlineTests.Table("Gus", 11);
            friend.ws = OnlineTests.Ws.open(url, "Origin", "http://127.0.0.1:7778");
            friend.run();
            friend.ws.send("{\"type\":\"join\",\"token\":\"" + token + "\"}");
            OnlineTests.waitFor(() -> t.decisions >= 6 || t.gameOver, 90000, () -> "the friend played, decisions " + t.decisions + ", " + t.lastError);
            check(t.leak == null, "no hidden information: " + t.leak);

            // the meeting point goes away in the middle of the game and comes back: both find each other again by themselves
            FriendsListTests.stop(p);
            OnlineTests.waitFor(() -> t.ws.closeCode >= 0, 15000, "the friend notices");
            p = FriendsListTests.point(port);
            OnlineTests.waitFor(() -> state().equals("connected") && via(on).equals("meeting"), 60000, () -> "together again: " + Meet.guestState() + " " + on.hostView().get("meet"));
            check(MeetTests.fake().posted.isEmpty(), "and still not directly");
            t.lastWelcome = null;
            t.ws = OnlineTests.Ws.open(url, "Origin", "http://127.0.0.1:7778");
            t.ws.send("{\"type\":\"join\",\"token\":\"" + token + "\"}");
            OnlineTests.waitFor(() -> t.lastWelcome != null, 30000, "the same seat again");
            int had = t.decisions;
            OnlineTests.waitFor(() -> t.decisions > had || t.gameOver, 60000, "the game goes on");
            System.out.println("  played " + t.decisions + " decisions through the meeting point, once with its restart in between");

            // strangers: no other way in, and nobody's address given away
            check(!on.strangers(), "a room for friends");
            on.friendsDir = Files.createTempDirectory("tunnel-friends");
            check(!on.friendsApi("table", OnlineTests.obj("{'on':true}")).has("error") && on.strangers(), "open to strangers");
            on.friendsApi("table", OnlineTests.obj("{'on':false}"));
            check(on.strangers(), "who had the code then still has it");
            Meet.Secret s = Meet.Secret.of(game);
            CompletableFuture<JsonObject> said = new CompletableFuture<>();
            Meet.Topic nosy = new Meet.Topic(s, m -> { if (!"o".equals(Meet.text(m, "k"))) said.complete(m); });
            nosy.listening.await(10, TimeUnit.SECONDS);
            nosy.send(Meet.message("o", "abc", "c", "PLF1-whatever"));
            JsonObject answer = said.get(10, TimeUnit.SECONDS);
            nosy.close();
            check("e".equals(Meet.text(answer, "k")) && Meet.text(answer, "m").contains("only through the meeting point"), "a stranger's direct offer gets no address: " + answer);
        } finally {
            if (friend != null) friend.ended = true;
            if (hostTable != null) hostTable.close();
            Meet.leave();
            on.stopHosting("test over");
            P2p.api("stop", null, null);
            FriendsListTests.stop(p);
            System.setProperty("proliferate.meeting", "");
        }
    }

    static void broken() throws Exception {
        MeetTests.fake().posted.clear();
        System.setProperty("proliferate.meeting", "ws://127.0.0.1:" + OnlineTests.freePort());   // nobody there
        OnlineHost on = app().online();
        try {
            JsonObject h = on.host(OnlineTests.obj(ROOM));
            String game = h.getAsJsonObject("meet").get("code").getAsString(), room = h.get("code").getAsString();
            OnlineTests.waitFor(() -> "ready".equals(OnlineHost.str(on.hostView().getAsJsonObject("meet"), "status")), 15000, "the other service");
            Meet.join(game, true);
            OnlineTests.waitFor(() -> state().equals("failed"), 30000, () -> "a stranger's table: " + Meet.guestState());
            check(MeetTests.fake().posted.isEmpty(), "our address was given to nobody");
            Meet.join(game, false);
            OnlineTests.Ws lobby = lobby(room, null);
            check(lobby.nextOfType("lobby", 15000) != null, "a friend comes in directly");
            check(MeetTests.fake().posted.size() == 2, "introduced by the other service");
            lobby.abort();
        } finally {
            Meet.leave();
            on.stopHosting("test over");
            P2p.api("stop", null, null);
            System.setProperty("proliferate.meeting", "");
        }
    }
}
