package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.entities.areas.StatusEffectArea;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;
import com.interrupt.managers.EntityManager;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.TreeMap;

/**
 * Test-only: counts the sounds a game plays, and sets up what made some of them repeat (DELVERMP_TEST).
 *
 *   sounds      count every sound this game starts: each second in which one started REPEATS times or more is
 *               logged as "sounds: REPEATING", with the code that asked for it, and every ten seconds the totals
 *   eggs=T      host: T seconds after both players are in a dungeon level, put the four kinds of spider egg on
 *               the floor between the players and beyond them
 *   break=T+T   at each T, break the nearest spider egg as a sword blow does (in either game)
 *   tread=T     at T, step on the nearest spider egg that breaks when stepped on, and stay there
 *   puddle=T    joiner: at T, put the puddle a broken egg leaves under the nearest monster in this game, where
 *               a level that was sent after an egg broke has one
 *   chirp=T     every two seconds from T on, a sound of the game's where the first other player stands, and a
 *               different one where this player's body is, both quiet twelve tiles off (with sounds: which are heard)
 *   pad=T:S     host: at T, put the game's pressure trap on the floor one tile along, stand on it for S seconds,
 *               walking about on it, and step off again
 */
final class SoundTest extends Feature {
    /** Starts of one sound in one second that nobody playing would cause. */
    private static final int REPEATS = 5;
    private static final String[] EGGS = {"Spider_Egg_0", "Spider_Egg_1", "Hanging_Spider_Egg_0", "Hanging_Spider_Egg_1"};

    private final boolean on = Dev.has("sounds");
    private final float eggsAt = number("eggs", 0), treadAt = number("tread", 0), puddleAt = number("puddle", 0), padAt = number("pad", 0), padFor = number("pad", 1), chirpAt = number("chirp", 0);
    private float chirpClock;
    private final float[] breakAt = times("break");
    /** Nothing here runs in a game nobody asked it of. */
    private final boolean wanted = on || eggsAt >= 0f || treadAt >= 0f || puddleAt >= 0f || chirpAt >= 0f || padAt >= 0f || breakAt.length > 0;
    private boolean eggsDone, treadDone, puddleDone, padOn, padDone;
    private int broken;
    private boolean slowed;
    private float clock = -1f, padX, padY, padZ, second, ten;
    private Level level;

    private final Map<String, int[]> thisSecond = new TreeMap<String, int[]>(), all = new TreeMap<String, int[]>();
    private final Map<String, String> caller = new TreeMap<String, String>();

    private static float number(String option, int part) {
        String value = Dev.value(option);
        if (value == null) return -1f;
        String[] parts = value.split(":");
        return part < parts.length ? Float.parseFloat(parts[part].trim()) : -1f;
    }

    private static float[] times(String option) {
        String value = Dev.value(option);
        if (value == null) return new float[0];
        String[] parts = value.split("\\+");
        float[] times = new float[parts.length];
        for (int i = 0; i < parts.length; i++) times[i] = Float.parseFloat(parts[i].trim());
        return times;
    }

    @Override
    void frame(Game game, boolean together) {
        if (!wanted) return;
        float delta = Gdx.graphics.getDeltaTime();
        if (on) {
            listen(delta);
            puddles(game.level);
        }
        if (game.level != level) {
            level = game.level;
            clock = -1f;
        }
        if (level == null || level.levelName == null || !level.levelName.startsWith("Dungeon")) return;
        if (clock < 0f) {
            if (!together) return;
            clock = 0f;
            Main.log("sound test: both players in " + level.levelName + "; the clock starts");
        }
        clock += delta;
        Player me = game.player;
        boolean slow = false;
        for (int i = 0; me.statusEffects != null && i < me.statusEffects.size; i++) {
            if (me.statusEffects.get(i).statusEffectType == StatusEffect.StatusEffectType.SLOW) slow = true;
        }
        if (slow != slowed) {
            slowed = slow;
            Main.log("sound test: this player is " + (slow ? "slowed" : "no longer slowed") + " at " + Mirror.round(me.x) + ", " + Mirror.round(me.y));
        }
        if (due(eggsAt) && !eggsDone && main.hosting()) {
            eggsDone = true;
            Peer peer = main.firstPeer();
            for (int i = 0; i < EGGS.length; i++) {
                Entity egg = EntityManager.instance.getEntity("Rules", EGGS[i]);
                egg.x = peer.x() + (i < 2 ? 0f : 1f);
                egg.y = peer.y() + (i % 2 == 0 ? -0.6f : 0.6f);
                egg.z = peer.z();
                level.SpawnEntity(egg);
                Main.log("sound test: put " + EGGS[i] + " at " + Mirror.round(egg.x) + ", " + Mirror.round(egg.y));
            }
        }
        if (broken < breakAt.length && clock >= breakAt[broken]) {
            broken++;
            Breakable egg = egg(me, false);
            Main.log("sound test: breaking " + (egg == null ? "nothing, no egg" : "an egg at " + Mirror.round(egg.x) + ", " + Mirror.round(egg.y)));
            if (egg != null) egg.hit(0f, 0f, 5, 0f, Weapon.DamageType.PHYSICAL, me);
        }
        if (due(treadAt) && !treadDone) {
            Breakable egg = egg(me, true);
            treadDone = true;
            Main.log("sound test: stepping on " + (egg == null ? "nothing, no egg" : "an egg"));
            if (egg != null) {
                me.x = egg.x;
                me.y = egg.y;
                egg.steppedOn(me);   // what the game calls as a player steps up onto it
            }
        }
        if (due(puddleAt) && !puddleDone && !main.hosting()) {
            puddleDone = true;
            Monster near = null;
            for (int i = 0; i < level.entities.size; i++) {
                Entity entity = level.entities.get(i);
                if (!(entity instanceof Monster) || !entity.isActive) continue;
                if (near == null || away(entity, me) < away(near, me)) near = (Monster) entity;
            }
            if (near == null) Main.log("sound test: no monster to put a puddle under");
            else {
                Entity splat = EntityManager.instance.getEntity("Rules", "Spider_Egg_Splat");
                splat.x = near.x;
                splat.y = near.y;
                splat.z = near.z;
                level.SpawnEntity(splat);
                Main.log("sound test: put a puddle under " + near.name);
            }
        }
        pad(me);
        if (due(chirpAt) && (chirpClock += delta) >= 2f && main.firstPeer() != null) {
            chirpClock = 0f;
            Peer peer = main.firstPeer();
            Audio.playPositionedSound("clang.mp3", new com.badlogic.gdx.math.Vector3(peer.x(), peer.y(), peer.z()), 0.8f, 12f);
            Audio.playPositionedSound("splash2.mp3", new com.badlogic.gdx.math.Vector3(me.x, me.y, me.z), 0.8f, 12f);
        }
    }

    private void pad(Player me) {
        if (padDone || !due(padAt) || !main.hosting()) return;
        if (!padOn) {
            padOn = true;
            padX = me.x;
            padY = me.y;
            padZ = me.z;
            Entity trap = EntityManager.instance.getEntity("Traps", "PressureTrap");
            trap.x = me.x + 1f;
            trap.y = me.y;
            trap.z = level.getTile((int) trap.x, (int) trap.y).getFloorHeight(trap.x, trap.y) + 0.5f;
            level.SpawnEntity(trap);
            me.x = trap.x;
            me.z += 0.3f;
            Main.log("sound test: put a pressure trap at " + Mirror.round(trap.x) + ", " + Mirror.round(trap.y) + " and stood on it");
        } else if (clock > padAt + padFor) {
            padDone = true;
            me.x = padX;
            me.y = padY;
            me.z = padZ;
            Main.log("sound test: stepped off the pressure trap");
        } else {
            // Walk about on it: half a step each way, as a player does who is not standing still.
            me.x = padX + 1f + 0.12f * (float) Math.sin(clock * 5f);
        }
    }

    /** Logs every area that puts a status effect on who stands in it, as it comes into this game's level. */
    private void puddles(Level level) {
        for (Array<Entity> list : Ids.lists(level)) {
            for (int i = 0; list != null && i < list.size; i++) {
                Entity entity = list.get(i);
                if (entity instanceof StatusEffectArea && seen.put(entity, Boolean.TRUE) == null) {
                    Main.log("sound test: a puddle (" + ((StatusEffectArea) entity).effectType + ") is in this game at " + Mirror.round(entity.x) + ", " + Mirror.round(entity.y));
                }
            }
        }
    }

    private final Map<Entity, Boolean> seen = new java.util.IdentityHashMap<Entity, Boolean>();

    private boolean due(float at) {
        return at >= 0f && clock >= at;
    }

    private Breakable egg(Player me, boolean underfoot) {
        Breakable best = null;
        for (int i = 0; i < level.entities.size; i++) {
            Entity entity = level.entities.get(i);
            if (!(entity instanceof Breakable) || !entity.isActive || !"cave_sprite".equals(entity.spriteAtlas)) continue;
            if (((Breakable) entity).breaksWhenSteppedOn != underfoot && underfoot) continue;
            if (best == null || away(entity, me) < away(best, me)) best = (Breakable) entity;
        }
        return best;
    }

    private static float away(Entity a, Entity b) {
        return (float) Math.hypot(a.x - b.x, a.y - b.y);
    }

    // Counting

    /** Puts a counter round every sound the game has loaded, and logs what repeated. */
    private void listen(float delta) {
        // The test copy is silent, and the game does not start a sound nobody would hear: just above silence.
        if (Options.instance != null && Options.instance.sfxVolume < 0.02f) Options.instance.sfxVolume = 0.02f;
        Audio.preload("hit.mp3,hit_02.mp3,hit_03.mp3,hit_04.mp3,trap_activate.mp3");
        ObjectMap<String, Sound> loaded = loaded();
        if (loaded != null) {
            Array<String> names = loaded.keys().toArray();
            for (String name : names) {
                Sound sound = loaded.get(name);
                if (!Proxy.isProxyClass(sound.getClass())) loaded.put(name, counted(name, sound));
            }
        }
        second += delta;
        ten += delta;
        if (second >= 1f) {
            second = 0f;
            for (Map.Entry<String, int[]> entry : thisSecond.entrySet()) {
                if (entry.getValue()[0] >= REPEATS) {
                    Main.log("sounds: REPEATING " + entry.getKey() + " started " + entry.getValue()[0] + " times in a second, from " + caller.get(entry.getKey()));
                }
            }
            thisSecond.clear();
        }
        if (ten >= 10f) {
            ten = 0f;
            StringBuilder line = new StringBuilder("sounds: so far");
            for (Map.Entry<String, int[]> entry : all.entrySet()) line.append(' ').append(entry.getKey()).append(" x").append(entry.getValue()[0]).append(',');
            Main.log(line.toString());
        }
    }

    private Sound counted(final String name, final Sound sound) {
        return (Sound) Proxy.newProxyInstance(SoundTest.class.getClassLoader(), new Class<?>[] {Sound.class}, new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                if ("play".equals(method.getName()) || "loop".equals(method.getName())) {
                    count(all, name);
                    if (count(thisSecond, name) == REPEATS) caller.put(name, where());
                }
                try {
                    return method.invoke(sound, args);
                } catch (InvocationTargetException thrown) {
                    throw thrown.getCause();
                }
            }
        });
    }

    private static int count(Map<String, int[]> counts, String name) {
        int[] count = counts.get(name);
        if (count == null) counts.put(name, count = new int[1]);
        return ++count[0];
    }

    private static String where() {
        StringBuilder text = new StringBuilder();
        StackTraceElement[] stack = new Throwable().getStackTrace();
        int said = 0;
        for (StackTraceElement at : stack) {
            String type = at.getClassName();
            if (type.startsWith("delvermp.SoundTest") || !(type.startsWith("delvermp") || type.startsWith("com.interrupt"))) continue;
            text.append(text.length() == 0 ? "" : " < ").append(type.substring(type.lastIndexOf('.') + 1)).append('.').append(at.getMethodName());
            if (++said == 8) break;
        }
        return text.toString();
    }

    @SuppressWarnings("unchecked")
    private static ObjectMap<String, Sound> loaded() {
        try {
            Field field = Audio.class.getDeclaredField("loadedSounds");
            field.setAccessible(true);
            return (ObjectMap<String, Sound>) field.get(null);
        } catch (Exception missing) {
            return null;
        }
    }
}
