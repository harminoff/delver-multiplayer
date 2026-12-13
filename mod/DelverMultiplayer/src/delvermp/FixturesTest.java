package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.DynamicLight;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Mover;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Sword;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.entities.triggers.ButtonModel;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * Test-only behaviour for Fixtures, for games with nobody at the keyboard. Off unless DELVERMP_TEST names
 * these options (times are seconds since both players were first in the first dungeon level):
 *
 *   opendoor=T[:T]  at each time, stand in front of this game's door and press Use (a real key event,
 *                   so the joiner's press has to be caught and sent to the host). The host's door is the
 *                   first closed, unlocked door (by number) with room on both sides; the joiner's the second.
 *   watchdoor=T     joiner: at T, stand a tile and a half from the far side of the host's door, facing
 *                   it, for eight seconds (for shot=DIR pictures)
 *   gate            host: in the first dungeon level, put a button (ButtonModel) and the gate it raises
 *                   (a Mover) in the test's flat run, four and five tiles along from where the host stands;
 *                   the button and gate get sounds of the game's (so Echoes has some to play), and in each game a
 *                   light (DynamicLight, not saved) above the gate is linked to the button, as a level's can be,
 *                   and a second, higher one to the gate itself (switched each time the gate stops)
 *   press=T[:T]     at each time, stand in front of the button and press Use (the level's own button if
 *                   it has one and there is no test gate)
 *   smash=T[:T]     at each time, stand at this game's crate (host: the first breakable by number with
 *                   room beside it; joiner: the second) and swing at it (holding the attack key) until it
 *                   breaks, five swings at most; then, if it still stands, hit it directly
 *   lock            host: when the clock starts, lock the joiner's door (one that takes a key)
 *   key=T           at T, give this player a key (as a key found in a level would)
 *   plate=T         at T, stand on the level's first pressure plate (a touch-started Mover that springs back) for
 *                   five seconds
 *   fixlog          every two seconds, log the doors, button, gate and crates the test watches (on with
 *                   any of the above)
 */
final class FixturesTest {
    static final boolean ON = System.getenv("DELVERMP_TEST") != null;
    private static final String GATE_ID = "delvermp-test-gate", LAMP_ID = "delvermp-test-lamp";

    private final Fixtures fixtures;
    private final float[] openAt = times("opendoor"), pressAt = times("press"), smashAt = times("smash");
    private final float trapAt = time("plate"), keyAt = time("key");
    private final boolean lock = Dev.has("lock");
    private boolean keyed, locked;
    private final float watchAt = time("watchdoor");
    private final boolean gate = Dev.has("gate");
    private final boolean on = Dev.has("fixlog") || lock || keyAt >= 0f || trapAt >= 0f || openAt.length > 0 || pressAt.length > 0 || smashAt.length > 0 || watchAt >= 0f || gate;

    private Level level;
    private int dungeons;
    private float clock = -1f, logClock;
    private int opened, pressed, smashed;
    private boolean watched, placed, trapped;
    private float trapUntil = -1f;
    private int plate;
    private float watchUntil = -1f;

    /**
     * The numbers of the doors and crates both games chose, in the order both computed them: one each for every
     * player by slot (the host's is 0, the first joiner's 1, ...), and the host's and first joiner's by name.
     */
    private int hostDoor, joinDoor, hostCrate, joinCrate, button, gateMover;
    private final int[] doorOf = new int[Session.MAX_PLAYERS], crateOf = new int[Session.MAX_PLAYERS];

    /** What the player is standing at, waiting for the camera before acting; and how. */
    private Entity target;
    private String action;
    private int frames, swings, targetNumber;
    private boolean holding;

    FixturesTest(Fixtures fixtures) {
        this.fixtures = fixtures;
    }

    private Main main() {
        return fixtures.main;
    }

    // Choosing, the same way in both games once the numbers are known

    void levelShared(Game game) {
        level = game.level;
        clock = -1f;
        opened = pressed = smashed = 0;
        watched = false;
        watchUntil = -1f;
        trapped = false;
        trapUntil = -1f;
        keyed = false;
        locked = false;
        target = null;
        hostDoor = joinDoor = hostCrate = joinCrate = button = gateMover = plate = 0;
        java.util.Arrays.fill(doorOf, 0);
        java.util.Arrays.fill(crateOf, 0);
        if (inDungeon(level)) dungeons++;
        if (main().hosting()) {
            choose(game);
            if (gate && !placed && inDungeon(level) && dungeons == 1) placeGate(game);
        }
    }

    /** Joiner: the host's numbers are known. */
    void claimed(Game game) {
        choose(game);
    }

    private void choose(Game game) {
        if (!on) return;
        int[] doors = doorOf, crates = crateOf;
        java.util.Arrays.fill(doors, 0);
        java.util.Arrays.fill(crates, 0);
        int doorCount = 0, crateCount = 0;
        int[] keys = sortedNumbers();
        for (int number : keys) {
            Entity entity = fixtures.ids.get(number);
            if (entity instanceof Door && doorCount < doors.length && goodDoor(game.level, (Door) entity)) doors[doorCount++] = number;
            if (entity instanceof Breakable && crateCount < crates.length && crateSpot(game.level, entity, shownHp(entity)) != null
                    && farFromAll(entity, crates, crateCount)) crates[crateCount++] = number;
            if (entity instanceof ButtonModel && button == 0) button = number;
            if (entity instanceof Mover && plate == 0 && ((Mover) entity).moverEndMode == Mover.MoverEndMode.PRESSURE
                    && (((Mover) entity).moverMode == Mover.MoverStartMode.ON_ANY_TOUCH
                    || ((Mover) entity).moverMode == Mover.MoverStartMode.ON_PLAYER_TOUCH)) plate = number;
        }
        hostDoor = doors[0];
        joinDoor = doors[1];
        hostCrate = crates[0];
        joinCrate = crates[1];
        int doorsAll = 0, cratesAll = 0, movers = 0;
        for (int number : keys) {
            Entity entity = fixtures.ids.get(number);
            if (entity instanceof Door) doorsAll++;
            if (entity instanceof Breakable) cratesAll++;
            if (entity instanceof Mover) movers++;
        }
        Main.log("fixtures test: in " + game.level.levelName + " " + doorsAll + " doors, " + cratesAll + " breakables, " + movers + " movers"
                + "; host's door " + say(hostDoor) + ", joiner's door " + say(joinDoor) + "; host's crate " + say(hostCrate)
                + ", joiner's crate " + say(joinCrate) + more(doors, "door") + more(crates, "crate") + "; the level's own button " + say(button)
                + "; pressure plate " + say(plate) + "; this game is player " + main().mySlot());
    }

    /** For the log: the doors or crates of players 2 and up, when there are any. */
    private String more(int[] numbers, String what) {
        StringBuilder out = new StringBuilder();
        for (int slot = 2; slot < numbers.length; slot++) {
            if (numbers[slot] != 0) out.append("; player ").append(slot).append("'s ").append(what).append(' ').append(say(numbers[slot]));
        }
        return out.toString();
    }

    /** This game's own door and crate: the host's, the first joiner's, or by this game's slot. */
    private int mine(int[] numbers) {
        int slot = main().mySlot();
        return slot >= 0 && slot < numbers.length ? numbers[slot] : 0;
    }

    private boolean farFromAll(Entity entity, int[] chosen, int count) {
        for (int i = 0; i < count; i++) {
            if (!far(entity, fixtures.ids.get(chosen[i]))) return false;
        }
        return true;
    }

    private int[] sortedNumbers() {
        int[] keys = fixtures.ids.numbers().toArray().toArray();
        java.util.Arrays.sort(keys);
        return keys;
    }

    private String say(int number) {
        Entity entity = number == 0 ? null : fixtures.ids.get(number);
        if (entity == null) return "none";
        return number + " (" + Fixtures.name(entity) + " at " + Fixtures.round(entity.x) + ", " + Fixtures.round(entity.y) + ")";
    }

    /** Far enough apart that the two players do not stand in each other's way. */
    private static boolean far(Entity a, Entity b) {
        return Math.abs(a.x - b.x) + Math.abs(a.y - b.y) > 3f;
    }

    /** A closed, unlocked, ordinary door with somewhere to stand on both sides of it. */
    private static boolean goodDoor(Level level, Door door) {
        return door.doorState == Door.DoorState.CLOSED && !door.isLocked && door.doorType == Door.DoorType.NORMAL
                && doorSpot(level, door, 0.6f, 1) != null && doorSpot(level, door, -1.5f, 1) != null;
    }

    /** Where to stand, "far" along the door's thin side (negative: the other side); null when not free. */
    private static float[] doorSpot(Level level, Door door, float far, int unused) {
        boolean alongX = door.collision.x < door.collision.y;
        float x = door.x + (alongX ? far : 0f), y = door.y + (alongX ? 0f : far);
        return free(level, x, y, door.z - 0.5f) ? new float[] {x, y} : null;
    }

    /** Somewhere free beside a breakable, on the floor it stands on. */
    private static float[] crateSpot(Level level, Entity crate, int hp) {
        Breakable breakable = (Breakable) crate;
        if (!breakable.canBreak || breakable.breaksWhenSteppedOn || !breakable.isSolid || hp < 1 || hp > 20
                || crate.collision.x > 0.5f || crate.collision.y > 0.5f || !crate.isActive) return null;
        Tile under = level.getTile((int) crate.x, (int) crate.y);
        if (under == null) return null;
        float floor = under.floorHeight;
        float far = Math.max(crate.collision.x, crate.collision.y) + 0.42f;
        float[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (float[] way : ways) {
            float x = crate.x + way[0] * far, y = crate.y + way[1] * far;
            if (free(level, x, y, floor)) return new float[] {x, y};
        }
        return null;
    }

    private static boolean free(Level level, float x, float y, float floor) {
        Tile tile = level.getTile((int) Math.floor(x), (int) Math.floor(y));
        if (tile == null || !tile.IsFree() || tile.isWater() || Math.abs(tile.floorHeight - floor) > 0.3f || tile.ceilHeight - tile.floorHeight < 1f) return false;
        // Only what both games have alike can be in the way: the players and monsters stand elsewhere in each.
        Entity there = level.checkEntityCollision(x, y, tile.floorHeight + 0.5f, 0.22f);
        return there == null || (there.isDynamic && !Fixtures.KIND.is(there));
    }

    /** Host: a button and the gate it raises, in the flat run the test helper stood this player at. */
    private void placeGate(Game game) {
        placed = true;
        Level level = game.level;
        Player me = game.player;
        int x0 = (int) me.x, y0 = (int) me.y;
        Tile tile = level.getTile(x0 + 4, y0), far = level.getTile(x0 + 5, y0);
        if (tile == null || far == null || !tile.IsFree() || !far.IsFree()) {
            Main.log("fixtures test: no room for the test gate beside the host");
            return;
        }
        ButtonModel lever = new ButtonModel();
        lever.x = x0 + 4.5f;
        lever.y = y0 + 0.5f;
        lever.z = tile.floorHeight + 0.5f;
        lever.collision.set(0.2f, 0.2f, 0.9f);
        lever.startRotation = new Vector3(lever.rotation);
        lever.triggersId = GATE_ID;
        lever.triggerSound = "trap_activate.mp3";
        level.SpawnEntity(lever);
        Mover gateMover = new Mover();
        gateMover.id = GATE_ID;
        gateMover.x = x0 + 5.5f;
        gateMover.y = y0 + 0.5f;
        gateMover.z = far.floorHeight + 0.5f;
        gateMover.isSolid = true;
        gateMover.collision.set(0.1f, 0.5f, 0.9f);
        gateMover.moverMode = Mover.MoverStartMode.ON_TRIGGER;
        gateMover.moverEndMode = Mover.MoverEndMode.STOPS;
        gateMover.movesBy.set(0f, 0f, 0.85f);
        gateMover.moveTime = 1.5f;
        setString(gateMover, "startSound", "trap_activate.mp3");
        setString(gateMover, "endSound", "trap_tele.mp3");
        setString(gateMover, "movingSound", "torch.mp3");
        gateMover.triggersIdWhenDone = LAMP_ID;
        level.SpawnEntity(gateMover);
        placeLight(level, gateMover);
        Main.log("fixtures test: put a button at " + lever.x + ", " + lever.y + " and the gate it raises at " + gateMover.x + ", " + gateMover.y);
    }

    // Every frame

    void hostFrame(Game game, boolean together) {
        frame(game, together);
    }

    void joinFrame(Game game, boolean together) {
        frame(game, together);
    }

    private void frame(Game game, boolean together) {
        if (!on || game.level != level || !inDungeon(level) || dungeons != 1 || !fixtures.ready()) return;
        float delta = Gdx.graphics.getDeltaTime();
        if (clock < 0f) {
            if (!together) return;
            clock = 0f;
            Main.log("fixtures test: both players in " + level.levelName + "; the clock starts");
        }
        clock += delta;
        boolean host = main().hosting();
        if (button == 0 || gateMover == 0) findGate();

        if (host && lock && !locked) {
            locked = true;
            Door door = door(joinDoor);
            if (door != null) {
                door.isLocked = true;
                door.takesKey = true;
                Main.log("fixtures test: locked the joiner's door " + joinDoor + " (it takes a key)");
            }
        }
        if (!keyed && keyAt >= 0f && clock >= keyAt) {
            keyed = true;
            game.player.keys++;
            Main.log("fixtures test: gave this player a key; " + game.player.keys + " now");
        }
        if (target != null) {
            act(game);
        } else if (opened < openAt.length && clock >= openAt[opened]) {
            opened++;
            Door door = door(mine(doorOf));
            if (door == null) Main.log("fixtures test: no door to open");
            else standAt(game, door, doorSpot(game.level, door, 0.6f, 1), "use", 0f);
        } else if (pressed < pressAt.length && clock >= pressAt[pressed]) {
            pressed++;
            Entity lever = button == 0 ? null : fixtures.ids.get(button);
            if (lever == null) Main.log("fixtures test: no button to press");
            else standAt(game, lever, new float[] {lever.x - 0.62f, lever.y}, "use", 0f);
        } else if (!trapped && trapAt >= 0f && clock >= trapAt) {
            trapped = true;
            Entity on = plate == 0 ? null : fixtures.ids.get(plate);
            if (on == null) Main.log("fixtures test: no pressure plate to stand on");
            else {
                trapUntil = clock + 5f;
                Main.log("fixtures test: standing on the pressure plate " + plate + " at " + Fixtures.round(on.x) + ", " + Fixtures.round(on.y)
                        + " (its height " + Fixtures.round(on.z) + ")");
            }
        } else if (smashed < smashAt.length && clock >= smashAt[smashed]) {
            smashed++;
            Entity crate = fixtures.ids.get(mine(crateOf));
            float[] spot = crate == null ? null : crateSpot(game.level, crate, shownHp(crate));
            if (spot == null) Main.log("fixtures test: no crate to smash");
            else {
                swings = 0;
                standAt(game, crate, spot, "smash", -0.05f);
            }
        } else if (!host && !watched && watchAt >= 0f && clock >= watchAt) {
            watched = true;
            Door door = door(hostDoor);
            float[] spot = door == null ? null : doorSpot(game.level, door, -1.5f, 1);
            if (spot != null) {
                put(game.player, spot, game.level);
                watchUntil = clock + 8f;
                Main.log("fixtures test: watching the host's door " + hostDoor + " from " + Fixtures.round(spot[0]) + ", " + Fixtures.round(spot[1]));
            }
        }
        if (trapUntil > 0f) {
            Entity on = fixtures.ids.get(plate);
            if (clock > trapUntil || on == null) {
                trapUntil = -1f;
                Main.log("fixtures test: off the pressure plate " + plate + "; health " + game.player.hp);
            } else {
                Player me = game.player;
                me.x = on.x;
                me.y = on.y;
                if (me.z < on.z + on.collision.z) me.z = on.z + on.collision.z + 0.01f;
                me.xa = me.ya = 0f;
            }
        }
        if (watchUntil > 0f && target == null) {
            Door door = door(hostDoor);
            if (clock > watchUntil || door == null) watchUntil = -1f;
            else face(game.player, door, 0f);
        }

        logClock += delta;
        if (logClock >= 2f) {
            logClock = 0f;
            Main.log("fixtures test t=" + Math.round(clock) + ": host's door " + show(hostDoor) + "; joiner's door " + show(joinDoor) + "; button "
                    + show(button) + "; gate " + show(gateMover) + (light == null ? "" : ", light " + (light.on ? "on" : "off") + ", lamp " + (lamp.on ? "on" : "off")) + (plate == 0 ? "" : "; plate " + show(plate)) + "; host's crate " + show(hostCrate) + "; joiner's crate " + show(joinCrate)
                    + shows(doorOf, "door") + shows(crateOf, "crate")
                    + (host ? "; uses done for the other player " + fixtures.usesDone + ", hits " + fixtures.hitsDone
                    : "; uses sent " + fixtures.usesSent + ", hits sent " + fixtures.hitsSent) + "; keys " + game.player.keys);
        }
    }

    private static void setString(Object owner, String name, String value) {
        try {
            java.lang.reflect.Field field = Mover.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (Throwable missing) {
            Main.log("fixtures test: no field " + name + " in Mover");
        }
    }

    /** A light a tile above the gate, linked to the button as the gate is. Each game puts its own. */
    private DynamicLight light, lamp;

    private void placeLight(Level level, Entity gate) {
        if (light != null && level.non_collidable_entities.contains(light, true)) return;
        light = new DynamicLight(gate.x, gate.y, gate.z + 1f, new Vector3(1f, 0.5f, 0.2f));
        light.id = GATE_ID;
        light.persists = false;
        level.SpawnNonCollidingEntity(light);
        lamp = new DynamicLight(gate.x, gate.y, gate.z + 1.5f, new Vector3(0.2f, 0.5f, 1f));
        lamp.id = LAMP_ID;
        lamp.persists = false;
        level.SpawnNonCollidingEntity(lamp);
        Main.log("fixtures test: put a light linked to the button above the gate, and a lamp linked to the gate above that, both on");
    }

    private void findGate() {
        for (IntMap.Entry<Entity> entry : fixtures.ids.entries()) {
            Entity entity = entry.value;
            if (GATE_ID.equals(entity.id) && entity instanceof Mover) {
                gateMover = entry.key;
                if (light == null && !main().hosting()) placeLight(level, entity);
            }
            if (entity instanceof ButtonModel && GATE_ID.equals(((ButtonModel) entity).triggersId)) button = entry.key;
        }
    }

    private Door door(int number) {
        Entity entity = number == 0 ? null : fixtures.ids.get(number);
        return entity instanceof Door ? (Door) entity : null;
    }

    /** For the log every two seconds: the doors or crates of players 2 and up, when there are any. */
    private String shows(int[] numbers, String what) {
        StringBuilder out = new StringBuilder();
        for (int slot = 2; slot < numbers.length; slot++) {
            if (numbers[slot] != 0) out.append("; player ").append(slot).append("'s ").append(what).append(' ').append(show(numbers[slot]));
        }
        return out.toString();
    }

    private String show(int number) {
        if (number == 0) return "none";
        Entity entity = fixtures.ids.get(number);
        if (entity == null) return number + " gone";
        if (entity instanceof Door) {
            Door door = (Door) entity;
            return number + " " + door.doorState + (door.isLocked ? " locked" : "") + " health " + shownHp(entity);
        }
        if (entity instanceof Breakable) return number + " health " + shownHp(entity);
        if (entity instanceof Mover) return number + " at height " + Fixtures.round(entity.z);
        return number + " " + entity.getClass().getSimpleName();
    }

    /** The health the host has: the joiner's copies carry Fixtures.BUFFER more. */
    private int shownHp(Entity entity) {
        int hp = Fixtures.hp(entity);
        return main().hosting() || hp < Fixtures.BUFFER / 2 ? hp : hp - Fixtures.BUFFER;
    }

    // Standing, facing and acting through the game's own input

    private void standAt(Game game, Entity at, float[] spot, String how, float pitch) {
        if (spot == null) {
            Main.log("fixtures test: nowhere to stand at " + Fixtures.name(at));
            return;
        }
        put(game.player, spot, game.level);
        face(game.player, at, pitch);
        target = at;
        targetNumber = fixtures.ids.of(at);
        action = how;
        frames = 0;
        Main.log("fixtures test: standing at " + Fixtures.name(at) + " " + fixtures.ids.of(at) + " (" + Fixtures.round(at.x) + ", " + Fixtures.round(at.y)
                + ") from " + Fixtures.round(spot[0]) + ", " + Fixtures.round(spot[1]) + " to " + how + " it");
    }

    private static void put(Player player, float[] spot, Level level) {
        player.x = spot[0];
        player.y = spot[1];
        player.z = level.getTile((int) Math.floor(spot[0]), (int) Math.floor(spot[1])).floorHeight + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
        player.za = 0f;
    }

    private static void face(Player player, Entity at, float pitch) {
        player.rot = (float) Math.atan2(at.x - player.x, at.y - player.y);
        player.yrot = pitch;
    }

    private void act(Game game) {
        Player me = game.player;
        face(me, target, "smash".equals(action) ? -0.05f : 0f);
        frames++;
        int number = targetNumber;
        if ("use".equals(action)) {
            if (frames == 3) {
                Entity picked = Use.picked(game);
                fixtures.lastUsed = null;
                Integer key = Actions.keyBindings.get(Actions.Action.USE);
                if (key != null && game.input != null) game.input.keyEvents.add(key);
                Main.log("fixtures test: pressing Use on " + Fixtures.name(target) + " " + number + " (the game's pick: "
                        + (picked == target ? "it" : Fixtures.name(picked)) + ")");
            } else if (frames == 30) {
                Main.log("fixtures test: after the press, " + show(number) + (main().hosting() ? "" : fixtures.lastUsed == target
                        ? "; the press was caught here and sent to the host" : "; the press was not caught here"));
                target = null;
            }
            return;
        }
        // Smashing: the starting dagger in hand, the attack key held a third of a second, then let go.
        if (frames == 2 && me.GetHeldItem() == null) {
            for (int i = 0; i < me.inventory.size; i++) {
                Item item = me.inventory.get(i);
                if (item instanceof Weapon && !(item instanceof com.interrupt.dungeoneer.entities.items.Wand)) {
                    me.heldItem = i;
                    Main.log("fixtures test: holding the " + item.name + " (test setup)");
                    break;
                }
            }
            if (me.GetHeldItem() == null) {
                // As the game's own swords are: the two-argument constructor leaves the hand animations unset.
                Sword sword = new Sword(me.x, me.y);
                sword.attackAnimation = "swordAttack";
                sword.chargeAnimation = "swordCharge";
                sword.attackStrongAnimation = "swordAttackStrong";
                me.addToInventory(sword, true);
                Main.log("fixtures test: nothing to swing among " + me.inventory.size + " item(s); gave this player a plain sword (test setup)");
            }
        }
        Integer attack = Actions.keyBindings.get(Actions.Action.ATTACK);
        GameInput input = game.input;
        int cycle = (frames - 4) % 50;
        if (frames >= 4 && cycle == 0) {
            if (!target.isActive || fixtures.ids.of(target) == 0) {
                Main.log("fixtures test: the crate " + number + " is broken after " + swings + " swing(s)");
                target = null;
                return;
            }
            if (swings >= 5) {
                Main.log("fixtures test: five swings did not break the crate " + number + " (" + show(number) + ", holding "
                        + (me.GetHeldItem() == null ? "nothing" : me.GetHeldItem().name) + "); hitting it directly");
                target.hit((float) Math.sin(me.rot), (float) Math.cos(me.rot), 10, 0f, Weapon.DamageType.PHYSICAL, me);
                target = null;
                return;
            }
            swings++;
            holding = true;
            Main.log("fixtures test: swing " + swings + " at the crate " + number + " (" + show(number) + ")");
        }
        if (holding && attack != null && input != null && attack > 0 && attack < input.keysDown.length) input.keysDown[attack] = cycle < 20;
        if (holding && cycle >= 20) holding = false;
    }

    // Options

    private static boolean inDungeon(Level level) {
        return level != null && level.levelName != null && level.levelName.startsWith("Dungeon");
    }

    private static float time(String option) {
        String value = Dev.value(option);
        try {
            return value == null ? -1f : Float.parseFloat(value.trim());
        } catch (NumberFormatException bad) {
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
}
