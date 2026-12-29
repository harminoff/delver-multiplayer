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
    /**
     * 8 (from protocol 6): the mod check (Mods). MODS, host to a joiner that asked to join, before the host's
     * answer (REFUSE, ROOM or WELCOME): the host's mods that change the game, in Mods' text form, UTF-8. Read by
     * Session while it asks (never by Main): checked with Mods.parse, and a list that does not read is logged and
     * left out. The joiner's own list is at the end of its HELLO.
     */
    static final byte MODS = 8;
    /**
     * 9: FLOORS, host to a joiner, right before a LEVEL that Custom Game made one of floors (Floors): its layout,
     * UTF-8. Sent only to a game whose HELLO said it knows FLOORS; one that never had it takes the level as a plain one.
     */
    static final byte FLOORS = 9;
    /**
     * 10 and 11: how long a message takes there and back (Meter), between the host and each joiner, asked by either
     * once a second in a level. PING: a long, the asker's own clock. PONG, the answer, sent at once: that long again,
     * then how the answering game is doing since it last answered: frames a second, its slowest frame and its longest
     * wait for the asker's position, in ms (three shorts). A game that does not know these takes no notice, and is
     * logged as not answering.
     */
    static final byte PING = 10, PONG = 11;
    /**
     * 5 to 7 (from protocol 5): more than two players. Every joiner has one connection, to the host; joiners never
     * talk to each other directly, the host passes on what one says to the others.
     *
     * ROSTER, host to every joiner: who is in the session, sent whenever that changes (someone comes or goes,
     * changes figure). A byte count, then for each player (the host and every joiner, the receiver too): a byte
     * slot, the name (UTF), the figure (UTF). Never an Identity or Steam id: other players get a name only. Dealt
     * with at once, in menus too. New fields would go after the list.
     *
     * FROM, host to a joiner: a message another player's game sent, passed on. A byte slot (whose it was), a byte
     * type, then that message's body. Main unwraps it; a feature sees the message with from set to that Peer.
     * Only the types relayed() or direct() names are ever wrapped, and a joiner drops a FROM of any other type (so
     * a message of the host's world is only ever from the host).
     *
     * TO, joiner to host: a message meant for one other player. A byte slot (whose it is), a byte type, then the
     * body. For slot 0 the host takes it as a message to itself; for a joiner's slot, the host sends it on to them
     * as FROM. Only types direct() names are let through; anything else is dropped.
     */
    static final byte ROSTER = 5, FROM = 6, TO = 7;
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
     * 26: VOICES, host to joiner (from 0.5.1): the host's monsters were alerted, swung, called out or fled this
     * frame, so the joiner's copies make the same sound (Voices). A game that does not know it hears none.
     */
    static final byte MIRROR_VOICES = 26;
    /**
     * 27 to 30: corpses (Corpses, from 0.5.3). CORPSES, host to joiner: every corpse in the level, its number, place,
     * health and flame. CORPSE_HIT, joiner to host: what this player did to one. CORPSE_ASK, joiner to host: this
     * game has no such corpse; CORPSE, the answer, the corpse whole. Each starts with the host's count of levels
     * shared (Mirror's). A game that does not know these takes no notice, and its corpses are its own.
     */
    static final byte CORPSES = 27, CORPSE_HIT = 28, CORPSE_ASK = 29, CORPSE = 30;
    /**
     * 31: SHORT, host to joiner (from 0.6.3): what MIRROR_STATE says, in far fewer bytes (Shorthand). Sent in its place,
     * and only to a game whose HELLO says it knows it.
     */
    static final byte MIRROR_SHORT = 31;
    /**
     * 32 to 35: quick messages (QuickMessages), a number from a short fixed list, never text: each game shows its
     * own words for it. SAY, joiner to host: this player says number N (a byte). SAID, host to joiners: the
     * player in slot S says N (two bytes; S 0 for the host's own player). The host takes a joiner's SAY, checks
     * the number and how often that player speaks, and passes it on as SAID to every other joiner: never
     * through relayed(), so the limit holds before anything goes on. 34 and 35 are kept for quick messages
     * too. A game that does not know these takes no notice.
     */
    static final byte SAY = 32, SAID = 33;
    /**
     * 48 to 63: the stairs rule (PartyStairs) and knocked-down players (Downed). DOWNED, each game of its own
     * player: up, knocked down or out, the seconds left and allowed, the knock-downs this run, and whether a
     * revive has stopped the countdown. READY, each game: what its player is at (kind, x, y), then (from 0.3.4)
     * a byte for the orb: in the pack (1), the escape has begun (2), the stairs up are the way out (4, the host's
     * word), this game knows the door out of the dungeon (8, from 0.5.3). REVIVING, reviver to knocked-down: the seconds Use has been held (0
     * when let go). REVIVE, reviver to knocked-down: held long enough, get up. ALL_DOWN, host to joiner:
     * nobody is left standing. AT, host to joiner: a warp at x, y fired with the joiner where it is set off,
     * so the joiner is at it (a game that does not know AT takes no notice).
     */
    static final byte READY = 48, GO = 49, RESEND = 50, REVIVING = 51, DOWNED = 52, REVIVE = 53, ALL_DOWN = 54, AT = 55;
    /** 56: Victory. This game has come to its win screen (no body): a joiner to the host, the host to every joiner. From 0.5.3. */
    static final byte WON = 56;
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
     * GOLD, host to joiner: gold for this player, from 0.5.3 only a gift from another player. PAY (from 0.5.3),
     * joiner to host: gold this player gives another; host to joiner: whether it was done. A host that does not
     * know PAY never answers, and the giver has the gold back.
     */
    static final byte LOOT_MANIFEST = 96, LOOT_REPORT = 97, LOOT_SPAWN = 98, LOOT_DESPAWN = 99, LOOT_STATE = 100, LOOT_ASK = 101,
            LOOT_TAKE = 102, LOOT_GIVE = 103, LOOT_REFUSE = 104, LOOT_DROP = 105, LOOT_PLACED = 106, LOOT_RETURNED = 107,
            LOOT_GOLD = 108, LOOT_GOT = 109, LOOT_PAY = 110, LOOT_TEST = 111;
    /**
     * 64 to 79: things in flight (Flight), each game of its own side's: arrows, spells, monsters' missiles, lit
     * bombs, the joiner's thrown items. SPAWN, the thing whole as it first flies; STATE, where each is and its
     * speed, twenty times a second; GONE, it ended (a hit, a burst) or came to rest; BOOM, an explosion that no
     * flight ended in, as a place and a colour (and from 0.5.3, when it was a player's bomb in the hand or a potion
     * that broke at once, its damage, reach, push, kind and potion type: 14 bytes at the end). Each starts with the host's count of levels shared (Mirror's).
     * A game that does not know these (0.3.3 and before) takes no notice and shows nothing in flight. FLAMES (from
     * 0.5.3), the flames a Fire Bomb of that side's left on the floor, all of them each time; an older game takes
     * no notice, and an older host does not pass it on.
     */
    static final byte FLY_SPAWN = 64, FLY_STATE = 65, FLY_GONE = 66, FLY_BOOM = 67, FLY_FLAMES = 68;
    /** 80 to 95: Fixtures, the level's doors, buttons, movers, spikes and breakables (the host's in both games). */
    static final byte FIX_MANIFEST = 80, FIX_REPORT = 81, FIX_SPAWN = 82, FIX_GONE = 83, FIX_STATE = 84, FIX_ASK = 85,
            FIX_USE = 86, FIX_HIT = 87, FIX_USED = 88;
    /**
     * 93: FIX_FIRE, host to joiner (from 0.5.3): every flame on the level's numbered doors and breakables (Burning).
     * A game that does not know it takes no notice. From 0.5.3 FIX_HIT ends with a byte, how many flames the blow
     * lit in the joiner's game, which an older host never reads.
     */
    static final byte FIX_FIRE = 93;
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

    /**
     * The types the host passes on, as FROM, to every other joiner when a joiner sends them (the host also deals
     * with them itself). They are the messages "each game of its own player": what one player's game says about
     * that player, which every other game wants to hear. The host's own are sent to every joiner by Main.send as
     * any message is.
     *
     *   POSITION   where the player is, how they look and attack (Main shows every player)
     *   DOWNED     the player is up, knocked down or out, and their countdown (everyone may revive anyone)
     *   READY      what the player waits at, and the orb (the stairs wait for everyone)
     *   FLY_SPAWN, FLY_STATE, FLY_GONE, FLY_BOOM, FLY_FLAMES   what the player has in flight (everyone sees it)
     *
     * Not passed on, by what they mean:
     *   FIGURE     the host takes it into the ROSTER instead, which goes to everyone
     *   LEVEL, FLOORS, HIT, HURT, PUSH, AFFLICT, MOVED, MIRROR_*, FIX_* (but those below), ECHO_*, LOOT_* (but those below),
     *              GO, AT, ALL_DOWN: the host's world, host to joiner only
     *   WON        the host's game wins too, and then says so itself
     *   MIRROR_REPORT, MIRROR_ASK, MIRROR_HURT, MIRROR_LOOT, FIX_REPORT, FIX_ASK, FIX_USE, FIX_HIT, LOOT_REPORT,
     *   LOOT_ASK, LOOT_TAKE, LOOT_DROP, LOOT_PAY, LOOT_GOT (a joiner has the item it was given), RESEND: a joiner asking the host, or telling it what it did to the host's
     *              world; the host's answer is the host's to send (to that joiner, or to all)
     *   REVIVING, REVIVE: meant for one player, the one being revived: sent with Main.sendTo (TO, see direct)
     *   LOOT_TEST  a test's script between two games
     *   HELLO ... ROOM (Session's): between the host and one joiner
     *   ROSTER, FROM, TO, the packet types: Main's and PacketLink's own
     */
    static boolean relayed(byte type) {
        return type == POSITION || type == DOWNED || type == READY || (type >= FLY_SPAWN && type <= FLY_FLAMES);
    }

    /**
     * The types a joiner may send to one other player through the host (Main.sendTo, as TO; the host checks):
     * REVIVING and REVIVE, the reviver to the one they revive. A type added here must be one the receiving
     * feature takes from a joiner (checking from), never one of the host's world.
     */
    static boolean direct(byte type) {
        return type == REVIVING || type == REVIVE;
    }

    /** The most a message passed on (FROM) may carry; far more than any of the types above needs. */
    static final int RELAY_LARGEST = 1024 * 1024;

    /** Whether the host may pass on a message of this type and length, as relayed or direct. */
    static boolean passable(byte type, int length) {
        if (!relayed(type) && !direct(type)) return false;
        if (length < 0 || length > RELAY_LARGEST) return false;
        if (type == POSITION) return length >= 20 && length <= 64;
        return true;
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

    /** For Meter: bytes of messages sent by this game on any connection, by type, before compression. Game thread only. */
    static final long[] SENT = new long[128];

    static void count(byte type, int length) {
        if (type >= 0) SENT[type] += length;
    }

    /** For Meter and the log: bytes sent and received on this connection, and sends the carrier refused for a while. */
    volatile long wireOut, wireIn;
    long refusals;

    /** How many messages (or packets) are queued and not yet handed on. */
    abstract int waiting();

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
