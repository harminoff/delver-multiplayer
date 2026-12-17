package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.interrupt.dungeoneer.entities.Corpse;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Explosion;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;

/**
 * Test-only: corpses (DELVERMP_TEST). Times are in seconds after both players are in a dungeon level.
 *
 *   corpses=T:N     host: from T, a second apart, N skeletons appear beside the host's player and die a second later,
 *                   the first where the arena's players can both reach it (Dev's arena), each half a tile further on
 *   corpseburn      host: the last of those dies burning
 *   corpsequick     host: they die the moment they come, so no other game ever sees them alive
 *   corpserise=T    host: at T, the nearest whole corpse leaves the level, as one that rises does
 *   corpselog       every second, each corpse: monster, place, health, whether it is seen and whether it burns
 *   corpsehit=T:D+T:D...   at T, strike the nearest whole corpse for D, as a blow from the side does
 *   corpsepush=T    at T, shove the nearest whole corpse without hurting it
 *   corpseboom=T    at T, an explosion of this player's beside the nearest whole corpse
 *   corpsehack=T:S  at T, stand over the nearest whole corpse and swing at it with the attack key for S seconds
 */
final class CorpseTest extends Feature {
    private final float[][] make = plan("corpses"), hit = plan("corpsehit"), push = plan("corpsepush"), rise = plan("corpserise"), boom = plan("corpseboom"),
            hack = plan("corpsehack");
    private final boolean burn = Dev.has("corpseburn"), log = Dev.has("corpselog");
    private final boolean on = log || make.length + hit.length + push.length + boom.length + hack.length > 0;
    private Level level;
    private float clock = -1f, logClock, swing;
    private int made, hits;
    private boolean rose, pushed, boomed, hacking;
    private Monster doomed;
    private float dieAt;

    private static float[][] plan(String option) {
        return PitTest.plan(option);
    }

    @Override
    void frame(Game game, boolean together) {
        if (!on) return;
        if (game.level != level) {
            level = game.level;
            clock = -1f;
        }
        if (level == null || level.levelName == null || !level.levelName.startsWith("Dungeon") || !together && clock < 0f) return;
        float delta = Gdx.graphics.getDeltaTime();
        clock = clock < 0f ? 0f : clock + delta;
        Player me = game.player;
        if (doomed == null && make.length > 0 && made < (int) make[0][1] && clock > make[0][0] + made * 3f) {
            Monster monster = Game.instance.monsterManager.GetMonster("UNDEAD", "SKELETON");
            monster.x = me.x + 0.9f + made * 0.5f;
            monster.y = me.y;
            monster.z = me.z;
            monster.Init(level, 1);
            monster.hostile = false;
            monster.givesExp = false;   // or the level-up page stops the host
            level.SpawnEntity(monster);
            doomed = monster;
            dieAt = Dev.has("corpsequick") ? -1f : clock + 1.5f;
            made++;
        }
        if (doomed != null && clock > dieAt) {
            if (burn && made == (int) make[0][1]) {
                Fire fire = new Fire();
                fire.playAnimation();
                doomed.attach(fire);
            }
            doomed.hp = 0;
            doomed.die(level);
            Main.log("corpse test: " + doomed.name + " died at " + Mirror.round(doomed.x) + ", " + Mirror.round(doomed.y));
            doomed = null;
        }
        if (hits < hit.length && clock > hit[hits][0]) {
            Corpse corpse = nearest(me);
            if (corpse != null) {
                Main.log("corpse test: striking " + describe(corpse) + " for " + (int) hit[hits][1]);
                corpse.hit(1f, 0f, (int) hit[hits][1], 0.05f, Weapon.DamageType.PHYSICAL, me);
            } else Main.log("corpse test: no corpse to strike");
            hits++;
        }
        if (!rose && rise.length > 0 && clock > rise[0][0]) {
            rose = true;
            Corpse corpse = nearest(me);
            if (corpse != null) corpse.isActive = false;
            Main.log("corpse test: rose: " + (corpse == null ? "nothing" : describe(corpse)));
        }
        if (!pushed && push.length > 0 && clock > push[0][0]) {
            pushed = true;
            Corpse corpse = nearest(me);
            if (corpse != null) corpse.applyPhysicsImpulse(new Vector3(0f, 0.06f, 0f));
            Main.log("corpse test: pushed " + (corpse == null ? "nothing" : describe(corpse)));
        }
        if (!boomed && boom.length > 0 && clock > boom[0][0]) {
            boomed = true;
            Corpse corpse = nearest(me);
            if (corpse != null) {
                Explosion blast = new Explosion();
                blast.x = corpse.x - 0.3f;
                blast.y = corpse.y;
                blast.z = corpse.z;
                blast.damage = 12f;
                blast.impulseDistance = 2f;
                Main.log("corpse test: an explosion beside " + describe(corpse));
                level.SpawnEntity(blast);
            }
        }
        boolean now = hack.length > 0 && clock > hack[0][0] && clock < hack[0][0] + hack[0][1];
        if (now || hacking) {
            Corpse corpse = now ? nearest(me) : null;
            swing += delta;
            if (swing % 2f < delta) Main.log("corpse test: swinging with " + (me.GetHeldItem() == null ? "nothing" : me.GetHeldItem().name) + " at " + (corpse == null ? "nothing" : describe(corpse)) + " from " + Mirror.round(me.x) + "," + Mirror.round(me.y) + "," + Mirror.round(me.z) + " turned " + Mirror.round(me.rot) + " " + Mirror.round(me.yrot) + " charge " + me.attackCharge + " hand " + me.handAnimateTimer + " looking " + Game.camera.direction + " corpse z " + (corpse == null ? 0f : corpse.z) + " solid " + (corpse != null && corpse.isSolid));
            if (corpse != null) {
                me.x = corpse.x - 0.45f;
                me.y = corpse.y;
                me.rot = (float) Math.atan2(corpse.x - me.x, corpse.y - me.y);
                me.yrot = -1.0f;
            }
            Integer key = Actions.keyBindings.get(Actions.Action.ATTACK);
            game.input.keysDown[key] = corpse != null && swing % 1.6f < 0.9f;
            hacking = now;
            if (!now) me.yrot = 0f;
        }
        logClock += delta;
        if (log && logClock > 1f) {
            logClock = 0f;
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < level.entities.size; i++) {
                Entity entity = level.entities.get(i);
                if (entity instanceof Corpse && entity.isActive) text.append(" | ").append(describe((Corpse) entity));
            }
            Main.log("corpse test t=" + Math.round(clock) + text);
        }
    }

    private String describe(Corpse corpse) {
        boolean burns = corpse.getAttached(Fire.class) != null;
        for (int i = 0; !burns && i < level.non_collidable_entities.size; i++) {
            Entity entity = level.non_collidable_entities.get(i);
            burns = entity instanceof Fire && entity.isActive && Math.hypot(entity.x - corpse.x, entity.y - corpse.y) < 0.05;
        }
        return corpse.monsterName + " " + Mirror.round(corpse.x) + "," + Mirror.round(corpse.y) + " hp " + Corpses.health(corpse)
                + (corpse.hidden ? " BURST" : "") + (burns ? " burning" : "");
    }

    private Corpse nearest(Player me) {
        Corpse best = null;
        for (int i = 0; i < level.entities.size; i++) {
            Entity entity = level.entities.get(i);
            if (!(entity instanceof Corpse) || !entity.isActive || entity.hidden) continue;
            if (best == null || Math.hypot(entity.x - me.x, entity.y - me.y) < Math.hypot(best.x - me.x, best.y - me.y)) best = (Corpse) entity;
        }
        return best;
    }
}
