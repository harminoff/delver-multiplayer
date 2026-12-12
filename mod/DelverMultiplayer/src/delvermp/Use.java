package delvermp;

import com.badlogic.gdx.Gdx;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The player's Use press, seen before the game sees it. A feature that wants to deal with a Use on
 * something itself (the stairs rule, for one) asks in its frame, which runs before the game's tick,
 * whether Use was newly pressed and on what, and takes the press out of the game's input so the game
 * never acts on it. Features run in the order of Main's list, so the first to take a press has it.
 */
final class Use {
    private static Method pickEntity;
    private static boolean pickFailed;

    private Use() {
    }

    /**
     * Whether Use was newly pressed this frame (keyboard, mouse or gamepad) and the game would act on it:
     * the player is alive and no menu or overlay has the input.
     */
    static boolean pressed(Game game) {
        Player player = game.player;
        GameInput input = game.input;
        if (input == null || player == null || player.isDead || OverlayManager.instance == null) return false;
        if (OverlayManager.instance.shouldPauseGame()) return false;
        if (OverlayManager.instance.current() != null && OverlayManager.instance.current().catchInput) return false;
        return input.doUseAction()
                || (Player.controllerState != null && Player.controllerState.buttonEvents.contains(Actions.Action.USE, true));
    }

    /**
     * What the game's Use would act on: the entity in the middle of the screen (the game's own
     * Player.pickEntity), at any distance; the caller checks reach. Null when there is none.
     */
    static Entity picked(Game game) {
        if (pickFailed) return null;
        try {
            if (pickEntity == null) {
                pickEntity = Player.class.getDeclaredMethod("pickEntity", Level.class, int.class, int.class, float.class);
                pickEntity.setAccessible(true);
            }
            return (Entity) pickEntity.invoke(game.player, game.level, Gdx.graphics.getWidth() / 2, Gdx.graphics.getHeight() / 2, 0.7f);
        } catch (Throwable problem) {
            pickFailed = true;
            Main.log("cannot see what the player is using, so no Use press is held back: " + problem);
            return null;
        }
    }

    /** Takes this frame's Use press out of the game's input, from the keyboard, mouse and gamepad. */
    static void consume(Game game) {
        GameInput input = game.input;
        if (input == null) return;
        Integer key = Actions.keyBindings.get(Actions.Action.USE);
        if (key != null) {
            while (input.keyEvents.removeValue(key)) {
                // every copy
            }
        }
        Options options = Options.instance;
        if (options != null) {
            if (options.mouseButton1Action == Actions.Action.USE) clearFlag(input, "newlyPressedMouse1");
            if (options.mouseButton2Action == Actions.Action.USE) clearFlag(input, "newlyPressedMouse2");
            if (options.mouseButton3Action == Actions.Action.USE) clearFlag(input, "newlyPressedMouse3");
        }
        if (Player.controllerState != null) {
            while (Player.controllerState.buttonEvents.removeValue(Actions.Action.USE, true)) {
                // every copy
            }
        }
        if (input.gamepadManager != null && input.gamepadManager.controllerState != null) {
            while (input.gamepadManager.controllerState.buttonEvents.removeValue(Actions.Action.USE, true)) {
                // every copy
            }
        }
    }

    private static void clearFlag(GameInput input, String name) {
        try {
            Field field = GameInput.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setBoolean(input, false);
        } catch (Throwable problem) {
            Main.log("could not clear " + name + ": " + problem);
        }
    }
}
