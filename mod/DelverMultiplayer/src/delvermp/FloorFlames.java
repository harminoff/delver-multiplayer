package delvermp;

import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The flames a Fire Bomb leaves on the floor, shown in every game. Part of Flight.
 *
 * The game scatters a dozen, each a Fire hanging from a Particle that slides to rest and is never saved or sent with
 * a level, so only the game whose bomb it was had them. That game still does all the burning with them: its own
 * player, the monsters and the furniture (the last two through Fight and Fixtures, when it is a joiner's). It tells
 * the others where each is and how far burnt down (Link.FLY_FLAMES): all of them, twenty times a second while any
 * moves and once a second while they burn. The others show a Fire for each, which burns their own player and nobody
 * else, by the game's own rule: a player's bomb hurts every player.
 */
final class FloorFlames {
    private static final float QUICK = 0.05f, EVERY = 1f;
    /** A game that has said nothing for this long has no flames any more. */
    private static final float SILENT_FOR = 4f;
    private static final int MOST = 200;
    /** One flame: its number in the game it burns in, x, y, z, the length of its life and how much of it is gone. */
    private static final int FLAME = 4 + 20;

    private static final class Mine {
        final int number;
        float x, y, z;

        Mine(int number) {
            this.number = number;
        }
    }

    private static final class Shown {
        Fire fire;
        float x, y, z;
        /** The game's ticks until it next burns this player, if they stand in it. A flame burns on its first turn. */
        float burnIn;
    }

    private static final class Theirs {
        final IntMap<Shown> flames = new IntMap<Shown>();
        float silent;
    }

    /** Flight's: everything in this level that is another game's. */
    private final Set<Entity> copies;
    private Map<Entity, Mine> mine = new IdentityHashMap<Entity, Mine>();
    private final Map<Peer, Theirs> shown = new IdentityHashMap<Peer, Theirs>();
    private int next;
    private float clock;

    FloorFlames(Set<Entity> copies) {
        this.copies = copies;
    }

    /** Another level, or multiplayer stopped. */
    void clear() {
        for (Theirs theirs : shown.values()) putOut(theirs);
        shown.clear();
        mine.clear();
        clock = 0f;
    }

    void left(Peer peer) {
        Theirs theirs = shown.remove(peer);
        if (theirs != null) putOut(theirs);
    }

    // Telling

    /** Every frame: the message for the other games about this game's flames, or null when there is nothing new. */
    byte[] tell(Level level, int epoch, float delta) {
        clock += delta;
        if (clock < QUICK) return null;
        Map<Entity, Mine> now = null;
        Array<Fire> fires = null;
        boolean news = false;
        Array<Entity>[] lists = Ids.lists(level);
        for (int tag = 0; tag < 2; tag++) {
            for (int i = 0; lists[tag] != null && i < lists[tag].size; i++) {
                Entity entity = lists[tag].get(i);
                if (!(entity instanceof Particle) || !entity.isActive || copies.contains(entity)) continue;
                Fire fire = (Fire) entity.getAttached(Fire.class);
                // Before its first turn its place is not one in the level yet.
                if (fire == null || !fire.isActive || fire.owner != entity || !Burning.burnsDown(fire)) continue;
                if (now == null) {
                    now = new IdentityHashMap<Entity, Mine>();
                    fires = new Array<Fire>();
                }
                if (fires.size >= MOST) break;
                Mine known = mine.get(fire);
                if (known == null) {
                    known = new Mine(++next);
                    news = true;
                }
                if (Math.abs(fire.x - known.x) + Math.abs(fire.y - known.y) + Math.abs(fire.z - known.z) > 0.02f) news = true;
                now.put(fire, known);
                fires.add(fire);
            }
        }
        if (now == null && mine.isEmpty()) return null;
        int count = fires == null ? 0 : fires.size;
        if (count != mine.size()) news = true;
        if (!news && clock < EVERY) return null;
        clock = 0f;
        ByteBuffer body = ByteBuffer.allocate(8 + count * FLAME);
        body.putInt(epoch).putInt(count);
        for (int i = 0; i < count; i++) {
            Fire fire = fires.get(i);
            Mine known = now.get(fire);
            known.x = fire.x;
            known.y = fire.y;
            known.z = fire.z;
            body.putInt(known.number).putFloat(fire.x).putFloat(fire.y).putFloat(fire.z).putFloat(fire.lifeTime).putFloat(fire.lifeTimeTimer);
        }
        mine = now == null ? new IdentityHashMap<Entity, Mine>() : now;
        return body.array();
    }

    /** Host: whether this player could see any of the flames a message tells of (all of it, the level count too), or it tells of none. */
    static boolean shows(Sight sight, Peer peer, byte[] message) {
        ByteBuffer body = ByteBuffer.wrap(message);
        int count = body.getInt(4);
        if (count == 0) return peer.here();
        for (int at = 8; at + FLAME <= message.length; at += FLAME) {
            if (sight.shows(peer, body.getFloat(at + 4), body.getFloat(at + 8), body.getFloat(at + 12))) return true;
        }
        return false;
    }

    // Showing

    /** The flames this player's game has on the floor now (the level count is read already). */
    void told(ByteBuffer body, Peer from, Level level) {
        int count = body.getInt();
        if (count < 0 || count > MOST || body.remaining() < count * FLAME) return;
        Theirs theirs = shown.get(from);
        if (theirs == null) shown.put(from, theirs = new Theirs());
        theirs.silent = 0f;
        if (count > 0 && theirs.flames.size == 0) Main.log("flight: " + count + " flame(s) on the floor from " + from + "'s game shown here");
        IntMap<Shown> still = new IntMap<Shown>();
        for (int i = 0; i < count; i++) {
            int number = body.getInt();
            float x = body.getFloat(), y = body.getFloat(), z = body.getFloat(), life = body.getFloat(), gone = body.getFloat();
            if (!sound(x) || !sound(y) || !sound(z) || !sound(life) || !sound(gone)) continue;
            Shown s = theirs.flames.remove(number);
            if (s == null) s = new Shown();
            s.x = x;
            s.y = y;
            s.z = z;
            boolean fresh = s.fire == null || !s.fire.isActive;
            if (fresh) {
                s.fire = Burning.toSee();
                s.fire.x = x;
                s.fire.y = y;
                s.fire.z = z;
                copies.add(s.fire);
            }
            s.fire.lifeTime = Math.max(1f, life);
            s.fire.lifeTimeTimer = gone;
            Burning.keepToSee(s.fire);
            if (fresh) level.SpawnNonCollidingEntity(s.fire);
            still.put(number, s);
        }
        putOut(theirs);
        theirs.flames.putAll(still);
    }

    /** Not a number that is none, nor one no level has. */
    private static boolean sound(float value) {
        return Math.abs(value) < 100000f;
    }

    /** Every frame: they slide to where their own game last said they are. */
    void show(Game game, Main main, Level level, float delta) {
        float ticks = Burning.ticks(game, main);
        float ease = Math.min(1f, delta * 15f);
        for (Theirs theirs : shown.values()) {
            theirs.silent += delta;
            if (theirs.silent > SILENT_FOR) {
                putOut(theirs);
                continue;
            }
            for (Shown s : theirs.flames.values()) {
                s.fire.x += (s.x - s.fire.x) * ease;
                s.fire.y += (s.y - s.fire.y) * ease;
                s.fire.z += (s.z - s.fire.z) * ease;
                Burning.keepToSee(s.fire);
                s.burnIn -= ticks;
                if (s.burnIn > 0f || ticks == 0f) continue;
                s.burnIn = s.fire.hurtTime;
                Burning.burnMe(s.fire, game.player, level, "a bomb's flame on the floor");
            }
        }
    }

    private static void putOut(Theirs theirs) {
        for (Shown s : theirs.flames.values()) s.fire.isActive = false;   // the game's loop takes it away
        theirs.flames.clear();
    }
}
