package delvermp;

import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Progression;
import com.interrupt.utils.JsonUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Where co-op lives on disk. The game saves a slot N as the folder save/N/ (levels/ and player.dat) with its
 * progression in save/game_N.dat, and reads and writes only the slot it was started with (Game.saveLoc, set
 * by the LoadingScreen that starts it). Its menu lists slots 0 to 2 and erases only those; the editor uses 3.
 * So the least invasive way to give co-op saves of their own is two more slot numbers, started through the
 * game's own LoadingScreen, which the game then saves, loads and deletes as it does any slot:
 *
 *   RUN_SLOT 20      the co-op run this PC hosts: the host's levels and character, saved by the game, and in
 *                    save/20/delvermp/ the mod's own part: who is in the run (run.txt), each joiner's
 *                    character (players/ID.json) and (from 0.5.0) the mods that change the game it was last
 *                    played with (mods.txt, Mods' text form). The game's "delete the save" on death or a win deletes the
 *                    whole folder, so the joiners' characters go with the run.
 *   SCRATCH_SLOT 21  the joiner's game while it plays someone else's run. Everything in it is thrown away
 *                    when the session ends; nothing in it is ever read back except the character the host
 *                    sent, written there just before the game starts. (Test games only: the second, third...
 *                    joiner run-party.sh starts on one PC, identity file multiplayer-id-joinK.txt, use 20 + K, so
 *                    joiners welcomed at the same moment never write over each other's character there.)
 *
 * Only one co-op run exists at a time; a new one moves the old one aside to save/coop-old-DATE/. Every file
 * operation goes through SaveGuard.
 */
final class CoopSave {
    static final int RUN_SLOT = 20, SCRATCH_SLOT = scratchSlot();
    static final String ASIDE_PREFIX = "coop-old-";
    private static final String MOD_FOLDER = "delvermp", RUN_FILE = "run.txt", PLAYERS = "players", MODS_FILE = "mods.txt";

    private CoopSave() {
    }

    /** 21; in a test game with the identity file multiplayer-id-joinK.txt (K from 2 to 9), 20 + K (see above). */
    private static int scratchSlot() {
        String file = Dev.on() ? System.getenv("DELVERMP_ID_FILE") : null;
        if (file != null && file.trim().matches("multiplayer-id-join[2-9]\\.txt")) return 20 + (file.trim().charAt("multiplayer-id-join".length()) - '0');
        return 21;
    }

    // Paths, all built here from the slot numbers.

    static File slot(int slot) throws IOException {
        return SaveGuard.under(String.valueOf(slot));
    }

    static File progression(int slot) throws IOException {
        return SaveGuard.under("game_" + slot + ".dat");
    }

    private static File modFolder() throws IOException {
        return new File(slot(RUN_SLOT), MOD_FOLDER);
    }

    private static File characterFile(String id) throws IOException {
        if (!Identity.valid(id)) throw new IOException("not an identity: " + id);
        return new File(new File(modFolder(), PLAYERS), id + ".json");
    }

    // The host's run

    /** Whether a co-op run is saved: the game has written its player, as the menu checks for a slot. */
    static boolean runSaved() {
        try {
            return new File(slot(RUN_SLOT), "player.dat").isFile();
        } catch (IOException problem) {
            return false;
        }
    }

    static boolean runFolderExists() {
        try {
            return slot(RUN_SLOT).exists();
        } catch (IOException problem) {
            return false;
        }
    }

    /**
     * A new co-op run begins at the camp, never in the game's tutorial: the game starts a new game in the
     * tutorial unless the slot's progression says it was seen, so the run's progression is made to say so
     * (keeping whatever else it holds). For the moment before the game starts a new game in RUN_SLOT.
     */
    static void skipTutorial() {
        try {
            File file = progression(RUN_SLOT);
            Progression progression = null;
            byte[] kept = file.isFile() ? SaveGuard.read(file) : null;
            if (kept != null) {
                try {
                    progression = JsonUtil.fromJson(Progression.class, new String(kept, Characters.UTF8));
                } catch (Throwable unreadable) {
                    Main.log("the co-op run's progression could not be read (" + unreadable + "); a new one is made");
                }
            }
            if (progression != null && progression.sawTutorial) return;
            if (progression == null) progression = new Progression();
            progression.sawTutorial = true;
            boolean written = SaveGuard.write(file, JsonUtil.toJson(progression).getBytes(Characters.UTF8));
            Main.log(written ? "the new co-op run skips the tutorial" : "could NOT mark the tutorial as seen: the new co-op run may begin in it");
        } catch (Throwable problem) {
            Main.log("could not mark the tutorial as seen (" + problem + "): the new co-op run may begin in it");
        }
    }

    /**
     * Moves the co-op run (its folder and its game_20.dat) to save/coop-old-DATE/, so starting a new one never
     * loses an old one. True when nothing is left in the run's place.
     */
    static boolean moveAside(String why) {
        try {
            File run = slot(RUN_SLOT), progress = progression(RUN_SLOT);
            if (!run.exists() && !progress.exists()) return true;
            String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
            File aside = SaveGuard.under(ASIDE_PREFIX + stamp);
            for (int n = 2; aside.exists(); n++) aside = SaveGuard.under(ASIDE_PREFIX + stamp + "-" + n);
            if (!SaveGuard.mkdirs(aside)) return false;
            boolean moved = SaveGuard.move(run, new File(aside, String.valueOf(RUN_SLOT)))
                    && SaveGuard.move(progress, new File(aside, progress.getName()));
            Main.log("the co-op run was moved aside to " + aside + " (" + why + ")" + (moved ? "" : ", NOT all of it"));
            return moved && !run.exists() && !progress.exists();
        } catch (IOException problem) {
            Main.log("could not move the co-op run aside: " + problem);
            return false;
        }
    }

    /** What the mod keeps about the run beside the game's own save of it. */
    static final class Run {
        /** The host's level number when the run began (-1 for the game's first-run wilderness, else 0). */
        int startLevel;
        /** The party has been below the camp: new players may no longer join. */
        boolean descended;
        String created = "";
        /** Joiners in the run, by identity, with their names. */
        final TreeMap<String, String> members = new TreeMap<String, String>();

        static Run load() {
            try {
                byte[] bytes = SaveGuard.read(new File(modFolder(), RUN_FILE));
                if (bytes == null) return null;
                Properties read = new Properties();
                read.load(new ByteArrayInputStream(bytes));
                Run run = new Run();
                run.startLevel = Integer.parseInt(read.getProperty("startLevel", "0").trim());
                run.descended = Boolean.parseBoolean(read.getProperty("descended", "false").trim());
                run.created = read.getProperty("created", "");
                for (String key : read.stringPropertyNames()) {
                    if (key.startsWith("member.") && Identity.valid(key.substring(7))) run.members.put(key.substring(7), read.getProperty(key));
                }
                return run;
            } catch (Throwable problem) {
                Main.log("could not read the co-op run's " + RUN_FILE + ": " + problem);
                return null;
            }
        }

        static Run begin(int startLevel) {
            Run run = new Run();
            run.startLevel = startLevel;
            run.created = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            return run;
        }

        boolean save() {
            try {
                Properties out = new Properties();
                out.setProperty("startLevel", String.valueOf(startLevel));
                out.setProperty("descended", String.valueOf(descended));
                out.setProperty("created", created);
                for (String id : members.keySet()) out.setProperty("member." + id, members.get(id));
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                out.store(bytes, "Delver Multiplayer: who is in this co-op run");
                return SaveGuard.write(new File(modFolder(), RUN_FILE), bytes.toByteArray());
            } catch (IOException problem) {
                Main.log("could not save the co-op run's " + RUN_FILE + ": " + problem);
                return false;
            }
        }

        boolean member(String id) {
            return members.containsKey(id);
        }
    }

    /** The mods the saved run was last played with, or null (none kept: a new run, or one saved before 0.5.0). */
    static java.util.List<Mods.Entry> runMods() {
        try {
            byte[] bytes = SaveGuard.read(new File(modFolder(), MODS_FILE));
            return bytes == null ? null : Mods.parse(new String(bytes, Characters.UTF8));
        } catch (IOException problem) {
            Main.log("could not read the co-op run's " + MODS_FILE + ": " + problem.getMessage());
            return null;
        }
    }

    /** Keeps the mods the run is being played with, beside it (never in the level, never in another slot). */
    static void keepRunMods(java.util.List<Mods.Entry> mods) {
        try {
            if (!SaveGuard.write(new File(modFolder(), MODS_FILE), Mods.text(mods).getBytes(Characters.UTF8))) Main.log("could not keep the run's mods");
        } catch (IOException problem) {
            Main.log("could not keep the run's mods: " + problem);
        }
    }

    /** A joiner's character as last kept, or null (a member who never sent one, or nobody). */
    static byte[] character(String id) {
        try {
            return SaveGuard.read(characterFile(id));
        } catch (IOException problem) {
            Main.log("no character for " + id + ": " + problem.getMessage());
            return null;
        }
    }

    static boolean storeCharacter(String id, byte[] json) {
        try {
            return SaveGuard.write(characterFile(id), json);
        } catch (IOException problem) {
            Main.log("could not keep the character of " + id + ": " + problem);
            return false;
        }
    }

    /**
     * A member known by one id (their identity file's) is from now on known by another (their Steam id): the
     * run's list and their character move over. The old character file is removed once the new one is written.
     */
    static void renameMember(Run run, String from, String to, String name) {
        byte[] json = character(from);
        if (json != null && !storeCharacter(to, json)) {
            Main.log("could not move " + from + "'s character to " + to + "; they stay known by " + from + " too");
        } else {
            run.members.remove(from);
            try {
                if (json != null) SaveGuard.delete(characterFile(from));
            } catch (IOException problem) {
                Main.log("could not remove " + from + "'s old character file: " + problem);
            }
        }
        run.members.put(to, name);
        run.save();
        Main.log("the run knew " + name + " as " + from + "; from now on as " + to + (json != null ? ", with their character" : ""));
    }

    // The joiner's scratch game

    /** Throws away the joiner's scratch game: save/21/ and game_21.dat. */
    static void wipeScratch(String why) {
        try {
            File scratch = slot(SCRATCH_SLOT), progress = progression(SCRATCH_SLOT);
            if (!scratch.exists() && !progress.exists()) return;
            boolean gone = SaveGuard.delete(scratch) & SaveGuard.delete(progress);
            Main.log("the joiner's scratch save was cleared (" + why + ")" + (gone ? "" : ", NOT all of it"));
        } catch (IOException problem) {
            Main.log("could not clear the joiner's scratch save: " + problem);
        }
    }

    /**
     * Makes the scratch slot ready for the game to start in: empty, with a progression that gives the same
     * kind of new character the host's run began with, and, for a returning player, their character as the
     * host kept it, in the place the game loads a character from. The character is put in level 0 with no
     * warps behind it, so the game loads a small hand-made level for the moment before the host's arrives.
     */
    static boolean prepareScratch(byte[] character, boolean tutorialStart) {
        wipeScratch("a new session");
        try {
            Progression progression = new Progression();
            progression.sawTutorial = !tutorialStart;
            if (!SaveGuard.write(progression(SCRATCH_SLOT), JsonUtil.toJson(progression).getBytes(Characters.UTF8))) return false;
            if (character == null) return true;
            Player player = Characters.read(character);
            if (player == null) {
                Main.log("the character the host sent could not be read; starting with a new one");
                return true;
            }
            player.levelNum = 0;
            for (int i = 0; i < 1000; i++) {
                try {
                    player.popTravelPath();
                } catch (IllegalStateException empty) {
                    break;
                }
            }
            File folder = slot(SCRATCH_SLOT);
            byte[] json = JsonUtil.toJson(player).getBytes(Characters.UTF8);
            return SaveGuard.mkdirs(new File(folder, "levels")) && SaveGuard.write(new File(folder, "player.dat"), json);
        } catch (IOException problem) {
            Main.log("could not make the scratch save ready: " + problem);
            return false;
        }
    }
}
