package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Gold;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.serializers.KryoSerializer;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.dungeoneer.tiles.TileMaterials;
import com.interrupt.managers.EntityManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Test-only: a big maze with every player in a part of it of their own (DELVERMP_TEST), for seeing what a party that
 * splits up costs (Meter's "measure:" lines say).
 *
 *   maze=P:T[:SIZE[:MONSTERS]]   host: T seconds after P other players are in the level with it, make a maze SIZE tiles a
 *                  side (default 81) with MONSTERS skeletons (default 200), crates, pots and gold, and take everyone there.
 *                  The maze is the same every time. It is written to maze-test.bin beside the test game
 *   mazewalk=HOW   every game: once in the maze, stand this player in a part of its own by its number (apart), or all of
 *                  them in the middle (together), and walk the passages. "still" stands apart and stays there
 *   mazewalk=floor:K   in a Custom Game level of floors, instead: stand this player in the middle of floor K (0 the top one;
 *                  -1 the lowest, -2 the one over it...): they walk to the nearest ramp or drop, over it
 *                  onto the next floor, somewhere on that floor, and back to a ramp, never more than two floors away
 *
 * Players walk by being moved, at a walk's speed, so nothing in a passage stops them; monsters still notice them, come and
 * hit (use unhurt).
 */
final class MazeTest extends Feature {
    private static final String NAME = "MAZE TEST", FILE = "maze-test.bin";
    /** Tiles a second. */
    private static final float WALK = 2.5f;

    private final String[] maze = Dev.value("maze") == null ? null : Dev.value("maze").split(":");
    private final String how = Dev.value("mazewalk");
    private final Random turns = new Random(31);
    private float clock;
    private boolean gone;
    private Level level;
    private int fromX, fromY, toX, toY, homeX, homeY, reach;
    /** In a level of floors: the floor this player is to be on, and how often they came onto another. */
    private int homeFloor, crossings;
    private boolean floors;
    /** In a level of floors: the way being walked, whether it leads to a ramp, and the height most of each floor is at. */
    private final java.util.ArrayDeque<int[]> route = new java.util.ArrayDeque<int[]>();
    private boolean toRamp;
    private float[] usual;

    static boolean inMaze(Level level) {
        return level != null && NAME.equals(level.levelName);
    }

    @Override
    void frame(Game game, boolean together) {
        if (maze == null && how == null) return;
        float delta = Gdx.graphics.getDeltaTime();
        if (maze != null && !gone && main.hosting()) {
            int here = 0;
            for (Peer peer : main.peers()) if (peer.here()) here++;
            clock = here >= number(0, 1) ? clock + delta : 0f;
            if (clock > number(1, 5)) {
                gone = true;
                go(game, number(2, 81), number(3, 200));
                return;
            }
        }
        floors = how != null && how.startsWith("floor:") && Floors.on(game.level);
        if (how == null || !floors && !inMaze(game.level)) return;
        if (game.level != level) {
            level = game.level;
            usual = null;
            place(game.player);
        }
        if (!how.equals("still")) walk(game.player, Math.min(delta, 0.1f));
    }

    private int number(int at, int otherwise) {
        return maze.length > at ? Integer.parseInt(maze[at].trim()) : otherwise;
    }

    // The maze

    private void go(Game game, int size, int monsters) {
        long began = System.nanoTime();
        Level made = make(size | 1, monsters);
        KryoSerializer.saveLevel(Gdx.files.local(FILE), made);
        TriggeredWarp warp = new TriggeredWarp();
        warp.levelToLoad = FILE;
        warp.levelName = NAME;
        // A place of its own among the saved levels, or the game goes back to one it has been in.
        warp.travelPath = "maze-test";
        warp.generated = false;
        warp.ambientLightColor = new Color(0.4f, 0.4f, 0.4f, 1f);
        long ready = System.nanoTime();
        game.warpToLevel("maze-test", warp);
        Main.log("maze test: a maze of " + made.width + " by " + made.height + " with " + monsters + " monsters, made in " + (ready - began) / 1000000L
                + " ms; the host is in it after " + (System.nanoTime() - ready) / 1000000L + " ms more");
    }

    /** Passages one tile wide between walls one tile thick, with one dead end in two opened up so that ways round exist. */
    private static Level make(int size, int monsters) {
        Random random = new Random(size);
        boolean[][] open = new boolean[size][size];
        ArrayList<int[]> way = new ArrayList<int[]>();
        way.add(new int[] {1, 1});
        open[1][1] = true;
        int[][] sides = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        while (!way.isEmpty()) {
            int[] at = way.get(way.size() - 1);
            List<int[]> free = new ArrayList<int[]>();
            for (int[] side : sides) {
                int x = at[0] + side[0] * 2, y = at[1] + side[1] * 2;
                if (x > 0 && y > 0 && x < size - 1 && y < size - 1 && !open[x][y]) free.add(side);
            }
            if (free.isEmpty()) {
                way.remove(way.size() - 1);
                continue;
            }
            int[] side = free.get(random.nextInt(free.size()));
            open[at[0] + side[0]][at[1] + side[1]] = true;
            open[at[0] + side[0] * 2][at[1] + side[1] * 2] = true;
            way.add(new int[] {at[0] + side[0] * 2, at[1] + side[1] * 2});
        }
        for (int x = 1; x < size - 1; x += 2) {
            for (int y = 1; y < size - 1; y += 2) {
                int ways = 0;
                for (int[] side : sides) if (open[x + side[0]][y + side[1]]) ways++;
                if (ways != 1 || random.nextBoolean()) continue;
                int[] side = sides[random.nextInt(4)];
                int ox = x + side[0], oy = y + side[1];
                if (ox > 0 && oy > 0 && ox < size - 1 && oy < size - 1) open[ox][oy] = true;
            }
        }

        Level level = new Level();
        level.width = level.height = size;
        level.tiles = new Tile[size * size];
        level.tileMaterials = new TileMaterials[size * size];
        level.entities = new Array<Entity>();
        level.non_collidable_entities = new Array<Entity>();
        level.static_entities = new Array<Entity>();
        List<int[]> floor = new ArrayList<int[]>();
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                level.tiles[x + y * size] = open[x][y] ? new Tile() : Tile.NewSolidTile();
                if (open[x][y]) floor.add(new int[] {x, y});
            }
        }
        java.util.Collections.shuffle(floor, random);
        int next = 0, things = floor.size() / 12;
        for (int i = 0; i < monsters && next < floor.size(); i++) {
            Monster monster = Game.GetMonsterManager().GetMonster("UNDEAD", "SKELETON");
            put(level, monster, floor.get(next++));
        }
        for (int i = 0; i < things && next < floor.size(); i++) {
            put(level, EntityManager.instance.getEntity(i % 2 == 0 ? "Breakables" : "Rules", i % 2 == 0 ? "Crate" : "Pot_0"), floor.get(next++));
        }
        for (int i = 0; i < things / 2 && next < floor.size(); i++) put(level, new Gold(5), floor.get(next++));
        return level;
    }

    private static void put(Level level, Entity entity, int[] tile) {
        if (entity == null) return;
        entity.x = tile[0] + 0.5f;
        entity.y = tile[1] + 0.5f;
        entity.z = 0f;
        level.entities.add(entity);
    }

    // The player

    /** This player's part of the maze: one of nine, by number, the host in the middle one; its open tile nearest the centre of it. */
    private void place(Player me) {
        if (floors) {
            placeOnFloor(me);
            return;
        }
        int[] parts = {4, 0, 8, 2, 6, 1, 7, 3, 5};
        int part = how.equals("together") ? 4 : parts[main.mySlot() % parts.length];
        homeX = (int) (level.width * (part % 3 + 0.5f) / 3f);
        homeY = (int) (level.height * (part / 3 + 0.5f) / 3f);
        reach = how.equals("together") ? 4 : level.width / 6 - 1;
        double best = Double.MAX_VALUE;
        for (int x = 1; x < level.width - 1; x++) {
            for (int y = 1; y < level.height - 1; y++) {
                double away = Math.hypot(x - homeX, y - homeY);
                if (away >= best || !level.getTile(x, y).IsFree()) continue;
                best = away;
                toX = fromX = x;
                toY = fromY = y;
            }
        }
        me.x = toX + 0.5f;
        me.y = toY + 0.5f;
        me.z = level.getTile(toX, toY).getFloorHeight(me.x, me.y) + 0.5f;
        me.xa = me.ya = me.za = 0f;
        Main.log("maze test: this player stands at " + me.x + ", " + me.y + " and " + (how.equals("still") ? "stays there" : "walks from there"));
    }

    /** The tile of this player's floor nearest its middle that is as high as most of that floor (not over a well or a tall room). */
    private void placeOnFloor(Player me) {
        homeFloor = Integer.parseInt(how.substring(6));
        if (homeFloor < 0) homeFloor += Floors.floors();
        if (usual == null) heights();
        List<int[]> open = new ArrayList<int[]>();
        long sumX = 0, sumY = 0;
        for (int x = 1; x < level.width - 1; x++) {
            for (int y = 1; y < level.height - 1; y++) {
                if (!level.getTile(x, y).IsFree() || Floors.floor(x + 0.5f, y + 0.5f) != homeFloor || height(x, y) != usual[homeFloor]) continue;
                open.add(new int[] {x, y});
                sumX += x;
                sumY += y;
            }
        }
        if (open.isEmpty()) {
            Main.log("maze test: floor " + homeFloor + " has nowhere to stand");
            return;
        }
        homeX = (int) (sumX / open.size());
        homeY = (int) (sumY / open.size());
        double best = Double.MAX_VALUE;
        for (int[] at : open) {
            double away = Math.hypot(at[0] - homeX, at[1] - homeY);
            if (away >= best) continue;
            best = away;
            fromX = toX = at[0];
            fromY = toY = at[1];
        }
        me.x = toX + 0.5f;
        me.y = toY + 0.5f;
        me.z = height(toX, toY) + 0.5f;
        me.xa = me.ya = me.za = 0f;
        route.clear();
        toRamp = false;
        Main.log("maze test: this player stands on floor " + homeFloor + " of 0 to " + (Floors.floors() - 1) + " at " + me.x + ", " + me.y + ", " + me.z);
    }

    /** The height most of each floor is at. */
    private void heights() {
        usual = new float[Floors.floors()];
        List<java.util.Map<Float, Integer>> seen = new ArrayList<java.util.Map<Float, Integer>>();
        for (int k = 0; k < usual.length; k++) seen.add(new java.util.HashMap<Float, Integer>());
        for (int x = 1; x < level.width - 1; x++) {
            for (int y = 1; y < level.height - 1; y++) {
                if (!level.getTile(x, y).IsFree()) continue;
                java.util.Map<Float, Integer> floor = seen.get(Floors.floor(x + 0.5f, y + 0.5f));
                Integer n = floor.get(height(x, y));
                floor.put(height(x, y), n == null ? 1 : n + 1);
            }
        }
        for (int k = 0; k < usual.length; k++) {
            int most = 0;
            for (java.util.Map.Entry<Float, Integer> one : seen.get(k).entrySet()) {
                if (one.getValue() <= most) continue;
                most = one.getValue();
                usual[k] = one.getKey();
            }
        }
    }

    /** The way from here, a step at a time, to the nearest ramp or drop of this floor, or to some place on it. */
    private void plan() {
        toRamp = !toRamp;
        int floor = Floors.floor(toX + 0.5f, toY + 0.5f), size = level.width * level.height, end = -1;
        int[] from = new int[size];
        java.util.Arrays.fill(from, -1);
        java.util.ArrayDeque<Integer> next = new java.util.ArrayDeque<Integer>();
        List<Integer> flat = new ArrayList<Integer>();
        int start = toX + toY * level.width;
        from[start] = start;
        next.add(start);
        int[][] sides = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        while (!next.isEmpty()) {
            int at = next.remove(), x = at % level.width, y = at / level.width;
            float high = height(x, y);
            if (toRamp && Math.abs(high - usual[floor]) > 1.2f) {
                end = at;
                break;
            }
            if (high == usual[floor]) flat.add(at);
            for (int[] side : sides) {
                int bx = x + side[0], by = y + side[1], b = bx + by * level.width;
                if (bx < 1 || by < 1 || bx >= level.width - 1 || by >= level.height - 1 || from[b] >= 0 || !level.getTile(bx, by).IsFree()
                        || Floors.floor(bx + 0.5f, by + 0.5f) != floor || height(bx, by) - high > 0.3f) continue;
                from[b] = at;
                next.add(b);
            }
        }
        if (end < 0 && !flat.isEmpty()) end = flat.get(turns.nextInt(Math.min(flat.size(), 60)));
        for (int at = end; at >= 0 && at != start; at = from[at]) route.addFirst(new int[] {at % level.width, at / level.width});
    }

    private float height(int x, int y) {
        return level.getTile(x, y).getFloorHeight(x + 0.5f, y + 0.5f);
    }

    /** In a level of floors: moved onto another floor by the way they walked, they go on from there; two floors off, home. */
    private void crossed(Player me) {
        int at = Floors.floor(me.x, me.y);
        route.clear();
        if (Math.abs(at - homeFloor) > 2) {
            placeOnFloor(me);
            return;
        }
        fromX = toX = (int) me.x;
        fromY = toY = (int) me.y;
        Main.log("maze test: now on floor " + at + " (" + ++crossings + " crossings)");
    }

    private void walk(Player me, float delta) {
        float dx = toX + 0.5f - me.x, dy = toY + 0.5f - me.y, away = (float) Math.hypot(dx, dy), step = WALK * delta;
        if (away > 2f) {
            // Something else moved them (a level's start): from there.
            if (floors) crossed(me);
            else place(me);
            return;
        }
        if (away <= step) {
            if (floors) {
                if (route.isEmpty()) plan();
                if (route.isEmpty()) return;
                int[] next = route.remove();
                fromX = toX;
                fromY = toY;
                toX = next[0];
                toY = next[1];
                return;
            }
            int cameX = fromX, cameY = fromY;
            fromX = toX;
            fromY = toY;
            int[][] sides = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
            List<int[]> ways = new ArrayList<int[]>();
            for (int[] side : sides) {
                int x = fromX + side[0], y = fromY + side[1];
                if (!level.getTile(x, y).IsFree() || x == cameX && y == cameY) continue;
                if (Math.abs(x - homeX) <= reach && Math.abs(y - homeY) <= reach) ways.add(side);
            }
            int[] side = ways.isEmpty() ? new int[] {cameX - fromX, cameY - fromY} : ways.get(turns.nextInt(ways.size()));
            toX = fromX + side[0];
            toY = fromY + side[1];
            return;
        }
        me.x += dx / away * step;
        me.y += dy / away * step;
        me.xa = me.ya = 0f;
        me.rot = (float) Math.atan2(dx, dy);
        if (floors) me.z = Math.max(me.z, level.getTile((int) me.x, (int) me.y).getFloorHeight(me.x, me.y) + 0.5f);
    }
}
