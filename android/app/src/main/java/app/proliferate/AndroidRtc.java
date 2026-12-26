// Proliferate fork (0.7.0): direct connections between friends on Android. GPL-3.0-or-later; see NOTICE.md.
package app.proliferate;

import android.content.Context;

import org.webrtc.DataChannel;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import mtgar.bridge.Rtc;

/**
 * Rtc on Google's WebRTC for Android. It speaks the same protocol as the PC app's library (DesktopRtc), so a phone and a
 * PC connect with the same game codes. Only data channels: no microphone, no camera, no permission for either.
 */
final class AndroidRtc implements Rtc {
    private final PeerConnectionFactory factory;

    AndroidRtc(Context ctx) {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(ctx.getApplicationContext()).createInitializationOptions());
        factory = PeerConnectionFactory.builder().createPeerConnectionFactory();
    }

    @Override public Peer connect(List<Server> servers, boolean onlyTurn, PeerEvents on) {
        List<PeerConnection.IceServer> ice = new ArrayList<>();
        for (Server s : servers) {
            PeerConnection.IceServer.Builder b = PeerConnection.IceServer.builder(s.urls());
            if (s.user() != null) b.setUsername(s.user()).setPassword(s.password());
            ice.add(b.createIceServer());
        }
        PeerConnection.RTCConfiguration c = new PeerConnection.RTCConfiguration(ice);
        c.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        if (onlyTurn) c.iceTransportsType = PeerConnection.IceTransportsType.RELAY;
        PeerConnection pc = factory.createPeerConnection(c, new PeerConnection.Observer() {
            @Override public void onIceGatheringChange(PeerConnection.IceGatheringState s) {
                if (s == PeerConnection.IceGatheringState.COMPLETE) on.gathered();
            }
            @Override public void onConnectionChange(PeerConnection.PeerConnectionState s) {
                on.state(s == PeerConnection.PeerConnectionState.CONNECTED ? State.CONNECTED
                        : s == PeerConnection.PeerConnectionState.FAILED ? State.FAILED
                        : s == PeerConnection.PeerConnectionState.CLOSED ? State.CLOSED : State.WAITING);
            }
            @Override public void onDataChannel(DataChannel d) { on.channel(new Data(d)); }
            @Override public void onSignalingChange(PeerConnection.SignalingState s) {}
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) {}
            @Override public void onIceConnectionReceivingChange(boolean receiving) {}
            @Override public void onIceCandidate(IceCandidate i) {}
            @Override public void onIceCandidatesRemoved(IceCandidate[] i) {}
            @Override public void onAddStream(MediaStream m) {}
            @Override public void onRemoveStream(MediaStream m) {}
            @Override public void onRenegotiationNeeded() {}
        });
        if (pc == null) throw new IllegalStateException("WebRTC refused the connection settings");
        return new Peer() {
            @Override public CompletableFuture<Void> describe(boolean offer) {
                Answer made = new Answer();
                if (offer) pc.createOffer(made, new MediaConstraints());
                else pc.createAnswer(made, new MediaConstraints());
                // not on the library's own thread, which is still inside the callback
                return made.description.thenComposeAsync(s -> set(x -> pc.setLocalDescription(x, s)));
            }
            @Override public String local() { return pc.getLocalDescription().description; }
            @Override public CompletableFuture<Void> remote(boolean offer, String sdp) {
                return set(x -> pc.setRemoteDescription(x, new SessionDescription(offer ? SessionDescription.Type.OFFER : SessionDescription.Type.ANSWER, sdp)));
            }
            @Override public Channel open(String label) { return new Data(pc.createDataChannel(label, new DataChannel.Init())); }
            // closed, not disposed: P2p may still ask a channel for its state
            @Override public void close() { pc.close(); }
        };
    }

    private static CompletableFuture<Void> set(Consumer<SdpObserver> call) {
        Answer a = new Answer();
        call.accept(a);
        return a.set;
    }

    /** One question to the library: a description, or "set". */
    private static final class Answer implements SdpObserver {
        final CompletableFuture<SessionDescription> description = new CompletableFuture<>();
        final CompletableFuture<Void> set = new CompletableFuture<>();
        @Override public void onCreateSuccess(SessionDescription s) { description.complete(s); }
        @Override public void onCreateFailure(String e) { description.completeExceptionally(new IOException(e)); }
        @Override public void onSetSuccess() { set.complete(null); }
        @Override public void onSetFailure(String e) { set.completeExceptionally(new IOException(e)); }
    }

    private static final class Data implements Channel {
        private final DataChannel c;
        Data(DataChannel c) { this.c = c; }
        @Override public String label() { return c.label(); }
        @Override public boolean isOpen() { return c.state() == DataChannel.State.OPEN; }
        @Override public boolean isClosed() { return c.state() == DataChannel.State.CLOSED; }
        @Override public void send(byte[] data) throws IOException {
            if (!c.send(new DataChannel.Buffer(ByteBuffer.wrap(data), true))) throw new IOException("not sent");
        }
        @Override public void close() { c.close(); }
        @Override public void listen(ChannelEvents e) {
            c.registerObserver(new DataChannel.Observer() {
                @Override public void onBufferedAmountChange(long previous) {}
                @Override public void onStateChange() { e.changed(); }
                @Override public void onMessage(DataChannel.Buffer b) {
                    byte[] part = new byte[b.data.remaining()];   // the buffer is only good during this call
                    b.data.get(part);
                    e.message(part);
                }
            });
        }
    }
}
