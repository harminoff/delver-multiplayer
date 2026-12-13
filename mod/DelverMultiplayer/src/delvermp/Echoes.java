package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.entities.AmbientSound;
import com.interrupt.dungeoneer.entities.DynamicLight;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Light;
import com.interrupt.dungeoneer.entities.Mover;
import com.interrupt.dungeoneer.entities.ParticleEmitter;
import com.interrupt.dungeoneer.entities.Trap;
import com.interrupt.dungeoneer.entities.triggers.BasicTrigger;
import com.interrupt.dungeoneer.entities.triggers.ButtonModel;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredTrap;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.helpers.AnimationHelper;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * What the host's level does that the joiner's game holds back, and so would never see or hear: the sound
 * and message of a button or trigger going off, the lights and particle emitters it switches, the sounds of
 * a mover starting, running and stopping, and a trap clicking before it goes off.
 *
 * Fixtures holds the joiner's buttons, triggers and movers (a trigger chain runs only on the host) and Monsters
 * runs the traps on the host, so none of these happen in the joiner's game by themselves. The host's game
 * watches each, once a frame, for the moment the game does the thing: a button or trigger whose state goes
 * from waiting (or triggered) to resetting (or used up) has just gone off; a mover whose animation starts or
 * finishes has just started or stopped; a trap whose countdown starts has just clicked. The joiner's game is
 * told (Link.ECHO_FIRED, ECHO_MOVER, ECHO_SOUND), by number for what Fixtures numbers, and does what the game
 * does at that moment with its own copy: the copy's sound (the joiner's copy of the level has the same sound
 * names, so none go over the wire), its message, and, for a trigger, the game's own reaction of the lights
 * and particle emitters it is linked to (a light switches, an emitter starts). Nothing else it is linked to
 * is set off here: doors, movers and other triggers are the host's, and come through Fixtures.
 *
 * A teleport trap set off by a trigger (TriggeredTrap) goes off on the host; the other player on it is sent
 * by Monsters, as for a trap stepped on.
 */
final class Echoes extends Feature {
    /** ECHO_MOVER flags. */
    private static final byte START = 1, BACK = 2;
    /** ECHO_SOUND: which sound. */
    private static final byte TRAP_CLICK = 1;
    private static final float TRAPS_EVERY = 2f;

    private static Field moverAnimation, startSound, endSound, returnStartSound, returnEndSound, movingSound, trapTimer, trapSet,
            basicStatus, buttonStatus;
    private static boolean fieldsMissing;

    // Host
    private final Map<Entity, String> lastStatus = new IdentityHashMap<Entity, String>();
    private final Map<Mover, Boolean> lastMoving = new IdentityHashMap<Mover, Boolean>();
    private final Map<Mover, Boolean> lastBack = new IdentityHashMap<Mover, Boolean>();
    private final Map<Trap, Boolean> lastClicking = new IdentityHashMap<Trap, Boolean>();
    private final Array<Trap> traps = new Array<Trap>();
    private float trapsClock = TRAPS_EVERY;
    private Level hostLevel;

    // Joiner
    private final Map<Mover, AmbientSound> running = new IdentityHashMap<Mover, AmbientSound>();

    /** For the logs and the test report. */
    int fired, moverEvents, sounds, lights;

    @Override
    void levelShared(Game game) {
        clear();
    }

    @Override
    void stopped() {
        clear();
    }

    private void clear() {
        lastStatus.clear();
        lastMoving.clear();
        lastBack.clear();
        lastClicking.clear();
        traps.clear();
        trapsClock = TRAPS_EVERY;
        hostLevel = null;
        for (AmbientSound sound : running.values()) quiet(sound);
        running.clear();
    }

    @Override
    void frame(Game game, boolean together) {
        Fixtures fixtures = main.fixtures;
        if (game.level == null || !fixtures.ready()) return;
        if (main.hosting()) {
            if (together) host(game, fixtures);
        } else {
            runSounds(game, fixtures);
        }
    }

    // Host

    private void host(Game game, Fixtures fixtures) {
        int epoch = fixtures.epoch();
        for (IntMap.Entry<Entity> entry : fixtures.ids.entries()) {
            Entity entity = entry.value;
            if (entity == null) continue;
            if (entity instanceof Trigger || entity instanceof BasicTrigger || entity instanceof ButtonModel) {
                String now = status(entity);
                String before = lastStatus.put(entity, now);
                if (before != null && wentOff(before, now)) wentOff(game, epoch, entry.key, entity);
            } else if (entity instanceof Mover) {
                mover(epoch, entry.key, (Mover) entity);
            }
        }
        traps(game, epoch);
    }

    private static boolean wentOff(String before, String now) {
        return ("WAITING".equals(before) || "TRIGGERED".equals(before)) && ("RESETTING".equals(now) || "DESTROYED".equals(now));
    }

    private void wentOff(Game game, int epoch, int number, Entity entity) {
        ByteBuffer body = ByteBuffer.allocate(8);
        body.putInt(epoch).putInt(number);
        main.send(Link.ECHO_FIRED, body.array());
        fired++;
        Main.log("echoes: " + Ids.describe(entity) + " " + number + " went off; told the joiner");
        if (entity instanceof TriggeredTrap && ((TriggeredTrap) entity).trapType == TriggeredTrap.TrapType.teleport
                && main.monsters.standsOn(entity.x, entity.y)) {
            main.monsters.teleportOther(game.level, entity.x, entity.y, "a triggered teleport trap");
        }
    }

    private void mover(int epoch, int number, Mover mover) {
        AnimationHelper animation = (AnimationHelper) get(moverAnimation(), mover);
        boolean moving = animation != null && !animation.isDonePlaying();
        Boolean was = lastMoving.put(mover, moving);
        boolean back = moving ? animation.isReversed() : Boolean.TRUE.equals(lastBack.get(mover));
        lastBack.put(mover, back);
        if (was == null || was == moving) return;
        ByteBuffer body = ByteBuffer.allocate(9);
        body.putInt(epoch).putInt(number).put((byte) ((moving ? START : 0) | (back ? BACK : 0)));
        main.send(Link.ECHO_MOVER, body.array());
        moverEvents++;
        Main.log("echoes: mover " + number + (moving ? " started" : " stopped") + (back ? " (going back)" : "") + "; told the joiner");
    }

    private void traps(Game game, int epoch) {
        Level level = game.level;
        trapsClock += Gdx.graphics.getDeltaTime();
        if (hostLevel != level || trapsClock >= TRAPS_EVERY) {
            trapsClock = 0f;
            hostLevel = level;
            traps.clear();
            for (Array<Entity> list : Ids.lists(level)) {
                if (list == null) continue;
                for (int i = 0; i < list.size; i++) if (list.get(i) instanceof Trap) traps.add((Trap) list.get(i));
            }
        }
        for (Trap trap : traps) {
            if (!trap.isActive) continue;
            Object timer = get(trapTimer(), trap), set = get(trapSet(), trap);
            if (!(timer instanceof Float) || !(set instanceof Boolean)) return;
            // Counting down to go off, or gone off and not yet set again.
            boolean clicking = (Float) timer > 0f || !(Boolean) set;
            Boolean was = lastClicking.put(trap, clicking);
            if (was == null || was || !clicking) continue;
            ByteBuffer body = ByteBuffer.allocate(4 + 1 + 12);
            body.putInt(epoch).put(TRAP_CLICK).putFloat(trap.x).putFloat(trap.y).putFloat(trap.z);
            main.send(Link.ECHO_SOUND, body.array());
            sounds++;
            Main.log("echoes: a trap (" + trap.trapType + ") at " + Mirror.round(trap.x) + ", " + Mirror.round(trap.y) + " clicked; told the joiner");
        }
    }

    // Joiner

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type < Link.ECHO_FIRED || type > Link.ECHO_SOUND) return false;
        if (main.hosting()) return true;
        Fixtures fixtures = main.fixtures;
        try {
            if (game.level == null || !fixtures.ready() || body.getInt() != fixtures.epoch()) return true;
            if (type == Link.ECHO_FIRED) {
                firedHere(game, fixtures.ids.get(body.getInt()));
            } else if (type == Link.ECHO_MOVER) {
                Entity entity = fixtures.ids.get(body.getInt());
                byte flags = body.get();
                if (entity instanceof Mover) moverHere(game, (Mover) entity, (flags & START) != 0, (flags & BACK) != 0);
            } else if (type == Link.ECHO_SOUND) {
                byte which = body.get();
                float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
                if (which == TRAP_CLICK && !Float.isNaN(x + y + z)) {
                    Audio.playPositionedSound("trap_activate.mp3", new Vector3(x, y, z), 0.15f, 12f);
                    sounds++;
                    Main.log("echoes: a trap of the host's clicked at " + Mirror.round(x) + ", " + Mirror.round(y));
                }
            }
        } catch (RuntimeException bad) {
            Main.log("echoes: a message of type " + type + " could not be read: " + bad);
        }
        return true;
    }

    /** As the game's own doTriggerEvent: the sound, the message, and the lights and emitters it is linked to. */
    private void firedHere(Game game, Entity entity) {
        if (entity == null) return;
        String sound = null, message = null, linked = null, value = null;
        float messageTime = 5f, messageSize = 1f;
        if (entity instanceof Trigger) {
            Trigger t = (Trigger) entity;
            sound = t.triggerSound;
            message = t.message;
            messageTime = t.messageTime;
            messageSize = t.messageSize;
            linked = t.triggersId;
            value = t.triggerValue;
        } else if (entity instanceof BasicTrigger) {
            BasicTrigger t = (BasicTrigger) entity;
            sound = t.triggerSound;
            message = t.message;
            messageTime = t.messageTime;
            messageSize = t.messageSize;
            linked = t.triggersId;
            value = t.triggerValue;
        } else if (entity instanceof ButtonModel) {
            ButtonModel b = (ButtonModel) entity;
            sound = b.triggerSound;
            message = b.message;
            messageTime = b.messageTime;
            messageSize = b.messageSize;
            linked = b.triggersId;
            value = b.triggerValue;
        }
        Audio.playPositionedSound(sound, new Vector3(entity.x, entity.y, entity.z), 0.8f, 11f);
        if (message != null && !message.isEmpty()) Game.ShowMessage(message, messageTime, messageSize);
        int switched = 0;
        if (linked != null && !linked.isEmpty()) {
            Array<Entity> targets = new Array<Entity>(game.level.getEntitiesById(linked));
            for (Entity target : targets) {
                if (target == entity || main.fixtures.ids.of(target) != 0) continue;
                if (target instanceof Light || target instanceof DynamicLight || target instanceof ParticleEmitter) {
                    target.onTrigger(entity, value);
                    switched++;
                }
            }
        }
        fired++;
        lights += switched;
        Main.log("echoes: " + Ids.describe(entity) + " of the host's went off here" + (sound == null || sound.isEmpty() ? "" : ", sound " + sound)
                + (message == null || message.isEmpty() ? "" : ", message shown") + (switched == 0 ? "" : ", " + switched + " light(s) or emitter(s) switched"));
    }

    private void moverHere(Game game, Mover mover, boolean start, boolean back) {
        Vector3 at = new Vector3(mover.x, mover.y, mover.z);
        String sound = (String) get(start ? (back ? returnStartSound() : startSound()) : (back ? returnEndSound() : endSound()), mover);
        Audio.playPositionedSound(sound, at, 0.7f, 14f);
        AmbientSound loop = running.remove(mover);
        if (loop != null) quiet(loop);
        String moving = (String) get(movingSound(), mover);
        if (start && moving != null && !moving.isEmpty()) running.put(mover, new AmbientSound(mover.x, mover.y, mover.z, moving, 1f, 1f, 13f));
        moverEvents++;
        Main.log("echoes: mover " + main.fixtures.ids.of(mover) + " of the host's " + (start ? "started" : "stopped") + " here"
                + (sound == null || sound.isEmpty() ? "" : ", sound " + sound) + (start && moving != null && !moving.isEmpty() ? ", running sound " + moving : ""));
    }

    /** The running sound of each moving mover follows it, as the game's own does. */
    private void runSounds(Game game, Fixtures fixtures) {
        if (running.isEmpty()) return;
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.083f) * 60f;
        java.util.Iterator<Map.Entry<Mover, AmbientSound>> it = running.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Mover, AmbientSound> entry = it.next();
            Mover mover = entry.getKey();
            if (!mover.isActive || fixtures.ids.of(mover) == 0) {
                quiet(entry.getValue());
                it.remove();
                continue;
            }
            AmbientSound sound = entry.getValue();
            sound.x = mover.x;
            sound.y = mover.y;
            sound.z = mover.z;
            sound.tick(game.level, delta);
        }
    }

    private static void quiet(AmbientSound sound) {
        try {
            sound.volume = 0f;
            sound.onDispose();
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    // Fields the game keeps to itself

    private static Field moverAnimation() {
        if (moverAnimation == null) moverAnimation = field(Mover.class, "animation");
        return moverAnimation;
    }

    private static Field startSound() {
        if (startSound == null) startSound = field(Mover.class, "startSound");
        return startSound;
    }

    private static Field endSound() {
        if (endSound == null) endSound = field(Mover.class, "endSound");
        return endSound;
    }

    private static Field returnStartSound() {
        if (returnStartSound == null) returnStartSound = field(Mover.class, "returnStartSound");
        return returnStartSound;
    }

    private static Field returnEndSound() {
        if (returnEndSound == null) returnEndSound = field(Mover.class, "returnEndSound");
        return returnEndSound;
    }

    private static Field movingSound() {
        if (movingSound == null) movingSound = field(Mover.class, "movingSound");
        return movingSound;
    }

    private static Field trapTimer() {
        if (trapTimer == null) trapTimer = field(Trap.class, "triggerTimer");
        return trapTimer;
    }

    private static Field trapSet() {
        if (trapSet == null) trapSet = field(Trap.class, "set");
        return trapSet;
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (Throwable missing) {
            if (!fieldsMissing) Main.log("echoes: no field " + name + " in " + owner.getSimpleName() + "; that echo is not sent");
            fieldsMissing = true;
            return null;
        }
    }

    private static Object get(Field field, Object owner) {
        if (field == null) return null;
        try {
            return field.get(owner);
        } catch (IllegalAccessException hidden) {
            return null;
        }
    }

    private static String status(Entity entity) {
        Object status = null;
        try {
            if (entity instanceof Trigger) status = ((Trigger) entity).getTriggerStatus();
            else if (entity instanceof BasicTrigger) {
                if (basicStatus == null) basicStatus = field(BasicTrigger.class, "triggerStatus");
                status = get(basicStatus, entity);
            } else if (entity instanceof ButtonModel) {
                if (buttonStatus == null) buttonStatus = field(ButtonModel.class, "triggerStatus");
                status = get(buttonStatus, entity);
            }
        } catch (RuntimeException ignored) {
            // treated as unknown
        }
        return status == null ? "" : status.toString();
    }

    String summary() {
        return fired + " trigger(s) gone off, " + moverEvents + " mover start(s)/stop(s), " + sounds + " trap click(s)"
                + (main.hosting() ? "" : ", " + lights + " light(s)/emitter(s) switched");
    }
}
