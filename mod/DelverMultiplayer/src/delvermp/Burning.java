package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.partitioning.SpatialHash;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/**
 * Flames on the level's doors and breakables (Fixtures): the host's world decides what burns, and every game shows
 * the same flames.
 *
 * The game tosses a coin for whether a blow of fire sets a thing alight, so two games left to themselves burn
 * different things. The host tells the joiners once a second, and at once when it changes, every flame on a
 * numbered thing: where on it, and how far burnt down (Link.FIX_FIRE). A joiner's game shows each as a Fire of the
 * game's own beside its copy, as Ailments does for a burning monster, which spreads nowhere and goes out when the
 * host says. The burning itself is the host's: its flames find the host's player and the monsters, and take the
 * thing's health. They never find a joiner (the level's spatial hash does not hold the stand-ins then), so each
 * joiner's game lets the flames it shows burn its own player, by the game's own rule, and nobody else.
 *
 * A thing set alight in a joiner's game (a fire wand, a bomb, the player themself on fire) won its coin toss there.
 * The flame is taken off the copy and goes to the host with the blow (FIX_HIT), and the host's thing is set alight.
 *
 * Until a host has sent its first list (0.5.2 and before never do), a joiner's copies burn on their own as before.
 */
final class Burning {
    private static final float EVERY = 1f;
    /** Flames told of on one thing; the game allows three on a door and any number on a breakable. */
    private static final int MOST = 8;
    /** One flame: where from the thing's own place, the length of its life and how much of that is gone. */
    private static final int FLAME = 20;
    private static final float FAR = 18f;

    private final Fixtures fixtures;
    private static Field burnsOut;

    // Host
    private float clock;
    private int told = -1;

    // Joiner
    private static final class Shown {
        final Array<Fire> fires = new Array<Fire>();
        /** The game's ticks until these flames next burn this player, if they stand in them. */
        float burnIn = 120f;
        float[] at = new float[0];
    }

    private boolean hostTells;
    private final IntMap<Shown> shown = new IntMap<Shown>();
    /** Holds this player alone, for the moment the flames look for somebody to burn. */
    private static final SpatialHash onlyMe = new SpatialHash(JoinerHash.CELL), nothing = new SpatialHash(JoinerHash.CELL);

    Burning(Fixtures fixtures) {
        this.fixtures = fixtures;
    }

    /** A new level, or multiplayer stopped: what was shown belongs to the level before. */
    void clear() {
        for (Shown s : shown.values()) putOut(s);
        shown.clear();
        hostTells = false;
        told = -1;
        clock = 0f;
    }

    /** Host: somebody new has the level: tell everyone at once. */
    void tellNow() {
        told = -1;
    }

    /** A flame that burns down and goes out; a level's own lasting fires are the same in every game and left alone. */
    static boolean burnsDown(Entity entity) {
        if (!(entity instanceof Fire)) return false;
        try {
            if (burnsOut == null) {
                burnsOut = Fire.class.getDeclaredField("burnsOut");
                burnsOut.setAccessible(true);
            }
            return burnsOut.getBoolean(entity);
        } catch (Exception missing) {
            return true;
        }
    }

    private static boolean burnable(Entity entity) {
        return entity instanceof Breakable || entity instanceof Door;
    }

    // Host

    /** Host, every frame. */
    void host(Game game, Level level, int epoch) {
        float delta = Gdx.graphics.getDeltaTime();
        keepBurning(game, level, delta);
        clock += delta;
        int things = 0, bytes = 8, sum = 1;
        Array<Entity> burning = null;
        for (IntMap.Entry<Entity> entry : fixtures.ids.entries()) {
            ready(entry.value);
            int flames = flames(entry.value);
            if (flames == 0) continue;
            things++;
            bytes += 5 + flames * FLAME;
            // Order does not matter to the sum, so the map's own order does not either.
            sum += entry.key * 31 + flames * 1009 + entry.key * flames * 7;
            if (burning == null) burning = new Array<Entity>();
            burning.add(entry.value);
        }
        if (sum == told && clock < EVERY) return;
        told = sum;
        clock = 0f;
        ByteBuffer body = ByteBuffer.allocate(bytes);
        body.putInt(epoch).putInt(things);
        for (int i = 0; burning != null && i < burning.size; i++) {
            Entity entity = burning.get(i);
            int flames = flames(entity);
            body.putInt(fixtures.ids.of(entity)).put((byte) flames);
            Array<Entity> hanging = entity.getAttached();
            for (int n = 0; n < hanging.size && flames > 0; n++) {
                if (!counts(hanging.get(n), entity)) continue;
                Fire fire = (Fire) hanging.get(n);
                body.putFloat(fire.x - entity.x).putFloat(fire.y - entity.y).putFloat(fire.z - entity.z);
                body.putFloat(fire.lifeTime).putFloat(fire.lifeTimeTimer);
                flames--;
            }
        }
        fixtures.main.send(Link.FIX_FIRE, body.array());
    }

    /**
     * The game puts the first thing ever hung on a door of the level's in the corner of the map instead (it adds the
     * door's place only once the door has a list of what hangs from it), so a door's first flame was nowhere to be
     * seen, in any game. An empty list is enough.
     */
    private static void ready(Entity entity) {
        if (!burnable(entity) || entity.getAttached() != null) return;
        entity.attach(new Entity());
        entity.getAttached().clear();
    }

    private static int flames(Entity entity) {
        if (!burnable(entity) || !entity.isActive || entity.getAttached() == null) return 0;
        int count = 0;
        Array<Entity> hanging = entity.getAttached();
        for (int i = 0; i < hanging.size && count < MOST; i++) if (counts(hanging.get(i), entity)) count++;
        return count;
    }

    /**
     * A flame that has had a turn on the thing it hangs from: before that, its place is not yet one in the level.
     * One burnt out (not active) counts while it still hangs there: of several flames on one thing, the game often
     * fails to take such a one away, and it goes on being seen and burning.
     */
    private static boolean counts(Entity hanging, Entity on) {
        return hanging.owner == on && burnsDown(hanging);
    }

    /**
     * The game runs nothing far from its own player, so a crate a joiner set alight over there would burn for ever.
     * While a joiner is near it, what hangs from it has its turn here.
     */
    private void keepBurning(Game game, Level level, float delta) {
        if (game.gameOver || (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame())) return;
        Array<Entity> far = null;
        for (IntMap.Entry<Entity> entry : fixtures.ids.entries()) {
            Entity entity = entry.value;
            if (!(entity instanceof Breakable) || !entity.isActive || !entity.outOfDrawDistance || !entity.hasAttached(Fire.class)) continue;
            for (Peer peer : fixtures.main.peers()) {
                if (!peer.here() || Math.hypot(peer.x() - entity.x, peer.y() - entity.y) > FAR) continue;
                if (far == null) far = new Array<Entity>();
                far.add(entity);
                break;
            }
        }
        if (far == null) return;
        float ticks = Math.min(delta, 0.083f) * 60f * game.GetGameTimeScale();
        for (int i = 0; i < far.size; i++) far.get(i).tickAttached(level, ticks);
    }

    /** Host: a joiner's game set this alight. */
    void light(Entity entity, int flames, Level level) {
        for (int i = 0; i < flames && i < 3 && flames(entity) < MOST; i++) {
            Fire first = new Fire();
            first.spreadChance = 1f;
            int before = entity.getAttached() == null ? 0 : entity.getAttached().size;
            // The game's own way from one burning thing to the next; one that burns already burns longer.
            first.spreadTo(entity, level);
            if (entity instanceof Door && entity.getAttached() != null && entity.getAttached().size > before) {
                entity.getAttached().peek().z += Game.rand.nextFloat() * entity.collision.z * 0.8f;
            }
        }
    }

    // Joiner

    /** Joiner: the flames on this copy that its own game lit, taken off it; how many there were. */
    int takeOff(Entity entity) {
        if (!hostTells || !burnable(entity) || entity.getAttached() == null) return 0;
        Array<Entity> hanging = entity.getAttached();
        int count = 0;
        for (int i = hanging.size - 1; i >= 0; i--) {
            Entity fire = hanging.get(i);
            if (!burnsDown(fire)) continue;
            fire.onDispose();   // its sound
            hanging.removeIndex(i);
            count++;
        }
        return count;
    }

    /** Joiner: everything on the host that burns now. */
    void told(ByteBuffer body, Level level) {
        int things = body.getInt();
        if (!hostTells) {
            hostTells = true;
            // What burned when the level was sent is in the host's list; here it would burn a second time.
            for (IntMap.Entry<Entity> entry : fixtures.ids.entries()) takeOff(entry.value);
        }
        IntMap<Shown> still = new IntMap<Shown>();
        for (int i = 0; i < things && body.remaining() >= 5; i++) {
            int number = body.getInt();
            int flames = body.get();
            if (flames < 1 || flames > MOST || body.remaining() < flames * FLAME) break;
            float[] at = new float[flames * 5];
            boolean sound = true;
            for (int n = 0; n < at.length; n++) {
                at[n] = body.getFloat();
                if (!(Math.abs(at[n]) < 100000f)) sound = false;   // nor is a number that is no number
            }
            Entity entity = fixtures.ids.get(number);
            if (!sound || entity == null || !burnable(entity)) continue;
            Shown s = shown.remove(number);
            if (s == null) {
                s = new Shown();
                Main.log("fixtures: breakable or door " + number + " burns here, as on the host, " + Mirror.round(at[0]) + ", " + Mirror.round(at[1]) + ", " + Mirror.round(at[2]) + " from its place");
            }
            s.at = at;
            while (s.fires.size > flames) s.fires.pop().isActive = false;   // the game's loop takes it away
            while (s.fires.size < flames) s.fires.add(null);
            for (int n = 0; n < flames; n++) {
                Fire fire = s.fires.get(n);
                boolean fresh = fire == null || !fire.isActive;
                if (fresh) {
                    fire = toSee();
                    s.fires.set(n, fire);
                }
                fire.lifeTime = Math.max(1f, at[n * 5 + 3]);
                fire.lifeTimeTimer = at[n * 5 + 4];
                place(fire, entity, at, n);
                if (fresh) level.SpawnNonCollidingEntity(fire);
            }
            still.put(number, s);
        }
        for (Shown s : shown.values()) putOut(s);
        shown.clear();
        shown.putAll(still);
    }

    /** Joiner, every frame: the flames go where the thing goes, and go with it. */
    void show(Game game, Level level) {
        float ticks = ticks(game, fixtures.main);
        IntArray ended = null;
        for (IntMap.Entry<Shown> entry : shown.entries()) {
            Entity entity = fixtures.ids.get(entry.key);
            if (entity == null || !entity.isActive) {
                putOut(entry.value);
                if (ended == null) ended = new IntArray();
                ended.add(entry.key);
                continue;
            }
            Shown s = entry.value;
            for (int n = 0; n < s.fires.size; n++) place(s.fires.get(n), entity, s.at, n);
            s.burnIn -= ticks;
            if (s.burnIn > 0f || s.fires.size == 0) continue;
            s.burnIn = s.fires.first().hurtTime;
            for (int n = 0; n < s.fires.size; n++) burnMe(s.fires.get(n), game.player, level, "a burning thing");
        }
        for (int i = 0; ended != null && i < ended.size; i++) shown.remove(ended.get(i));
    }

    /** How many of the game's ticks this frame is for a flame shown here; none while this player cannot be burnt. */
    static float ticks(Game game, Main main) {
        boolean still = game.gameOver || main.downed.meDown() || (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame());
        return still ? 0f : Math.min(Gdx.graphics.getDeltaTime(), 0.083f) * 60f * game.GetGameTimeScale();
    }

    /** One flame's turn at burning, the game's own, with nobody in the level but this player. */
    static void burnMe(Fire fire, Player me, Level level, String what) {
        int before = me.hp;
        alone(me, level, new Runnable() {
            @Override
            public void run() {
                fire.burn(level);
            }
        });
        if (me.hp < before) Main.log("burnt by " + what + " here: health " + before + " to " + me.hp);
    }

    /** Runs something that looks for whom to hurt, with nobody and nothing in the level but this player. */
    static void alone(Player me, Level level, Runnable what) {
        SpatialHash hash = level.spatialhash, fixed = level.staticSpatialhash;
        onlyMe.Flush();
        onlyMe.AddEntity(me);
        nothing.Flush();
        level.spatialhash = onlyMe;
        level.staticSpatialhash = nothing;
        try {
            what.run();
        } finally {
            level.spatialhash = hash;
            level.staticSpatialhash = fixed;
        }
    }

    /** A flame that burns down and goes out, only to be seen: it hurts nobody and spreads nowhere, and is never saved. */
    static Fire toSee() {
        Fire fire = new Fire();
        fire.persists = false;
        fire.playAnimation();
        keepToSee(fire);
        return fire;
    }

    /** Every frame: it burns down as the other game's does, but only that game says it is out. */
    static void keepToSee(Fire fire) {
        fire.xa = fire.ya = fire.za = 0f;
        fire.hurtTimer = Float.MAX_VALUE;
        fire.spreadTimer = Float.MAX_VALUE;
        fire.lifeTimeTimer = Math.max(0f, Math.min(fire.lifeTimeTimer, fire.lifeTime * 0.98f - 10f));
    }

    private static void place(Fire fire, Entity on, float[] at, int n) {
        fire.x = on.x + at[n * 5];
        fire.y = on.y + at[n * 5 + 1];
        fire.z = on.z + at[n * 5 + 2];
        keepToSee(fire);
    }

    private static void putOut(Shown s) {
        for (int i = 0; i < s.fires.size; i++) if (s.fires.get(i) != null) s.fires.get(i).isActive = false;
        s.fires.clear();
    }
}
