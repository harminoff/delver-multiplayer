package delvermp;

import com.interrupt.api.steam.workshop.WorkshopModData;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.ModManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The mod check (from 0.5.0, protocol 6): every player in a run must have the same mods that change the game.
 *
 * The game's own mods are every folder under mods/ and every Workshop item the player subscribes to (the game's
 * ModManager finds them; save/modslist.dat says which are switched off, missing meaning on). Each is looked at
 * once a start, by its files:
 *
 *   counted ("changes the game")  code: java/main.txt and the .class and .jar files under java/ (what the
 *                       code mod loader uses; an author's sources and build leftovers there are not counted);
 *                       anything under data/ (items, monsters, entities, the game's own settings, tiles, the HUD,
 *                       dungeons, messages, excludes...), under generator/, levels/ or maps/; and any .dat, .bin
 *                       or .json file elsewhere (data, or a level a mod's data may name: the game reads levels as
 *                       .bin and .json). Not counted: modInfo.json; levels' *-splash.bin (the scenes behind the
 *                       title, death and win screens); inside data/, spritesheets.dat, walltextures.dat,
 *                       shaders.dat, strings.dat and splash.dat (what pictures, shaders and words look like); and
 *                       pictures, sounds and fonts.
 *   only for this player  a mod with nothing counted: pictures, textures, sounds, music, shaders, fonts,
 *                       meshes, words. Also Delver HD (a code mod that only changes how things are drawn) and
 *                       this mod itself, by their Workshop ids or the class their java/main.txt starts.
 *
 * A counted mod is known by its Workshop id (from its modInfo.json, or the Workshop folder's name), or else by
 * "local:" and its folder's name; shown by its modInfo title or folder name; and told apart from another
 * version of itself by a hash of its counted files (their names and contents, 12 hex digits). No path is ever
 * sent: a folder's full path can hold the Windows user name.
 *
 * The rule: a joiner's counted mods that are switched on must be the host's, the same ids with the same hashes.
 * The joiner's HELLO carries its list (text, below); the host sends its own (Link.MODS) before its answer, so
 * a refused joiner can show the player, mod by mod, what to do (Menu's Mods page). The Steam lobby carries a
 * signature of the host's list, and the list itself, so the friends and public lists can say "needs other mods"
 * before anyone connects.
 *
 * When a switch takes effect. Code is loaded once, when Delver starts (the code mod loader), so a code mod
 * switched on or off waits for a restart. The game reads a data mod's items, monsters, entities, HUD, player,
 * dungeons and generator themes each time a run starts or a level is made, from the mods switched on at that
 * moment; but data/game.dat and data/tiles.dat, and the definitions of pictures and words (spritesheets.dat,
 * walltextures.dat, shaders.dat, strings.dat), only when Delver starts, and data/excludes.dat adds to a list the
 * game never empties. So a data mod switched on waits for a restart if it has any of the start-only files, and one
 * switched off if it has game.dat, tiles.dat or excludes.dat; any other switch of a data mod counts from the next
 * run. What waits is judged against what this game started with (the counted mods, their switches and hashes,
 * kept once at the start): a mod that changed on disk since (a Steam update, an edited folder), went away
 * (unsubscribed) or arrived (a finished download) counts as switched, and is logged. A folder is looked at again
 * when its files change (their number, sizes and newest time, checked every few seconds). While anything waits for
 * a restart this game neither hosts nor joins (whyNotNow), so the list a game sends is always what it plays with.
 * Nor does it host with more than MOST counted mods, a list no joiner would take.
 *
 * While a co-op run is being played here (live), the game is never asked to look for its mods again: a Workshop
 * download that finishes then joins nothing until the run is over.
 *
 * Text form of a list (a HELLO, Link.MODS, the lobby's "modlist", the run's mods.txt): one line a mod,
 * "id TAB hash TAB name", lines joined by a newline. parse() takes one only if it has at most MOST lines, each
 * of three parts, a valid id and hash; names are cleaned and cut short. Anything else is an IOException,
 * never more.
 *
 * Test options (Dev): modsoff=NAME+NAME switches those mod folders off in this game's memory only (never
 * written to save/modslist.dat; a switch made on the Mods page is); modsgone=NAME+NAME makes this game behave
 * as if those folders were not there at all; modsgarbage sends a broken list (joiner: in its HELLO; host: as
 * Link.MODS).
 */
final class Mods {
    /** This mod's own Workshop item, and Delver HD's: neither is ever counted. */
    static final long THIS_MOD = 3855135530L, DELVER_HD = 3848328436L;
    /** The most mods a list may hold, and how long its parts may be. */
    static final int MOST = 64, NAME_LONGEST = 40, LOCAL_LONGEST = 40, HASH_LENGTH = 12;
    /** The longest list text read (in characters); far more than MOST lines need. */
    static final int TEXT_LONGEST = 16000;
    /** A list longer than this is not put in the Steam lobby (only its signature is). */
    static final int LOBBY_LONGEST = 4000;
    private static final int FILES_MOST = 20000;
    private static final long BYTES_MOST = 256L * 1024 * 1024;

    private static final Set<String> ART_DATA = new HashSet<String>(Arrays.asList(
            "spritesheets.dat", "walltextures.dat", "shaders.dat", "strings.dat", "splash.dat"));
    private static final Set<String> START_ONLY = new HashSet<String>(Arrays.asList(
            "game.dat", "tiles.dat", "spritesheets.dat", "walltextures.dat", "shaders.dat", "strings.dat"));
    /** Data a mod switched off leaves behind until Delver starts again. */
    private static final Set<String> STAYS_AFTER_OFF = new HashSet<String>(Arrays.asList("game.dat", "tiles.dat", "excludes.dat"));
    /** How often a mod folder is looked at for changed files, in milliseconds. */
    private static final long LOOK_AGAIN = 4000L;
    private static final Set<String> PLAY_FOLDERS = new HashSet<String>(Arrays.asList("generator", "levels", "maps"));
    private static final Set<String> LOOKS = new HashSet<String>(Arrays.asList(
            "png", "jpg", "jpeg", "gif", "bmp", "tga", "psd", "ogg", "mp3", "wav", "fnt", "ttf", "otf", "glsl", "vert", "frag"));

    /** One mod folder this game has, as looked at once (its switch is read from the game each time). */
    static final class Installed {
        final String path;
        String id = "", name = "", hash = "";
        /** It has counted files; it has code; files read only when Delver starts; data that stays after it is switched off. */
        boolean gameplay, code, startOnly, staysAfterOff;
        /** Its files' number, sizes and newest time when looked at, and when that was last checked. */
        String stamp = "";
        long checked;
        /** This mod itself, or Delver HD. */
        boolean ours, hd;
        int files;

        Installed(String path) {
            this.path = path;
        }

        boolean on() {
            ModManager mods = Game.modManager;
            return mods == null || mods.checkIfModIsEnabled(path);
        }

        /** Whether everyone needs it: it changes the game and is neither this mod nor Delver HD. */
        boolean counted() {
            return gameplay && !ours && !hd;
        }

        Entry entry() {
            return new Entry(id, hash, name);
        }
    }

    /** One mod of a list as sent: its id, the hash of its counted files and its name. */
    static final class Entry {
        final String id, hash, name;

        Entry(String id, String hash, String name) {
            this.id = id;
            this.hash = hash;
            this.name = name;
        }

        String key() {
            return id + ":" + hash;
        }

        /** The Workshop item, or 0 for a mod that is not on the Workshop. */
        long workshopId() {
            return workshopIdOf(id);
        }

        @Override
        public String toString() {
            return name + " (" + id + ", " + hash + ")";
        }
    }

    /** What the Mods page shows for one mod, against the host's list. */
    enum Kind { HAVE, SWITCHED_OFF, MISSING, OTHER_VERSION, EXTRA }

    static final class Row {
        final Kind kind;
        /** The host's entry (null for EXTRA); this game's folder (null for MISSING). */
        final Entry host;
        final Installed mine;

        Row(Kind kind, Entry host, Installed mine) {
            this.kind = kind;
            this.host = host;
            this.mine = mine;
        }

        String name() {
            return host != null ? host.name : mine.name;
        }
    }

    private static final Map<String, Installed> looked = new HashMap<String, Installed>();
    /** Each mod folder's switch when this game started (after the test options): what its code was loaded with. */
    private static final Map<String, Boolean> atStart = new HashMap<String, Boolean>();
    /** Each mod folder as looked at when this game started: its hash and files then. */
    private static final Map<String, Installed> startLook = new HashMap<String, Installed>();
    /** Changes since the start already logged (once each). */
    private static final Set<String> changesLogged = new HashSet<String>();
    /** A co-op run is being played here: the game is not asked to look for its mods again. */
    private static boolean live;
    /** modsoff: the folders switched off in memory only, with what the game's list said before (null: nothing). */
    private static final Map<String, Boolean> testOff = new LinkedHashMap<String, Boolean>();
    /** modsgone: folders this game treats as not there. */
    private static final Set<String> gone = new HashSet<String>();
    private static boolean started;

    private Mods() {
    }

    // Starting

    /** Main, every frame: once the game has its list of mods, the test options, a look at every mod, a log line. */
    static void frame() {
        if (started) {
            laterTestSwitch();
            return;
        }
        ModManager mods = Game.modManager;
        if (mods == null || mods.modsFound == null) return;
        started = true;
        startedAt = System.currentTimeMillis();
        try {
            boolean changed = testSwitch(mods, "modsoff", Dev.value("modsoff"), false) | testSwitch(mods, "modsgone", Dev.value("modsgone"), true);
            if (changed) mods.refresh();
            for (String path : allPaths()) atStart.put(path, mods.checkIfModIsEnabled(path));
            long began = System.currentTimeMillis();
            for (Installed mod : installed()) startLook.put(mod.path, mod);
            List<String> counted = new ArrayList<String>(), others = new ArrayList<String>();
            for (Installed mod : installed()) {
                if (mod.ours) continue;
                String said = mod.name + (mod.on() ? "" : " (off)");
                if (mod.counted()) counted.add(said + " [" + mod.id + ", " + mod.hash + (mod.code ? ", code" : "") + "]");
                else others.add(said + (mod.hd ? " [Delver HD]" : ""));
            }
            Main.log("mods: changes the game: " + (counted.isEmpty() ? "none" : counted) + "; only for this player: " + (others.isEmpty() ? "none" : others)
                    + " (looked at in " + (System.currentTimeMillis() - began) + " ms)");
            Main.log("mods: this game's list for the mod check: " + describe(counted()) + " (signature " + signature(counted()) + ")");
        } catch (Throwable problem) {
            Main.log("mods: could not look at the mods: " + problem.getClass().getSimpleName());
        }
    }

    private static long startedAt;
    private static boolean laterDone;

    /** modsoffat=T:NAME+NAME: those folders switched off in memory T seconds after the start, as a player might in the game's own Mods menu. */
    private static void laterTestSwitch() {
        if (laterDone) return;
        String said = Dev.value("modsoffat");
        if (said == null) {
            laterDone = true;
            return;
        }
        int colon = said.indexOf(':');
        if (colon < 0) {
            laterDone = true;
            return;
        }
        float seconds;
        try {
            seconds = Float.parseFloat(said.substring(0, colon));
        } catch (NumberFormatException bad) {
            laterDone = true;
            return;
        }
        if (System.currentTimeMillis() - startedAt < seconds * 1000f) return;
        laterDone = true;
        ModManager mods = Game.modManager;
        if (mods == null) return;
        if (testSwitch(mods, "modsoffat", said.substring(colon + 1), false)) {
            if (!live) mods.refresh();
            Main.log("mods: this game's list for the mod check is now " + describe(counted()));
        }
    }

    /** modsoff or modsgone: the folders named switched off in memory. True if any was. */
    private static boolean testSwitch(ModManager mods, String option, String names, boolean hide) {
        if (names == null || names.trim().isEmpty()) return false;
        boolean any = false;
        Map<String, Boolean> list = enabledList();
        for (String name : names.split("\\+")) {
            for (String path : allPaths()) {
                if (!new File(path).getName().equalsIgnoreCase(name.trim())) continue;
                if (!testOff.containsKey(path)) testOff.put(path, list == null ? null : list.get(path));
                mods.setEnabled(path, false);
                if (hide) gone.add(path);
                any = true;
                Main.log("mods: test option " + option + ": " + new File(path).getName() + (hide ? " is treated as not there" : " is switched off in this game's memory only"));
            }
        }
        return any;
    }

    /** The game's own list of switches (a private field of its ModManager), or null. */
    @SuppressWarnings("unchecked")
    private static Map<String, Boolean> enabledList() {
        try {
            Field field = ModManager.class.getDeclaredField("modsEnabled");
            field.setAccessible(true);
            return (Map<String, Boolean>) field.get(Game.modManager);
        } catch (Throwable problem) {
            return null;
        }
    }

    private static List<String> allPaths() {
        List<String> paths = new ArrayList<String>();
        ModManager mods = Game.modManager;
        if (mods == null || mods.getAllMods() == null) return paths;
        for (String path : mods.getAllMods()) {
            if (path != null && !path.equals(".")) paths.add(path);
        }
        return paths;
    }

    // What this game has

    /** Every mod folder this game has (not the base game), each looked at once. */
    static List<Installed> installed() {
        List<Installed> all = new ArrayList<Installed>();
        long now = System.currentTimeMillis();
        for (String path : allPaths()) {
            if (gone.contains(path)) continue;
            Installed mod = looked.get(path);
            // Not while a run is played: walking every mod's folder (a texture pack holds thousands of files) would
            // stall a frame now and then, and nothing may change the run's mods then anyway.
            if (mod != null && !live && now - mod.checked > LOOK_AGAIN) {
                mod.checked = now;
                if (!stamp(new File(path)).equals(mod.stamp)) mod = null;
            }
            if (mod == null) {
                mod = look(path);
                mod.checked = now;
                looked.put(path, mod);
            }
            all.add(mod);
        }
        Collections.sort(all, new Comparator<Installed>() {
            @Override
            public int compare(Installed a, Installed b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return all;
    }

    /** The counted mods switched on: the list this game is checked by, sorted. */
    static List<Entry> counted() {
        List<Entry> list = new ArrayList<Entry>();
        Set<String> keys = new HashSet<String>();
        for (Installed mod : installed()) {
            if (mod.counted() && mod.on() && keys.add(mod.entry().key())) list.add(mod.entry());
        }
        sort(list);
        return list;
    }

    /** Main, every frame: whether a co-op run is being played here. */
    static void live(boolean playing) {
        live = playing;
    }

    /**
     * Asks the game to look for mod folders again (a Workshop item that arrived), as its own Mods menu does. Never
     * while a co-op run is played here: a new folder would join the run's game in the middle.
     */
    static void refresh() {
        ModManager mods = Game.modManager;
        if (mods == null || live) return;
        try {
            mods.refresh();
        } catch (Throwable problem) {
            Main.log("mods: the game could not look for its mods again: " + problem.getClass().getSimpleName());
        }
    }

    /**
     * What waits for a restart of Delver (see the class comment), a few words a mod ("X was switched on", "X
     * changed"); empty when nothing does.
     * Only counted mods: a switch of one only for this player changes nothing for anyone else.
     */
    static List<String> waitingForRestart() {
        List<String> waiting = new ArrayList<String>();
        if (!started) return waiting;
        Map<String, Installed> now = new LinkedHashMap<String, Installed>();
        for (Installed mod : installed()) now.put(mod.path, mod);
        Set<String> paths = new java.util.TreeSet<String>(startLook.keySet());
        paths.addAll(now.keySet());
        for (String path : paths) {
            Installed then = startLook.get(path), current = now.get(path);
            boolean thenOn = then != null && then.counted() && Boolean.TRUE.equals(atStart.get(path));
            boolean nowOn = current != null && current.counted() && current.on();
            String name = current != null ? current.name : then.name;
            boolean needs;
            String what;
            if (thenOn && nowOn) {
                if (current.hash.equals(then.hash)) continue;
                logOnce(path + ":" + current.hash, name + " changed on disk since Delver started (" + then.hash + " to " + current.hash + ")");
                needs = then.code || current.code || then.startOnly || current.startOnly || then.staysAfterOff;
                what = name + " changed";
            } else if (thenOn) {
                boolean away = current == null || !current.counted();
                if (away) logOnce(path + ":gone", name + " is gone since Delver started");
                needs = then.code || then.staysAfterOff;
                what = name + (away ? " is gone" : " was switched off");
            } else if (nowOn) {
                if (then == null) logOnce(path + ":new", name + " arrived since Delver started");
                needs = current.code || current.startOnly;
                what = name + (then == null ? " arrived" : " was switched on");
            } else {
                continue;
            }
            if (needs) waiting.add(what);
        }
        return waiting;
    }

    private static void logOnce(String key, String said) {
        if (changesLogged.add(key)) Main.log("mods: " + said);
    }

    /** What to tell the player while a switch waits for a restart, or null when none does. */
    static String restartText() {
        List<String> waiting = waitingForRestart();
        if (waiting.isEmpty()) return null;
        return "Restart Delver first: " + Session.names(waiting) + " since it started";
    }

    /**
     * Why this game may not host or join now, or null: a switch waits for a restart, or it has more mods that change
     * the game than a list may hold.
     */
    static String whyNotNow() {
        String restart = restartText();
        if (restart != null) return restart;
        int count = counted().size();
        if (count > MOST) return "You have " + count + " mods that change the game, more than the " + MOST + " a list can hold: switch some off first";
        return null;
    }

    /** Whether switching this mod now would need a restart to take effect. */
    static boolean needsRestart(Installed mod, boolean on) {
        return mod.code || (on ? mod.startOnly : mod.staysAfterOff);
    }

    /**
     * Switches a mod on or off the game's own way (as its Mods menu does: setEnabled, refresh, and the list saved
     * in save/modslist.dat). Never this mod itself. False when not done.
     */
    static boolean setOn(Installed mod, boolean on) {
        ModManager mods = Game.modManager;
        if (mods == null || mod == null || mod.ours) return false;
        // From now on it is the player's own choice, saved like any other.
        testOff.remove(mod.path);
        mods.setEnabled(mod.path, on);
        refresh();
        save(mods);
        Main.log("mods: " + mod.name + " switched " + (on ? "on" : "off") + (needsRestart(mod, on) ? "; it takes effect when Delver is started again" : "; it counts from the next run")
                + ". This game's list is now " + describe(counted()));
        return true;
    }

    /** The game saves its list of switches; test switches (modsoff) are left out of what it writes. */
    private static void save(ModManager mods) {
        Map<String, Boolean> list = enabledList();
        Map<String, Boolean> now = new HashMap<String, Boolean>();
        if (list != null) {
            for (Map.Entry<String, Boolean> test : testOff.entrySet()) {
                now.put(test.getKey(), list.get(test.getKey()));
                if (test.getValue() == null) list.remove(test.getKey());
                else list.put(test.getKey(), test.getValue());
            }
        }
        try {
            mods.saveModsEnabledList();
        } finally {
            if (list != null) {
                for (Map.Entry<String, Boolean> back : now.entrySet()) {
                    if (back.getValue() == null) list.remove(back.getKey());
                    else list.put(back.getKey(), back.getValue());
                }
            }
        }
    }

    // Looking at one mod

    private static Installed look(String path) {
        Installed mod = new Installed(path);
        File folder = new File(path);
        String folderName = folder.getName();
        long workshop = 0L;
        String title = null;
        try {
            WorkshopModData data = Game.modManager == null ? null : Game.modManager.getDataForMod(path);
            if (data != null) {
                workshop = data.workshopId;
                title = data.title;
            }
        } catch (Throwable unreadable) {
            // no modInfo.json, or one the game cannot read: known by its folder
        }
        if (workshop <= 0L && !path.replace('\\', '/').startsWith("mods/") && folderName.matches("[0-9]{1,19}")) {
            workshop = Long.parseLong(folderName);
        }
        mod.id = workshop > 0L ? String.valueOf(workshop) : "local:" + localName(folderName);
        String shown = cleanName(title != null && !title.trim().isEmpty() ? title : folderName);
        mod.name = shown.isEmpty() ? mod.id : shown;
        mod.stamp = stamp(folder);
        mod.ours = workshop == THIS_MOD || new File(folder, "java/delvermp").isDirectory() || mainNames(folder, "delvermp.");
        mod.hd = workshop == DELVER_HD || mainNames(folder, "hddelver.");
        List<String> counted = new ArrayList<String>();
        walk(folder, "", counted, mod, new int[1]);
        mod.gameplay = !counted.isEmpty();
        if (mod.counted()) mod.hash = hash(folder, counted);
        mod.files = counted.size();
        return mod;
    }

    /** Whether the mod's java/main.txt starts a class of this package. */
    private static boolean mainNames(File folder, String prefix) {
        File main = new File(folder, "java/main.txt");
        if (!main.isFile() || main.length() > 64 * 1024) return false;
        try {
            for (String line : new String(Files.readAllBytes(main.toPath()), "UTF-8").split("\\r?\\n")) {
                if (line.trim().startsWith(prefix)) return true;
            }
        } catch (IOException unreadable) {
            // not ours
        }
        return false;
    }

    /** Collects the counted files under a folder (paths relative to the mod, with forward slashes). */
    private static void walk(File folder, String relative, List<String> counted, Installed mod, int[] seen) {
        File[] children = folder.listFiles();
        if (children == null) return;
        Arrays.sort(children);
        for (File child : children) {
            if (++seen[0] > FILES_MOST) return;
            if (Files.isSymbolicLink(child.toPath())) continue;
            String name = relative.isEmpty() ? child.getName() : relative + "/" + child.getName();
            if (child.isDirectory()) {
                walk(child, name, counted, mod, seen);
            } else if (counts(name, mod)) {
                counted.add(name);
            }
        }
    }

    /** Whether a file of a mod changes the game (see the class comment); notes code, game.dat and start-only files. */
    private static boolean counts(String relative, Installed mod) {
        String lower = relative.toLowerCase(Locale.ROOT);
        int slash = lower.indexOf('/');
        String top = slash < 0 ? "" : lower.substring(0, slash);
        String rest = slash < 0 ? lower : lower.substring(slash + 1);
        String last = lower.substring(lower.lastIndexOf('/') + 1);
        int dot = last.lastIndexOf('.');
        String extension = dot < 0 ? "" : last.substring(dot + 1);
        if (top.isEmpty() && (last.equals("modinfo.json") || last.equals("mod_info.json") || last.startsWith("modpreview."))) return false;
        if (top.equals("java")) {
            // What the code mod loader uses: main.txt names the classes to start; the folder is on the class path.
            boolean used = rest.equals("main.txt") || extension.equals("class") || extension.equals("jar");
            if (used) mod.code = true;
            return used;
        }
        if (top.equals("data")) {
            if (START_ONLY.contains(rest)) mod.startOnly = true;
            if (STAYS_AFTER_OFF.contains(rest)) mod.staysAfterOff = true;
            return !ART_DATA.contains(rest) && !LOOKS.contains(extension);
        }
        if (top.equals("levels") && last.endsWith("-splash.bin")) return false;
        if (PLAY_FOLDERS.contains(top)) return true;
        return extension.equals("dat") || extension.equals("bin") || extension.equals("json");
    }

    /** The counted file hash() is reading, for its log line. */
    private static String reading = "";

    /** A folder's files as a short stamp: how many, their sizes and the newest time. "gone" when it is not there. */
    private static String stamp(File folder) {
        if (!folder.isDirectory()) return "gone";
        long[] sums = new long[3];
        stampWalk(folder, sums, new int[1]);
        return sums[0] + "/" + sums[1] + "/" + sums[2];
    }

    private static void stampWalk(File folder, long[] sums, int[] seen) {
        File[] children = folder.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (++seen[0] > FILES_MOST) return;
            if (Files.isSymbolicLink(child.toPath())) continue;
            if (child.isDirectory()) {
                stampWalk(child, sums, seen);
            } else {
                sums[0]++;
                sums[1] += child.length();
                sums[2] = Math.max(sums[2], child.lastModified());
            }
        }
    }

    /** 12 hex digits of SHA-1 over the counted files: each one's name, then its bytes (past BYTES_MOST, its length). */
    private static String hash(File folder, List<String> counted) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            List<String> sorted = new ArrayList<String>(counted);
            Collections.sort(sorted, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    return a.toLowerCase(Locale.ROOT).compareTo(b.toLowerCase(Locale.ROOT));
                }
            });
            long read = 0L;
            byte[] buffer = new byte[64 * 1024];
            for (String name : sorted) {
                reading = name;
                File file = new File(folder, name);
                digest.update(name.toLowerCase(Locale.ROOT).getBytes("UTF-8"));
                digest.update((byte) 0);
                if (read + file.length() > BYTES_MOST) {
                    digest.update(String.valueOf(file.length()).getBytes("UTF-8"));
                    continue;
                }
                InputStream in = new FileInputStream(file);
                try {
                    for (int got = in.read(buffer); got > 0; got = in.read(buffer)) {
                        digest.update(buffer, 0, got);
                        read += got;
                    }
                } finally {
                    in.close();
                }
                digest.update((byte) 0);
            }
            return hex(digest.digest()).substring(0, HASH_LENGTH);
        } catch (Exception problem) {
            // Never the full path (it can hold the Windows user name): the mod's folder and the file inside it.
            Main.log("mods: could not read " + folder.getName() + "/" + reading + " (" + problem.getClass().getSimpleName() + "); it is checked by the names of its files only");
            return hex(sha1(String.valueOf(counted))).substring(0, HASH_LENGTH);
        }
    }

    // Lists

    /** The text form of a list (see the class comment). */
    static String text(List<Entry> list) {
        StringBuilder text = new StringBuilder();
        for (Entry entry : list) {
            if (text.length() > 0) text.append('\n');
            text.append(entry.id).append('\t').append(entry.hash).append('\t').append(entry.name);
        }
        return text.toString();
    }

    /** A list in text form, checked part by part; an IOException saying what is wrong with it otherwise. */
    static List<Entry> parse(String text) throws IOException {
        if (text == null) throw new IOException("no list");
        if (text.length() > TEXT_LONGEST) throw new IOException("a list of " + text.length() + " characters");
        List<Entry> list = new ArrayList<Entry>();
        if (text.isEmpty()) return list;
        String[] lines = text.split("\n", -1);
        if (lines.length > MOST) throw new IOException("a list of " + lines.length + " mods (at most " + MOST + ")");
        Set<String> keys = new HashSet<String>();
        for (String line : lines) {
            String[] parts = line.split("\t", -1);
            if (parts.length != 3) throw new IOException("a line of " + parts.length + " parts");
            String id = parts[0], hash = parts[1];
            if (!validId(id)) throw new IOException("not a mod's id: " + printable(id));
            if (!hash.matches("[0-9a-f]{" + HASH_LENGTH + "}")) throw new IOException("not a hash: " + printable(hash));
            String name = cleanName(parts[2]);
            Entry entry = new Entry(id, hash, name.isEmpty() ? id : name);
            if (keys.add(entry.key())) list.add(entry);
        }
        sort(list);
        return list;
    }

    static boolean validId(String id) {
        return id != null && (id.matches("[0-9]{1,19}") && workshopIdOf(id) > 0L || id.matches("local:[A-Za-z0-9 _.\\-+()']{1," + LOCAL_LONGEST + "}"));
    }

    private static long workshopIdOf(String id) {
        if (id == null || !id.matches("[0-9]{1,19}")) return 0L;
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException tooBig) {
            return 0L;
        }
    }

    private static void sort(List<Entry> list) {
        Collections.sort(list, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return a.key().compareTo(b.key());
            }
        });
    }

    /** Whether two lists hold the same mods in the same versions. */
    static boolean same(List<Entry> a, List<Entry> b) {
        return keys(a).equals(keys(b));
    }

    private static Set<String> keys(List<Entry> list) {
        Set<String> keys = new HashSet<String>();
        for (Entry entry : list) keys.add(entry.key());
        return keys;
    }

    private static Set<String> ids(List<Entry> list) {
        Set<String> ids = new HashSet<String>();
        for (Entry entry : list) ids.add(entry.id);
        return ids;
    }

    /** 12 hex digits standing for a whole list (the lobby's "mods"): "none" for an empty one. */
    static String signature(List<Entry> list) {
        if (list.isEmpty()) return "none";
        List<String> keys = new ArrayList<String>(keys(list));
        Collections.sort(keys);
        StringBuilder all = new StringBuilder();
        for (String key : keys) all.append(key).append('\n');
        return hex(sha1(all.toString())).substring(0, HASH_LENGTH);
    }

    /** For the log: "A (id, hash), B (...)" or "none". */
    static String describe(List<Entry> list) {
        return list.isEmpty() ? "none" : list.toString();
    }

    /**
     * Host: why a joiner with this list may not join, or null when it has the host's mods. Says what differs,
     * from the joiner's side, short enough for one refusal.
     */
    static String refusal(List<Entry> host, List<Entry> joiner) {
        if (same(host, joiner)) return null;
        Set<String> joinerIds = ids(joiner), hostIds = ids(host), joinerKeys = keys(joiner);
        List<String> missing = new ArrayList<String>(), other = new ArrayList<String>(), extra = new ArrayList<String>();
        for (Entry entry : host) {
            if (!joinerIds.contains(entry.id)) missing.add(entry.name);
            else if (!joinerKeys.contains(entry.key())) other.add(entry.name);
        }
        for (Entry entry : joiner) {
            if (!hostIds.contains(entry.id)) extra.add(entry.name);
        }
        // No semicolons: the game's font has none.
        StringBuilder why = new StringBuilder("Your mods are not the host's.");
        if (!missing.isEmpty()) why.append(" Missing: ").append(Session.names(missing)).append('.');
        if (!other.isEmpty()) why.append(" Another version: ").append(Session.names(other)).append('.');
        if (!extra.isEmpty()) why.append(" The host does not use: ").append(Session.names(extra)).append('.');
        String said = why.toString();
        return said.length() > 190 ? said.substring(0, 187) + "..." : said;
    }

    /** The host's list against what this game has: a row for each of the host's mods, then this game's extra ones. */
    static List<Row> compare(List<Entry> host) {
        List<Installed> mine = new ArrayList<Installed>();
        for (Installed mod : installed()) {
            if (mod.counted()) mine.add(mod);
        }
        List<Row> rows = new ArrayList<Row>();
        Set<Installed> accounted = new HashSet<Installed>();
        for (Entry wanted : host) {
            Installed exact = null, sameId = null;
            for (Installed mod : mine) {
                if (!mod.id.equals(wanted.id)) continue;
                if (mod.hash.equals(wanted.hash)) {
                    if (exact == null || mod.on()) exact = mod;
                } else if (sameId == null || mod.on()) {
                    sameId = mod;
                }
            }
            if (exact != null) {
                rows.add(new Row(exact.on() ? Kind.HAVE : Kind.SWITCHED_OFF, wanted, exact));
                accounted.add(exact);
            } else if (sameId != null) {
                rows.add(new Row(Kind.OTHER_VERSION, wanted, sameId));
                accounted.add(sameId);
            } else {
                rows.add(new Row(Kind.MISSING, wanted, null));
            }
        }
        for (Installed mod : mine) {
            if (mod.on() && !accounted.contains(mod)) rows.add(new Row(Kind.EXTRA, null, mod));
        }
        return rows;
    }

    /** For a saved run played with one list and now hosted with another: what changed, a line a mod. */
    static List<String> changes(List<Entry> before, List<Entry> now) {
        List<String> lines = new ArrayList<String>();
        Set<String> beforeIds = ids(before), nowIds = ids(now), beforeKeys = keys(before);
        for (Entry entry : now) {
            if (!beforeIds.contains(entry.id)) lines.add("Now on: " + entry.name);
            else if (!beforeKeys.contains(entry.key())) lines.add("Another version now: " + entry.name);
        }
        for (Entry entry : before) {
            if (!nowIds.contains(entry.id)) lines.add("Now off: " + entry.name);
        }
        return lines;
    }

    /**
     * For a test (modsgarbage): a list no game would send. modsgarbage=short: one line with a control character in
     * its id and no hash; otherwise MOST + 6 such lines.
     */
    static String garbage() {
        if ("short".equals(Dev.value("modsgarbage"))) return "local:\u0007bad\tnot-a-hash\t\u0000<junk>";
        StringBuilder bad = new StringBuilder();
        for (int i = 0; i < MOST + 6; i++) bad.append(i == 0 ? "" : "\n").append("local:\u0007bad\tnot-a-hash\t\u0000<junk>");
        return bad.toString();
    }

    // Small helpers

    /** A name to show: no control characters, no < or > (the game's font draws them as icons), not too long. */
    static String cleanName(String name) {
        if (name == null) return "";
        String clean = name.replaceAll("[\\p{Cntrl}<>\\[\\]{}\\\\]", "").replaceAll("\\s+", " ").trim();
        return clean.length() > NAME_LONGEST ? clean.substring(0, NAME_LONGEST).trim() : clean;
    }

    private static String localName(String folder) {
        String clean = folder.replaceAll("[^A-Za-z0-9 _.\\-+()']", "_").trim();
        if (clean.isEmpty()) clean = "_";
        return clean.length() > LOCAL_LONGEST ? clean.substring(0, LOCAL_LONGEST) : clean;
    }

    private static String printable(String text) {
        String clean = text.replaceAll("\\p{Cntrl}", "?");
        return clean.length() > 30 ? clean.substring(0, 30) + "..." : clean;
    }

    private static byte[] sha1(String text) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(text.getBytes("UTF-8"));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(String.format("%02x", b & 0xff));
        return out.toString();
    }
}
