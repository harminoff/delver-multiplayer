package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.screens.IntroScreen;
import com.interrupt.dungeoneer.screens.LoadingScreen;
import com.interrupt.dungeoneer.screens.MainMenuScreen;
import com.interrupt.dungeoneer.screens.SplashScreen;
import com.interrupt.dungeoneer.tiles.Tile;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A co-op run, from the keys to the save: who hosts, who joins, which game plays which save, and the
 * joiner's character.
 *
 *   F9        host the co-op run: continue it if one is saved, else start a new one with a new character
 *   Shift+F9  host a new co-op run; the saved one, if any, is moved aside, not deleted
 *   F10       join: the host named in multiplayer-join.txt (or DELVERMP_HOST) by socket; with no address named
 *             and Steam running, a Steam friend's run (Steam); with neither, this PC
 *   F11       stop: the host saves the run and goes to the menu; the joiner leaves and goes to the menu
 *   F7        the next figure this player is drawn as in the other game (Main.nextFigure; kept in Settings)
 *
 * The host invites from Steam itself (its overlay's friends list, Shift+Tab, once the lobby is up). Accepting
 * a friend's Steam invite, or "Join Game" on a friend in Steam while the game runs, joins as F10 does.
 *
 * Each works from the main menu and from inside a game. A game being played is first left the way the game
 * leaves one (its LoadingScreen hides the game, and the game saves it), so a single-player game is saved to
 * its own slot as usual; after that, no single-player slot is read or written. The host plays the co-op run
 * in RUN_SLOT and the joiner a throwaway game in SCRATCH_SLOT (CoopSave), each started with the game's own
 * LoadingScreen. Until the joiner's game is the scratch game and the host's the run, Main touches neither:
 * no level is sent, taken or shared with any other game.
 *
 * Joining: the joiner connects first, still in the menu or its own game, and says who it is (Identity). The
 * host answers: a player in the run is welcome at any time and gets their character back as last kept; a new
 * player only while the party has not gone below the camp; otherwise the joiner is told
 * why not and stays where it was. Only when welcome does the joiner leave its game and start the scratch one.
 *
 * The joiner's character belongs to the run and is kept by the host (CoopSave): the joiner's game sends it
 * (Characters) after each level it is given, within a second or so of any change to its gold, level,
 * experience, keys, pack or equipment (a pickup, a drop, a kill), every ten seconds anyway, and when it
 * leaves or closes. A player who drops out keeps what was last received.
 *
 * The waiting room (from 0.3.5; several guests from protocol 5): hosting from the Multiplayer window first
 * opens a room, on the menu or over the game being played, before any run is started. The host listens (and its
 * Steam lobby is made) as for a run, can invite online Steam friends from the window, and up to partySize() - 1
 * players who join are let in by the same rules as a run's (the run's records are read from its save) but not
 * yet welcomed: every game shows the room, who is in it, how each looks and whether each guest is ready
 * (Link.ROOM, both ways: the host lists everyone to every guest). The host can remove any one guest (they are
 * not let back into this room) or close the room; a guest who leaves or drops leaves the others in it. The
 * host's Start, once every guest is ready, starts the run as F9 does, keeping the room's connections, and
 * welcomes every guest at that moment with their slot and character, so all the games start together. A
 * joiner whose mod predates the room is told to update, or to join once the run has started. F9 still hosts
 * at once, and a run being hosted still takes joiners at any time, as before.
 *
 * Ending: the host's F11, quitting to the menu, or closing the window ends the session; the run is saved by
 * the game's own Game.save (on a window close too, which the game alone would not save), and the joiner is
 * told and goes back to the menu. When everyone is down, both games end the run as the game does, and the
 * game deletes the save of the slot it plays: the co-op run, and the scratch game.
 */
final class Session {
    /**
     * 2: HELLO also carries the player's file id, so a run recorded under it knows them by their Steam id.
     * 5: more than two players: slots (WELCOME ends with the joiner's), Link.ROSTER, FROM and TO.
     * 6: the mod check: HELLO ends with the joiner's mods that change the game, the host answers with its own
     * (Link.MODS) first, and a joiner whose list is not the host's is refused (Mods).
     */
    static final int PROTOCOL = 6;
    /** The byte at the end of a HELLO (after the mods): this game can take a Custom Game level of floors (Link.FLOORS). */
    private static final byte FLOORS_AWARE = 1;
    /** Another bit of that byte (from 0.6.3): this game can read how the monsters stand said short (Shorthand). */
    private static final byte SHORTHAND_AWARE = 2;
    /** What this version says there. */
    static final byte AWARE = FLOORS_AWARE | SHORTHAND_AWARE;
    /** Host: what each player's HELLO said there, by identity. */
    private final Map<String, Byte> aware = new HashMap<String, Byte>();

    /** Host: whether this player's game can take a Custom Game level of floors (Link.FLOORS). */
    boolean knowsFloors(Peer peer) {
        return knows(peer, FLOORS_AWARE);
    }

    /** Host: whether this player's game reads Link.MIRROR_SHORT. */
    boolean knowsShorthand(Peer peer) {
        return knows(peer, SHORTHAND_AWARE);
    }

    private boolean knows(Peer peer, byte what) {
        Byte said = peer == null || peer.id == null ? null : aware.get(peer.id);
        return said != null && (said & what) != 0;
    }

    /** PROTOCOL, or in a test game the number protocol=N says (to see how an older or newer game is refused). */
    static int protocol() {
        String asked = Dev.value("protocol");
        if (asked != null) {
            try {
                return Integer.parseInt(asked.trim());
            } catch (NumberFormatException notANumber) {
                // PROTOCOL
            }
        }
        return PROTOCOL;
    }
    /**
     * The most players the mod lets a session hold, the host among them: the ceiling of the host's choice
     * (partySize). Everything else goes by the list of players (Main.peers()) or by partySize. A slot is a byte,
     * so it could go to 256.
     */
    static final int MAX_PLAYERS = 8;
    /** The most a test game takes when party=N asks for more than MAX_PLAYERS (pretend players: tools/crowd). Slots are a byte. */
    private static final int MOST_IN_A_TEST = 255;
    /** The fewest players a host can choose, and how many a host takes until it chooses (Settings.PLAYERS). */
    static final int MIN_PLAYERS = 2, DEFAULT_PLAYERS = 4;
    /** The camp's level number. A first run begins above it, in the wilderness (-1); the dungeon is below. */
    private static final int CAMP = 0;
    private static final float ASK_TIMEOUT = 15f, HELLO_TIMEOUT = 10f, CONNECT_TIMEOUT = 60f;
    private static final float SEND_EVERY = 10f, CHANGE_CHECK = 0.5f, CHANGE_GAP = 1f, AFTER_LEVEL = 1f;

    /** ROOM: the host's waiting room is open. IN_ROOM: this game is in a host's waiting room. */
    enum State { IDLE, ROOM, STARTING_HOST, HOSTING, CONNECTING, ASKING, IN_ROOM, STARTING_JOIN, JOINED }

    private final Main main;
    private State state = State.IDLE;
    private final boolean[] wasDown = new boolean[4];

    // Host
    private CoopSave.Run run;
    private Game runGame;
    private boolean continuing;
    /** Connections that have not said who they are yet. */
    private final Array<Pending> pending = new Array<Pending>();
    private int charactersKept;

    // Host's waiting room
    private boolean roomFresh;
    /** The run's records, read from its save when the room opened; null for a new run. */
    private CoopSave.Run roomRun;
    /** The players in the room besides the host, in the order they came (up to partySize() - 1). */
    private final java.util.List<Guest> guests = new java.util.ArrayList<Guest>();
    /** Something the room shows changed: every guest is sent the room again at the end of the frame. */
    private boolean roomDirty;
    /** Players the host removed from this room: not let back in until it closes. */
    private final Set<String> removed = new HashSet<String>();
    private String figureSent;
    /** Players welcomed from the room into a new run, by identity, with their names: recorded in the run once it has begun. */
    private final java.util.Map<String, String> newMembers = new java.util.LinkedHashMap<String, String>();

    private static final class Guest {
        final Link link;
        final String id, name, knownAs;
        final boolean returning;
        String figure;
        boolean ready;
        /**
         * Their mods as their HELLO said, then as their room messages say (a guest can switch mods in the game's own
         * Mods menu while in the room): checked again at Start. Null if the last list did not read.
         */
        java.util.List<Mods.Entry> mods;
        /** Their game said a mod switch of theirs waits for a restart. */
        boolean modsWaiting;

        Guest(Link link, String id, String name, String knownAs, boolean returning, String figure) {
            this.link = link;
            this.id = id;
            this.name = name;
            this.knownAs = knownAs;
            this.returning = returning;
            this.figure = figure;
        }

        String shown() {
            return name.isEmpty() ? "A player" : name;
        }
    }

    /** One player in a waiting room, as every game's room page shows them (host first, then the guests in the order they came). */
    static final class RoomRow {
        final String name, figure;
        final boolean host, ready, inRun, you;

        RoomRow(String name, String figure, boolean host, boolean ready, boolean inRun, boolean you) {
            this.name = name;
            this.figure = figure;
            this.host = host;
            this.ready = ready;
            this.inRun = inRun;
            this.you = you;
        }
    }

    /** ROOM's flags for each player listed: ready, in the run already, the game it is sent to, the host. */
    private static final int ROW_READY = 1, ROW_IN_RUN = 2, ROW_YOU = 4, ROW_HOST = 8;
    /** The most rows a joiner takes from a ROOM message (far more than any room holds). */
    private static final int ROWS_READ = 16;

    // Joiner in a host's waiting room
    private String roomHost = "", roomHostFigure = Figure.DEFAULT, roomRunText = "";
    private boolean roomReturning, myReady;
    /** Everyone in the host's room as the host last listed them; empty from a host that sends no list. */
    private java.util.List<RoomRow> roomRows = new java.util.ArrayList<RoomRow>();
    /** How many players the host's room takes, as the host last said; 0 from a host that does not say. */
    private int roomSizeSaid;
    /** The room as last written to the log. */
    private String roomSeen = "";

    // Joiner
    private Link asking;
    private float askClock, connectClock;
    private volatile String connectFailure;
    /** The last refusal, for the test helper (it does not try again after one). */
    String refusedBecause;
    /** Joiner: the host's mods that change the game, as its Link.MODS said (null until it does). */
    private java.util.List<Mods.Entry> hostMods;
    /** Joiner: refused, and the host's mods are not this game's: the menu shows the Mods page once. */
    private boolean modsRefused;
    // Host's waiting room: the mods the saved run was last played with (null: unknown, or a new run).
    private java.util.List<Mods.Entry> roomRunMods;
    private String endReason;
    /** Joiner: what the host is called, from its welcome. */
    private String hostName;
    private boolean besideWanted;
    private Level lastLevel;
    private float sendClock, changeClock, sinceSent, levelClock = -1f;
    private long lastPrint;
    private int charactersSent;

    private static final class Pending {
        final Link link;
        float waited;

        Pending(Link link) {
            this.link = link;
        }
    }

    Session(Main main) {
        this.main = main;
    }

    State state() {
        return state;
    }

    /** The other players' names, "Ava, Ben and Cy", or null when nobody else is in the session. */
    String othersNames() {
        java.util.List<Peer> peers = main.peers();
        if (peers.isEmpty() || (state != State.HOSTING && !joined())) return null;
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (Peer peer : peers) names.add(peer.name());
        return names(names);
    }

    /** "Ava", "Ava and Ben", "Ava, Ben and Cy"; null for none. */
    static String names(java.util.List<String> names) {
        if (names.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) out.append(i == names.size() - 1 ? " and " : ", ");
            out.append(names.get(i));
        }
        return out.toString();
    }

    boolean inRoom() {
        return state == State.ROOM || state == State.IN_ROOM;
    }

    // What the waiting room shows (Menu)

    /**
     * How many players this game's session takes when it hosts, the host among them: the host's choice, kept in
     * its settings (Settings.PLAYERS, MIN_PLAYERS to MAX_PLAYERS, DEFAULT_PLAYERS until chosen). The one answer
     * for the waiting room and for a run being played alike: who is let in, the refusal, the free places shown and
     * the Steam lobby's full mark all go by it. A test game may set it with party=N, which wins over the setting and may
     * go past MAX_PLAYERS (mostPlayers).
     */
    static int partySize() {
        String asked = Dev.value("party");
        if (asked != null) {
            try {
                int wanted = Integer.parseInt(asked.trim());
                if (wanted >= MIN_PLAYERS && wanted <= mostPlayers()) return wanted;
            } catch (NumberFormatException notANumber) {
                // the setting
            }
        }
        return Settings.number(Settings.PLAYERS, DEFAULT_PLAYERS, MIN_PLAYERS, MAX_PLAYERS);
    }

    /** The most players a session here can ever have: MAX_PLAYERS, but in a test game with party=N. */
    static int mostPlayers() {
        return Dev.value("party") != null ? MOST_IN_A_TEST : MAX_PLAYERS;
    }

    /** How many players are in this host's session now, the host among them: its room's, or its run's. */
    private int playersHere() {
        if (state == State.ROOM) return guests.size() + 1;
        if (state == State.HOSTING || state == State.STARTING_HOST) return main.peers().size() + 1;
        return 1;
    }

    /** Host: whether the room or the run has as many players as it takes. */
    private boolean partyFull() {
        return playersHere() >= partySize();
    }

    /** Host: the Steam lobby says full or not, as the party is now. */
    private void markFull() {
        main.steam.partyFull(partyFull());
    }

    /** The refusal a player is given when the room or the run has as many players as it takes. */
    private static String fullText() {
        return "The party is full (" + partySize() + " players)";
    }

    /** Host: whether this game may change how many players its session takes now (its room or run is open). */
    boolean canChooseSize() {
        return state == State.ROOM || state == State.HOSTING;
    }

    /**
     * Host: takes this many players from now on, kept in the settings for the next session too. Never fewer than
     * are here already, nor outside MIN_PLAYERS to MAX_PLAYERS. Takes effect at once: the room's free places in
     * every game, who is let in, and the Steam lobby's full mark.
     */
    void choosePartySize(int wanted) {
        int size = Math.max(Math.max(MIN_PLAYERS, playersHere()), Math.min(MAX_PLAYERS, wanted));
        if (Dev.value("party") != null) {
            Main.log("party size: party=" + Dev.value("party") + " was asked for in this test game; it stays " + partySize());
            return;
        }
        if (size == partySize()) return;
        Settings.set(Settings.PLAYERS, String.valueOf(size));
        Main.log("party size: this host's session now takes " + size + " players (" + playersHere() + " here)");
        main.tell("The party now takes " + size + " players");
        roomDirty = true;
        if (canChooseSize()) markFull();
    }

    /** The size the room or run takes: the host's own choice, or in a host's room what the host said. */
    int roomSize() {
        if (state == State.IN_ROOM && roomSizeSaid > 0) return roomSizeSaid;
        return partySize();
    }

    /** Host: how many players are in the room besides the host. */
    int roomGuests() {
        return state == State.ROOM ? guests.size() : 0;
    }

    /** Everyone in the room, host first, as this game's room page shows them (the same rows in every game). */
    java.util.List<RoomRow> roomRows() {
        java.util.List<RoomRow> rows = new java.util.ArrayList<RoomRow>();
        if (state == State.ROOM) {
            rows.add(new RoomRow(Identity.name(), Main.myFigure(), true, true, false, true));
            for (Guest guest : guests) rows.add(new RoomRow(guest.shown(), guest.figure, false, guest.ready, guest.returning, false));
        } else if (state == State.IN_ROOM) {
            if (roomRows.isEmpty()) {
                rows.add(new RoomRow(roomHost(), roomHostFigure, true, true, false, false));
                rows.add(new RoomRow(Identity.name(), Main.myFigure(), false, myReady, roomReturning, true));
            } else {
                for (RoomRow row : roomRows) {
                    // This player's own row as this game has it now, not as the host last said it.
                    rows.add(row.you ? new RoomRow(Identity.name(), Main.myFigure(), false, myReady, roomReturning, true) : row);
                }
            }
        }
        return rows;
    }

    /** Host: the names of the guests not ready yet ("Ben and Cy"), or null when all are. */
    String notReady() {
        java.util.List<String> waiting = new java.util.ArrayList<String>();
        for (Guest guest : guests) {
            if (!guest.ready) waiting.add(guest.shown());
        }
        return names(waiting);
    }

    /** Host: the names of the guests with a character in this run already, or null for none. */
    String returningGuests() {
        java.util.List<String> back = new java.util.ArrayList<String>();
        for (Guest guest : guests) {
            if (guest.returning) back.add(guest.shown());
        }
        return names(back);
    }

    String roomHost() {
        return roomHost.isEmpty() ? "The host" : roomHost;
    }

    String roomHostFigure() {
        return roomHostFigure;
    }

    boolean myReady() {
        return myReady;
    }

    boolean roomReturning() {
        return roomReturning;
    }

    /** The host's own words for the run the room will start: what both games show. */
    String roomRunText() {
        if (state == State.IN_ROOM) return roomRunText;
        if (roomFresh || roomRun == null && !CoopSave.runSaved()) return "A new co-op run";
        return roomRun != null && roomRun.descended ? "The saved co-op run, below the camp" : "The saved co-op run";
    }

    /** Everything the room shows, as one string: the window is drawn again when it changes. */
    String roomNow() {
        if (!inRoom()) return "";
        StringBuilder now = new StringBuilder(state == State.ROOM ? "room|" : "in|").append(roomRunText()).append('|').append(roomReturning).append('|').append(roomSize());
        for (RoomRow row : roomRows()) now.append('|').append(row.name).append(row.figure).append(row.ready).append(row.inRun).append(row.you);
        return now.toString();
    }

    boolean hostingRun() {
        return state == State.HOSTING;
    }

    boolean joined() {
        return state == State.JOINED || state == State.STARTING_JOIN;
    }

    /** Whether Main may share this game with the other: the host's co-op run, or the joiner's scratch game. */
    boolean isSessionGame(Game game) {
        if (game == null) return false;
        if (state == State.HOSTING) return game.getSaveSlot() == CoopSave.RUN_SLOT;
        if (state == State.JOINED) return game.getSaveSlot() == CoopSave.SCRATCH_SLOT;
        return false;
    }

    // Every frame

    void frame() {
        keys();
        if (state == State.ROOM) roomFrame();
        if (state == State.IN_ROOM) inRoomFrame();
        if (state == State.STARTING_HOST) startedHosting();
        if (state == State.HOSTING) hostFrame();
        if (state == State.CONNECTING && connectFailure != null) {
            main.tell(connectFailure);
            connectFailure = null;
            state = State.IDLE;
            main.leave();
        }
        if (state == State.CONNECTING && (connectClock += Gdx.graphics.getDeltaTime()) > CONNECT_TIMEOUT) {
            main.tell("Could not join: nothing came of it in " + (int) CONNECT_TIMEOUT + " seconds");
            state = State.IDLE;
            main.leave();
        }
        if (state == State.ASKING) askFrame();
        if (state == State.STARTING_JOIN) startedJoining();
        if (state == State.JOINED) joinerFrame();
        hellos();
    }

    private void keys() {
        boolean shift = down(Input.Keys.SHIFT_LEFT) || down(Input.Keys.SHIFT_RIGHT);
        if (pressed(0, Input.Keys.F9)) hostKey(shift);
        if (pressed(1, Input.Keys.F10)) joinKey();
        if (pressed(2, Input.Keys.F11)) stopKey();
        if (pressed(3, Input.Keys.F7)) figureKey();
    }

    /** A key is down on the keyboard, or in the game's own input (where the test helper presses it). */
    private static boolean down(int key) {
        if (Gdx.input.isKeyPressed(key)) return true;
        GameApplication app = GameApplication.instance;
        GameInput input = app == null ? null : app.input;
        return input != null && key > 0 && key < input.keysDown.length && input.keysDown[key];
    }

    private boolean pressed(int slot, int key) {
        boolean down = down(key);
        boolean justNow = down && !wasDown[slot];
        wasDown[slot] = down;
        return justNow;
    }

    /** Where the keys can act: in a game being played, or in the menus before one. Not mid-load or on a game-over screen. */
    static boolean canAct() {
        if (Main.playing() != null) return true;
        GameApplication app = GameApplication.instance;
        Object screen = app == null ? null : app.getScreen();
        return screen instanceof MainMenuScreen || screen instanceof SplashScreen || screen instanceof IntroScreen;
    }

    // The keys

    void hostKey(boolean fresh) {
        Main.log("host key" + (fresh ? " (new run)" : "") + " in state " + state);
        if (state == State.ROOM) {
            startRoom();
            return;
        }
        if (state == State.HOSTING && !fresh) {
            if (!main.listening()) main.listen();
            main.tell("You are hosting this co-op run (Shift+F9 starts a new one)");
            return;
        }
        if (busy() || !canAct()) {
            main.tell("Not now: wait until the game or the menu is up");
            return;
        }
        if (modsWait()) return;
        boolean wasJoined = joined();
        endSession(state == State.HOSTING ? "The host is starting a new run" : state == State.IN_ROOM ? "You left the waiting room" : "You left the co-op run");
        startGame(CoopSave.RUN_SLOT, fresh ? "STARTING A NEW CO-OP RUN" : "STARTING THE CO-OP RUN");
        // The scratch game, if that was what was being played, has just saved itself: throw it away.
        if (wasJoined) CoopSave.wipeScratch("left for hosting");
        if (fresh && CoopSave.runFolderExists()) {
            CoopSave.moveAside("a new run was asked for");
        } else if (CoopSave.runFolderExists() && !CoopSave.runSaved()) {
            CoopSave.moveAside("it held no saved game");
        }
        continuing = CoopSave.runSaved();
        // The game starts the slot a few frames from now: a new run begins at the camp, not in the tutorial.
        if (!continuing) CoopSave.skipTutorial();
        state = State.STARTING_HOST;
        Main.log(continuing ? "continuing the saved co-op run" : "starting a new co-op run");
    }

    void joinKey() {
        join(Main.namedAddress());
    }

    /** Joins the host at this address, or with none named a Steam friend who is hosting (as F10 does). */
    void join(String named) {
        Main.log("join" + (named == null ? "" : " by address") + " asked for in state " + state);
        if (joined() || state == State.CONNECTING || state == State.ASKING || state == State.IN_ROOM) {
            main.tell("Already joining or joined");
            return;
        }
        if (busy() || !canAct()) {
            main.tell("Not now: wait until the game or the menu is up");
            return;
        }
        if (modsWait()) return;
        if (state == State.HOSTING || state == State.ROOM) endSession("The host is going to join another run");
        refusedBecause = null;
        connectFailure = null;
        forgetHostMods();
        state = State.CONNECTING;
        connectClock = 0f;
        if (named != null) {
            main.connect(named);
        } else if (main.canJoinByPackets()) {
            main.joinByPackets();
        } else {
            main.tell("Steam is not running and multiplayer-join.txt names no host: trying this PC");
            main.connect("127.0.0.1");
        }
    }

    /** Steam: the player accepted a friend's invite, chose "Join Game" on a friend, or started the game for a lobby. */
    void steamJoinRequested(long lobby, long friend) {
        Main.log("Steam join asked for (lobby " + lobby + ") in state " + state);
        if (joined() || state == State.CONNECTING || state == State.ASKING || state == State.IN_ROOM) {
            main.tell("Already joining or joined (F11 leaves first)");
            return;
        }
        if (busy() || !canAct()) {
            main.tell("Not now: wait until the game or the menu is up, then accept the invite again");
            return;
        }
        if (modsWait()) return;
        if (state == State.HOSTING || state == State.ROOM) endSession("The host is going to join another run");
        refusedBecause = null;
        connectFailure = null;
        forgetHostMods();
        state = State.CONNECTING;
        connectClock = 0f;
        main.joinSteamLobby(lobby, friend);
    }

    /** A run chosen from the public list: joined as a friend's is, but its host may be a stranger. */
    void publicJoinRequested(long lobby, long owner, String name) {
        Main.log("public join asked for (lobby " + lobby + ") in state " + state);
        if (joined() || state == State.CONNECTING || state == State.ASKING || state == State.IN_ROOM) {
            main.tell("Already joining or joined");
            return;
        }
        if (busy() || !canAct()) {
            main.tell("Not now: wait until the game or the menu is up");
            return;
        }
        if (modsWait()) return;
        if (state == State.HOSTING || state == State.ROOM) endSession("The host is going to join another run");
        refusedBecause = null;
        connectFailure = null;
        forgetHostMods();
        state = State.CONNECTING;
        connectClock = 0f;
        main.joinOpenSteamLobby(lobby, owner, name);
    }

    /** Host: whether anyone on Steam may find this run and join, or friends only. Kept for next time. */
    void setPublic(boolean on) {
        Settings.set(Settings.PUBLIC, on);
        Settings.save();
        main.steam.setOpen(on);
        Main.log(on ? "hosting in public: anyone on Steam can find this run and join" : "hosting for friends only");
    }

    static boolean publicChosen() {
        return Settings.on(Settings.PUBLIC, false);
    }

    /**
     * F7: the next figure. Works on the main menu and in any game, connected or not (not on the title screen
     * before the menu, which shows no line of text and takes any key as "go on").
     */
    void figureKey() {
        GameApplication app = GameApplication.instance;
        boolean menu = app != null && app.getScreen() instanceof MainMenuScreen;
        Main.log("figure key in state " + state + (Main.playing() != null || menu ? "" : ", not on the menu or in a game: nothing done"));
        if (Main.playing() == null && !menu) return;
        main.nextFigure();
    }

    void stopKey() {
        Main.log("stop key in state " + state);
        if (state == State.IDLE) {
            main.tell("Multiplayer is off");
            return;
        }
        State was = state;
        if (was == State.ROOM || was == State.IN_ROOM) {
            endSession(was == State.ROOM ? "The host closed the waiting room" : "You left the waiting room");
            main.tell(was == State.ROOM ? "Waiting room closed" : "You left the waiting room");
            return;
        }
        endSession(was == State.HOSTING ? "The host ended the session" : "You left the co-op run");
        if (was == State.HOSTING || was == State.JOINED || was == State.STARTING_JOIN) toMenu();
        if (was == State.JOINED || was == State.STARTING_JOIN) CoopSave.wipeScratch("the session ended");
        main.tell(was == State.HOSTING ? "The session is over; the run is saved" : "Multiplayer off");
    }

    private boolean busy() {
        return state == State.STARTING_HOST || state == State.STARTING_JOIN;
    }

    /**
     * Leaves whatever game is being played and starts the given slot, as the game does after a death
     * (GameOverScreen: didStart off, then a LoadingScreen). Setting the screen hides the game being played,
     * which saves it, in its own slot, there and then; the new game starts a few frames later.
     */
    private static void startGame(int slot, String text) {
        GameApplication app = GameApplication.instance;
        if (OverlayManager.instance != null) OverlayManager.instance.clear();
        app.mainScreen.didStart = false;
        GameApplication.SetScreen(new LoadingScreen(text, slot));
    }

    /** Leaves the game being played for the menu, as the pause menu's Quit does (the game saves it). */
    private static void toMenu() {
        GameApplication app = GameApplication.instance;
        if (app == null) return;
        Object screen = app.getScreen();
        if (screen instanceof MainMenuScreen) return;
        if (OverlayManager.instance != null) OverlayManager.instance.clear();
        GameApplication.ShowMainMenuScreen();
    }

    // Host

    private void startedHosting() {
        Game game = Main.playing();
        if (game == null || game.getSaveSlot() != CoopSave.RUN_SLOT) return;
        state = State.HOSTING;
        adoptRunGame(game);
        keepRunMods();
        if (run != null && !newMembers.isEmpty()) {
            for (java.util.Map.Entry<String, String> member : newMembers.entrySet()) {
                if (!run.member(member.getKey())) run.members.put(member.getKey(), member.getValue());
            }
            run.save();
            Main.log("players welcomed from the waiting room recorded in the run: " + newMembers.values());
        }
        newMembers.clear();
        main.tell((continuing ? "Continuing the co-op run" : "A new co-op run") + ": hosting" + (main.connected() ? " with " + othersNames() : ""));
        // Started from the waiting room, the game already listens (and has its lobby and the joiner's connection).
        if (!main.listening()) {
            main.steam.setStage("run");
            main.listen();
        }
    }

    /** The run's own records for the game now playing it: read back, or begun with this game. */
    private void adoptRunGame(Game game) {
        runGame = game;
        run = CoopSave.runSaved() ? CoopSave.Run.load() : null;
        if (run == null) {
            run = CoopSave.Run.begin(game.player.levelNum);
            if (CoopSave.runSaved()) {
                // A run the game saved without the mod's records: treat where it stands as its start.
                run.startLevel = Math.min(game.player.levelNum, 0);
                run.descended = game.player.levelNum > CAMP;
            }
            run.save();
            Main.log("co-op run begun in " + game.level.levelName + " (level " + game.player.levelNum + ")");
        } else {
            Main.log("co-op run from " + run.created + " continued in " + game.level.levelName + " (level " + game.player.levelNum
                    + "); began at level " + run.startLevel + (run.descended ? ", has gone below the camp" : ", not yet below the camp")
                    + "; players in it: " + run.members);
        }
        Main.log("host's character: " + Characters.describe(game.player));
    }

    private void hostFrame() {
        GameApplication app = GameApplication.instance;
        Game current = Game.instance;
        if (app.getScreen() instanceof MainMenuScreen || current == null || current.getSaveSlot() != CoopSave.RUN_SLOT) {
            // Left the run the game's own way (the pause menu's Quit), which saved it.
            endSession("The host left the run");
            main.tell("The session is over; the run is saved");
            return;
        }
        Game game = Main.playing();
        if (game == null) return;
        if (game != runGame) {
            // The game started the slot again (after everyone was down): a new run, with the same party.
            adoptRunGame(game);
        }
        if (!run.descended && game.player.levelNum > Math.max(run.startLevel, CAMP)) {
            run.descended = true;
            run.save();
            Main.log("the party has gone below the camp: new players can no longer join it");
        }
    }

    /** Host: a connection arrived. It counts for nothing until it says who it is. */
    void arrived(Link link) {
        if (state == State.CONNECTING) {
            asking = link;
            askClock = 0f;
            state = State.ASKING;
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(bytes);
                out.writeInt(protocol());
                out.writeUTF(Identity.id());
                out.writeUTF(Identity.name());
                out.writeUTF(Identity.alias());
                // From 0.3.5: this game can wait in a waiting room, and how it looks there. Older hosts read no further.
                // (Test option oldhello: say only what 0.3.4 says, to see how a host's room answers an older game.)
                if (!Dev.has("oldhello")) {
                    out.writeByte(1);
                    out.writeUTF(Main.myFigure());
                    // From protocol 6: this game's mods that change the game (Mods). Test option modsgarbage: a broken list.
                    java.util.List<Mods.Entry> mine = Mods.counted();
                    out.writeUTF(Dev.has("modsgarbage") ? Mods.garbage() : Mods.text(mine));
                    Main.log("asking to join with these mods: " + Mods.describe(mine) + (Dev.has("modsgarbage") ? " (test: a broken list is sent instead)" : ""));
                    // After the mods: this game can take a Custom Game level of floors (Link.FLOORS), and reads
                    // Link.MIRROR_SHORT. Older hosts read no further, or only the bits they know. (Test options nofloors: say
                    // nothing of either, as 0.5.3 does; noshort: only of floors, as 0.6.2 does.)
                    if (!Dev.has("nofloors")) out.writeByte(Dev.has("noshort") ? FLOORS_AWARE : AWARE);
                }
                link.send(Link.HELLO, bytes.toByteArray());
            } catch (IOException impossible) {
                throw new IllegalStateException(impossible);
            }
            main.tell(link instanceof SocketLink ? "Connected; asking the host to join its run" : "Asking the host " + link.carrierName() + " to let you join its run");
            return;
        }
        if (state != State.HOSTING && state != State.ROOM) {
            link.close();
            return;
        }
        pending.add(new Pending(link));
    }

    /** Host: answers each new connection once it has said who it is. */
    private void hellos() {
        for (int i = pending.size - 1; i >= 0; i--) {
            Pending waiting = pending.get(i);
            waiting.waited += Gdx.graphics.getDeltaTime();
            Link.Message hello = null;
            for (Link.Message message = waiting.link.poll(); message != null; message = waiting.link.poll()) {
                if (message.type == Link.HELLO) hello = message;
            }
            if (hello != null) {
                pending.removeIndex(i);
                answer(waiting.link, hello.body);
            } else if (!waiting.link.open() || waiting.waited > HELLO_TIMEOUT || (state != State.HOSTING && state != State.ROOM)) {
                pending.removeIndex(i);
                waiting.link.close();
                Main.log("a connection closed without saying who it was");
            }
        }
    }

    private void answer(Link link, byte[] hello) {
        int protocol = -1;
        String id = null, name = "", alias = "", figure = Figure.DEFAULT, modsText = null;
        boolean roomAware = false;
        byte knows = 0;
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(hello));
            protocol = in.readInt();
            id = in.readUTF();
            name = Identity.cleanName(in.readUTF());
            alias = in.readUTF();
            if (in.available() > 0) {
                roomAware = (in.readByte() & 1) != 0;
                figure = in.readUTF();
            }
            // From protocol 6: the joiner's mods (checked below, as text, by Mods.parse).
            if (in.available() > 0) modsText = in.readUTF();
            // Then what else it knows (AWARE); 0.5.3 and before say nothing.
            if (in.available() > 0) knows = in.readByte();
        } catch (IOException unreadable) {
            // refused below (a hello cut short after its first four parts is from an older game: no room)
        }
        // Over Steam, Steam itself says who is at the other end: a Steam id claimed must be that one.
        String vouched = link.verifiedId();
        String who = (name.isEmpty() ? "a player" : name) + " (" + id + ", " + link.carrierName() + (vouched != null ? " as " + vouched : "") + ")";
        String refusal = null;
        Game game = Game.instance;
        boolean returning = false;
        String knownAs = null;
        if (id != null) aware.put(id, knows);
        if (protocol != protocol()) refusal = "The host has a different version of the multiplayer mod";
        else if (!Identity.valid(id)) refusal = "Your game did not say who you are";
        else if (vouched != null && Identity.isSteam(id) && !id.equals(vouched)) refusal = "Your game said it was another Steam player";
        // The same version of this mod: the host's mods go first, whatever the answer, so a joiner refused for its
        // mods can show what the host has. Then the joiner's are checked against them (Mods).
        if (protocol == protocol()) sendMods(link);
        if (refusal == null) refusal = modsRefusal(modsText, who);
        if (refusal == null && state == State.ROOM) {
            intoRoom(link, id, name, alias, roomAware, figure, who);
            return;
        }
        if (refusal != null) {
            // said below
        } else if (game == null || game.gameOver || game.getSaveSlot() != CoopSave.RUN_SLOT || run == null) refusal = "The host is not playing its co-op run right now";
        else if (main.peerById(id) == null && main.peerById(alias) == null && main.freeSlot() < 0) refusal = fullText();
        else if (run.member(id)) returning = true;
        else if (Identity.isSteam(id) && !Identity.isSteam(alias) && Identity.valid(alias) && run.member(alias)) {
            // In the run under the id of their file (before Steam, or by socket): known by their Steam id from now on.
            returning = true;
            knownAs = alias;
        } else if (run.descended) refusal = "This run has gone below the camp: new players can join only at the camp, before the first descent";
        if (refusal != null) {
            Main.log("refused " + who + ": " + refusal);
            send(link, Link.REFUSE, refusal);
            link.finish(1000);
            return;
        }
        // The same player again on a new connection (their game restarted, or came back before this one noticed):
        // the new one takes the old one's place.
        Peer again = main.peerById(id);
        if (again == null && knownAs != null) again = main.peerById(knownAs);
        if (again != null) main.dropPeer(again, "connected again");
        int slot = main.freeSlot();
        if (slot < 0) {
            Main.log("refused " + who + ": no slot is free");
            send(link, Link.REFUSE, fullText());
            link.finish(1000);
            return;
        }
        if (knownAs != null) {
            CoopSave.renameMember(run, knownAs, id, name);
        } else if (!returning) {
            run.members.put(id, name);
            run.save();
        }
        byte[] character = returning ? CoopSave.character(id) : null;
        boolean tutorial = run.startLevel < 0;
        link.send(Link.WELCOME, welcome(character, tutorial, slot));
        Main.log("welcomed " + who + " as player " + slot + (returning ? (character != null ? ", returning, with their character: " + Characters.describe(Characters.read(character))
                : ", returning, with no character kept yet: a new one") : ", new to the run: a new character"));
        Peer peer = main.addPeer(link, slot, id, name, figure);
        main.tell(peer.name() + (returning ? " is back" : " joined the run"));
    }

    /**
     * WELCOME: flags (a character comes; the run began in the tutorial), the host's name, the character's length
     * and the character, then (protocol 5) the joiner's slot.
     */
    private static byte[] welcome(byte[] character, boolean tutorial, int slot) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(character == null ? 64 : character.length + 64);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte((character != null ? 1 : 0) | (tutorial ? 2 : 0));
            out.writeUTF(Identity.name());
            out.writeInt(character == null ? 0 : character.length);
            if (character != null) out.write(character);
            out.writeByte(slot);
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // The host's waiting room

    /**
     * Opens the waiting room for the saved co-op run, or with fresh for a new one: listens, and makes the
     * Steam lobby, as hosting a run does, but starts no game yet. Works from the Multiplayer window, on the
     * menu or over a game.
     */
    void openRoom(boolean fresh) {
        Main.log("waiting room asked for" + (fresh ? " (new run)" : "") + " in state " + state);
        if (state == State.ROOM) return;
        if (state != State.IDLE) {
            main.tell(state == State.IN_ROOM ? "Leave this waiting room first" : "Not now: leave the co-op run first");
            return;
        }
        if (modsWait()) return;
        roomFresh = fresh && CoopSave.runSaved();
        roomRun = !roomFresh && CoopSave.runSaved() ? CoopSave.Run.load() : null;
        roomRunMods = roomRun != null ? CoopSave.runMods() : null;
        guests.clear();
        roomDirty = false;
        removed.clear();
        figureSent = null;
        main.steam.setStage("room");
        main.listen();
        state = State.ROOM;
        Main.log("waiting room open: " + roomRunText() + (roomRun != null ? "; players in the run: " + roomRun.members : ""));
        java.util.List<String> changed = runModsChanged();
        if (changed != null) Main.log("waiting room: this run was played with other mods: " + changed);
        main.tell("Your waiting room is open");
    }

    private static String shownAs(String figure) {
        String known = Figure.known(figure);
        return known == null ? Figure.DEFAULT : known;
    }

    /** A player said who they are while the room is open: let in by the run's rules, or refused. */
    private void intoRoom(Link link, String id, String name, String alias, boolean roomAware, String figure, String who) {
        String refusal = null;
        boolean returning = false;
        String knownAs = null;
        Guest again = guestById(id);
        int others = guests.size() - (again != null ? 1 : 0);
        if (removed.contains(id)) refusal = "The host removed you from this waiting room";
        else if (others + 1 >= partySize()) refusal = fullText();
        else if (!roomAware) refusal = "The host is in a waiting room, which needs version 0.3.5 or later of the multiplayer mod: update it, or join once the run has started";
        else if (roomRun != null && roomRun.member(id)) returning = true;
        else if (roomRun != null && Identity.isSteam(id) && !Identity.isSteam(alias) && Identity.valid(alias) && roomRun.member(alias)) {
            returning = true;
            knownAs = alias;
        } else if (roomRun != null && roomRun.descended) refusal = "This run has gone below the camp: new players can join only at the camp, before the first descent";
        if (refusal != null) {
            Main.log("refused " + who + " at the waiting room: " + refusal);
            send(link, Link.REFUSE, refusal);
            link.finish(1000);
            return;
        }
        Guest guest = new Guest(link, id, name, knownAs, returning, shownAs(figure));
        guest.mods = helloMods;
        if (again != null) {
            // The same player again (a second connection): the new one takes the old one's place in the list.
            again.link.close();
            guests.set(guests.indexOf(again), guest);
        } else {
            guests.add(guest);
        }
        markFull();
        roomDirty = true;
        Main.log("let " + who + " into the waiting room" + (returning ? ", a player in the run" : ", new to the run") + ", drawn as " + guest.figure
                + "; " + (guests.size() + 1) + " of " + partySize() + " players in the room");
        main.tell(guest.shown() + " is in the waiting room");
    }

    private Guest guestById(String id) {
        if (id == null) return null;
        for (Guest guest : guests) {
            if (id.equals(guest.id)) return guest;
        }
        return null;
    }

    /**
     * Whether the host would take this player now (Steam asks before it accepts a connection): in the room or the
     * run already, or there is a free place in it.
     */
    boolean hasRoomFor(String id) {
        if (state == State.ROOM) return guestById(id) != null || guests.size() + 1 < partySize();
        if (state == State.HOSTING) return main.peerById(id) != null || !main.partyFull();
        return true;
    }

    /**
     * Host: what each guest's game shows of the room. ROOM, host to guest: the host's name and figure, the run, a
     * byte of flags for the guest it is sent to (1 ready, 2 in the run already); then (from protocol 5) a byte
     * count and for each player in the room, the host first and then the guests in the order they came: the name,
     * the figure, and a byte of flags (ROW_READY, ROW_IN_RUN, ROW_YOU for the guest it is sent to, ROW_HOST);
     * then (from 0.4.0) a byte: how many players the room takes (partySize), so every game shows the same free
     * places. Names only, never an identity.
     */
    private void sendRoom() {
        roomDirty = false;
        figureSent = Main.myFigure();
        if (guests.size() == 0) return;
        try {
            for (Guest to : guests) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(bytes);
                out.writeUTF(Identity.name());
                out.writeUTF(figureSent);
                out.writeUTF(roomRunText());
                out.writeByte((to.ready ? 1 : 0) | (to.returning ? 2 : 0));
                out.writeByte(guests.size() + 1);
                out.writeUTF(Identity.name());
                out.writeUTF(figureSent);
                out.writeByte(ROW_HOST | ROW_READY);
                for (Guest guest : guests) {
                    out.writeUTF(guest.name);
                    out.writeUTF(guest.figure);
                    out.writeByte((guest.ready ? ROW_READY : 0) | (guest.returning ? ROW_IN_RUN : 0) | (guest == to ? ROW_YOU : 0));
                }
                out.writeByte(partySize());
                to.link.send(Link.ROOM, bytes.toByteArray());
            }
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void roomFrame() {
        for (Guest guest : guestList()) {
            Link.Message message;
            while (guests.contains(guest) && (message = guest.link.poll()) != null) {
                if (message.type == Link.ROOM) {
                    try {
                        DataInputStream in = new DataInputStream(new ByteArrayInputStream(message.body));
                        boolean ready = (in.readByte() & 1) != 0;
                        String figure = shownAs(in.readUTF());
                        // Since 0.5.0: the guest's mods now, and whether a switch of theirs waits for a restart.
                        if (in.available() > 0) guestModsSaid(guest, in);
                        if (ready != guest.ready) Main.log(guest.shown() + (ready ? " is ready" : " is not ready"));
                        if (ready != guest.ready || !figure.equals(guest.figure)) roomDirty = true;
                        guest.ready = ready;
                        guest.figure = figure;
                    } catch (IOException unreadable) {
                        Main.log("an unreadable word from " + guest.shown() + " in the waiting room; ignored");
                    }
                } else if (message.type == Link.BYE) {
                    guestGone(guest, "left the waiting room");
                }
            }
            // Checked again: the guest may have gone above.
            if (guests.contains(guest) && !guest.link.open()) guestGone(guest, "is gone" + (guest.link.why() != null ? " (" + guest.link.why() + ")" : ""));
        }
        if (state != State.ROOM) return;
        if (!Main.myFigure().equals(figureSent)) roomDirty = true;
        if (roomDirty) sendRoom();
    }

    private java.util.List<Guest> guestList() {
        return new java.util.ArrayList<Guest>(guests);
    }

    private void guestGone(Guest guest, String what) {
        Main.log(guest.shown() + " " + what);
        main.tell(guest.shown() + " left the waiting room");
        guest.link.close();
        guests.remove(guest);
        markFull();
        roomDirty = true;
    }

    /** Host: the first player in the room is sent away (as removeGuest(1)). */
    void removeGuest() {
        removeGuest(1);
    }

    /**
     * Host: the player in the room at this place among the guests (1 for the first who came, as the room page
     * lists them below the host) is sent away, and not let back into this room. The others stay.
     */
    void removeGuest(int number) {
        if (state != State.ROOM || number < 1 || number > guests.size()) return;
        Guest guest = guests.get(number - 1);
        Main.log("removed " + guest.shown() + " from the waiting room");
        main.tell(guest.shown() + " was removed");
        removed.add(guest.id);
        send(guest.link, Link.REFUSE, "The host removed you from the waiting room");
        guest.link.finish(1000);
        guests.remove(guest);
        markFull();
        roomDirty = true;
    }

    /** Host: closes the room (everyone in it is told why). */
    void closeRoom() {
        if (state != State.ROOM) return;
        endSession("The host closed the waiting room");
        main.tell("Waiting room closed");
    }

    /**
     * Host: starts the run from the room, as F9 does, but keeps what the room has (its listening, its Steam
     * lobby, the guests' connections), and welcomes every guest now, each with their slot and character, so all
     * the games start together. Only once every guest is ready.
     */
    void startRoom() {
        if (state != State.ROOM) return;
        if (!canAct()) {
            main.tell("Not now: wait until the game or the menu is up");
            return;
        }
        String waiting = notReady();
        if (waiting != null) {
            main.tell(waiting + (waiting.contains(" and ") ? " are" : " is") + " not ready yet");
            return;
        }
        if (modsWait()) return;
        java.util.List<Guest> coming = new java.util.ArrayList<Guest>();
        java.util.List<Mods.Entry> hostMods = Mods.counted();
        for (Guest guest : guests) {
            if (!guest.link.open()) continue;
            // Either side may have switched mods (the game's own Mods menu) while they waited: checked with what the
            // guest's last room message said, and the guest's game checks its own again when welcomed.
            String modsNow = guest.mods == null ? "Your game's list of mods could not be read"
                    : guest.modsWaiting ? "You switched mods: restart Delver, then join again"
                    : Mods.refusal(hostMods, guest.mods);
            if (modsNow != null) {
                Main.log("refused " + guest.shown() + " at the start: " + modsNow);
                sendMods(guest.link);
                send(guest.link, Link.REFUSE, modsNow);
                guest.link.finish(1000);
                continue;
            }
            coming.add(guest);
        }
        guests.clear();
        CoopSave.Run records = roomRun;
        roomRun = null;
        roomRunMods = null;
        boolean fresh = roomFresh;
        // What each guest is welcomed with is read now, before a new run moves the saved one aside.
        java.util.Map<Guest, byte[]> characters = new java.util.HashMap<Guest, byte[]>();
        for (Guest guest : coming) {
            if (guest.returning) characters.put(guest, CoopSave.character(guest.knownAs != null ? guest.knownAs : guest.id));
        }
        boolean tutorial = records != null && records.startLevel < 0;
        newMembers.clear();
        for (Guest guest : coming) {
            if (records == null) {
                newMembers.put(guest.id, guest.name);
            } else if (guest.knownAs != null) {
                CoopSave.renameMember(records, guest.knownAs, guest.id, guest.name);
            } else if (!guest.returning) {
                records.members.put(guest.id, guest.name);
                records.save();
            }
        }
        main.steam.setStage("run");
        startGame(CoopSave.RUN_SLOT, fresh ? "STARTING A NEW CO-OP RUN" : "STARTING THE CO-OP RUN");
        if (fresh && CoopSave.runFolderExists()) {
            CoopSave.moveAside("a new run was asked for");
        } else if (CoopSave.runFolderExists() && !CoopSave.runSaved()) {
            CoopSave.moveAside("it held no saved game");
        }
        continuing = CoopSave.runSaved();
        if (!continuing) CoopSave.skipTutorial();
        state = State.STARTING_HOST;
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (Guest guest : coming) names.add(guest.shown());
        Main.log("starting the run from the waiting room" + (coming.isEmpty() ? ", alone" : " with " + names(names)) + ": "
                + (continuing ? "continuing the saved co-op run" : "a new co-op run"));
        for (Guest guest : coming) {
            int slot = main.freeSlot();
            String shown = guest.name.isEmpty() ? "Player " + slot : guest.name;
            if (slot < 0) {
                Main.log("refused " + shown + " at the start: no slot is free");
                send(guest.link, Link.REFUSE, fullText());
                guest.link.finish(1000);
                continue;
            }
            byte[] character = characters.get(guest);
            guest.link.send(Link.WELCOME, welcome(character, tutorial, slot));
            Main.log("welcomed " + shown + " from the waiting room as player " + slot + (character != null ? ", with their character: " + Characters.describe(Characters.read(character))
                    : guest.returning ? ", returning, with no character kept yet: a new one" : ", new to the run: a new character"));
            main.addPeer(guest.link, slot, guest.id, guest.name, guest.figure);
        }
    }

    // A host's waiting room, from the joiner's side

    private void roomSaid(byte[] body) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
            roomHost = Identity.cleanName(in.readUTF());
            roomHostFigure = shownAs(in.readUTF());
            roomRunText = in.readUTF().replaceAll("\\p{Cntrl}", " ").trim();
            if (roomRunText.length() > 60) roomRunText = roomRunText.substring(0, 60);
            int flags = in.readByte();
            roomReturning = (flags & 2) != 0;
            // From protocol 5: everyone in the room, host first.
            java.util.List<RoomRow> rows = new java.util.ArrayList<RoomRow>();
            int size = 0;
            if (in.available() > 0) {
                int count = in.readUnsignedByte();
                for (int i = 0; i < count; i++) {
                    String name = Identity.cleanName(in.readUTF());
                    String figure = shownAs(in.readUTF());
                    int said = in.readUnsignedByte();
                    if (rows.size() >= ROWS_READ) continue;
                    boolean host = (said & ROW_HOST) != 0;
                    rows.add(new RoomRow(name.isEmpty() ? (host ? "The host" : "A player") : name, figure, host, (said & ROW_READY) != 0, (said & ROW_IN_RUN) != 0,
                            (said & ROW_YOU) != 0));
                }
                // From 0.4.0: how many players the room takes, the host's choice.
                if (in.available() > 0) size = Math.max(MIN_PLAYERS, Math.min(MAX_PLAYERS, in.readUnsignedByte()));
            }
            StringBuilder seen = new StringBuilder();
            for (RoomRow row : rows) seen.append(seen.length() == 0 ? "" : ", ").append(row.name).append(row.host ? " (host)" : row.you ? " (this game)" : "").append(row.ready ? " ready" : "");
            if (size > 0) seen.append("; takes ").append(size).append(" players");
            if (!seen.toString().equals(roomSeen)) {
                roomSeen = seen.toString();
                Main.log("the waiting room now: " + (rows.isEmpty() ? "(no list)" : roomSeen));
            }
            roomRows = rows;
            roomSizeSaid = size;
        } catch (IOException unreadable) {
            Main.log("an unreadable word from the host's waiting room; ignored");
        }
    }

    /** Joiner: what the host's game shows of this player in its room, and (since 0.5.0) its mods as they are now. */
    private void sendMine() {
        if (asking == null) return;
        figureSent = Main.myFigure();
        java.util.List<Mods.Entry> mine = Mods.counted();
        boolean waiting = Mods.whyNotNow() != null;
        modsSent = Mods.signature(mine) + (waiting ? "+restart" : "");
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(myReady ? 1 : 0);
            out.writeUTF(figureSent);
            String text = Dev.has("modsgarbage") ? Mods.garbage() : Mods.text(mine);
            out.writeUTF(text.length() > Mods.TEXT_LONGEST ? "" : text);
            out.writeByte(waiting ? 1 : 0);
            asking.send(Link.ROOM, bytes.toByteArray());
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void inRoomFrame() {
        for (Link.Message message = asking.poll(); message != null; message = asking.poll()) {
            if (message.type == Link.MODS) {
                hostModsSaid(message.body);
            } else if (message.type == Link.ROOM) {
                roomSaid(message.body);
            } else if (message.type == Link.REFUSE) {
                refusedBecause = readText(message.body);
                refusedForMods();
                Main.log("out of the waiting room: " + refusedBecause);
                main.tell(refusedBecause);
                asking.close();
                asking = null;
                state = State.IDLE;
                main.leave();
                return;
            } else if (message.type == Link.WELCOME) {
                Main.log("the host started the run");
                welcomed(message.body);
                return;
            }
        }
        if (!asking.open()) {
            String why = asking.why();
            Main.log("the host's waiting room is gone" + (why != null ? ": " + why : ""));
            main.tell("The host's waiting room closed");
            asking = null;
            state = State.IDLE;
            main.leave();
            return;
        }
        if (!Main.myFigure().equals(figureSent)) sendMine();
        // The player may switch mods in the game's own Mods menu while in the room: the host hears of it.
        modsClock += Gdx.graphics.getDeltaTime();
        if (modsClock > 2f && !Dev.has("modsquiet")) {
            modsClock = 0f;
            String now = Mods.signature(Mods.counted()) + (Mods.whyNotNow() != null ? "+restart" : "");
            if (!now.equals(modsSent)) {
                Main.log("this game's mods changed in the waiting room: now " + Mods.describe(Mods.counted()) + (Mods.whyNotNow() != null ? ", waiting for a restart" : "") + "; the host is told");
                sendMine();
            }
        }
    }

    /** Joiner in a room: the mods last told to the host (signature, "+restart" while a switch waits), and a clock for looking again. */
    private String modsSent = "";
    private float modsClock;

    /** Host: a guest's room message carried its mods now (since 0.5.0). A list that does not read leaves them unknown. */
    private void guestModsSaid(Guest guest, DataInputStream in) throws IOException {
        String text = in.readUTF();
        boolean waiting = in.available() > 0 && in.readByte() != 0;
        java.util.List<Mods.Entry> mods;
        try {
            mods = Mods.parse(text);
        } catch (IOException unreadable) {
            if (guest.mods != null) Main.log("the list of mods in " + guest.shown() + "'s room message does not read: " + unreadable.getMessage());
            guest.mods = null;
            return;
        }
        if (guest.mods == null || !Mods.same(guest.mods, mods) || waiting != guest.modsWaiting) {
            Main.log(guest.shown() + "'s mods in the waiting room: " + Mods.describe(mods) + (waiting ? ", waiting for a restart" : "")
                    + (Mods.refusal(Mods.counted(), mods) == null ? ": the same as the host's" : ": NOT the host's"));
        }
        guest.mods = mods;
        guest.modsWaiting = waiting;
    }

    /** Joiner: ready to start, or not; the host sees it. */
    void setReady(boolean ready) {
        if (state != State.IN_ROOM) return;
        myReady = ready;
        Main.log(ready ? "ready to start" : "not ready");
        sendMine();
    }

    /** Host: a joiner's character arrived. It is kept only if it reads back as one, and only while the run is on. */
    private void keep(ByteBuffer body, Peer from) {
        int number = body.getInt();
        byte[] json = new byte[body.remaining()];
        body.get(json);
        Game game = Game.instance;
        if (state != State.HOSTING || from == null || from.id == null || run == null || game == null || game.gameOver || game.getSaveSlot() != CoopSave.RUN_SLOT) {
            Main.log("did not keep a character (" + json.length + " bytes): the run is not being played");
            return;
        }
        Player player = Characters.read(json);
        if (player == null) {
            Main.log("did not keep a character that does not read back (" + json.length + " bytes); the last one stays");
            return;
        }
        if (!run.member(from.id)) {
            run.members.put(from.id, from.name());
            run.save();
        }
        if (!CoopSave.storeCharacter(from.id, json)) return;
        charactersKept++;
        ByteBuffer answer = ByteBuffer.allocate(4);
        answer.putInt(number);
        main.sendTo(from, Link.SAVED, answer.array());
        Main.log("kept " + from.name() + "'s character #" + number + " (" + json.length + " bytes): " + Characters.describe(player));
        SaveTest.characterKept();
    }

    // Joiner

    private void askFrame() {
        askClock += Gdx.graphics.getDeltaTime();
        for (Link.Message message = asking.poll(); message != null; message = asking.poll()) {
            if (message.type == Link.MODS) {
                hostModsSaid(message.body);
                continue;
            }
            if (message.type == Link.REFUSE) {
                refusedBecause = readText(message.body);
                refusedForMods();
                main.tell("The host said no: " + refusedBecause);
                asking.close();
                asking = null;
                state = State.IDLE;
                main.leave();
                return;
            }
            if (message.type == Link.WELCOME) {
                welcomed(message.body);
                return;
            }
            if (message.type == Link.ROOM) {
                roomSaid(message.body);
                state = State.IN_ROOM;
                myReady = false;
                sendMine();
                Main.log("in " + roomHost() + "'s waiting room: " + roomRunText + (roomReturning ? "; this player is in the run" : ""));
                main.tell("In " + roomHost() + "'s waiting room");
                return;
            }
        }
        if (!asking.open() || askClock > ASK_TIMEOUT) {
            main.tell("The host did not answer" + (asking.why() != null ? ": " + asking.why() : ""));
            asking.close();
            asking = null;
            state = State.IDLE;
            main.leave();
        }
    }

    private void welcomed(byte[] body) {
        // The mods may have changed since the host checked them (switched in the game's own Mods menu meanwhile).
        String modsNow = Mods.whyNotNow();
        if (modsNow == null && hostMods != null && !Mods.same(hostMods, Mods.counted())) {
            modsNow = "Your mods changed and are not the host's any more";
            modsRefused = true;
        }
        if (modsNow != null) {
            Main.log("left as the run started: " + modsNow + " (this game's mods: " + Mods.describe(Mods.counted()) + ")");
            main.tell(modsNow);
            asking.send(Link.BYE, new byte[0]);
            asking.finish(1000);
            asking = null;
            state = State.IDLE;
            main.leave();
            return;
        }
        byte[] character = null;
        boolean tutorial;
        String host;
        int slot;
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
            int flags = in.readByte();
            tutorial = (flags & 2) != 0;
            host = in.readUTF();
            hostName = Identity.cleanName(host);
            int length = in.readInt();
            if (length > 0) {
                character = new byte[length];
                in.readFully(character);
            }
            slot = in.available() > 0 ? in.readUnsignedByte() : 1;
        } catch (IOException unreadable) {
            main.tell("The host's answer could not be read");
            asking.close();
            asking = null;
            state = State.IDLE;
            main.leave();
            return;
        }
        Game current = Game.instance;
        if (current != null && current.getSaveSlot() == CoopSave.SCRATCH_SLOT && GameApplication.instance.getScreen() == GameApplication.instance.mainScreen) {
            // Never happens (a session always leaves its scratch game), but the scratch game would save over what is made below.
            main.tell("Leave this game first");
            asking.close();
            asking = null;
            state = State.IDLE;
            main.leave();
            return;
        }
        if (character != null && Characters.read(character) == null) {
            // Written into the scratch save, it would be read by the game's own loader, which has no gate.
            main.tell("The host sent a character this game cannot read safely; not joining");
            asking.close();
            asking = null;
            state = State.IDLE;
            main.leave();
            return;
        }
        if (!CoopSave.prepareScratch(character, tutorial)) {
            main.tell("Could not make a save for the co-op game; not joining");
            CoopSave.wipeScratch("could not make it ready");
            asking.finish(500);
            asking = null;
            state = State.IDLE;
            main.leave();
            return;
        }
        Main.log("welcomed by " + host + " as player " + slot + (character != null ? "; my character from the run: " + Characters.describe(Characters.read(character)) : "; with a new character"));
        Link link = asking;
        asking = null;
        main.adoptHost(link, Identity.cleanName(host).isEmpty() ? "Host" : host, slot);
        startGame(CoopSave.SCRATCH_SLOT, "JOINING " + host.toUpperCase());
        state = State.STARTING_JOIN;
        besideWanted = true;
        endReason = null;
        lastLevel = null;
        levelClock = -1f;
        sendClock = 0f;
        sinceSent = 0f;
        lastPrint = 0;
    }

    private void startedJoining() {
        Game game = Main.playing();
        if (game == null || game.getSaveSlot() != CoopSave.SCRATCH_SLOT) return;
        state = State.JOINED;
        lastPrint = Characters.fingerprint(game.player);
        Main.log("joined; my character: " + Characters.describe(game.player));
    }

    private void joinerFrame() {
        GameApplication app = GameApplication.instance;
        Game current = Game.instance;
        if (app.getScreen() instanceof MainMenuScreen || current == null || current.getSaveSlot() != CoopSave.SCRATCH_SLOT) {
            // Left the game the game's own way (the pause menu's Quit).
            endSession("You left the co-op run");
            CoopSave.wipeScratch("the joiner left");
            main.tell("Multiplayer off");
            return;
        }
        Game game = Main.playing();
        if (game == null || game.gameOver || !main.connected()) return;
        float delta = Gdx.graphics.getDeltaTime();
        sendClock += delta;
        sinceSent += delta;
        changeClock += delta;
        if (game.level != lastLevel && main.isShared(game.level)) {
            lastLevel = game.level;
            levelClock = 0f;
        }
        if (levelClock >= 0f) levelClock += delta;
        String why = null;
        if (levelClock >= AFTER_LEVEL) {
            levelClock = -1f;
            why = "a level was taken";
        }
        if (why == null && changeClock >= CHANGE_CHECK) {
            changeClock = 0f;
            long print = Characters.fingerprint(game.player);
            if (print != lastPrint && sinceSent >= CHANGE_GAP) why = "it changed";
        }
        if (why == null && sendClock >= SEND_EVERY) why = "the regular send";
        if (why != null) sendCharacter(game.player, why);
    }

    private void sendCharacter(Player player, String why) {
        // Downed's flag outlives a run that ended with everyone down; only a player lying there now is down.
        boolean down = main.downed.meDown() && player.isDead;
        byte[] json = Characters.write(player, down);
        sendClock = 0f;
        sinceSent = 0f;
        lastPrint = Characters.fingerprint(player);
        if (json == null) return;
        ByteBuffer body = ByteBuffer.allocate(4 + json.length);
        body.putInt(++charactersSent).put(json);
        main.send(Link.CHARACTER, body.array());
        Main.log("sent my character #" + charactersSent + " (" + why + (down ? ", down, so written as up with a quarter of its health" : "")
                + "): " + Characters.describe(down ? Characters.read(json) : player));
    }

    /** For Main.takeLevel: put the joiner beside the host the first time, not on top of them. */
    void placeJoiner(Game game) {
        if (!besideWanted) return;
        besideWanted = false;
        Level level = game.level;
        Player player = game.player;
        int px = (int) player.x, py = (int) player.y;
        Tile here = level.getTile(px, py);
        if (here == null) return;
        int[][] steps = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int[] step : steps) {
            Tile tile = level.getTile(px + step[0], py + step[1]);
            if (tile == null || !tile.IsFree() || tile.isWater() || Math.abs(tile.floorHeight - here.floorHeight) > 0.3f) continue;
            if (level.checkEntityCollision(px + step[0] + 0.5f, py + step[1] + 0.5f, tile.floorHeight + 0.5f, 0.3f) != null) continue;
            player.x = px + step[0] + 0.5f;
            player.y = py + step[1] + 0.5f;
            player.z = tile.floorHeight + 0.5f;
            Main.log("standing beside the host at " + player.x + ", " + player.y);
            return;
        }
    }

    // Messages on Main's connections, at once, wherever the game is

    /** A message of Session's from this player (on the host, a joiner; on a joiner, the host). */
    void received(Link.Message message, Peer from) {
        ByteBuffer body = ByteBuffer.wrap(message.body);
        switch (message.type) {
            case Link.CHARACTER:
                if (state == State.HOSTING && message.body.length >= 4) keep(body, from);
                break;
            case Link.SAVED:
                if (message.body.length >= 4) Main.log("the host kept my character #" + body.getInt());
                break;
            case Link.BYE:
                Main.log((from == null ? "a player" : from.name()) + " is leaving");
                break;
            case Link.END:
                endReason = readText(message.body);
                Main.log("the host ended the session: " + endReason);
                break;
            default:
                break;
        }
    }

    /** Host: a joiner is gone (Main has already let them go); the others play on. */
    void peerLeft(Peer peer, String why) {
        Main.log(peer + " is gone" + (why != null ? " (" + why + ")" : "") + "; their character stays in the run as last kept (" + charactersKept
                + " kept this session); " + main.peers().size() + " other player(s) still here");
    }

    /** Joiner: the connection to the host closed. */
    void linkLost(String lostWhy) {
        if (joined()) {
            String why = endReason != null ? endReason : lostWhy != null ? lostWhy : "The connection to the host was lost";
            Main.log("the session is over: " + why);
            state = State.IDLE;
            main.leave();
            // Won: this player's win screen goes on to its end, and to the menu by itself.
            boolean won = Victory.showing();
            if (!won) toMenu();
            CoopSave.wipeScratch("the session ended");
            if (!won) main.tell(why + ": back to the menu");
        }
    }

    /**
     * Ends whatever session there is, saying so to the other game first: the host says the session is over;
     * the joiner sends its character one last time and says goodbye. The games being played are left as they
     * are (the callers decide where to go).
     */
    private void endSession(String why) {
        State was = state;
        state = State.IDLE;
        if (asking != null) {
            if (was == State.IN_ROOM) {
                asking.send(Link.BYE, new byte[0]);
                asking.finish(1000);
            } else {
                asking.close();
            }
            asking = null;
        }
        for (Pending waiting : pending) waiting.link.close();
        pending.clear();
        if (was == State.ROOM) {
            for (Guest guest : guests) send(guest.link, Link.REFUSE, why);
            for (Guest guest : guests) guest.link.finish(1000);
            guests.clear();
            roomRun = null;
            roomRunMods = null;
            removed.clear();
        }
        roomRows = new java.util.ArrayList<RoomRow>();
        roomSeen = "";
        roomSizeSaid = 0;
        if (was == State.HOSTING) {
            if (main.connected()) {
                main.send(Link.END, text(why));
                main.finishLink(1000);
            }
            runGame = null;
            run = null;
        } else if (was == State.JOINED || was == State.STARTING_JOIN) {
            Game game = Game.instance;
            if (was == State.JOINED && main.connected() && game != null && game.player != null && game.getSaveSlot() == CoopSave.SCRATCH_SLOT && !game.gameOver) {
                sendCharacter(game.player, "leaving");
            }
            if (main.connected()) {
                main.send(Link.BYE, new byte[0]);
                main.finishLink(1000);
            }
        }
        if (was != State.IDLE) Main.log("session ended (" + why + ")");
        main.leave();
    }

    /** Main gave up after repeated failures and stopped everything. */
    void reset() {
        state = State.IDLE;
        run = null;
        runGame = null;
    }

    /**
     * The game is closing (its window, or the test helper's quit). The base game saves nothing then; a host
     * saves the co-op run with the game's own Game.save, after the session ends (so a downed host is saved
     * standing), and a joiner sends its character and clears its scratch save.
     */
    void closing() {
        State was = state;
        if (was == State.IDLE) return;
        endSession(was == State.HOSTING || was == State.ROOM ? "The host closed the game" : "The joiner closed the game");
        Game game = Game.instance;
        if (was == State.HOSTING && GameManager.gameHasStarted && game != null && game.getSaveSlot() == CoopSave.RUN_SLOT
                && !game.gameOver && game.level != null && game.player != null) {
            try {
                game.save();
                Main.log("saved the co-op run as the game closes: " + game.level.levelName + "; host's character: " + Characters.describe(game.player));
            } catch (Throwable problem) {
                Main.log("could not save the co-op run as the game closed: " + problem);
            }
        }
        if (was == State.JOINED || was == State.STARTING_JOIN) CoopSave.wipeScratch("the game is closing");
    }


    // The mod check (Mods)

    /** True, after telling the player, when a mod switch waits for Delver to restart: no hosting or joining till then. */
    private boolean modsWait() {
        String wait = Mods.whyNotNow();
        if (wait == null) return false;
        main.tell(wait);
        return true;
    }

    private void forgetHostMods() {
        hostMods = null;
        modsRefused = false;
    }

    /** Host: its mods that change the game, to a game asking to join, before the answer (Link.MODS). */
    private void sendMods(Link link) {
        String text = Dev.has("modsgarbage") ? Mods.garbage() : Mods.text(Mods.counted());
        link.send(Link.MODS, text.getBytes(Characters.UTF8));
    }

    /** Host: the mods of the last joiner checked by modsRefusal (null if its list did not read). */
    private java.util.List<Mods.Entry> helloMods;

    /** Host: why a joiner with this list of mods (text from its HELLO, or null) is refused, or null when it may join. */
    private String modsRefusal(String text, String who) {
        helloMods = null;
        if (text == null) return "Your game did not send its list of mods";
        java.util.List<Mods.Entry> theirs;
        try {
            theirs = Mods.parse(text);
        } catch (IOException unreadable) {
            Main.log("the list of mods from " + who + " does not read: " + unreadable.getMessage());
            return "Your game's list of mods could not be read";
        } catch (RuntimeException unreadable) {
            Main.log("the list of mods from " + who + " does not read: " + unreadable);
            return "Your game's list of mods could not be read";
        }
        helloMods = theirs;
        if (Mods.whyNotNow() != null) return "The host switched mods and must restart Delver first";
        String refusal = Mods.refusal(Mods.counted(), theirs);
        Main.log("mods of " + who + ": " + Mods.describe(theirs) + (refusal == null ? ": the same as the host's" : ": NOT the host's"));
        return refusal;
    }

    /** Joiner: the host's mods arrived (Link.MODS), before its answer. A list that does not read is left out. */
    private void hostModsSaid(byte[] body) {
        try {
            if (body.length > Mods.TEXT_LONGEST * 3) throw new IOException(body.length + " bytes");
            hostMods = Mods.parse(new String(body, Characters.UTF8));
            java.util.List<Mods.Entry> mine = Mods.counted();
            Main.log("the host's mods: " + Mods.describe(hostMods) + (Mods.same(hostMods, mine) ? ": the same as this game's" : ": NOT this game's (" + Mods.describe(mine) + ")"));
        } catch (IOException unreadable) {
            hostMods = null;
            Main.log("the host's list of mods does not read (" + unreadable.getMessage() + "); left out");
        } catch (RuntimeException unreadable) {
            hostMods = null;
            Main.log("the host's list of mods does not read (" + unreadable + "); left out");
        }
    }

    /** Joiner: refused; if the host's mods are not this game's, the menu is to show them. */
    private void refusedForMods() {
        if (hostMods == null || Mods.same(hostMods, Mods.counted())) return;
        modsRefused = true;
        Main.log("refused, and the host's mods are not this game's: the Mods page shows what to do");
    }

    /** Menu: a refusal for mods waits to be shown on the Mods page. */
    boolean modsRefused() {
        return modsRefused;
    }

    /** Menu: the Mods page for the last refusal is shown (or there is nothing to show). */
    void modsPageShown() {
        modsRefused = false;
    }

    /** Joiner: the host's mods from its last answer, or null. */
    java.util.List<Mods.Entry> hostMods() {
        return hostMods;
    }


    /** Whether a co-op run is being played (or started) here, hosted or joined: the Mods page then only reads. */
    boolean inRun() {
        return state == State.HOSTING || state == State.STARTING_HOST || state == State.JOINED || state == State.STARTING_JOIN;
    }

    /** Whether the player may switch mods now: null if so, else why not. Only from the main menu, before any session. */
    String whyNoModSwitch() {
        if (Main.playing() != null) return "Switch mods on the main menu, not in a game";
        if (state == State.ROOM && !guests.isEmpty()) return "Players are in your room: remove them or close the room first";
        if (state != State.IDLE && state != State.ROOM) return "Leave the co-op run or the room first";
        return null;
    }

    /**
     * Host's room, for a saved run: what changed in the mods since it was last played (a line a mod), or null
     * when nothing did or it is not known (a new run, a run saved before 0.5.0).
     */
    java.util.List<String> runModsChanged() {
        if (state != State.ROOM || roomRunMods == null) return null;
        java.util.List<Mods.Entry> now = Mods.counted();
        if (Mods.same(roomRunMods, now)) return null;
        return Mods.changes(roomRunMods, now);
    }

    /** Host, as the run starts: says if the run was played with other mods, then keeps the mods it is played with now. */
    private void keepRunMods() {
        java.util.List<Mods.Entry> before = CoopSave.runMods(), now = Mods.counted();
        if (before != null && !Mods.same(before, now)) {
            Main.log("this run was played with other mods: " + Mods.changes(before, now) + "; it is played with " + Mods.describe(now) + " from now on");
            main.tell("Note: this run was played with other mods");
        }
        CoopSave.keepRunMods(now);
    }

    // Helpers

    static byte[] text(String text) {
        return text.getBytes(Characters.UTF8);
    }

    /** A line of text the other game sent, to show: printable characters only, and not too long. */
    private static String readText(byte[] body) {
        String text = new String(body, 0, Math.min(body.length, 600), Characters.UTF8).replaceAll("\\p{Cntrl}", " ").trim();
        return text.length() > 200 ? text.substring(0, 200) + "..." : text;
    }

    private static void send(Link link, byte type, String text) {
        link.send(type, text(text));
    }

    /** For Main.join's thread: the connection could not be made. */
    void connectFailed(String why) {
        connectFailure = why;
    }
}
