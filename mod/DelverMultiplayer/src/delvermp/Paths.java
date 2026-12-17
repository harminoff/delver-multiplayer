package delvermp;

import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Pathfinding;

/**
 * The game's map of "which way to the player", for one named player. The game keeps a single map and
 * redraws it around whoever sits in its "player" seat at that moment; with several players each gets a map of
 * their own, redrawn around them and nobody else.
 */
final class Paths extends Pathfinding {
    volatile Player who;
    private float sinceUpdate = 1000f;

    private final Runnable update = new Runnable() {
        @Override
        public void run() {
            Player player = who;
            if (player != null) updatePlayerPathing(player);
        }
    };

    @Override
    public void InitForLevel(com.interrupt.dungeoneer.game.Level level) {
        // A Custom Game level of floors is set up quickly by that mod: the game's own way takes minutes on a big one.
        if (!Floors.paths(this, level)) super.InitForLevel(level);
    }

    @Override
    public void tick(float delta) {
        sinceUpdate += delta;
        if (sinceUpdate > PathUpdateTime) {
            sinceUpdate = 0f;
            Game.threadPool.submit(update);
        }
    }

    @Override
    public Runnable GetRunnable() {
        return update;
    }
}
