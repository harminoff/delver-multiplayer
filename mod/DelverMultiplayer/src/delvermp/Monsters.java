package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Pathfinding;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.nio.ByteBuffer;

/**
 * Makes the host's monsters deal with two players, without changing any of the game's classes.
 *
 * A monster finds "the player" in two places: the game's player seat, and the game's map of the way to
 * the player. Each frame, before the game runs, every living monster that is nearer the other player is
 * given its turn here instead of in the game's own loop, with the other player's stand-in in the seat and
 * the other player's map in place. The game's loop then skips that monster (it has a flag for that).
 *
 * In the joiner's game the monsters are held still: the host's game is the one that runs them.
 */
final class Monsters extends Feature {
    final RemotePlayer other = new RemotePlayer();
    private Paths hostPaths, otherPaths;
    private Level pathsLevel;
    private final Color flashWas = new Color();
    /** For the dev helper: how many monsters took their turn against the other player last frame. */
    int tookOver;
    /** Joiner: what the host's monsters did to this player, waiting to be worked out here. */
    private final Array<RemotePlayer.Hit> hitsWaiting = new Array<RemotePlayer.Hit>();
    /** The monsters that took their last turn here, against the other player. */
    private final java.util.Set<Monster> here = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Monster, Boolean>());
    private final HazardTest test = HazardTest.ifWanted(this);

    @Override
    void frame(Game game, boolean together) {
        if (main.hosting()) {
            if (!together) return;
            host(game, main.otherX(), main.otherY(), main.otherZ());
            if (test != null) test.frame(game, main.otherX(), main.otherY());
            sendHits();
        } else {
            if (together) hold(game);
            takeHits(game, together);
        }
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type != Link.HIT) return false;
        if (main.hosting() || body.remaining() != 9) return true;
        boolean roll = body.get() != 0;
        int amount = body.getInt(), kind = body.getInt();
        Weapon.DamageType[] kinds = Weapon.DamageType.values();
        hitsWaiting.add(new RemotePlayer.Hit(roll, amount, kind < 0 || kind >= kinds.length ? Weapon.DamageType.PHYSICAL : kinds[kind]));
        return true;
    }

    @Override
    void levelShared(Game game) {
        if (test != null) test.levelShared(game, main.hosting());
    }

    /** Whether the monster's last turn was taken here, against the other player. */
    boolean tookTurnHere(Monster monster) {
        return here.contains(monster);
    }

    @Override
    void stopped() {
        stop();
        hitsWaiting.clear();
    }

    private void sendHits() {
        for (RemotePlayer.Hit hit : other.hits) {
            ByteBuffer body = ByteBuffer.allocate(9);
            body.put((byte) (hit.roll ? 1 : 0)).putInt(hit.amount).putInt(hit.type == null ? -1 : hit.type.ordinal());
            main.send(Link.HIT, body.array());
            Main.log("a monster " + (hit.roll ? "attacked the other player with strength " : "did the other player damage of ") + hit.amount);
        }
        other.hits.clear();
    }

    /** Works out, with this player's own armour and luck, what the host's monsters did. */
    private void takeHits(Game game, boolean together) {
        if (together) {
            Player player = game.player;
            for (RemotePlayer.Hit hit : hitsWaiting) {
                int before = player.hp;
                int dealt = hit.roll ? player.damageRoll(hit.amount, hit.type, null) : player.takeDamage(hit.amount, hit.type, null);
                if (dealt > 0) player.hitEffect(game.level, hit.type);
                Main.log("hit by the host's monster: health " + before + " to " + player.hp);
            }
        }
        hitsWaiting.clear();
    }

    /** Host: gives the monsters nearer the other player their turn against that player. */
    private void host(Game game, float x, float y, float z) {
        Level level = game.level;
        Player mine = game.player;
        other.x = x;
        other.y = y;
        other.z = z;
        other.hp = other.maxHp;

        if (hostPaths == null) {
            hostPaths = new Paths();
            hostPaths.InitForLevel(level);
            Game.pathfinding = hostPaths;
            otherPaths = new Paths();
            otherPaths.who = other;
            pathsLevel = null;
        }
        hostPaths.who = mine;
        if (pathsLevel != level) {
            otherPaths.InitForLevel(level);
            pathsLevel = level;
        }

        tookOver = 0;
        here.clear();
        if (game.gameOver || (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame())) return;
        // The game's own measure of a turn: sixtieths of a second, never more than five at once.
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.083f) * 60f * game.GetGameTimeScale();
        otherPaths.tick(delta);

        float flashTimer = Game.flashTimer, flashLength = Game.flashLength;
        flashWas.set(Game.flashColor);
        Array<Entity> entities = level.entities;
        try {
            game.player = other;
            Game.pathfinding = otherPaths;
            for (int i = 0; i < entities.size; i++) {
                Entity entity = entities.get(i);
                if (!(entity instanceof Monster) || !entity.isActive) continue;
                Monster monster = (Monster) entity;
                // The dying finish in the game's own loop, which also clears them away.
                if (!monster.isAlive()) continue;
                if (distance2(monster, other) >= distance2(monster, mine)) continue;
                monster.skipTick = true;
                monster.tick(level, delta);
                here.add(monster);
                tookOver++;
            }
        } finally {
            game.player = mine;
            Game.pathfinding = hostPaths;
            // A hit on the other player is not a hit on this one: the screen does not flash for it.
            Game.flashTimer = flashTimer;
            Game.flashLength = flashLength;
            Game.flashColor.set(flashWas);
        }
    }

    /** Joiner: this game's own monsters stand still. */
    private void hold(Game game) {
        Array<Entity> entities = game.level.entities;
        for (int i = 0; i < entities.size; i++) {
            Entity entity = entities.get(i);
            if (entity instanceof Monster && entity.isActive && ((Monster) entity).isAlive()) entity.skipTick = true;
        }
    }

    /** Puts the game's single map back, for playing alone. */
    private void stop() {
        if (hostPaths == null) return;
        hostPaths = null;
        otherPaths = null;
        pathsLevel = null;
        other.hits.clear();
        Pathfinding plain = new Pathfinding();
        Game game = Game.instance;
        if (game != null && game.level != null) plain.InitForLevel(game.level);
        Game.pathfinding = plain;
    }

    private static float distance2(Entity a, Entity b) {
        float dx = a.x - b.x, dy = a.y - b.y;
        return dx * dx + dy * dy;
    }
}
