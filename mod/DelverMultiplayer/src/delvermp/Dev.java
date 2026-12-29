package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.screens.LoadingScreen;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * For testing the mod without a person at each game. Off unless DELVERMP_TEST is set, to a comma list of:
 *
 *   slot=N      start the game in save slot N as soon as the menu is up (then host or join from inside it)
 *   host, join  press F9 or F10: from the menu once it is up, or with slot=N once that game is being played
 *               (the key goes into the game's own input, where Session reads it); a join that finds nobody
 *               listening is tried again every four seconds, eight times at most, but not after a refusal
 *   newrun      with host: Shift+F9, a new co-op run (the saved one is moved aside)
 *   stop=N      press F11 N seconds after the game starts
 *   save=N      N seconds after the game starts, leave the game for the menu as the pause menu's Quit does
 *               (the game saves it); quit=M later closes the window
 *   apart       on joining, stand two tiles from the host instead of on top of them
 *   spot=DX:DY  joiner: each time it takes the host's level, stand DX, DY tiles from where the host stands (or on
 *               the nearest open tile to that at the same height), so several joiners stand apart
 *   winshot=FILE   nine seconds into the game's win screen, a picture of it to this file
 *   spin        turn the player slowly, so a picture catches whatever is around
 *   face=A      keep the player looking along A degrees from the level's x axis (0 along x, 90 along y), so
 *               a picture shows what stands that way
 *   walk        move the player round a small circle, so the other game has movement to show
 *   pace=D      walk D tiles along x and back, every eight seconds, so the other games see a player walk
 *   descend=N   take the stairs down after N seconds in a level
 *   dungeon     keep taking the stairs down, eight seconds a level, until in a dungeon level (the first
 *               levels of a new game are the camp and the way in; never from the game's ending level)
 *   arena       in a dungeon level, stand in a flat, open, straight run of it: the host at its start
 *               (it looks for one), each joiner on a tile of its own by its slot: player 1 two tiles along
 *               from the host, 2 three, 3 four, 4 one; players 5 to 7 on open tiles beside the run (the run's
 *               fifth tile is left free for monster)
 *   plaza       host: in a dungeon level, stand at the middle of one side of an open, flat floor six tiles
 *               long and five wide (with nothing standing on it, if the level has such a floor; three wide if
 *               it has none five wide; the log says which), looking along it with face=0; joiners given
 *               spot=DX:DY (DX 2 to 5, DY -2 to 2) then stand in view on tiles of their own, for a picture
 *               of the whole party (a row of five at DX 3 and two more at 5:-1 and 5:1 shows all seven)
 *   monster     host: once the other player is shown, put a skeleton three tiles beyond them (with
 *               arena: further along the run)
 *   tough       give the player 200 health, to outlast a test
 *   unhurt      the player takes no damage (the game's own godMode)
 *   pathcheck   host: every five seconds, check that the steps counted to each player are those the game itself would write on
 *               every place of the level, and log how long each way takes (Paths)
 *   crowd=N[+N...]:T:S  host: T seconds after another player is first shown (in a dungeon level, with dungeon), fill the
 *               level with skeletons until N monsters live in it, on the open tiles nearest the host (none within three
 *               tiles of a player); with more than one N, the next every S seconds. For seeing what many monsters cost
 *   measure=N   the "measure:" lines (Meter) every N seconds, not every 30
 *   shot=DIR    save a picture of the screen to DIR every two seconds
 *   quit=N      close the game N seconds after it starts
 *   small       a 640 by 360 window, so several test games fit on one screen
 *   size=W:H    a window of that size instead (for a picture of the screen worth keeping)
 *   keepfilter  leave a screen filter in the options that no mod provides (LostFilter), to see the black and
 *               magenta picture the game then draws (0.5.1 and before)
 *   at=X:Y      where on the screen to put the window
 *   figure=NAME this player's figure (one of Figure.NAMES, an underscore for a space: GOBLIN_WARRIOR), set at
 *               start through the same setter a menu would use, so it is kept in this game's settings file
 *   figurekey=T[:S]  press F7 (the next figure) T seconds after the game starts, and again every S seconds;
 *               on the menu, with shot=DIR, a picture of it a second later (DIR/menu-N.png)
 *   mainmenu=T  T seconds after the game starts, go from the title screen to the main menu (as any key does)
 *   garbage=T:N at T seconds, once connected, send N pairs of messages the other game cannot read (a broken
 *               game): a short monster state and a level of noise
 *   gatecheck   once a game is played, check SafeLoad's gate on a few things made here (SafeLoadTest)
 *   tags=on|off the name tags setting (Settings.NAME_TAGS), set at start and kept
 *   connection=on|off  how the connection is doing, on the screen (Settings.READOUT), set at start and kept
 *   name=NAME   this player's name (as the menu's Name field sets it, kept in the identity file), set at start;
 *               test games use invented names (Ava, Ben, Cy, Dee, ...), never a real one
 *   party=N     host: its room and run take N players at most, the host among them (Session.MIN_PLAYERS to
 *               MAX_PLAYERS, and in a test up to 255, for pretend players: tools/run-crowd.sh), in place of the
 *               player's setting, which is left as it is (Session.partySize)
 *   toughlog    host: log each monster as it is given its toughness for the number of players (name, health
 *               before and after, factor, players, experience), and, on each level it enters, every monster
 *               there with its health and factor, marked "(before)" if it had its toughness already (a level
 *               come back to, a co-op save loaded again) or "(now)". Without it the host still logs one line a
 *               level: how many monsters had their toughness before and how many were given it (Toughness)
 *
 * The mod check (Mods; stand-in mods to test it with: tools/stand-in-mods.sh):
 *   modsoff=A+B   switch the mod folders A and B off in this game's memory only (never written to
 *               save/modslist.dat), so two test games sharing one mods folder can have different mods
 *   modsgone=A+B  as modsoff, and this game behaves as if those folders were not there at all
 *   modsgarbage[=short]  joiner: its HELLO carries a broken list of mods (too many lines, or with =short one
 *               bad line); host: its Link.MODS does
 *   modsoffat=T:A+B  as modsoff, T seconds after the start (a player switching mods in the game's own Mods menu)
 *   modsquiet   joiner in a waiting room: does not tell the host when its mods change (to see the check on WELCOME)
 *   protocol=N  say protocol N instead of Session.PROTOCOL (5 is 0.4.0's), to see an older or newer game refused
 *   nofloors    joiner: its HELLO does not say it knows Custom Game's levels of floors (Link.FLOORS), as 0.5.3's does not,
 *               to see a host sharing one send it away; nor that it knows Shorthand
 *   noshort     joiner: its HELLO does not say it knows Shorthand (Link.MIRROR_SHORT), as 0.6.2's does not
 *
 * Every two seconds in a game, a "me ..." line says where this player is and where the first other player is
 * shown, and how many frames a second the game draws; while connected, a "players:" line says, for each other player by slot and name, where
 * their game says they are and where this game shows them (or that it does not).
 *
 * The name tag's own test options (tagtour, tagshots) are described in NameTagTest.
 *
 * The test stand-in for Steam P2P (standin, refuse=P, lag=MS, goquiet=T, nofail, peer=NAME, allow=A+B) is described in
 * StandInCarrier. With Steam on (a steam_appid.txt in the test copy):
 *   steamprobe  search for this mod's lobbies once Steam is up, and log every one found
 *   steamself   count this player's own SteamID as a Steam friend (two test games share one account)
 *   p2pself     send P2P packets to this player's own SteamID and log where they arrive
 *   lobby=TYPE  the hosted lobby's type: private (the default in tests), invisible (found by a search, not
 *               shown to friends), friends, public (the default outside tests)
 * A test game with Steam on must not play: it closes at once if asked for anything but standing still
 * (STEAM_SAFE lists what it may do), and its player takes no damage (the game's own godMode), so nothing can
 * earn an achievement or a statistic on the Steam account, not even a death.
 */
final class Dev {
    private final Main main;
    /** garbage=T:N: at T seconds, once connected, send N messages the other game cannot read. */
    private String[] garbageAt;
    /** crowd=: the numbers of monsters still to come, and the seconds until the next. */
    private java.util.ArrayDeque<Integer> crowds;
    private float crowdIn, crowdEvery;
    private boolean garbageSent;
    private int slot = -1;
    private boolean host, join, apart, spin, walk, monster, tough, dungeon, arena, plaza;
    private Level plazaLevel;
    private Level arenaLevel;
    private int[] run;
    private Level lastLevel;
    private float levelClock;
    private Monster spawned;
    private float descendAfter = -1f, walked;
    /** spot=DX:DY and pace=D (see the class comment). */
    private int[] spot;
    private float pace, paced, face = Float.NaN;
    private String shotFolder;
    private float quitAfter = -1f;

    private int framesWithScreen, framesPlaying, framesInMenu;
    private boolean started, connected, placed, saved, stopped;
    private float saveAfter = -1f, stopAfter = -1f, retryClock;
    private int tries;
    private boolean joinedOnce;
    /** A key held in the game's input for a few frames: its code, the shift held with it, frames left. */
    private int keyHeld = -1, keyFrames;
    private boolean shiftHeld;
    private final SaveTest saveTest = new SaveTest();
    private float shotClock, playClock, reportClock, runClock;
    private int shots;
    private boolean settingsDone, mainMenuShown;
    private float figureKeyAt = -1f, figureKeyEvery = -1f, menuShotAt = -1f;
    private final NameTagTest nameTagTest;

    /** Every option asked for, by name, with its value ("" for one without); empty when not testing. */
    private static final java.util.Map<String, String> options = new java.util.LinkedHashMap<String, String>();

    static {
        String wanted = System.getenv("DELVERMP_TEST");
        if (wanted != null) {
            for (String part : wanted.split(",")) {
                String word = part.trim();
                if (word.isEmpty()) continue;
                int equals = word.indexOf('=');
                options.put(equals < 0 ? word : word.substring(0, equals), equals < 0 ? "" : word.substring(equals + 1));
            }
        }
    }

    /** Options a test game may have with Steam on: none of them plays (see the class comment). */
    private static final java.util.Set<String> STEAM_SAFE = new java.util.HashSet<String>(java.util.Arrays.asList(
            "host", "join", "newrun", "small", "at", "size", "quit", "stop", "save", "shot", "steamprobe", "steamself", "p2pself", "lobby", "menu"));
    private boolean steamChecked;

    /** Whether this is a test game at all (DELVERMP_TEST set). */
    static boolean on() {
        return !options.isEmpty();
    }

    /** For a feature's own test behaviour: whether DELVERMP_TEST names this option. */
    static boolean has(String option) {
        return options.containsKey(option);
    }

    /** The value given to an option ("name=value"), or null when it was not asked for. */
    static String value(String option) {
        return options.get(option);
    }

    static Dev ifWanted(Main main) {
        String wanted = System.getenv("DELVERMP_TEST");
        return wanted == null || wanted.trim().isEmpty() ? null : new Dev(main, wanted);
    }

    private Dev(Main main, String wanted) {
        this.main = main;
        for (String part : wanted.split(",")) {
            String word = part.trim();
            if (word.startsWith("slot=")) slot = Integer.parseInt(word.substring(5));
            else if (word.startsWith("shot=")) shotFolder = word.substring(5);
            else if (word.startsWith("quit=")) quitAfter = Float.parseFloat(word.substring(5));
            else if (word.startsWith("save=")) saveAfter = Float.parseFloat(word.substring(5));
            else if (word.startsWith("stop=")) stopAfter = Float.parseFloat(word.substring(5));
            else if (word.equals("host")) host = true;
            else if (word.equals("join")) join = true;
            else if (word.equals("apart")) apart = true;
            else if (word.equals("spin")) spin = true;
            else if (word.equals("walk")) walk = true;
            else if (word.equals("monster")) monster = true;
            else if (word.equals("dungeon")) dungeon = true;
            else if (word.equals("arena")) arena = true;
            else if (word.equals("plaza")) plaza = true;
            else if (word.equals("tough")) tough = true;
            else if (word.startsWith("descend=")) descendAfter = Float.parseFloat(word.substring(8));
            else if (word.startsWith("spot=") && word.contains(":")) {
                String[] parts = word.substring(5).split(":");
                spot = new int[] {Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim())};
            } else if (word.startsWith("pace=")) pace = Float.parseFloat(word.substring(5));
            else if (word.startsWith("face=")) face = Float.parseFloat(word.substring(5));
            else if (word.startsWith("figurekey=")) {
                String[] times = word.substring(10).split(":");
                figureKeyAt = Float.parseFloat(times[0]);
                if (times.length > 1) figureKeyEvery = Float.parseFloat(times[1]);
            }
        }
        nameTagTest = new NameTagTest(main);
        Main.log("test helper on: " + wanted);
    }

    private float wonFor;

    void everyFrame() {
        if (has("winshot") && Victory.showing()) {
            float before = wonFor;
            wonFor += Gdx.graphics.getDeltaTime();
            if (before < 9f && wonFor >= 9f) {
                picture(value("winshot"));
                Main.log("test helper: a picture nine seconds into the win screen");
            }
        }
        if (slot >= 0 && !started && GameApplication.instance != null && GameApplication.instance.getScreen() != null) {
            if (++framesWithScreen > 90) {
                started = true;
                GameApplication.SetScreen(new LoadingScreen("LOADING", slot));
                Main.log("test helper: starting slot " + slot);
            }
        }
        if (!placed) {
            placed = true;
            if (has("small")) Gdx.graphics.setWindowedMode(640, 360);
            String size = value("size");
            if (size != null && size.contains(":")) {
                Gdx.graphics.setWindowedMode(Integer.parseInt(size.split(":")[0].trim()), Integer.parseInt(size.split(":")[1].trim()));
            }
            String at = value("at");
            if (at != null && at.contains(":")) {
                org.lwjgl.opengl.Display.setLocation(Integer.parseInt(at.split(":")[0].trim()), Integer.parseInt(at.split(":")[1].trim()));
            }
        }
        if (!steamChecked && steamUp()) {
            steamChecked = true;
            for (String option : options.keySet()) {
                if (!STEAM_SAFE.contains(option)) {
                    Main.log("test helper: Steam is on and \"" + option + "\" would play; closing the game now (a test with Steam on only stands still)");
                    Gdx.app.exit();
                    return;
                }
            }
            Main.log("test helper: Steam is on; every option asked for is one that stands still");
        }
        float delta = Gdx.graphics.getDeltaTime();
        holdKey();
        if (!settingsDone) {
            settingsDone = true;
            if (value("figure") != null) main.chooseFigure(value("figure").replace('_', ' '));
            if (value("connection") != null) Settings.set(Settings.READOUT, !value("connection").equalsIgnoreCase("off"));
            if (value("tags") != null) Settings.set(Settings.NAME_TAGS, !value("tags").equalsIgnoreCase("off"));
            if (value("name") != null) Identity.rename(value("name").replace('_', ' '));
            Main.log("test helper: this player's figure is the " + Main.myFigure() + "; name tags " + (Settings.on(Settings.NAME_TAGS, true) ? "on" : "off")
                    + " (" + Settings.fileName() + ")");
        }
        // Counted in menus and on a game-over screen too, so a test game always closes.
        runClock += delta;
        if (figureKeyAt >= 0f && runClock > figureKeyAt && keyHeld < 0) {
            figureKeyAt = figureKeyEvery > 0f ? figureKeyAt + figureKeyEvery : -1f;
            Main.log("test helper: pressing F7");
            press(Input.Keys.F7, false);
            // On the menu, with shot=DIR: a picture of the line it shows, a second later.
            if (shotFolder != null && Main.playing() == null) menuShotAt = runClock + 1f;
        }
        if (!mainMenuShown && value("mainmenu") != null && runClock > Float.parseFloat(value("mainmenu")) && Main.playing() == null) {
            mainMenuShown = true;
            Main.log("test helper: going to the main menu");
            GameApplication.ShowMainMenuScreen();
        }
        if (menuShotAt >= 0f && runClock > menuShotAt) {
            menuShotAt = -1f;
            String file = shotFolder + "/menu-" + (++shots) + ".png";
            picture(file);
            Main.log("test helper: picture of the menu " + file);
        }
        if (quitAfter > 0f && runClock > quitAfter) {
            quitAfter = -1f;
            saveTest.closing(Main.playing());
            Main.log("test helper: closing the game");
            Gdx.app.exit();
            return;
        }
        if (!saved && saveAfter > 0f && runClock > saveAfter) {
            saved = true;
            saveTest.closing(Main.playing());
            Main.log("test helper: leaving the game for the menu, as the pause menu's Quit does");
            if (com.interrupt.dungeoneer.overlays.OverlayManager.instance != null) com.interrupt.dungeoneer.overlays.OverlayManager.instance.clear();
            GameApplication.ShowMainMenuScreen();
            return;
        }
        if (garbageAt == null && value("garbage") != null) garbageAt = value("garbage").split(":");
        if (garbageAt != null && garbageAt.length == 2 && !garbageSent && runClock > Float.parseFloat(garbageAt[0]) && main.connected()) {
            garbageSent = true;
            int count = Integer.parseInt(garbageAt[1]);
            // Broken on purpose: a monster-state message three bytes long (and one in Shorthand), and a "level" of noise after a
            // proper level header, which no game can read.
            byte[] level = new byte[4096];
            new java.util.Random(7).nextBytes(level);
            java.nio.ByteBuffer.wrap(level).putInt(999).putInt(1).putFloat(1f).putFloat(1f).putFloat(0.5f).putFloat(0f);
            for (int i = 0; i < count; i++) {
                main.send(Link.MIRROR_STATE, new byte[] {1, 2, 3});
                // And one in Shorthand, of this level, cut off in the middle of a monster.
                java.io.ByteArrayOutputStream cut = new java.io.ByteArrayOutputStream();
                Shorthand.begin(cut, main.mirror.epoch(), false, i);
                cut.write(2);
                cut.write(255);
                cut.write(200);
                main.send(Link.MIRROR_SHORT, cut.toByteArray());
                main.send(Link.LEVEL, level);
            }
            Main.log("test helper: sent " + count + " broken message(s)");
        }
        if (!stopped && stopAfter > 0f && runClock > stopAfter) {
            stopped = true;
            Main.log("test helper: pressing F11");
            press(Input.Keys.F11, false);
        }
        // From the menu, unless a slot was asked for: once the menu (or the screens before it) has been up a while.
        if (slot < 0 && !connected && (host || join) && GameApplication.instance != null && Main.playing() == null
                && GameApplication.instance.getScreen() != null && ++framesInMenu > 90) {
            connected = true;
            pressHostOrJoin("from the menu");
        }
        retryJoin(delta);
        Game game = Main.playing();
        saveTest.frame(game, main);
        if (game == null) return;
        if (steamChecked && !game.player.godMode) {
            game.player.godMode = true;
            Main.log("test helper: Steam is on, so this player takes no damage (godMode)");
        }
        if (slot >= 0 && !connected && ++framesPlaying > 60) {
            connected = true;
            pressHostOrJoin("from inside the game in slot " + game.getSaveSlot());
        }
        if (spin) game.player.rot += delta * 0.8f;
        // A player looks along (sin rot, cos rot) in x and y.
        else if (!Float.isNaN(face)) game.player.rot = (float) Math.toRadians(90.0 - face);
        if (tough) {
            tough = false;
            game.player.maxHp = 200;
            game.player.hp = 200;
        }
        reportClock += delta;
        if (reportClock > 2f) {
            reportClock = 0f;
            Peer first = main.firstPeer();
            float[] other = first == null ? null : first.standInAt();
            Player me = game.player;
            Main.log("me " + me.x + ", " + me.y + ", " + me.z + " in " + game.level.levelName
                    + (other == null ? "; other player not shown" : "; other player shown at " + other[0] + ", " + other[1] + ", " + other[2])
                    + "; health " + me.hp + "; " + menuState() + ", game clock " + Math.round(game.time) + " (counts only while the game runs); "
                    + Gdx.graphics.getFramesPerSecond() + " frames a second");
            if (!main.peers().isEmpty()) Main.log(players());
            if (spawned != null && other != null) {
                RemotePlayer seen = main.monsters.remote(first);
                float sx = seen != null ? seen.x : first.x(), sy = seen != null ? seen.y : first.y();
                Main.log("skeleton at " + spawned.x + ", " + spawned.y + (spawned.isAlive() ? "" : " (dead)") + (spawned.alerted ? ", alerted" : ", not alerted")
                        + ", " + away(spawned, other[0], other[1]) + " from the other player, " + away(spawned, me.x, me.y) + " from me; "
                        + onPlayers(game.level) + " monster(s) on the other player;" + inside(spawned)
                        + "; sees the other player: through the level " + game.level.canSee(spawned.x, spawned.y, sx, sy)
                        + ", past doors " + game.level.canSeeIncludingDoors(spawned.x, spawned.y, sx, sy, 17f)
                        + "; stand-in for monsters at " + (seen != null ? sx + ", " + sy : "none")
                        + "; hostile " + spawned.hostile + "; other down " + main.downed.down(first) + ", me down " + main.downed.meDown());
            }
        }
        // After any descent asked for, and again every two seconds until there is somewhere to put it.
        boolean arrived = !dungeon || inDungeon(game);
        if (arena && arrived && main.hosting() && arenaLevel != game.level) {
            arenaLevel = game.level;
            run = run(game);
            if (run != null) stand(game, run[0], run[1]);
            Main.log("test helper: " + (run == null ? "no flat run in this level" : "flat run from " + run[0] + ", " + run[1]));
        }
        if (plaza && main.hosting() && plazaLevel != game.level && inDungeon(game)) {
            plazaLevel = game.level;
            int[] found = plaza(game, 2, true);
            if (found == null) found = plaza(game, 2, false);
            if (found == null) found = plaza(game, 1, true);
            if (found == null) found = plaza(game, 1, false);
            if (found != null) stand(game, found[0], found[1]);
            Main.log("test helper: " + (found == null ? "no open floor in this level" : "open floor from " + found[0] + ", " + found[1] + ", " + found[2] + " tile(s) to each side"));
        }
        if (has("unhurt")) game.player.godMode = true;
        if (has("crowd") && arrived && main.hosting()) crowd(game, delta);
        Peer first = main.firstPeer();
        if (monster && arrived && descendAfter < 0f && first != null && first.standInAt() != null && reportClock == 0f) {
            monster = !spawnMonster(game, first.standInAt());
        }
        if (pace > 0f) {
            // Along x and back, by its own steps, so it starts and ends where the player stands.
            float before = (float) Math.sin(paced * Math.PI / 4.0), after = (float) Math.sin((paced + delta) * Math.PI / 4.0);
            game.player.x += (after - before) * pace * 0.5f;
            paced += delta;
        }
        if (walk) {
            // Round a circle 0.4 across, by its own steps so it starts and ends where the player stands.
            game.player.x += (float) (Math.cos(walked + delta * 2f) - Math.cos(walked)) * 0.4f;
            game.player.y += (float) (Math.sin(walked + delta * 2f) - Math.sin(walked)) * 0.4f;
            walked += delta * 2f;
        }
        if (shotFolder != null) takeShots(delta);
        nameTagTest.frame(game, delta);
        playClock += delta;
        if (game.level != lastLevel) {
            lastLevel = game.level;
            levelClock = 0f;
        }
        levelClock += delta;
        boolean onward = dungeon && !inDungeon(game) && !PitTest.inPit(game.level) && !ending(game) && levelClock > 8f;
        if (onward || (descendAfter > 0f && playClock > descendAfter)) {
            descendAfter = -1f;
            levelClock = 0f;
            Main.log("test helper: taking the stairs down");
            StairsGate.letThrough("the test helper's own stairs down");
            GameApplication.ShowLevelChangeScreen(new Stairs(Stairs.StairDirection.down));
            return;
        }
    }

    private static boolean steamUp() {
        try {
            return com.codedisaster.steamworks.SteamAPI.isSteamRunning();
        } catch (Throwable notThere) {
            return false;
        }
    }

    private void pressHostOrJoin(String where) {
        if (host && !has("menu")) {   // a host given menu steps hosts through the menu (its waiting room)
            Main.log("test helper: pressing " + (has("newrun") ? "Shift+F9" : "F9") + " " + where);
            press(Input.Keys.F9, has("newrun"));
        } else if (join && !has("menu")) {   // a joiner given menu steps joins through the menu
            tries++;
            Main.log("test helper: pressing F10 " + where);
            press(Input.Keys.F10, false);
        }
    }

    /** A join that found nobody listening (the host's game still starting) is tried again. */
    private void retryJoin(float delta) {
        if (main.session.joined()) joinedOnce = true;
        // Only until the first join: a game that left on purpose (stop=N) or was refused stays out.
        if (!join || !connected || joinedOnce || tries >= 8 || main.session.refusedBecause != null) return;
        if (main.session.state() != Session.State.IDLE) {
            retryClock = 0f;
            return;
        }
        retryClock += delta;
        if (retryClock > 4f) {
            retryClock = 0f;
            pressHostOrJoin("again");
        }
    }

    /** Puts a key down in the game's own input for three frames (with shift, if asked), then lets it go. */
    private void press(int key, boolean shift) {
        keyHeld = key;
        shiftHeld = shift;
        keyFrames = 3;
        setKey(key, true);
        if (shift) setKey(Input.Keys.SHIFT_LEFT, true);
    }

    private void holdKey() {
        if (keyHeld < 0) return;
        if (--keyFrames > 0) {
            setKey(keyHeld, true);
            if (shiftHeld) setKey(Input.Keys.SHIFT_LEFT, true);
            return;
        }
        setKey(keyHeld, false);
        if (shiftHeld) setKey(Input.Keys.SHIFT_LEFT, false);
        keyHeld = -1;
    }

    private static void setKey(int key, boolean down) {
        GameInput input = GameApplication.instance == null ? null : GameApplication.instance.input;
        if (input != null && key > 0 && key < input.keysDown.length) input.keysDown[key] = down;
    }

    /** For the report: the menu on top, and whether it stops the game (GameScreen skips the game's tick then). */
    private static String menuState() {
        com.interrupt.dungeoneer.overlays.OverlayManager overlays = com.interrupt.dungeoneer.overlays.OverlayManager.instance;
        com.interrupt.dungeoneer.overlays.Overlay current = overlays == null ? null : overlays.current();
        if (current == null) return "no menu";
        return "menu " + current.getClass().getSimpleName() + (current.pausesGame ? " (stops the game)" : " (the game goes on)");
    }

    /** The game's ending level (the warp a win makes), which no stairs lead on from. */
    static boolean ending(Game game) {
        String file = game.level.levelFileName;
        return file != null && file.endsWith("camp-ending.bin");
    }

    private static boolean inDungeon(Game game) {
        String name = game.level.levelName;
        return name != null && name.startsWith("Dungeon");
    }

    private static float away(Monster monster, float x, float y) {
        return Math.round(Math.hypot(monster.x - x, monster.y - y) * 100f) / 100f;
    }

    /** A skeleton on flat, open ground near the other player and nearer them than this one. */
    private boolean spawnMonster(Game game, float[] other) {
        Player me = game.player;
        Level level = game.level;
        if (arena) {
            // Only once the other player has taken their place two tiles along.
            if (run == null || Math.hypot(other[0] - (run[0] + 2.5f), other[1] - (run[1] + 0.5f)) > 0.5) return false;
            return put(level, run[0] + 5.5f, run[1] + 0.5f, "five tiles along the run, three past the other player");
        }
        int ox = (int) other[0], oy = (int) other[1];
        float floor = level.getTile(ox, oy).floorHeight;
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int far = 3; far >= 2; far--) {
            for (int[] way : ways) {
                boolean clear = true;
                for (int step = 1; step <= far && clear; step++) {
                    Tile tile = level.getTile(ox + way[0] * step, oy + way[1] * step);
                    clear = tile.IsFree() && Math.abs(tile.floorHeight - floor) < 0.26f;
                }
                float x = ox + way[0] * far + 0.5f, y = oy + way[1] * far + 0.5f;
                if (!clear || Math.hypot(x - other[0], y - other[1]) >= Math.hypot(x - me.x, y - me.y)) continue;
                return put(level, x, y, far + " tiles from the other player over flat ground");
            }
        }
        Main.log("test helper: no flat ground near the other player to put a monster on");
        return false;
    }

    private void crowd(Game game, float delta) {
        if (crowds == null) {
            Peer first = main.firstPeer();
            if (first == null || first.standInAt() == null) return;
            String[] parts = value("crowd").split(":");
            crowds = new java.util.ArrayDeque<Integer>();
            for (String number : parts[0].split("\\+")) crowds.add(Integer.parseInt(number.trim()));
            crowdIn = parts.length > 1 ? Float.parseFloat(parts[1]) : 0f;
            crowdEvery = parts.length > 2 ? Float.parseFloat(parts[2]) : 20f;
        }
        if (crowds.isEmpty() || (crowdIn -= delta) > 0f) return;
        crowdIn = crowdEvery;
        final Level level = game.level;
        final float hx = game.player.x, hy = game.player.y;
        int wanted = crowds.poll(), living = 0, made = 0;
        for (int i = 0; i < level.entities.size; i++) {
            if (level.entities.get(i) instanceof Monster && ((Monster) level.entities.get(i)).isAlive()) living++;
        }
        java.util.List<int[]> open = new java.util.ArrayList<int[]>();
        for (int y = 1; y < level.height - 1; y++) {
            for (int x = 1; x < level.width - 1; x++) {
                Tile tile = level.getTile(x, y);
                if (!tile.IsFree() || tile.isWater() || tile.hide || tile.tileSpaceType != Tile.TileSpaceType.EMPTY || tile.ceilHeight - tile.floorHeight < 1f) continue;
                boolean near = Math.hypot(x + 0.5f - hx, y + 0.5f - hy) < 3.0;
                for (Peer peer : main.peers()) near |= Math.hypot(x + 0.5f - peer.x(), y + 0.5f - peer.y()) < 3.0;
                if (!near && level.checkEntityCollision(x + 0.5f, y + 0.5f, tile.floorHeight + 0.5f, 0.3f) == null) open.add(new int[] {x, y});
            }
        }
        java.util.Collections.sort(open, new java.util.Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Double.compare(Math.hypot(a[0] + 0.5f - hx, a[1] + 0.5f - hy), Math.hypot(b[0] + 0.5f - hx, b[1] + 0.5f - hy));
            }
        });
        Monster last = spawned;
        for (int[] tile : open) {
            if (living + made >= wanted) break;
            if (put(level, tile[0] + 0.5f, tile[1] + 0.5f, null)) made++;
        }
        spawned = last;
        Main.log("test helper: a crowd: " + made + " skeletons put in, " + (living + made) + " monsters now, of " + wanted + " wanted (" + open.size() + " open tiles)");
    }

    private boolean put(Level level, float x, float y, String where) {
        Monster skeleton = Game.GetMonsterManager().GetMonster("UNDEAD", "SKELETON");
        if (skeleton == null) skeleton = Game.GetMonsterManager().GetRandomMonster("DUNGEON");
        if (skeleton == null) return false;
        skeleton.x = x;
        skeleton.y = y;
        skeleton.z = level.getTile((int) x, (int) y).getFloorHeight(x, y) + 0.5f;
        level.SpawnEntity(skeleton);
        spawned = skeleton;
        if (where != null) Main.log("test helper: " + skeleton.name + " put at " + x + ", " + y + ", " + where);
        return true;
    }

    /**
     * A run of six open tiles in a row going up in x, near enough level, with nothing standing in it, and
     * not far above or below where the player is now.
     */
    private static int[] run(Game game) {
        Level level = game.level;
        float here = level.getTile((int) game.player.x, (int) game.player.y).floorHeight;
        for (int y = 1; y < level.height - 1; y++) {
            for (int x = 1; x < level.width - 6; x++) {
                float floor = level.getTile(x, y).floorHeight;
                boolean good = Math.abs(floor - here) < 3f;
                for (int i = 0; i < 6 && good; i++) {
                    Tile tile = level.getTile(x + i, y);
                    // Whole open tiles only: the middle of a tile with an angled wall can be behind the wall,
                    // where nothing sees the player put there.
                    good = tile.IsFree() && !tile.isWater() && !tile.hide && tile.tileSpaceType == Tile.TileSpaceType.EMPTY
                            && Math.abs(tile.floorHeight - floor) < 0.26f && tile.ceilHeight - tile.floorHeight >= 1f
                            && level.checkEntityCollision(x + i + 0.5f, y + 0.5f, tile.floorHeight + 0.5f, 0.3f) == null;
                }
                // ...and each end of the run in sight of the other.
                if (good && level.canSee(x + 0.5f, y + 0.5f, x + 5.5f, y + 0.5f) && level.canSee(x + 5.5f, y + 0.5f, x + 0.5f, y + 0.5f)) {
                    return new int[] {x, y};
                }
            }
        }
        return null;
    }

    /** plaza: the middle of the low-x side of an open, flat floor six tiles along x and 2 x half + 1 wide. */
    private static int[] plaza(Game game, int half, boolean empty) {
        Level level = game.level;
        for (int y = 1 + half; y < level.height - 1 - half; y++) {
            for (int x = 1; x < level.width - 6; x++) {
                float floor = level.getTile(x, y).floorHeight;
                boolean good = true;
                for (int i = 0; i < 6 && good; i++) {
                    for (int j = -half; j <= half && good; j++) {
                        Tile tile = level.getTile(x + i, y + j);
                        good = tile.IsFree() && !tile.isWater() && !tile.hide && tile.tileSpaceType == Tile.TileSpaceType.EMPTY
                                && Math.abs(tile.floorHeight - floor) < 0.26f && tile.ceilHeight - tile.floorHeight >= 1f
                                && (!empty || level.checkEntityCollision(x + i + 0.5f, y + j + 0.5f, tile.floorHeight + 0.5f, 0.3f) == null);
                    }
                }
                if (good) return new int[] {x, y, half};
            }
        }
        return null;
    }

    private static void stand(Game game, int x, int y) {
        Player player = game.player;
        player.x = x + 0.5f;
        player.y = y + 0.5f;
        player.z = game.level.getTile(x, y).floorHeight + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
    }

    /** Host: how many monsters in the level last took their turn against another player (Monsters.targetOf). */
    private int onPlayers(Level level) {
        int on = 0;
        for (com.interrupt.dungeoneer.entities.Entity entity : level.entities) {
            if (entity instanceof Monster && main.monsters.targetOf((Monster) entity) != null) on++;
        }
        return on;
    }

    /** A monster's private workings, for the log. */
    private static String inside(Monster monster) {
        StringBuilder out = new StringBuilder();
        for (String name : new String[] {"playerdist", "foundPath", "attacktimer", "stuckWanderTimer", "targetx", "targety", "canSafelyNavigateToTarget"}) {
            try {
                java.lang.reflect.Field field = Monster.class.getDeclaredField(name);
                field.setAccessible(true);
                out.append(' ').append(name).append('=').append(field.get(monster));
            } catch (Throwable hidden) {
                out.append(' ').append(name).append("=?");
            }
        }
        return out.toString();
    }

    /** For the report: this game's slot, and for each other player, where their game says they are and where they are shown. */
    private String players() {
        StringBuilder out = new StringBuilder("players: this game is player " + main.mySlot() + " (" + Identity.name() + ")");
        for (Peer peer : main.peers()) {
            float[] shown = peer.standInAt();
            out.append("; player ").append(peer.slot()).append(" (").append(peer.name()).append(", ").append(peer.figure()).append(") ");
            out.append(peer.known() ? "says " + round(peer.x()) + ", " + round(peer.y()) + " in level " + peer.levelId() : "has said nothing yet");
            out.append(shown == null ? ", not shown" : ", shown at " + round(shown[0]) + ", " + round(shown[1]) + " as the " + peer.figureShown()
                    + (peer.nameTag() != null && peer.nameTag().text != null ? " named \"" + peer.nameTag().text + "\"" : ""));
        }
        return out.toString();
    }

    private static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }

    /** Called when the host's level has just been loaded in place of this game's; the host stood at hostX, hostY. */
    void levelTaken(Game game, float hostX, float hostY) {
        if (spot != null) {
            standAt(game, (int) hostX + spot[0], (int) hostY + spot[1]);
            return;
        }
        if (arena) {
            // The host stands at the start of its run before it sends the level, and runs go up in x.
            if (inDungeon(game)) standInArena(game, main.mySlot());
            return;
        }
        if (!apart) return;
        Level level = game.level;
        Player player = game.player;
        int px = (int) player.x, py = (int) player.y;
        float floor = level.getTile(px, py).floorHeight;
        int[][] steps = {{0, 3}, {3, 0}, {0, -3}, {-3, 0}, {0, 2}, {2, 0}, {0, -2}, {-2, 0}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}, {0, 1}, {1, 0}, {0, -1}, {-1, 0}};
        for (int[] step : steps) {
            Tile tile = level.getTile(px + step[0], py + step[1]);
            if (tile.IsFree() && Math.abs(tile.floorHeight - floor) < 0.3f) {
                player.x = px + step[0] + 0.5f;
                player.y = py + step[1] + 0.5f;
                player.z = tile.floorHeight + 0.5f;
                Main.log("test helper: standing apart at " + player.x + ", " + player.y);
                return;
            }
        }
        Main.log("test helper: nowhere free to stand apart");
    }

    /** Along the run from the host, by slot (player 1 two tiles along, 2 three, 3 four, 4 one). */
    private static final int[] ALONG = {2, 3, 4, 1};

    /**
     * arena, joiner: a tile of this player's own, so no two test players stand on one. The game stands at the
     * host's place, the start of its run, when it takes the level. Players 1 to 4 stand along the run (ALONG);
     * players 5 and up beside it, on the open tiles of the row on one side and then the other, in turn.
     */
    private static void standInArena(Game game, int slot) {
        Level level = game.level;
        int hx = (int) game.player.x, hy = (int) game.player.y;
        if (slot >= 1 && slot <= ALONG.length) {
            stand(game, hx + ALONG[slot - 1], hy);
            Main.log("test helper: player " + slot + " standing " + ALONG[slot - 1] + " tile(s) along from the host at " + game.player.x + ", " + game.player.y);
            return;
        }
        int beyond = Math.max(0, slot - ALONG.length - 1), row = beyond % 2 == 0 ? 1 : -1, wanted = beyond / 2;
        float floor = level.getTile(hx, hy).floorHeight;
        int found = 0;
        for (int dx = 0; dx <= 5; dx++) {
            Tile tile = level.getTileOrNull(hx + dx, hy + row);
            if (tile == null || !tile.IsFree() || tile.isWater() || tile.hide || Math.abs(tile.floorHeight - floor) > 0.26f
                    || tile.ceilHeight - tile.floorHeight < 1f) continue;
            if (found++ < wanted) continue;
            stand(game, hx + dx, hy + row);
            Main.log("test helper: player " + slot + " standing beside the run at " + game.player.x + ", " + game.player.y);
            return;
        }
        standAt(game, hx + 2, hy + row);
    }

    /** spot=DX:DY: on the open tile nearest (x, y), at about the height of the one there. */
    private static void standAt(Game game, int x, int y) {
        Level level = game.level;
        Player player = game.player;
        Tile wanted = level.getTileOrNull(x, y);
        float floor = wanted != null ? wanted.floorHeight : player.z - 0.5f;
        for (int ring = 0; ring <= 6; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dy = -ring; dy <= ring; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) continue;
                    Tile tile = level.getTileOrNull(x + dx, y + dy);
                    if (tile == null || !tile.IsFree() || tile.isWater() || Math.abs(tile.floorHeight - floor) > 0.5f) continue;
                    if (level.checkEntityCollision(x + dx + 0.5f, y + dy + 0.5f, tile.floorHeight + 0.5f, 0.3f) != null) continue;
                    player.x = x + dx + 0.5f;
                    player.y = y + dy + 0.5f;
                    player.z = tile.floorHeight + 0.5f;
                    player.xa = 0f;
                    player.ya = 0f;
                    Main.log("test helper: standing at the spot asked for, " + player.x + ", " + player.y);
                    return;
                }
            }
        }
        // Nothing open by the level's tiles: the ground here is a model over them (the wilderness a first run
        // begins in, whose tiles lie far below it). Stand there at this height; the game settles the player.
        player.x = x + 0.5f;
        player.y = y + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
        Main.log("test helper: no open tile near " + x + ", " + y + " by the level's tiles; standing there at this height, " + player.x + ", " + player.y);
    }

    private void takeShots(float delta) {
        shotClock += delta;
        if (shotClock < 2f || shots >= 40) return;
        shotClock = 0f;
        shots++;
        // This runs before the frame is drawn, so the finished picture is the one on screen.
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap picture = ScreenUtils.getFrameBufferPixmap(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        Pixmap upright = new Pixmap(picture.getWidth(), picture.getHeight(), Pixmap.Format.RGB888);
        for (int y = 0; y < picture.getHeight(); y++) {
            upright.drawPixmap(picture, 0, y, 0, picture.getHeight() - 1 - y, picture.getWidth(), 1);
        }
        String name = (main.hosting() ? "host-" : "join-") + shots;
        PixmapIO.writePNG(new FileHandle(shotFolder + "/" + name + ".png"), upright);
        picture.dispose();
        upright.dispose();
    }

    /** A picture of what is on screen now (the frame last drawn), to the file named. */
    static void picture(String file) {
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap picture = ScreenUtils.getFrameBufferPixmap(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        Pixmap upright = new Pixmap(picture.getWidth(), picture.getHeight(), Pixmap.Format.RGB888);
        for (int y = 0; y < picture.getHeight(); y++) {
            upright.drawPixmap(picture, 0, y, 0, picture.getHeight() - 1 - y, picture.getWidth(), 1);
        }
        PixmapIO.writePNG(new FileHandle(file), upright);
        picture.dispose();
        upright.dispose();
    }
}
