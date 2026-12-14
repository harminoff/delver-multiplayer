package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.input.GamepadManager;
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
 *
 * Escape is the exception (escapeCheck): while it is held over a menu, that menu stops the game's tick as alone,
 * because the game's own Escape check runs in that tick, and the mod runs the world's turn instead.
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

    /**
     * Last in the mod's frame, after every feature: while Escape (or the gamepad's pause button) is held over a
     * menu whose flag this cleared, the menu stops the game again for this frame, and the mod runs the world's
     * turn itself instead, so the world still goes on.
     *
     * The game's own Escape check (GameManager.tick, in the game's tick) looks at whether the key is held, not
     * whether it was just pressed, every tick: it opens the pause menu when no menu is up, and closes the menu on
     * top when one is. Alone it never runs under a menu that stops the game, so the pause menu it opened stops it
     * until the key is let go, and a menu's own Escape (the pause menu's, the map's, the Multiplayer window's) is
     * the only one. With the flag cleared it ran under every menu: the pause menu it opened was closed by it in
     * the next frame, as the key was still down (Escape seemed to do nothing), and a held key closed each menu in
     * turn, the one under the one Escape had closed too. Mobile's back key is not looked at (Windows only).
     */
    void escapeCheck(Game game) {
        OverlayManager overlays = OverlayManager.instance;
        Overlay top = overlays == null ? null : overlays.current();
        boolean down = escapeDown() && !Dev.has("noescape");   // the test of what happens without this (0.5.1 and before)
        if (top == null || !cleared.containsKey(top) || !down || Main.playing() != game) {
            escapeOver = down ? escapeOver : null;
            return;
        }
        top.pausesGame = true;   // until Menus' next frame: GameScreen skips the game's tick, as alone
        if (escapeOver != top) {
            escapeOver = top;
            Main.log("menus: Escape is down over " + top.getClass().getSimpleName() + ": the menu answers it as alone, and the world goes on");
        }
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.083f);
        if (GameManager.renderer != null) GameManager.renderer.clearLights();
        game.tick(delta * 60f);
        if (game.player != null) game.player.updatePlaytime(delta);
        if (game.progression != null) game.progression.updatePlaytime(delta);
        // The game's tick is also where Steam's callbacks are run (GameManager.tick), and a Steam connection
        // needs them: a player who rests a finger on Escape must not hold them up.
        try {
            com.interrupt.api.steam.SteamApi.api.runCallbacks();
        } catch (Throwable quiet) {
            // No Steam, or not ready: the game's own tick runs them again once Escape is let go.
        }
    }

    /** The menu Escape was last seen held over (for the log, once a press), or null. */
    private Overlay escapeOver;

    /** Escape held now, as the game's own check sees it, or the gamepad's pause button pressed. */
    private static boolean escapeDown() {
        if (Gdx.input != null && Gdx.input.isKeyPressed(Input.Keys.ESCAPE)) return true;
        GameApplication app = GameApplication.instance;
        GamepadManager pad = app == null || app.input == null ? null : app.input.gamepadManager;
        return pad != null && pad.controllerState != null && pad.controllerState.buttonEvents.contains(Actions.Action.PAUSE, true);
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
        escapeOver = null;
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
    static Array<Overlay> open() {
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
