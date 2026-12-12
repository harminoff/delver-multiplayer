package delvermp;

import com.interrupt.dungeoneer.game.Game;

import java.nio.ByteBuffer;

/**
 * One piece of shared play (monsters that see both players, a rule about stairs, ...), kept in a class of
 * its own. Main owns the connection, the shared level and the other player's position, and calls these on
 * the game's own thread; a feature never touches the connection or another feature directly.
 *
 * To add one: extend this, pick message types from a range nobody else uses (see Link), and add it to the
 * list in Main. Test-only behaviour can ask Dev.has("option") rather than adding to Dev.
 */
abstract class Feature {
    protected Main main;

    void attach(Main main) {
        this.main = main;
    }

    /**
     * Every frame while connected and a level is being played, before the game itself runs.
     *
     * @param together both players are in the shared level and each knows where the other is
     */
    void frame(Game game, boolean together) {
    }

    /**
     * A message arrived. Messages reach a feature in the order they were sent, but only while a level is
     * being played: ones that arrive in a menu or between levels wait, and then come all at once.
     *
     * @return true if the type is this feature's (whether or not it did anything with it)
     */
    boolean received(byte type, ByteBuffer body, Game game) {
        return false;
    }

    /** The shared level is new: the host has just sent it, or the joiner has just loaded it. */
    void levelShared(Game game) {
    }

    /** The connection ended or multiplayer was switched off: put back anything changed in the game. */
    void stopped() {
    }
}
