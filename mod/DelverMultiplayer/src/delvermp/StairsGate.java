package delvermp;

import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.screens.LevelChangeScreen;

import java.lang.reflect.Field;

/**
 * The backstop of the stairs rule: the game's level change screen, which shows the next level's name while
 * the game loads it, with one question first.
 *
 * Nearly every way the game changes level goes through this screen: a Use on stairs (Stairs.use, then
 * Game.changeLevel, then GameApplication.ShowLevelChangeScreen), stairs set off by a trigger (Stairs.onTrigger),
 * the debug keys and the debug menu's "go down", and a warp that shows a loading screen (TriggeredWarp). The game
 * keeps the screen in a public field (GameApplication.levelChangeScreen) and reads it there each time, so this
 * mod puts this subclass of it there; it does what the game's own does, except that while other players are
 * connected it first asks the stairs rule (PartyStairs.refuse) whether the party is going. If not, the level
 * is not changed: the game goes straight back to the level being played, and the player who tried waits at
 * those stairs instead, as a Use on them does. The screen is never saved or sent; nothing in a level changes.
 *
 * What it cannot undo: by the time the game shows this screen it has already put the level being played
 * aside (GameScreen.hide: the music stops, and the level's passing effects are cleared, such as torches'
 * flames, flies and crackle, and sounds in flight). Coming back restarts the music; those effects stay gone
 * until the next level. That is why the rule catches a Use on stairs (and on a button that opens stairs, such
 * as the camp's) before the game sees it, and holds such buttons still, and this is only for what gets past that.
 * While no other player is connected it lets everything through, and when the session is over the game's own
 * screen goes back (uninstall).
 *
 * The game's other ways between levels do not use this screen, and the rule holds them before they start: a
 * warp without a loading screen (held back by the rule, as every warp is), the stairs up out of a level
 * reached by a warp (Game.doLevelExit, reached only through Stairs.use or Stairs.onTrigger), and the way out
 * of the dungeon with the orb (GameApplication.ShowGameOverScreen, the same).
 */
final class StairsGate extends LevelChangeScreen {
    private static PartyStairs rule;
    /** A test helper's own change of level, let through once (Dev's descend and dungeon, and other tests). */
    private static String letThrough;
    /** The last test helper's change let through, until PartyStairs sees the new level (tookTestChange). */
    private static String letThroughLast;
    private static boolean installFailed;
    /** The game's own screen, put back when the session is over. */
    private static LevelChangeScreen original;

    private StairsGate(GameManager manager) {
        super(manager);
    }

    /** Puts the gate in place of the game's level change screen, once there is a game to put it in. */
    static void install(PartyStairs stairs) {
        rule = stairs;
        GameApplication app = GameApplication.instance;
        if (installFailed || app == null || app.levelChangeScreen instanceof StairsGate) return;
        if (app.getScreen() == app.levelChangeScreen) return;   // never while the game's own is showing
        try {
            Field field = GameApplication.class.getDeclaredField("gameManager");
            field.setAccessible(true);
            GameManager manager = (GameManager) field.get(app);
            if (manager == null) return;
            StairsGate gate = new StairsGate(manager);
            LevelChangeScreen old = app.levelChangeScreen;
            if (old != null) gate.backgroundTextureFile = old.backgroundTextureFile;
            original = old;
            app.levelChangeScreen = gate;
            Main.log("the stairs rule now also stands at the game's level change screen");
        } catch (Throwable problem) {
            installFailed = true;
            Main.log("could not put the stairs rule at the game's level change screen (the rule still catches Use on stairs): " + problem);
        }
    }

    /** The session is over: the game's own screen goes back (unless this one is showing; then at the next install). */
    static void uninstall() {
        GameApplication app = GameApplication.instance;
        if (app == null || original == null || !(app.levelChangeScreen instanceof StairsGate) || app.getScreen() == app.levelChangeScreen) return;
        app.levelChangeScreen = original;
        original = null;
        Main.log("the game's own level change screen is back");
    }

    /** A test helper is about to change level on purpose: let that one change through. */
    static void letThrough(String why) {
        // Only while the gate stands there: one left waiting would let the next change through, whatever it was.
        GameApplication app = GameApplication.instance;
        letThrough = app != null && app.levelChangeScreen instanceof StairsGate ? why : null;
    }

    /** PartyStairs, on a new level: the test helper's change that brought it, if it was one (once). */
    static String tookTestChange() {
        String last = letThroughLast;
        letThroughLast = null;
        return last;
    }

    @Override
    public void show() {
        String test = letThrough;
        letThrough = null;
        // nogate: the test of what happens without the gate.
        String refused = test != null || rule == null || Dev.has("nogate") ? null : rule.refuse(stair, triggeredWarp);
        if (refused == null) {
            letThroughLast = test;
            if (test != null) Main.log("the level change screen lets through " + test);
            super.show();
            return;
        }
        Main.log("HELD BACK a change of level the stairs rule had not agreed to (" + refused + "); back to the level being played"
                + " (its music starts again; torches' flames and sounds in it stay out until the next level)");
        // Straight back, before this screen draws anything (its first frame would throw the level's art away).
        GameApplication.ShowMainScreen();
    }
}
