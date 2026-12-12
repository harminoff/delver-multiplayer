package delvermp;

import com.codedisaster.steamworks.SteamException;
import com.codedisaster.steamworks.SteamID;
import com.codedisaster.steamworks.SteamNetworking;

import java.nio.ByteBuffer;

/**
 * Steam P2P (the old ISteamNetworking in the game's steamworks4j 1.6.0) as a Carrier. Every packet is a reliable
 * send on channel 0; a peer is "steam:" and a SteamID64. Who may open a connection is Steam's to say (a member of
 * this game's lobby and a Steam friend: Steam.mayConnect). All of it runs on the game's thread: Steam's callbacks
 * come in while the game runs them (SteamApi.api.runCallbacks, every frame) and Steam defers what they ask for to
 * its own frame.
 */
final class SteamCarrier extends Carrier {
    static final String PREFIX = "steam:";
    /** Test probes (Steam.probeSelf) use this channel; the game's packets use 0. */
    static final int PROBE_CHANNEL = 1;

    private final Steam steam;
    final SteamNetworking networking;
    private final ByteBuffer out = ByteBuffer.allocateDirect(PACKET);
    private final ByteBuffer in = ByteBuffer.allocateDirect(PACKET);
    private long sent, refused, received, oversized;

    SteamCarrier(Steam steam, SteamNetworking networking) {
        this.steam = steam;
        this.networking = networking;
    }

    static String peer(long steamId) {
        return PREFIX + steamId;
    }

    static long steamId(String peer) {
        if (peer == null || !peer.startsWith(PREFIX)) return 0L;
        try {
            return Long.parseLong(peer.substring(PREFIX.length()));
        } catch (NumberFormatException notOne) {
            return 0L;
        }
    }

    @Override
    String name() {
        return "over Steam";
    }

    @Override
    String describe(String peer) {
        return steam.nameOf(steamId(peer)) + " (Steam " + steamId(peer) + ")";
    }

    @Override
    boolean send(String peer, byte[] packet, int length) {
        if (length > PACKET || length < 1) throw new IllegalArgumentException("a packet of " + length + " bytes (at most " + PACKET + ")");
        long id = steamId(peer);
        if (id == 0L) return true;
        out.clear();
        out.put(packet, 0, length);
        out.flip();
        try {
            if (networking.sendP2PPacket(SteamID.createFromNativeHandle(id), out, SteamNetworking.P2PSend.Reliable, 0)) {
                sent++;
                return true;
            }
        } catch (SteamException problem) {
            Main.log("Steam would not send a packet: " + problem.getMessage());
        }
        refused++;
        return false;
    }

    @Override
    Packet receive() {
        while (true) {
            int size = networking.isP2PPacketAvailable(0);
            if (size <= 0) return null;
            ByteBuffer into = size <= PACKET ? in : ByteBuffer.allocateDirect(size);
            into.clear();
            SteamID from = new SteamID();
            int got;
            try {
                got = networking.readP2PPacket(from, into, 0);
            } catch (SteamException problem) {
                Main.log("Steam would not hand over a packet: " + problem.getMessage());
                return null;
            }
            if (got <= 0) return null;
            if (got > PACKET) {
                // Not one of ours; read so it is gone, and dropped.
                if (++oversized == 1 || oversized % 100 == 0) Main.log("dropped " + oversized + " oversized Steam packet(s) unread, the last of " + got + " bytes from " + from.getNativeHandle());
                continue;
            }
            byte[] bytes = new byte[got];
            into.get(bytes);
            received++;
            return new Packet(peer(from.getNativeHandle()), bytes, got);
        }
    }

    @Override
    void forget(String peer) {
        long id = steamId(peer);
        if (id == 0L) return;
        networking.closeP2PSessionWithUser(SteamID.createFromNativeHandle(id));
        Main.log("closed the Steam P2P session with " + describe(peer) + " (Steam packets this game: " + sent + " sent, " + refused + " refused, " + received + " received)");
    }

    @Override
    boolean welcome(String peer) {
        return steam.mayConnect(steamId(peer), true);
    }

    @Override
    String verifiedId(String peer) {
        long id = steamId(peer);
        return id == 0L ? null : Steam.identityOf(id);
    }

    @Override
    void reset() {
        steam.forgetRequests();
    }
}
