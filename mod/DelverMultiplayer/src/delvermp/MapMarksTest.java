package delvermp;

import com.badlogic.gdx.Gdx;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.dungeoneer.overlays.MapOverlay;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.util.ArrayDeque;

/**
 * Test options for MapMarks (the other players on the maps), read from DELVERMP_TEST:
 *
 *   mapat=T[:T...]  at each time (seconds of shared play: connected, in a level of the session; with CoopTest's
 *                   deep, only the seconds in a dungeon level count), open the game's
 *                   whole map as its map key does (a new MapOverlay pushed, when no menu is open), and close it
 *                   five seconds later; each time the log says whether the marks are on it and where everyone is
 *   mapshots=DIR    with mapat: a picture of the screen a second before each opening (the small map) and two
 *                   seconds after it (the whole map): DIR/host-small-N.png, DIR/host-map-N.png (a joiner's are
 *                   named join1-..., join2-... by its slot)
 *   mapsay=S        every S seconds of shared play, log where every other player is and how the small map shows them
 *   mapgo=T:D       T seconds after this game takes a dungeon level of the session, stand D tiles (as the crow flies, as
 *                   near as can be) from where this player is, on an open tile it could walk to from here (so
 *                   players stand apart, and a far one is in a part of the level the others have not seen)
 */
final class MapMarksTest {
    private final MapMarks marks;
    private final float[] at;
    private final String shots = Dev.value("mapshots");
    private final float sayEvery;
    private float clock, sayClock;
    private int next;
    private int count;
    private boolean smallTaken;
    private MapOverlay opened;
    private float openedAt;
    private boolean mapTaken, mapChecked;
    /** mapgo=T:D, and the clock since this game took its level. */
    private final float[] go = times(Dev.value("mapgo"));
    private Level goLevel;
    private float goClock;
    private boolean gone;

    MapMarksTest(MapMarks marks) {
        this.marks = marks;
        this.at = times(Dev.value("mapat"));
        float every = 0f;
        try {
            if (Dev.value("mapsay") != null) every = Float.parseFloat(Dev.value("mapsay"));
        } catch (NumberFormatException bad) {
            every = 0f;
        }
        sayEvery = every;
    }

    void frame(Game game) {
        float delta = Gdx.graphics.getDeltaTime();
        boolean dungeon = game.level.levelName != null && game.level.levelName.startsWith("Dungeon");
        if (dungeon || !Dev.has("deep")) clock += delta;
        if (go != null && go.length >= 2 && dungeon) {
            if (goLevel != game.level) {
                goLevel = game.level;
                goClock = 0f;
                gone = false;
            }
            goClock += delta;
            if (!gone && goClock >= go[0]) {
                gone = true;
                standAbout(game, go[1]);
            }
        }
        if (sayEvery > 0f && (sayClock += delta) >= sayEvery) {
            sayClock = 0f;
            Main.log("map marks test: " + marks.describe() + (marks.onSmallMap() ? "" : " (small map marks NOT in the HUD)"));
        }
        if (at == null) return;
        OverlayManager overlays = OverlayManager.instance;
        if (overlays == null) return;
        if (opened != null) {
            float open = clock - openedAt;
            if (!mapChecked && open > 0.5f) {
                mapChecked = true;
                boolean on = overlays.current() == opened && marks.onWholeMap(opened);
                Main.log("map marks test: whole map " + count + " open, marks on it: " + (on ? "yes" : "NO"));
            }
            if (!mapTaken && open > 2f) {
                mapTaken = true;
                picture("map");
            }
            if (open > 5f) {
                if (overlays.current() == opened) overlays.pop();
                Main.log("map marks test: whole map " + count + " closed");
                opened = null;
            }
            return;
        }
        if (next >= at.length) return;
        if (!smallTaken && clock >= at[next] - 1f) {
            smallTaken = true;
            picture("small");
            Main.log("map marks test: small map " + (count + 1) + ": " + marks.describe());
        }
        if (clock < at[next]) return;
        Overlay current = overlays.current();
        if (current != null) return;   // wait for the menu on top to go
        next++;
        count++;
        smallTaken = false;
        mapTaken = false;
        mapChecked = false;
        opened = new MapOverlay();
        openedAt = clock;
        overlays.push(opened);
        Main.log("map marks test: opening the whole map (" + count + ")");
    }

    /** Stands this player on the open tile reachable from here whose distance from here is nearest D. */
    private static void standAbout(Game game, float distance) {
        Level level = game.level;
        Player me = game.player;
        int startX = (int) Math.floor(me.x), startY = (int) Math.floor(me.y);
        Tile start = level.getTileOrNull(startX, startY);
        if (start == null) {
            Main.log("map marks test: not on a tile; staying");
            return;
        }
        boolean[] seen = new boolean[level.width * level.height];
        ArrayDeque<int[]> open = new ArrayDeque<int[]>();
        open.add(new int[] {startX, startY});
        seen[startY * level.width + startX] = true;
        int[] best = null;
        float bestMiss = Float.MAX_VALUE;
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!open.isEmpty()) {
            int[] here = open.poll();
            Tile tile = level.getTileOrNull(here[0], here[1]);
            float miss = Math.abs((float) Math.hypot(here[0] - startX, here[1] - startY) - distance);
            if (miss < bestMiss && level.checkEntityCollision(here[0] + 0.5f, here[1] + 0.5f, tile.floorHeight + 0.5f, 0.3f) == null) {
                bestMiss = miss;
                best = here;
            }
            for (int[] step : steps) {
                int x = here[0] + step[0], y = here[1] + step[1];
                if (x < 0 || y < 0 || x >= level.width || y >= level.height || seen[y * level.width + x]) continue;
                Tile next = level.getTileOrNull(x, y);
                if (next == null || !next.IsFree() || next.isWater() || Math.abs(next.floorHeight - tile.floorHeight) > 0.6f) continue;
                seen[y * level.width + x] = true;
                open.add(new int[] {x, y});
            }
        }
        if (best == null) {
            Main.log("map marks test: nowhere to go; staying");
            return;
        }
        float fromX = me.x, fromY = me.y;
        Tile there = level.getTileOrNull(best[0], best[1]);
        me.x = best[0] + 0.5f;
        me.y = best[1] + 0.5f;
        me.z = there.floorHeight + 0.5f;
        me.xa = me.ya = 0f;
        Main.log("map marks test: went from " + Backs.round(fromX) + ", " + Backs.round(fromY) + " to " + me.x + ", " + me.y + " ("
                + Backs.round((float) Math.hypot(me.x - fromX, me.y - fromY)) + " tiles)");
    }

    private void picture(String what) {
        if (shots == null) return;
        Main main = marks.main;
        String who = main.hosting() ? "host" : "join" + main.mySlot();
        String file = shots + "/" + who + "-" + what + "-" + (what.equals("small") ? count + 1 : count) + ".png";
        try {
            new java.io.File(shots).mkdirs();
            Dev.picture(file);
            Main.log("map marks test: picture " + file);
        } catch (Throwable problem) {
            Main.log("map marks test: no picture " + file + ": " + problem);
        }
    }

    private static float[] times(String value) {
        if (value == null || value.trim().isEmpty()) return null;
        String[] parts = value.split(":");
        float[] out = new float[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = Float.parseFloat(parts[i].trim());
        return out;
    }
}
