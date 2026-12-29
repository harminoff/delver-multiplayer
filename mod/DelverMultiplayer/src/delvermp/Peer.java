package delvermp;

import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.game.Game;

/**
 * One other player in the session, as this game knows them. Main keeps the list (Main.peers()), ordered by
 * slot; this game's own player is never in it.
 *
 * Slots: the host is 0; the host gives each joiner the lowest free number from 1 when it welcomes them
 * (Session.partySize, at most Session.MAX_PLAYERS, bounds how many there are; nothing here does). A slot is freed when its player goes and
 * may be given to someone else later, so a feature that keeps something about a player keeps it by Peer (the
 * object; a player who leaves and comes back is a new Peer) and forgets it in Feature.left.
 *
 * Main writes the fields as messages arrive; features read them through the methods, and never change them.
 * Where a player is (x, y, z, rot) means something only while here() is true: it is the last word their
 * game sent, and stays as it was when they leave the level.
 *
 * On the host each Peer is one connection (link); on a joiner only the host's Peer has one, and every other
 * player's messages come through the host (Link.FROM).
 */
final class Peer {
    private final Main main;
    /** The player's number in this session (0 to 255; the host is 0). */
    final int slot;
    /** What they are called, and the figure they are drawn as (Figure.NAMES). */
    String name = "", figure = Figure.DEFAULT;

    // Host only (null and unused on a joiner, except link, which a joiner has for the host's Peer).
    /** The connection to them: on the host, every joiner's; on a joiner, the host's only. */
    final Link link;
    /** Who they are (Identity), host only. Never sent to anyone. */
    final String id;
    /** Host: the level is to be sent to them alone at the next chance. */
    boolean levelOwed;

    // Where they are, as their game last said (Link.POSITION, and PLACES from the host).
    boolean known;
    /** The host's number for the shared level they are in, or 0 when in none. */
    int level;
    float x, y, z, rot;
    /** Where their stand-in was drawn when their last position came, how long ago that is, and how long such a step takes. */
    float fromX, fromY, fromZ, sinceMove = 99f, step = 0.05f;
    boolean moved;
    /** Winding up an attack, and their count of attacks (wraps at 256). */
    boolean winding;
    int attacks;
    /** Host: how many times they have said where they are; their last word, until it has gone to the others; whether it named another level. */
    int placesSaid;
    int[] placeNews;
    boolean levelNews;
    /** Host: what they have been told of where everyone else is (Link.PLACES). */
    Shorthand.Said placesTold = new Shorthand.Said();
    /** Host: their READY and DOWNED as last passed on, and when (Main.news). */
    final byte[][] passed = new byte[2][];
    final long[] passedAt = new long[2];
    /** Seconds since their position last changed. */
    float still = 99f;

    // How this game shows them.
    Sprite standIn;
    final Figure look = new Figure();
    final NameTag tag = new NameTag();

    /** How the connection to them is doing (Meter). */
    final Meter.Line line = new Meter.Line();

    // Messages from them that could not be read (counted per player, see Main.badMessage).
    int badMessages;
    long badSince;
    /** Joiner: this other joiner sent too much that could not be read; what comes from them is dropped. */
    boolean muted;

    Peer(Main main, int slot, Link link, String id, String name, String figure) {
        this.main = main;
        this.slot = slot;
        this.link = link;
        this.id = id;
        if (name != null) this.name = name;
        if (figure != null) this.figure = figure;
    }

    /** The player's number in this session: 0 for the host, 1 and up for joiners. */
    int slot() {
        return slot;
    }

    boolean isHost() {
        return slot == 0;
    }

    /** What they are called (never empty: "Player N" when their game gave no name). */
    String name() {
        return name.isEmpty() ? (slot == 0 ? "The host" : "Player " + slot) : name;
    }

    /** The figure they chose to be drawn as (one of Figure.NAMES). */
    String figure() {
        return figure;
    }

    /** Whether their game has said where they are since they joined (or since this game's level changed). */
    boolean known() {
        return known;
    }

    /** The host's number for the level they say they are in; 0 when in none (a level of their own, or between levels). */
    int levelId() {
        return level;
    }

    /**
     * Whether they are in the shared level this game is playing, and this game knows where: the per-player form
     * of the "together" Feature.frame is given (which is true when any player is here).
     */
    boolean here() {
        Game game = Main.playing();
        return known && main.isShared(game == null ? null : game.level) && level == main.sharedLevelId();
    }

    float x() {
        return x;
    }

    float y() {
        return y;
    }

    float z() {
        return z;
    }

    /** Which way they look (the game's Player.rot, radians). */
    float rot() {
        return rot;
    }

    boolean winding() {
        return winding;
    }

    int attacks() {
        return attacks;
    }

    /** The sprite that shows them in this game's level, or null when they are not shown. */
    Sprite standIn() {
        return standIn;
    }

    /** Where their stand-in is drawn, or null when they are not shown. */
    float[] standInAt() {
        return standIn == null ? null : new float[] {standIn.x, standIn.y, standIn.z};
    }

    /** The figure their stand-in shows now (for tests). */
    String figureShown() {
        return look.name();
    }

    /** Their name tag as drawn, or null when not shown (for tests). */
    com.interrupt.dungeoneer.entities.Text nameTag() {
        return tag.tag();
    }

    @Override
    public String toString() {
        return "player " + slot + " (" + name() + ")";
    }
}
