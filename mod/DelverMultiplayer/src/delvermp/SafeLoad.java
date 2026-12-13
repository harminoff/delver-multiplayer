package delvermp;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.esotericsoftware.kryo.Kryo;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.serializers.KryoSerializer;
import com.interrupt.dungeoneer.serializers.v2.LevelSerializer;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the other game sends is loaded only as the kinds of things a level, an entity or a character can hold.
 *
 * The game's loaders (its Kryo for levels and entities, its JSON for a character) make whatever class the
 * bytes name, with that class's own constructor, before anything else looks at it. Made for the game's own
 * files, they trust them; bytes from another game are not the game's own files. So every class named in what
 * the other game sends passes a gate first:
 *
 *   - the game's own classes (com.interrupt), the few of libGDX a level holds (its maths, Color, and the
 *     collections of com.badlogic.gdx.utils, not its sub-packages), and a short list of Java's own (boxed
 *     numbers, String, the plain collections);
 *   - another installed mod's own class only if it is a kind of the game's Entity (a mod's monster or item);
 *   - nothing else: not Java's other classes, not the libraries in the game's jar (Kryo, Steam, LWJGL and the
 *     rest of libGDX), not this mod's own.
 *
 * For Kryo the gate is a class loader: the game's Kryo finds a class named in the bytes through its class
 * loader, and for the time of one load (under the game's own Kryo lock) that is a loader that refuses what the
 * gate refuses, so Kryo gives up before making anything of it. Classes the game registered are written as
 * numbers and never looked up by name; classes already met in the game's own files are kept by Kryo and not
 * looked up again, and those are the game's. The JSON is read first as plain JSON (which makes nothing) and
 * every class it names checked, before the game's own reader sees it.
 *
 * A level is read only with the game's current level format: the older format's reader, which the game tries
 * when the current one fails, is a second Kryo this gate does not watch, and the host always writes the
 * current format.
 *
 * What the gate does not do: a sender can still make this game use much memory or time (a level that says it
 * holds a huge array), which can stop the game, and what the classes allowed are set to is the sender's (an
 * item with any numbers). Those are a broken or cheating partner, not someone running their code here.
 */
final class SafeLoad {
    private static final Set<String> JAVA = new HashSet<String>(Arrays.asList(
            "java.lang.String", "java.lang.Boolean", "java.lang.Byte", "java.lang.Character", "java.lang.Short",
            "java.lang.Integer", "java.lang.Long", "java.lang.Float", "java.lang.Double", "java.lang.Object",
            "java.util.ArrayList", "java.util.LinkedList", "java.util.HashMap", "java.util.LinkedHashMap",
            "java.util.HashSet", "java.util.LinkedHashSet", "java.util.TreeMap", "java.util.TreeSet",
            "java.util.EnumMap", "java.util.Arrays$ArrayList", "java.util.Collections$EmptyList",
            "java.util.Collections$EmptyMap", "java.util.Collections$EmptySet"));
    private static final String[] GDX = {"com.badlogic.gdx.math.", "com.badlogic.gdx.utils."};
    /** Never from the other game, whatever else is said here. */
    private static final String[] NEVER = {"java.", "javax.", "jdk.", "sun.", "com.sun.", "org.", "net.", "com.badlogic.",
            "com.esotericsoftware.", "com.codedisaster.", "delvermp.", "delvermods."};
    private static final int DEEPEST = 2000;

    /** Each class name decided, and what was decided (the gate is asked often, from the game's thread). */
    private static final Map<String, Boolean> decided = new ConcurrentHashMap<String, Boolean>();
    /** The last name refused, for the message. */
    private static volatile String refused;

    private SafeLoad() {
    }

    /** Whether a class of this name may be made from what the other game sent. */
    static boolean allowed(String name) {
        if (name == null) return false;
        String plain = name;
        while (plain.startsWith("[")) plain = plain.substring(1);
        if (plain.length() == 1) return true;   // an array of a primitive
        if (plain.startsWith("L") && plain.endsWith(";")) plain = plain.substring(1, plain.length() - 1);
        Boolean known = decided.get(plain);
        if (known != null) return known;
        boolean ok = decide(plain);
        decided.put(plain, ok);
        if (!ok) {
            refused = plain;
            Main.log("safe load: refused to make a " + plain + " from what the other game sent");
        } else if (Dev.on()) {
            Main.log("safe load: took the class " + plain);
        }
        return ok;
    }

    private static boolean decide(String name) {
        if (JAVA.contains(name)) return true;
        if (name.equals("com.badlogic.gdx.graphics.Color")) return true;
        for (String prefix : GDX) {
            if (name.startsWith(prefix) && name.indexOf('.', prefix.length()) < 0) return true;
        }
        if (name.startsWith("com.interrupt.")) return true;
        for (String prefix : NEVER) {
            if (name.startsWith(prefix)) return false;
        }
        // Another installed mod's class: only a kind of the game's Entity. Looked up without being run (its
        // static code runs only if it is made, and then it is one of the game's entities).
        try {
            Class<?> found = Class.forName(name, false, Entity.class.getClassLoader());
            return Entity.class.isAssignableFrom(found);
        } catch (Throwable notThere) {
            try {
                Class<?> found = Class.forName(name, false, SafeLoad.class.getClassLoader());
                return Entity.class.isAssignableFrom(found);
            } catch (Throwable notThereEither) {
                return false;
            }
        }
    }

    /** What the last refusal was, for the player: the kind of thing refused; null if nothing was refused since the last read began. */
    static String lastRefused() {
        return refused;
    }

    /** The class loader the game's Kryo uses for the time of one load: it refuses what the gate refuses. */
    private static final class Gate extends ClassLoader {
        Gate(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!allowed(name)) throw new ClassNotFoundException(name + " is not taken from another game");
            return super.loadClass(name, resolve);
        }
    }

    private static Kryo kryo;

    static Kryo kryo() throws Exception {
        if (kryo == null) {
            java.lang.reflect.Field field = LevelSerializer.class.getDeclaredField("kryo");
            field.setAccessible(true);
            kryo = (Kryo) field.get(null);
        }
        return kryo;
    }

    /** Something read with the game's Kryo, with the gate in place for that read. Call under the Kryo lock. */
    interface Read<T> {
        T read(Kryo kryo) throws Exception;
    }

    static <T> T withGate(Read<T> read) throws Exception {
        synchronized (KryoSerializer.class) {
            refused = null;
            Kryo game = kryo();
            ClassLoader was = game.getClassLoader();
            game.setClassLoader(new Gate(was));
            try {
                return read.read(game);
            } finally {
                game.setClassLoader(was);
            }
        }
    }

    /** The host's level, read with the game's current format only, through the gate. */
    static Level level(final byte[] bytes) throws Exception {
        return withGate(new Read<Level>() {
            @Override
            public Level read(Kryo kryo) {
                return LevelSerializer.loadLevel(bytes);
            }
        });
    }

    /**
     * Null if every class this JSON names (its "class" fields, which the game's reader makes) passes the
     * gate; else what was refused. The JSON is only parsed here: nothing in it is made.
     */
    static String jsonRefusal(String json) {
        refused = null;
        JsonValue root;
        try {
            root = new JsonReader().parse(json);
        } catch (Throwable unreadable) {
            return "JSON that does not read";
        }
        if (root == null) return "empty JSON";
        ArrayDeque<JsonValue> left = new ArrayDeque<JsonValue>();
        ArrayDeque<Integer> depths = new ArrayDeque<Integer>();
        left.push(root);
        depths.push(0);
        while (!left.isEmpty()) {
            JsonValue value = left.pop();
            int depth = depths.pop();
            if (depth > DEEPEST) return "JSON nested too deep";
            for (JsonValue child = value.child; child != null; child = child.next) {
                if ("class".equals(child.name) && value.isObject()) {
                    if (!child.isString() || !allowed(child.asString())) return child.isString() ? child.asString() : "a class that is not a name";
                }
                if (child.isObject() || child.isArray()) {
                    left.push(child);
                    depths.push(depth + 1);
                }
            }
        }
        return null;
    }
}
