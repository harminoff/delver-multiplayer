package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.overlays.LevelUpOverlay;
import com.interrupt.dungeoneer.overlays.OptionsOverlay;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.overlays.PauseOverlay;

import java.io.File;

/**
 * Works the multiplayer menu in a test game, the way a player's clicks would (it calls the buttons' own
 * click listeners and types through the window's stage). Test option:
 *
 *   menu=T:STEP+T:STEP...   at T seconds after the game started, do STEP. A step that cannot be done yet is
 *                           tried again each frame for five seconds, then given up with a line in the log.
 *
 * Steps: "mainmenu" (leave the splash screen for the main menu), "open" (press the Multiplayer button of the
 * main menu or of the pause menu, whichever is up), "pause" (open the game's pause menu), "options" (open the
 * game's options as the pause menu's Options button does), "levelup" (open the game's level-up choice, as a new
 * level does), "close" (close the menu on top, as Escape in most menus does), "address TEXT" and "name TEXT"
 * (type into that field), "shot NAME" (a picture of the screen, ../menu/NAME.png), "room" (log the rows the
 * waiting room shows in this game, in order), "esc" (press the Escape key as a player does, for about a tenth of
 * a second: TestKeys; "esc N" holds it N frames), "key NAME" (press the key bound to the game's action NAME, e.g.
 * MAP or INVENTORY, or else the key of that name, e.g. I, the same way), "look" (log what is up: the menus open,
 * bottom first, the Multiplayer window's page, whether the inventory is open, and the game's clock, which stands
 * still while the game is stopped), "pad BUTTON" (a controller's up, down, left, right, a or b, through the game's
 * own code for it, Use.menuPad; the log then says what the window has chosen; the option padtwice brings back the
 * press that counted twice in a connected game), and anything else is the text of a button or tick box of the window to press,
 * e.g. "Host a co-op run", "Join address". In the host's waiting room each guest's row has a Remove button:
 * "Remove N" presses the N-th guest's (counted from 1 below the host), "Remove" the first's.
 *
 * The option noescape leaves out what Menus does for Escape held over a menu in a connected game (0.5.1 and
 * before), to see the old fault: the pause menu Escape opens is closed again in the next frame.
 */
final class MenuTest {
    private final Menu menu;
    private final String[] steps;
    private int next;
    private float clock, tried;
    private boolean padPressed;
    private int padSeen;

    private MenuTest(Menu menu, String plan) {
        this.menu = menu;
        this.steps = plan.split("\\+");
    }

    static MenuTest ifWanted(Menu menu) {
        String plan = Dev.value("menu");
        return plan == null || plan.trim().isEmpty() ? null : new MenuTest(menu, plan);
    }

    void frame() {
        TestKeys.frame();
        float delta = Gdx.graphics.getDeltaTime();
        clock += delta;
        if (next >= steps.length) return;
        String step = steps[next];
        int colon = step.indexOf(':');
        float at = Float.parseFloat(step.substring(0, colon).trim());
        String what = step.substring(colon + 1).trim();
        if (clock < at) return;
        boolean done;
        try {
            done = act(what);
        } catch (Throwable problem) {
            Main.log("menu test: \"" + what + "\" failed: " + problem);
            done = true;
        }
        if (done) {
            Main.log("menu test: " + what);
        } else {
            tried += delta;
            if (tried < 5f) return;
            Main.log("menu test: could not do \"" + what + "\"");
        }
        tried = 0f;
        next++;
    }

    private boolean act(String what) {
        if (what.equals("mainmenu")) {
            GameApplication.ShowMainMenuScreen();
            return true;
        }
        if (what.equals("open")) return menu.pressOpen();
        if (what.equals("pause")) {
            if (Main.playing() == null || OverlayManager.instance == null) return false;
            OverlayManager.instance.push(new PauseOverlay());
            return true;
        }
        if (what.equals("options")) {
            // As the pause menu's Options button: the pause menu (if up) goes, the game's options open.
            if (Main.playing() == null || OverlayManager.instance == null) return false;
            Overlay current = OverlayManager.instance.current();
            if (current instanceof PauseOverlay) OverlayManager.instance.remove(current);
            OverlayManager.instance.push(new OptionsOverlay());
            return true;
        }
        if (what.equals("levelup")) {
            // As a new level (or the game's elixir) does: the level-up choice, a menu with no Escape of its own.
            Game game = Main.playing();
            if (game == null || OverlayManager.instance == null) return false;
            OverlayManager.instance.push(new LevelUpOverlay(game.player));
            return true;
        }
        if (what.equals("close")) {
            // As Escape in a menu does: the top one goes.
            if (OverlayManager.instance == null || OverlayManager.instance.current() == null) return false;
            OverlayManager.instance.pop();
            return true;
        }
        if (what.equals("esc") || what.startsWith("esc ")) {
            int frames = what.length() > 4 ? Integer.parseInt(what.substring(4).trim()) : 6;
            return TestKeys.press(Input.Keys.ESCAPE, frames);
        }
        if (what.startsWith("key ")) {
            String name = what.substring(4).trim();
            Integer key = null;
            for (Actions.Action action : Actions.Action.values()) {
                if (action.name().equalsIgnoreCase(name)) key = Actions.keyBindings.get(action);
            }
            if (key == null) key = Input.Keys.valueOf(name.toUpperCase());
            if (key == null || key < 0) throw new IllegalArgumentException("no key " + name);
            return TestKeys.press(key, 6);
        }
        if (what.startsWith("pad ")) {
            if (!padPressed) {
                padPressed = true;
                padSeen = 0;
                Use.menuPad(what.substring(4).trim());
                return false;
            }
            if (++padSeen < 4) return false;   // the menu answers in this frame's own turn; a press held back, in the next
            padPressed = false;
            Main.log("menu test: chosen: " + menu.chosen() + (menu.page() == null ? "" : " on \"" + menu.page() + "\""));
            return true;
        }
        if (what.equals("look")) {
            if (TestKeys.busy()) return false;
            Main.log("menu test: up: " + lookAround());
            return true;
        }
        if (what.startsWith("address ")) return menu.type("address", what.substring(8).trim());
        if (what.startsWith("name ")) return menu.type("name", what.substring(5).trim());
        if (what.equals("room")) {
            if (!menu.main().session.inRoom()) return false;
            StringBuilder rows = new StringBuilder("menu test: the room shows");
            for (Session.RoomRow row : menu.main().session.roomRows()) {
                rows.append(" [").append(row.name).append(", ").append(row.figure).append(row.host ? ", host" : row.ready ? ", ready" : ", not ready")
                        .append(row.inRun ? ", in the run" : "").append(row.you ? ", this game" : "").append(']');
            }
            Main.log(rows.toString());
            return true;
        }
        if (what.startsWith("shot ")) {
            shot(what.substring(5).trim());
            return true;
        }
        return menu.press(what);
    }

    /** What a player would see is up: the menus, bottom first, the window's page, the inventory, the game's clock. */
    private String lookAround() {
        StringBuilder up = new StringBuilder();
        Array<Overlay> open = Menus.open();
        if (open == null || open.size == 0) up.append("no menu");
        else {
            for (int i = 0; i < open.size; i++) {
                Overlay overlay = open.get(i);
                if (i > 0) up.append(", ");
                up.append(overlay.getClass().getSimpleName());
                if (!overlay.visible) up.append(" (closing)");
            }
        }
        String page = menu.page();
        if (page != null) up.append("; the Multiplayer window shows \"").append(page).append('"');
        Game game = Main.playing();
        if (game != null) {
            up.append(game.getShowingMenu() ? "; inventory open" : "; inventory shut");
            up.append("; game clock ").append(Math.round(game.time * 10f) / 10f);
        } else {
            up.append("; no game being played");
        }
        return up.toString();
    }

    private static void shot(String name) {
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap picture = ScreenUtils.getFrameBufferPixmap(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        Pixmap upright = new Pixmap(picture.getWidth(), picture.getHeight(), Pixmap.Format.RGB888);
        for (int y = 0; y < picture.getHeight(); y++) {
            upright.drawPixmap(picture, 0, y, 0, picture.getHeight() - 1 - y, picture.getWidth(), 1);
        }
        new File("../menu").mkdirs();
        PixmapIO.writePNG(new FileHandle("../menu/" + name + ".png"), upright);
        picture.dispose();
        upright.dispose();
    }
}
