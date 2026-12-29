package delvermp;

import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Level;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.IdentityHashMap;

/**
 * Network identity for the entities of one shared level: a number both games use for the same entity.
 *
 * The host numbers its entities, from 1, in the order it packs the level (the three entity lists in turn,
 * only what persists and is active, the same filter as Main.pack). It sends a manifest of what it numbered:
 * each entity's number, list, class and position. The joiner, which has just loaded those same bytes, walks
 * its own lists in the same order and claims each entry by class and position. Entities the joiner cannot
 * find are "missing" (the host then sends them whole); entities of a numbered kind that nobody claims are
 * "extra" (the joiner's level made them itself, in Level.init for example, and they are taken away). Both
 * are logged. Anything the host's level gains later gets the next number and is sent whole.
 *
 * Numbers are only good for one shared level: a level change starts again from 1.
 */
final class Ids {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    /** How far apart (in tiles) a manifest entry and the joiner's entity may be and still be the same. */
    private static final float SAME_PLACE = 0.02f;

    /** Which entities get a number. Monsters only for now; items, doors and projectiles can join later. */
    interface Kind {
        boolean is(Entity entity);
    }

    private final IdentityHashMap<Entity, Integer> numbers = new IdentityHashMap<Entity, Integer>();
    private final IntMap<Entity> byNumber = new IntMap<Entity>();
    private int next = 1;

    /** The entity's number, or 0 when it has none. */
    int of(Entity entity) {
        Integer number = numbers.get(entity);
        return number == null ? 0 : number;
    }

    /** What was found at each place in the level's lists when last looked, for of(entity, tag, at); forgotten when a number changes. */
    private final Entity[][] foundAt = new Entity[3][0];
    private final int[][] foundNumber = new int[3][0];

    /**
     * The same, for one who goes through all of the level's lists every frame: tag is the list, at the place in it. A level
     * of thousands of things stands still from frame to frame, and looking each up afresh was a tenth of the host's work.
     */
    int of(Entity entity, int tag, int at) {
        if (at >= foundAt[tag].length) {
            int size = Math.max(64, at + at / 2 + 1);
            foundAt[tag] = java.util.Arrays.copyOf(foundAt[tag], size);
            foundNumber[tag] = java.util.Arrays.copyOf(foundNumber[tag], size);
        }
        if (foundAt[tag][at] == entity) return foundNumber[tag][at];
        foundAt[tag][at] = entity;
        return foundNumber[tag][at] = of(entity);
    }

    private void changed() {
        for (Entity[] found : foundAt) java.util.Arrays.fill(found, null);
    }

    Entity get(int number) {
        return byNumber.get(number);
    }

    /** Host: gives the entity the next number. */
    int assign(Entity entity) {
        int number = next++;
        bind(number, entity);
        return number;
    }

    /** Joiner: records the number the host gave this entity. */
    void bind(int number, Entity entity) {
        changed();
        Entity old = byNumber.put(number, entity);
        if (old != null && old != entity) numbers.remove(old);
        numbers.put(entity, number);
        if (number >= next) next = number + 1;
    }

    Entity forget(int number) {
        changed();
        Entity entity = byNumber.remove(number);
        if (entity != null) numbers.remove(entity);
        return entity;
    }

    void clear() {
        changed();
        numbers.clear();
        byNumber.clear();
        next = 1;
    }

    int size() {
        return byNumber.size;
    }

    IntMap.Keys numbers() {
        return byNumber.keys();
    }

    IntMap.Entries<Entity> entries() {
        return byNumber.entries();
    }

    /** The level's three entity lists, in the order the game saves them; the list tag is the index. */
    static Array<Entity>[] lists(Level level) {
        @SuppressWarnings("unchecked")
        Array<Entity>[] lists = new Array[] {level.entities, level.non_collidable_entities, level.static_entities};
        return lists;
    }

    /** Which of the level's lists holds the entity: 0, 1 or 2, or -1 for none. */
    static int listOf(Level level, Entity entity) {
        Array<Entity>[] lists = lists(level);
        for (int tag = 0; tag < lists.length; tag++) {
            if (lists[tag] != null && lists[tag].contains(entity, true)) return tag;
        }
        return -1;
    }

    // The manifest.

    /**
     * Host, just after packing the level: numbers every entity of the kind that went into the level's
     * bytes, and writes the manifest for the joiner.
     */
    byte[] numberAndDescribe(Level level, Kind kind, int epoch) {
        clear();
        Array<Entity>[] lists = lists(level);
        Array<byte[]> names = new Array<byte[]>();
        Array<Entity> chosen = new Array<Entity>();
        Array<Integer> tags = new Array<Integer>();
        int size = 8;
        for (int tag = 0; tag < lists.length; tag++) {
            if (lists[tag] == null) continue;
            for (Entity entity : lists[tag]) {
                if (!entity.persists || !entity.isActive || !kind.is(entity)) continue;
                byte[] name = entity.getClass().getName().getBytes(UTF8);
                names.add(name);
                chosen.add(entity);
                tags.add(tag);
                size += 4 + 1 + 2 + name.length + 12;
            }
        }
        ByteBuffer out = ByteBuffer.allocate(size);
        out.putInt(epoch).putInt(chosen.size);
        for (int i = 0; i < chosen.size; i++) {
            Entity entity = chosen.get(i);
            out.putInt(assign(entity));
            out.put((byte) (int) tags.get(i));
            out.putShort((short) names.get(i).length).put(names.get(i));
            out.putFloat(entity.x).putFloat(entity.y).putFloat(entity.z);
        }
        return out.array();
    }

    /** What the joiner made of a manifest. */
    static final class Match {
        int epoch, listed, matched, outOfOrder;
        final Array<Integer> missing = new Array<Integer>();
        final Array<Entity> extra = new Array<Entity>();
    }

    /**
     * Joiner, just after loading the host's level: claims the manifest's entries in this game's lists.
     * Fills this table with what was found; reports what was not, and what of the kind nobody claimed.
     */
    Match claim(Level level, Kind kind, ByteBuffer manifest) {
        clear();
        Match match = new Match();
        match.epoch = manifest.getInt();
        int count = manifest.getInt();
        match.listed = count;
        Array<Entity>[] lists = lists(level);
        int[] from = new int[lists.length];
        IdentityHashMap<Entity, Boolean> claimed = new IdentityHashMap<Entity, Boolean>();
        for (int i = 0; i < count; i++) {
            int number = manifest.getInt();
            int tag = manifest.get();
            byte[] name = new byte[manifest.getShort()];
            manifest.get(name);
            String className = new String(name, UTF8);
            float x = manifest.getFloat(), y = manifest.getFloat(), z = manifest.getFloat();
            Array<Entity> list = tag >= 0 && tag < lists.length ? lists[tag] : null;
            if (list == null) {
                match.missing.add(number);
                continue;
            }
            // In order first: the joiner's list is the host's, give or take what Level.init did.
            int found = find(list, from[tag], list.size, className, x, y, z, claimed);
            if (found >= 0) {
                from[tag] = found + 1;
            } else {
                found = find(list, 0, list.size, className, x, y, z, claimed);
                if (found >= 0) match.outOfOrder++;
            }
            if (found < 0) {
                match.missing.add(number);
                continue;
            }
            Entity entity = list.get(found);
            claimed.put(entity, Boolean.TRUE);
            bind(number, entity);
            match.matched++;
        }
        for (Array<Entity> list : lists) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (kind.is(entity) && !claimed.containsKey(entity)) match.extra.add(entity);
            }
        }
        return match;
    }

    private static int find(Array<Entity> list, int start, int end, String className, float x, float y, float z,
                            IdentityHashMap<Entity, Boolean> claimed) {
        for (int i = start; i < end; i++) {
            Entity entity = list.get(i);
            if (claimed.containsKey(entity) || !entity.getClass().getName().equals(className)) continue;
            if (Math.abs(entity.x - x) <= SAME_PLACE && Math.abs(entity.y - y) <= SAME_PLACE && Math.abs(entity.z - z) <= SAME_PLACE) {
                return i;
            }
        }
        return -1;
    }

    /** A short name for the log: the monster's name when it has one, otherwise its class. */
    static String describe(Entity entity) {
        if (entity == null) return "nothing";
        if (entity instanceof com.interrupt.dungeoneer.entities.Monster) {
            String name = ((com.interrupt.dungeoneer.entities.Monster) entity).name;
            if (name != null && !name.isEmpty()) return name;
        }
        return entity.getClass().getSimpleName();
    }
}
