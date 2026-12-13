package delvermp;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.partitioning.SpatialHash;

/**
 * The level's map of which entities are where, able to show more that are not in the level: the other
 * players' stand-ins.
 *
 * Everything in the game that asks "what is near here" (a monster walking, an arrow or spell flying, an
 * explosion) asks the level's spatial hash. The other players are never in the level, so nothing finds them.
 * While {@link #extras} holds some, every question about a place near one finds it as well, and the game's own
 * checks then treat it like any other solid entity there: monsters stop at it, projectiles hit it, explosions
 * reach it. Monsters and Fixtures fill it only for the length of the turns they run, so the host's own player,
 * weapons and spells never meet the other players.
 *
 * The level keeps this in a transient field, so it is never saved; the level rebuilds its contents every
 * frame, as it does its own.
 */
final class JoinerHash extends SpatialHash {
    /** The cell size the game gives every level's hash. */
    static final int CELL = 2;

    /** Found by every question asked near them, while listed. Cleared again by whoever filled it. */
    final Array<Entity> extras = new Array<Entity>(false, 4);

    JoinerHash() {
        super(CELL);
    }

    @Override
    public Array<Entity> getEntitiesAt(float x, float y, float colSize) {
        Array<Entity> found = super.getEntitiesAt(x, y, colSize);
        for (int i = 0; i < extras.size; i++) {
            Entity also = extras.get(i);
            // Generous: every caller goes on to check the real distance or overlap itself.
            float reach = (colSize + 1f) * CELL + Math.max(also.collision.x, also.collision.y);
            if (Math.abs(also.x - x) <= reach && Math.abs(also.y - y) <= reach && !found.contains(also, true)) found.add(also);
        }
        return found;
    }
}
