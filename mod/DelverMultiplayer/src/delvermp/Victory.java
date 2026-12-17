package delvermp;

import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.utils.JsonUtil;

import java.nio.ByteBuffer;

/**
 * One player finishing the game finishes it for the party.
 *
 * In the game's ending level a player wins by talking to the one who waits there: at the end of the talk their own
 * game shows its win screen (GameApplication.ShowGameOverScreen). That happens in that player's game alone, which
 * left everyone else standing in the ending, and the host's run not won when it was a joiner who did it. So a game
 * that has come to its win screen says so (WON): a joiner to the host, the host to every joiner; and a game that
 * hears it in the ending level goes to its own win screen the same way. A joiner's word reaches the other joiners
 * by way of the host's game winning. Anywhere but in the ending level it means nothing, so no game can end a run
 * with it before its end.
 */
final class Victory extends Feature {
    private boolean told;
    private Level checked;
    private boolean checkedIsEnding;

    /** This game is showing its win screen (or the credits and the count that follow on it). */
    static boolean showing() {
        GameApplication app = GameApplication.instance;
        return app != null && app.winScreen != null && app.getScreen() == app.winScreen;
    }

    /** Every frame, whatever is on screen (Main): the features' own frames stop with the level. */
    void look() {
        if (!showing()) {
            told = false;
            return;
        }
        if (told || !main.connected() || !main.session.isSessionGame(Game.instance)) return;
        told = true;
        main.send(Link.WON, new byte[0]);
        Main.log("victory: this game has won; the others are told");
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type != Link.WON) return false;
        if (game.gameOver || !main.isShared(game.level) || !from.here() || !ending(game.level)) {
            Main.log("victory: " + from + " says the game is won; not here, in " + game.level.levelName);
            return true;
        }
        Main.log("victory: " + from + " finished the game, so it is won here too");
        if (OverlayManager.instance != null) OverlayManager.instance.clear();
        GameApplication.ShowGameOverScreen(true);
        return true;
    }

    /** Whether this is the game's ending level, as its own data names it (where the call above wins, and does not warp). */
    private boolean ending(Level level) {
        if (level != checked) {
            checked = level;
            checkedIsEnding = false;
            try {
                com.interrupt.dungeoneer.game.GameData data = JsonUtil.fromJson(com.interrupt.dungeoneer.game.GameData.class, Game.findInternalFileInMods("data/game.dat"));
                checkedIsEnding = data.endingLevel != null && data.endingLevel.levelFileName != null && data.endingLevel.levelFileName.equals(level.levelFileName);
            } catch (Exception unreadable) {
                Main.log("victory: the game's data does not say which level is the ending: " + unreadable);
            }
        }
        return checkedIsEnding;
    }
}
