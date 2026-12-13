package delvermp;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.interrupt.dungeoneer.game.Game;

import java.io.File;
import java.security.CodeSource;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Back sheets made ahead of time and shipped with the mod, for the game's own monster sheets. Backs asks here, on
 * its worker thread, before it paints a back; a sheet is taken from here only when the front the game loaded
 * is exactly the game's own, so a texture mod, an HD mod or a mod's own sheet still gets a painted back.
 *
 * The files are in the mod's folder, beside its java folder: backs/back_SHEET.png (the same size and cell
 * layout as the game's SHEET.png, and complete: every cell holds what is shown from behind, a copy of the
 * front where nothing changes) and backs/backs.txt, a line a sheet:
 *
 *   SHEET WIDTH HEIGHT CRC
 *
 * CRC is 8 hex digits, the CRC-32 (java.util.zip.CRC32) of the front sheet's pixels in rows from the top,
 * each pixel as four bytes R, G, B, A, and a pixel whose alpha is 0 as four zero bytes. Lines starting with #
 * and blank lines are skipped. The test option backhash logs that line for every sheet handled.
 *
 * Only Backs's single worker thread calls in here.
 */
final class ShippedBacks {
    static final String FOLDER = "backs", MANIFEST = "backs.txt";

    private boolean looked;
    /** The backs folder; null when there is none. */
    private File folder;
    /** By sheet: width, height, crc. */
    private final Map<String, long[]> manifest = new HashMap<String, long[]>();
    /** Lines already logged this session, so each is said once. */
    private final Set<String> said = new HashSet<String>();
    private final boolean hashes = Dev.has("backhash");

    /** How long reading the last shipped sheet took (0 when the back is painted). */
    long readMs;

    /**
     * The shipped back of the sheet whose front pixels (RGBA8888, rows from the top) are given, or null when
     * the back is to be painted. Logs once per sheet and outcome which it is and why.
     */
    int[] backFor(String sheet, int[] front, int width, int height) {
        readMs = 0L;
        lookOnce();
        long[] line = manifest.get(sheet);
        boolean sameSize = line != null && line[0] == width && line[1] == height;
        long crc = -1L;
        if (hashes || sameSize) crc = crc(front);
        if (hashes) once("backs: hash " + sheet + " " + width + " " + height + " " + hex(crc));
        if (line == null) return painted(sheet, "no shipped sheet");
        if (!sameSize || line[2] != crc) return painted(sheet, "front differs from the game's own");
        File file = new File(folder, "back_" + sheet + ".png");
        if (!file.isFile()) return painted(sheet, "no shipped sheet: " + file.getName() + " is missing");
        long began = System.nanoTime();
        int[] back;
        try {
            Pixmap picture = new Pixmap(new FileHandle(file));
            try {
                if (picture.getWidth() != width || picture.getHeight() != height) {
                    return painted(sheet, "the shipped sheet is " + picture.getWidth() + " by " + picture.getHeight() + ", not " + width + " by " + height);
                }
                back = Backs.pixels(picture);
            } finally {
                picture.dispose();
            }
        } catch (Throwable problem) {
            return painted(sheet, "could not read " + file.getName() + ": " + problem);
        }
        readMs = (System.nanoTime() - began) / 1000000L;
        once("backs: " + sheet + " shipped");
        return back;
    }

    private int[] painted(String sheet, String why) {
        once("backs: " + sheet + " painted (" + why + ")");
        return null;
    }

    private void once(String line) {
        if (said.add(line)) Main.log(line);
    }

    /** The first time: where the mod's folder is, and what its backs.txt lists. */
    private void lookOnce() {
        if (looked) return;
        looked = true;
        File mod = modFolder();
        if (mod == null) {
            Main.log("backs: could not find the mod's own folder, so every back is painted");
            return;
        }
        File backs = new File(mod, FOLDER);
        if (!backs.isDirectory()) {
            Main.log("backs: no shipped back sheets (no " + FOLDER + " folder in " + mod + "), so every back is painted");
            return;
        }
        folder = backs;
        File list = new File(backs, MANIFEST);
        if (!list.isFile()) {
            Main.log("backs: no " + MANIFEST + " in " + backs + ", so every back is painted");
            return;
        }
        String[] lines;
        try {
            lines = new String(java.nio.file.Files.readAllBytes(list.toPath()), "UTF-8").split("\\r?\\n");
        } catch (Throwable problem) {
            Main.log("backs: could not read " + list + ", so every back is painted: " + problem);
            return;
        }
        for (int i = 0; i < lines.length; i++) {
            String text = lines[i].trim();
            if (i == 0 && text.startsWith("\uFEFF")) text = text.substring(1).trim();
            if (text.isEmpty() || text.startsWith("#")) continue;
            String[] parts = text.split("\\s+");
            try {
                if (parts.length != 4 || parts[3].length() != 8) throw new IllegalArgumentException("not SHEET WIDTH HEIGHT CRC");
                manifest.put(parts[0], new long[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Long.parseLong(parts[3], 16)});
            } catch (Throwable problem) {
                Main.log("backs: " + MANIFEST + " line " + (i + 1) + " skipped (" + problem.getMessage() + "): " + text);
            }
        }
        Main.log("backs: shipped back sheets in " + backs + ": " + manifest.size() + " listed " + manifest.keySet());
    }

    /**
     * This mod's own folder: the parent of the java folder its classes were loaded from (the code mod loader
     * puts that folder on the class path), wherever the mod is (the game's mods folder, a Workshop folder);
     * failing that, the one of the game's mod folders whose java folder holds this class.
     */
    static File modFolder() {
        try {
            CodeSource source = ShippedBacks.class.getProtectionDomain().getCodeSource();
            if (source != null && source.getLocation() != null) {
                File java = new File(source.getLocation().toURI());
                if (java.isDirectory() && new File(java, "delvermp/ShippedBacks.class").isFile()) return java.getAbsoluteFile().getParentFile();
            }
        } catch (Throwable ignored) {
            // Then the game's list of mods.
        }
        try {
            if (Game.modManager != null && Game.modManager.modsFound != null) {
                // A copy of the list (an Array's own iterator is shared with the game's thread).
                for (Object path : (Object[]) Game.modManager.modsFound.toArray(String.class)) {
                    File mod = new File(String.valueOf(path)).getAbsoluteFile();
                    if (new File(mod, "java/delvermp/ShippedBacks.class").isFile()) return mod;
                }
            }
        } catch (Throwable ignored) {
            // Not found.
        }
        return null;
    }

    /** The manifest's CRC: four bytes R, G, B, A a pixel, rows from the top, fully clear pixels as zeros. */
    static long crc(int[] rgba) {
        CRC32 crc = new CRC32();
        byte[] chunk = new byte[4 * 4096];
        int at = 0;
        for (int pixel : rgba) {
            if ((pixel & 0xff) == 0) pixel = 0;
            chunk[at++] = (byte) (pixel >>> 24);
            chunk[at++] = (byte) (pixel >>> 16);
            chunk[at++] = (byte) (pixel >>> 8);
            chunk[at++] = (byte) pixel;
            if (at == chunk.length) {
                crc.update(chunk, 0, at);
                at = 0;
            }
        }
        crc.update(chunk, 0, at);
        return crc.getValue();
    }

    static String hex(long crc) {
        return String.format(Locale.ROOT, "%08x", crc);
    }
}
