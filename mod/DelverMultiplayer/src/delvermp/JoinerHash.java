package delvermp;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.partitioning.SpatialHash;

/**
 * The level's map of which entities are where, able to show one more that is not in the level.
 *
 * Everything in the game that asks "what is near here" (a monster walking, an arrow or spell flying, an
 * explosion) asks the level's spatial hash. The other player is never in the level, so
 * nothing finds them. While {@link #extra} is set, every question about a place near it finds it as well,
 * and the game's own checks then treat it like any other solid entity there: monsters stop at it,
 * projectiles hit it, explosions reach it. Monsters sets it only for the length of the turns it runs, so
 * the host's own player, weapons and spells never meet the other player.
 *
 * The level keeps this in a transient field, so it is never saved; the level rebuilds its contents every
 * frame, as it does its own.
 */
final class JoinerHash extends SpatialHash {
    /** The cell size the game gives every level's hash. */
    static final int CELL = 2;

    /** Found by every question asked near it, while set. */
    Entity extra;

    JoinerHash() {
        super(CELL);
    }

    @Override
    public Array<Entity> getEntitiesAt(float x, float y, float colSize) {
        Array<Entity> found = super.getEntitiesAt(x, y, colSize);
        Entity also = extra;
        if (also != null) {
            // Generous: every caller goes on to check the real distance or overlap itself.
            float reach = (colSize + 1f) * CELL + Math.max(also.collision.x, also.collision.y);
            if (Math.abs(also.x - x) <= reach && Math.abs(also.y - y) <= reach && !found.contains(also, true)) found.add(also);
        }
        return found;
    }
}
