package delvermp;

/**
 * One connection to the other player, whatever carries it. The game's thread never waits on the network:
 * it queues messages to send and polls for ones received. A message is a type and a body.
 *
 * Two kinds exist: SocketLink, a TCP socket (LAN, a forwarded port, and most tests), and PacketLink, the same
 * messages cut into packets for Steam P2P (or, in tests, a stand-in carrier with Steam's shape). Nothing outside
 * them knows which one it has.
 */
abstract class Link {
    /**
     * Message types. 1 to 15 are Main's and the first features'; each later feature takes a range of its
     * own and says so here, so two never pick the same number.
     */
    static final byte LEVEL = 1, POSITION = 2, HIT = 3;
    /**
     * FIGURE, each game of its own player: the name of the figure they chose to be drawn as (Figure), UTF-8. Sent
     * as soon as the two games are connected and again whenever the choice changes; dealt with at once, in
     * menus too. A game that does not know FIGURE (0.3.2 and before) takes no notice and keeps showing the thief,
     * and a name the receiving game does not offer is shown as the thief.
     */
    static final byte FIGURE = 4;
    /** 16 to 39: Mirror, the host's monsters (and later its other entities) shown in the joiner's game. */
    static final byte MIRROR_MANIFEST = 16, MIRROR_REPORT = 17, MIRROR_SPAWN = 18, MIRROR_DESPAWN = 19, MIRROR_STATE = 20,
            MIRROR_ASK = 21;
    /**
     * 22 to 24: fighting the host's monsters (Fight). HURT, joiner to host: what the joiner's game did to its copy
     * of a monster. DIED, host to joiner: a monster died, with the experience it gave. LOOT, joiner to host:
     * something the joiner's game put in a copy's loot (an arrow that stuck).
     */
    static final byte MIRROR_HURT = 22, MIRROR_DIED = 23, MIRROR_LOOT = 24;
    /**
     * 25: AILMENTS, host to joiner (from 0.3.5): the status effects the host's monsters carry (burning,
     * poisoned, ...), so the joiner's game shows them (Ailments). A game that does not know it shows none.
     */
    static final byte MIRROR_AILMENTS = 25;
    /**
     * 48 to 63: the stairs rule (PartyStairs) and knocked-down players (Downed). DOWNED, each game of its own
     * player: up, knocked down or out, the seconds left and allowed, the knock-downs this run, and whether a
     * revive has stopped the countdown. READY, each game: what its player is at (kind, x, y), then (from 0.3.4)
     * a byte for the orb: in the pack (1), the escape has begun (2). REVIVING, reviver to knocked-down: the seconds Use has been held (0
     * when let go). REVIVE, reviver to knocked-down: held long enough, get up. ALL_DOWN, host to joiner:
     * nobody is left standing. AT, host to joiner: a warp at x, y fired with the joiner where it is set off,
     * so the joiner is at it (a game that does not know AT takes no notice).
     */
    static final byte READY = 48, GO = 49, RESEND = 50, REVIVING = 51, DOWNED = 52, REVIVE = 53, ALL_DOWN = 54, AT = 55;
    /**
     * 40 to 47: Monsters. HURT is damage already decided (a monster's arrow or spell, an explosion). From
     * 0.3.6, host to joiner: PUSH, what the host's world did to move the joiner (a monster's knockback, the
     * push of an explosion); AFFLICT, a status effect put on the joiner (an explosion that slows or poisons);
     * MOVED, a teleport trap sent the joiner elsewhere. A game that does not know these takes no notice.
     */
    static final byte HURT = 40, PUSH = 41, AFFLICT = 42, MOVED = 43;
    /**
     * 96 to 111: Loot, the items lying in the shared level. TAKE is the joiner asking for one, GIVE and
     * REFUSE the host's answer; DROP is an item the joiner put down, PLACED and RETURNED the host's answer.
     */
    static final byte LOOT_MANIFEST = 96, LOOT_REPORT = 97, LOOT_SPAWN = 98, LOOT_DESPAWN = 99, LOOT_STATE = 100, LOOT_ASK = 101,
            LOOT_TAKE = 102, LOOT_GIVE = 103, LOOT_REFUSE = 104, LOOT_DROP = 105, LOOT_PLACED = 106, LOOT_RETURNED = 107,
            LOOT_GOLD = 108, LOOT_TEST = 111;
    /**
     * 64 to 79: things in flight (Flight), each game of its own side's: arrows, spells, monsters' missiles, lit
     * bombs, the joiner's thrown items. SPAWN, the thing whole as it first flies; STATE, where each is and its
     * speed, twenty times a second; GONE, it ended (a hit, a burst) or came to rest; BOOM, an explosion that no
     * flight ended in, as a place and a colour. Each starts with the host's count of levels shared (Mirror's).
     * A game that does not know these (0.3.3 and before) takes no notice and shows nothing in flight.
     */
    static final byte FLY_SPAWN = 64, FLY_STATE = 65, FLY_GONE = 66, FLY_BOOM = 67;
    /** 80 to 95: Fixtures, the level's doors, buttons, movers, spikes and breakables (the host's in both games). */
    static final byte FIX_MANIFEST = 80, FIX_REPORT = 81, FIX_SPAWN = 82, FIX_GONE = 83, FIX_STATE = 84, FIX_ASK = 85,
            FIX_USE = 86, FIX_HIT = 87, FIX_USED = 88;
    /**
     * 89 to 92: Echoes, host to joiner (from 0.3.5): what the host's level did that the joiner's game holds
     * back and so would never see or hear. FIRED, a numbered button or trigger went off (its sound, its
     * message, and the one-shot particle emitters it sets off); MOVER, a numbered mover started or stopped
     * (its sounds); SOUND, a sound of the level's own at a place (a trap clicking); LIGHT, a linked light or
     * repeating particle emitter is now on or off (whatever switched it). A game that does not know these
     * takes no notice.
     */
    static final byte ECHO_FIRED = 89, ECHO_MOVER = 90, ECHO_SOUND = 91, ECHO_LIGHT = 92;
    /**
     * 112 to 119: the co-op run and who is in it (Session). HELLO, joiner to host: who is asking to join.
     * WELCOME and REFUSE, the host's answer (with the joiner's character if the run has one). CHARACTER,
     * joiner to host: the joiner's character as the game would save it; SAVED, the host's word that it is
     * kept. BYE, joiner to host: leaving on purpose. END, host to joiner: the session is over, and why.
     * These are dealt with at once, in menus too, not held until a level is being played. ROOM (from 0.3.5),
     * both ways while the host's waiting room is open, before any WELCOME: host to joiner, what the room shows
     * (the host's name and figure, the run, whether the joiner is ready and in the run already); joiner to
     * host, whether they are ready and their figure. A joiner is sent ROOM only if its HELLO says it knows it.
     */
    static final byte HELLO = 112, WELCOME = 113, REFUSE = 114, CHARACTER = 115, SAVED = 116, BYE = 117, END = 118, ROOM = 119;
    /**
     * 120 to 127: PacketLink's own packets, never handed to the game as messages. They are the first byte of a
     * packet, not of a message: OPEN starts a connection, DATA carries messages, ALIVE says "still here" when
     * there is nothing else to send, CLOSE says this side is closing (CLOSED answers it, so finish() knows
     * everything before it arrived).
     */
    static final byte PACKET_OPEN = 120, PACKET_DATA = 121, PACKET_ALIVE = 122, PACKET_CLOSE = 123, PACKET_CLOSED = 124;

    static boolean isSession(byte type) {
        return type >= 112 && type <= 119;
    }

    /** Levels run to a few megabytes; anything far past that is not ours. */
    static final int LARGEST = 64 * 1024 * 1024;

    static final class Message {
        final byte type;
        final byte[] body;
        /** For SocketLink.finish(): not sent, only counted down when everything queued before it has gone. */
        final java.util.concurrent.CountDownLatch sent;

        Message(byte type, byte[] body) {
            this(type, body, null);
        }

        Message(byte type, byte[] body, java.util.concurrent.CountDownLatch sent) {
            this.type = type;
            this.body = body;
            this.sent = sent;
        }
    }

    /** Queues a message to send; quietly does nothing once closed. Game thread only. */
    abstract void send(byte type, byte[] body);

    /** The next message received, or null when there is none waiting. Messages received before a close stay. */
    abstract Message poll();

    abstract boolean open();

    /**
     * Closes once everything already queued has gone (for a PacketLink: has arrived), waiting on this thread at
     * most this long: for a last word (a character, "the session is over") before a game closes or leaves.
     */
    abstract void finish(long millis);

    abstract void close();

    /** Why it closed, in words for the player, when something other than this game closed it; else null. */
    String why() {
        return null;
    }

    /**
     * Who is at the other end as the carrier itself vouches for it (a Steam id, as an Identity id), or null
     * when the carrier can't say (a socket, the test stand-in).
     */
    String verifiedId() {
        return null;
    }

    /** For the log and the player: "over Steam", "by socket"... */
    abstract String carrierName();
}
