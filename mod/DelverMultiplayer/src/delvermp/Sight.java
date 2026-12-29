package delvermp;

import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Host: how near each joiner is to a place in the level, which decides how much of what is there they are sent: the
 * level's things (Updates), the other players (Main.relay) and what is in flight (Flight).
 *
 *   CLOSE     within 18 tiles
 *   DISTANT   further, but as far as the level is drawn; and in a level of floors anything more than a few floors above
 *             or below, which can be seen at most down a shaft
 *   FAR       past what their game draws
 *
 * A joiner who is out watches another player, who may be anywhere: what is near any player is near them.
 */
final class Sight {
    static final int FAR = 0, DISTANT = 1, CLOSE = 2;
    /** How far is near, in tiles; and the distance goes so much past how far the level is drawn. */
    private static final float NEAR = 18f, PAST_SIGHT = 3f;
    /** In a level of floors, a tile up or down counts as this many along: three of a layered maze's floors are as far as NEAR. */
    private static final float HEIGHT = 3f;

    private final Main main;
    private final Map<Peer, Spot> spots = new IdentityHashMap<Peer, Spot>();
    private final Spot mine = new Spot();
    private final float[] by = new float[2];
    private float distant2;
    private boolean floors;

    /** Where a player stands, and in a level of floors how far along the map each floor's stacked spots are from their floor's. */
    private static final class Spot {
        float x, y, z;
        boolean here, watching;
        private float[] byX = new float[0], byY = new float[0];

        void at(boolean here, float x, float y, float z, int floors) {
            this.here = here;
            this.x = x;
            this.y = y;
            this.z = z;
            if (floors == 0) return;
            if (byX.length != floors) {
                byX = new float[floors];
                byY = new float[floors];
            }
            Arrays.fill(byX, Float.NaN);
        }
    }

    Sight(Main main) {
        this.main = main;
    }

    /** Every frame of a shared level, before anything asks: where everyone is now. */
    void frame(Game game) {
        Level level = game.level;
        float distant = Math.max(NEAR, level.viewDistance + PAST_SIGHT);
        distant2 = distant * distant;
        floors = Floors.on(level);
        int count = floors ? Floors.floors() : 0;
        mine.at(game.player != null, game.player == null ? 0f : game.player.x, game.player == null ? 0f : game.player.y, game.player == null ? 0f : game.player.z, count);
        spots.keySet().retainAll(main.peers());
        for (Peer peer : main.peers()) {
            Spot spot = spots.get(peer);
            if (spot == null) spots.put(peer, spot = new Spot());
            spot.at(peer.here(), peer.x(), peer.y(), peer.z(), count);
            spot.watching = main.downed.out(peer);
        }
    }

    /** No level is shared: nobody's place is known. */
    void none() {
        spots.clear();
    }

    /** The floor a place is on, for how(); 0 in a level that isn't one of floors. */
    int floor(float x, float y) {
        return floors ? Floors.floor(x, y) : 0;
    }

    /** How near this joiner, or whoever they may be watching, is to a place on this floor; FAR when they are not in the level. */
    int how(Peer peer, float x, float y, float z, int floor) {
        Spot spot = spots.get(peer);
        if (spot == null) return FAR;
        if (!spot.watching) return how(spot, x, y, z, floor);
        int best = how(mine, x, y, z, floor);
        for (Spot other : spots.values()) {
            if (best == CLOSE) break;
            best = Math.max(best, how(other, x, y, z, floor));
        }
        return best;
    }

    /**
     * Whether this joiner could see or hear something small and quick there (an arrow, a spell, an explosion): near them, or
     * as far as the level is drawn on the floor they are on.
     */
    boolean shows(Peer peer, float x, float y, float z) {
        int floor = floor(x, y), how = how(peer, x, y, z, floor);
        if (how != DISTANT || !floors) return how != FAR;
        Spot spot = spots.get(peer);
        return spot.watching || Floors.floor(spot.x, spot.y) == floor;
    }

    private int how(Spot from, float x, float y, float z, int floor) {
        if (!from.here) return FAR;
        float dx = from.x - x, dy = from.y - y, up = 0f;
        if (floors) {
            // What is right above or below is as near as it is high, wherever its floor lies in the level.
            if (Float.isNaN(from.byX[floor])) {
                Floors.shift(from.x, from.y, x, y, by);
                from.byX[floor] = by[0];
                from.byY[floor] = by[1];
            }
            dx += from.byX[floor];
            dy += from.byY[floor];
            up = (from.z - z) * HEIGHT;
        }
        float along2 = dx * dx + dy * dy;
        return along2 + up * up <= NEAR * NEAR ? CLOSE : along2 <= distant2 ? DISTANT : FAR;
    }
}
