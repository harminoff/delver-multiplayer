package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.screens.LoadingScreen;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * For testing the mod without a person at each game. Off unless DELVERMP_TEST is set, to a comma list of:
 *
 *   slot=N      start the game in save slot N as soon as the menu is up
 *   host, join  host or join once a level is being played
 *   apart       on joining, stand two tiles from the host instead of on top of them
 *   spin        turn the player slowly, so a picture catches whatever is around
 *   walk        move the player round a small circle, so the other game has movement to show
 *   descend=N   take the stairs down after N seconds in a level
 *   shot=DIR    save a picture of the screen to DIR every two seconds
 *   quit=N      close the game after N seconds in a level
 */
final class Dev {
    private final Main main;
    private int slot = -1;
    private boolean host, join, apart, spin, walk;
    private float descendAfter = -1f, walked;
    private String shotFolder;
    private float quitAfter = -1f;

    private int framesWithScreen, framesPlaying;
    private boolean started, connected;
    private float shotClock, playClock, reportClock;
    private int shots;

    static Dev ifWanted(Main main) {
        String wanted = System.getenv("DELVERMP_TEST");
        return wanted == null || wanted.trim().isEmpty() ? null : new Dev(main, wanted);
    }

    private Dev(Main main, String wanted) {
        this.main = main;
        for (String part : wanted.split(",")) {
            String word = part.trim();
            if (word.startsWith("slot=")) slot = Integer.parseInt(word.substring(5));
            else if (word.startsWith("shot=")) shotFolder = word.substring(5);
            else if (word.startsWith("quit=")) quitAfter = Float.parseFloat(word.substring(5));
            else if (word.equals("host")) host = true;
            else if (word.equals("join")) join = true;
            else if (word.equals("apart")) apart = true;
            else if (word.equals("spin")) spin = true;
            else if (word.equals("walk")) walk = true;
            else if (word.startsWith("descend=")) descendAfter = Float.parseFloat(word.substring(8));
        }
        Main.log("test helper on: " + wanted);
    }

    void everyFrame() {
        if (slot >= 0 && !started && GameApplication.instance != null && GameApplication.instance.getScreen() != null) {
            if (++framesWithScreen > 90) {
                started = true;
                GameApplication.SetScreen(new LoadingScreen("LOADING", slot));
                Main.log("test helper: starting slot " + slot);
            }
        }
        Game game = Main.playing();
        if (game == null) return;
        float delta = Gdx.graphics.getDeltaTime();
        if (!connected && ++framesPlaying > 60) {
            connected = true;
            if (host) main.host();
            if (join) main.join(Main.address());
        }
        if (spin) game.player.rot += delta * 0.8f;
        if (walk) {
            // Round a circle 0.4 across, by its own steps so it starts and ends where the player stands.
            game.player.x += (float) (Math.cos(walked + delta * 2f) - Math.cos(walked)) * 0.4f;
            game.player.y += (float) (Math.sin(walked + delta * 2f) - Math.sin(walked)) * 0.4f;
            walked += delta * 2f;
        }
        reportClock += delta;
        if (reportClock > 2f) {
            reportClock = 0f;
            float[] other = main.standInAt();
            Player me = game.player;
            Main.log("me " + me.x + ", " + me.y + ", " + me.z + " in " + game.level.levelName
                    + (other == null ? "; other player not shown" : "; other player shown at " + other[0] + ", " + other[1] + ", " + other[2]));
        }
        if (shotFolder != null) takeShots(delta);
        playClock += delta;
        if (descendAfter > 0f && playClock > descendAfter) {
            descendAfter = -1f;
            Main.log("test helper: taking the stairs down");
            GameApplication.ShowLevelChangeScreen(new Stairs(Stairs.StairDirection.down));
            return;
        }
        if (quitAfter > 0f && playClock > quitAfter) Gdx.app.exit();
    }

    /** Called when the host's level has just been loaded in place of this game's. */
    void levelTaken(Game game) {
        if (!apart) return;
        Level level = game.level;
        Player player = game.player;
        int px = (int) player.x, py = (int) player.y;
        float floor = level.getTile(px, py).floorHeight;
        int[][] steps = {{0, 2}, {2, 0}, {0, -2}, {-2, 0}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}, {0, 1}, {1, 0}, {0, -1}, {-1, 0}};
        for (int[] step : steps) {
            Tile tile = level.getTile(px + step[0], py + step[1]);
            if (tile.IsFree() && Math.abs(tile.floorHeight - floor) < 0.3f) {
                player.x = px + step[0] + 0.5f;
                player.y = py + step[1] + 0.5f;
                player.z = tile.floorHeight + 0.5f;
                Main.log("test helper: standing apart at " + player.x + ", " + player.y);
                return;
            }
        }
    }

    private void takeShots(float delta) {
        shotClock += delta;
        if (shotClock < 2f || shots >= 40) return;
        shotClock = 0f;
        shots++;
        // This runs before the frame is drawn, so the finished picture is the one on screen.
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap picture = ScreenUtils.getFrameBufferPixmap(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        Pixmap upright = new Pixmap(picture.getWidth(), picture.getHeight(), Pixmap.Format.RGB888);
        for (int y = 0; y < picture.getHeight(); y++) {
            upright.drawPixmap(picture, 0, y, 0, picture.getHeight() - 1 - y, picture.getWidth(), 1);
        }
        String name = (main.hosting() ? "host-" : "join-") + shots;
        PixmapIO.writePNG(new FileHandle(shotFolder + "/" + name + ".png"), upright);
        picture.dispose();
        upright.dispose();
    }
}
