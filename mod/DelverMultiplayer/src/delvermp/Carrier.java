package delvermp;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * What moves packets between this game and other games, for PacketLink: Steam P2P (SteamCarrier), or in tests
 * a stand-in on this PC with the same shape (StandInCarrier). A carrier knows the others only as peer names.
 *
 * The shape, which both keep and PacketLink relies on: packets, not a stream; each packet arrives whole, once,
 * and in the order sent to that peer (Steam's reliable sends promise this); a packet is at most PACKET bytes;
 * a send can be refused, and is then to be tried again later; nothing blocks; and a peer that has gone may
 * never be reported at all, so silence has to be noticed. Everything is called on the game's thread.
 */
abstract class Carrier {
    /** The largest packet, header included: far under Steam's 1 MB for a reliable packet. */
    static final int PACKET = 64 * 1024;

    static final class Packet {
        final String from;
        final byte[] bytes;
        final int length;

        Packet(String from, byte[] bytes, int length) {
            this.from = from;
            this.bytes = bytes;
            this.length = length;
        }
    }

    /** A peer found gone, and from when it counts (a lobby's word waits a moment for the last packets). */
    static final class Gone {
        final String peer, why;
        /** It counts from then; it was said then (a connection made after that is a new one, not gone). */
        final long from, said;

        Gone(String peer, String why, long from) {
            this.peer = peer;
            this.why = why;
            this.from = from;
            this.said = PacketLink.now();
        }
    }

    /** Peers found gone since last asked. */
    final ConcurrentLinkedQueue<Gone> gone = new ConcurrentLinkedQueue<Gone>();

    /** "over Steam", "over the test stand-in". */
    abstract String name();

    /** Sends one packet to a peer. False when the carrier won't take it now: nothing was sent, try again later. */
    abstract boolean send(String peer, byte[] packet, int length);

    /** The next packet that has arrived, from anyone, or null when none is waiting. Never blocks. */
    abstract Packet receive();

    /** Done with this peer for now. */
    abstract void forget(String peer);

    /** For a host: whether this peer, not yet connected, may start a connection. Asked before a packet of theirs is read as anything. */
    abstract boolean welcome(String peer);

    /** The peer as an Identity id that the carrier itself vouches for, or null. */
    String verifiedId(String peer) {
        return null;
    }

    /** A name for the log and for the player. */
    String describe(String peer) {
        return peer;
    }

    void lost(String peer, String why) {
        gone.add(new Gone(peer, why, 0L));
    }

    /**
     * The peer is gone by some word other than the packets themselves (a lobby saying they left): it counts only
     * after this long, so that what they sent before leaving, already on its way, is read first.
     */
    void lostLater(String peer, String why, long millis) {
        gone.add(new Gone(peer, why, PacketLink.now() + millis));
    }

    /** Once a frame, before packets are read. */
    void frame() {
    }

    /** Host: connections may start (or no longer). */
    void listen(boolean on) {
    }

    /** This game stops hosting or joining: anything pending is let go (links still closing finish on their own). */
    void reset() {
    }
}
