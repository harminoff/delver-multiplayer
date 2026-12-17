package delvermp;

import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.PositionedSound;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;

import java.lang.reflect.Field;

/**
 * Out, a player hears what is round the player they watch, not what is round their body. Part of Downed.
 *
 * The game works out how loud a sound in the level is (PositionedSound) from where its own player is, and starts
 * none that would be silent there. An out player's body stays where it fell while the view goes with the party, so
 * they heard nothing of it once it was twelve tiles away. The body cannot go along (see Downed), so:
 *
 * A sound the game did not start is put on the level's list of things to clear away in the same frame
 * (Level.toDelete). While this player is out that list is one that also looks at what is put on it, and such a sound
 * is started here, as loud as it is from the view. One the game did start, near the body, is taken over and made as
 * loud as it is from the view as well. Both are kept as the game keeps its own: louder and quieter as the view moves,
 * and stopped after the same time.
 *
 * The list is a transient field of the level, so it is never saved or sent; it goes back to a plain one when the
 * player is up again. Sounds that go round and round (a torch's AmbientSound) already go by the camera. The sound of
 * the tiles themselves (running water) still goes by the body: the game does that in one place for its own player.
 */
final class Ears {
    private static Field toDelete, soundInstance, sound, pitch, lifetime;
    private static boolean failed;

    private static final class Heard {
        PositionedSound from;
        Sound sound;
        long id;
        float left;
    }

    private final class List extends Array<Entity> {
        @Override
        public void add(Entity entity) {
            super.add(entity);
            if (level != null && entity != null && entity.getClass() == PositionedSound.class) missed((PositionedSound) entity);
        }
    }

    private Level level;
    private float x, y;
    private final Array<Heard> heard = new Array<Heard>();
    /** For the logs: sounds started here that the body would not have heard, and sounds near the body taken over. */
    private int started, taken;

    /** Every frame this player is out: the view is at (x, y). */
    void at(Game game, float x, float y, float delta) {
        if (!fields()) return;
        this.x = x;
        this.y = y;
        if (level != game.level) {
            off();
            level = game.level;
            try {
                toDelete.set(level, new List());
            } catch (IllegalAccessException refused) {
                fail(refused);
                return;
            }
        }
        Array<Entity> loose = level.non_collidable_entities;
        for (int i = 0; loose != null && i < loose.size; i++) {
            Entity entity = loose.get(i);
            if (entity.isActive && entity.getClass() == PositionedSound.class) takeOver((PositionedSound) entity);
        }
        float ticks = Math.min(delta, 0.083f) * 60f * game.GetGameTimeScale();
        for (int i = heard.size - 1; i >= 0; i--) {
            Heard one = heard.get(i);
            one.left -= ticks;
            if (one.left <= 0f) {
                one.sound.stop(one.id);
                heard.removeIndex(i);
            } else {
                one.sound.setPan(one.id, one.from.getPositionalPan(), volume(one.from));
            }
        }
    }

    /** Up again, another level, or no longer connected: what still sounds ends by itself. */
    void off() {
        if (level == null) return;
        try {
            if (toDelete.get(level) instanceof List) toDelete.set(level, new Array<Entity>());
        } catch (IllegalAccessException refused) {
            fail(refused);
        }
        if (started + taken > 0) Main.log("ears: while out, heard " + started + " sound(s) from where the view was that the body was too far from, and " + taken + " near the body");
        level = null;
        heard.clear();
        started = taken = 0;
    }

    /** The game is clearing this sound away: if it never sounded, it was too far from the body. */
    private void missed(PositionedSound from) {
        try {
            Sound its = (Sound) sound.get(from);
            float loud = volume(from);
            if (its == null || soundInstance.get(from) != null || loud <= 0f) return;   // it has sounded and ended, or is too far from the view too
            Heard one = new Heard();
            one.from = from;
            one.sound = its;
            one.left = lifetime.getFloat(from);
            one.id = its.play(loud);
            its.setPitch(one.id, pitch.getFloat(from));
            its.setPan(one.id, from.getPositionalPan(), loud);
            heard.add(one);
            started++;
        } catch (Exception problem) {
            // A sound that cannot play is no reason to stop the frame.
            if (Dev.on()) Main.log("ears: a sound could not be played: " + problem);
        }
    }

    private void takeOver(PositionedSound from) {
        try {
            Long id = (Long) soundInstance.get(from);
            if (id == null) return;   // the game is about to clear it away: missed
            Heard one = new Heard();
            one.from = from;
            one.sound = (Sound) sound.get(from);
            one.id = id;
            one.left = lifetime.getFloat(from);
            soundInstance.set(from, null);
            sound.set(from, null);
            if (one.sound == null) return;
            heard.add(one);
            taken++;
        } catch (IllegalAccessException refused) {
            fail(refused);
        }
    }

    /** As the game works it out (PositionedSound), from the view. */
    private float volume(PositionedSound from) {
        float away = Math.max(Math.abs(from.x - x), Math.abs(from.y - y));
        return (1f - Math.min(1f, away / from.radius)) * from.volume * Options.instance.sfxVolume;
    }

    private static boolean fields() {
        if (failed) return false;
        if (lifetime != null) return true;
        try {
            toDelete = field(Level.class, "toDelete");
            soundInstance = field(PositionedSound.class, "soundInstance");
            sound = field(PositionedSound.class, "sound");
            pitch = field(PositionedSound.class, "pitch");
            lifetime = field(PositionedSound.class, "lifetime");
            return true;
        } catch (Exception missing) {
            fail(missing);
            return false;
        }
    }

    private static Field field(Class<?> of, String name) throws NoSuchFieldException {
        Field field = of.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void fail(Exception why) {
        failed = true;
        Main.log("ears: an out player hears from where they fell, not from the view: " + why);
    }
}
