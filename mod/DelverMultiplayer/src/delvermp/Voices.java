package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.entities.AmbientSound;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Game;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The sounds the host's monsters make, in the joiner's game too. A joiner's copies never run themselves (Mirror),
 * and the game plays a monster's sounds from its own tick: so without this a joiner hears a monster only when
 * their own hit makes it cry out. The host's game watches each of its monsters for the moments the game makes a
 * sound (it sees a player and is alerted, it swings, it calls out while idle, it turns to flee) and tells the
 * joiners (Link.MIRROR_VOICES); each joiner plays that monster's own sound where its copy stands, as the game
 * would. A monster's walking sound (a few have one) is played by each joiner from how its copy moves.
 *
 * Nothing here is sent with the level or saved; the walking sounds are stopped when the level or session goes.
 */
final class Voices {
    static final byte ALERT = 1, SWING = 2, IDLE = 3, FLEE = 4;
    private static final int MOST = 256;

    private final Mirror mirror;
    /** Host: what each monster was doing last frame. */
    private final Map<Monster, float[]> last = new IdentityHashMap<Monster, float[]>();
    /** Joiner: the walking sound of each copy that has one, and where the copy was. */
    private final Map<Monster, Walk> walks = new IdentityHashMap<Monster, Walk>();
    int sent, played;

    private static Field attacktimer, idleSoundTimer, alertSound, attackSound, attackSwingSound, fleeSound, idleSound, walkSound,
            soundVolume, dodgeAnimation;
    private static boolean fieldsFailed;

    private static final class Walk {
        final AmbientSound sound;
        float x, y, loud;

        Walk(AmbientSound sound, float x, float y) {
            this.sound = sound;
            this.x = x;
            this.y = y;
        }
    }

    Voices(Mirror mirror) {
        this.mirror = mirror;
    }

    void clear() {
        if (sent > 0 || played > 0) Main.log("voices: " + sent + " monster sound(s) sent, " + played + " played here, on that level");
        sent = 0;
        played = 0;
        last.clear();
        for (Walk walk : walks.values()) quiet(walk.sound);
        walks.clear();
    }

    // Host

    /** Host, once a frame: the sound moments of every numbered monster since last frame, to every joiner. */
    void host(Ids ids, int epoch) {
        if (!fields()) return;
        ByteBuffer body = null;
        int count = 0;
        for (IntMap.Entry<Entity> entry : ids.entries()) {
            if (!(entry.value instanceof Monster)) continue;
            Monster monster = (Monster) entry.value;
            if (!monster.isActive || monster.hp <= 0) {
                last.remove(monster);
                continue;
            }
            float timer = getFloat(attacktimer, monster);
            Object idle = get(idleSoundTimer, monster);
            float[] now = {monster.alerted ? 1f : 0f, timer, idle == null ? -1f : (Float) idle, monster.fleeing ? 1f : 0f};
            float[] before = last.put(monster, now);
            if (before == null) continue;
            byte what = 0;
            boolean rose = timer > before[1] + 0.5f && before[1] <= 0f;
            if (rose && before[0] == 1f && get(dodgeAnimation, monster) == null) what = SWING;
            else if (now[0] == 1f && before[0] == 0f) what = ALERT;
            else if (now[3] == 1f && before[3] == 0f) what = FLEE;
            else if (now[2] < 0f && before[2] >= 0f) what = IDLE;
            if (what == 0 || count >= MOST) continue;
            if (body == null) {
                body = ByteBuffer.allocate(6 + MOST * 5);
                body.putInt(epoch).putShort((short) 0);
            }
            body.putInt(entry.key).put(what);
            count++;
        }
        if (body == null) return;
        body.putShort(4, (short) count);
        byte[] bytes = new byte[body.position()];
        System.arraycopy(body.array(), 0, bytes, 0, bytes.length);
        mirror.main.send(Link.MIRROR_VOICES, bytes);
        sent += count;
    }

    // Joiner

    /** Joiner: the host's monsters made these sounds; each copy makes its own, where it stands. */
    void received(ByteBuffer body, int epoch, Ids ids) {
        int theirs = body.getInt();
        int count = body.getShort() & 0xffff;
        if (theirs != epoch || count > MOST || body.remaining() < count * 5 || !fields()) return;
        for (int i = 0; i < count; i++) {
            Entity entity = ids.get(body.getInt());
            byte what = body.get();
            if (!(entity instanceof Monster) || !entity.isActive) continue;
            Monster monster = (Monster) entity;
            Vector3 at = new Vector3(monster.x, monster.y, monster.z);
            float volume = getFloat(soundVolume, monster);
            if (what == SWING) {
                Audio.playPositionedSound((String) get(attackSwingSound, monster), at, 0.75f, 1f, 12f);
                if (Game.rand.nextFloat() > 0.7f) Audio.playPositionedSound((String) get(attackSound, monster), at, volume, 1f, 12f);
            } else if (what == ALERT) {
                Audio.playPositionedSound((String) get(alertSound, monster), at, volume, 1f, 12f);
            } else if (what == FLEE) {
                Audio.playPositionedSound((String) get(fleeSound, monster), at, volume, 1f, 12f);
            } else if (what == IDLE) {
                Audio.playPositionedSound((String) get(idleSound, monster), at, volume, 1f, 12f);
            } else {
                continue;
            }
            if (++played <= 6) Main.log("voices: " + Ids.describe(monster) + " " + (what == SWING ? "swung" : what == ALERT ? "was alerted"
                    : what == FLEE ? "fled" : "called out") + " in the host's level; its sound here");
        }
    }

    /** Joiner, once a frame after the copies are moved: the walking sound of each copy that has one. */
    void walk(Ids ids, Game game) {
        if (!fields()) return;
        float delta = Math.max(Gdx.graphics.getDeltaTime(), 0.001f);
        for (IntMap.Entry<Entity> entry : ids.entries()) {
            if (!(entry.value instanceof Monster)) continue;
            Monster monster = (Monster) entry.value;
            Walk walk = walks.get(monster);
            if (walk == null) {
                String sound = (String) get(walkSound, monster);
                if (sound == null || sound.isEmpty() || !monster.isActive) continue;
                walk = new Walk(new AmbientSound(monster.x, monster.y, monster.z, sound, 0.6f, 1f, 6f), monster.x, monster.y);
                walks.put(monster, walk);
            }
            // The game's own: louder the faster it goes, up to full at about a tile and a half a second.
            float speed = (float) Math.hypot(monster.x - walk.x, monster.y - walk.y) / delta;
            walk.x = monster.x;
            walk.y = monster.y;
            float want = monster.isActive && monster.hp > 0 ? Math.min(1f, speed / 1.5f) : 0f;
            walk.loud += (want - walk.loud) * Math.min(1f, delta * 10f);
            try {
                walk.sound.resume();
                walk.sound.volume = walk.loud;
                walk.sound.x = monster.x;
                walk.sound.y = monster.y;
                walk.sound.z = monster.z;
                walk.sound.tick(game.level, delta * 60f);
            } catch (Throwable ignored) {
                // A sound that cannot play is no reason to stop the frame.
            }
        }
        for (Iterator<Map.Entry<Monster, Walk>> it = walks.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Monster, Walk> entry = it.next();
            if (!entry.getKey().isActive || ids.of(entry.getKey()) == 0) {
                quiet(entry.getValue().sound);
                it.remove();
            }
        }
    }

    private static void quiet(AmbientSound sound) {
        try {
            sound.volume = 0f;
            sound.onDispose();
        } catch (Throwable ignored) {
            // Already gone.
        }
    }

    // The monster's own fields, which the game keeps private

    private static boolean fields() {
        if (attacktimer != null) return true;
        if (fieldsFailed) return false;
        try {
            attacktimer = field("attacktimer");
            idleSoundTimer = field("idleSoundTimer");
            alertSound = field("alertSound");
            attackSound = field("attackSound");
            attackSwingSound = field("attackSwingSound");
            fleeSound = field("fleeSound");
            idleSound = field("idleSound");
            walkSound = field("walkSound");
            soundVolume = field("soundVolume");
            dodgeAnimation = field("dodgeAnimation");
            return true;
        } catch (Throwable problem) {
            fieldsFailed = true;
            attacktimer = null;
            Main.log("voices: cannot read the monsters' sounds, so joiners hear only their own hits: " + problem);
            return false;
        }
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = Monster.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object get(Field field, Monster monster) {
        try {
            return field.get(monster);
        } catch (Throwable problem) {
            return null;
        }
    }

    private static float getFloat(Field field, Monster monster) {
        try {
            return field.getFloat(monster);
        } catch (Throwable problem) {
            return 0f;
        }
    }
}
