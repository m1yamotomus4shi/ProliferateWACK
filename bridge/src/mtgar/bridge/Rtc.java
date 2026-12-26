// Proliferate fork (0.7.0): the WebRTC library under P2p. GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * What P2p needs of a WebRTC library, so the PC app and the Android app share everything above it (codes, tunnel, game
 * codes) and can play with each other:
 *
 *   desktop   DesktopRtc: webrtc-java (tools/webrtc)
 *   Android   app.proliferate.AndroidRtc: Google's own Android library (Platform.setRtc)
 *
 * Callbacks come on the library's threads and may not call back into it: P2p hands them over to its own thread.
 */
public interface Rtc {
    /** The state of a connection. */
    enum State { WAITING, CONNECTED, FAILED, CLOSED }

    /** A STUN server (no user) or a TURN server. */
    record Server(List<String> urls, String user, String password) {}

    interface PeerEvents {
        void state(State s);
        /** Every address of this device is in local() now. */
        void gathered();
        /** The other side opened a channel. */
        void channel(Channel c);
    }

    interface Peer {
        /** Makes the offer (or the answer to remote()) and starts looking for this device's addresses. */
        CompletableFuture<Void> describe(boolean offer);
        /** The offer or answer with the addresses found so far. */
        String local();
        /** The other side's offer or answer; fails when it can't be used. */
        CompletableFuture<Void> remote(boolean offer, String sdp);
        /** A channel for messages, in order and without loss. */
        Channel open(String label);
        void close();
    }

    interface ChannelEvents {
        /** Opened or closed: ask isOpen() / isClosed(). */
        void changed();
        void message(byte[] data);
    }

    interface Channel {
        String label();
        boolean isOpen();
        boolean isClosed();
        /** One binary message; throws when the connection is gone. */
        void send(byte[] data) throws Exception;
        void listen(ChannelEvents e);
        void close();
    }

    /** onlyTurn = no direct connection, only through a TURN server. */
    Peer connect(List<Server> servers, boolean onlyTurn, PeerEvents events);
}
