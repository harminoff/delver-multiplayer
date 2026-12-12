package delvermpsetup;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

/**
 * What the setup did, in plain words: written to multiplayer-setup-log.txt beside delver.jar (which starts afresh
 * each time), or, when the game's folder is not known or can't be written, beside this setup's jar, or in the
 * temporary folder.
 */
final class Report {
    static final String LOG = "multiplayer-setup-log.txt";

    private final StringBuilder text = new StringBuilder();
    private final List<String> problems = new ArrayList<String>();

    void line(String line) {
        text.append(line).append(System.lineSeparator());
    }

    void note(String note) {
        line("Note: " + note);
    }

    /** Something the player should know about: shown in a window as well as written down. */
    void problem(String problem) {
        problems.add(problem);
        line("PROBLEM: " + problem);
    }

    boolean hasProblems() {
        return !problems.isEmpty();
    }

    List<String> problems() {
        return problems;
    }

    String text() {
        return text.toString();
    }

    /** Writes the log where it can, and says where (or null if nowhere could be written). */
    File write(File gameFolder) {
        List<File> places = new ArrayList<File>();
        if (gameFolder != null) places.add(gameFolder);
        File jar = Payload.ownJar();
        if (jar != null && jar.getParentFile() != null) places.add(jar.getParentFile());
        places.add(new File(System.getProperty("java.io.tmpdir")));
        for (File place : places) {
            File log = new File(place, LOG);
            if (rewrite(log)) {
                if (place != gameFolder && gameFolder != null) note("Delver's folder could not be written, so this log is in " + place);
                if (place != gameFolder) rewrite(log);
                return log;
            }
        }
        return null;
    }

    /** Writes the log, as it is now, to a file it was written to before. */
    boolean rewrite(File log) {
        if (log == null) return false;
        try {
            Writer out = new OutputStreamWriter(new FileOutputStream(log), "UTF-8");
            try {
                out.write(text.toString());
            } finally {
                out.close();
            }
            return true;
        } catch (Throwable unwritable) {
            return false;
        }
    }
}
