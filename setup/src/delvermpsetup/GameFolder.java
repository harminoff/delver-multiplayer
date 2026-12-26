package delvermpsetup;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * A Delver folder, and everything the setup does to it. The only files it writes, moves or deletes, all in this
 * folder:
 *
 *   delver.jar                                  replaced whole, only by moving a finished, checked file onto it
 *                                               (one rename: there is never a half-written delver.jar)
 *   delver.jar.multiplayer-setup.tmp            the patched jar while it is written; moved onto delver.jar, or
 *                                               deleted if anything goes wrong
 *   delver.jar.original                         the game's own untouched jar: written (through the next file)
 *                                               only from a delver.jar that has no loader and is the game's own;
 *                                               on uninstall, moved back onto delver.jar
 *   delver.jar.original.multiplayer-setup.tmp   delver.jar.original while it is written
 *   multiplayer-setup-log.txt                   what the setup did (Report)
 *
 * Nothing is written while the game is running from this folder, and nothing at all when the loader is
 * already in delver.jar, or when Harminoff's Mod Loader is in: that one leaves delver.jar as the game made it and
 * is started by delver.l4j.ini, which delver.exe reads (agentIn).
 */
final class GameFolder {
    static final String LOADER_MAIN = "delvermods.loader.Boot";
    static final String GAME_MAIN = "com.interrupt.dungeoneer.DesktopStarter";
    static final String MOD_MANAGER = "com/interrupt/dungeoneer/game/ModManager.class";
    static final String HOOK = "com/interrupt/dungeoneer/scripting/ScriptingApi.class";
    static final String JAR_TEMP = "delver.jar.multiplayer-setup.tmp";
    static final String BACKUP_TEMP = "delver.jar.original.multiplayer-setup.tmp";
    private static final String VERIFY = "Steam's \"Verify integrity of game files\" (right-click Delver > Properties > Installed Files) puts the game's own delver.jar back.";

    final File folder;
    private final String how;

    private GameFolder(File folder, String how) {
        this.folder = folder;
        this.how = how;
    }

    File jar() {
        return new File(folder, "delver.jar");
    }

    File backup() {
        return new File(folder, "delver.jar.original");
    }

    private static boolean holdsGame(File folder) {
        return folder != null && new File(folder, "delver.jar").isFile();
    }

    private static File plain(File file) {
        return file.getAbsoluteFile().toPath().normalize().toFile();
    }

    // ---- Finding the game ----------------------------------------------------------------------------

    /**
     * The game's folder: the one given; else the folder of the program in Steam's command (delver.exe, or a
     * Java inside the game's folder); else the working folder, which Steam sets to the game's; else from this
     * jar's own place, ...\steamapps\workshop\content\249630\<id>\... beside ...\steamapps\common\Delver.
     */
    static GameFolder find(File given, List<String> command, Report report) {
        if (given != null) {
            if (holdsGame(given)) return found(new GameFolder(plain(given), "as given"), report);
            report.note("There is no delver.jar in the folder given, " + given);
            return null;
        }
        if (!command.isEmpty()) {
            File at = plain(new File(command.get(0))).getParentFile();
            for (int up = 0; up < 3 && at != null; up++, at = at.getParentFile()) {
                if (holdsGame(at)) return found(new GameFolder(at, "from Steam's command"), report);
            }
        }
        File here = plain(new File(""));
        if (holdsGame(here)) return found(new GameFolder(here, "the working folder"), report);
        File library = fromLibrary(Payload.ownJar());
        if (holdsGame(library)) return found(new GameFolder(library, "beside this setup, in the same Steam library"), report);
        return null;
    }

    private static GameFolder found(GameFolder game, Report report) {
        report.line("Delver's folder: " + game.folder + " (" + game.how + ")");
        return game;
    }

    /** From ...\steamapps\workshop\content\249630\<id>\setup\this.jar: ...\steamapps\common\Delver. */
    private static File fromLibrary(File jar) {
        if (jar == null) return null;
        for (File at = plain(jar).getParentFile(); at != null; at = at.getParentFile()) {
            if (!at.getName().equalsIgnoreCase("steamapps")) continue;
            String installed = "Delver";
            File manifest = new File(at, "appmanifest_249630.acf");
            if (manifest.isFile()) {
                try {
                    Matcher dir = Pattern.compile("\"installdir\"\\s*\"([^\"]+)\"").matcher(new String(Files.readAllBytes(manifest.toPath()), "UTF-8"));
                    if (dir.find()) installed = dir.group(1);
                } catch (IOException unreadable) {
                    // Steam's usual name, then.
                }
            }
            return new File(new File(at, "common"), installed);
        }
        return null;
    }

    // ---- What a jar holds ------------------------------------------------------------------------------

    /** The parts of a jar that matter here, read without changing it. */
    static final class JarState {
        final File file;
        String unreadable;
        String main;
        boolean modManager, hook;
        final byte[][] loader = new byte[Payload.LOADER.length][];
        int entries;

        private JarState(File file) {
            this.file = file;
        }

        static JarState read(File file) {
            JarState state = new JarState(file);
            if (!file.isFile()) {
                state.unreadable = "it is not there";
                return state;
            }
            try {
                JarFile jar = new JarFile(file);
                try {
                    Manifest manifest = jar.getManifest();
                    state.main = manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.MAIN_CLASS);
                    state.modManager = jar.getEntry(MOD_MANAGER) != null;
                    state.hook = jar.getEntry(HOOK) != null;
                    state.entries = jar.size();
                    for (int i = 0; i < Payload.LOADER.length; i++) {
                        ZipEntry entry = jar.getEntry(Payload.LOADER[i]);
                        if (entry != null) state.loader[i] = readAll(jar.getInputStream(entry));
                    }
                } finally {
                    jar.close();
                }
            } catch (IOException problem) {
                state.unreadable = problem.toString();
            }
            return state;
        }

        boolean startsLoader() {
            return LOADER_MAIN.equals(main);
        }

        /** The loader is in: the jar starts it, and both its classes are there. */
        boolean hasLoader() {
            if (!startsLoader()) return false;
            for (byte[] each : loader) if (each == null) return false;
            return true;
        }

        /** The game's own jar, as Delver 1.08 ships it: it starts the game, not the loader. */
        boolean gamesOwn() {
            return unreadable == null && GAME_MAIN.equals(main) && modManager;
        }

        /** Its loader classes are byte for byte the ones this setup carries (and Delver HD's setup installs). */
        boolean loaderIsThisSetups() {
            try {
                for (int i = 0; i < Payload.LOADER.length; i++) {
                    if (loader[i] == null || !Arrays.equals(loader[i], Payload.loader(Payload.LOADER[i]))) return false;
                }
                return true;
            } catch (IOException missing) {
                return false;
            }
        }

        String describe() {
            if (unreadable != null) return "could not be read (" + unreadable + ")";
            StringBuilder text = new StringBuilder(file.length() + " bytes, starts " + main);
            if (startsLoader()) {
                text.append(hasLoader() ? ", has both loader classes" : ", but a loader class is MISSING");
                if (hasLoader()) text.append(loaderIsThisSetups() ? " (the same build as this setup's)" : " (another build than this setup's)");
            } else if (gamesOwn()) {
                text.append(" (the game's own jar, no loader)");
            } else {
                text.append(" (NOT the game's own jar as this setup knows it)");
            }
            return text.toString();
        }
    }

    // ---- launch: make sure the loader is in --------------------------------------------------------------

    /** Puts the loader into delver.jar if it isn't there. Problems go into the report; nothing is thrown. */
    void makeReady(Report report) {
        JarState now = JarState.read(jar());
        if (now.unreadable != null) {
            report.problem("delver.jar could not be read (" + now.unreadable + "), so the code mod loader could not be checked. "
                    + "If another program has it open, close that program and start Delver again. " + VERIFY);
            return;
        }
        if (now.hasLoader()) {
            report.line("The code mod loader is in delver.jar (it starts " + LOADER_MAIN + ", and Boot.class and Loader.class are there): nothing to change.");
            report.line(now.loaderIsThisSetups() ? "It is the same build as this setup carries (the one Delver HD's setup installs too)."
                    : "It is another build than this setup carries; it is left as it is.");
            if (!backup().isFile()) report.note("There is no delver.jar.original beside it, so \"uninstall\" could not put the game's own jar back; " + VERIFY);
            return;
        }
        if (!now.startsLoader()) {
            Agent agent = agentIn();
            if (agent != null && agent.loader) {
                report.line("Harminoff's Mod Loader is in (delver.l4j.ini starts " + agent.jar.getName() + "): delver.jar is left as it is, nothing to change.");
                report.note("Delver's launch options are no longer needed: they can be cleared.");
                return;
            }
            if (agent != null && !agent.jar.isFile()) {
                report.problem("delver.l4j.ini in Delver's folder starts " + agent.jar + ", which is not there, so Delver may not start at all. "
                        + "Run Harminoff's Mod Loader's Install.cmd again, or delete delver.l4j.ini.");
            }
        }
        try {
            install(now, report);
        } catch (Problem problem) {
            report.problem(problem.getMessage());
        } catch (Throwable unexpected) {
            report.problem("The code mod loader could not be put into delver.jar: " + unexpected
                    + ". delver.jar is as it was. Delver starts without code mods, so Delver Multiplayer will not run.");
        }
    }

    /** A Java agent delver.l4j.ini names: its jar, and whether that has the code mod loader in it. */
    private static final class Agent {
        final File jar;
        final boolean loader;

        Agent(File jar, boolean loader) {
            this.jar = jar;
            this.loader = loader;
        }
    }

    /**
     * What delver.exe (a Launch4j launcher) starts Java with besides the game, from delver.l4j.ini beside it: an option
     * a line, "#" for a remark. Harminoff's Mod Loader is there as -javaagent:<its jar>, known by the loader's class in
     * that jar rather than by its name. Gives the first agent with the loader, else the first whose jar is missing,
     * else null. A path with a %variable% this does not know is not called missing.
     */
    private Agent agentIn() {
        File ini = new File(folder, "delver.l4j.ini");
        if (!ini.isFile()) return null;
        Agent missing = null;
        try {
            for (String line : new String(Files.readAllBytes(ini.toPath()), "UTF-8").replace("\uFEFF", "").split("\\r?\\n")) {
                String option = line.trim().replace("\"", "");
                if (!option.startsWith("-javaagent:")) continue;
                String path = option.substring("-javaagent:".length()).replace("%EXEDIR%", folder.getPath());
                int more = path.toLowerCase(Locale.ROOT).indexOf(".jar=");
                if (more >= 0) path = path.substring(0, more + 4);
                File jar = new File(path);
                if (!jar.isAbsolute()) jar = new File(folder, path);
                if (jar.isFile()) {
                    JarFile open = new JarFile(jar);
                    try {
                        if (open.getEntry("delvermods/loader/Loader.class") != null) return new Agent(jar, true);
                    } finally {
                        open.close();
                    }
                } else if (missing == null && path.indexOf('%') < 0) {
                    missing = new Agent(jar, false);
                }
            }
        } catch (IOException unreadable) {
            // As if it were not there: the loader then goes into delver.jar, and having both does no harm.
        }
        return missing;
    }

    private void install(JarState now, Report report) throws Problem, IOException {
        report.line("delver.jar " + now.describe() + ": the code mod loader is to be put in.");
        File source;
        if (!now.startsLoader()) {
            if (!now.gamesOwn()) {
                throw new Problem("delver.jar is not the game's own jar as this setup knows it (it starts " + now.main
                        + "), so it was left alone and the code mod loader is not in it. " + VERIFY + " Then start Delver again.");
            }
            source = jar();
        } else {
            // It starts the loader but a part of it is gone: built again from the game's own jar.
            JarState kept = JarState.read(backup());
            if (!kept.gamesOwn()) {
                throw new Problem("delver.jar starts the code mod loader but a part of it is missing, and there is no good delver.jar.original to build it again from. "
                        + VERIFY + " Then start Delver again.");
            }
            source = backup();
        }
        if (!now.hook) report.note("This delver.jar has no ScriptingApi hook (" + HOOK + "): it may be a version of Delver the loader does not know.");
        String running = runningGame();
        if (running != null) {
            throw new Problem("Delver seems to be running from this folder already (" + running + "), so delver.jar was not changed and code mods are off in the game "
                    + "that starts now. Close every Delver window and start it again.");
        }
        if (!jar().canWrite()) {
            throw new Problem("delver.jar is read-only, so the code mod loader could not be put in, and Delver starts without code mods this time. "
                    + "Clear \"Read-only\" in delver.jar's Properties (in " + folder + "), then start Delver again.");
        }
        if (source.equals(jar())) keepOriginal(report);

        File temp = new File(folder, JAR_TEMP);
        try {
            int written = patch(source, temp);
            check(temp, written);
            move(temp, jar(), "put the patched delver.jar in place");
        } finally {
            quietDelete(temp);
        }
        report.line("Put the code mod loader into delver.jar (it now starts " + LOADER_MAIN + "; nothing else in it changed). "
                + "delver.jar is now " + jar().length() + " bytes.");
    }

    /** Keeps the untouched delver.jar, which is about to be patched, as delver.jar.original. */
    private void keepOriginal(Report report) throws Problem, IOException {
        File backup = backup();
        if (!backup.exists()) {
            copyThroughTemp(jar(), backup);
            report.line("Kept the game's untouched jar as delver.jar.original.");
            return;
        }
        if (sameBytes(jar(), backup)) {
            report.line("delver.jar.original is already the game's untouched jar.");
            return;
        }
        // An unpatched delver.jar is the game's own: after a Delver update it is newer than the copy kept before it.
        report.line("delver.jar.original (" + JarState.read(backup).describe() + ") is not the same as the untouched delver.jar now there: "
                + "Delver was updated, or its files verified, since it was kept. It is replaced by the current one, as Delver HD's setup does.");
        copyThroughTemp(jar(), backup);
    }

    /** Writes a copy of a file through a temporary file beside the target, then moves it into place. */
    private void copyThroughTemp(File from, File to) throws Problem, IOException {
        File temp = new File(folder, BACKUP_TEMP);
        try {
            InputStream in = new FileInputStream(from);
            try {
                Files.copy(in, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } finally {
                in.close();
            }
            if (temp.length() != from.length()) throw new IOException("the copy of " + from.getName() + " came out " + temp.length() + " bytes, not " + from.length());
            move(temp, to, "keep the untouched jar as " + to.getName());
        } finally {
            quietDelete(temp);
        }
    }

    /**
     * Writes the patched jar: every entry of the game's jar in its order, with its time, except that the manifest
     * names the loader as Main-Class; then the loader's two classes. Returns how many entries were written.
     */
    private static int patch(File source, File out) throws IOException {
        ZipFile in = new ZipFile(source);
        OutputStream file = new BufferedOutputStream(new FileOutputStream(out), 1 << 16);
        ZipOutputStream zip = new ZipOutputStream(file);
        int written = 0;
        try {
            long time = -1;
            boolean manifest = false;
            for (Enumeration<? extends ZipEntry> all = in.entries(); all.hasMoreElements(); ) {
                ZipEntry entry = all.nextElement();
                String name = entry.getName();
                if (name.equals("delvermods/") || name.startsWith("delvermods/loader/")) continue;
                ZipEntry copy = new ZipEntry(name);
                if (entry.getTime() != -1) copy.setTime(entry.getTime());
                zip.putNextEntry(copy);
                if (name.equalsIgnoreCase("META-INF/MANIFEST.MF")) {
                    Manifest kept = new Manifest(in.getInputStream(entry));
                    kept.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
                    kept.getMainAttributes().put(Attributes.Name.MAIN_CLASS, LOADER_MAIN);
                    kept.write(zip);
                    manifest = true;
                    time = entry.getTime();
                } else if (!entry.isDirectory()) {
                    InputStream data = in.getInputStream(entry);
                    try {
                        Payload.copy(data, zip);
                    } finally {
                        data.close();
                    }
                }
                zip.closeEntry();
                written++;
            }
            if (!manifest) throw new IOException("the game's jar has no manifest");
            for (String folder : new String[]{"delvermods/", "delvermods/loader/"}) {
                ZipEntry entry = new ZipEntry(folder);
                if (time != -1) entry.setTime(time);
                zip.putNextEntry(entry);
                zip.closeEntry();
                written++;
            }
            for (String name : Payload.LOADER) {
                ZipEntry entry = new ZipEntry(name);
                if (time != -1) entry.setTime(time);
                zip.putNextEntry(entry);
                zip.write(Payload.loader(name));
                zip.closeEntry();
                written++;
            }
        } finally {
            in.close();
            zip.close();
        }
        return written;
    }

    /** Reads the written jar back, whole (every entry's checksum), before it may take delver.jar's place. */
    private static void check(File patched, int written) throws IOException {
        JarState state = JarState.read(patched);
        if (state.unreadable != null) throw new IOException("the patched jar could not be read back: " + state.unreadable);
        if (!state.hasLoader() || !state.loaderIsThisSetups()) throw new IOException("the patched jar does not have the loader as it should");
        if (!state.modManager) throw new IOException("the patched jar lacks the game's classes");
        if (state.entries != written) throw new IOException("the patched jar has " + state.entries + " entries, not " + written);
        ZipFile zip = new ZipFile(patched);
        try {
            byte[] buffer = new byte[65536];
            for (Enumeration<? extends ZipEntry> all = zip.entries(); all.hasMoreElements(); ) {
                InputStream data = zip.getInputStream(all.nextElement());
                try {
                    while (data.read(buffer) >= 0) {
                        // Reading to the end checks the entry's CRC.
                    }
                } finally {
                    data.close();
                }
            }
        } finally {
            zip.close();
        }
    }

    /** One rename (MoveFileEx with replace, on Windows): the target is the old file or the new one, never part of one. */
    private static void move(File from, File to, String what) throws Problem {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException held) {
            throw new Problem("Could not " + what + " (" + held + "). Another program may have " + to.getName()
                    + " open (close Delver, and any tool that works on the game's files), or it can't be written. Nothing was changed; "
                    + "Delver starts without code mods this time, so Delver Multiplayer will not run.");
        }
    }

    // ---- check -------------------------------------------------------------------------------------------

    void describe(Report report) {
        JarState now = JarState.read(jar());
        report.line("delver.jar: " + now.describe());
        File backup = backup();
        if (backup.isFile()) {
            JarState kept = JarState.read(backup);
            report.line("delver.jar.original: " + kept.describe());
        } else {
            report.line("delver.jar.original: not there");
        }
        if (now.unreadable != null) {
            report.line("launch would: report that delver.jar can't be read, and start the game.");
        } else if (now.hasLoader()) {
            report.line("launch would: change nothing (the loader is in), and start the game.");
        } else if (!now.startsLoader() && agentIn() != null && agentIn().loader) {
            report.line("launch would: change nothing (Harminoff's Mod Loader is in, by delver.l4j.ini), and start the game.");
        } else if (!now.startsLoader() && !now.gamesOwn()) {
            report.line("launch would: leave delver.jar alone (it is not the game's own jar), say so, and start the game.");
        } else {
            String running = runningGame();
            if (running != null) {
                report.line("launch would: change nothing while Delver is running (" + running + "), say so, and start the game.");
            } else if (!jar().canWrite()) {
                report.line("launch would: say that delver.jar is read-only, and start the game without code mods.");
            } else {
                String keep = !now.startsLoader() ? (!backup.isFile() ? "keep delver.jar as delver.jar.original, "
                        : sameBytesQuietly(jar(), backup) ? "" : "replace delver.jar.original with the current, newer delver.jar, ") : "";
                report.line("launch would: " + keep + "put the code mod loader into delver.jar"
                        + (now.startsLoader() ? " (built again from delver.jar.original)" : "") + ", and start the game.");
            }
        }
        if (now.startsLoader()) {
            report.line("uninstall would: " + (JarState.read(backup).gamesOwn() ? "move delver.jar.original back onto delver.jar."
                    : "do nothing, as there is no good delver.jar.original; " + VERIFY));
        } else {
            report.line("uninstall would: do nothing (the loader is not in delver.jar).");
        }
    }

    // ---- uninstall -----------------------------------------------------------------------------------------

    void uninstall(Report report) throws Problem {
        JarState now = JarState.read(jar());
        if (now.unreadable != null) throw new Problem("delver.jar could not be read (" + now.unreadable + ")");
        if (!now.startsLoader()) {
            report.line("The code mod loader is not in delver.jar: nothing to undo." + (backup().isFile() ? " delver.jar.original is left where it is." : ""));
            return;
        }
        JarState kept = JarState.read(backup());
        if (!kept.gamesOwn()) throw new Problem("there is no good delver.jar.original to put back (" + kept.describe() + "). " + VERIFY);
        String running = runningGame();
        if (running != null) throw new Problem("Delver is running from this folder (" + running + "); close it first.");
        if (!jar().canWrite()) throw new Problem("delver.jar is read-only; clear that in its Properties first.");
        move(backup(), jar(), "put delver.jar.original back");
        report.line("Put delver.jar.original back as delver.jar: the code mod loader is out, and code mods are off.");
        report.line("If Delver Multiplayer's or Delver HD's line is still in Delver's launch options, the next start puts the loader back: take the line out too.");
    }

    // ---- A second copy of the mod ------------------------------------------------------------------------

    /**
     * When this setup runs from the Workshop and the mod is also switched on in the game's own mods folder, both
     * copies would start (each folder's main.txt names delvermp.Main).
     */
    void warnAboutSecondCopy(Report report) {
        File own = Payload.ownJar();
        if (own == null || !own.getPath().replace('\\', '/').toLowerCase(Locale.ROOT).contains("/workshop/content/249630/")) return;
        File[] mods = new File(folder, "mods").listFiles();
        if (mods == null) return;
        String switches = "";
        try {
            File list = new File(folder, "save" + File.separator + "modslist.dat");
            if (list.isFile()) switches = new String(Files.readAllBytes(list.toPath()), "UTF-8");
        } catch (IOException unreadable) {
            // As if there were no list: every mod on.
        }
        for (File mod : mods) {
            File main = new File(mod, "java" + File.separator + "main.txt");
            if (!main.isFile()) continue;
            try {
                if (!Pattern.compile("(?m)^\\s*delvermp\\.Main\\s*$").matcher(new String(Files.readAllBytes(main.toPath()), "UTF-8")).find()) continue;
            } catch (IOException unreadable) {
                continue;
            }
            boolean off = Pattern.compile("\"mods/" + Pattern.quote(mod.getName()) + "\"\\s*:\\s*false").matcher(switches).find();
            if (off) continue;
            report.problem("Delver Multiplayer is in Delver's own mods folder (" + mod + ") as well as on the Steam Workshop, and both are switched on: "
                    + "both copies would start. Switch the one in the mods folder off in Delver's Mods menu, or move that folder out of the mods folder.");
        }
    }

    // ---- Small things ---------------------------------------------------------------------------------------

    /**
     * Delver running from this folder (its process ids), or null; Windows only. The game runs as Java
     * ("javaw -jar delver.jar"), started by delver.exe or Steam, so it is found by its command line. Asked only
     * when delver.jar is about to be changed: it takes a second or two.
     */
    String runningGame() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return null;
        try {
            String script = "Get-CimInstance Win32_Process -Filter \"Name='javaw.exe' OR Name='java.exe' OR Name='delver.exe'\" | "
                    + "ForEach-Object { '' + $_.ProcessId + '|' + $_.ExecutablePath + '|' + $_.CommandLine }";
            String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes("UTF-16LE"));
            Process list = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).redirectErrorStream(true).start();
            list.getOutputStream().close();
            BufferedReader reader = new BufferedReader(new InputStreamReader(list.getInputStream(), "UTF-8"));
            String here = flat(folder.getPath());
            // This process too runs on the game's own Java, from Steam's launch options: it is left out.
            String self = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
            Pattern game = Pattern.compile("(-jar|-cp|-classpath)\\s+\"?" + Pattern.quote(here + "/delver.jar") + "[\";\\s]");
            List<String> found = new ArrayList<String>();
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String[] parts = line.split("\\|", 3);
                if (parts.length < 3 || parts[0].trim().equals(self)) continue;
                String exe = flat(parts[1]), command = flat(parts[2]) + " ";
                boolean ownJava = exe.startsWith(here + "/jre-x64-windows/") && command.contains("delver.jar");
                if (exe.equals(here + "/delver.exe") || ownJava || game.matcher(command).find()) found.add("process " + parts[0].trim());
            }
            if (!list.waitFor(20, TimeUnit.SECONDS)) list.destroy();
            return found.isEmpty() ? null : join(found);
        } catch (Exception unknown) {
            return null;
        }
    }

    private static String join(List<String> words) {
        StringBuilder all = new StringBuilder();
        for (String word : words) all.append(all.length() == 0 ? "" : ", ").append(word);
        return all.toString();
    }

    private static String flat(String path) {
        return path == null ? "" : path.replace('\\', '/').toLowerCase(Locale.ROOT).trim();
    }

    /** Deletes one of this setup's own temporary files, if it is there. */
    private static void quietDelete(File temp) {
        try {
            Files.deleteIfExists(temp.toPath());
        } catch (IOException held) {
            // Left behind; the next run writes over it.
        }
    }

    private static boolean sameBytesQuietly(File a, File b) {
        try {
            return sameBytes(a, b);
        } catch (IOException unreadable) {
            return false;
        }
    }

    private static boolean sameBytes(File a, File b) throws IOException {
        if (a.length() != b.length()) return false;
        return Arrays.equals(sha256(a), sha256(b));
    }

    private static byte[] sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(file);
            try {
                byte[] buffer = new byte[1 << 16];
                for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) digest.update(buffer, 0, read);
            } finally {
                in.close();
            }
            return digest.digest();
        } catch (java.security.NoSuchAlgorithmException never) {
            throw new IOException(never);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            Payload.copy(in, out);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** Something that went wrong, in words for the player. */
    static final class Problem extends Exception {
        Problem(String message) {
            super(message);
        }
    }
}
