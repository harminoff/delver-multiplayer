package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.IntSet;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Group;
import com.interrupt.dungeoneer.entities.Mover;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Prefab;
import com.interrupt.dungeoneer.entities.ProjectedDecal;
import com.interrupt.dungeoneer.entities.Spikes;
import com.interrupt.dungeoneer.entities.Trap;
import com.interrupt.dungeoneer.entities.areas.StatusEffectArea;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.entities.triggers.BasicTrigger;
import com.interrupt.dungeoneer.entities.triggers.ButtonDecal;
import com.interrupt.dungeoneer.entities.triggers.ButtonModel;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.helpers.AnimationHelper;
import com.interrupt.managers.EntityManager;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The level's moving parts are the host's, in both games: doors, the things a player uses (buttons,
 * levers, wall switches and Use triggers), what triggers move (Mover: platforms, gates, the pressure plate
 * of a pressure trap, the temple's falling floors), spikes, and breakables (crates, barrels, furniture).
 *
 * Each gets a number both games agree on (Ids, with a manifest of its own, as Mirror does for monsters).
 * The host's game runs them; it sends what changed twenty times a second (less often to a joiner far from it), everything now and then (Updates), and
 * at once after it has done something for the joiner. The joiner's game shows what the host says:
 *
 *   Door        its own tick still runs (it only animates); it is opened and closed as the host's is
 *               (Door.doOpen/doClose without firing anything, so it swings and sounds here too), locked
 *               and stuck as the host's is.
 *   Breakable   its own tick still runs (physics, shaking); it breaks when the host's breaks, with the
 *               game's own debris and sound (Breakable.gib) but no loot and no trigger.
 *   Mover       held (the game's skipTick): put where the host has it, carrying this player if they
 *               stand on it.
 *   ButtonModel, Trigger, BasicTrigger (except TriggeredWarp, PartyStairs's) and Spikes: held, and shown
 *               as the host has them (pressed, reset, spikes up or down).
 *
 * A trigger chain therefore never runs in the joiner's game: every source of one (a trigger's or button's
 * tick, a mover's tick, a door used, a breakable breaking) is held or goes through the host. The exception
 * is "personal" triggers: ones that only act on the player who sets them off (a message, a screen shake
 * or flash, music, a shop, a teleport of the player) and trigger nothing else. Each game runs those for its
 * own player and they get no number.
 *
 * What a joiner does goes to the host: a Use press on a door, button or trigger is taken from the game's
 * input (Use) and the host's game does the use with a stand-in carrying that joiner's keys; a key the door
 * took is taken from that joiner, and whatever the game said ("locked") is shown to them alone. Damage done
 * to a door or breakable in a joiner's game is sent to the host's: the joiner's copies carry an extra
 * BUFFER of health, so any drop below it is that joiner's hit, and a breakable there never breaks by itself
 * (unbreaking), only when the host says it broke. What changes
 * on the host goes to every joiner with the next state. Walking into things counts on the host: its touch
 * triggers, movers, doors and spikes take their turn here (not in the game's loop) with the level's spatial
 * hash able to find every joiner standing in the level (JoinerHash, with Monsters' stand-ins), so a pressure
 * plate, a collapsing floor or spikes react to any joiner as to the host.
 *
 * Several joiners: the host numbers the level once, for everyone. A joiner who gets the level alone (late, or
 * asking again) is sent the numbers as they are then (levelSentTo); one who cannot find something, or asks
 * for it, is sent it alone. A joiner takes all of this from the host only.
 */
final class Fixtures extends Feature {
    /** What has a number: everything the joiner's game holds back or shows from the host. */
    static final Ids.Kind KIND = new Ids.Kind() {
        @Override
        public boolean is(Entity entity) {
            return kindOf(entity) != 0;
        }
    };

    static final byte DOOR = 1, BREAKABLE = 2, MOVER = 3, BUTTON = 4, TRIGGER = 5, SPIKES = 6;
    private static final String[] KIND_NAMES = {"", "door", "breakable", "mover", "button", "trigger", "spikes"};

    /**
     * Triggers that act only on the player who sets them off (Game.instance.player in their
     * doTriggerEvent) or on that game's screen. With nothing linked to them, each game runs its own.
     */
    private static final Set<String> PERSONAL = new HashSet<String>(Arrays.asList("TriggeredMessage", "TriggeredShake",
            "TriggeredFlash", "TriggeredMusic", "TriggeredAmbientSound", "TriggeredAchievement", "TriggeredDialogue",
            "TriggeredShop", "TriggeredTeleportPlayer", "TriggeredGameOver", "ProgressionTrigger", "TriggeredInventoryCheck"));
    /** Of those, the ones whose doTriggerEvent never sets off what they are linked to: personal whatever the links. */
    private static final Set<String> UNLINKED = new HashSet<String>(Arrays.asList("TriggeredMusic", "TriggeredAmbientSound",
            "TriggeredTeleportPlayer"));

    /** Health the joiner's doors and breakables carry over the host's, so they never break there first. */
    static final int BUFFER = 1000;

    private static final float PRUNE_EVERY = 0.5f;
    /**
     * What a state message says of one (Shorthand), what changes most first: its time (a button's, the spikes', a door's
     * shaking), its height, its state, flags, where it is, its other number (health, a button's look), how it is turned, and
     * what it is. Places are in 4096ths of a tile, finer than the monsters': these stand flush with the walls and floors.
     */
    private static final int F1 = 0, Z = 1, I1 = 2, FLAGS = 3, X = 4, Y = 5, I2 = 6, RX = 7, RY = 8, RZ = 9, WHAT = 10, FIELDS = 11;
    private static final float PLACES = 4096f, TURNS = 8192f / 360f, TIMES = 256f;
    private static final byte LOCKED = 1, HIDDEN = 2, REVERSED = 4;
    /** How a numbered entity left the host's level. */
    private static final byte REMOVED = 0, BROKEN = 1;
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int WAITING = Trigger.TriggerStatus.WAITING.ordinal();

    private static Field triggerStatus, basicStatus, buttonStatus, buttonTime, buttonAnimating, spikesAnimation;

    final Ids ids = new Ids();
    private Level level;
    private int epoch;

    // Host
    private int levelsShared;
    private Updates updates;
    private boolean urgent;
    /** Host: how each was when it was last looked at, for the log. */
    private final IntMap<int[]> last = new IntMap<int[]>();
    private final IntSet present = new IntSet();
    /** Stands in for a joiner when the host's game does a use for them (keys, position). */
    private RemotePlayer user;
    private final Array<Entity> finished = new Array<Entity>();
    /** Host: where each joiner's stand-in was last frame (for the speed proximity spikes look for). */
    private final IdentityHashMap<Peer, float[]> lastAt = new IdentityHashMap<Peer, float[]>();
    /** Host, this frame: the stand-ins of the joiners standing in this level. */
    private final Array<RemotePlayer> meeting = new Array<RemotePlayer>(false, 4);
    /** For the logs: uses and hits done for the joiners (all of them together). */
    int usesDone, hitsDone;

    // Joiner
    private boolean awaitingManifest, ready;
    private final IntMap<Shown> shown = new IntMap<Shown>();
    private final IntSet asked = new IntSet();
    private final Shorthand.Heard heard = new Shorthand.Heard(FIELDS);
    /** Doors and breakables carrying BUFFER, with the health to give back when multiplayer stops. */
    private final IdentityHashMap<Entity, Integer> buffered = new IdentityHashMap<Entity, Integer>();
    /**
     * Breakables kept from ever breaking by themselves here, and the delay before breaking each had. BUFFER is not
     * enough: one that breaks when stepped on takes all its health at once, and the host's word on a broken one's
     * health (far below zero, for a moment before it says it is gone) can use up BUFFER too. Breaking here would
     * leave things only this game has: what was inside, or the puddle a spider's egg leaves.
     */
    private final IdentityHashMap<Breakable, Float> unbreaking = new IdentityHashMap<Breakable, Float>();
    /** Movers whose own way of starting (being walked into) was switched off here, and what it was. */
    private final IdentityHashMap<Mover, Mover.MoverStartMode> quietened = new IdentityHashMap<Mover, Mover.MoverStartMode>();
    private float pruneClock;
    private int allStates;
    private final Check check = new Check();
    /** For the test helper: what the last Use press taken here was on, and the last thing hit. */
    Entity lastUsed;
    int usesSent, hitsSent;

    /** The flames on doors and breakables: the host's, in every game. */
    private final Burning burning = new Burning(this);

    private final FixturesTest test = FixturesTest.ON ? new FixturesTest(this) : null;

    /** Joiner: what the host last said about a numbered entity. */
    static final class Shown {
        final byte kind;
        float x, y, z, rx, ry, rz;
        int i1, i2;
        float f1;
        byte flags;
        boolean placed, known;
        /** The host's health for a door or breakable (the copy here has BUFFER more). */
        int hp;
        /** Breakables: where the host last had it, so only a move on the host moves it here. */
        float lastX = Float.NaN, lastY, lastZ;

        Shown(byte kind) {
            this.kind = kind;
        }
    }

    private static final class Check {
        int states, unknown, stale, mismatches, worstMismatches;
        float worstMover;
    }

    // What counts

    static byte kindOf(Entity entity) {
        if (entity == null) return 0;
        if (entity instanceof Door) return DOOR;
        if (entity instanceof Breakable) return BREAKABLE;
        if (entity instanceof Mover) return MOVER;
        if (entity instanceof ButtonModel) return BUTTON;
        if (entity instanceof Spikes) return SPIKES;
        if (entity instanceof TriggeredWarp) return 0;   // PartyStairs's
        if (entity instanceof Trigger) return personal((Trigger) entity) ? 0 : TRIGGER;
        if (entity instanceof BasicTrigger) return TRIGGER;
        return 0;
    }

    /** A trigger that acts only on the player who sets it off, with nothing linked to it. */
    static boolean personal(Trigger trigger) {
        String simple = trigger.getClass().getSimpleName();
        if (!PERSONAL.contains(simple)) return false;
        if (UNLINKED.contains(simple)) return true;
        if (trigger.triggersId != null && !trigger.triggersId.trim().isEmpty()) return false;
        String fail = stringField(trigger, "triggersOnFail");
        return fail == null || fail.trim().isEmpty();
    }

    /** Whether the joiner's game holds the entity's tick back. */
    private static boolean heldOnJoiner(Entity entity) {
        byte kind = kindOf(entity);
        return kind == MOVER || kind == BUTTON || kind == TRIGGER || kind == SPIKES || entity instanceof Trap;
    }

    /** Whether the host runs the entity's turn here, where it can meet the other player. */
    private static boolean meetsJoiner(Entity entity) {
        byte kind = kindOf(entity);
        if (kind == DOOR || kind == MOVER || kind == SPIKES) return true;
        return kind == TRIGGER && entity instanceof Trigger && ((Trigger) entity).triggerType != Trigger.TriggerType.USE;
    }

    private static boolean usable(Entity entity) {
        byte kind = kindOf(entity);
        return kind == DOOR || kind == BUTTON || kind == TRIGGER;
    }

    // Feature

    @Override
    void attach(Main main) {
        super.attach(main);
        updates = new Updates(main);
    }

    @Override
    void levelShared(Game game) {
        level = game.level;
        updates.clear();
        last.clear();
        moving.clear();
        shown.clear();
        heard.clear();
        asked.clear();
        buffered.clear();
        unbreaking.clear();
        quietened.clear();
        burning.clear();
        lastAt.clear();
        if (main.hosting()) {
            epoch = ++levelsShared;
            byte[] manifest = ids.numberAndDescribe(level, KIND, epoch);
            main.send(Link.FIX_MANIFEST, manifest);
            Main.log("fixtures: level " + epoch + " (" + level.levelName + ") has " + ids.size() + " numbered: " + census(ids)
                    + "; not numbered: " + unnumbered(level) + (main.peers().size() > 1 ? "; list sent to all " + main.peers().size() + " joiners" : ""));
        } else {
            ids.clear();
            epoch = 0;
            ready = false;
            awaitingManifest = true;
            allStates = 0;
            // Before the host's list arrives: nothing here may run on its own, not even for a frame.
            holdAll(level);
        }
        if (test != null) test.levelShared(game);
    }

    /**
     * Host: the level went to this player alone (they joined late, or their game asked for it again); the others
     * keep theirs, and the numbers stay as they are. They get the list of the numbers as they are now, alone, and
     * the whole state at once.
     */
    @Override
    void levelSentTo(Game game, Peer peer) {
        if (!main.hosting() || level == null || game.level != level) return;
        byte[] manifest = currentManifest();
        main.sendTo(peer, Link.FIX_MANIFEST, manifest);
        lastAt.remove(peer);
        burning.tellNow();
        updates.afresh(peer);
        urgent = true;
        Main.log("fixtures: level " + epoch + " (" + level.levelName + ") sent to " + peer + " alone; told them the " + ids.size()
                + " numbers as they are");
    }

    /**
     * Host: the manifest (as Ids writes it) of what the level holds now with the numbers it already has, in the
     * order the level is packed: what persists and is active, of a numbered kind. Anything not yet numbered is
     * left out: the next state numbers it and sends it to everyone whole.
     */
    private byte[] currentManifest() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(4096);
        DataOutputStream out = new DataOutputStream(bytes);
        int count = 0;
        try {
            Array<Entity>[] lists = Ids.lists(level);
            for (int tag = 0; tag < lists.length; tag++) {
                if (lists[tag] == null) continue;
                for (Entity entity : lists[tag]) {
                    if (!entity.persists || !entity.isActive || !KIND.is(entity)) continue;
                    int number = ids.of(entity);
                    if (number == 0) continue;
                    byte[] name = entity.getClass().getName().getBytes(UTF8);
                    out.writeInt(number);
                    out.writeByte(tag);
                    out.writeShort(name.length);
                    out.write(name);
                    out.writeFloat(entity.x);
                    out.writeFloat(entity.y);
                    out.writeFloat(entity.z);
                    count++;
                }
            }
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        ByteBuffer manifest = ByteBuffer.allocate(8 + bytes.size());
        manifest.putInt(epoch).putInt(count).put(bytes.toByteArray());
        return manifest.array();
    }

    /** A player went; the others play on. */
    @Override
    void left(Peer peer) {
        updates.left(peer);
        lastAt.remove(peer);
    }

    @Override
    void stopped() {
        // The joiner's copies are ordinary again, and run themselves from here on.
        for (Map.Entry<Entity, Integer> entry : buffered.entrySet()) {
            Entity entity = entry.getKey();
            int number = ids.of(entity);
            Shown s = number == 0 ? null : shown.get(number);
            setHp(entity, s != null && s.known ? s.hp : entry.getValue());
        }
        for (Map.Entry<Mover, Mover.MoverStartMode> entry : quietened.entrySet()) entry.getKey().moverMode = entry.getValue();
        for (Map.Entry<Breakable, Float> entry : unbreaking.entrySet()) entry.getKey().breakDelay = entry.getValue();
        burning.clear();
        buffered.clear();
        unbreaking.clear();
        quietened.clear();
        lastAt.clear();
        meeting.clear();
        ids.clear();
        updates.clear();
        last.clear();
        shown.clear();
        heard.clear();
        asked.clear();
        level = null;
        ready = false;
        awaitingManifest = false;
    }

    @Override
    void frame(Game game, boolean together) {
        if (level == null || game.level != level) return;
        if (main.hosting()) {
            if (together) meetJoiner(game);
            host(game);
            burning.host(game, level, epoch);
            if (test != null) test.hostFrame(game, together);
        } else {
            holdAll(level);
            // The test's key presses go in before this game's Use press is looked at.
            if (test != null) test.joinFrame(game, together);
            if (ready) {
                show(game);
                burning.show(game, level);
                catchUse(game);
            }
        }
    }

    // Host

    /**
     * The host's doors, movers, spikes and touch triggers take their turn here, before the game's loop,
     * with the level's spatial hash able to find every joiner standing in this level; the game's loop then
     * skips them. So a plate is held down, a floor gives way and spikes come up under any player.
     */
    private void meetJoiner(Game game) {
        Level level = game.level;
        if (!(level.spatialhash instanceof JoinerHash)) return;
        if (game.gameOver || (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame())) return;
        JoinerHash hash = (JoinerHash) level.spatialhash;
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.083f) * 60f * game.GetGameTimeScale();
        // Every joiner here and standing (one knocked down or out sets nothing off), each by their stand-in.
        meeting.clear();
        for (Peer peer : main.peers()) {
            if (!peer.here() || main.downed.down(peer)) {
                lastAt.remove(peer);
                continue;
            }
            RemotePlayer stand = main.monsters.remote(peer);
            if (stand == null) continue;
            // Proximity spikes look for something moving; the stand-in's speed is how far that player went.
            float vx = 0f, vy = 0f;
            float[] last = lastAt.get(peer);
            if (last == null) {
                last = new float[2];
                lastAt.put(peer, last);
            } else if (delta > 0f) {
                vx = (stand.x - last[0]) / delta;
                vy = (stand.y - last[1]) / delta;
                if (Math.abs(vx) > 0.2f || Math.abs(vy) > 0.2f) vx = vy = 0f;   // a jump, not a walk
            }
            last[0] = stand.x;
            last[1] = stand.y;
            stand.xa = vx;
            stand.ya = vy;
            meeting.add(stand);
        }
        if (meeting.size == 0) return;
        String[] turnWas = new String[meeting.size];
        for (int i = 0; i < meeting.size; i++) turnWas[i] = meeting.get(i).turnOf;
        try {
            for (Array<Entity> list : new Array[] {level.entities, level.non_collidable_entities}) {
                if (list == null) continue;
                finished.clear();
                for (int i = 0; i < list.size; i++) {
                    Entity entity = list.get(i);
                    if (!entity.isActive || entity.skipTick || !meetsJoiner(entity)) continue;
                    if (entity instanceof Mover) {
                        for (RemotePlayer stand : meeting) bumped((Mover) entity, level, stand);
                    }
                    entity.skipTick = true;
                    String what = entity instanceof Spikes ? "spikes" : entity instanceof Mover ? "a moving block" : Ids.describe(entity);
                    for (RemotePlayer stand : meeting) stand.turnOf = what;
                    hash.extras.clear();
                    hash.extras.addAll(meeting);
                    try {
                        entity.tick(level, delta);
                    } finally {
                        hash.extras.clear();
                    }
                    if (!entity.isActive) finished.add(entity);
                }
                // The game's loop would clear these away after their turn; it skips them this frame.
                for (Entity entity : finished) {
                    entity.onDispose();
                    list.removeValue(entity, true);
                }
                finished.clear();
            }
        } finally {
            hash.extras.clear();
            for (int i = 0; i < meeting.size; i++) {
                RemotePlayer stand = meeting.get(i);
                stand.xa = 0f;
                stand.ya = 0f;
                stand.turnOf = turnWas[i];
            }
        }
    }

    /** A mover that starts when walked into starts when a joiner stands on it or walks into it. */
    private static void bumped(Mover mover, Level level, RemotePlayer other) {
        if (mover.moverMode != Mover.MoverStartMode.ON_PLAYER_TOUCH && mover.moverMode != Mover.MoverStartMode.ON_ANY_TOUCH) return;
        Array<Entity> under = level.getEntitiesColliding(other.x, other.y, other.z - 0.06f, other);
        if (under.contains(mover, true) || against(mover, other)) mover.encroached((Player) other);
    }

    /** How high the game lets a player step up (Player.stepHeight, which is private). */
    private static final float STEP = 0.35f;
    /** How near its side a player stopped by a moving block ends up: they halt up to a frame's step short of it. */
    private static final float BESIDE = 0.05f;

    /**
     * Whether a player is up against the side of a moving block (the spider pit's pillar with the key on it). The game
     * tells a block so when the player's own step would go into it, and then they stop: where they stand never overlaps
     * it. One low enough to step up on is not told; the player goes on top, which is the other case.
     */
    private static boolean against(Mover mover, RemotePlayer other) {
        if (!mover.isSolid) return false;
        float top = mover.z + mover.collision.z;
        return other.z <= top - STEP && other.z + other.collision.z > mover.z
                && Math.abs(other.x - mover.x) < mover.collision.x + other.collision.x + BESIDE
                && Math.abs(other.y - mover.y) < mover.collision.y + other.collision.y + BESIDE;
    }

    private void host(Game game) {
        float delta = Gdx.graphics.getDeltaTime();
        clock += delta;
        if (!updates.begin(epoch, delta, urgent)) return;
        urgent = false;
        present.clear();
        Array<Entity>[] lists = Ids.lists(level);
        for (int tag = 0; tag < lists.length; tag++) {
            Array<Entity> list = lists[tag];
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity entity = list.get(i);
                if (!entity.isActive || !KIND.is(entity)) continue;
                int number = ids.of(entity);
                if (number == 0) {
                    number = ids.assign(entity);
                    spawn(number, entity, tag, "appeared");
                }
                present.add(number);
                int[] now = describe(entity);
                int[] before = last.get(number);
                if (Arrays.equals(now, before)) {
                    float[] from = moving.remove(number);
                    if (from != null && Math.abs(entity.x - from[0]) + Math.abs(entity.y - from[1]) + Math.abs(entity.z - from[2]) > 0.01f) {
                        Main.log("fixtures: " + name(entity) + " " + number + " moved from height " + round(from[2]) + " to "
                                + round(entity.z) + " at " + round(entity.x) + ", " + round(entity.y) + " in " + round(clock - from[3]) + "s");
                    }
                } else {
                    if (before != null) logChange(number, entity, before, now);
                    last.put(number, now);
                }
                if (updates.wants(number, entity.x, entity.y, entity.z)) updates.tell(number, now);
            }
        }

        IntArray numbers = ids.numbers().toArray();
        for (int i = 0; i < numbers.size; i++) {
            int number = numbers.get(i);
            if (present.contains(number)) continue;
            Entity gone = ids.forget(number);
            updates.gone(number);
            last.remove(number);
            byte how = broken(gone) ? BROKEN : REMOVED;
            ByteBuffer body = ByteBuffer.allocate(9);
            body.putInt(epoch).putInt(number).put(how);
            main.send(Link.FIX_GONE, body.array());
            Main.log("fixtures: " + name(gone) + " " + number + (how == BROKEN ? " broke" : " is gone") + " in the host's level");
        }

        updates.send(Link.FIX_STATE);
    }

    private static boolean broken(Entity entity) {
        if (entity instanceof Breakable) return ((Breakable) entity).hp <= 0;
        if (entity instanceof Door) return ((Door) entity).hp <= 0;
        return false;
    }

    /** What the joiner's game needs to show the entity as it is here. */
    private int[] describe(Entity entity) {
        byte kind = kindOf(entity);
        float x = 0f, y = 0f, z = 0f, rx = 0f, ry = 0f, rz = 0f, f1 = 0f;
        int i1 = 0, i2 = 0;
        byte flags = 0;
        switch (kind) {
            case DOOR: {
                Door door = (Door) entity;
                i1 = door.doorState == null ? 0 : door.doorState.ordinal();
                i2 = door.hp;
                f1 = Math.round(door.shakeTimer);
                if (door.isLocked) flags |= LOCKED;
                break;
            }
            case BREAKABLE: {
                Breakable breakable = (Breakable) entity;
                x = entity.x;
                y = entity.y;
                z = entity.z;
                i2 = breakable.hp;
                break;
            }
            case MOVER: {
                Vector3 rotation = entity.getRotation();
                x = entity.x;
                y = entity.y;
                z = entity.z;
                rx = rotation.x;
                ry = rotation.y;
                rz = rotation.z;
                break;
            }
            case BUTTON: {
                i1 = ordinal(get(buttonStatus(), entity));
                Object time = get(buttonTime(), entity);
                f1 = time instanceof Float ? (Float) time : 0f;
                break;
            }
            case TRIGGER: {
                i1 = ordinal(status(entity));
                if (entity instanceof ButtonDecal) i2 = ((ButtonDecal) entity).buttonState;
                break;
            }
            case SPIKES: {
                AnimationHelper animation = (AnimationHelper) get(spikesAnimation(), entity);
                f1 = animation == null ? -1f : animation.getAnimationPosition();
                if (animation != null && animation.isReversed()) flags |= REVERSED;
                if (entity.hidden) flags |= HIDDEN;
                break;
            }
            default:
                break;
        }
        int[] now = new int[FIELDS];
        now[WHAT] = kind;
        now[X] = Math.round(x * PLACES);
        now[Y] = Math.round(y * PLACES);
        now[Z] = Math.round(z * PLACES);
        now[RX] = Math.round(rx * TURNS);
        now[RY] = Math.round(ry * TURNS);
        now[RZ] = Math.round(rz * TURNS);
        now[I1] = i1;
        now[I2] = i2;
        now[F1] = Math.round(f1 * TIMES);
        now[FLAGS] = flags;
        return now;
    }

    /** For the logs: what changed, for the kinds whose changes mean something (not spikes going round). */
    private void logChange(int number, Entity entity, int[] before, int[] now) {
        int kind = now[WHAT], i1a = before[I1], i1b = now[I1], i2a = before[I2], i2b = now[I2];
        String what = null;
        if (kind == DOOR && i1a != i1b) {
            what = "now " + Door.DoorState.values()[i1b] + " (was " + Door.DoorState.values()[i1a] + ")";
        } else if (kind == DOOR && (before[FLAGS] & LOCKED) != (now[FLAGS] & LOCKED)) {
            what = (now[FLAGS] & LOCKED) != 0 ? "locked" : "unlocked";
        } else if ((kind == DOOR || kind == BREAKABLE) && i2a != i2b) {
            what = "health " + i2a + " to " + i2b;
        } else if ((kind == BUTTON || kind == TRIGGER) && i1a != i1b && i1b != WAITING) {
            what = "now " + Trigger.TriggerStatus.values()[i1b] + " (was " + Trigger.TriggerStatus.values()[i1a] + ")";
        } else if (kind == TRIGGER && i2a != i2b) {
            what = "button state " + i2a + " to " + i2b;
        } else if (kind == MOVER && !moving.containsKey(number)) {
            // Logged when it stops, if it went anywhere (a pressure plate under someone trembles in place).
            moving.put(number, new float[] {before[X] / PLACES, before[Y] / PLACES, before[Z] / PLACES, clock});
        }
        if (what != null) Main.log("fixtures: " + name(entity) + " " + number + " " + what);
    }

    /** Host: movers seen moving, for the logs: where from and when (a mover whose record stops changing has stopped). */
    private final IntMap<float[]> moving = new IntMap<float[]>();
    private float clock;

    /** Sends the whole entity, as a save would hold it, for the joiner to put in its level. */
    private void spawn(int number, Entity entity, int tag, String why) {
        byte[] whole = EntityBytes.write(entity);
        if (whole == null) return;
        ByteBuffer body = ByteBuffer.allocate(9 + whole.length);
        body.putInt(epoch).putInt(number).put((byte) tag).put(whole);
        main.send(Link.FIX_SPAWN, body.array());
        Main.log("fixtures: sent " + name(entity) + " " + number + " (" + why + ") at " + round(entity.x) + ", " + round(entity.y) + ", "
                + whole.length + " bytes");
    }

    /** Host: one joiner could not find a numbered entity, or asked for it: it goes to them alone. */
    private void resend(int number, String why, Peer to) {
        Entity entity = ids.get(number);
        int tag = entity == null || !entity.isActive ? -1 : Ids.listOf(level, entity);
        if (tag < 0) {
            Main.log("fixtures: " + to + " " + why + " " + number + ", which is gone here");
            ByteBuffer body = ByteBuffer.allocate(9);
            body.putInt(epoch).putInt(number).put(REMOVED);
            main.sendTo(to, Link.FIX_GONE, body.array());
            return;
        }
        byte[] whole = EntityBytes.write(entity);
        if (whole == null) return;
        ByteBuffer body = ByteBuffer.allocate(9 + whole.length);
        body.putInt(epoch).putInt(number).put((byte) tag).put(whole);
        main.sendTo(to, Link.FIX_SPAWN, body.array());
        Main.log("fixtures: sent " + name(entity) + " " + number + " (" + why + ") to " + to + " at " + round(entity.x) + ", " + round(entity.y)
                + ", " + whole.length + " bytes");
    }

    /** Host: a joiner pressed Use on a numbered entity. The game's own use, with a stand-in for them. */
    private void used(Game game, ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt(), keys = body.getInt();
        float projx = body.getFloat(), projy = body.getFloat();
        if (theirs != epoch || game.level != level) return;
        Entity entity = ids.get(number);
        if (entity == null || !entity.isActive || !usable(entity)) {
            Main.log("fixtures: " + from + " used " + number + ", which is not here to use");
            return;
        }
        RemotePlayer stand = user();
        stand.x = from.x();
        stand.y = from.y();
        stand.z = from.z();
        stand.keys = keys;
        // Whatever the game says about it ("locked", "unlocked") is the joiner's to see, not this player's.
        Array<String> said = new Array<String>(Game.message);
        float saidFor = Game.messageTimer, saidScale = Game.messageScale;
        String before = describeUse(entity);
        entity.use(stand, projx, projy);
        String after = describeUse(entity);
        String message = "";
        if (Game.messageTimer != saidFor || !sameLines(said, Game.message)) {
            StringBuilder text = new StringBuilder();
            for (String line : Game.message) text.append(text.length() == 0 ? "" : "\n").append(line);
            message = text.toString();
            Game.message.clear();
            Game.message.addAll(said);
            Game.messageTimer = saidFor;
            Game.messageScale = saidScale;
        }
        int keysTaken = Math.max(0, keys - stand.keys);
        usesDone++;
        urgent = true;
        byte[] text = message.getBytes(UTF8);
        ByteBuffer reply = ByteBuffer.allocate(14 + text.length);
        reply.putInt(epoch).putInt(number).putInt(keysTaken).putShort((short) text.length).put(text);
        main.sendTo(from, Link.FIX_USED, reply.array());
        Main.log("fixtures: used " + name(entity) + " " + number + " for " + from + " (" + before + " to " + after + ")"
                + (keysTaken > 0 ? ", taking " + keysTaken + " of their " + keys + " key(s)" : keys > 0 ? ", they carry " + keys + " key(s)" : "")
                + (message.isEmpty() ? "" : "; the game said \"" + message.replace('\n', ' ') + "\""));
    }

    private static String describeUse(Entity entity) {
        if (entity instanceof Door) {
            Door door = (Door) entity;
            return door.doorState + (door.isLocked ? ", locked" : "");
        }
        if (entity instanceof ButtonModel) {
            Object time = get(buttonTime(), entity);
            float pressed = time instanceof Float ? (Float) time : 0f;
            return get(buttonStatus(), entity) + (pressed > 0f ? ", pressed in " + round(pressed) : "")
                    + (Boolean.TRUE.equals(get(buttonAnimating(), entity)) ? ", going down" : "");
        }
        Object status = status(entity);
        return status == null ? "?" : status.toString();
    }

    private static boolean sameLines(Array<String> a, Array<String> b) {
        if (a.size != b.size) return false;
        for (int i = 0; i < a.size; i++) if (!a.get(i).equals(b.get(i))) return false;
        return true;
    }

    /** Host: a joiner's game hit a door or breakable; the host's takes the hit. */
    private void hit(Game game, ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt(), damage = body.getInt();
        float projx = body.getFloat(), projy = body.getFloat();
        if (theirs != epoch || game.level != level) return;
        Entity entity = ids.get(number);
        if (entity == null || !entity.isActive || (!(entity instanceof Breakable) && !(entity instanceof Door))) {
            Main.log("fixtures: " + from + " hit " + number + ", which is not here to hit");
            return;
        }
        int before = hp(entity);
        RemotePlayer stand = user();
        stand.x = from.x();
        stand.y = from.y();
        stand.z = from.z();
        entity.hit(projx, projy, damage, 0f, Weapon.DamageType.PHYSICAL, stand);
        // Whether the blow set the thing alight is the joiner's word (the toss is made once, in its game).
        int flames = Math.max(0, Math.min(3, body.get()));
        if (flames > 0 && entity.isActive) {
            burning.light(entity, flames, level);
            Main.log("fixtures: " + from + " set " + name(entity) + " " + number + " alight");
        }
        hitsDone++;
        urgent = true;
        Main.log("fixtures: " + from + " hit " + name(entity) + " " + number + " for " + damage + ": health " + before + " to " + hp(entity));
    }

    private RemotePlayer user() {
        if (user == null) user = new RemotePlayer();
        return user;
    }

    // Messages

    /**
     * Host: a joiner's report, question, Use or hit, answered to that joiner alone (what it changes goes to
     * everyone with the next state). Joiner: the host's word, taken from the host only.
     */
    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if ((type < Link.FIX_MANIFEST || type > Link.FIX_USED) && type != Link.FIX_FIRE) return false;
        if (from == null) return true;
        try {
            if (main.hosting()) {
                if (type == Link.FIX_REPORT) report(body, from);
                else if (type == Link.FIX_ASK) asked(body, from);
                else if (type == Link.FIX_USE) used(game, body, from);
                else if (type == Link.FIX_HIT) hit(game, body, from);
            } else if (!from.isHost()) {
                return true;
            } else if (type == Link.FIX_MANIFEST) {
                manifest(game, body);
            } else if (type == Link.FIX_SPAWN) {
                spawned(game, body);
            } else if (type == Link.FIX_GONE) {
                gone(game, body);
            } else if (type == Link.FIX_STATE) {
                state(game, body);
            } else if (type == Link.FIX_FIRE) {
                if (current(game, body.getInt())) burning.told(body, level);
            } else if (type == Link.FIX_USED) {
                usedHere(game, body);
            }
        } catch (RuntimeException bad) {
            Main.log("fixtures: a message of type " + type + " could not be read: " + bad);
        }
        return true;
    }

    private void report(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), listed = body.getInt(), matched = body.getInt(), outOfOrder = body.getInt(), extra = body.getInt();
        int missing = body.getInt();
        StringBuilder which = new StringBuilder();
        for (int i = 0; i < missing; i++) {
            int number = body.getInt();
            which.append(i == 0 ? " " : ", ").append(number);
            if (theirs == epoch) resend(number, "could not find", from);
        }
        Main.log("fixtures: " + from + " matched " + matched + " of " + listed + " in level " + theirs
                + (theirs == epoch ? "" : " (an old level; now " + epoch + ")") + "; " + outOfOrder + " out of order, "
                + missing + " missing" + which + ", " + extra + " extra of its own taken away");
    }

    private void asked(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt();
        if (theirs != epoch) return;
        if (number == 0) updates.afresh(from);
        else resend(number, "asked for", from);
    }

    /** Joiner: asks for one whole, or, with 0, for how they all are, said afresh. */
    private void ask(int number) {
        main.send(Link.FIX_ASK, ByteBuffer.allocate(8).putInt(epoch).putInt(number).array());
    }

    private boolean current(Game game, int theirs) {
        return ready && theirs == epoch && game.level == level;
    }

    /** Joiner: claims the host's numbers for what this game loaded with the level. */
    private void manifest(Game game, ByteBuffer body) {
        if (!awaitingManifest || game.level != level) {
            Main.log("fixtures: a list arrived for a level this game is not in; ignored");
            return;
        }
        Ids.Match match = ids.claim(level, KIND, body);
        epoch = match.epoch;
        for (Entity extra : match.extra) {
            unbuffer(extra);
            EntityBytes.remove(level, extra);
            Main.log("fixtures: took away " + name(extra) + " at " + round(extra.x) + ", " + round(extra.y) + ": not in the host's list");
        }
        for (IntMap.Entry<Entity> entry : ids.entries()) shown.put(entry.key, shownFor(entry.value));
        awaitingManifest = false;
        ready = true;

        ByteBuffer report = ByteBuffer.allocate(24 + 4 * match.missing.size);
        report.putInt(epoch).putInt(match.listed).putInt(match.matched).putInt(match.outOfOrder).putInt(match.extra.size).putInt(match.missing.size);
        for (int number : match.missing) report.putInt(number);
        main.send(Link.FIX_REPORT, report.array());
        Main.log("fixtures: level " + epoch + " (" + level.levelName + "): matched " + match.matched + " of " + match.listed
                + " of the host's, " + match.outOfOrder + " out of order, " + match.missing.size + " missing"
                + (match.missing.size == 0 ? "" : " " + match.missing) + ", " + match.extra.size + " extra taken away; numbered here: "
                + census(ids) + "; not numbered: " + unnumbered(level));
        if (test != null) test.claimed(game);
    }

    private Shown shownFor(Entity entity) {
        Shown s = new Shown(kindOf(entity));
        Integer base = buffered.get(entity);
        if (base != null) {
            s.hp = base;
            s.known = true;
        }
        s.x = entity.x;
        s.y = entity.y;
        s.z = entity.z;
        Vector3 rotation = entity.getRotation();
        s.rx = rotation.x;
        s.ry = rotation.y;
        s.rz = rotation.z;
        return s;
    }

    private void spawned(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt(), tag = body.get();
        if (!current(game, theirs)) return;
        byte[] whole = new byte[body.remaining()];
        body.get(whole);
        Entity entity = EntityBytes.read(whole);
        if (entity == null) return;
        Entity old = ids.forget(number);
        if (old != null) {
            unbuffer(old);
            EntityBytes.remove(level, old);
        }
        EntityBytes.place(level, entity, tag);
        burning.takeOff(entity);   // the host's list has what burns
        hold(entity);
        ids.bind(number, entity);
        asked.remove(number);
        shown.put(number, shownFor(entity));
        Main.log("fixtures: " + name(entity) + " " + number + " arrived from the host at " + round(entity.x) + ", " + round(entity.y)
                + (old != null ? " (in place of the copy here)" : ""));
    }

    private void gone(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt();
        byte how = body.get();
        if (!current(game, theirs)) return;
        Entity entity = ids.forget(number);
        shown.remove(number);
        if (entity == null) {
            Main.log("fixtures: " + number + " is gone on the host; this game did not have it");
            return;
        }
        unbuffer(entity);
        if (how == BROKEN) {
            // The game's own debris and sound; no loot and no trigger (those are the host's).
            Player me = game.player;
            float dx = entity.x - me.x, dy = entity.y - me.y;
            float length = Math.max(0.001f, (float) Math.hypot(dx, dy));
            Vector3 push = new Vector3(dx / length * 0.04f, dy / length * 0.04f, 0f);
            if (entity instanceof Breakable) ((Breakable) entity).gib(level, push);
            else if (entity instanceof Door) ((Door) entity).gib(level, push);
        }
        entity.isActive = false;
        EntityBytes.remove(level, entity);
        if (how == BROKEN && entity instanceof Breakable) leave((Breakable) entity, number);
        Main.log("fixtures: " + name(entity) + " " + number + (how == BROKEN ? " broke on the host; broken here too, with no loot of its own"
                : " is gone on the host; taken away here"));
    }

    /**
     * Joiner: what a broken thing leaves that nobody picks up and nothing runs, made here as the game made it in the
     * host's level: marks on the floor and areas that put an effect on whoever stands in them (the puddle of a
     * spider's egg). The copy holds the same things the host's did. Anything else it held (a monster, loot) is the
     * host's and comes from there. Where the game chose by chance among several, the choice is not known here, and
     * nothing is made.
     */
    private void leave(Breakable broken, int number) {
        if (broken.spawns == null || broken.spawns.size != 1) return;
        Array<Entity> left = new Array<Entity>();
        leavings(broken.spawns.get(0), 0f, 0f, 0f, left, 0);
        for (int i = 0; i < left.size; i++) {
            Entity entity = left.get(i);
            entity.x += broken.x;
            entity.y += broken.y;
            entity.z += broken.z;
            level.addEntity(entity);
            entity.updateDrawable();
            Main.log("fixtures: breakable " + number + " left a " + entity.getClass().getSimpleName() + " here, as on the host");
        }
    }

    /** The marks and areas in this thing (a group or a named one of the game's holds others), each a copy at its place in it. */
    private static void leavings(Entity entity, float x, float y, float z, Array<Entity> into, int deep) {
        if (entity == null || deep > 8 || entity.spawnChance < 1f) return;
        // A broken thing puts what it held exactly where it stood, whatever place that had of its own.
        if (deep > 0) {
            x += entity.x;
            y += entity.y;
            z += entity.z;
        }
        if (entity instanceof Prefab) {
            Prefab prefab = (Prefab) entity;
            if (prefab.name == null || prefab.name.isEmpty() || prefab.name.contains(",")) return;   // one of several, by chance
            leavings(EntityManager.instance.getEntity(prefab.category, prefab.name), x, y, z, into, deep + 1);
        } else if (entity instanceof Group) {
            Array<Entity> held = ((Group) entity).entities;
            for (int i = 0; i < held.size; i++) leavings(held.get(i), x, y, z, into, deep + 1);
        } else if (entity instanceof ProjectedDecal || entity instanceof StatusEffectArea) {
            Entity copy = EntityManager.instance.Copy(entity);
            copy.x = x;
            copy.y = y;
            copy.z = z;
            into.add(copy);
        }
    }

    private void usedHere(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt(), keysTaken = body.getInt();
        byte[] text = new byte[Math.min(body.getShort() & 0xffff, body.remaining())];
        body.get(text);
        String message = new String(text, UTF8);
        if (theirs != epoch) return;
        Player me = game.player;
        if (keysTaken > 0) me.keys = Math.max(0, me.keys - keysTaken);
        if (!message.isEmpty()) Game.ShowMessage(message, 3f, 1f);
        Main.log("fixtures: the host used " + name(ids.get(number)) + " " + number + " for this player"
                + (keysTaken > 0 ? "; it took " + keysTaken + " key(s), " + me.keys + " left" : "")
                + (message.isEmpty() ? "" : "; the game said \"" + message.replace('\n', ' ') + "\""));
    }

    private void state(Game game, ByteBuffer body) {
        if (!ready || game.level != level) return;
        boolean taken = heard.read(body, epoch);
        if (heard.lost()) {
            Main.log("fixtures: a message on how they stand was missed; asked the host to say it all afresh");
            ask(0);
        }
        if (!taken) return;
        boolean all = heard.list;
        int count = heard.count;
        IntSet listed = all ? new IntSet(count) : null;
        int mismatches = 0;
        StringBuilder off = new StringBuilder();
        for (int i = 0; i < count; i++) {
            int number = heard.numbers[i];
            int[] now = heard.records[i];
            int kind = now[WHAT];
            if (listed != null) listed.add(number);
            Entity entity = ids.get(number);
            Shown s = shown.get(number);
            if (entity == null || s == null || s.kind != kind) {
                if (asked.add(number)) {
                    check.unknown++;
                    ask(number);
                    Main.log("fixtures: the host has a " + KIND_NAMES[kind < KIND_NAMES.length && kind >= 0 ? kind : 0] + " " + number
                            + " this game does not; asked for it");
                }
                continue;
            }
            if (all) {
                // A hit here not yet passed on is not a disagreement: pass it on first.
                if (kind == DOOR || kind == BREAKABLE) settle(number, entity, s);
                // Before taking the new word: does this game show what the host last said?
                String wrong = disagreement(entity, s);
                if (wrong != null) {
                    mismatches++;
                    if (off.length() < 600) off.append("; ").append(name(entity)).append(' ').append(number).append(' ').append(wrong);
                }
            }
            apply(number, entity, s, now);
        }
        if (!all) return;
        check.states++;
        IntArray mine = ids.numbers().toArray();
        for (int i = 0; i < mine.size; i++) {
            int number = mine.get(i);
            if (!listed.contains(number)) {
                check.stale++;
                Entity entity = ids.forget(number);
                shown.remove(number);
                if (entity != null) {
                    unbuffer(entity);
                    EntityBytes.remove(level, entity);
                }
                Main.log("fixtures: took away " + name(entity) + " " + number + " (not in the host's full list)");
            }
        }
        check.mismatches += mismatches;
        check.worstMismatches = Math.max(check.worstMismatches, mismatches);
        allStates++;
        boolean say = FixturesTest.ON || allStates % 6 == 1 || mismatches > 0;
        if (say) {
            Main.log("fixtures check: level " + epoch + ", host lists " + count + ", this game has " + ids.size() + " (" + census(ids) + "); "
                    + mismatches + " showing something else now" + off + "; over the run " + check.states + " full lists, "
                    + check.mismatches + " disagreements, " + check.unknown + " unknown, " + check.stale + " stale, uses sent " + usesSent
                    + ", hits sent " + hitsSent);
        }
    }

    /** Joiner: whether the entity here shows what the host last said; null when it does. */
    private static String disagreement(Entity entity, Shown s) {
        if (!s.placed) return null;
        switch (s.kind) {
            case DOOR: {
                Door door = (Door) entity;
                Door.DoorState want = Door.DoorState.values()[s.i1];
                boolean wantOpen = want == Door.DoorState.OPEN || want == Door.DoorState.OPENING;
                boolean open = door.doorState == Door.DoorState.OPEN || door.doorState == Door.DoorState.OPENING;
                if (wantOpen != open) return "is " + door.doorState + ", host " + want;
                if (door.isLocked != ((s.flags & LOCKED) != 0)) return door.isLocked ? "is locked, host unlocked" : "is unlocked, host locked";
                if (door.hp != s.hp + BUFFER && door.breakable) return "health " + (door.hp - BUFFER) + ", host " + s.hp;
                return null;
            }
            case BREAKABLE: {
                Breakable breakable = (Breakable) entity;
                if (breakable.hp != s.hp + BUFFER && breakable.canBreak) return "health " + (breakable.hp - BUFFER) + ", host " + s.hp;
                return null;
            }
            case MOVER: {
                float d = Math.abs(entity.x - s.x) + Math.abs(entity.y - s.y) + Math.abs(entity.z - s.z);
                return d > 0.05f ? "at " + round(entity.x) + ", " + round(entity.y) + ", " + round(entity.z) + ", host " + round(s.x) + ", "
                        + round(s.y) + ", " + round(s.z) : null;
            }
            case TRIGGER: {
                Object status = status(entity);
                return status != null && ordinal(status) != s.i1 ? "is " + status + ", host " + Trigger.TriggerStatus.values()[s.i1] : null;
            }
            default:
                return null;
        }
    }

    /** Joiner: shows what the host said. */
    private void apply(int number, Entity entity, Shown s, int[] now) {
        float x = now[X] / PLACES, y = now[Y] / PLACES, z = now[Z] / PLACES, f1 = now[F1] / TIMES;
        int i1 = now[I1], i2 = now[I2];
        byte flags = (byte) now[FLAGS];
        switch (s.kind) {
            case DOOR: {
                Door door = (Door) entity;
                settle(number, entity, s);
                Door.DoorState want = Door.DoorState.values()[i1];
                boolean wantOpen = want == Door.DoorState.OPEN || want == Door.DoorState.OPENING;
                boolean open = door.doorState == Door.DoorState.OPEN || door.doorState == Door.DoorState.OPENING;
                if (want == Door.DoorState.STUCK) {
                    door.doorState = Door.DoorState.STUCK;
                } else if (wantOpen && !open) {
                    door.doOpen(false);   // swings and sounds here; fires nothing
                    Main.log("fixtures: door " + number + " is " + want + " on the host; opening here");
                } else if (!wantOpen && open) {
                    door.doClose(false);
                    Main.log("fixtures: door " + number + " is " + want + " on the host; closing here");
                } else if (want == Door.DoorState.CLOSED && door.doorState == Door.DoorState.STUCK) {
                    door.doorState = Door.DoorState.CLOSED;
                }
                door.isLocked = (flags & LOCKED) != 0;
                if (f1 > door.shakeTimer + 1f) door.shakeTimer = f1;
                setHostHp(entity, s, i2);
                break;
            }
            case BREAKABLE: {
                Breakable breakable = (Breakable) entity;
                settle(number, entity, s);
                if (s.known && i2 < s.hp) breakable.shakeTimer = 50f;   // hit on the host: it shakes here too
                setHostHp(entity, s, i2);
                if (Float.isNaN(s.lastX)) {
                    s.lastX = x;
                    s.lastY = y;
                    s.lastZ = z;
                } else if (Math.abs(x - s.lastX) + Math.abs(y - s.lastY) + Math.abs(z - s.lastZ) > 0.001f) {
                    // It moved on the host (pushed, fell): it moves here.
                    breakable.x = x;
                    breakable.y = y;
                    breakable.z = z;
                    breakable.xa = breakable.ya = breakable.za = 0f;
                    s.lastX = x;
                    s.lastY = y;
                    s.lastZ = z;
                    breakable.updateDrawable();
                }
                break;
            }
            case MOVER:
                s.x = x;
                s.y = y;
                s.z = z;
                s.rx = now[RX] / TURNS;
                s.ry = now[RY] / TURNS;
                s.rz = now[RZ] / TURNS;
                break;
            case BUTTON:
                set(buttonStatus(), entity, Trigger.TriggerStatus.values()[i1]);
                set(buttonTime(), entity, f1);
                entity.updateDrawable();
                break;
            case TRIGGER:
                setStatus(entity, Trigger.TriggerStatus.values()[i1]);
                if (entity instanceof ButtonDecal && ((ButtonDecal) entity).buttonState != i2) {
                    ((ButtonDecal) entity).buttonState = i2;
                    entity.updateDrawable();
                }
                break;
            case SPIKES:
                showSpikes((Spikes) entity, f1, flags);
                break;
            default:
                break;
        }
        s.i1 = i1;
        s.i2 = i2;
        s.f1 = f1;
        s.flags = flags;
        s.placed = true;
    }

    private void setHostHp(Entity entity, Shown s, int hostHp) {
        s.hp = hostHp;
        s.known = true;
        setHp(entity, hostHp + BUFFER);
        if (!buffered.containsKey(entity)) buffered.put(entity, hostHp);
    }

    /**
     * Joiner: a door or breakable here that has less than the host's health plus BUFFER was hit in this
     * game. The hit is the host's to take; the copy here goes back to the host's health plus BUFFER.
     */
    private void settle(int number, Entity entity, Shown s) {
        if (!s.known || !buffered.containsKey(entity)) return;
        int expected = s.hp + BUFFER;
        int now = hp(entity);
        int flames = burning.takeOff(entity);
        if (now < expected || flames > 0) {
            int damage = Math.max(0, expected - now);
            Player me = Game.instance.player;
            float dx = entity.x - me.x, dy = entity.y - me.y;
            float length = Math.max(0.001f, (float) Math.hypot(dx, dy));
            ByteBuffer body = ByteBuffer.allocate(21);
            body.putInt(epoch).putInt(number).putInt(damage).putFloat(dx / length).putFloat(dy / length).put((byte) Math.min(3, flames));
            main.send(Link.FIX_HIT, body.array());
            hitsSent++;
            Main.log("fixtures: hit " + name(entity) + " " + number + " for " + damage + " here" + (flames > 0 ? " and set it alight" : "") + "; sent to the host (its health there " + s.hp + ")");
        }
        if (now != expected) setHp(entity, expected);
    }

    private static void showSpikes(Spikes spikes, float position, byte flags) {
        Field field = spikesAnimation();
        if (field == null) return;
        AnimationHelper animation = (AnimationHelper) get(field, spikes);
        if (position < 0f) return;
        if (animation == null) {
            // As Spikes.tick makes it.
            animation = new AnimationHelper(new Vector3(), new Vector3(), new Vector3(0f, 0f, 0.5f), new Vector3(), 10f);
            animation.setAnimationPosition(0f);
            animation.reverse();
            set(field, spikes, animation);
        }
        if (animation.isReversed() != ((flags & REVERSED) != 0)) animation.reverse();
        animation.setAnimationPosition(position);
        animation.tickAnimation(0f);
        spikes.hidden = (flags & HIDDEN) != 0;
        spikes.updateDrawable();
    }

    // Joiner, every frame

    /** Nothing here runs on its own that could disagree with the host. */
    private void holdAll(Level level) {
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) hold(list.get(i));
        }
    }

    private void hold(Entity entity) {
        if (heldOnJoiner(entity)) entity.skipTick = true;
        if (entity instanceof Mover) quieten((Mover) entity);
        if ((entity instanceof Door || entity instanceof Breakable) && !buffered.containsKey(entity) && entity.isActive) {
            buffered.put(entity, hp(entity));
            setHp(entity, hp(entity) + BUFFER);
        }
        if (entity instanceof Breakable && entity.isActive && !unbreaking.containsKey(entity)) {
            Breakable breakable = (Breakable) entity;
            unbreaking.put(breakable, breakable.breakDelay);
            breakable.breakDelay = Float.MAX_VALUE;
        }
    }

    /**
     * A mover that starts when walked into would, here, start itself and fire what it triggers at its
     * start (Mover.encroached, from the player's own movement). Here it only starts when the host's does.
     */
    private void quieten(Mover mover) {
        if (quietened.containsKey(mover)) return;
        if (mover.moverMode != Mover.MoverStartMode.ON_PLAYER_TOUCH && mover.moverMode != Mover.MoverStartMode.ON_ANY_TOUCH) return;
        if (mover.triggersIdAtStart == null || mover.triggersIdAtStart.trim().isEmpty()) return;
        quietened.put(mover, mover.moverMode);
        mover.moverMode = Mover.MoverStartMode.ON_TRIGGER;
    }

    private void unbuffer(Entity entity) {
        buffered.remove(entity);
        if (entity instanceof Breakable) unbreaking.remove(entity);
        if (entity instanceof Mover) quietened.remove(entity);
    }

    private void show(Game game) {
        float delta = Gdx.graphics.getDeltaTime();
        float ease = Math.min(1f, delta * 20f);
        Player me = game.player;
        for (IntMap.Entry<Shown> entry : shown.entries()) {
            Entity entity = ids.get(entry.key);
            if (entity == null) continue;
            Shown s = entry.value;
            if (s.kind == DOOR || s.kind == BREAKABLE) {
                settle(entry.key, entity, s);
            } else if (s.kind == MOVER && s.placed) {
                float dx = s.x - entity.x, dy = s.y - entity.y, dz = s.z - entity.z;
                if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 0.0001f && entity.getRotation().epsilonEquals(s.rx, s.ry, s.rz, 0.01f)) continue;
                float k = dx * dx + dy * dy + dz * dz > 9f ? 1f : ease;
                carry(me, entity, dx * k, dy * k, dz * k);
                entity.x += dx * k;
                entity.y += dy * k;
                entity.z += dz * k;
                Vector3 rotation = entity.getRotation();
                entity.setRotation(rotation.x + (s.rx - rotation.x) * k, rotation.y + (s.ry - rotation.y) * k, rotation.z + (s.rz - rotation.z) * k);
                entity.updateDrawable();
                float off = Math.abs(entity.x - s.x) + Math.abs(entity.y - s.y) + Math.abs(entity.z - s.z);
                check.worstMover = Math.max(check.worstMover, off);
            }
        }
        pruneClock += delta;
        if (pruneClock < PRUNE_EVERY) return;
        pruneClock = 0f;
        Array<Entity> strays = null;
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity entity = list.get(i);
                if (entity.isActive && KIND.is(entity) && ids.of(entity) == 0) {
                    if (strays == null) strays = new Array<Entity>();
                    strays.add(entity);
                }
            }
        }
        if (strays == null) return;
        for (Entity stray : strays) {
            unbuffer(stray);
            EntityBytes.remove(level, stray);
            Main.log("fixtures: took away " + name(stray) + " at " + round(stray.x) + ", " + round(stray.y) + ", which this game made itself");
        }
    }

    /** A mover moved from the host's word carries this player if they stand on it, or pushes them. */
    private static void carry(Player me, Entity mover, float dx, float dy, float dz) {
        boolean over = Math.abs(me.x - mover.x) < me.collision.x + mover.collision.x && Math.abs(me.y - mover.y) < me.collision.y + mover.collision.y;
        if (!over) return;
        float top = mover.z + mover.collision.z;
        boolean standing = Math.abs(me.z - top) < 0.08f;
        boolean inside = me.z > mover.z + dz - me.collision.z && me.z < top + dz;
        if (!standing && !inside) return;
        me.x += dx;
        me.y += dy;
        if (standing || dz > 0f) me.z += dz;
    }

    /** A Use press here on a numbered door, button or trigger is the host's to carry out. */
    private void catchUse(Game game) {
        if (main.downed.meDown() || main.downed.reviveInReach() || !Use.pressed(game)) return;
        Entity centered = Use.picked(game);
        if (centered == null || !usable(centered)) return;
        if (main.stairs.opens(centered) != null) return;   // a button that opens stairs is the stairs rule's (PartyStairs)
        int number = ids.of(centered);
        if (number == 0) return;
        Use.consume(game);
        Player me = game.player;
        float projx = (float) Math.sin(me.rot), projy = (float) Math.cos(me.rot);
        ByteBuffer body = ByteBuffer.allocate(20);
        body.putInt(epoch).putInt(number).putInt(me.keys).putFloat(projx).putFloat(projy);
        main.send(Link.FIX_USE, body.array());
        lastUsed = centered;
        usesSent++;
        Main.log("fixtures: Use on " + name(centered) + " " + number + " (" + describeUse(centered) + " here); sent to the host"
                + (me.keys > 0 ? " with " + me.keys + " key(s)" : ""));
    }

    // For the test helper

    Level level() {
        return level;
    }

    boolean ready() {
        return ready || main.hosting();
    }

    // Helpers

    static String name(Entity entity) {
        if (entity == null) return "nothing";
        byte kind = kindOf(entity);
        String simple = entity.getClass().getSimpleName();
        if (kind == DOOR || kind == BREAKABLE || kind == MOVER || kind == SPIKES) return KIND_NAMES[kind];
        return simple;
    }

    /** "12 doors, 30 breakables, ..." */
    static String census(Ids ids) {
        Map<String, Integer> counts = new TreeMap<String, Integer>();
        for (IntMap.Entry<Entity> entry : ids.entries()) {
            String key = entry.value.getClass().getSimpleName();
            Integer n = counts.get(key);
            counts.put(key, n == null ? 1 : n + 1);
        }
        return counts.toString();
    }

    /** What of the level's moving parts is left to each game: personal triggers, traps, warps. */
    private static String unnumbered(Level level) {
        Map<String, Integer> counts = new TreeMap<String, Integer>();
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (!entity.isActive || KIND.is(entity)) continue;
                if (!(entity instanceof Trigger) && !(entity instanceof Trap)) continue;
                String key = entity.getClass().getSimpleName();
                Integer n = counts.get(key);
                counts.put(key, n == null ? 1 : n + 1);
            }
        }
        return counts.toString();
    }

    static int hp(Entity entity) {
        if (entity instanceof Breakable) return ((Breakable) entity).hp;
        if (entity instanceof Door) return ((Door) entity).hp;
        return 0;
    }

    /** The count of levels shared this numbering belongs to (the host's; the joiner's once the list has come). */
    int epoch() {
        return epoch;
    }

    private static void setHp(Entity entity, int hp) {
        if (entity instanceof Breakable) ((Breakable) entity).hp = hp;
        else if (entity instanceof Door) ((Door) entity).hp = hp;
    }

    private static Object status(Entity entity) {
        if (entity instanceof Trigger) return ((Trigger) entity).getTriggerStatus();
        if (entity instanceof BasicTrigger) return get(basicStatus(), entity);
        return null;
    }

    private static void setStatus(Entity entity, Trigger.TriggerStatus status) {
        if (entity instanceof Trigger) set(triggerStatus(), entity, status);
        else if (entity instanceof BasicTrigger) set(basicStatus(), entity, status);
    }

    private static int ordinal(Object status) {
        return status instanceof Enum ? ((Enum<?>) status).ordinal() : 0;
    }

    private static Field triggerStatus() {
        if (triggerStatus == null) triggerStatus = field(Trigger.class, "triggerStatus");
        return triggerStatus;
    }

    private static Field basicStatus() {
        if (basicStatus == null) basicStatus = field(BasicTrigger.class, "triggerStatus");
        return basicStatus;
    }

    private static Field buttonStatus() {
        if (buttonStatus == null) buttonStatus = field(ButtonModel.class, "triggerStatus");
        return buttonStatus;
    }

    private static Field buttonTime() {
        if (buttonTime == null) buttonTime = field(ButtonModel.class, "animationTime");
        return buttonTime;
    }

    private static Field buttonAnimating() {
        if (buttonAnimating == null) buttonAnimating = field(ButtonModel.class, "animating");
        return buttonAnimating;
    }

    private static Field spikesAnimation() {
        if (spikesAnimation == null) spikesAnimation = field(Spikes.class, "animation");
        return spikesAnimation;
    }

    private static Field field(Class<?> type, String name) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (Throwable missing) {
            Main.log("fixtures: no field " + name + " in " + type.getSimpleName() + ": " + missing);
            return null;
        }
    }

    private static Object get(Field field, Object from) {
        if (field == null) return null;
        try {
            return field.get(from);
        } catch (Throwable hidden) {
            return null;
        }
    }

    private static void set(Field field, Object on, Object value) {
        if (field == null) return;
        try {
            field.set(on, value);
        } catch (Throwable hidden) {
            // left as it is
        }
    }

    /** A String field of the entity's class or a superclass, or null when it has none. */
    private static String stringField(Object on, String name) {
        for (Class<?> type = on.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(on);
                return value instanceof String ? (String) value : null;
            } catch (NoSuchFieldException next) {
                // try the superclass
            } catch (Throwable hidden) {
                return null;
            }
        }
        return null;
    }

    static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
