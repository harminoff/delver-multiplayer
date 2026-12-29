package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.entities.Bomb;
import com.interrupt.dungeoneer.entities.DynamicLight;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Explosion;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.FusedBomb;
import com.interrupt.dungeoneer.entities.items.Potion;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.entities.projectiles.BeamProjectile;
import com.interrupt.dungeoneer.entities.projectiles.MagicMissileProjectile;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.entities.projectiles.Projectile;
import com.interrupt.dungeoneer.entities.spells.SplashExplosion;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.partitioning.SpatialHash;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Things in flight, shown in both games: arrows, spells, a monster's missiles, lit bombs, and (from the
 * joiner) thrown items, with the explosions they end in.
 *
 * Each game sends what its own side has in flight; the other game shows a copy. Nothing about the hits
 * changes: the game a thing was thrown or cast in still works out what it hits, as before (the host's
 * monsters' missiles reach the joiner through Monsters, the joiner's arrows and spells reach the host's
 * monsters through Fight). The copies are only there to be seen.
 *
 * A copy is the thing itself, sent whole (EntityBytes) when it first flies. It never runs in the game that
 * shows it (Entity.skipTick), never persists (so no save holds it, no level carries it, and Loot never
 * takes it for an item lying there) and lies in the level's list of things nothing collides with. It is
 * moved from what the sending game says twenty times a second, carried on along its last speed in
 * between. When the thing ends in the sending game, the copy ends too: a spell bursts and a bomb goes off
 * the game's own way, but with an empty spatial hash in place for that moment, so the burst finds nobody
 * to hurt or push, and any explosion it leaves to go off later has no damage, push or effect. Only a bomb, or a
 * potion thrown, hurts other players (0.5.3): the host's finds the joiners' stand-ins in the host's game (Monsters),
 * and a joiner's does to each other game's own player what it would (hurtMe). An arrow that
 * stops (in a wall, on the floor) just goes: it is an item lying in the level then, which Loot shares.
 *
 * Explosions that no flight ended in (a potion that broke on impact, a trap) are seen by the light every
 * explosion leaves (Explosion.explode's, the only one with a halo three times the size) and sent as a
 * place and a colour; the other game makes a harmless explosion there.
 *
 * The joiner's arrows that land were lost before: this game made them, so Loot took them away. Now an
 * arrow (or anything else of the joiner's that flew) that comes to rest is handed to Loot as one of this
 * player's drops, and goes to the host's level like one.
 *
 * The flames a Fire Bomb scatters over the floor (FloorFlames) go the same way: they burn in the game of the player
 * whose bomb it was, and every other game shows them.
 *
 * Message types FLY_SPAWN to FLY_FLAMES (see Link). Each carries the host's count of levels shared as Mirror
 * has it, so nothing meant for one level shows in another. A game that does not know these types takes no
 * notice of them: a partner on 0.3.3 or before simply shows nothing in flight, as before.
 *
 * More than two players (protocol 5). A joiner's messages go to the host, which passes them on to the other joiners, so
 * every game shows every other game's things in flight. The host tells each joiner, of its own things and of the others',
 * only what that joiner could see or hear (Sight.shows): a thing that comes into their sight is sent then, as if it had
 * just begun, and one that leaves it ends for them as if it had come to rest. Each game numbers its own things, so the
 * copies are kept per player who sent them, and a player's copies go when they leave. The level count means the same from anyone: a joiner has it from the host's list
 * of monsters (Mirror), so it is the host's count for the level that joiner is in. Only the game whose thing
 * came to rest hands it to Loot as a drop; every other game just takes its copy away (the host's Loot then
 * shows the drop to everyone).
 */
final class Flight extends Feature {
    private static final float SEND_EVERY = 0.05f;
    /** A copy that has heard nothing from the other game for this long is taken away. */
    private static final float SILENT_FOR = 3f;
    /** An explosion light this near where a thing of this game's ended is that thing's: the copy's ending shows it. */
    private static final float ENDED_NEAR = 1.5f;
    /** Speeds (the game's units) above which a thing is in flight: anything, and something that has already come to rest once. */
    private static final float MOVING = 0.002f, THROWN_AGAIN = 0.05f;
    /** How a thing ended in the game that sent it. */
    static final byte HIT = 1, STOPPED = 2;
    /** One entry of a state message: number, x, y, z, xa, ya, za. */
    private static final int ENTRY = 4 + 24;

    /** Every copy this game shows, and everything a copy's ending made, so no feature and no scan takes it for this game's own. */
    private static final Set<Entity> copies = identitySet();

    static boolean isCopy(Entity entity) {
        return copies.contains(entity);
    }

    private Level level;

    // Sending: this game's things in flight, by the number the other game knows them by.
    private final Map<Entity, Flying> mine = new IdentityHashMap<Entity, Flying>();
    private int next;
    private float sendClock;
    private final Set<Entity> present = identitySet();
    /** This game's things that have come to rest: a settling arrow's last creeping is not a new flight. */
    private final Set<Entity> rested = identitySet();
    /** Explosion lights already accounted for (sent, a copy's, or there when the level was shared). */
    private final Set<Entity> lights = identitySet();
    /** Where things of this game's ended this frame, so the explosion they made is not sent a second time. */
    private final Array<float[]> endedAt = new Array<float[]>();
    /**
     * Where a copy's ending or an explosion from the other game was shown here, and for how much longer it
     * counts: an explosion such an ending leaves to go off on a later frame (a bomb's) is the other game's
     * too, and not sent back.
     */
    private final Array<float[]> shownEnds = new Array<float[]>();
    private float pruneClock;

    // Showing: every other game's things in flight, by the player who sent them and that game's number for each.
    private final Map<Peer, IntMap<Copy>> shown = new IdentityHashMap<Peer, IntMap<Copy>>();
    private final FloorFlames flames = new FloorFlames(copies);
    private final SpatialHash nobody = new SpatialHash(JoinerHash.CELL);

    /** For the logs and the tests. */
    int spawnsSent, gonesSent, boomsSent, shownCount, endedCount, boomsShown, landedAsDrops;

    /** A thing in flight, this game's or another's. */
    private static class Flying {
        /** Its number in the game it flies in. */
        final int number;
        /** The whole FLY_SPAWN message about it; null if it could not be written, and nobody is told of it. */
        final byte[] spawn;
        /** Where it was last, by the game it flies in, and its speed then (the game's units: a 60th of a second). */
        float x, y, z, xa, ya, za;
        /** Host: the joiners whose games show it now. */
        final Array<Peer> told = new Array<Peer>(false, 4);

        Flying(int number, byte[] spawn, Entity entity) {
            this.number = number;
            this.spawn = spawn;
            at(entity);
        }

        void at(Entity entity) {
            x = entity.x;
            y = entity.y;
            z = entity.z;
            xa = entity.xa;
            ya = entity.ya;
            za = entity.za;
        }
    }

    private static final class Copy extends Flying {
        final Entity entity;
        final String name;
        /** The player whose game sent it. */
        final Peer from;
        /** Seconds since the other game last said where it is, and since it first showed. */
        float since, age;
        int updates;
        float worst;
        boolean animate;
        /** Host: no longer shown here, as the game took it away, but still flying in its own game: the others go on being told. */
        boolean over;

        Copy(int number, byte[] spawn, Entity entity, Peer from) {
            super(number, spawn, entity);
            this.entity = entity;
            this.from = from;
            name = describe(entity);
            animate = entity instanceof MagicMissileProjectile || entity instanceof BeamProjectile;
        }
    }

    @Override
    void levelShared(Game game) {
        if (level != null) Main.log("flight: " + totals());
        dropCopies();
        flames.clear();
        level = game.level;
        mine.clear();
        rested.clear();
        lights.clear();
        shownEnds.clear();
        // Explosion lights already in the level are old news.
        Array<Entity> loose = level.non_collidable_entities;
        for (int i = 0; loose != null && i < loose.size; i++) {
            if (explosionLight(loose.get(i))) lights.add(loose.get(i));
        }
    }

    /**
     * Host: the level went to this player alone. Everyone else's copies stay; the newcomer is told of what is in flight
     * once they are in it.
     */
    @Override
    void levelSentTo(Game game, Peer peer) {
        if (level == null || game.level != level) {
            levelShared(game);
            return;
        }
        untold(peer);
    }

    /** Host: this player's game shows nothing in flight (they have left, or been sent the level afresh). */
    private void untold(Peer peer) {
        for (Flying flying : mine.values()) flying.told.removeValue(peer, true);
        for (IntMap<Copy> theirs : shown.values()) {
            for (Copy copy : theirs.values()) copy.told.removeValue(peer, true);
        }
    }

    @Override
    void joined(Peer peer) {
    }

    /** A player has gone: their things in flight are no longer shown here. */
    @Override
    void left(Peer peer) {
        flames.left(peer);
        untold(peer);
        IntMap<Copy> theirs = shown.remove(peer);
        if (theirs == null) return;
        for (IntMap.Entry<Copy> entry : theirs.entries()) take(entry.value.entity);
        if (theirs.size > 0) Main.log("flight: " + peer + " left; took away the " + theirs.size + " thing(s) of theirs in flight");
    }

    @Override
    void stopped() {
        if (level != null) Main.log("flight: " + totals());
        dropCopies();
        flames.clear();
        mine.clear();
        rested.clear();
        lights.clear();
        level = null;
    }

    @Override
    void frame(Game game, boolean together) {
        if (level == null || game.level != level) return;
        float delta = Gdx.graphics.getDeltaTime();
        for (int i = shownEnds.size - 1; i >= 0; i--) {
            if ((shownEnds.get(i)[2] -= delta) <= 0f) shownEnds.removeIndex(i);
        }
        if (together && main.mirror.ready()) {
            contact(game, delta);
            send(game, delta);
            byte[] burning = flames.tell(level, main.mirror.epoch(), delta);
            if (burning != null) tellFlames(null, burning);
        }
        show(game, delta);
        flames.show(game, main, level, delta);
    }

    /** How near a player a thrown potion has to come to break on them: the two bodies touching. */
    private static final float TOUCH = 0.4f;

    /**
     * A thrown potion goes off at once against a monster (Bomb.tick, Potion.encroached), and a thrown bomb drops at
     * its feet (Item.bonkEntity): against another player too, whom the game lets a player's thrown things through.
     * Only its own game knows where a thing really is, so this is its to say. Not the thrower, nor a monster's.
     */
    private void contact(Game game, float delta) {
        float ticks = Math.min(delta, 0.083f) * 60f * game.GetGameTimeScale();
        Array<Entity> things = level.entities;
        for (int i = 0, size = things.size; i < size; i++) {
            Entity thing = things.get(i);
            if (!(thing instanceof Bomb || thing instanceof Potion || thing instanceof FusedBomb && ((FusedBomb) thing).isLit)) continue;
            if (!thing.isActive || thing.owner != null || copies.contains(thing) || !main.hosting() && !flying(thing)) continue;
            if (thing instanceof Bomb ? ((Bomb) thing).countdownTimer <= 0f
                    : Math.abs(thing.xa) + Math.abs(thing.ya) + Math.abs(thing.za) <= 0.1f) continue;
            Peer hit = null;
            for (Peer peer : main.peers()) {
                if (peer.here() && !main.downed.down(peer) && touched(thing, peer, ticks)) hit = peer;
            }
            if (hit == null) continue;
            Main.log("flight: " + describe(thing) + " hit " + hit);
            if (thing instanceof Bomb) ((Bomb) thing).countdownTimer = 0f;
            else if (thing instanceof Potion) ((Potion) thing).activateExplosion(true);
            else thing.xa = thing.ya = 0f;
        }
    }

    /** Whether the thing touched this player anywhere on its way over the last frame: a fast one is past them in two. */
    private static boolean touched(Entity thing, Peer peer, float ticks) {
        for (int back = 0; back < 4; back++) {
            float ago = ticks * back / 4f;
            float x = thing.x - thing.xa * ago, y = thing.y - thing.ya * ago, z = thing.z - thing.za * ago;
            if (Math.abs(peer.x() - x) <= TOUCH && Math.abs(peer.y() - y) <= TOUCH && z <= peer.z() + 0.8f && z + 0.3f >= peer.z()) return true;
        }
        return false;
    }

    /** This game's potions that broke this frame: against a monster one is an explosion within the same frame, and no Bomb is ever seen to end. */
    private final Array<Potion> broke = new Array<Potion>();

    private Potion brokeNear(Entity light) {
        for (Potion potion : broke) {
            if (Math.abs(potion.x - light.x) < ENDED_NEAR && Math.abs(potion.y - light.y) < ENDED_NEAR) return potion;
        }
        return null;
    }

    /**
     * A bomb that goes off in its thrower's hand is never in the level, so no flight of it ends: what it was, seen
     * while still held, goes with its explosion (the end of FLY_BOOM). Gone from the hand a frame later, it is the one
     * that went off. The game sets a bomb off again every frame it is still in the hand: the others are hurt once.
     */
    private FusedBomb held, spent;
    private boolean heldWentOff;

    private void hand(Game game) {
        heldWentOff = held != null && held != spent && !held.isActive && !mine.containsKey(held);
        Item now = game.player.GetHeldItem();
        if (heldWentOff) return;
        held = now instanceof FusedBomb && ((FusedBomb) now).isLit ? (FusedBomb) now : null;
    }

    // Sending

    private void send(Game game, float delta) {
        int epoch = main.mirror.epoch();
        present.clear();
        endedAt.clear();
        broke.clear();
        Array<Entity>[] lists = Ids.lists(level);
        for (int tag = 0; tag < 2; tag++) {
            Array<Entity> list = lists[tag];
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity entity = list.get(i);
                if (!flying(entity)) continue;
                present.add(entity);
                if (!mine.containsKey(entity)) spawn(epoch, entity);
            }
        }

        // Ended, or come to rest.
        for (Iterator<Map.Entry<Entity, Flying>> it = mine.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Entity, Flying> entry = it.next();
            Entity entity = entry.getKey();
            if (present.contains(entity)) continue;
            Flying flying = entry.getValue();
            int number = flying.number;
            it.remove();
            boolean there = entity.isActive && Ids.listOf(level, entity) >= 0;
            byte how = there ? STOPPED : HIT;
            tellGone(null, flying, ending(epoch, number, entity.x, entity.y, entity.z, how));
            gonesSent++;
            if (how == HIT && entity instanceof Potion) broke.add((Potion) entity);
            else if (how == HIT) endedAt.add(new float[] {entity.x, entity.y});
            else rested.add(entity);
            if (Dev.on()) {
                Main.log("flight: " + describe(entity) + " " + number + " " + (how == HIT ? "ended" : "came to rest") + " at "
                        + Mirror.round(entity.x) + ", " + Mirror.round(entity.y));
            }
            // The joiner's own things that land are this player's drops: the host takes them into its level.
            if (!main.hosting() && there && entity instanceof Item && !main.loot.isDrop(entity)) {
                if (main.loot.adopt((Item) entity)) landedAsDrops++;
                else if (Dev.on()) Main.log("flight: " + describe(entity) + " " + number + " is not a drop: " + main.loot.whyNotAdopted((Item) entity));
            }
        }

        hand(game);
        explosions(epoch);
        if (heldWentOff) held = null;

        sendClock += delta;
        if (sendClock < SEND_EVERY || mine.isEmpty()) return;
        sendClock = 0f;
        moving.clear();
        for (Map.Entry<Entity, Flying> entry : mine.entrySet()) {
            entry.getValue().at(entry.getKey());
            moving.add(entry.getValue());
        }
        if (main.hosting()) tellState(null, epoch);
        else main.send(Link.FLY_STATE, states(epoch, moving));
    }

    // Host: who is told what. From: the player in whose game it flies; null for this one.

    /** The things tellState is about, and those of them one joiner is told of. */
    private final Array<Flying> moving = new Array<Flying>(), seen = new Array<Flying>();

    private void post(Peer from, Peer to, byte type, byte[] body) {
        if (from == null) main.sendTo(to, type, body);
        else main.passOn(from, to, type, body);
    }

    /** A thing has begun to fly: those who could see it are sent it. */
    private void tellSpawn(Peer from, Flying flying) {
        if (flying.spawn == null) return;
        for (Peer to : main.peers()) {
            if (to == from || !main.sight.shows(to, flying.x, flying.y, flying.z)) continue;
            flying.told.add(to);
            post(from, to, Link.FLY_SPAWN, flying.spawn);
        }
    }

    /** Where the moving things are now, to each who can see them; those just come into sight whole first, those gone out of it ended. */
    private void tellState(Peer from, int epoch) {
        for (Peer to : main.peers()) {
            if (to == from) continue;
            seen.clear();
            for (int i = 0; i < moving.size; i++) {
                Flying flying = moving.get(i);
                if (flying.spawn == null) continue;
                boolean knows = flying.told.contains(to, true);
                if (main.sight.shows(to, flying.x, flying.y, flying.z)) {
                    if (!knows) {
                        flying.told.add(to);
                        post(from, to, Link.FLY_SPAWN, flying.spawn);
                    }
                    seen.add(flying);
                } else if (knows) {
                    flying.told.removeValue(to, true);
                    post(from, to, Link.FLY_GONE, ending(epoch, flying.number, flying.x, flying.y, flying.z, STOPPED));
                }
            }
            if (seen.size > 0) post(from, to, Link.FLY_STATE, states(epoch, seen));
        }
    }

    /** A thing's flight is over: for those whose games show it. A joiner tells the host. */
    private void tellGone(Peer from, Flying flying, byte[] body) {
        if (!main.hosting()) {
            main.send(Link.FLY_GONE, body);
            return;
        }
        for (int i = 0; i < flying.told.size; i++) post(from, flying.told.get(i), Link.FLY_GONE, body);
        flying.told.clear();
    }

    /** An explosion no flight ended in: to those who could see or hear it. A joiner tells the host. */
    private void tellBoom(Peer from, byte[] body, float x, float y, float z) {
        if (!main.hosting()) {
            main.send(Link.FLY_BOOM, body);
            return;
        }
        for (Peer to : main.peers()) {
            if (to != from && main.sight.shows(to, x, y, z)) post(from, to, Link.FLY_BOOM, body);
        }
    }

    /**
     * The flames on the floor in one game: to everyone who could see any of them, and to all when the last has gone. Who
     * walks away from them hears no more, and their game puts them out by itself (FloorFlames).
     */
    private void tellFlames(Peer from, byte[] body) {
        if (!main.hosting()) {
            main.send(Link.FLY_FLAMES, body);
            return;
        }
        for (Peer to : main.peers()) {
            if (to != from && FloorFlames.shows(main.sight, to, body)) post(from, to, Link.FLY_FLAMES, body);
        }
    }

    private static byte[] ending(int epoch, int number, float x, float y, float z, byte how) {
        return ByteBuffer.allocate(21).putInt(epoch).putInt(number).putFloat(x).putFloat(y).putFloat(z).put(how).array();
    }

    private static byte[] states(int epoch, Array<Flying> of) {
        ByteBuffer body = ByteBuffer.allocate(8 + of.size * ENTRY);
        body.putInt(epoch).putInt(of.size);
        for (int i = 0; i < of.size; i++) {
            Flying f = of.get(i);
            body.putInt(f.number).putFloat(f.x).putFloat(f.y).putFloat(f.z).putFloat(f.xa).putFloat(f.ya).putFloat(f.za);
        }
        return body.array();
    }

    /**
     * Whether this is one of this game's things in flight. Not a copy, and not anything that does not
     * persist (particles, lights, the other player's stand-in). The host's thrown items are not: Loot
     * already shows those flying (an item moving is still one of its items). The joiner's are, since Loot
     * sends them to the host only once they lie still.
     */
    private boolean flying(Entity entity) {
        if (!entity.isActive || !entity.persists || copies.contains(entity)) return false;
        // In the joiner's game an item with Loot's number is the host's, held where the host says, even if
        // something here nudged it; one of this player's drops that Loot has sent is on its way to the host.
        if (!main.hosting() && (main.loot.ids.of(entity) != 0 || main.loot.isSentDrop(entity)
                || entity instanceof Bomb && main.loot.hostItemWentOffNear(entity.x, entity.y))) return false;
        if (entity instanceof Projectile || entity instanceof Bomb) return true;
        if (entity instanceof FusedBomb && ((FusedBomb) entity).isLit) return true;
        float speed = Math.abs(entity.xa) + Math.abs(entity.ya) + Math.abs(entity.za);
        boolean moving = speed > (rested.contains(entity) ? THROWN_AGAIN : MOVING);
        if (entity instanceof Missile) return moving;
        return !main.hosting() && moving && entity instanceof Item;
    }

    private void spawn(int epoch, Entity entity) {
        int number = ++next;
        byte[] body = spawnMessage(epoch, number, entity);
        Flying flying = new Flying(number, body, entity);
        mine.put(entity, flying);
        if (body == null) return;
        if (main.hosting()) tellSpawn(null, flying);
        else main.send(Link.FLY_SPAWN, body);
        spawnsSent++;
        if (Dev.on()) {
            Main.log("flight: sent " + describe(entity) + " " + number + whose(entity) + " at " + Mirror.round(entity.x) + ", "
                    + Mirror.round(entity.y) + ", " + (body.length - 8) + " bytes");
        }
    }

    /** FLY_SPAWN: the level count, this game's number for the thing, then the thing whole; null if it cannot be written. */
    private static byte[] spawnMessage(int epoch, int number, Entity entity) {
        byte[] whole = EntityBytes.write(entity);
        if (whole == null) return null;
        ByteBuffer body = ByteBuffer.allocate(8 + whole.length);
        body.putInt(epoch).putInt(number).put(whole);
        return body.array();
    }

    /** New explosion lights in this game's level: an explosion went off here on the last frame. */
    private void explosions(int epoch) {
        Array<Entity> loose = level.non_collidable_entities;
        if (loose == null) return;
        for (int i = 0; i < loose.size; i++) {
            Entity entity = loose.get(i);
            if (!explosionLight(entity) || !lights.add(entity)) continue;
            if (copies.contains(entity) || nearEnded(entity)) continue;
            // In the joiner's game, one of the host's potions going off by itself: the host's has not.
            if (!main.hosting() && main.loot.hostItemWentOffNear(entity.x, entity.y)) continue;
            DynamicLight light = (DynamicLight) entity;
            // The light starts at the explosion's colour times its light boost (1.6), 0.2 above it.
            boolean inHand = heldWentOff && Math.hypot(light.x - Game.instance.player.x, light.y - Game.instance.player.y) < 1f;
            Potion potion = inHand ? null : brokeNear(light);
            ByteBuffer body = ByteBuffer.allocate(inHand || potion != null ? 42 : 28);
            body.putInt(epoch).putFloat(light.x).putFloat(light.y).putFloat(light.z - 0.2f)
                    .putFloat(light.lightColor.x / 1.6f).putFloat(light.lightColor.y / 1.6f).putFloat(light.lightColor.z / 1.6f);
            if (inHand) {
                body.putFloat(held.explosionDamage).putFloat(held.explosionRadius).putFloat(held.explosionImpulse)
                        .put((byte) (held.explosionDamageType == null ? 0 : held.explosionDamageType.ordinal())).put((byte) -1);
                heldWentOff = false;
                spent = held;
                held = null;
            } else if (potion != null) {
                SplashExplosion splash = new SplashExplosion();
                body.putFloat(potion.getExplosionDamageAmount()).putFloat(splash.radius * 4f).putFloat(splash.physicsForce)
                        .put((byte) potion.getExplosionDamageType().ordinal()).put((byte) potion.potionType.ordinal());
                broke.removeValue(potion, true);
            }
            tellBoom(null, body.array(), light.x, light.y, light.z);
            boomsSent++;
            if (Dev.on()) Main.log("flight: an explosion here at " + Mirror.round(light.x) + ", " + Mirror.round(light.y) + "; sent");
        }
        pruneClock += Gdx.graphics.getDeltaTime();
        if (pruneClock < 1f) return;
        pruneClock = 0f;
        for (Iterator<Entity> it = lights.iterator(); it.hasNext(); ) {
            if (!loose.contains(it.next(), true)) it.remove();
        }
        for (Iterator<Entity> it = rested.iterator(); it.hasNext(); ) {
            Entity entity = it.next();
            if (!entity.isActive || Ids.listOf(level, entity) < 0) it.remove();
        }
        // What copies' endings left, once it is out of the level.
        for (Iterator<Entity> it = copies.iterator(); it.hasNext(); ) {
            Entity made = it.next();
            if (!made.isActive || Ids.listOf(level, made) < 0) {
                boolean showing = false;
                for (IntMap<Copy> theirs : shown.values()) {
                    for (IntMap.Entry<Copy> entry : theirs.entries()) showing |= entry.value.entity == made;
                }
                if (!showing) it.remove();
            }
        }
    }

    private boolean nearEnded(Entity light) {
        for (float[] at : endedAt) {
            if (Math.abs(at[0] - light.x) < ENDED_NEAR && Math.abs(at[1] - light.y) < ENDED_NEAR) return true;
        }
        for (float[] at : shownEnds) {
            if (Math.abs(at[0] - light.x) < ENDED_NEAR && Math.abs(at[1] - light.y) < ENDED_NEAR) return true;
        }
        return false;
    }

    /** The light Explosion.explode leaves: the only one the game gives a halo three times the size. */
    private static boolean explosionLight(Entity entity) {
        return entity instanceof DynamicLight && ((DynamicLight) entity).haloSizeMod == 3f && entity.isActive;
    }

    // Messages

    /**
     * From any other player: on the host, a joiner's; on a joiner, the host's, or another joiner's passed on by
     * the host (from is then that joiner). Each player's numbers are their own. The host passes a joiner's on from here.
     */
    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type < Link.FLY_SPAWN || type > Link.FLY_FLAMES) return false;
        try {
            int theirs = body.getInt();
            if (level == null || game.level != level || !main.mirror.ready() || theirs != main.mirror.epoch()) return true;
            if (type == Link.FLY_SPAWN) spawned(body, from);
            else if (type == Link.FLY_STATE) state(body, from);
            else if (type == Link.FLY_GONE) gone(body, from);
            else if (type == Link.FLY_FLAMES) {
                if (main.hosting()) tellFlames(from, body.array());
                flames.told(body, from, level);
            } else {
                if (main.hosting()) tellBoom(from, body.array(), body.getFloat(4), body.getFloat(8), body.getFloat(12));
                boom(body, from);
            }
        } catch (RuntimeException bad) {
            Main.log("flight: a message of type " + type + " from " + from + " could not be read: " + bad);
        }
        return true;
    }

    /** The copies of this player's things in flight (made when wanted). */
    private IntMap<Copy> of(Peer from) {
        IntMap<Copy> theirs = shown.get(from);
        if (theirs == null) shown.put(from, theirs = new IntMap<Copy>());
        return theirs;
    }

    private void spawned(ByteBuffer body, Peer from) {
        int number = body.getInt();
        byte[] whole = new byte[body.remaining()];
        body.get(whole);
        Entity entity = EntityBytes.read(whole);
        // A thing in flight is never a monster: one sent as such would be numbered and counted as a kill.
        if (entity == null || entity instanceof com.interrupt.dungeoneer.entities.Monster) return;
        IntMap<Copy> theirs = of(from);
        Copy old = theirs.remove(number);
        if (old != null) take(old.entity);
        // Only to be seen: never saved or sent, never run, nothing collides with it, nobody picks it up.
        entity.persists = false;
        entity.isSolid = false;
        entity.skipTick = true;
        if (entity instanceof Item) ((Item) entity).isPickup = false;
        copies.add(entity);
        EntityBytes.place(level, entity, 1);
        Copy copy = new Copy(number, main.hosting() ? body.array() : null, entity, from);
        theirs.put(number, copy);
        if (main.hosting()) tellSpawn(from, copy);
        shownCount++;
        if (Dev.on()) {
            Main.log("flight: showing " + describe(entity) + " " + number + " from " + from + "'s game at " + Mirror.round(entity.x) + ", "
                    + Mirror.round(entity.y));
        }
    }

    private void state(ByteBuffer body, Peer from) {
        int count = body.getInt();
        if (count < 0 || body.remaining() < count * ENTRY) return;
        IntMap<Copy> theirs = shown.get(from);
        if (theirs == null) return;
        moving.clear();
        for (int i = 0; i < count; i++) {
            int number = body.getInt();
            float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
            float xa = body.getFloat(), ya = body.getFloat(), za = body.getFloat();
            Copy copy = theirs.get(number);
            if (copy == null) continue;
            copy.worst = Math.max(copy.worst, (float) Math.hypot(copy.entity.x - x, copy.entity.y - y));
            copy.x = x;
            copy.y = y;
            copy.z = z;
            copy.xa = xa;
            copy.ya = ya;
            copy.za = za;
            copy.since = 0f;
            copy.updates++;
            moving.add(copy);
        }
        if (main.hosting() && moving.size > 0) tellState(from, main.mirror.epoch());
    }

    private void gone(ByteBuffer body, Peer from) {
        int number = body.getInt();
        float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
        byte how = body.get();
        IntMap<Copy> theirs = shown.get(from);
        Copy copy = theirs == null ? null : theirs.remove(number);
        if (copy == null) return;
        if (main.hosting()) tellGone(from, copy, body.array());
        if (copy.over) return;
        Entity entity = copy.entity;
        entity.x = x;
        entity.y = y;
        entity.z = z;
        if (how == HIT) end(entity, from);
        // Come to rest: only its own game makes it a drop (and the host shows that to everyone); here the copy just goes.
        take(entity);
        endedCount++;
        if (Dev.on()) {
            Main.log("flight: " + copy.name + " " + number + " " + (how == HIT ? "ended" : "came to rest") + " in " + from + "'s game at "
                    + Mirror.round(x) + ", " + Mirror.round(y) + "; shown " + Mirror.round(copy.age) + " s, " + copy.updates
                    + " updates, worst " + Mirror.round(copy.worst) + " tiles behind");
        }
    }

    private void boom(ByteBuffer body, Peer from) {
        final float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
        final float r = body.getFloat(), g = body.getFloat(), b = body.getFloat();
        harmlessly(x, y, new Runnable() {
            @Override
            public void run() {
                Explosion explosion = new Explosion();
                explosion.x = x;
                explosion.y = y;
                explosion.z = z;
                explosion.color = new Color(clamp(r), clamp(g), clamp(b), 1f);
                explosion.impulseAmount = 0f;
                explosion.damage = 0f;
                explosion.explode(level, 1f);
            }
        });
        boomsShown++;
        if (body.remaining() >= 14) {
            Explosion blast = new Explosion();
            blast.x = x;
            blast.y = y;
            blast.z = z;
            blast.damage = body.getFloat();
            blast.impulseDistance = body.getFloat();
            blast.impulseAmount = body.getFloat();
            int kind = body.get();
            Weapon.DamageType[] kinds = Weapon.DamageType.values();
            blast.damageType = kind < 0 || kind >= kinds.length ? Weapon.DamageType.PHYSICAL : kinds[kind];
            int brew = body.get();
            if (brew >= 0 && brew < Potion.PotionType.values().length) {
                Potion potion = new Potion();
                potion.potionType = Potion.PotionType.values()[brew];
                blast.applyStatusEffect = potion.getStatusEffect();
            }
            hurtMe(blast, from, brew < 0 ? "bomb in the hand" : "potion");
        }
        if (Dev.on()) Main.log("flight: an explosion in " + from + "'s game at " + Mirror.round(x) + ", " + Mirror.round(y) + "; shown here");
    }

    /**
     * Another player's bomb went off: it does to this game's player what the same bomb of their own would, by the
     * game's own rule for explosions (how far, how much, its status effect), and to nothing else: the monsters, the
     * furniture and the thrower are its own game's. The explosion seen is the copy's (harmlessly).
     */
    private void hurtMe(Explosion blast, Peer from, String what) {
        Player me = Game.instance.player;
        if (Game.instance.gameOver || main.downed.meDown() || me.isDead) return;
        // What the other game says of it is held to what the game's own bombs and potions can do.
        if (!(blast.damage >= 0f && blast.impulseDistance > 0f && Math.abs(blast.impulseAmount) <= 10f)) return;
        blast.damage = Math.min(blast.damage, 30f);
        blast.impulseDistance = Math.min(blast.impulseDistance, 6f);
        blast.impulseAmount = Math.max(0f, Math.min(blast.impulseAmount, 1f));
        double off = Math.sqrt((me.x - blast.x) * (me.x - blast.x) + (me.y - blast.y) * (me.y - blast.y) + (me.z - blast.z) * (me.z - blast.z));
        if (off > blast.impulseDistance) return;
        int before = me.hp;
        final float mod = 1f - Math.min((float) off / blast.impulseDistance, 1f);
        Vector3 away = new Vector3(me.x - blast.x, me.y - blast.y, me.z - blast.z).nor().scl(blast.impulseAmount * mod);
        me.applyPhysicsImpulse(away);
        int damage = (int) (blast.interpolation.apply(mod) * blast.damage);
        if (damage > 0) me.hit(away.x, away.y, damage, 0f, blast.damageType, null);
        // As for an effect the host's world puts on a joiner: only its kind and time are the other game's.
        StatusEffect theirs = blast.applyStatusEffect;
        StatusEffect effect = theirs == null || theirs.statusEffectType == null || !(theirs.timer > 0f) ? null : StatusEffect.getStatusEffect(theirs.statusEffectType);
        if (effect != null) {
            effect.timer = Math.min(theirs.timer * 0.7f, 3000f);
            me.addStatusEffect(effect);
        }
        Main.log("flight: " + from + "'s " + what + " went off " + Mirror.round((float) off) + " tiles from this player: health " + before + " to " + me.hp
                + (effect != null ? ", " + effect.statusEffectType : ""));
    }

    /** What a joiner's bomb does to this player; the host's own bombs find the joiners in the host's game (Monsters). */
    private void hurtMe(Entity entity, Peer from) {
        if (from.isHost()) return;
        Explosion blast = new Explosion();
        blast.x = entity.x;
        blast.y = entity.y;
        blast.z = entity.z + entity.yOffset;
        if (entity instanceof FusedBomb) {
            FusedBomb bomb = (FusedBomb) entity;
            blast.impulseDistance = bomb.explosionRadius;
            blast.impulseAmount = bomb.explosionImpulse;
            blast.damage = (int) bomb.explosionDamage;
            blast.damageType = bomb.explosionDamageType;
        } else if (entity instanceof Bomb && entity.owner == null) {
            Bomb bomb = (Bomb) entity;
            SplashExplosion splash = new SplashExplosion();   // what Bomb.explode casts, for its reach and push
            blast.z += 0.2f - 0.45f;
            blast.impulseDistance = splash.radius * 4f;
            blast.impulseAmount = splash.physicsForce;
            blast.damage = (int) bomb.explosionDamage;
            blast.damageType = bomb.explosionDamageType;
            blast.applyStatusEffect = bomb.applyStatusEffect;
        } else return;
        if (blast.damageType == null) blast.damageType = Weapon.DamageType.PHYSICAL;
        hurtMe(blast, from, describe(entity));
    }

    /** A copy's ending, the game's own way, with nobody to hurt but, for a bomb, this player. */
    private void end(final Entity entity, Peer from) {
        hurtMe(entity, from);
        harmlessly(entity.x, entity.y, new Runnable() {
            @Override
            public void run() {
                if (entity instanceof MagicMissileProjectile) {
                    MagicMissileProjectile missile = (MagicMissileProjectile) entity;
                    missile.splashDamage = false;
                    missile.splashForce = 0f;
                    if (missile.explosion != null) quiet(missile.explosion);
                    missile.hitEffect();
                } else if (entity instanceof Projectile) {
                    ((Projectile) entity).hitEffect();
                } else if (entity instanceof Bomb) {
                    Bomb bomb = (Bomb) entity;
                    bomb.explosionDamage = 0f;
                    bomb.explosionImpulse = 0f;
                    bomb.explosionDamageType = Weapon.DamageType.PHYSICAL;
                    bomb.applyStatusEffect = null;
                    bomb.explode(level);
                } else if (entity instanceof FusedBomb) {
                    FusedBomb bomb = (FusedBomb) entity;
                    bomb.explosionDamage = 0f;
                    bomb.explosionImpulse = 0f;
                    bomb.explosionDamageType = Weapon.DamageType.PHYSICAL;
                    // Its explosion goes off at once, here, where nobody is found; what it would scatter is not made.
                    clear(bomb, "spawns");
                    bomb.explode(level);
                }
            }
        });
    }

    /**
     * Runs a copy's ending or an explosion with an empty spatial hash, so it finds nobody to hurt or push;
     * what it leaves in the level (particles, its light, an explosion to go off later) is marked a copy,
     * never persists, and has no damage, push or effect.
     */
    private void harmlessly(float x, float y, Runnable effect) {
        shownEnds.add(new float[] {x, y, 1f});
        int solid = level.entities.size, loose = level.non_collidable_entities.size;
        SpatialHash hash = level.spatialhash;
        nobody.Flush();
        level.spatialhash = nobody;
        try {
            effect.run();
        } catch (RuntimeException failed) {
            Main.log("flight: an ending could not be shown: " + failed);
        } finally {
            level.spatialhash = hash;
        }
        mark(level.entities, solid);
        mark(level.non_collidable_entities, loose);
    }

    private void mark(Array<Entity> list, int from) {
        for (int i = from; i < list.size; i++) {
            Entity made = list.get(i);
            // Particles never persist, and the game reuses them: they are nobody's.
            if (made instanceof Particle) continue;
            made.persists = false;
            copies.add(made);
            if (explosionLight(made)) lights.add(made);
            if (made instanceof Explosion) quiet((Explosion) made);
            if (made instanceof Bomb) {
                Bomb bomb = (Bomb) made;
                bomb.explosionDamage = 0f;
                bomb.explosionImpulse = 0f;
                bomb.explosionDamageType = Weapon.DamageType.PHYSICAL;
                bomb.applyStatusEffect = null;
            }
        }
    }

    /** Empties one of the game's fields that is not public (FusedBomb.spawns). */
    private static void clear(Object owner, String name) {
        try {
            java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, null);
        } catch (Exception missing) {
            Main.log("flight: could not empty " + owner.getClass().getSimpleName() + "." + name + ": " + missing);
        }
    }

    private static void quiet(Explosion explosion) {
        explosion.damage = 0f;
        explosion.impulseAmount = 0f;
        explosion.damageType = Weapon.DamageType.PHYSICAL;
        explosion.applyStatusEffect = null;
        explosion.spawns = null;
        explosion.owner = null;
    }

    // Showing, every frame

    private void show(Game game, float delta) {
        for (IntMap<Copy> theirs : shown.values()) show(game, delta, theirs);
    }

    private void show(Game game, float delta, IntMap<Copy> shown) {
        if (shown.size == 0) return;
        float ticks = Math.min(delta, 0.083f) * 60f * game.GetGameTimeScale();
        IntArray stale = null;
        for (IntMap.Entry<Copy> entry : shown.entries()) {
            Copy copy = entry.value;
            Entity entity = copy.entity;
            copy.since += delta;
            copy.age += delta;
            if (main.hosting() && !entity.isActive && !copy.over) {
                copy.over = true;
                take(entity);
            }
            if (copy.since > SILENT_FOR || !entity.isActive && !copy.over) {
                if (stale == null) stale = new IntArray();
                stale.add(entry.key);
                continue;
            }
            if (copy.over) continue;
            // The other game runs it; this one only draws it, where it should be by now.
            entity.skipTick = true;
            float ahead = Math.min(copy.since, 0.25f) * 60f * game.GetGameTimeScale();
            entity.x = copy.x + copy.xa * ahead;
            entity.y = copy.y + copy.ya * ahead;
            entity.z = copy.z + copy.za * ahead;
            entity.xa = copy.xa;
            entity.ya = copy.ya;
            entity.za = copy.za;
            if (copy.animate) {
                try {
                    int loose = level.non_collidable_entities.size;
                    ((Projectile) entity).onTick(ticks);
                    mark(level.non_collidable_entities, loose);
                } catch (RuntimeException failed) {
                    copy.animate = false;
                }
            }
            // A save takes non-persisting things out of the level; it goes back.
            if (!level.non_collidable_entities.contains(entity, true)) level.non_collidable_entities.add(entity);
            entity.updateDrawable();
        }
        if (stale == null) return;
        for (int i = 0; i < stale.size; i++) {
            Copy copy = shown.remove(stale.get(i));
            // The host hears no more of it either, so it says so to those it passed it on to.
            if (main.hosting()) tellGone(copy.from, copy, ending(main.mirror.epoch(), copy.number, copy.x, copy.y, copy.z, STOPPED));
            take(copy.entity);
            Main.log("flight: took away " + copy.name + " " + stale.get(i) + ", which " + copy.from + "'s game stopped saying anything about");
        }
    }

    private void take(Entity entity) {
        copies.remove(entity);
        if (level != null) EntityBytes.remove(level, entity);
    }

    private void dropCopies() {
        for (IntMap<Copy> theirs : shown.values()) {
            for (IntMap.Entry<Copy> entry : theirs.entries()) take(entry.value.entity);
        }
        shown.clear();
        // What copies' endings left (particles, lights) belongs to the old level, which is gone with them.
        copies.clear();
    }

    // For the logs

    private String totals() {
        return "this game sent " + spawnsSent + " thing(s) in flight, " + gonesSent + " ending(s), " + boomsSent + " explosion(s)"
                + (landedAsDrops > 0 ? ", " + landedAsDrops + " landed and went to the host as drops" : "") + "; showed " + shownCount
                + " from the other games, " + endedCount + " ended, " + boomsShown + " explosion(s)";
    }

    private String whose(Entity entity) {
        if (entity.owner instanceof Monster) return " (" + ((Monster) entity.owner).name + "'s)";
        if (entity.owner == Game.instance.player) return " (this player's)";
        return "";
    }

    static String describe(Entity entity) {
        if (entity instanceof Missile) return "arrow";
        if (entity instanceof MagicMissileProjectile) return "magic missile";
        if (entity instanceof BeamProjectile) return "beam";
        if (entity instanceof Projectile) return "projectile";
        if (entity instanceof Bomb) return "bomb";
        if (entity instanceof FusedBomb) return "lit bomb";
        if (entity instanceof Item && ((Item) entity).name != null) return "thrown " + ((Item) entity).name;
        return entity.getClass().getSimpleName();
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static Set<Entity> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>());
    }
}
