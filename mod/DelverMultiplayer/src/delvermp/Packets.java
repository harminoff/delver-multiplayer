package delvermp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The PacketLinks of one carrier, driven from Main's frame on the game's thread: every packet that has arrived is
 * read and given to the link of the peer it came from; then each link sends what it has queued, says it is still
 * there, and is checked for silence.
 *
 * Who may talk: a packet from a peer with no link is read and dropped, never looked into, unless this game is
 * hosting, the packet opens a connection, and the carrier welcomes the peer (over Steam: a member of this game's
 * lobby who is this player's Steam friend). A joiner has a link only to the host it chose, so it drops everything
 * else.
 */
final class Packets {
    /** How long a closed link's last packets are given to go before the carrier forgets the peer. */
    private static final long DRAIN = 5000;

    interface Arrivals {
        void arrived(Link link);
    }

    final Carrier carrier;
    final Squeezer squeezer = new Squeezer();
    private final Arrivals arrivals;
    private final Map<String, PacketLink> links = new HashMap<String, PacketLink>();
    /** Closed links, still sending their last packets, and when each closed. */
    private final Map<PacketLink, Long> draining = new HashMap<PacketLink, Long>();
    private boolean accepting;
    private final Map<String, Integer> dropped = new HashMap<String, Integer>();

    Packets(Carrier carrier, Arrivals arrivals) {
        this.carrier = carrier;
        this.arrivals = arrivals;
    }

    /** Host: new connections are welcome (as the carrier allows) or not. */
    void accept(boolean on) {
        accepting = on;
        carrier.listen(on);
    }

    boolean accepting() {
        return accepting;
    }

    /** Joiner: a connection to this peer. Its first packet goes out with the next flush. */
    PacketLink connect(String peer) {
        PacketLink old = links.get(peer);
        if (old != null) old.close();
        PacketLink link = new PacketLink(this, carrier, peer);
        links.put(peer, link);
        Main.log("connecting " + carrier.name() + " to " + carrier.describe(peer));
        return link;
    }

    /** At the start of each frame. */
    void frame() {
        carrier.frame();
        read();
        long now = PacketLink.now();
        for (PacketLink link : new ArrayList<PacketLink>(links.values())) {
            link.upkeep(now);
            if (link.open()) link.flush();
        }
        for (Iterator<Map.Entry<PacketLink, Long>> it = draining.entrySet().iterator(); it.hasNext();) {
            Map.Entry<PacketLink, Long> entry = it.next();
            PacketLink link = entry.getKey();
            link.flush();
            // Done once its last packets are with the carrier and the other side has said so (or is gone).
            if ((link.drained() && link.settled()) || now - entry.getValue() > DRAIN) {
                it.remove();
                if (!links.containsKey(link.peer) && !drainingPeer(link.peer)) carrier.forget(link.peer);
            }
        }
    }

    /** At the end of each frame: what the frame queued goes now, not a frame later. */
    void flush() {
        for (PacketLink link : links.values()) {
            if (link.open()) link.flush();
        }
        squeezer.frameOver();
    }

    /** For PacketLink.finish, which waits on the game's thread: packets are read and handed on, nothing else. */
    void readOnly() {
        read();
    }

    private void read() {
        long now = PacketLink.now();
        List<Carrier.Gone> later = new ArrayList<Carrier.Gone>();
        for (Carrier.Gone gone; (gone = carrier.gone.poll()) != null;) {
            if (gone.from > now) {
                later.add(gone);
                continue;
            }
            PacketLink link = links.get(gone.peer);
            if (link != null && link.opened <= gone.said) link.lose(gone.why);
        }
        carrier.gone.addAll(later);
        for (int i = 0; i < 100000; i++) {
            Carrier.Packet packet = carrier.receive();
            if (packet == null) return;
            route(packet);
        }
    }

    private void route(Carrier.Packet packet) {
        PacketLink link = links.get(packet.from);
        if (link == null) {
            // The last packets of a connection this game had (its CLOSED, say) go to it.
            PacketLink closing = drainingLink(packet.from);
            if (closing != null && !opens(packet)) {
                closing.received(packet.bytes, packet.length);
                return;
            }
            // Anyone else is let in, or not, before anything they sent is looked at.
            if (!accepting) {
                drop(packet.from, "this game is not hosting");
                return;
            }
            if (!carrier.welcome(packet.from)) {
                drop(packet.from, "not let in");
                return;
            }
            if (!opens(packet)) {
                drop(packet.from, "no connection with them");
                return;
            }
            link = start(packet.from);
        } else if (opens(packet) && link.expectSeq > 0) {
            // The other game started a new connection (it was restarted, or left and came back before this one noticed).
            link.lose("The other game connected again");
            if (!accepting || !carrier.welcome(packet.from)) {
                drop(packet.from, "a new connection, not let in");
                return;
            }
            link = start(packet.from);
        }
        link.received(packet.bytes, packet.length);
    }

    private static boolean opens(Carrier.Packet packet) {
        return packet.length >= PacketLink.HEADER && packet.bytes[0] == Link.PACKET_OPEN && PacketLink.getInt(packet.bytes, 1) == 0;
    }

    private PacketLink start(String peer) {
        PacketLink link = new PacketLink(this, carrier, peer);
        links.put(peer, link);
        Main.log("a connection " + carrier.name() + " from " + carrier.describe(peer));
        arrivals.arrived(link);
        return link;
    }

    private boolean drainingPeer(String peer) {
        return drainingLink(peer) != null;
    }

    private PacketLink drainingLink(String peer) {
        PacketLink newest = null;
        long when = Long.MIN_VALUE;
        for (Map.Entry<PacketLink, Long> entry : draining.entrySet()) {
            if (entry.getKey().peer.equals(peer) && entry.getValue() >= when) {
                newest = entry.getKey();
                when = entry.getValue();
            }
        }
        return newest;
    }

    private void drop(String peer, String why) {
        Integer count = dropped.get(peer);
        int now = count == null ? 1 : count + 1;
        dropped.put(peer, now);
        if (now == 1 || now % 100 == 0) Main.log("dropped " + now + " packet(s) from " + carrier.describe(peer) + " unread (" + why + ")");
    }

    /** A link closed (either way): it is no longer the peer's, and its last packets are given a moment to go. */
    void closed(PacketLink link) {
        if (links.get(link.peer) == link) links.remove(link.peer);
        draining.put(link, PacketLink.now());
    }

    /** Stops everything: every link closed, nobody accepted. */
    void closeAll() {
        accept(false);
        for (PacketLink link : new ArrayList<PacketLink>(links.values())) link.close();
        // Their goodbyes go now; Steam may stop soon after (the game closing).
        for (PacketLink link : draining.keySet()) link.flush();
        carrier.reset();
    }

    List<PacketLink> links() {
        return new ArrayList<PacketLink>(links.values());
    }
}
