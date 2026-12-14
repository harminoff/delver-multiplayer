package delvermp;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * No menu stops the world while anyone else is connected (one other player or several: the same in every game).
 *
 * Alone, the game stops while most of its menus are open: GameScreen skips the game's tick whenever the menu
 * on top has Overlay.pausesGame set (the pause menu, the map, a level-up, a message, the options, the mod's
 * own Multiplayer window). The host's game runs the shared world, so a host's menu stopped the monsters, the
 * doors and the traps for both players, and a joiner's menu stopped the joiner's own player and their copy of
 * everything. While connected, every open menu has the flag cleared each frame (before the game's frame, as
 * every feature runs), so both games go on, as they already do under the game's own character screen.
 *
 * A menu still takes the keys as alone: one that takes input clears the game's held keys when it opens and
 * has them to itself, so the player stands still (and can be hurt) while it is open. When the connection
 * ends (for the host: the last other player has gone), each menu still open gets its flag back.
 */
final class Menus extends Feature {
    private static Field overlaysField;
    private static boolean fieldFailed;

    /** The open menus whose flag this cleared. */
    private final Map<Overlay, Boolean> cleared = new IdentityHashMap<Overlay, Boolean>();
    private int clearedCount;

    @Override
    void frame(Game game, boolean together) {
        Array<Overlay> open = open();
        if (open == null) return;
        for (int i = 0; i < open.size; i++) {
            Overlay overlay = open.get(i);
            if (overlay == null || !overlay.pausesGame) continue;
            overlay.pausesGame = false;
            if (cleared.put(overlay, Boolean.TRUE) == null) {
                clearedCount++;
                Main.log("menus: " + overlay.getClass().getSimpleName() + " is open; the game goes on under it ("
                        + (main.peers().size() > 1 ? main.peers().size() + " other players are" : "the other player is") + " connected)");
            }
        }
        // Menus closed since are the game's to forget.
        if (cleared.size() > open.size) {
            for (java.util.Iterator<Overlay> it = cleared.keySet().iterator(); it.hasNext(); ) {
                if (!open.contains(it.next(), true)) it.remove();
            }
        }
    }

    /** One player going changes nothing while anyone else is still connected; stopped() is for the session's end. */
    @Override
    void left(Peer peer) {
    }

    @Override
    void stopped() {
        Array<Overlay> open = open();
        int back = 0;
        if (open != null) {
            for (int i = 0; i < open.size; i++) {
                Overlay overlay = open.get(i);
                if (overlay != null && cleared.containsKey(overlay)) {
                    overlay.pausesGame = true;
                    back++;
                }
            }
        }
        if (back > 0) Main.log("menus: the connection ended; " + back + " open menu(s) stop the game again, as alone");
        if (clearedCount > 0) Main.log("menus: " + clearedCount + " menu(s) ran over the game while connected");
        cleared.clear();
        clearedCount = 0;
    }

    /** Whether the player has the keys: no menu is open that takes them (or that stops the game). */
    static boolean free() {
        OverlayManager overlays = OverlayManager.instance;
        if (overlays == null) return true;
        Overlay current = overlays.current();
        return current == null || (!current.pausesGame && !current.catchInput);
    }

    /** The menus open now, bottom first (OverlayManager keeps them in a private list). */
    @SuppressWarnings("unchecked")
    private static Array<Overlay> open() {
        OverlayManager overlays = OverlayManager.instance;
        if (overlays == null || fieldFailed) return null;
        try {
            if (overlaysField == null) {
                overlaysField = OverlayManager.class.getDeclaredField("overlays");
                overlaysField.setAccessible(true);
            }
            return (Array<Overlay>) overlaysField.get(overlays);
        } catch (Throwable problem) {
            fieldFailed = true;
            Main.log("menus: could not see the open menus, so they stop the game as alone: " + problem);
            return null;
        }
    }
}
