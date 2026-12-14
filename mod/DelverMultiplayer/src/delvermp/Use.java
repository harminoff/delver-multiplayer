package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.IntArray;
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
 *
 * A key press reaches the game after this mod's frame has run and is acted on and cleared by the game's tick in
 * the same frame, so the frame would never see it. While a shared level is played, a Use key press is therefore
 * held back from the game's list of key events (HeldKeys) until the start of the mod's next frame, when it goes
 * in: the features see it first, and whatever they leave reaches the game's tick a frame late. A mouse button
 * set to Use needs none of this: the game works out a new mouse press at the end of its tick, which this mod's
 * next frame sees.
 */
final class Use {
    private static Method pickEntity;
    private static boolean pickFailed;
    private static boolean holdLogged;
    /** Use presses a test asked for, to go in as a real key does: after this mod's frame, before the game's tick. */
    private static int testPresses;

    private Use() {
    }

    /**
     * A look at each key press as it reaches the game's list of key events, outside this mod's frame, while a
     * shared level is played (that is when HeldKeys is in place): the one way a feature sees a key press of a
     * key the game also acts on, before the game does. QuickMessages is the one catcher.
     */
    interface KeyCatcher {
        /** A key was pressed; true keeps it from the game (it never reaches the game's tick). */
        boolean caught(int key);
    }

    static KeyCatcher catcher;
    /** Keys a test asked for, to go down (a key) or up (minus the key) as a player's do, after this mod's frame. */
    private static final IntArray testKeys = new IntArray();

    /** Tests: a key goes down (or up) as a player's key does, through the game's own input, after this frame. */
    static void keyAsAKey(int key, boolean down) {
        testKeys.add(down ? key : -key);
    }

    /** The game's key events, holding back a Use key press made between this mod's frames while told to. */
    private static final class HeldKeys extends IntArray {
        boolean holding;
        boolean inFrame;
        int held;

        HeldKeys(IntArray from) {
            super(Math.max(16, from.size));
            addAll(from);
        }

        @Override
        public void add(int value) {
            if (!inFrame && catcher != null) {
                try {
                    if (catcher.caught(value)) return;
                } catch (Throwable problem) {
                    catcher = null;
                    Main.log("a key catcher failed, so it sees no more keys: " + problem);
                }
            }
            if (holding && !inFrame) {
                Integer key = Actions.keyBindings.get(Actions.Action.USE);
                if (key != null && key == value) {
                    held++;
                    return;
                }
            }
            super.add(value);
        }
    }

    /** At the start of this mod's frame: a Use key press held back since the last one goes into the game's input. */
    static void beforeFrame() {
        HeldKeys keys = keys(false);
        if (keys == null) return;
        keys.inFrame = true;
        Integer key = Actions.keyBindings.get(Actions.Action.USE);
        while (keys.held > 0) {
            keys.held--;
            if (key != null) keys.add(key);
        }
    }

    /** At the end of this mod's frame: whether a Use key press is held back until the next (a shared level is played). */
    static void afterFrame(boolean hold) {
        if (Dev.has("nohold")) hold = false;   // the test of what happens without the hold
        HeldKeys keys = keys(hold);
        if (keys != null) {
            keys.inFrame = false;
            keys.holding = hold;
            if (hold && !holdLogged) {
                holdLogged = true;
                Main.log("a Use key press now waits for this mod's next frame, so the shared level's rules see it first");
            }
        }
        if (testPresses > 0) {
            testPresses = 0;
            Game game = Game.instance;
            Integer key = Actions.keyBindings.get(Actions.Action.USE);
            if (game != null && game.input != null && key != null) {
                game.input.keyDown(key);
                game.input.keyUp(key);
            }
        }
        if (testKeys.size > 0) {
            Game game = Game.instance;
            if (game != null && game.input != null) {
                for (int i = 0; i < testKeys.size; i++) {
                    int key = testKeys.get(i);
                    if (key > 0) game.input.keyDown(key);
                    else game.input.keyUp(-key);
                }
            }
            testKeys.clear();
        }
    }

    /** Tests: a Use press as a player's key makes it, through the game's own keyDown, after this frame. */
    static void pressAsAKey() {
        testPresses++;
    }

    private static HeldKeys keys(boolean install) {
        Game game = Game.instance;
        GameInput input = game == null ? null : game.input;
        if (input == null || input.keyEvents == null) return null;
        if (input.keyEvents instanceof HeldKeys) return (HeldKeys) input.keyEvents;
        if (!install) return null;
        HeldKeys keys = new HeldKeys(input.keyEvents);
        input.keyEvents = keys;
        return keys;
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
