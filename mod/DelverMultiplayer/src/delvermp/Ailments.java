package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntIntMap;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.entities.Actor;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The status effects the host's monsters carry (burning, poisoned, paralysed, slowed, invisible), shown on
 * the joiner's copies. A helper of Mirror, which owns the numbers both games know the monsters by.
 *
 * Host: once a frame, which effects each numbered monster carries, as a set of bits; when any set changed,
 * and once a second anyway, the whole list goes to every joiner (Link.MIRROR_AILMENTS), and at once to a
 * player who has just been sent the level alone. Each joiner shows it the same way.
 *
 * Joiner: the copies never run themselves, and anything in a copy's own list of effects would be taken as
 * the joiner's doing (Fight sends it to the host) and would change the damage the joiner's hits do. So the
 * effects are not put on the copy. Each copy gets a Carrier instead: a plain actor of the game's own kind,
 * never in the level, that stands where the copy is and carries the game's own effects, ticked here, so
 * the game draws their flames, bubbles and stars at the copy and plays their sounds. A carrier takes no
 * damage. What an effect changes on the one carrying it that the copy must show, the copy is given: the
 * slow effect's shader, and invisibility.
 *
 * A burning monster also has the game's flame on it: a Fire that hangs from the monster and runs only when
 * the monster does, which a copy never does. A burning copy gets a Fire of the game's own beside it instead,
 * in the level (never saved), kept where the copy is, with its timers to burn and to spread held off: it
 * flickers, lights and crackles as the game's does, and hurts and sets alight nothing.
 */
final class Ailments {
    private static final float ALL_EVERY = 1f;
    private static final StatusEffect.StatusEffectType[] TYPES = StatusEffect.StatusEffectType.values();
    /** The effects that show on whoever carries them; the others (speed, shield, ...) show nothing. */
    private static final int SHOWN = bit(StatusEffect.StatusEffectType.BURNING) | bit(StatusEffect.StatusEffectType.POISON)
            | bit(StatusEffect.StatusEffectType.PARALYZE) | bit(StatusEffect.StatusEffectType.SLOW)
            | bit(StatusEffect.StatusEffectType.INVISIBLE);

    private final Mirror mirror;

    // Host
    private final IntIntMap sentMasks = new IntIntMap();
    private float allClock;
    /** For the logs. */
    int listsSent;

    // Joiner
    private final IntIntMap masks = new IntIntMap();
    private final Map<Entity, Shown> shown = new IdentityHashMap<Entity, Shown>();
    int listsTaken, begun, flames;

    private static final class Shown {
        final Carrier carrier = new Carrier();
        final IntMap<StatusEffect> effects = new IntMap<StatusEffect>();
        String shaderWas;
        boolean invisibleWas;
        /** The flame shown on a burning copy, or null. */
        Fire flame;
    }

    /** Stands where a copy is and carries the effects shown on it. Never in a level, never saved. */
    static final class Carrier extends Actor {
        Carrier() {
            hp = 1000000;
            maxHp = 1000000;
            isSolid = false;
        }

        @Override
        public int takeDamage(int damage, Weapon.DamageType damageType, Entity instigator) {
            return 0;
        }

        @Override
        public int damageRoll(int inAttack, Weapon.DamageType damageType, Entity instigator) {
            return 0;
        }

        @Override
        public void hit(float projx, float projy, int damage, float knockback, Weapon.DamageType damageType, Entity instigator) {
        }
    }

    Ailments(Mirror mirror) {
        this.mirror = mirror;
    }

    private static int bit(StatusEffect.StatusEffectType type) {
        return 1 << type.ordinal();
    }

    void clear() {
        sentMasks.clear();
        allClock = ALL_EVERY;
        masks.clear();
        endAll();
    }

    // Host (the list goes to every joiner)

    /** Host: the whole list at the next chance (a player was just sent the level alone). */
    void sendAllSoon() {
        allClock = ALL_EVERY;
    }

    void host(Ids ids, int epoch) {
        boolean changed = false;
        int count = 0;
        IntIntMap now = new IntIntMap();
        for (IntMap.Entry<Entity> entry : ids.entries()) {
            if (!(entry.value instanceof Monster) || !entry.value.isActive) continue;
            int mask = mask((Monster) entry.value);
            if (mask == 0) continue;
            now.put(entry.key, mask);
            count++;
            if (sentMasks.get(entry.key, 0) != mask) changed = true;
        }
        if (now.size != sentMasks.size) changed = true;
        allClock += Gdx.graphics.getDeltaTime();
        if (!changed && allClock < ALL_EVERY) return;
        allClock = 0f;
        ByteBuffer body = ByteBuffer.allocate(4 + 2 + count * 6);
        body.putInt(epoch).putShort((short) count);
        StringBuilder what = changed ? new StringBuilder() : null;
        for (IntIntMap.Entry entry : now.entries()) {
            body.putInt(entry.key).putShort((short) entry.value);
            if (what != null && sentMasks.get(entry.key, 0) != entry.value) {
                Entity monster = ids.get(entry.key);
                what.append(what.length() == 0 ? "" : "; ").append(((Monster) monster).name).append(' ').append(entry.key).append(' ').append(names(entry.value));
            }
        }
        if (what != null) {
            for (IntIntMap.Entry entry : sentMasks.entries()) {
                if (!now.containsKey(entry.key)) what.append(what.length() == 0 ? "" : "; ").append(entry.key).append(" none");
            }
        }
        sentMasks.clear();
        sentMasks.putAll(now);
        mirror.main.send(Link.MIRROR_AILMENTS, body.array());
        listsSent++;
        if (what != null && what.length() > 0) Main.log("ailments: " + what + " (" + count + " monster(s) carry effects)");
    }

    private static int mask(Monster monster) {
        Array<StatusEffect> effects = monster.statusEffects;
        if (effects == null) return 0;
        int mask = 0;
        for (int i = 0; i < effects.size; i++) {
            StatusEffect effect = effects.get(i);
            if (effect != null && effect.active && effect.statusEffectType != null) mask |= bit(effect.statusEffectType);
        }
        return mask;
    }

    static String names(int mask) {
        StringBuilder out = new StringBuilder();
        for (StatusEffect.StatusEffectType type : TYPES) {
            if ((mask & bit(type)) != 0) out.append(out.length() == 0 ? "" : "+").append(type);
        }
        return out.length() == 0 ? "none" : out.toString();
    }

    // Joiner

    void received(ByteBuffer body, int epoch) {
        int theirs = body.getInt();
        int count = body.getShort() & 0xffff;
        if (theirs != epoch || count > 4096 || body.remaining() < count * 6) return;
        masks.clear();
        for (int i = 0; i < count; i++) {
            int number = body.getInt();
            int mask = body.getShort() & 0xffff;
            if (mask != 0) masks.put(number, mask);
        }
        listsTaken++;
    }

    /** Once a frame, after the copies are put where the host has them. */
    void show(Ids ids, Game game) {
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.083f) * 60f * game.GetGameTimeScale();
        // Copies no longer carrying anything (or gone) lose what they showed.
        Iterator<Map.Entry<Entity, Shown>> it = shown.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Entity, Shown> entry = it.next();
            Entity copy = entry.getKey();
            int number = ids.of(copy);
            if (number == 0 || !copy.isActive || (masks.get(number, 0) & SHOWN) == 0) {
                end(copy, entry.getValue());
                it.remove();
            }
        }
        for (IntIntMap.Entry entry : masks.entries()) {
            int mask = entry.value & SHOWN;
            if (mask == 0) continue;
            Entity copy = ids.get(entry.key);
            if (!(copy instanceof Monster) || !copy.isActive) continue;
            Shown s = shown.get(copy);
            if (s == null) {
                s = new Shown();
                s.shaderWas = copy.shader;
                s.invisibleWas = ((Monster) copy).invisible;
                shown.put(copy, s);
            }
            Carrier carrier = s.carrier;
            carrier.x = copy.x;
            carrier.y = copy.y;
            carrier.z = copy.z;
            carrier.collision.set(copy.collision);
            carrier.inwater = ((Monster) copy).inwater;
            String shader = s.shaderWas;
            for (StatusEffect.StatusEffectType type : TYPES) {
                int b = bit(type);
                StatusEffect effect = s.effects.get(type.ordinal());
                if ((mask & b) == 0) {
                    if (effect != null) {
                        effect.onStatusEnd(carrier);
                        s.effects.remove(type.ordinal());
                    }
                    continue;
                }
                if (effect == null) {
                    effect = StatusEffect.getStatusEffect(type);
                    if (effect == null) continue;
                    effect.timer = Float.MAX_VALUE;   // ends when the host says so
                    effect.owner = carrier;
                    effect.onStatusBegin(carrier);
                    s.effects.put(type.ordinal(), effect);
                    begun++;
                    Main.log("ailments: " + ((Monster) copy).name + " " + entry.key + " shows " + type + " here, as on the host");
                }
                effect.active = true;
                effect.timer = Float.MAX_VALUE;
                effect.doTick(carrier, delta);
                if (effect.shader != null) shader = effect.shader;
            }
            copy.shader = shader;
            ((Monster) copy).invisible = (mask & bit(StatusEffect.StatusEffectType.INVISIBLE)) != 0 || s.invisibleWas;
            flame(s, copy, (mask & bit(StatusEffect.StatusEffectType.BURNING)) != 0, game);
        }
    }

    /** The game's flame beside a burning copy, as BurningEffect hangs one on the monster it burns. */
    private void flame(Shown s, Entity copy, boolean burning, Game game) {
        if (!burning) {
            putOut(s);
            return;
        }
        if (s.flame == null || !s.flame.isActive) {
            Fire fire = new Fire();
            fire.persists = false;
            fire.playAnimation();
            s.flame = fire;
            place(fire, copy);
            game.level.SpawnNonCollidingEntity(fire);
            flames++;
            Main.log("ailments: the game's flame shown on " + ((Monster) copy).name + " " + mirror.ids.of(copy) + " (it hurts nothing here)");
        }
        place(s.flame, copy);
    }

    private static void place(Fire fire, Entity copy) {
        fire.x = copy.x;
        fire.y = copy.y;
        fire.z = copy.z + 0.125f;   // where BurningEffect puts it on the one burning
        fire.xa = fire.ya = fire.za = 0f;
        // Never burns or spreads, and never burns out while the host says the monster burns.
        fire.hurtTimer = Float.MAX_VALUE;
        fire.spreadTimer = Float.MAX_VALUE;
        fire.lifeTime = 1000000f;
        fire.lifeTimeTimer = 0f;
    }

    private static void putOut(Shown s) {
        if (s.flame != null) s.flame.isActive = false;   // the game's loop takes it away
        s.flame = null;
    }

    private static void end(Entity copy, Shown s) {
        for (IntMap.Entry<StatusEffect> entry : s.effects.entries()) entry.value.onStatusEnd(s.carrier);
        s.effects.clear();
        copy.shader = s.shaderWas;
        if (copy instanceof Monster) ((Monster) copy).invisible = s.invisibleWas;
        putOut(s);
    }

    private void endAll() {
        for (Map.Entry<Entity, Shown> entry : shown.entrySet()) end(entry.getKey(), entry.getValue());
        shown.clear();
    }

    String summary() {
        return listsSent > 0 ? listsSent + " effect list(s) sent" : listsTaken + " effect list(s) taken, " + begun + " effect(s) shown, " + flames + " flame(s), " + shown.size() + " monster(s) showing some now";
    }
}
