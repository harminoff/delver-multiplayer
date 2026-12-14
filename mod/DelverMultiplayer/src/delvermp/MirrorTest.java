package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * Test-only behaviour for Mirror, mostly for the first dungeon level a test reaches. Off unless
 * DELVERMP_TEST names these options (see Dev for the rest):
 *
 *   lure=S     S seconds into the level, once another player is shown, move the level's own monster
 *              nearest the first player shown (the lowest slot) to a free tile beside them, so one of the
 *              level's monsters moves in front of every game
 *   kill=S     S seconds into the level, kill the lured monster and every monster that appeared in the level
 *              after it was sent (the skeleton "monster" puts there)
 *   onward=S   S seconds into the level, take the stairs down, to see the numbering in step again after
 *              a level change
 *   drop=N     (joiner) in the first dungeon level, take N monsters out of this game's copy of the level
 *              before the host's list arrives: they should be reported missing and sent again
 *   stray      (joiner) in the first dungeon level, put a skeleton of this game's own beside the player
 *              before the host's list arrives and another ten seconds later: both should be taken away
 *   face       (joiner) keep the player turned to the nearest mirrored monster in sight, so shot=DIR
 *              pictures show one (face alone; Dev's face=A, with a value, is something else)
 *
 * Every two seconds it logs where the host has the monsters it is watching, to set beside each joiner's log,
 * and which players have the level's numbers (Mirror.ready(Peer)). With three or more games, run the joiners
 * a while apart (run-party.sh --gap) so a late one is sent the level alone, mid-level.
 */
final class MirrorTest {
    static final boolean ON = System.getenv("DELVERMP_TEST") != null;

    private final Mirror mirror;
    private final float lureAt = seconds("lure"), killAt = seconds("kill"), onwardAt = seconds("onward");

    private Level level;
    private int dungeons;
    private float clock, logClock;
    private boolean lured, killed, finished, went;
    private Monster lure;
    private final Array<Monster> doomed = new Array<Monster>();

    MirrorTest(Mirror mirror) {
        this.mirror = mirror;
    }

    private static float seconds(String option) {
        String value = Dev.value(option);
        try {
            return value == null ? -1f : Float.parseFloat(value);
        } catch (NumberFormatException bad) {
            return -1f;
        }
    }

    void levelShared(Game game) {
        level = game.level;
        clock = 0f;
        lured = killed = finished = went = strayed = false;
        lure = null;
        doomed.clear();
        if (inDungeon(game)) dungeons++;
        if (mirror.main.hosting() || !inDungeon(game) || dungeons != 1) return;
        // Joiner, before the host's list arrives: make the two games disagree, to see it noticed and mended.
        int drop = (int) seconds("drop");
        for (int i = 0; i < level.entities.size && drop > 0; i++) {
            Entity entity = level.entities.get(i);
            if (!(entity instanceof Monster)) continue;
            EntityBytes.remove(level, entity);
            Main.log("mirror test: took " + Ids.describe(entity) + " at " + Mirror.round(entity.x) + ", " + Mirror.round(entity.y)
                    + " out of this game's level before the host's list arrived");
            drop--;
            i--;
        }
        if (Dev.has("stray")) stray(game, "before the host's list arrived");
    }

    private boolean strayed;

    /** Joiner: a skeleton of this game's own making, beside the player, that the host knows nothing of. */
    private void stray(Game game, String when) {
        Monster skeleton = Game.GetMonsterManager().GetMonster("UNDEAD", "SKELETON");
        if (skeleton == null) return;
        skeleton.x = game.player.x;
        skeleton.y = game.player.y + 1f;
        skeleton.z = game.level.getTile((int) skeleton.x, (int) skeleton.y).getFloorHeight(skeleton.x, skeleton.y) + 0.5f;
        game.level.SpawnEntity(skeleton);
        Main.log("mirror test: put a skeleton of this game's own at " + skeleton.x + ", " + skeleton.y + ", " + when);
    }

    void frame(Game game, boolean together) {
        if (game.level != level || !inDungeon(game)) return;
        float delta = Gdx.graphics.getDeltaTime();
        clock += delta;
        logClock += delta;
        if (logClock > 2f) {
            logClock = 0f;
            watch();
        }
        if (dungeons != 1) return;
        Peer shown = firstShown();
        if (!lured && lureAt >= 0f && clock > lureAt && together && shown != null) {
            lured = true;
            lureOne(game, shown);
        }
        if (!killed && killAt >= 0f && clock > killAt) {
            killed = true;
            killThem();
        }
        if (killed && !finished && clock > killAt + 6f) {
            finished = true;
            // A dying monster finishes in the game's own loop; one too far from the host to run gets help.
            for (Monster monster : doomed) {
                if (monster.isActive) {
                    monster.die(level);
                    Main.log("mirror test: " + monster.name + " had not finished dying; made to");
                }
            }
        }
        if (!went && onwardAt >= 0f && clock > onwardAt) {
            went = true;
            Main.log("mirror test: taking the stairs down");
            StairsGate.letThrough("the mirror test's own stairs down");
            GameApplication.ShowLevelChangeScreen(new Stairs(Stairs.StairDirection.down));
        }
    }

    private static boolean inDungeon(Game game) {
        String name = game.level.levelName;
        return name != null && name.startsWith("Dungeon");
    }

    /** Joiner, with "face": turns the player to the nearest mirrored monster in sight, for pictures. */
    void joinFrame(Game game) {
        if (game.level == level && inDungeon(game) && dungeons == 1) {
            clock += Gdx.graphics.getDeltaTime();
            if (!strayed && Dev.has("stray") && clock > 10f) {
                strayed = true;
                stray(game, "ten seconds into the level");
            }
        }
        if (!"".equals(Dev.value("face"))) return;
        Player me = game.player;
        Entity best = null;
        float bestDistance = 8f;
        for (IntMap.Entry<Entity> entry : mirror.ids.entries()) {
            Entity entity = entry.value;
            float distance = (float) Math.hypot(entity.x - me.x, entity.y - me.y);
            if (distance < 1f || distance >= bestDistance || !game.level.canSee(me.x, me.y, entity.x, entity.y)) continue;
            bestDistance = distance;
            best = entity;
        }
        if (best == null) return;
        me.rot = (float) Math.atan2(best.x - me.x, best.y - me.y);
        if (best != faced) {
            faced = best;
            Main.log("mirror test: facing " + Ids.describe(best) + " " + mirror.ids.of(best) + ", " + Mirror.round(bestDistance) + " tiles away");
        }
    }

    private Entity faced;

    /** The other player shown in this level with the lowest slot, or null. */
    private Peer firstShown() {
        for (Peer peer : mirror.main.peers()) {
            if (peer.here() && peer.standIn() != null) return peer;
        }
        return null;
    }

    /** The level's own monster nearest this player, put on a free tile two to four tiles from them. */
    private void lureOne(Game game, Peer near) {
        float ox = near.x(), oy = near.y();
        Monster best = null;
        float bestDistance = Float.MAX_VALUE;
        for (IntMap.Entry<Entity> entry : mirror.ids.entries()) {
            if (entry.key > mirror.manifestTop || !(entry.value instanceof Monster)) continue;
            Monster monster = (Monster) entry.value;
            if (!monster.isActive || !monster.isAlive()) continue;
            float distance = (float) Math.hypot(monster.x - ox, monster.y - oy);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = monster;
            }
        }
        if (best == null) {
            Main.log("mirror test: the level has no monster of its own to lure");
            return;
        }
        int[] spot = spotNear(game, ox, oy);
        if (spot == null) {
            Main.log("mirror test: nowhere free near the other player to put a monster");
            return;
        }
        float fromX = best.x, fromY = best.y;
        best.x = spot[0] + 0.5f;
        best.y = spot[1] + 0.5f;
        best.z = level.getTile(spot[0], spot[1]).getFloorHeight(best.x, best.y) + 0.5f;
        best.xa = 0f;
        best.ya = 0f;
        best.za = 0f;
        best.targetx = best.x;
        best.targety = best.y;
        lure = best;
        Main.log("mirror test: lured " + best.name + " " + mirror.ids.of(best) + " from " + Mirror.round(fromX) + ", " + Mirror.round(fromY)
                + " (" + Mirror.round(bestDistance) + " tiles from " + near + ") to " + best.x + ", " + best.y);
    }

    private int[] spotNear(Game game, float ox, float oy) {
        int cx = (int) ox, cy = (int) oy;
        float floor = level.getTile(cx, cy).floorHeight;
        for (int far = 2; far <= 4; far++) {
            for (int dx = -far; dx <= far; dx++) {
                for (int dy = -far; dy <= far; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != far || dy == 0) continue;   // not on the test's run
                    Tile tile = level.getTile(cx + dx, cy + dy);
                    if (!tile.IsFree() || tile.isWater() || Math.abs(tile.floorHeight - floor) > 0.26f || tile.ceilHeight - tile.floorHeight < 1f) continue;
                    if (!level.canSee(ox, oy, cx + dx + 0.5f, cy + dy + 0.5f)) continue;
                    if (level.checkEntityCollision(cx + dx + 0.5f, cy + dy + 0.5f, tile.floorHeight + 0.5f, 0.4f) != null) continue;
                    return new int[] {cx + dx, cy + dy};
                }
            }
        }
        return null;
    }

    private void killThem() {
        if (lure != null && lure.isActive) doomed.add(lure);
        for (IntMap.Entry<Entity> entry : mirror.ids.entries()) {
            if (entry.key > mirror.manifestTop && entry.value instanceof Monster && entry.value.isActive) {
                Monster monster = (Monster) entry.value;
                if (!doomed.contains(monster, true)) doomed.add(monster);
            }
        }
        for (Monster monster : doomed) {
            monster.hp = 0;
            Main.log("mirror test: killed " + monster.name + " " + mirror.ids.of(monster) + " at " + Mirror.round(monster.x) + ", " + Mirror.round(monster.y));
        }
        if (doomed.size == 0) Main.log("mirror test: nothing to kill");
    }

    /** Where the host has the lured monster and the ones that appeared later. */
    private void watch() {
        StringBuilder line = new StringBuilder();
        for (IntMap.Entry<Entity> entry : mirror.ids.entries()) {
            Entity entity = entry.value;
            if (entry.key <= mirror.manifestTop && entity != lure) continue;
            line.append("; ").append(Ids.describe(entity)).append(' ').append(entry.key).append(" at ").append(Mirror.round(entity.x)).append(", ")
                    .append(Mirror.round(entity.y)).append(" frame ").append(entity.tex)
                    .append(entity instanceof Monster && !((Monster) entity).isAlive() ? " (dying)" : "");
        }
        StringBuilder ready = new StringBuilder();
        for (Peer peer : mirror.main.peers()) {
            ready.append(ready.length() == 0 ? "" : ", ").append(peer.slot()).append(mirror.ready(peer) ? " yes" : " no");
        }
        Main.log("mirror test: host has " + mirror.ids.size() + " monster(s) numbered" + line + "; players with the numbers: " + ready);
    }
}
