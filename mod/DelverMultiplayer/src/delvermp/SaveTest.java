package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Test behaviour for the co-op save (Session, CoopSave), for games with nobody at the keyboard. Off unless
 * DELVERMP_TEST names these (called by Dev every frame):
 *
 *   census      log what the level holds (doors and which are open, breakables, items lying there) when a
 *               co-op game is first played, whenever its level changes, and when the test helper leaves or
 *               closes the game; and the player's character with each
 *   mark=N:T    host: T seconds after arriving in the N-th dungeon level of this game, open the nearest closed
 *               door with the game's own Door.use and break the nearest breakable with its own Breakable.hit
 *               (called directly), and write where they were to delvermp-test-marks.txt beside the game
 *   checkmarks  host: when the co-op run is first played, read that file and say whether the door is still
 *               open and the breakable still gone
 *   wear=T[:H]  T seconds after a co-op game is first played, put on the first armour in the pack and take the
 *               first weapon in hand (the game's own Player.equip, called directly), and lose H health (37 if not
 *               given), so a character has equipment and odd health to compare after it comes back (give each
 *               joiner its own H to tell their characters apart)
 *   kept        host: when the co-op run is first played, and every time a joiner's character is kept, log every
 *               player in the run's records (by name) with the character kept for them
 *   win=T       host: T seconds after the co-op run is first played, escape as the dungeon's exit does with
 *               the orb (GameApplication.ShowGameOverScreen(true), called directly): the game warps to its
 *               ending level; 8 seconds later the same call again, which there ends the run as won
 *   restart=T   T seconds after the game-over screen comes up, go on from it as a key press there does
 *               (GameOverScreen.startGameOver, called directly: the screen reads only the real keyboard)
 *   guardcheck  once the first screen is up, ask SaveGuard (directly) to delete, write and move the game's own slots,
 *               their game_N.dat, the options, paths that climb out with "..", and a file outside the save
 *               folder; each must be refused, and the decoy checksums show nothing was touched
 */
final class SaveTest {
    private static final String MARKS = "delvermp-test-marks.txt";
    private final boolean census = Dev.has("census"), check = Dev.has("checkmarks");
    private final int markLevel;
    private final float markAt, wearAt = Dev.value("wear") == null ? -1f : Float.parseFloat(Dev.value("wear").split(":")[0]);
    private final int wearHurt = Dev.value("wear") == null || !Dev.value("wear").contains(":") ? 37 : Integer.parseInt(Dev.value("wear").split(":")[1].trim());
    private final boolean kept = Dev.has("kept");
    private float playedClock;
    private boolean worn;
    private Level lastLevel;
    private Game lastGame;
    private int dungeons;
    private float clock;
    private boolean marked, checked;
    private final boolean guardCheck = Dev.has("guardcheck");
    private boolean guardChecked;
    private int menuFrames;
    private final float winAt = Dev.value("win") == null ? -1f : Float.parseFloat(Dev.value("win"));
    private int wins;
    private final float restartAt = Dev.value("restart") == null ? -1f : Float.parseFloat(Dev.value("restart"));
    private float overClock;

    SaveTest() {
        int level = -1;
        float at = -1f;
        String mark = Dev.value("mark");
        if (mark != null && mark.contains(":")) {
            level = Integer.parseInt(mark.split(":")[0].trim());
            at = Float.parseFloat(mark.split(":")[1].trim());
        }
        markLevel = level;
        markAt = at;
    }

    void frame(Game game, Main main) {
        if (guardCheck && !guardChecked && game == null && GameApplication.instance != null
                && GameApplication.instance.getScreen() != null && ++menuFrames > 60) {
            guardChecked = true;
            guardCheck();
        }
        if (restartAt >= 0f && GameApplication.instance != null && GameApplication.instance.gameoverScreen != null
                && GameApplication.instance.getScreen() == GameApplication.instance.gameoverScreen) {
            overClock += Gdx.graphics.getDeltaTime();
            if (overClock >= restartAt) {
                overClock = -1000f;
                Main.log("save test: going on from the game-over screen");
                GameApplication.instance.gameoverScreen.startGameOver();
                return;
            }
        } else if (overClock > 0f) {
            overClock = 0f;
        }
        if (game == null) return;
        boolean coop = game.getSaveSlot() == CoopSave.RUN_SLOT || game.getSaveSlot() == CoopSave.SCRATCH_SLOT;
        if (!coop) return;
        if (game != lastGame) {
            lastGame = game;
            playedClock = 0f;
            if (census) log(game, "first played (" + (game.getSaveSlot() == CoopSave.RUN_SLOT ? "the run" : "the scratch game") + ")");
            if (check && !checked && game.getSaveSlot() == CoopSave.RUN_SLOT) {
                checked = true;
                checkMarks(game);
            }
            if (kept && game.getSaveSlot() == CoopSave.RUN_SLOT) logKept("the run is first played");
        }
        if (game.level != lastLevel) {
            lastLevel = game.level;
            clock = 0f;
            if (game.level.levelName != null && game.level.levelName.startsWith("Dungeon")) dungeons++;
            if (census) log(game, "the level is now " + game.level.levelName);
        }
        clock += Gdx.graphics.getDeltaTime();
        playedClock += Gdx.graphics.getDeltaTime();
        if (!worn && wearAt >= 0f && playedClock >= wearAt) {
            worn = true;
            wear(game, wearHurt);
        }
        if (winAt >= 0f && wins < 2 && main.hosting() && game.getSaveSlot() == CoopSave.RUN_SLOT
                && playedClock >= winAt + 8f * wins) {
            wins++;
            Main.log("save test: escaping with the orb, call " + wins + ", in " + game.level.levelName);
            GameApplication.ShowGameOverScreen(true);
            return;
        }
        if (!marked && markLevel > 0 && dungeons == markLevel && clock >= markAt && main.hosting()) {
            marked = true;
            mark(game);
        }
    }

    /** Host, with kept: a joiner's character was just kept (Session). */
    static void characterKept() {
        if (Dev.has("kept")) logKept("a character was kept");
    }

    /** Every player in the run's records, by name, with the character the host keeps for them. */
    private static void logKept(String when) {
        CoopSave.Run run = CoopSave.Run.load();
        if (run == null) {
            Main.log("save test: kept characters, " + when + ": the run has no records yet");
            return;
        }
        StringBuilder out = new StringBuilder("save test: kept characters, " + when + ": " + run.members.size() + " player(s) in the run");
        for (java.util.Map.Entry<String, String> member : run.members.entrySet()) {
            byte[] json = CoopSave.character(member.getKey());
            com.interrupt.dungeoneer.entities.Player player = json == null ? null : Characters.read(json);
            out.append("; ").append(member.getValue().isEmpty() ? "(no name)" : member.getValue()).append(": ")
                    .append(json == null ? "none kept yet" : player == null ? "UNREADABLE" : Characters.describe(player));
        }
        Main.log(out.toString());
    }

    /** The test helper is about to leave or close the game. */
    void closing(Game game) {
        if (census && game != null && game.level != null) log(game, "as the test helper leaves the game");
    }

    private static void log(Game game, String when) {
        Level level = game.level;
        int doors = 0, breakables = 0, items = 0;
        StringBuilder open = new StringBuilder();
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (!entity.isActive || !entity.persists) continue;
                if (entity instanceof Door) {
                    doors++;
                    Door door = (Door) entity;
                    if (door.doorState == Door.DoorState.OPEN || door.doorState == Door.DoorState.OPENING) {
                        open.append(open.length() == 0 ? "" : " ").append(round(door.x)).append(',').append(round(door.y));
                    }
                } else if (entity instanceof Breakable) {
                    breakables++;
                } else if (entity instanceof Item) {
                    items++;
                }
            }
        }
        Main.log("census, " + when + ": " + level.levelName + " (level " + game.player.levelNum + "): " + doors + " doors, open at [" + open
                + "]; " + breakables + " breakables; " + items + " items lying there; me at " + round(game.player.x) + ", " + round(game.player.y)
                + "; my character: " + Characters.describe(game.player));
    }

    private static void guardCheck() {
        int before = SaveGuard.refusals, tries = 0, done = 0;
        try {
            String[] deletes = {"0", "1", "2", "3", "0/player.dat", "1/levels", "game_0.dat", "game_1.dat", "game_2.dat",
                "options.txt", "20/../1", "21/../../save/2", "coop-old-x/../0", "..", "../delver.jar", "", "GAME_2.DAT", "4"};
            for (String path : deletes) {
                tries++;
                if (SaveGuard.delete(SaveGuard.under(path))) done++;
            }
            tries++;
            if (SaveGuard.write(SaveGuard.under("2/player.dat"), new byte[] {1})) done++;
            tries++;
            if (SaveGuard.write(SaveGuard.under("game_1.dat"), new byte[] {1})) done++;
            tries++;
            if (SaveGuard.move(SaveGuard.under("0"), SaveGuard.under("coop-old-guard/0"))) done++;
            tries++;
            if (SaveGuard.move(SaveGuard.under("game_0.dat"), SaveGuard.under("20/game_0.dat"))) done++;
            tries++;
            if (SaveGuard.mkdirs(SaveGuard.under("1/levels/x"))) done++;
            tries++;
            if (SaveGuard.read(SaveGuard.under("0/player.dat")) != null) done++;
        } catch (IOException problem) {
            Main.log("save test: guard check could not run: " + problem);
            return;
        }
        Main.log("save test: guard check: " + tries + " operations on paths that are not the mod's, " + (SaveGuard.refusals - before)
                + " refused, " + done + " done");
    }

    private static void wear(Game game, int hurt) {
        com.interrupt.dungeoneer.entities.Player player = game.player;
        Item armour = null, weapon = null;
        for (Item item : player.inventory) {
            if (armour == null && item instanceof com.interrupt.dungeoneer.entities.items.Armor) armour = item;
            if (weapon == null && item instanceof Weapon) weapon = item;
        }
        if (armour != null) player.equip(armour);
        if (weapon != null) player.equip(weapon);
        player.hp = Math.max(1, player.hp - hurt);
        Main.log("save test: put on " + (armour == null ? "no armour" : armour.name) + ", took " + (weapon == null ? "no weapon" : weapon.name)
                + " in hand, lost " + hurt + " health: " + Characters.describe(player));
    }

    private static void mark(Game game) {
        Level level = game.level;
        Door door = null;
        Breakable crate = null;
        float doorAway = Float.MAX_VALUE, crateAway = Float.MAX_VALUE;
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (!entity.isActive || !entity.persists) continue;
                float away = (float) Math.hypot(entity.x - game.player.x, entity.y - game.player.y);
                if (entity instanceof Door && ((Door) entity).doorState == Door.DoorState.CLOSED && !((Door) entity).isLocked && away < doorAway) {
                    door = (Door) entity;
                    doorAway = away;
                } else if (entity instanceof Breakable && away < crateAway) {
                    crate = (Breakable) entity;
                    crateAway = away;
                }
            }
        }
        StringBuilder marks = new StringBuilder("level " + level.levelName + "\n");
        if (door != null) {
            door.use(game.player, 0f, 0f);
            marks.append("door ").append(door.x).append(' ').append(door.y).append('\n');
            Main.log("save test: opened the door at " + round(door.x) + ", " + round(door.y) + " (now " + door.doorState + ")");
        } else {
            Main.log("save test: no closed door in " + level.levelName);
        }
        if (crate != null) {
            crate.hit(0f, 0f, crate.hp + 5, 0f, Weapon.DamageType.PHYSICAL, game.player);
            marks.append("breakable ").append(crate.x).append(' ').append(crate.y).append('\n');
            Main.log("save test: broke the " + crate.getClass().getSimpleName() + " at " + round(crate.x) + ", " + round(crate.y) + " (health now " + crate.hp + ")");
        } else {
            Main.log("save test: no breakable in " + level.levelName);
        }
        try {
            Files.write(new File(MARKS).toPath(), marks.toString().getBytes("UTF-8"));
        } catch (Throwable problem) {
            Main.log("save test: could not write " + MARKS + ": " + problem);
        }
    }

    private static void checkMarks(Game game) {
        String[] lines;
        try {
            lines = new String(Files.readAllBytes(new File(MARKS).toPath()), "UTF-8").split("\\r?\\n");
        } catch (Throwable problem) {
            Main.log("save test: no marks to check (" + problem + ")");
            return;
        }
        Level level = game.level;
        StringBuilder out = new StringBuilder("save test: mark check in " + level.levelName + ":");
        for (String line : lines) {
            String[] part = line.trim().split(" ", 2);
            if (part.length < 2) continue;
            if (part[0].equals("level")) {
                out.append(" marked in ").append(part[1]).append(part[1].equals(level.levelName) ? " (this level)" : " (NOT this level)").append(';');
                continue;
            }
            String[] at = part[1].split(" ");
            float x = Float.parseFloat(at[0]), y = Float.parseFloat(at[1]);
            // A door moves as it swings open (by under a tile); a breakable that is still there has not moved.
            Entity found = null;
            float best = part[0].equals("door") ? 1f : 0.05f;
            for (Array<Entity> list : Ids.lists(level)) {
                if (list == null) continue;
                for (Entity entity : list) {
                    if (!entity.isActive) continue;
                    boolean kind = part[0].equals("door") ? entity instanceof Door : entity instanceof Breakable;
                    float away = (float) Math.hypot(entity.x - x, entity.y - y);
                    if (kind && away <= best) {
                        found = entity;
                        best = away;
                    }
                }
            }
            if (part[0].equals("door")) {
                out.append(" the door at ").append(round(x)).append(", ").append(round(y)).append(" is ")
                        .append(found == null ? "MISSING" : ((Door) found).doorState.toString()).append(';');
            } else {
                out.append(" the breakable at ").append(round(x)).append(", ").append(round(y)).append(" is ")
                        .append(found == null ? "gone" : "STILL THERE").append(';');
            }
        }
        Main.log(out.toString());
    }

    private static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
