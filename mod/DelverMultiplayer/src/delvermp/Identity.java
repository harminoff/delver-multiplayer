package delvermp;

import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

/**
 * Who this game's player is, so a host knows a returning joiner. Until Steam is in, it is a random id made
 * once and kept in a small file beside the game ("multiplayer-id.txt": the id on the first line, a name to
 * show on the second, which the player may change). A Steam id can replace this class's two answers later;
 * nothing else in the mod knows where they come from.
 *
 * Two games run from one folder (as the tests do) would share the file, so DELVERMP_ID_FILE names another
 * file in the same folder (a plain file name, no folders).
 */
final class Identity {
    static final String DEFAULT_FILE = "multiplayer-id.txt";
    private static String id, name;

    private Identity() {
    }

    static String id() {
        load();
        return id;
    }

    static String name() {
        load();
        return name;
    }

    /** What a host accepts as an id: letters, digits and dashes, 8 to 64 of them (a UUID, or later a Steam id). */
    static boolean valid(String candidate) {
        return candidate != null && candidate.matches("[A-Za-z0-9\\-]{8,64}");
    }

    /** A name as shown to others: printable, at most 32 characters. */
    static String cleanName(String candidate) {
        if (candidate == null) return "";
        String clean = candidate.replaceAll("[^\\p{L}\\p{N} _\\-.']", "").trim();
        return clean.length() > 32 ? clean.substring(0, 32) : clean;
    }

    private static synchronized void load() {
        if (id != null) return;
        File file = new File(fileName());
        try {
            if (file.isFile()) {
                String[] lines = new String(Files.readAllBytes(file.toPath()), "UTF-8").split("\\r?\\n");
                String read = lines.length > 0 ? lines[0].trim() : "";
                if (valid(read)) {
                    id = read;
                    name = cleanName(lines.length > 1 ? lines[1] : "");
                }
            }
        } catch (Throwable unreadable) {
            Main.log("could not read " + file + ": " + unreadable);
        }
        if (id == null) {
            id = UUID.randomUUID().toString();
            name = "";
            try {
                Files.write(file.toPath(), (id + "\nPlayer " + id.substring(0, 4) + "\n").getBytes("UTF-8"));
                Main.log("made this game's multiplayer identity in " + file);
            } catch (Throwable unwritable) {
                Main.log("could not keep this game's identity in " + file + " (it lasts until the game closes): " + unwritable);
            }
        }
        if (name.isEmpty()) name = "Player " + id.substring(0, 4);
        Main.log("multiplayer identity " + id + " (\"" + name + "\") from " + file.getName());
    }

    private static String fileName() {
        String named = System.getenv("DELVERMP_ID_FILE");
        if (named != null && named.trim().matches("[A-Za-z0-9_.\\-]{1,64}") && !named.trim().startsWith(".")) return named.trim();
        if (named != null && !named.trim().isEmpty()) Main.log("DELVERMP_ID_FILE must be a plain file name; using " + DEFAULT_FILE);
        return DEFAULT_FILE;
    }
}
