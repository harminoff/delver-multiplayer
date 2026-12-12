package delvermp;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * The mod's log as a file beside the game, for a player whose game was started from Steam and so has no console:
 * multiplayer-log.txt, begun afresh each time the game starts (the one before is kept as
 * multiplayer-log-previous.txt). Every line Main.log writes goes here too, with the time. DELVERMP_LOG names
 * another file (a plain file name), so test games sharing one folder keep a log each.
 */
final class LogFile {
    private static PrintWriter out;
    private static boolean tried;
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss.SSS");

    private LogFile() {
    }

    static synchronized void start() {
        if (tried) return;
        tried = true;
        String name = "multiplayer-log.txt";
        String named = System.getenv("DELVERMP_LOG");
        if (named != null && named.trim().matches("[A-Za-z0-9_.\\-]{1,64}") && !named.trim().startsWith(".")) name = named.trim();
        try {
            File file = new File(name);
            File previous = new File(name.replace(".txt", "") + "-previous.txt");
            if (file.isFile()) {
                if (previous.isFile() && !previous.delete()) Main.log("could not replace " + previous);
                if (!file.renameTo(previous)) Main.log("could not keep the last log as " + previous);
            }
            out = new PrintWriter(new OutputStreamWriter(new FileOutputStream(file), "UTF-8"));
            out.println("Delver Multiplayer log, " + new Date());
            out.flush();
        } catch (Throwable problem) {
            System.out.println("[Delver Multiplayer] could not write " + name + " (the log is on the console only): " + problem);
            out = null;
        }
    }

    static synchronized void write(String line) {
        if (out == null) return;
        out.println(TIME.format(new Date()) + " " + line);
        out.flush();
    }

    static void problem(String what, Throwable problem) {
        StringWriter trace = new StringWriter();
        problem.printStackTrace(new PrintWriter(trace));
        write(what + ": " + trace);
    }
}
