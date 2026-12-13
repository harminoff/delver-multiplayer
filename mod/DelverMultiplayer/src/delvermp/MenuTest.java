package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.GameApplication;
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
 * main menu or of the pause menu, whichever is up), "pause" (open the game's pause menu), "close" (close the
 * menu on top, as Escape does), "address TEXT" and
 * "name TEXT" (type into that field), "shot NAME" (a picture of the screen, ../menu/NAME.png), "room" (log the
 * rows the waiting room shows in this game, in order), and anything else is the text of a button or tick box of
 * the window to press, e.g. "Host a co-op run", "Join address". In the host's waiting room each guest's row has a
 * Remove button: "Remove N" presses the N-th guest's (counted from 1 below the host), "Remove" the first's.
 */
final class MenuTest {
    private final Menu menu;
    private final String[] steps;
    private int next;
    private float clock, tried;

    private MenuTest(Menu menu, String plan) {
        this.menu = menu;
        this.steps = plan.split("\\+");
    }

    static MenuTest ifWanted(Menu menu) {
        String plan = Dev.value("menu");
        return plan == null || plan.trim().isEmpty() ? null : new MenuTest(menu, plan);
    }

    void frame() {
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
        if (what.equals("close")) {
            // As Escape in a menu does: the top one goes.
            if (OverlayManager.instance == null || OverlayManager.instance.current() == null) return false;
            OverlayManager.instance.pop();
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
