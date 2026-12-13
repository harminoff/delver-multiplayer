package delvermp;

import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

/**
 * Who this game's player is, so a host knows a returning joiner.
 *
 * With Steam running, the player is their SteamID ("steam-" and the SteamID64) and their name is their Steam
 * name. Without Steam, it is a random id made once and kept in a small file beside the game
 * ("multiplayer-id.txt": the id on the first line, a name to show on the second, which the player may change).
 * Nothing else in the mod knows where the answers come from.
 *
 * Two games run from one folder (as the tests do) would share the file, so DELVERMP_ID_FILE names another
 * file in the same folder (a plain file name, no folders). Naming one also makes the file's id win over Steam's,
 * so two test games on one Steam account are still two players.
 *
 * The file id also goes along as an alias (alias()): a run that knew this player by it before (played by socket,
 * or before Steam was in) takes them as the same player and knows them by their Steam id from then on.
 */
final class Identity {
    static final String DEFAULT_FILE = "multiplayer-id.txt";
    private static String id, name;
    private static boolean saidBadName;

    private Identity() {
    }

    static String id() {
        String steam = steam();
        if (steam != null) return steam;
        load();
        return id;
    }

    static String name() {
        if (steam() != null) return Steam.identityName();
        load();
        return name;
    }

    /** The file's id when the player is known by Steam's, so a run that knew them by the file's still does; else "". */
    static String alias() {
        if (steam() == null) return "";
        load();
        return id;
    }

    /** Whether the name is Steam's, which the player changes in Steam and not here. */
    static boolean fromSteam() {
        return steam() != null;
    }

    /** A new name to show to others, kept in the identity file. Nothing changes when Steam names the player. */
    static synchronized void rename(String wanted) {
        if (fromSteam()) return;
        load();
        String clean = cleanName(wanted);
        if (clean.isEmpty() || clean.equals(name)) return;
        name = clean;
        File file = new File(fileName());
        try {
            Files.write(file.toPath(), (id + "\n" + name + "\n").getBytes("UTF-8"));
            Main.log("this player is now called \"" + name + "\" (" + file.getName() + ")");
        } catch (Throwable unwritable) {
            Main.log("could not keep the new name in " + file + " (it lasts until the game closes): " + unwritable);
        }
    }

    static boolean isSteam(String candidate) {
        return candidate != null && candidate.startsWith("steam-");
    }

    /** The Steam identity, when Steam is up and no identity file was named (tests on one Steam account name one). */
    private static String steam() {
        String named = System.getenv("DELVERMP_ID_FILE");
        if (named != null && !named.trim().isEmpty()) return null;
        return Steam.identity();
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

    /** The identity file's name (Settings names its own after it). */
    static String fileName() {
        String named = System.getenv("DELVERMP_ID_FILE");
        if (named != null && named.trim().matches("[A-Za-z0-9_.\\-]{1,64}") && !named.trim().startsWith(".")) return named.trim();
        if (named != null && !named.trim().isEmpty() && !saidBadName) {
            saidBadName = true;
            Main.log("DELVERMP_ID_FILE must be a plain file name; using " + DEFAULT_FILE);
        }
        return DEFAULT_FILE;
    }
}
