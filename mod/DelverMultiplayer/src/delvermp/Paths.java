package delvermp;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.PathNode;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Pathfinding;
import com.interrupt.dungeoneer.partitioning.SpatialHash;

import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The game's map of "which way to the player", for one named player. The game keeps a single map and
 * redraws it around whoever sits in its "player" seat at that moment; with several players each has one of
 * their own, redrawn around them and nobody else.
 *
 * What the map is drawn on, the places to stand in a level and the ways between them, is the same for everyone and by far
 * the most of it (14 MB of memory in a maze of sixteen floors), so there is one of those, the one the game made as it loaded
 * the level (Ways), and every player's map uses it. A player's own is only how many steps off they are from the places within
 * the sixteen steps the game counts: a few hundred.
 *
 * The game's monsters read the steps from the places themselves, but only from the place they stand by and those one step
 * from it, right after asking which that is (GetNodeAt). So it is then that this player's steps are written there. Game
 * thread only, as every monster's turn is; the counting is done on the game's other threads and writes on no place.
 */
final class Paths extends Pathfinding {
    /** Steps to a place the player can't be reached from, or is too far from: the game's own number for it. */
    private static final short NONE = Short.MAX_VALUE;
    private static final float CHECK_EVERY = 300f;

    /** A level's places to stand, with the ways between them (each place holds its own), and where each is. */
    private static final class Ways {
        final Array<PathNode> places;
        private final SpatialHash where;
        private final Vector3 off = new Vector3();

        Ways(Array<PathNode> places, SpatialHash where) {
            this.places = places;
            this.where = where;
        }

        /** The place nearest to this spot, as the game picks it; null when there is none about. */
        synchronized PathNode nearest(float x, float y, float z) {
            Array<Entity> about = where.getEntitiesAt(x, y, 1f);
            PathNode best = null;
            float bestOff = 0f;
            for (int i = 0; i < about.size; i++) {
                PathNode place = (PathNode) about.get(i);
                float how = off.set(x, y, z).sub(place.loc).len2();
                if (best == null || how < bestOff) {
                    best = place;
                    bestOff = how;
                }
            }
            return best;
        }
    }

    volatile Player who;
    private volatile Ways ways;
    /** How many steps from the player each place within reach is; a new one each time, never changed after. */
    private volatile Map<PathNode, Short> steps = new IdentityHashMap<PathNode, Short>();
    private float sinceUpdate = 1000f, sinceCheck;
    // Where the player was when the steps were last counted, and on which map. Under counting.
    private final Object counting = new Object();
    private Ways countedOn;
    private float countedX, countedY, countedZ;

    private final Runnable update = new Runnable() {
        @Override
        public void run() {
            Player player = who;
            if (player != null) updatePlayerPathing(player);
        }
    };

    /** The game loads another level while this map is in its place. */
    @Override
    public void InitForLevel(Level level) {
        ways = null;
        try {
            // The game empties the lists it finds; the other players' maps go on using the old ones until they are given the new.
            field("allNodes").set(this, new Array<PathNode>());
            field("pathfindingSpatialHash").set(this, new SpatialHash(2));
        } catch (Exception hidden) {
            LogFile.problem("the game's map of the ways through a level could not be set apart", hidden);
        }
        // A Custom Game level of floors is set up quickly by that mod: the game's own way takes minutes on a big one.
        if (!Floors.paths(this, level)) super.InitForLevel(level);
        ways = made(this, level);
    }

    /**
     * Sets this player's map up for the level: on the one the game made as it loaded the level, or, if that one is not
     * this level's or can't be read, on one worked out again.
     */
    void use(Pathfinding made, Level level) {
        Ways found = made instanceof Paths ? ((Paths) made).ways : made(made, level);
        if (found == null) {
            InitForLevel(level);
        } else {
            scale = made.scale;
            offset = made.offset;
            width = made.width;
            height = made.height;
            ways = found;
        }
        steps = new IdentityHashMap<PathNode, Short>();
        sinceUpdate = 1000f;
        if (Dev.has("pathcheck")) Main.log("paths: " + (found == null ? "worked out again" : "using the level's own") + ": " + count(ways));
    }

    /** An ordinary one of the game's, on the same places: for playing alone again. */
    Pathfinding plain(Level level) {
        Pathfinding plain = new Pathfinding();
        Ways on = ways;
        if (on != null) {
            try {
                field("allNodes").set(plain, on.places);
                field("pathfindingSpatialHash").set(plain, on.where);
                // Far from anywhere, so that the way to the player is drawn at once.
                ((Vector3) field("lastPathfindingUpdateLoc").get(plain)).set(-100000f, -100000f, -100000f);
                plain.scale = scale;
                plain.offset = offset;
                plain.width = width;
                plain.height = height;
                for (int i = 0; i < on.places.size; i++) on.places.get(i).reset();
                return plain;
            } catch (Exception hidden) {
                LogFile.problem("the map of the ways through this level could not be handed back to the game; worked out again", hidden);
            }
        }
        if (!Floors.paths(plain, level)) plain.InitForLevel(level);
        return plain;
    }

    /** What one of the game's own holds for this level, or null. */
    @SuppressWarnings("unchecked")
    private static Ways made(Pathfinding by, Level level) {
        if (by == null || by.width != level.width * (int) by.scale || by.height != level.height * (int) by.scale) return null;
        try {
            Array<PathNode> places = (Array<PathNode>) field("allNodes").get(by);
            return places.size == 0 ? null : new Ways(places, (SpatialHash) field("pathfindingSpatialHash").get(by));
        } catch (Exception hidden) {
            LogFile.problem("the game's map of the ways through a level could not be read; worked out again", hidden);
            return null;
        }
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = Pathfinding.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    // For the monsters

    /** The place by this spot, with this player's steps written on it and on every place one step (or one drop) from it. */
    @Override
    public PathNode GetNodeAt(float x, float y, float z) {
        Ways on = ways;
        PathNode place = on == null ? null : on.nearest(x, y, z);
        if (place == null) return null;
        Map<PathNode, Short> now = steps;
        write(now, place);
        write(now, place.getConnections());
        write(now, place.getJumps());
        return place;
    }

    private static void write(Map<PathNode, Short> steps, Array<PathNode> places) {
        for (int i = 0; i < places.size; i++) write(steps, places.get(i));
    }

    private static void write(Map<PathNode, Short> steps, PathNode place) {
        Short away = steps.get(place);
        place.playerSmell = away == null ? NONE : away;
    }

    @Override
    public Array<PathNode> GetNodes() {
        Ways on = ways;
        return on == null ? new Array<PathNode>() : on.places;
    }

    // Counting

    @Override
    public void tick(float delta) {
        sinceUpdate += delta;
        if (sinceUpdate > PathUpdateTime) {
            sinceUpdate = 0f;
            Game.threadPool.submit(update);
        }
        if (Dev.has("pathcheck") && (sinceCheck += delta) > CHECK_EVERY) {
            sinceCheck = 0f;
            check();
        }
    }

    @Override
    public Runnable GetRunnable() {
        return update;
    }

    /** Counts the steps again if the player has moved, as the game does: up to sixteen, along ways that are open. */
    @Override
    public void updatePlayerPathing(Player player) {
        synchronized (counting) {
            Ways on = ways;
            if (on == null) return;
            float x = player.x, y = player.y, z = player.z;
            float dx = x - countedX, dy = y - countedY, dz = z - countedZ;
            if (countedOn == on && dx * dx + dy * dy + dz * dz <= 0.2f * 0.2f) return;
            steps = count(on, on.nearest(x, y, z));
            countedOn = on;
            countedX = x;
            countedY = y;
            countedZ = z;
        }
    }

    private static Map<PathNode, Short> count(Ways on, PathNode from) {
        Map<PathNode, Short> steps = new IdentityHashMap<PathNode, Short>(512);
        if (from == null) return steps;
        Array<PathNode> reached = new Array<PathNode>(512);
        reached.add(from);
        steps.put(from, (short) 0);
        // In the order reached, so each is first come to by the fewest steps.
        for (int i = 0; i < reached.size; i++) {
            PathNode place = reached.get(i);
            short next = (short) (steps.get(place) + 1);
            if (next > MaxTraversal) break;
            Array<PathNode> ways = place.getConnections();
            for (int k = 0; k < ways.size; k++) {
                PathNode to = ways.get(k);
                if (!to.nodeEnabled || steps.containsKey(to)) continue;
                steps.put(to, next);
                reached.add(to);
            }
        }
        return steps;
    }

    // Test only (pathcheck)

    /** Whether the steps counted here are those the game itself would write on every place of the level. */
    private void check() {
        Player player = who;
        Ways on = ways;
        if (player == null || on == null) return;
        long began = System.nanoTime();
        Map<PathNode, Short> mine = count(on, on.nearest(player.x, player.y, player.z));
        long took = System.nanoTime() - began;
        Pathfinding games = plain(Game.instance.level);
        began = System.nanoTime();
        games.updatePlayerPathing(player);
        long gameTook = System.nanoTime() - began;
        int wrong = 0;
        for (int i = 0; i < on.places.size; i++) {
            Short away = mine.get(on.places.get(i));
            if (on.places.get(i).playerSmell != (away == null ? NONE : away)) wrong++;
        }
        Main.log("paths: " + mine.size() + " places within " + MaxTraversal + " steps, " + (wrong == 0 ? "the same as" : wrong + " NOT the same as")
                + " the game's own; counted in " + took / 1000L + " us, the game's way " + gameTook / 1000L + " us");
    }

    private static String count(Ways on) {
        if (on == null) return "none";
        IdentityHashMap<PathNode, Boolean> seen = new IdentityHashMap<PathNode, Boolean>();
        int ways = 0, drops = 0;
        for (int i = 0; i < on.places.size; i++) {
            PathNode place = on.places.get(i);
            // The game lists a place once for each quarter of its tile.
            if (seen.put(place, true) != null) continue;
            ways += place.getConnections().size;
            drops += place.getJumps().size;
        }
        return seen.size() + " places, " + ways + " ways, " + drops + " drops";
    }
}
