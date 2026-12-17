package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.IntSet;
import com.interrupt.dungeoneer.entities.Corpse;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Corpses: where they lie, how battered they are and which are gone, the same in every game.
 *
 * A corpse is a thing of its own in the game, with ten health: blows, fire and explosions push it about and in the
 * end burst it. Each game makes one when a monster dies there (Fight), and before 0.5.3 each then counted only its
 * own player's blows, so a corpse burst in one game and lay whole in the others.
 *
 * The host numbers its corpses and tells the joiners all of them when something changes, and every two seconds
 * (Link.CORPSES): number, place, health, the flame on it. A joiner's game pairs each with its own corpse of the same
 * monster nearest there. Health only ever falls: a fall the host tells of is dealt to the copy as a blow of the
 * game's own (blood, sound, and bursting at nothing). What this player does to a copy is seen here at once and told
 * to the host (CORPSE_HIT), whose own corpse takes the same. A copy the host has no corpse for is taken away (one that
 * rose again), and a corpse this game has no copy of is asked for and sent whole (CORPSE_ASK, CORPSE).
 *
 * Until a host has sent its first list (0.5.2 and before never do), a joiner's corpses are its own, as before.
 */
final class Corpses extends Feature {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final float SOONEST = 0.1f, EVERY = 2f;
    /** How far a copy may be from where the host first told of its corpse and still be that one. */
    private static final float SAME = 1.5f;
    /** Seconds a copy may go unclaimed, or a corpse without a copy, before something is done about it. */
    private static final float WAIT = 2f;
    /** Seconds after this player struck a copy in which it lies where the blow sends it here. */
    private static final float MINE = 0.8f;
    private static final float FAR = 18f;
    private static final int MOST = 2000;

    private static Field hp;

    private Level level;
    private float clock;

    // Host
    private final IdentityHashMap<Corpse, Integer> numbers = new IdentityHashMap<Corpse, Integer>();
    private int next = 1;
    private long told;
    private float since;
    private boolean tellNow;

    // Joiner
    private static final class Shown {
        String name;
        float x, y, z, firstSeen, struckAt = -10f;
        int health;
        boolean asked;
        Corpse copy;
        /** The copy's health and speed as this game last left them, to see what its own player did since. */
        int leftAt;
        float speed;
        Fire flame;
        /** The game's ticks until this flame next burns this player, if they stand in it. */
        float burnIn = 160f;
    }

    private final IntMap<Shown> shown = new IntMap<Shown>();
    private final IdentityHashMap<Corpse, Float> unclaimed = new IdentityHashMap<Corpse, Float>();
    private float heardAt = -1f;

    static int health(Corpse corpse) {
        try {
            if (hp == null) {
                hp = Corpse.class.getDeclaredField("hp");
                hp.setAccessible(true);
            }
            return hp.getInt(corpse);
        } catch (Exception missing) {
            return corpse.isSolid ? 10 : 0;
        }
    }

    private static void health(Corpse corpse, int to) {
        try {
            health(corpse);
            hp.setInt(corpse, to);
        } catch (Exception missing) {
        }
    }

    private static String name(Corpse corpse) {
        return corpse.monsterName == null ? "" : corpse.monsterName;
    }

    private void clear(Level now) {
        level = now;
        clock = since = 0f;
        numbers.clear();
        next = 1;
        told = 0;
        tellNow = true;
        for (Shown s : shown.values()) putOut(s);
        shown.clear();
        unclaimed.clear();
        heardAt = -1f;
    }

    @Override
    void levelShared(Game game) {
        clear(game.level);
    }

    @Override
    void levelSentTo(Game game, Peer peer) {
        tellNow = true;   // the others keep theirs, and the numbers stay
    }

    @Override
    void joined(Peer peer) {
    }

    @Override
    void left(Peer peer) {
    }

    @Override
    void stopped() {
        clear(null);
    }

    private static Array<Corpse> corpses(Level level) {
        Array<Corpse> found = new Array<Corpse>();
        for (int i = 0; level.entities != null && i < level.entities.size; i++) {
            Entity entity = level.entities.get(i);
            if (entity instanceof Corpse && entity.isActive) found.add((Corpse) entity);
        }
        return found;
    }

    private static Fire flame(Corpse corpse) {
        Array<Entity> hanging = corpse.getAttached();
        for (int i = 0; hanging != null && i < hanging.size; i++) {
            if (hanging.get(i) instanceof Fire && hanging.get(i).isActive) return (Fire) hanging.get(i);
        }
        return null;
    }

    @Override
    void frame(Game game, boolean together) {
        if (game.level != level || level == null) return;
        float delta = Gdx.graphics.getDeltaTime();
        clock += delta;
        since += delta;
        if (main.hosting()) host(game, delta);
        else show(game);
    }

    // Host

    private void host(Game game, float delta) {
        Array<Corpse> all = corpses(level);
        farOnes(game, all, delta);
        if (since < SOONEST) return;
        long sum = all.size;
        int size = 8;
        int count = Math.min(all.size, MOST);
        for (int i = 0; i < count; i++) {
            Corpse corpse = all.get(i);
            Integer number = numbers.get(corpse);
            if (number == null) numbers.put(corpse, number = next++);
            size += 4 + 12 + 1 + 8 + 2 + name(corpse).getBytes(UTF8).length;
            sum = sum * 31 + number;
            sum = sum * 31 + health(corpse) * 2 + (flame(corpse) != null ? 1 : 0);
            sum = sum * 31 + Math.round(corpse.x * 50f);
            sum = sum * 31 + Math.round(corpse.y * 50f);
            sum = sum * 31 + Math.round(corpse.z * 50f);
        }
        if (sum == told && since < EVERY && !tellNow) return;
        told = sum;
        since = 0f;
        tellNow = false;
        ByteBuffer body = ByteBuffer.allocate(size);
        body.putInt(main.mirror.epoch()).putInt(count);
        for (int i = 0; i < count; i++) {
            Corpse corpse = all.get(i);
            Fire fire = flame(corpse);
            byte[] name = name(corpse).getBytes(UTF8);
            body.putInt(numbers.get(corpse)).putFloat(corpse.x).putFloat(corpse.y).putFloat(corpse.z);
            body.put((byte) Math.max(0, Math.min(127, health(corpse))));
            body.putFloat(fire == null ? 0f : fire.lifeTime).putFloat(fire == null ? 0f : fire.lifeTimeTimer);
            body.putShort((short) name.length).put(name);
        }
        main.send(Link.CORPSES, body.array());
        // Numbers of corpses the level no longer has.
        java.util.Iterator<Corpse> kept = numbers.keySet().iterator();
        while (kept.hasNext()) if (!kept.next().isActive) kept.remove();
    }

    /** The game moves and burns nothing far from its own player; near a joiner, a corpse has its turn all the same. */
    private void farOnes(Game game, Array<Corpse> all, float delta) {
        if (game.gameOver || (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame())) return;
        float ticks = Math.min(delta, 0.083f) * 60f * game.GetGameTimeScale();
        for (int i = 0; i < all.size; i++) {
            Corpse corpse = all.get(i);
            if (!corpse.outOfDrawDistance || !corpse.isDynamic) continue;
            if (Math.abs(corpse.xa) + Math.abs(corpse.ya) + Math.abs(corpse.za) < 0.0005f && flame(corpse) == null) continue;
            for (Peer peer : main.peers()) {
                if (!peer.here() || Math.hypot(peer.x() - corpse.x, peer.y() - corpse.y) > FAR) continue;
                corpse.outOfDrawDistance = false;
                try {
                    corpse.tick(level, ticks);
                } finally {
                    corpse.outOfDrawDistance = true;
                }
                break;
            }
        }
    }

    private Corpse numbered(int number) {
        for (Map.Entry<Corpse, Integer> entry : numbers.entrySet()) if (entry.getValue() == number) return entry.getKey();
        return null;
    }

    private static boolean sound(float value, float most) {
        return Math.abs(value) <= most;   // nor is a number that is no number
    }

    /** Host: a joiner struck or pushed a corpse. */
    private void struck(ByteBuffer body, Peer from) {
        int number = body.getInt(), damage = body.getInt();
        float vx = body.getFloat(), vy = body.getFloat();
        Corpse corpse = numbered(number);
        if (corpse == null || !corpse.isActive || damage < 0 || damage > 10000 || !sound(vx, 1f) || !sound(vy, 1f)) return;
        int before = health(corpse);
        if (before <= 0) return;
        corpse.xa = vx;
        corpse.ya = vy;
        corpse.physicsSleeping = false;
        if (damage > 0) corpse.hit(0f, 0f, damage, 0f, Weapon.DamageType.PHYSICAL, null);
        Main.log("corpses: " + from + (damage > 0 ? " struck " : " pushed ") + name(corpse) + " corpse " + number + ", health " + before + " to "
                + health(corpse) + (health(corpse) <= 0 ? ": it burst" : ""));
    }

    // Joiner

    private void heard(ByteBuffer body) {
        int count = body.getInt();
        if (count < 0 || count > MOST) throw new IllegalArgumentException("a list of " + count + " corpses");
        IntSet listed = new IntSet();
        heardAt = clock;
        for (int i = 0; i < count; i++) {
            int number = body.getInt();
            float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
            int health = body.get();
            float life = body.getFloat(), gone = body.getFloat();
            int length = body.getShort();
            if (length < 0 || length > 200) throw new IllegalArgumentException("a corpse's name of " + length + " bytes");
            byte[] name = new byte[length];
            body.get(name);
            if (!sound(x, 100000f) || !sound(y, 100000f) || !sound(z, 100000f)) continue;
            listed.add(number);
            Shown s = shown.get(number);
            if (s == null) {
                shown.put(number, s = new Shown());
                s.firstSeen = clock;
                s.name = new String(name, UTF8);
            }
            s.x = x;
            s.y = y;
            s.z = z;
            s.health = health;
            if (life >= 1f && life < 100000f && gone >= 0f && gone < life) {
                if (s.flame == null || !s.flame.isActive) {
                    s.flame = Burning.toSee();
                    s.burnIn = s.flame.hurtTime;
                    place(s);
                    level.SpawnNonCollidingEntity(s.flame);
                }
                s.flame.lifeTime = life;
                s.flame.lifeTimeTimer = gone;
            } else putOut(s);
        }
        for (int number : shown.keys().toArray().toArray()) {
            if (listed.contains(number)) continue;
            Shown s = shown.remove(number);
            putOut(s);
            if (s.copy == null) continue;
            EntityBytes.remove(level, s.copy);
            s.copy.isActive = false;
            Main.log("corpses: took away " + s.name + " corpse " + number + ", gone in the host's level");
        }
    }

    private static void putOut(Shown s) {
        if (s.flame != null) s.flame.isActive = false;   // the game's loop takes it away
        s.flame = null;
    }

    private static void place(Shown s) {
        if (s.flame == null) return;
        s.flame.x = s.copy != null ? s.copy.x : s.x;
        s.flame.y = s.copy != null ? s.copy.y : s.y;
        s.flame.z = s.copy != null ? s.copy.z : s.z;
        Burning.keepToSee(s.flame);
    }

    private static float speed(Corpse corpse) {
        return (float) Math.hypot(corpse.xa, corpse.ya);
    }

    private void show(Game game) {
        if (heardAt < 0f) return;
        pair();
        for (IntMap.Entry<Shown> entry : shown.entries()) {
            Shown s = entry.value;
            if (s.copy != null && !s.copy.isActive) s.copy = null;   // it rose, or went, in this game alone
            if (s.copy != null) keep(entry.key, s);
            place(s);
            if (s.flame == null || !s.flame.isActive) continue;
            // The host's flames never find a joiner, so each joiner's game lets them burn its own player.
            s.burnIn -= Burning.ticks(game, main);
            if (s.burnIn > 0f) continue;
            s.burnIn = s.flame.hurtTime;
            Burning.burnMe(s.flame, game.player, level, "a burning corpse");
        }
    }

    /** Pairs what the host told of with this game's corpses, and sees to what is left over on either side. */
    private void pair() {
        Array<Corpse> loose = null;
        IdentityHashMap<Corpse, Boolean> taken = new IdentityHashMap<Corpse, Boolean>();
        for (Shown s : shown.values()) if (s.copy != null) taken.put(s.copy, true);
        Array<Corpse> all = corpses(level);
        for (int i = 0; i < all.size; i++) {
            if (taken.containsKey(all.get(i))) continue;
            if (loose == null) loose = new Array<Corpse>();
            loose.add(all.get(i));
        }
        for (IntMap.Entry<Shown> entry : shown.entries()) {
            Shown s = entry.value;
            if (s.copy != null) continue;
            Corpse best = null;
            double nearest = SAME;
            for (int i = 0; loose != null && i < loose.size; i++) {
                Corpse corpse = loose.get(i);
                double off = Math.hypot(corpse.x - s.x, corpse.y - s.y);
                if (off > nearest || !name(corpse).equals(s.name)) continue;
                nearest = off;
                best = corpse;
            }
            if (best != null) {
                loose.removeValue(best, true);
                unclaimed.remove(best);
                take(s, best);
                Main.log("corpses: " + s.name + " corpse " + entry.key + " is here too, at " + Mirror.round(best.x) + ", " + Mirror.round(best.y));
            } else if (!s.asked && s.health > 0 && clock - s.firstSeen > WAIT) {
                s.asked = true;
                ByteBuffer ask = ByteBuffer.allocate(8);
                ask.putInt(main.mirror.epoch()).putInt(entry.key);
                main.send(Link.CORPSE_ASK, ask.array());
                Main.log("corpses: this game has no " + s.name + " corpse " + entry.key + "; asked for it");
            }
        }
        for (int i = 0; loose != null && i < loose.size; i++) {
            Corpse corpse = loose.get(i);
            Float from = unclaimed.get(corpse);
            if (from == null) {
                unclaimed.put(corpse, clock);
            } else if (clock - from > WAIT && heardAt > from + WAIT / 2f) {
                unclaimed.remove(corpse);
                EntityBytes.remove(level, corpse);
                corpse.isActive = false;
                Main.log("corpses: took away a " + name(corpse) + " corpse the host's level does not have");
            }
        }
    }

    private static void take(Shown s, Corpse copy) {
        s.copy = copy;
        s.leftAt = health(copy);
        s.speed = speed(copy);
        // Its burning is the host's to count; the host's flame is shown beside it.
        Array<Entity> hanging = copy.getAttached();
        for (int i = hanging == null ? -1 : hanging.size - 1; i >= 0; i--) {
            if (!(hanging.get(i) instanceof Fire)) continue;
            hanging.get(i).onDispose();
            hanging.removeIndex(i);
        }
    }

    /** One copy, every frame: what this player did to it goes to the host, and what the host says of it is done here. */
    private void keep(int number, Shown s) {
        Corpse copy = s.copy;
        int now = health(copy), lost = s.leftAt - now;
        if (lost == 1 && now > 0 && besideLastingFire(copy)) {
            // A fire of the level's own burns in every game; the host's counts.
            health(copy, s.leftAt);
            lost = 0;
        }
        boolean pushed = s.leftAt > 0 && speed(copy) > s.speed + 0.008f && clock - s.firstSeen > 1f;
        if (lost > 0 || pushed) {
            ByteBuffer body = ByteBuffer.allocate(20);
            body.putInt(main.mirror.epoch()).putInt(number).putInt(Math.max(0, lost));
            body.putFloat(Math.max(-1f, Math.min(1f, copy.xa))).putFloat(Math.max(-1f, Math.min(1f, copy.ya)));
            main.send(Link.CORPSE_HIT, body.array());
            s.struckAt = clock;
            Main.log("corpses: " + (lost > 0 ? "struck " : "pushed ") + s.name + " corpse " + number + " here, health " + s.leftAt + " to " + now
                    + (now <= 0 ? ": it burst" : ""));
        }
        now = health(copy);
        if (s.health < now) {
            copy.hit(0f, 0f, now - s.health, 0f, Weapon.DamageType.PHYSICAL, null);
            Main.log("corpses: " + s.name + " corpse " + number + " struck in the host's level, health " + now + " to " + health(copy)
                    + (health(copy) <= 0 ? ": it burst" : ""));
        }
        s.leftAt = health(copy);
        if (s.leftAt > 0 && clock - s.struckAt > MINE) {
            float dx = s.x - copy.x, dy = s.y - copy.y, dz = s.z - copy.z;
            double off = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (off > 0.02) {
                float part = off > 2.0 ? 1f : Math.min(1f, Gdx.graphics.getDeltaTime() * 12f);
                copy.x += dx * part;
                copy.y += dy * part;
                copy.z += dz * part;
                copy.xa = copy.ya = copy.za = 0f;
            }
        }
        s.speed = speed(copy);
    }

    private boolean besideLastingFire(Corpse copy) {
        for (Array<Entity> list : Ids.lists(level)) {
            for (int i = 0; list != null && i < list.size; i++) {
                Entity entity = list.get(i);
                if (entity instanceof Fire && entity.isActive && !Burning.burnsDown(entity)
                        && Math.abs(entity.x - copy.x) < 2f && Math.abs(entity.y - copy.y) < 2f) return true;
            }
        }
        return false;
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type < Link.CORPSES || type > Link.CORPSE) return false;
        if (game.level != level || level == null || body.getInt() != main.mirror.epoch()) return true;
        if (main.hosting()) {
            if (type == Link.CORPSE_HIT) struck(body, from);
            else if (type == Link.CORPSE_ASK) {
                int number = body.getInt();
                Corpse corpse = numbered(number);
                byte[] whole = corpse == null || !corpse.isActive ? null : EntityBytes.write(corpse);
                if (whole == null) return true;
                ByteBuffer answer = ByteBuffer.allocate(8 + whole.length);
                answer.putInt(main.mirror.epoch()).putInt(number).put(whole);
                main.sendTo(from, Link.CORPSE, answer.array());
            }
        } else if (from.isHost()) {
            if (type == Link.CORPSES) heard(body);
            else if (type == Link.CORPSE) {
                Shown s = shown.get(body.getInt());
                if (s == null || s.copy != null) return true;
                byte[] whole = new byte[body.remaining()];
                body.get(whole);
                Entity entity = EntityBytes.read(whole);
                if (!(entity instanceof Corpse)) return true;
                EntityBytes.place(level, entity, 0);
                take(s, (Corpse) entity);
                Main.log("corpses: the host sent a " + s.name + " corpse");
            }
        }
        return true;
    }
}
