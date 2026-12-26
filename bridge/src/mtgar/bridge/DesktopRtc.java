// Proliferate fork (0.7.0): Rtc on webrtc-java, for the PC app. GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import dev.onvoid.webrtc.*;
import dev.onvoid.webrtc.media.audio.AudioDeviceModule;
import dev.onvoid.webrtc.media.audio.AudioLayer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Loaded by reflection (Platform.rtc): the Android app is built without this file. */
final class DesktopRtc implements Rtc {
    // only data: a PC without a sound device can connect too
    private final PeerConnectionFactory factory = new PeerConnectionFactory(new AudioDeviceModule(AudioLayer.kDummyAudio));

    @Override public Peer connect(List<Server> servers, boolean onlyTurn, PeerEvents on) {
        RTCConfiguration c = new RTCConfiguration();
        for (Server from : servers) {
            RTCIceServer s = new RTCIceServer();
            s.urls.addAll(from.urls());
            if (from.user() != null) {
                s.username = from.user();
                s.password = from.password();
            }
            c.iceServers.add(s);
        }
        if (onlyTurn) c.iceTransportPolicy = RTCIceTransportPolicy.RELAY;
        RTCPeerConnection pc = factory.createPeerConnection(c, new PeerConnectionObserver() {
            @Override public void onIceCandidate(RTCIceCandidate candidate) {}
            @Override public void onIceGatheringChange(RTCIceGatheringState s) { if (s == RTCIceGatheringState.COMPLETE) on.gathered(); }
            @Override public void onConnectionChange(RTCPeerConnectionState s) {
                on.state(switch (s) {
                    case CONNECTED -> State.CONNECTED;
                    case FAILED -> State.FAILED;
                    case CLOSED -> State.CLOSED;
                    default -> State.WAITING;
                });
            }
            @Override public void onDataChannel(RTCDataChannel c) { on.channel(new Data(c)); }
        });
        return new Peer() {
            @Override public CompletableFuture<Void> describe(boolean offer) {
                CompletableFuture<RTCSessionDescription> made = new CompletableFuture<>();
                CreateSessionDescriptionObserver o = new CreateSessionDescriptionObserver() {
                    @Override public void onSuccess(RTCSessionDescription s) { made.complete(s); }
                    @Override public void onFailure(String e) { made.completeExceptionally(new IOException(e)); }
                };
                if (offer) pc.createOffer(new RTCOfferOptions(), o);
                else pc.createAnswer(new RTCAnswerOptions(), o);
                return made.thenComposeAsync(s -> set(x -> pc.setLocalDescription(s, x)));
            }
            @Override public String local() { return pc.getLocalDescription().sdp; }
            @Override public CompletableFuture<Void> remote(boolean offer, String sdp) {
                return set(x -> pc.setRemoteDescription(new RTCSessionDescription(offer ? RTCSdpType.OFFER : RTCSdpType.ANSWER, sdp), x));
            }
            @Override public Channel open(String label) { return new Data(pc.createDataChannel(label, new RTCDataChannelInit())); }
            @Override public void close() { pc.close(); }
        };
    }

    private static CompletableFuture<Void> set(java.util.function.Consumer<SetSessionDescriptionObserver> call) {
        CompletableFuture<Void> f = new CompletableFuture<>();
        call.accept(new SetSessionDescriptionObserver() {
            @Override public void onSuccess() { f.complete(null); }
            @Override public void onFailure(String e) { f.completeExceptionally(new IOException(e)); }
        });
        return f;
    }

    private record Data(RTCDataChannel c) implements Channel {
        @Override public String label() { return c.getLabel(); }
        @Override public boolean isOpen() { return c.getState() == RTCDataChannelState.OPEN; }
        @Override public boolean isClosed() { return c.getState() == RTCDataChannelState.CLOSED; }
        @Override public void send(byte[] data) throws Exception { c.send(new RTCDataChannelBuffer(ByteBuffer.wrap(data), true)); }
        @Override public void close() { c.close(); }
        @Override public void listen(ChannelEvents e) {
            c.registerObserver(new RTCDataChannelObserver() {
                @Override public void onBufferedAmountChange(long previous) {}
                @Override public void onStateChange() { e.changed(); }
                @Override public void onMessage(RTCDataChannelBuffer buffer) {
                    byte[] part = new byte[buffer.data.remaining()];   // the buffer is only good during this call
                    buffer.data.get(part);
                    e.message(part);
                }
            });
        }
    }
}
