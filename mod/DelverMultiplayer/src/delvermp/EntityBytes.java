package delvermp;

import com.esotericsoftware.kryo.Kryo;
import com.esotericsoftware.kryo.io.Input;
import com.esotericsoftware.kryo.io.Output;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.serializers.KryoSerializer;
import com.interrupt.dungeoneer.serializers.v2.LevelSerializer;

/**
 * One entity as bytes and back, the way the game saves it in a level: the game's own Kryo, with its own
 * serializers, so an entity sent this way is exactly what a save would hold. Unlike the game's own calls
 * these write the class too, so the other side needs no hint of what is coming.
 *
 * The game guards its Kryo with KryoSerializer's lock (its methods are static synchronized); so does this.
 * Call only on the game's thread.
 */
final class EntityBytes {
    private static Kryo kryo;

    private EntityBytes() {
    }

    private static Kryo kryo() throws Exception {
        if (kryo == null) {
            java.lang.reflect.Field field = LevelSerializer.class.getDeclaredField("kryo");
            field.setAccessible(true);
            kryo = (Kryo) field.get(null);
        }
        return kryo;
    }

    /** The entity with its class, or null if it could not be written. */
    static byte[] write(Entity entity) {
        synchronized (KryoSerializer.class) {
            try {
                Output out = new Output(4096, 32 * 1024 * 1024);
                kryo().writeClassAndObject(out, entity);
                return out.toBytes();
            } catch (Throwable problem) {
                Main.log("could not write " + Ids.describe(entity) + ": " + problem);
                return null;
            }
        }
    }

    /** What write made, or null if it could not be read or is not an entity. */
    static Entity read(byte[] bytes) {
        synchronized (KryoSerializer.class) {
            try {
                Object read = kryo().readClassAndObject(new Input(bytes));
                return read instanceof Entity ? (Entity) read : null;
            } catch (Throwable problem) {
                Main.log("could not read an entity of " + bytes.length + " bytes: " + problem);
                return null;
            }
        }
    }

    /**
     * Puts an entity that was just read into the level, the way loading a level does (its drawable
     * refreshed, then init as loaded, not as newly spawned, so its health and frames are kept).
     */
    static void place(Level level, Entity entity, int listTag) {
        if (entity.drawable != null) entity.drawable.refresh();
        if (listTag == 2) {
            level.static_entities.add(entity);
        } else if (listTag == 1) {
            level.non_collidable_entities.add(entity);
        } else {
            level.entities.add(entity);
        }
        entity.init(level, Level.Source.LEVEL_LOAD);
        if (listTag == 2) level.addEntityToStaticSpatialHash(entity);
        else if (listTag == 0) level.addEntityToSpatialHash(entity);
    }

    /** Takes an entity out of whichever of the level's lists holds it. */
    static void remove(Level level, Entity entity) {
        boolean wasStatic = level.static_entities.removeValue(entity, true);
        level.entities.removeValue(entity, true);
        level.non_collidable_entities.removeValue(entity, true);
        entity.onDispose();
        if (wasStatic) level.updateStaticSpatialHash();
    }
}
