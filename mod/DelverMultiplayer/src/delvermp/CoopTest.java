package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;

/**
 * Test behaviour for the stairs rule and downed players, for games with nobody at the keyboard. Off unless
 * DELVERMP_TEST names one of these (times are seconds since this game first had both players in a level):
 *
 *   stairs=T[:T...]    at each time, stand on the stairs down and press Use (the press goes through the
 *                      game's input, so the stairs rule has to catch it)
 *   upstairs=T[:T...]  the same with the stairs up
 *   warp=T[:T...]      the same with the level's warp (the game's other way between levels)
 *   firewarp=T         fire the level's warp from where the player stands, as the game's own Use on it
 *                      would (the stairs rule has to hold it back)
 *   down=T             set this player's health to zero
 *   revive=T           stand on the other player and hold Use until they are up (ten seconds at most)
 *   coop               say every four seconds what the stairs rule and Downed think (on with any of the above)
 */
final class CoopTest extends Feature {
    private final float[] downStairs = times("stairs"), upStairs = times("upstairs"), warps = times("warp");
    private final float downAt = time("down"), reviveAt = time("revive"), fireAt = time("firewarp");
    private final boolean on = Dev.has("coop") || downStairs.length > 0 || upStairs.length > 0 || warps.length > 0 || downAt >= 0f || reviveAt >= 0f || fireAt >= 0f;

    private float clock = -1f, reportClock;
    private int downDone, upDone, warpDone;
    private boolean fell, revived, fired;
    private boolean holdingUse;
    private float heldFor;
    /** Stairs (or warp) stood on, waiting for the camera to catch up before Use is pressed; then checked. */
    private Entity standing;
    private Level standingIn;
    private int frames;

    @Override
    void frame(Game game, boolean together) {
        if (!on) return;
        float delta = Gdx.graphics.getDeltaTime();
        if (clock < 0f) {
            if (!together) return;
            clock = 0f;
            Main.log("coop test: both players in " + game.level.levelName + "; the clock starts");
        }
        clock += delta;
        Player player = game.player;

        if (standing != null) press(game);
        if (downDone < downStairs.length && clock >= downStairs[downDone]) {
            downDone++;
            stand(game, Stairs.StairDirection.down);
        } else if (upDone < upStairs.length && clock >= upStairs[upDone]) {
            upDone++;
            stand(game, Stairs.StairDirection.up);
        } else if (warpDone < warps.length && clock >= warps[warpDone]) {
            warpDone++;
            standOnWarp(game);
        }
        if (!fired && fireAt >= 0f && clock >= fireAt) {
            fired = true;
            TriggeredWarp warp = warp(game.level);
            if (warp == null) {
                Main.log("coop test: no warp to fire in " + game.level.levelName);
            } else {
                Main.log("coop test: firing the warp to " + warp.levelName + " from " + Math.round(Math.hypot(player.x - warp.x, player.y - warp.y)) + " tiles away");
                warp.use(player, 0f, 0f);
            }
        }
        if (!fell && downAt >= 0f && clock >= downAt) {
            fell = true;
            Main.log("coop test: health " + player.hp + " to 0");
            player.hp = 0;
        }
        if (!revived && reviveAt >= 0f && clock >= reviveAt) {
            revived = true;
            if (together) {
                player.x = main.otherX() + 0.3f;
                player.y = main.otherY();
                player.z = main.otherZ();
                player.xa = 0f;
                player.ya = 0f;
            }
            holdingUse = true;
            heldFor = 0f;
            Main.log("coop test: standing on the other player at " + player.x + ", " + player.y + " and holding Use (the other player is " + (main.downed.otherDown() ? "down" : "up") + ")");
        }
        if (holdingUse) {
            heldFor += delta;
            boolean done = heldFor > 0.5f && !main.downed.otherDown();
            hold(game.input, !done && heldFor < 10f);
            if (done || heldFor >= 10f) {
                holdingUse = false;
                Main.log("coop test: let go of Use after " + round(heldFor) + " s; the other player is " + (main.downed.otherDown() ? "still down" : "up"));
            }
        }

        reportClock += delta;
        if (reportClock >= 4f) {
            reportClock = 0f;
            Entity mine = main.stairs.mine();
            FileHandle save = Game.getFile("save/" + game.getSaveSlot() + "/");
            Main.log("coop test t=" + Math.round(clock) + ": " + game.level.levelName + "; at " + (mine == null ? "nothing" : PartyStairs.name(mine))
                    + "; other at " + main.stairs.theirKind() + "; down: me " + main.downed.meDown() + ", other " + main.downed.otherDown()
                    + "; health " + player.hp + " of " + player.maxHp + (player.isDead ? " (lying down)" : "")
                    + "; save folder " + (save.exists() ? "there (" + save.list().length + " entries)" : "missing"));
        }
    }

    @Override
    void stopped() {
        if (holdingUse && Game.instance != null) hold(Game.instance.input, false);
        holdingUse = false;
    }

    /** Stands on the stairs and looks down at them; Use is pressed two frames later, once the camera is there. */
    @SuppressWarnings("unchecked")
    private void stand(Game game, Stairs.StairDirection direction) {
        Level level = game.level;
        Stairs stairs = direction == Stairs.StairDirection.down ? level.down : level.up;
        if (stairs == null) {
            for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
                if (list == null) continue;
                for (Entity entity : list) {
                    if (entity instanceof Stairs && ((Stairs) entity).direction == direction) stairs = (Stairs) entity;
                }
            }
        }
        if (stairs == null) {
            Main.log("coop test: no stairs " + direction + " in " + level.levelName);
            return;
        }
        Player player = game.player;
        player.x = stairs.x;
        player.y = stairs.y + 0.05f;
        player.z = level.getTile((int) stairs.x, (int) stairs.y).floorHeight + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
        player.yrot = -1.2f;
        standing = stairs;
        standingIn = level;
        frames = 0;
        Main.log("coop test: standing on the stairs " + direction + " at " + stairs.x + ", " + stairs.y + " in " + level.levelName);
    }

    @SuppressWarnings("unchecked")
    private static TriggeredWarp warp(Level level) {
        TriggeredWarp warp = null;
        for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (entity instanceof TriggeredWarp && entity.isActive) warp = (TriggeredWarp) entity;
            }
        }
        return warp;
    }

    private void standOnWarp(Game game) {
        Level level = game.level;
        TriggeredWarp warp = warp(level);
        if (warp == null) {
            Main.log("coop test: no warp in " + level.levelName);
            return;
        }
        Player player = game.player;
        player.x = warp.x;
        player.y = warp.y;
        player.z = level.getTile((int) warp.x, (int) warp.y).floorHeight + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
        player.yrot = -0.6f;
        standing = warp;
        standingIn = level;
        frames = 0;
        Main.log("coop test: standing on the warp to " + warp.levelName + " at " + warp.x + ", " + warp.y + " in " + level.levelName);
    }

    private void press(Game game) {
        frames++;
        if (frames == 3) {
            main.stairs.lastCaught = null;
            Integer key = Actions.keyBindings.get(Actions.Action.USE);
            if (key != null && game.input != null) game.input.keyEvents.add(key);
            Main.log("coop test: pressing Use on the " + PartyStairs.name(standing));
        } else if (frames == 5) {
            if (main.stairs.lastCaught == standing) {
                Main.log("coop test: the Use press put this player at the " + PartyStairs.name(standing));
            } else if (game.level == standingIn) {
                Main.log("coop test: the Use press did not reach the " + PartyStairs.name(standing) + "; putting this player there directly");
                main.stairs.ready(standing, "test helper");
            }
            standing = null;
        }
    }

    private static void hold(GameInput input, boolean down) {
        Integer key = Actions.keyBindings.get(Actions.Action.USE);
        if (input != null && key != null && key > 0 && key < input.keysDown.length) input.keysDown[key] = down;
    }

    private static float time(String option) {
        String value = Dev.value(option);
        if (value == null) return -1f;
        try {
            return Float.parseFloat(value.trim());
        } catch (NumberFormatException wrong) {
            Main.log("coop test: " + option + "=" + value + " is not a number of seconds");
            return -1f;
        }
    }

    private static float[] times(String option) {
        String value = Dev.value(option);
        if (value == null || value.trim().isEmpty()) return new float[0];
        String[] parts = value.split(":");
        float[] out = new float[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = Float.parseFloat(parts[i].trim());
        return out;
    }

    private static float round(float seconds) {
        return Math.round(seconds * 100f) / 100f;
    }
}
