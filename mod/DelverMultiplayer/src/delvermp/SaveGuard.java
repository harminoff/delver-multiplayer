package delvermp;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.StandardCopyOption;

/**
 * Every file the mod creates, writes, moves or deletes goes through here, and here only, so that one
 * place decides what the mod may touch. The game keeps its saves in "save/" beside delver.jar (Game.getSaveDir
 * and Options.getOptionsDir): slot N in the folder save/N/ and its progression in save/game_N.dat. The menu
 * shows slots 0, 1 and 2; the level editor uses 3.
 *
 * The mod may touch, inside the game's own save folder and nowhere else:
 *
 *   save/20/ and save/game_20.dat   the co-op run this PC hosts (CoopSave.RUN_SLOT)
 *   save/21/ and save/game_21.dat   the joiner's scratch game (CoopSave.SCRATCH_SLOT)
 *   save/coop-old-.../              runs moved aside (CoopSave.ASIDE_PREFIX)
 *
 * Anything else, and above all slots 0 to 3 and game_0.dat to game_3.dat, is refused: the operation is not
 * done, and the refusal is logged loudly with a stack trace. Paths are compared after they are made
 * canonical, so "..", links and odd spellings cannot reach past the check.
 */
final class SaveGuard {
    /** First names under save/ that may be touched: the co-op slots, their progression files (and those being written). */
    private static final String[] ALLOWED = {
        String.valueOf(CoopSave.RUN_SLOT), String.valueOf(CoopSave.SCRATCH_SLOT),
        "game_" + CoopSave.RUN_SLOT + ".dat", "game_" + CoopSave.SCRATCH_SLOT + ".dat",
        "game_" + CoopSave.RUN_SLOT + ".dat.tmp", "game_" + CoopSave.SCRATCH_SLOT + ".dat.tmp",
    };
    /** Never, whatever else is decided: the game's own slots, the editor's, and the options. */
    private static final String[] FORBIDDEN = {
        "0", "1", "2", "3", "game_0.dat", "game_1.dat", "game_2.dat", "game_3.dat", "options.txt",
    };

    /** How many operations were refused since the game started (the tests look for 0). */
    static int refusals;

    private SaveGuard() {
    }

    /** The game's own save folder, as the game finds it (Game.getFile("save/") on this platform). */
    static File saveRoot() throws IOException {
        return com.interrupt.dungeoneer.game.Game.getFile("save/").file().getCanonicalFile();
    }

    /** A path under the game's save folder; nothing is checked until it is used. */
    static File under(String relative) throws IOException {
        return new File(saveRoot(), relative);
    }

    /**
     * Whether the mod may create, write, move or delete this path. Logs and returns false for anything else.
     */
    static boolean allowed(File path, String doing) {
        String why = whyNot(path);
        if (why == null) return true;
        refusals++;
        Main.log("REFUSED to " + doing + " " + path + ": " + why);
        new Throwable("save guard").printStackTrace(System.out);
        return false;
    }

    /** Null when allowed, otherwise why not. */
    static String whyNot(File path) {
        if (path == null) return "no path";
        File root, canonical;
        try {
            root = saveRoot();
            canonical = path.getCanonicalFile();
        } catch (IOException problem) {
            return "the path could not be resolved (" + problem.getMessage() + ")";
        }
        String rootPath = root.getPath() + File.separator;
        if (!canonical.getPath().startsWith(rootPath)) return "not inside the game's save folder " + root;
        String inside = canonical.getPath().substring(rootPath.length());
        if (inside.isEmpty()) return "the save folder itself";
        int cut = inside.indexOf(File.separatorChar);
        String first = cut < 0 ? inside : inside.substring(0, cut);
        for (String never : FORBIDDEN) {
            if (first.equalsIgnoreCase(never)) return "it is the game's own " + never;
        }
        for (String yes : ALLOWED) {
            if (first.equalsIgnoreCase(yes)) return null;
        }
        if (first.startsWith(CoopSave.ASIDE_PREFIX) && first.length() > CoopSave.ASIDE_PREFIX.length()
                && first.matches("[A-Za-z0-9_\\-]+")) {
            return null;
        }
        return "only the co-op slots (" + CoopSave.RUN_SLOT + ", " + CoopSave.SCRATCH_SLOT + "), their game_N.dat and "
                + CoopSave.ASIDE_PREFIX + "* may be touched, not " + first;
    }

    /** Deletes a file, or a folder and all in it. True if it is gone afterwards. */
    static boolean delete(File path) {
        if (!allowed(path, "delete")) return false;
        if (!path.exists()) return true;
        try {
            deleteTree(path, path.getCanonicalPath() + File.separator);
        } catch (IOException problem) {
            Main.log("could not delete " + path + ": " + problem.getMessage());
            return false;
        }
        if (path.exists()) {
            Main.log("could not delete all of " + path);
            return false;
        }
        Main.log("deleted " + path);
        return true;
    }

    private static void deleteTree(File path, String top) throws IOException {
        // Links and Windows junctions are removed, never followed: what they point at is not ours to empty.
        // Java 8 calls a junction neither a link nor, by its canonical path, somewhere else; its attributes,
        // read without following it, say "other" (a reparse point), and only a plain folder is gone into.
        boolean ours = (path.getCanonicalPath() + File.separator).startsWith(top);
        BasicFileAttributes is = Files.readAttributes(path.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (ours && is.isDirectory() && !is.isSymbolicLink() && !is.isOther()) {
            File[] inside = path.listFiles();
            if (inside != null) for (File child : inside) deleteTree(child, top);
        }
        if (!path.delete() && path.exists()) Main.log("could not delete " + path);
    }

    /** Moves a file or folder to a place that does not exist yet. */
    static boolean move(File from, File to) {
        if (!allowed(from, "move") || !allowed(to, "move to")) return false;
        if (!from.exists()) return true;
        if (to.exists()) {
            Main.log("REFUSED to move " + from + " onto " + to + ", which already exists");
            refusals++;
            return false;
        }
        try {
            File parent = to.getParentFile();
            if (parent != null && !parent.isDirectory() && !mkdirs(parent)) return false;
            Files.move(from.toPath(), to.toPath());
            Main.log("moved " + from + " to " + to);
            return true;
        } catch (IOException problem) {
            Main.log("could not move " + from + " to " + to + ": " + problem);
            return false;
        }
    }

    static boolean mkdirs(File folder) {
        if (!allowed(folder, "create")) return false;
        return folder.isDirectory() || folder.mkdirs();
    }

    /** Writes a whole file: to a temporary file beside it first, then into place, so a crash leaves the old one. */
    static boolean write(File file, byte[] bytes) {
        File temporary = new File(file.getPath() + ".tmp");
        if (!allowed(file, "write") || !allowed(temporary, "write")) return false;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !mkdirs(parent)) return false;
            FileOutputStream out = new FileOutputStream(temporary);
            try {
                out.write(bytes);
                out.getFD().sync();
            } finally {
                out.close();
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException problem) {
            Main.log("could not write " + file + ": " + problem);
            return false;
        }
    }

    /** Reads a whole file, or null. Only the mod's own files may be read through here, too. */
    static byte[] read(File file) {
        if (!allowed(file, "read")) return null;
        try {
            return file.isFile() ? Files.readAllBytes(file.toPath()) : null;
        } catch (IOException problem) {
            Main.log("could not read " + file + ": " + problem);
            return null;
        }
    }
}
