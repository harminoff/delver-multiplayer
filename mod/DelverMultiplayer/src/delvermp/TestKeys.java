package delvermp;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.backends.lwjgl.LwjglInput;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/**
 * Tests: a key pressed the way a player's keyboard presses it. The key goes in where the game's window
 * library (LWJGL) keeps what the keyboard did: a key-down event in its queue and the key marked as held in
 * its key state, set again each frame it is held, then a key-up event. Everything after that is the game's
 * own: libGDX hands the event to whatever has the input (the game, or the menu on top), its "just pressed"
 * is set, and Gdx.input.isKeyPressed (which the game's own Escape check polls) says the key is down.
 *
 * Called from the mod's frame, which runs before the game takes in that frame's keys, as a real key arrives:
 * a press put straight into the game's own input from inside the frame would be acted on in an order no real
 * key has (CLAUDE.md, "Things that cost time once"). Only in test games (MenuTest).
 */
final class TestKeys {
    /** LWJGL's key event: key (int), down (byte), character (int), time (long), repeat (byte). */
    private static final int EVENT = 4 + 1 + 4 + 8 + 1;

    private static Field stateField, queueField;
    private static boolean failed;

    /** The key being pressed (LWJGL's number), its character, and how many more frames it stays down. */
    private static int key = -1, character, framesLeft;
    private static boolean pressedYet;

    private TestKeys() {
    }

    /** Presses a key (libGDX's number) for this many frames, starting with this frame; false while another is down. */
    static boolean press(int gdxKey, int frames) {
        if (key >= 0 || failed) return false;
        key = LwjglInput.getLwjglKeyCode(gdxKey);
        character = gdxKey == Input.Keys.ESCAPE ? 27 : characterOf(gdxKey);
        framesLeft = Math.max(1, frames);
        pressedYet = false;
        frame();
        return !failed;
    }

    /** Whether a key is still being pressed. */
    static boolean busy() {
        return key >= 0;
    }

    /** Each frame, early in the mod's frame: the key goes down, is held, or comes up. */
    static void frame() {
        if (key < 0) return;
        try {
            if (!pressedYet) {
                pressedYet = true;
                queue(key, true, character);
            }
            if (framesLeft > 0) {
                framesLeft--;
                held(key, true);
                return;
            }
            held(key, false);
            queue(key, false, 0);
        } catch (Throwable problem) {
            failed = true;
            Main.log("test keys: cannot press a key as the keyboard does: " + problem);
        }
        key = -1;
    }

    private static int characterOf(int gdxKey) {
        String name = Input.Keys.toString(gdxKey);
        return name != null && name.length() == 1 ? Character.toLowerCase(name.charAt(0)) : 0;
    }

    private static void held(int lwjglKey, boolean down) throws Exception {
        ByteBuffer state = (ByteBuffer) field("keyDownBuffer").get(null);
        state.put(lwjglKey, (byte) (down ? 1 : 0));
    }

    /** Adds an event after the ones LWJGL has queued and libGDX has not read yet. */
    private static void queue(int lwjglKey, boolean down, int character) throws Exception {
        ByteBuffer queue = (ByteBuffer) field("readBuffer").get(null);
        int start = queue.position(), end = queue.limit();
        if (queue.capacity() - end < EVENT) throw new IllegalStateException("the keyboard's queue is full");
        queue.limit(queue.capacity());
        queue.position(end);
        queue.putInt(lwjglKey).put((byte) (down ? 1 : 0)).putInt(character).putLong(System.nanoTime()).put((byte) 0);
        queue.limit(end + EVENT);
        queue.position(start);
    }

    private static Field field(String name) throws Exception {
        Field known = "keyDownBuffer".equals(name) ? stateField : queueField;
        if (known != null) return known;
        Field found = Class.forName("org.lwjgl.input.Keyboard").getDeclaredField(name);
        found.setAccessible(true);
        if ("keyDownBuffer".equals(name)) stateField = found;
        else queueField = found;
        return found;
    }
}
