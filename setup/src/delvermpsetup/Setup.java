package delvermpsetup;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

/**
 * Delver Multiplayer's setup. Delver loads only data, art and shaders from mods; this mod is Java, so the game
 * needs the code mod loader (two classes in delver.jar, from the Delver HD project). Steam runs this jar, with
 * the Java that comes with Delver, from Delver's launch options:
 *
 *   "<library>\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe" -jar
 *       "<library>\steamapps\workshop\content\249630\<id>\setup\DelverMultiplayerSetup.jar" launch %command%
 *
 * New players set up with Harminoff's Mod Loader instead and need no launch options. This jar stays in the Workshop item,
 * at this place, because the launch options of those who came before name it: without it their Delver does not start.
 *
 * Commands (options before the command):
 *
 *   [--game <folder>] launch <command...>   make sure the loader is in delver.jar, then run the command (Steam's
 *                                           %command%: delver.exe and its arguments) in the same working folder,
 *                                           wait for it and pass on its exit code
 *   [--game <folder>] check                 say what launch would do; change nothing, write nothing
 *   [--game <folder>] uninstall             put delver.jar.original back in place of delver.jar
 *   (nothing)                               the same as check, in a window
 *
 * Every file it writes, moves or deletes is in the game's folder and is one of: delver.jar (only ever replaced
 * whole, by a move of a finished and checked file), delver.jar.original (the game's own untouched jar), the two
 * temporary files those are written to first, and multiplayer-setup-log.txt. See GameFolder.
 *
 * For tests: DELVERMP_SETUP_NO_WINDOW=1 shows no window (the log says one would have been shown), and
 * DELVERMP_SETUP_WINDOW_SECONDS=N closes the window after N seconds instead of 60.
 */
public final class Setup {
    private Setup() {
    }

    public static void main(String[] args) {
        // Java 8's Direct3D drawing showed the message window blank on a Windows 11 PC; plain drawing shows it right.
        System.setProperty("sun.java2d.d3d", "false");
        File game = null;
        int at = 0;
        while (at < args.length && args[at].equals("--game") && at + 1 < args.length) {
            game = new File(args[at + 1]).getAbsoluteFile();
            at += 2;
        }
        String command = at < args.length ? args[at] : "";
        List<String> rest = new ArrayList<String>(Arrays.asList(args).subList(Math.min(at + 1, args.length), args.length));
        int code;
        try {
            if (command.equals("launch")) code = launch(game, rest);
            else if (command.equals("check")) code = check(game, false);
            else if (command.equals("uninstall")) code = uninstall(game);
            else if (command.isEmpty()) code = check(game, true);
            else {
                System.err.println("Commands: launch <Steam's %command%>, check, uninstall (each may follow --game <folder>)");
                code = 2;
            }
        } catch (Throwable unexpected) {
            // Not meant to happen: launch catches everything itself, so that the game starts whatever goes wrong.
            System.err.println("Delver Multiplayer setup: " + unexpected);
            unexpected.printStackTrace();
            code = 1;
        }
        System.exit(code);
    }

    /** This setup's build, from version.txt inside its jar. */
    static String version() {
        try {
            byte[] text = Payload.bytes("version.txt");
            return new String(text, "UTF-8").trim();
        } catch (IOException missing) {
            return "unknown build";
        }
    }

    // ---- launch ---------------------------------------------------------------------------------------

    /**
     * Steam's start. Nothing here may keep the game from starting: every problem is written down and shown, and
     * the game is started all the same.
     */
    private static int launch(File given, List<String> steamCommand) {
        Report report = new Report();
        report.line("Delver Multiplayer setup, " + new Date());
        report.line("Setup: " + version() + ", running on Java " + System.getProperty("java.version") + " from " + System.getProperty("java.home"));
        report.line("This setup: " + Payload.ownJar());
        report.line("Working folder: " + new File("").getAbsolutePath());
        report.line("Steam's command: " + (steamCommand.isEmpty() ? "(none)" : join(steamCommand)));

        GameFolder game = null;
        try {
            game = GameFolder.find(given, steamCommand, report);
            if (game == null) {
                report.problem("Delver's folder was not found (the folder that holds delver.jar). It is looked for beside the program in "
                        + "Steam's command, in the working folder, and beside this setup's Steam Workshop folder. "
                        + "Check that the launch options line names the Steam library Delver is in, in both places.");
            } else {
                game.makeReady(report);
                game.warnAboutSecondCopy(report);
            }
        } catch (Throwable problem) {
            report.problem("The setup could not finish: " + problem);
        }

        // What to start: Steam's command as it is; without one (the line has no %command%), the game's own launcher.
        List<String> start = steamCommand;
        File in = null;
        if (start.isEmpty()) {
            File exe = game == null ? null : new File(game.folder, "delver.exe");
            if (exe != null && exe.isFile()) {
                start = Arrays.asList(exe.getPath());
                in = game.folder;
                report.note("There was no %command% in the launch options; starting " + exe + " instead. Put %command% at the end of the line.");
            } else {
                report.problem("There is nothing to start: the launch options line has no %command% at its end, and delver.exe was not found.");
            }
        }

        File log = report.write(game == null ? null : game.folder);
        if (report.hasProblems()) {
            Window.problem(report, log, !start.isEmpty());
            report.rewrite(log);
        }
        if (start.isEmpty()) return 1;

        int code;
        try {
            ProcessBuilder builder = new ProcessBuilder(start).inheritIO();
            if (in != null) builder.directory(in);
            Process process = builder.start();
            report.line("Started the game.");
            report.rewrite(log);
            code = process.waitFor();
        } catch (Throwable problem) {
            report.problem("Delver could not be started (" + join(start) + "): " + problem
                    + ". Check the launch options line: it must end with %command%.");
            if (log == null) log = report.write(game == null ? null : game.folder);
            Window.problem(report, log, false);
            report.rewrite(log);
            code = 1;
        }
        return code;
    }

    // ---- check ----------------------------------------------------------------------------------------

    private static int check(File given, boolean inWindow) {
        Report report = new Report();
        report.line("Delver Multiplayer setup: " + version());
        report.line("This setup: " + Payload.ownJar());
        GameFolder game = GameFolder.find(given, new ArrayList<String>(), report);
        if (game == null) {
            report.problem("Delver's folder was not found. Pass it: check --game \"<the folder that holds delver.jar>\"");
        } else {
            game.describe(report);
            game.warnAboutSecondCopy(report);
        }
        report.line("Loader carried by this setup: " + Payload.loaderSummary());
        report.line("Nothing was changed.");
        if (inWindow) {
            report.line("");
            report.line("This is Delver Multiplayer's setup. Steam runs it from Delver's launch options; see README.txt in the Workshop item's folder.");
            Window.info(report);
        } else {
            System.out.print(report.text());
        }
        return game == null ? 1 : 0;
    }

    // ---- uninstall ------------------------------------------------------------------------------------

    private static int uninstall(File given) {
        Report report = new Report();
        report.line("Delver Multiplayer setup, " + new Date() + ": uninstall");
        GameFolder game = GameFolder.find(given, new ArrayList<String>(), report);
        if (game == null) {
            report.problem("Delver's folder was not found. Pass it: uninstall --game \"<the folder that holds delver.jar>\"");
            System.out.print(report.text());
            return 1;
        }
        try {
            game.uninstall(report);
        } catch (Throwable problem) {
            report.problem("Nothing was changed: " + problem.getMessage());
        }
        report.write(game.folder);
        System.out.print(report.text());
        return report.hasProblems() ? 1 : 0;
    }

    static String join(List<String> words) {
        StringBuilder all = new StringBuilder();
        for (String word : words) {
            if (all.length() > 0) all.append(' ');
            all.append(word.contains(" ") ? "\"" + word + "\"" : word);
        }
        return all.toString();
    }
}
