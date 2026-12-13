package delvermp;

import com.interrupt.dungeoneer.game.Game;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * One piece of shared play (monsters that see every player, a rule about stairs, ...), kept in a class of its
 * own. Main owns the connections, the shared level and the other players (Peer), and calls these on the game's
 * own thread; a feature never touches a connection or another feature's state directly.
 *
 * To add one: extend this, pick message types from a range nobody else uses (see Link), and add it to the
 * list in Main. Test-only behaviour can ask Dev.has("option") rather than adding to Dev.
 *
 * THE CONTRACT (protocol 5, more than two players)
 *
 * The players. main.peers() is every other player in the session, ordered by slot (Peer; this game's own player
 * is never in it); main.peer(slot) finds one; main.mySlot() is this game's own slot (0 on the host). On a
 * joiner the host is main.peer(0) (main.hostPeer()). A Peer is one player for as long as they stay: a player who
 * leaves and comes back is a new Peer, and a slot may be given to someone else, so keep per-player state in a
 * map keyed by Peer and drop it in left(peer).
 *
 * Sending. main.send(type, body): from a joiner, to the host; from the host, to every joiner. main.sendTo(peer,
 * type, body): to one player. From the host that is the peer's own connection. From a joiner, to the host is
 * direct; to another joiner it goes through the host as Link.TO, and only for the types Link.direct names
 * (anything else is dropped, with a line in the log). A joiner's message of a type Link.relayed names is passed on
 * by the host to every other joiner automatically: send those with main.send, once.
 *
 * Receiving. Every message reaches received(type, body, game, from), with from the player whose game sent it:
 * on the host, the joiner; on a joiner, the host for the host's own messages, or another joiner for a message the
 * host passed on (only Link.relayed and Link.direct types ever come from a joiner's Peer on a joiner, so a message
 * of the host's world is from main.hostPeer(); check from.isHost() before acting on one). Messages reach features
 * in the order they arrived, but only while a level is being played: ones that arrive in a menu or between levels
 * wait, and then come all at once. Each message is offered to the features in list order until one returns true.
 * A message from a player who has since left is not delivered.
 *
 * Frames. frame(game, together) runs every frame while connected and a level of the session is being played,
 * before the game itself runs; together is true when at least one other player is in this level and this game
 * knows where (peer.here() says it of each).
 *
 * The level. levelShared(game) means the shared level is new: on a joiner, it has just loaded the host's level
 * (whether the host sent it to everyone or to it alone); on the host, its level has just been sent to EVERY
 * joiner (a new level, or the level sent to all again: main.resendLevel()), and the host's count of levels sent
 * has gone up. Reset per-level state there; anything the host sends from it with main.send goes to every
 * joiner. levelSentTo(game, peer), host only: the level has just been sent to this one player ALONE (they joined
 * while the host was in it, or their game asked for it again: main.resendLevel(peer)); the other joiners still
 * have it, and the host's count of levels sent is unchanged. Do that player's catch-up there, with
 * main.sendTo(peer, ...). It is not called for a level sent to everyone (levelShared is). On the host both come
 * after the level has gone, in the same frame, before that frame's messages and frame() calls.
 *
 * Who comes and goes. joined(peer): a player is now in the session (host: just welcomed, before the level is
 * sent to them; joiner: the host as this game is welcomed, then each other player as the host's roster names
 * them). left(peer): a player has gone (left, dropped, removed) while the session goes on for this game; they are
 * already out of main.peers(), and their stand-in is gone. stopped(): the whole session is over for this game
 * (host: the last other player went, after left() for them, or hosting stopped; joiner: the host is gone or this
 * game left). When the session itself ends, left() is not called for each player: stopped() is called once,
 * with main.peers() already empty. stopped() must put back anything changed in the game.
 *
 * DEFAULTS, for a feature not yet converted: it plays as with two players, with "the other player" meaning the
 * first other player (main.firstPeer(): the lowest slot; on a joiner always the host). The four-argument
 * received passes only that player's messages to the three-argument one, and drops the rest (returning false);
 * levelSentTo calls levelShared when the player sent the level is that first player; joined does nothing; left
 * calls stopped() when the player who left was the first player and others remain (so the feature starts over
 * with the new first player), and does nothing otherwise. With two players this is exactly the behaviour before
 * protocol 5. A converted feature overrides the four-argument received (and does not call super for it), and
 * levelSentTo, joined and left as it needs.
 */
abstract class Feature {
    protected Main main;

    void attach(Main main) {
        this.main = main;
    }

    /**
     * Every frame while connected and a level is being played, before the game itself runs.
     *
     * @param together at least one other player is in the shared level and this game knows where (peer.here())
     */
    void frame(Game game, boolean together) {
    }

    /**
     * A message arrived from this player (see the class comment). The default, for a feature not yet converted,
     * passes on only the first other player's messages to the three-argument form and drops the rest.
     *
     * @return true if the type is this feature's (whether or not it did anything with it)
     */
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (from != main.firstPeer()) return false;
        return received(type, body, game);
    }

    /**
     * Before protocol 5: a message from "the other player". Called only by the default four-argument form, with
     * the first other player's messages. A converted feature overrides the four-argument form instead.
     *
     * @return true if the type is this feature's
     */
    boolean received(byte type, ByteBuffer body, Game game) {
        return false;
    }

    /** The shared level is new: on the joiner, just loaded; on the host, just sent to every joiner. */
    void levelShared(Game game) {
    }

    /**
     * Host only: the level was just sent to this player alone (a late joiner, or their game asked again); the
     * others keep theirs. The default runs levelShared when it is the first other player, as before protocol 5.
     */
    void levelSentTo(Game game, Peer peer) {
        if (peer == main.firstPeer()) levelShared(game);
    }

    /** A player came into the session (see the class comment). */
    void joined(Peer peer) {
    }

    /**
     * A player went while the session goes on; they are no longer in main.peers(). The default starts the
     * feature over (stopped()) when they were the first other player and someone else is still here.
     */
    void left(Peer peer) {
        List<Peer> rest = main.peers();
        if (!rest.isEmpty() && peer.slot < rest.get(0).slot) stopped();
    }

    /** The whole session is over for this game (or multiplayer was switched off): put back anything changed in the game. */
    void stopped() {
    }
}
