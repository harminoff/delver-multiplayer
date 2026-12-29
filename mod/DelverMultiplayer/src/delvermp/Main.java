package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.screens.GameScreen;
import com.interrupt.dungeoneer.serializers.KryoSerializer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Delver Multiplayer: several games, one level, each player sees every other move.
 *
 * It needs a code mod loader (see the README). One game hosts a co-op run (F9) and others join it (F10);
 * Session decides which save each game plays and who may join. The host sends the level it is standing
 * in, the same bytes the game writes to a save, and each joiner loads them in place of its own level (a
 * joiner who comes later gets it alone). From then on each sends where its player is twenty times a second,
 * and shows every other player as a sprite. When the host changes level it sends the new one to everyone and
 * the joiners follow. Everything else shared is a Feature.
 *
 * The other players are Peers, kept here in a list ordered by slot (the host is 0). The host has one
 * connection per joiner; a joiner has one, to the host, and hears the other joiners through it: the host
 * passes on what each joiner's game says of its own player (Link.relayed) and what one joiner sends another
 * (Link.TO, sent on as Link.FROM).
 *
 * Only the co-op games are ever shared: the host's run and the joiner's scratch game (Session.isSessionGame).
 */
public final class Main implements Runnable {
    /** Unreadable messages from the other game in a minute that close the connection. */
    private static final int BAD_MESSAGES = 50;
    /** 47800, or DELVERMP_PORT (so several pairs of test games can run on one PC). */
    static final int PORT = port();

    private static int port() {
        try {
            return Integer.parseInt(System.getenv("DELVERMP_PORT").trim());
        } catch (Throwable unset) {
            return 47800;
        }
    }

    private static final float SEND_EVERY = 0.05f;

    private final Dev dev = Dev.ifWanted(this);
    /** The co-op run: the keys, who hosts and joins, which save each game plays, the joiner's character. */
    final Session session = new Session(this);
    final Menu menu = new Menu(this);
    /** How well the shared run is running, in the log. */
    final Meter meter = new Meter(this);
    /** Host: how near each joiner is to a place in the level. */
    final Sight sight = new Sight(this);

    private ServerSocket server;
    private boolean hosting;
    /** Joiner: the connection to the host (the host's Peer has it too). Host: unused, each Peer has its own. */
    private Link link;
    /** Steam: lobbies, friends, and the P2P carrier, once Steam is up. */
    final Steam steam = new Steam(this);
    /** The links over packets (Steam P2P, or in tests its stand-in); null until one is wanted. */
    private Packets packets;
    /** Connections made on other threads, waiting for the game's thread to take them up (several may come at once). */
    private final ConcurrentLinkedQueue<Link> arrived = new ConcurrentLinkedQueue<Link>();
    /** Something to tell the player, from another thread. */
    private volatile String notice;

    /** The level the session shares, and the number the host gave it; 0 when this game is not in one. */
    private Level shared;
    private int sharedId;
    private int levelsSent;
    /** Host: the level is to go to every joiner again (resendLevel()). */
    private boolean levelToAll;

    /** The other players, by slot (Peer), and the same as a list that never changes, for features to read. */
    private final List<Peer> peers = new ArrayList<Peer>();
    private List<Peer> peersView = Collections.emptyList();
    /** This game's own slot: 0 on the host (and when in no session), the host's number for it on a joiner. */
    private int mySlot;
    /** Host: the roster is to go to every joiner (someone came or went, or changed figure). */
    private boolean rosterDirty;
    /** This player's attacks so far (a count that wraps), and whether one was under way last frame. */
    private int myAttacks;
    private boolean wasSwinging;

    final Monsters monsters = new Monsters();
    /** Host: how much tougher monsters are for the number of players, given once to each (not a Feature: it runs alone too). */
    final Toughness toughness = new Toughness(this);
    /** The host's monsters as the joiner shows them, and the numbers both games know them by. */
    final Mirror mirror = new Mirror();
    /** Who is down (Downed); the stairs rule and the monsters ask it. */
    final Downed downed = new Downed();
    final PartyStairs stairs = new PartyStairs();
    /** The items lying in the shared level: the host's, first come, gold split. */
    final Loot loot = new Loot();
    /** The level's doors, buttons, movers and breakables, the host's in both games, and their numbers. */
    final Fixtures fixtures = new Fixtures();
    /** Things in flight (arrows, spells, bombs), each game's shown in the other. */
    final Flight flight = new Flight();
    /** Monsters seen from behind, in the co-op game (whether or not anyone has joined yet). */
    final Backs backs = new Backs(this);
    /** Menus that stop the game alone don't while connected. */
    final Menus menus = new Menus();
    /** The sounds, messages and lights of the host's buttons, triggers, movers and traps, in the joiner's game. */
    final Echoes echoes = new Echoes();
    final Victory victory = new Victory();
    /** Each piece of shared play; see Feature. New ones go on this list, one a line. */
    private final Feature[] features = {
        menus,   // first: the others ask whether a menu stops the game
        monsters,
        mirror,
        new Corpses(),   // after Mirror: its level count, and a death is told before the corpse it left
        new CoopTest(),
        flight,   // after Mirror (its level count) and before Loot (a landed arrow is a drop before Loot sweeps strays)
        loot,
        fixtures,
        echoes,   // after Monsters (which runs the traps) and Fixtures (its numbers)
        stairs,
        victory,   // one player finishing the game finishes it for all
        new MapMarks(),   // the other players on the maps
        new QuickMessages(),   // quick messages: the quick key, then a number
        new Readout(),   // ping and speed on the screen, if wanted
        new SoundTest(), new BurnTest(), new PitTest(), new CorpseTest(), new MazeTest(),   // test games only
        downed,   // last: it must see a fall to zero health from anything above before the game's tick does
    };
    /** Messages received, in order, each with who sent it, waiting for a level to be in play. */
    private final Array<Mail> mail = new Array<Mail>();
    /** Joiner: the layout of the level of floors about to come (Floors, Link.FLOORS), or null for a plain level. */
    private String floorsText;
    /** Whether Custom Game has been told that other players share this game's level (Floors.partner). */
    private boolean floorsTold;
    /**
     * For Custom Game: what this mod gives its turn or places in a level of floors, so that mod doesn't. On the host the
     * monsters and things that hurt a player that take their turn here (Monsters.runs); on a joiner every monster and every
     * item the host's game says where it is.
     */
    private final java.util.function.Predicate<Object> runHere = new java.util.function.Predicate<Object>() {
        @Override
        public boolean test(Object thing) {
            Game game = Game.instance;
            if (!(thing instanceof Entity) || !connected() || game == null || game.level != shared || sharedId == 0) return false;
            if (hosting) return monsters.runs(game, (Entity) thing);
            return thing instanceof com.interrupt.dungeoneer.entities.Monster || loot.hosts((Entity) thing);
        }
    };
    /** The other players' name tags, for Custom Game (reused each frame while the number of players stays the same). */
    private Entity[] tagsGiven = new Entity[0];

    private static final class Mail {
        final Peer from;
        final byte type;
        final byte[] body;

        Mail(Peer from, byte type, byte[] body) {
            this.from = from;
            this.type = type;
            this.body = body;
        }
    }

    private float sendClock;
    private int failures;
    private boolean closingWatched, modsLogged;
    /** The game is closing (Steam stops right after): a last word is waited for. */
    static volatile boolean closingDown;

    @Override
    public void run() {
        if (System.getProperty("delvermp.started") != null) return;
        System.setProperty("delvermp.started", "1");
        LogFile.start();
        log("Delver Multiplayer, protocol " + Session.PROTOCOL + ", on Java " + System.getProperty("java.version") + " (" + System.getProperty("os.name") + ")");
        for (Feature feature : features) feature.attach(this);
        // Mods are loaded before the game's window opens; wait until there is one.
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (Gdx.app == null) Thread.sleep(50);
                    Gdx.app.postRunnable(everyFrame);
                } catch (InterruptedException stopped) {
                    // The game is closing.
                }
            }
        }, "Delver Multiplayer");
        waiter.setDaemon(true);
        waiter.start();
    }

    /** Runs at the start of every frame, on the game's own thread, before the game ticks or draws. */
    private final Runnable everyFrame = new Runnable() {
        @Override
        public void run() {
            boolean hold = false;
            try {
                meter.begin();
                Use.beforeFrame();
                featuresRan = false;
                frame();
                hold = featuresRan;
                // What this frame queued goes now rather than a frame later.
                if (packets != null) packets.flush();
                meter.end();
                failures = 0;
            } catch (Throwable problem) {
                // One bad frame is not the end; the same failure every frame is.
                if (++failures == 1) {
                    problem.printStackTrace();
                    LogFile.problem("a frame failed", problem);
                }
                if (failures > 120) {
                    log("stopping after repeated failures: " + problem);
                    leave();
                    session.reset();
                    failures = 0;
                }
            } finally {
                try {
                    Use.afterFrame(hold);
                } catch (Throwable ignored) {
                    // Never in the way of the next frame.
                }
            }
            Gdx.app.postRunnable(this);
        }
    };

    /** Whether this frame ran the features (a shared level is played): a Use key press then waits for them. */
    private boolean featuresRan;

    private void frame() {
        if (!closingWatched) watchClosing();
        // The mod check's look at every mod (and its test switches) first, so the line below says what is in use.
        Mods.frame();
        Mods.live(playing() != null || session.inRun());
        if (!modsLogged && Game.modManager != null && Game.modManager.modsFound != null) {
            modsLogged = true;
            // Folder names only: a Workshop item's full path can hold the Windows user name.
            java.util.List<String> names = new java.util.ArrayList<String>();
            for (Object path : Game.modManager.modsFound) names.add(String.valueOf(path).equals(".") ? "." : new java.io.File(String.valueOf(path)).getName());
            log("mods in use: " + names);
        }
        // A screen filter left in the options by a mod that is no longer on (Delver HD's, mostly).
        LostFilter.frame();
        if (dev != null) dev.everyFrame();
        menu.frame();
        steam.frame();
        if (packets != null) packets.frame();
        String say = notice;
        if (say != null) {
            notice = null;
            tell(say);
        }
        session.frame();
        SafeLoadTest.frame();
        // A new connection is the session's until it has said who it is (host) or been welcomed (joiner).
        for (Link newcomer = arrived.poll(); newcomer != null; newcomer = arrived.poll()) session.arrived(newcomer);
        receive();
        checkLinks();
        if (hosting && rosterDirty && !peers.isEmpty()) sendRoster();
        if (connected() != floorsTold) {
            floorsTold = connected();
            Floors.partner(floorsTold ? runHere : null);
        }

        victory.look();

        Game game = playing();
        boolean coop = game != null && session.isSessionGame(game);
        // Host: monsters new to the run get their toughness for the number of players, before this frame sends
        // the level or a monster to anyone (and whether or not anyone has joined).
        if (hosting && coop) toughness.frame(game, connected());
        else toughness.idle();
        // Only the co-op game is ever shared: the host's run, the joiner's scratch game. Never another.
        if (game == null || !connected() || !coop) {
            if (hosting) sendPlaces(null);
            backs.frame(coop ? game : null, false);
            meter.idle();
            sight.none();
            return;
        }

        emptySpares();
        if (hosting) sendLevels(game);
        if (hosting) sight.frame(game);
        readMail(game);
        if (!hosting && sharedId != 0 && game.level != shared) {
            // Took stairs alone: this game is on its own level until the host next changes level.
            sharedId = 0;
            tell("You left the host's level");
        }
        sendPosition(game);
        if (hosting) sendPlaces(game.player);
        boolean together = false;
        for (Peer peer : peersView) {
            boolean here = peer.here();
            together |= here;
            showStandIn(game, peer, here);
        }
        featuresRan = true;
        for (Feature feature : features) feature.frame(game, together);
        backs.frame(game, together);
        // After Downed has said whether each stand-in shows, and after it has been placed.
        for (Peer peer : peersView) peer.tag.frame(game, peer.standIn, peer.look, peer.name(), downed.knocked(peer));
        if (isShared(game.level) && Floors.on(game.level)) floorsFrame(game);
        // Last: Escape held over a menu stops the game's tick as alone, and the world's turn is taken here instead.
        menus.escapeCheck(game);
        meter.frame(game);
    }

    /**
     * The game keeps a list of spare vectors to use again, and puts many of them back twice, so the list only ever grows: by
     * thousands of entries a frame with a big party (150 MB in three minutes). Emptied now and then, it just makes new ones.
     */
    private static void emptySpares() {
        com.badlogic.gdx.utils.Pool<com.badlogic.gdx.math.Vector3> spares = com.interrupt.dungeoneer.game.CachePools.vector3Pool;
        if (spares.getFree() < 50000) return;
        synchronized (spares) {
            spares.clear();
        }
    }

    /**
     * Deals with what has arrived, in the order it was sent. A message this game cannot read is dropped on its
     * own (it once stayed in the mail and failed again every frame until the mod gave up on everything); many
     * of them from one player close their connection (or, for a joiner passed on by the host, stop this game
     * listening to them), as a game that keeps sending what cannot be read is broken or hostile.
     */
    private void readMail(Game game) {
        for (int i = 0; i < mail.size; i++) {
            Mail message = mail.get(i);
            // A player who left meanwhile: what they said is not delivered.
            if (!peers.contains(message.from) || message.from.muted) continue;
            try {
                if (message.type == Link.FLOORS) {
                    if (message.from.isHost() && !hosting) floorsText = new String(message.body, Characters.UTF8);
                    continue;
                }
                if (message.type == Link.LEVEL) {
                    if (message.from.isHost()) takeLevel(game, message.body);
                    continue;
                }
                ByteBuffer body = ByteBuffer.wrap(message.body);
                for (Feature feature : features) {
                    if (feature.received(message.type, body, game, message.from)) break;
                }
            } catch (Throwable unreadable) {
                badMessage(message.from, message.type, message.body.length, unreadable);
                if (!connected()) break;
            }
        }
        mail.clear();
    }

    /** A message from this player that could not be dealt with: counted, per player, a minute at a time. */
    private void badMessage(Peer from, byte type, int length, Throwable problem) {
        long now = System.currentTimeMillis();
        if (now - from.badSince > 60000L) {
            from.badSince = now;
            from.badMessages = 0;
        }
        from.badMessages++;
        if (from.badMessages <= 3) {
            log("dropped a message of type " + type + " (" + length + " bytes) from " + from + " that could not be read: " + problem);
            if (from.badMessages == 1) LogFile.problem("a message could not be read", problem);
        }
        if (from.badMessages == BAD_MESSAGES) {
            if (from.link != null) {
                log(from + " sent " + from.badMessages + " messages in a minute that could not be read: closing the connection");
                tell((from.isHost() ? "The host's game" : from.name() + "'s game") + " kept sending what this game cannot read: disconnected");
                from.link.close();
            } else {
                from.muted = true;
                log(from + " sent " + from.badMessages + " messages in a minute that could not be read: nothing more from them is taken");
            }
        }
    }

    /** The game, when a level is being played; null in menus and on the screens between levels. */
    static Game playing() {
        if (!GameManager.gameHasStarted) return null;
        Game game = Game.instance;
        if (game == null || game.level == null || game.player == null) return null;
        GameApplication app = GameApplication.instance;
        if (app == null || app.getScreen() != app.mainScreen) return null;
        return game;
    }

    /** The address the player named to join: DELVERMP_HOST, or the first line of multiplayer-join.txt beside the game; else null. */
    static String namedAddress() {
        String named = System.getenv("DELVERMP_HOST");
        if (named != null && !named.trim().isEmpty()) return named.trim();
        try {
            File file = new File("multiplayer-join.txt");
            if (file.isFile()) {
                String first = new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8").split("\\r?\\n")[0].trim();
                if (!first.isEmpty()) return first;
            }
        } catch (Throwable unreadable) {
            // nothing named
        }
        return null;
    }

    /**
     * The links over packets, made the first time they can be: over the test stand-in when a test asks for it,
     * otherwise over Steam once Steam is up. Null without either.
     */
    private Packets packets() {
        if (packets == null) {
            Carrier carrier = StandInCarrier.wanted() ? new StandInCarrier() : steam.ready() ? steam.carrier() : null;
            if (carrier == null) return null;
            packets = new Packets(carrier, new Packets.Arrivals() {
                @Override
                public void arrived(Link newcomer) {
                    // A host's: every one is kept, for Session to answer (several may come in one frame).
                    Main.this.arrived.add(newcomer);
                }
            });
        }
        return packets;
    }

    boolean packetsAccepting() {
        return packets != null && packets.accepting();
    }

    /** Whether F10 with no address named can join over packets: Steam is up, or a test uses the stand-in. */
    boolean canJoinByPackets() {
        return StandInCarrier.wanted() || steam.ready();
    }

    /** Joins with no address named: the test stand-in's host, or a Steam friend's lobby (Steam finds it first). */
    void joinByPackets() {
        leave();
        if (StandInCarrier.wanted()) {
            tell("Joining the host over the test stand-in");
            arriveAlone(packets().connect(StandInCarrier.HOST));
            return;
        }
        steam.search();
    }

    /** Joins a Steam lobby named by Steam (an invite accepted, "Join Game", or the game started for one). */
    void joinSteamLobby(long lobby, long friend) {
        leave();
        steam.joinLobby(lobby, friend);
    }

    /** Joins a run chosen from the public list, whose host may be a stranger. */
    void joinOpenSteamLobby(long lobby, long owner, String name) {
        leave();
        steam.joinOpenLobby(lobby, owner, name);
    }

    /** Steam: this game is in the host's lobby; the connection to its owner goes to Session as any new one does. */
    void joinOverSteam(String peer) {
        Packets hub = packets();
        if (hub == null) {
            session.connectFailed("Steam is not ready");
            return;
        }
        arriveAlone(hub.connect(peer));
    }

    /** Joiner: this connection, to the host, is the only one waiting; any other made before it is closed. */
    private void arriveAlone(Link newcomer) {
        for (Link old = arrived.poll(); old != null; old = arrived.poll()) old.close();
        arrived.add(newcomer);
    }

    /** Listens for a joiner (Session decides who may join). */
    void listen() {
        leave();
        hosting = true;
        Packets hub = packets();
        if (hub != null) hub.accept(true);
        if (hub != null && hub.carrier == steam.carrier()) {
            steam.host();
            log("hosting on Steam (a lobby is being made) and on port " + PORT);
        } else if (hub != null) {
            log("hosting " + hub.carrier.name() + " and on port " + PORT);
        }
        try {
            server = new ServerSocket(PORT);
        } catch (IOException problem) {
            tell("Could not host on port " + PORT + ": " + problem.getMessage() + (hub != null ? "" : " (and Steam is not running)"));
            return;
        }
        if (hub == null) tell("Steam is not running: friends can join only by address (port " + PORT + ")");
        final ServerSocket listening = server;
        Thread accepter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (!listening.isClosed()) {
                        arrived.add(new SocketLink(listening.accept()));
                    }
                } catch (IOException closed) {
                    // Hosting was stopped.
                }
            }
        }, "Delver Multiplayer host");
        accepter.setDaemon(true);
        accepter.start();
    }

    boolean listening() {
        return (server != null && !server.isClosed()) || packetsAccepting();
    }

    /** Connects to a host; Session says who this is once connected. */
    void connect(final String address) {
        leave();
        tell("Joining " + address);
        Thread connecter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    int colon = address.lastIndexOf(':');
                    String name = colon < 0 ? address : address.substring(0, colon);
                    int port = colon < 0 ? PORT : Integer.parseInt(address.substring(colon + 1));
                    Socket socket = new Socket();
                    socket.connect(new InetSocketAddress(name, port), 5000);
                    arriveAlone(new SocketLink(socket));
                } catch (Throwable problem) {
                    session.connectFailed("Could not join " + address + ": " + problem.getMessage());
                }
            }
        }, "Delver Multiplayer join");
        connecter.setDaemon(true);
        connecter.start();
    }

    void leave() {
        if (server != null) {
            try {
                server.close();
            } catch (IOException alreadyClosed) {
                // nothing to do
            }
            server = null;
        }
        hosting = false;
        if (link != null) link.close();
        link = null;
        for (Peer peer : peers) {
            if (peer.link != null) peer.link.close();
        }
        for (Link unused = arrived.poll(); unused != null; unused = arrived.poll()) unused.close();
        if (packets != null) packets.closeAll();
        steam.leave();
        mail.clear();
        clearPeers();
        shared = null;
        sharedId = 0;
        levelToAll = false;
        mySlot = 0;
        rosterDirty = false;
        for (Feature feature : features) feature.stopped();
    }

    /** Every Peer gone at once (the session ended): their stand-ins are taken away; no Feature.left for each. */
    private void clearPeers() {
        for (Peer peer : peers) removeStandIn(peer);
        peers.clear();
        peersView = Collections.emptyList();
    }

    private void peersChanged() {
        Collections.sort(peers, BY_SLOT);
        peersView = Collections.unmodifiableList(new ArrayList<Peer>(peers));
    }

    private static final Comparator<Peer> BY_SLOT = new Comparator<Peer>() {
        @Override
        public int compare(Peer a, Peer b) {
            return a.slot - b.slot;
        }
    };

    /** Host: the lowest slot no player has (1 and up), or -1 when the party is full (Session.partySize). */
    int freeSlot() {
        if (partyFull()) return -1;
        for (int slot = 1; slot < 256; slot++) {
            if (peer(slot) == null) return slot;
        }
        return -1;
    }

    /** Host: whether no one else can join (as many players in the session as the host chose: Session.partySize). */
    boolean partyFull() {
        return peers.size() + 1 >= Session.partySize();
    }

    /**
     * Host, Session: the player on this connection is welcomed into the session, in this slot (from freeSlot,
     * already told them in WELCOME). The level goes to them alone at the next chance, and everyone gets the
     * new roster.
     */
    Peer addPeer(Link newcomer, int slot, String id, String name, String figure) {
        String shown = Figure.known(figure);
        Peer peer = new Peer(this, slot, newcomer, id, Identity.cleanName(name), shown == null ? Figure.DEFAULT : shown);
        peer.levelOwed = true;
        peers.add(peer);
        peersChanged();
        forgetPassed();
        log(peer + " is in the session; their connection is " + newcomer.carrierName());
        newcomer.send(Link.FIGURE, myFigure().getBytes(Characters.UTF8));
        log("figure: told " + peer + " this player is the " + myFigure());
        rosterDirty = true;
        steam.partyFull(partyFull());
        for (Feature feature : features) feature.joined(peer);
        return peer;
    }

    /** Host: this player is gone (their connection closed, or Session sent them away); the others play on. */
    void dropPeer(Peer peer, String why) {
        if (!hosting || !peers.remove(peer)) return;
        peersChanged();
        peer.link.close();
        for (int i = mail.size - 1; i >= 0; i--) {
            if (mail.get(i).from == peer) mail.removeIndex(i);
        }
        removeStandIn(peer);
        // Before the features forget them: whether they carried the orb, and where they stood.
        boolean carried = stairs.carriesOrb(peer), there = peer.here();
        float x = peer.x(), y = peer.y(), z = peer.z();
        for (Feature feature : features) feature.left(peer);
        session.peerLeft(peer, why);
        stairs.orbStays(playing(), peer, carried, there, x, y, z);
        tell(why != null ? peer.name() + " is gone: " + why : peer.name() + " left");
        rosterDirty = true;
        if (peers.isEmpty()) {
            for (Feature feature : features) feature.stopped();
            // They have forgotten the level: whoever comes next is sent it as a new one, so that every feature starts over.
            levelToAll = true;
        }
        steam.partyFull(partyFull());
    }

    /** Host: the player Session knows by this identity, if they are in the session now. */
    Peer peerById(String id) {
        if (id == null) return null;
        for (Peer peer : peers) {
            if (id.equals(peer.id)) return peer;
        }
        return null;
    }

    /**
     * Joiner, Session: the host has welcomed this game, which is player number slot. The connection is the
     * host's; the other players come with the host's roster.
     */
    void adoptHost(Link newcomer, String hostName, int slot) {
        if (link != null && link != newcomer) {
            link.close();
            clearPeers();
            for (Feature feature : features) feature.stopped();
        }
        link = newcomer;
        mySlot = slot;
        mail.clear();
        clearPeers();
        places.clear();
        Peer host = new Peer(this, 0, newcomer, null, Identity.cleanName(hostName), Figure.DEFAULT);
        peers.add(host);
        peersChanged();
        log("the host's connection is " + newcomer.carrierName() + "; this game is player " + slot);
        sendFigure();
        shared = null;
        sharedId = 0;
        for (Feature feature : features) feature.joined(host);
    }

    boolean connected() {
        if (hosting) return !peers.isEmpty();
        return link != null && link.open();
    }

    /** Closes every connection once what is queued has gone (at most this long each). */
    void finishLink(long millis) {
        if (link != null) link.finish(millis);
        for (Peer peer : new ArrayList<Peer>(peers)) {
            if (peer.link != null && peer.link != link) peer.link.finish(millis);
        }
    }

    /** Whether this level is the one the session shares. */
    boolean isShared(Level level) {
        return level != null && level == shared && sharedId != 0;
    }

    /** The host's number for the shared level, 0 when this game is in none (see Peer.here). */
    int sharedLevelId() {
        return sharedId;
    }

    /** The game is closing: the session gets its last word in (and the host's run is saved). */
    private void watchClosing() {
        if (Gdx.app == null) return;
        closingWatched = true;
        Gdx.app.addLifecycleListener(new com.badlogic.gdx.LifecycleListener() {
            @Override
            public void pause() {
            }

            @Override
            public void resume() {
            }

            @Override
            public void dispose() {
                closingDown = true;
                try {
                    session.closing();
                } catch (Throwable problem) {
                    problem.printStackTrace();
                }
            }
        });
    }

    /** Takes up everything that has arrived on every connection: some at once, the rest into the mail. */
    private void receive() {
        if (hosting) {
            for (Peer peer : peersView) {
                for (Link.Message message = peer.link.poll(); message != null; message = peer.link.poll()) {
                    if (!peers.contains(peer)) break;
                    try {
                        fromJoiner(peer, message.type, message.body);
                    } catch (Throwable unreadable) {
                        badMessage(peer, message.type, message.body.length, unreadable);
                    }
                }
            }
        } else if (link != null) {
            Peer host = peer(0);
            for (Link.Message message = link.poll(); message != null && link != null; message = link.poll()) {
                try {
                    fromHost(host, message.type, message.body);
                } catch (Throwable unreadable) {
                    if (host != null) badMessage(host, message.type, message.body.length, unreadable);
                }
            }
        }
    }

    /** Host: a message from a joiner's game. What it says of its own player goes on to the other joiners too. */
    private void fromJoiner(Peer from, byte type, byte[] body) throws IOException {
        if (Link.isSession(type)) {
            session.received(new Link.Message(type, body), from);
            return;
        }
        switch (type) {
            case Link.POSITION:
                position(from, body);
                return;
            case Link.PLACES:
                // Their game missed one: they are told where everyone is afresh.
                from.placesTold = new Shorthand.Said();
                return;
            case Link.PING:
                meter.asked(from, body);
                return;
            case Link.PONG:
                meter.answered(from, body);
                return;
            case Link.FIGURE:
                figureSaid(from, new String(body, Characters.UTF8));
                rosterDirty = true;
                return;
            case Link.TO: {
                if (body.length < 2) throw new IOException("a message for another player, cut short");
                int slot = body[0] & 0xff;
                byte inner = body[1];
                byte[] rest = java.util.Arrays.copyOfRange(body, 2, body.length);
                if (!Link.direct(inner) || !Link.passable(inner, rest.length)) {
                    throw new IOException("a message of type " + inner + " (" + rest.length + " bytes) for player " + slot + ", which is not passed on");
                }
                if (slot == 0) {
                    mail.add(new Mail(from, inner, rest));
                    return;
                }
                Peer target = peer(slot);
                if (target != null && target != from) target.link.send(Link.FROM, wrapped(from.slot, inner, rest));
                return;
            }
            case Link.LEVEL:
            case Link.FLOORS:
                return;   // never a joiner's to send
            case Link.ROSTER:
            case Link.FROM:
                throw new IOException("a joiner sent the host's own message type " + type);
            default:
                mail.add(new Mail(from, type, body));
                // What is in flight goes on once it is known who can see it (Flight).
                if (Link.relayed(type) && !(type >= Link.FLY_SPAWN && type <= Link.FLY_FLAMES)) relay(from, type, body);
        }
    }

    /** What PLACES says of a player (Shorthand): where they are, their turn in 1024ths of one, what they are doing, and the level they are in. */
    private static final int X = 0, Y = 1, ROT = 2, DOING = 3, Z = 4, LEVEL = 5, FIELDS = 6;
    private static final float ROTS = (float) (1024.0 / (2.0 * Math.PI));
    /** Joiner: what the host has said of where the players are. */
    private final Shorthand.Heard places = new Shorthand.Heard(FIELDS);
    /** Host: this player's own place is due to go to the joiners. */
    private boolean myPlaceDue;

    private static int[] place(int level, float x, float y, float z, float rot, boolean winding, int attacks) {
        int[] now = new int[FIELDS];
        now[X] = Shorthand.place(x);
        now[Y] = Shorthand.place(y);
        now[Z] = Shorthand.place(z);
        now[ROT] = Math.round(rot * ROTS);
        now[DOING] = attacks << 1 | (winding ? 1 : 0);
        now[LEVEL] = level;
        return now;
    }

    /**
     * Host, every frame: where the players are, to each joiner, in one message. The host's own place twenty times a second.
     * Of the others whose word has come since the last frame (twenty a second from each): all of them to who is near them, one
     * in three to who sees them in the distance, and two a second to who is further off (the map, and who is in the level).
     * Every one while either of the two is coming into a level or has just changed it.
     *
     * @param me this player, or null when this game is in no level
     */
    private void sendPlaces(Player me) {
        int[] mine = null;
        if (myPlaceDue && me != null) {
            boolean armed = me.GetHeldItem() instanceof Weapon && !me.isDead;
            mine = place(Game.instance.level == shared ? sharedId : 0, me.x, me.y, me.z, me.rot, armed && me.attackCharge > 0f, myAttacks);
        }
        myPlaceDue = false;
        for (Peer to : peersView) {
            Shorthand.Said told = to.placesTold;
            told.begin(0, false);
            if (mine != null) told.tell(0, mine);
            for (Peer from : peersView) {
                if (from == to || from.placeNews == null) continue;
                if (!from.levelNews && to.here()) {
                    int how = from.here() ? sight.how(to, from.x, from.y, from.z, sight.floor(from.x, from.y)) : Sight.FAR;
                    int one = how == Sight.CLOSE ? 1 : how == Sight.DISTANT ? 3 : 10;
                    if ((from.placesSaid + to.slot) % one != 0) continue;
                }
                told.tell(from.slot, from.placeNews);
            }
            if (told.things() > 0) to.link.send(Link.PLACES, told.done());
        }
        for (Peer from : peersView) {
            from.placeNews = null;
            from.levelNews = false;
        }
    }

    /** Joiner: where the other players are, the host's own included. */
    private void placesSaid(byte[] body) {
        boolean taken = places.read(ByteBuffer.wrap(body), 0);
        if (places.lost()) {
            log("a message on where the players are was missed; asked the host to say it all afresh");
            link.send(Link.PLACES, new byte[0]);
        }
        if (!taken) return;
        for (int i = 0; i < places.count; i++) {
            Peer peer = places.numbers[i] == mySlot ? null : peer(places.numbers[i]);
            // Someone the host's roster has not named yet: where they are comes again.
            if (peer == null || peer.muted) continue;
            int[] now = places.records[i];
            placed(peer, now[LEVEL], Shorthand.place(now[X]), Shorthand.place(now[Y]), Shorthand.place(now[Z]), now[ROT] / ROTS, (now[DOING] & 1) != 0, now[DOING] >> 1 & 0xff);
        }
    }

    /** Host: passes a joiner's message on to one other joiner, if it is of a type passed on and not too large. */
    void passOn(Peer from, Peer to, byte type, byte[] body) {
        if (hosting && to != from && peers.contains(to) && Link.passable(type, body.length)) to.link.send(Link.FROM, wrapped(from.slot, type, body));
    }

    /** Host: passes a joiner's message on to every other joiner, if it is of a type passed on and not too large. */
    private void relay(Peer from, byte type, byte[] body) {
        if (peers.size() < 2 || !Link.passable(type, body.length) || !news(from, type, body)) return;
        byte[] message = null;
        for (Peer peer : peersView) {
            if (peer == from) continue;
            if (message == null) message = wrapped(from.slot, type, body);
            peer.link.send(Link.FROM, message);
        }
    }

    /** How long the same READY or DOWNED of a player is not passed on again, in ms. */
    private static final long PASS_AGAIN = 5000L;

    /**
     * Host: whether this is worth passing on. Each game says its READY and DOWNED once a second whatever happens; with a big
     * party most of what the host passed on was those, the same as before.
     */
    private static boolean news(Peer from, byte type, byte[] body) {
        if (type != Link.READY && type != Link.DOWNED) return true;
        int which = type == Link.READY ? 0 : 1;
        long now = System.currentTimeMillis();
        if (java.util.Arrays.equals(from.passed[which], body) && now - from.passedAt[which] < PASS_AGAIN) return false;
        from.passed[which] = body;
        from.passedAt[which] = now;
        return true;
    }

    /** Host: someone came, or a level goes out: everyone's next READY and DOWNED is passed on, the same as before or not. */
    private void forgetPassed() {
        for (Peer peer : peers) peer.passed[0] = peer.passed[1] = null;
    }

    /** A FROM or TO body: a slot, a type, then the message's own body. */
    private static byte[] wrapped(int slot, byte type, byte[] body) {
        byte[] out = new byte[body.length + 2];
        out[0] = (byte) slot;
        out[1] = type;
        System.arraycopy(body, 0, out, 2, body.length);
        return out;
    }

    /** Joiner: a message from the host's game, or another player's passed on (Link.FROM). */
    private void fromHost(Peer host, byte type, byte[] body) throws IOException {
        if (host == null) return;
        if (Link.isSession(type)) {
            session.received(new Link.Message(type, body), host);
            return;
        }
        switch (type) {
            case Link.PLACES:
                placesSaid(body);
                return;
            case Link.PING:
                meter.asked(host, body);
                return;
            case Link.PONG:
                meter.answered(host, body);
                return;
            case Link.FIGURE:
                figureSaid(host, new String(body, Characters.UTF8));
                return;
            case Link.ROSTER:
                rosterSaid(body);
                return;
            case Link.FROM: {
                if (body.length < 2) throw new IOException("a passed-on message cut short");
                int slot = body[0] & 0xff;
                byte inner = body[1];
                byte[] rest = java.util.Arrays.copyOfRange(body, 2, body.length);
                Peer from = slot == 0 || slot == mySlot ? null : peer(slot);
                // Only what a player's game says of its own player, or sends one player, ever comes from them.
                if (from == null || from.muted || !Link.passable(inner, rest.length)) return;
                try {
                    mail.add(new Mail(from, inner, rest));
                } catch (Throwable unreadable) {
                    badMessage(from, inner, rest.length, unreadable);
                }
                return;
            }
            case Link.TO:
                return;
            default:
                mail.add(new Mail(host, type, body));
        }
    }

    /** Host: where a joiner is and what they are doing, as their game says it (Link.POSITION). */
    private void position(Peer peer, byte[] message) {
        ByteBuffer body = ByteBuffer.wrap(message);
        int was = peer.level, level = body.getInt();
        float x = body.getFloat(), y = body.getFloat(), z = body.getFloat(), rot = body.getFloat();
        boolean winding = (body.get() & 1) != 0;
        int attacks = body.get() & 0xff;
        placed(peer, level, x, y, z, rot, winding, attacks);
        peer.placeNews = place(level, x, y, z, rot, winding, attacks);
        peer.placesSaid++;
        peer.levelNews |= level != was;
    }

    /** A player is here now. */
    private void placed(Peer peer, int level, float x, float y, float z, float rot, boolean winding, int attacks) {
        if (Math.abs(x - peer.x) + Math.abs(y - peer.y) > 0.004f) peer.still = 0f;
        peer.level = level;
        peer.moved = true;
        peer.x = x;
        peer.y = y;
        peer.z = z;
        peer.rot = rot;
        peer.winding = winding;
        peer.attacks = attacks;
        peer.known = true;
        meter.position(peer);
    }

    /** Host: a joiner's connection that has closed is that player gone. Joiner: the host's is the session over. */
    private void checkLinks() {
        if (hosting) {
            for (Peer peer : peersView) {
                if (!peer.link.open()) dropPeer(peer, peer.link.why());
            }
        } else if (link != null && !link.open()) {
            Link lost = link;
            link = null;
            mail.clear();
            clearPeers();
            for (Feature feature : features) feature.stopped();
            session.linkLost(lost.why());
        }
    }

    // The roster: who is in the session

    /** Host: tells every joiner who is in the session (slot, name, figure for each; never an id). */
    private void sendRoster() {
        rosterDirty = false;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            StringBuilder said = new StringBuilder("player 0 (" + Identity.name() + ", " + myFigure() + ")");
            out.writeByte(peers.size() + 1);
            out.writeByte(0);
            out.writeUTF(Identity.name());
            out.writeUTF(myFigure());
            for (Peer peer : peersView) {
                out.writeByte(peer.slot);
                out.writeUTF(peer.name());
                out.writeUTF(peer.figure);
                said.append(", player ").append(peer.slot).append(" (").append(peer.name()).append(", ").append(peer.figure).append(')');
            }
            byte[] roster = bytes.toByteArray();
            for (Peer peer : peersView) peer.link.send(Link.ROSTER, roster);
            log("roster sent: " + said);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Joiner: the host said who is in the session. The other players are made, kept or let go to match. */
    private void rosterSaid(byte[] body) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        int count = in.readUnsignedByte();
        java.util.Map<Integer, String[]> said = new java.util.LinkedHashMap<Integer, String[]>();
        for (int i = 0; i < count; i++) {
            int slot = in.readUnsignedByte();
            String name = Identity.cleanName(in.readUTF());
            String figure = Figure.known(in.readUTF());
            said.put(slot, new String[] {name, figure == null ? Figure.DEFAULT : figure});
        }
        List<Peer> came = new ArrayList<Peer>(), went = new ArrayList<Peer>();
        for (Peer peer : peers) {
            if (!peer.isHost() && !said.containsKey(peer.slot)) went.add(peer);
        }
        for (java.util.Map.Entry<Integer, String[]> entry : said.entrySet()) {
            int slot = entry.getKey();
            if (slot == mySlot) continue;
            Peer peer = peer(slot);
            if (peer == null) {
                if (slot == 0) continue;   // the host is made on welcome
                peer = new Peer(this, slot, null, null, entry.getValue()[0], entry.getValue()[1]);
                peers.add(peer);
                came.add(peer);
            } else {
                if (!entry.getValue()[0].isEmpty()) peer.name = entry.getValue()[0];
                if (!peer.figure.equals(entry.getValue()[1])) {
                    peer.figure = entry.getValue()[1];
                    log("figure: " + peer + " is now drawn as the " + peer.figure);
                }
            }
        }
        peers.removeAll(went);
        peersChanged();
        StringBuilder text = new StringBuilder();
        for (java.util.Map.Entry<Integer, String[]> entry : said.entrySet()) {
            text.append(text.length() == 0 ? "" : ", ").append("player ").append(entry.getKey()).append(" (").append(entry.getValue()[0]).append(", ")
                    .append(entry.getValue()[1]).append(entry.getKey() == mySlot ? ", this game" : "").append(')');
        }
        log("roster: " + text);
        for (Peer peer : went) {
            for (int i = mail.size - 1; i >= 0; i--) {
                if (mail.get(i).from == peer) mail.removeIndex(i);
            }
            removeStandIn(peer);
            log(peer + " left the session");
            for (Feature feature : features) feature.left(peer);
            tell(peer.name() + " left");
        }
        for (Peer peer : came) {
            log(peer + " is in the session, drawn as the " + peer.figure);
            for (Feature feature : features) feature.joined(peer);
            tell(peer.name() + " joined");
        }
    }

    // The level

    /** Host: the level to whoever needs it: everyone when it is new (or asked for again for all), else each player owed it. */
    private void sendLevels(Game game) {
        if (game.level != shared || levelToAll || sharedId == 0) {
            sendLevelToAll(game);
            return;
        }
        byte[] packed = null;
        String floors = null;
        for (Peer peer : peersView) {
            if (!peer.levelOwed) continue;
            peer.levelOwed = false;
            if (floors == null) floors = floorsFor(game);
            if (packed == null) packed = pack(game.level);
            if (packed == null) {
                tell("Could not send this level to " + peer.name());
                continue;
            }
            removeStandIn(peer);
            forgetPassed();
            if (!floors.isEmpty()) peer.link.send(Link.FLOORS, floors.getBytes(Characters.UTF8));
            peer.link.send(Link.LEVEL, levelMessage(game, packed));
            log("sent level " + sharedId + " (" + game.level.levelName + ", " + packed.length / 1024 + " KB" + (floors.isEmpty() ? "" : ", a level of floors") + ") to " + peer + " alone");
            for (Feature feature : features) feature.levelSentTo(game, peer);
        }
    }

    private void sendLevelToAll(Game game) {
        levelToAll = false;
        shared = game.level;
        String floors = floorsFor(game);
        for (Peer peer : peersView) {
            peer.levelOwed = false;
            removeStandIn(peer);
        }
        forgetPassed();
        byte[] level = pack(game.level);
        if (level == null) {
            sharedId = 0;
            tell("Could not send this level to the other players");
            return;
        }
        sharedId = ++levelsSent;
        byte[] message = levelMessage(game, level);
        byte[] layout = floors.isEmpty() ? null : floors.getBytes(Characters.UTF8);
        for (Peer peer : peersView) {
            if (layout != null) peer.link.send(Link.FLOORS, layout);
            peer.link.send(Link.LEVEL, message);
        }
        log("sent level " + sharedId + " (" + game.level.levelName + ", " + level.length / 1024 + " KB" + (layout == null ? "" : ", a level of floors, its layout "
                + layout.length + " bytes") + ")" + (peers.size() > 1 ? " to all " + peers.size() + " joiners" : ""));
        for (Feature feature : features) feature.levelShared(game);
    }

    /**
     * Host: the layout of the level about to be sent, if Custom Game made it one of floors ("" for any other level). The
     * game's copying is made quick again first: a big level saved or sent leaves it slow.
     */
    private static String floorsFor(Game game) {
        String layout = Floors.layout(game.level);
        if (layout == null) return "";
        Floors.quickCopies();
        return layout;
    }


    /**
     * In a level of floors (Custom Game), each frame: the other players' name tags (the only writing it draws on other
     * floors), and on the host, every other player as the chase sees them (where, down or not, carrying the orb).
     */
    private void floorsFrame(Game game) {
        int tags = 0;
        for (Peer peer : peersView) if (peer.tag.tag() != null) tags++;
        if (tagsGiven.length != tags) tagsGiven = new Entity[tags];
        int i = 0;
        for (Peer peer : peersView) if (peer.tag.tag() != null) tagsGiven[i++] = peer.tag.tag();
        Floors.nameTags(tagsGiven);
        if (!hosting) return;
        java.util.List<Player> at = new ArrayList<Player>();
        java.util.List<Boolean> down = new ArrayList<Boolean>(), carries = new ArrayList<Boolean>();
        for (Peer peer : peersView) {
            Player stand = peer.here() ? monsters.remote(peer) : null;
            if (stand == null) continue;
            at.add(stand);
            down.add(downed.down(peer));
            carries.add(stairs.carriesOrb(peer));
        }
        boolean[] d = new boolean[at.size()], c = new boolean[at.size()];
        for (int k = 0; k < d.length; k++) {
            d[k] = down.get(k);
            c[k] = carries.get(k);
        }
        Floors.others(at.toArray(new Player[0]), d, c);
    }

    /** A LEVEL message: the level's number, the host's level number and where the host stands, then the level. */
    private byte[] levelMessage(Game game, byte[] level) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(level.length + 32);
            DataOutputStream out = new DataOutputStream(bytes);
            Player player = game.player;
            out.writeInt(sharedId);
            out.writeInt(player.levelNum);
            out.writeFloat(player.x);
            out.writeFloat(player.y);
            out.writeFloat(player.z);
            out.writeFloat(player.rot);
            out.write(level);
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * The level as the game would save it: without what a save leaves out (particles and the like, which
     * includes the other player's stand-in), and with each tile's materials where a load looks for them.
     */
    private static byte[] pack(Level level) {
        Array<Entity> entities = level.entities, loose = level.non_collidable_entities, fixed = level.static_entities;
        try {
            level.entities = kept(entities);
            level.non_collidable_entities = kept(loose);
            level.static_entities = kept(fixed);
            if (level.tileMaterials != null && level.tileMaterials.length == level.tiles.length) {
                for (int i = 0; i < level.tiles.length; i++) {
                    level.tileMaterials[i] = level.tiles[i] == null ? null : level.tiles[i].materials;
                }
            }
            return KryoSerializer.toBytes(level);
        } finally {
            level.entities = entities;
            level.non_collidable_entities = loose;
            level.static_entities = fixed;
        }
    }

    private static Array<Entity> kept(Array<Entity> all) {
        if (all == null) return null;
        Array<Entity> kept = new Array<Entity>(all.size);
        for (Entity entity : all) {
            if (entity.persists && entity.isActive) kept.add(entity);
        }
        return kept;
    }

    /** Swaps this game's level for the host's, the way the game itself changes level. */
    private void takeLevel(Game game, byte[] body) {
        String floors = floorsText;
        floorsText = null;
        if (floors != null && !Floors.known()) {
            // The mod check makes this all but impossible (Custom Game changes the game, so both have it or neither).
            log("the host's level is one of floors, and Custom Game is not here to play it");
            tell("The host is playing a Custom Game level: you need the Custom Game mod to join it");
            return;
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
            int id = in.readInt();
            int levelNum = in.readInt();
            float x = in.readFloat(), y = in.readFloat(), z = in.readFloat(), rot = in.readFloat();
            byte[] bytes = new byte[in.available()];
            in.readFully(bytes);
            Level level;
            try {
                // Through SafeLoad's gate, and only in the current format (the game would also try the old one).
                level = SafeLoad.level(bytes);
            } catch (Throwable refused) {
                String what = SafeLoad.lastRefused();
                log("could not read the host's level: " + refused);
                tell(what != null ? "Could not load the host's level: it held " + what + ", which this game does not take from another"
                        : "Could not load the host's level: it could not be read");
                return;
            }
            if (level == null) throw new IOException("the level could not be read");

            for (Peer peer : peersView) removeStandIn(peer);
            Level old = game.level;
            if (game.getSaveSlot() != CoopSave.SCRATCH_SLOT) throw new IOException("not the co-op game (slot " + game.getSaveSlot() + ")");
            try {
                old.preSaveCleanup();   // stops its sounds and lights, as leaving a level does
            } catch (Throwable untidy) {
                log("the old level did not close cleanly: " + untidy);
            }
            GameManager.renderer.freeLoadedLevel();
            Player player = game.player;
            game.level = level;
            setLevelNum(game, levelNum);
            player.levelNum = levelNum;
            level.setPlayer(player);
            // A level of floors is made one again before it is set going (its paths are set up quickly then).
            if (floors != null && !Floors.take(level, floors)) throw new IOException("its floors could not be read");
            level.init(Level.Source.LEVEL_LOAD);
            // The level's music and ambient sound, as the game's own change of level starts them.
            try {
                level.initAudio();
            } catch (Throwable quiet) {
                log("the host's level's music did not start: " + quiet);
            }
            player.x = x;
            player.y = y;
            player.z = z;
            player.rot = rot;
            player.xa = 0f;
            player.ya = 0f;
            player.ignoreStairs = true;
            level.rendererDirty = true;
            GameScreen.resetDelta = true;

            shared = level;
            sharedId = id;
            session.placeJoiner(game);
            if (dev != null) dev.levelTaken(game, x, y);
            for (Feature feature : features) feature.levelShared(game);
            tell("You are in the host's level");
            log("took level " + id + " (" + level.levelName + ", " + bytes.length / 1024 + " KB" + (floors != null ? ", a level of floors" : "") + "); music " + (com.interrupt.dungeoneer.Audio.music != null && com.interrupt.dungeoneer.Audio.music.isPlaying() ? "playing (" + level.music + ")" : "not playing (" + level.music + ")"));
        } catch (Throwable problem) {
            problem.printStackTrace();
            tell("Could not load the host's level: " + problem);
        }
    }

    /** The game keeps its level number to itself; saves and the stairs go by it. */
    private static void setLevelNum(Game game, int levelNum) throws Exception {
        java.lang.reflect.Field field = Game.class.getDeclaredField("levelNum");
        field.setAccessible(true);
        field.setInt(game, levelNum);
    }

    private void sendPosition(Game game) {
        Player player = game.player;
        // Seen every frame, so that no attack falls between two positions: the weapon's attack animation
        // playing with the charge spent is a swing, a shot or a cast under way.
        boolean armed = player.GetHeldItem() instanceof Weapon && !player.isDead;
        boolean swinging = armed && player.attackCharge <= 0f && player.handAnimation != null && player.handAnimation.playing;
        if (swinging && !wasSwinging) myAttacks = (myAttacks + 1) & 0xff;
        wasSwinging = swinging;
        sendClock += Gdx.graphics.getDeltaTime();
        if (sendClock < SEND_EVERY) return;
        sendClock = 0f;
        if (hosting) {
            myPlaceDue = true;
            return;
        }
        ByteBuffer body = ByteBuffer.allocate(22);
        body.putInt(game.level == shared ? sharedId : 0);
        body.putFloat(player.x).putFloat(player.y).putFloat(player.z).putFloat(player.rot);
        body.put((byte) (armed && player.attackCharge > 0f ? 1 : 0)).put((byte) myAttacks);
        send(Link.POSITION, body.array());
    }

    /** A player's stand-in in this game's level while they are here; taken away when they are not. */
    private void showStandIn(Game game, Peer peer, boolean here) {
        if (!here) {
            removeStandIn(peer);
            return;
        }
        Figure figure = peer.look;
        boolean fresh = peer.standIn == null;
        boolean changed = figure.use(peer.figure);
        if (fresh) {
            figure.fresh();
            Sprite standIn = new Sprite(peer.x, peer.y, peer.z, figure.idle());
            standIn.id = "delvermp-player";
            standIn.setSpriteAtlas(figure.atlas());
            standIn.persists = false;   // never written to a save or sent with a level
            standIn.isSolid = false;
            standIn.fullbrite = true;
            standIn.color = Color.WHITE;
            peer.standIn = standIn;
            log("the other player is in view of this level at " + peer.x + ", " + peer.y + ", drawn as the " + figure.name() + " (" + peer + ")");
        } else if (changed) {
            // Their new figure at once: its sheet (Backs turns it to the back sheet's when they look away) and its frames.
            peer.standIn.setSpriteAtlas(figure.atlas());
            log("figure: the other player's stand-in now shows the " + figure.name() + " (" + figure.atlas() + "; " + peer + ")");
        }
        Sprite standIn = peer.standIn;
        // A save takes it out of the level (it does not persist); it goes back the next frame.
        Array<Entity> loose = game.level.non_collidable_entities;
        if (!loose.contains(standIn, true)) loose.add(standIn);
        if (Floors.on(game.level)) {
            // On another floor now (Custom Game): from the same spot on that floor, so the stand-in is seen to walk on
            // rather than leap across the map.
            float[] by = Floors.shift(game.level, peer.fromX, peer.fromY, peer.x, peer.y);
            if (by[0] != 0f || by[1] != 0f) {
                peer.fromX += by[0];
                peer.fromY += by[1];
                standIn.x += by[0];
                standIn.y += by[1];
            }
        }
        // At an even pace from where it is to where they are, over the time between two of their positions (they come
        // about twenty times a second, not quite evenly); a jump (stairs, a teleport) is not walked.
        float passed = Gdx.graphics.getDeltaTime();
        peer.sinceMove += passed;
        if (peer.moved) {
            peer.moved = false;
            peer.fromX = standIn.x;
            peer.fromY = standIn.y;
            peer.fromZ = standIn.z;
            if (peer.sinceMove < 0.25f) peer.step += (peer.sinceMove - peer.step) * 0.1f;
            peer.sinceMove = passed;
        }
        float dx = peer.x - peer.fromX, dy = peer.y - peer.fromY;
        float gone = fresh || dx * dx + dy * dy > 9f ? 1f : Math.min(1f, peer.sinceMove / Math.max(0.03f, peer.step * 1.15f));
        standIn.x = peer.fromX + dx * gone;
        standIn.y = peer.fromY + dy * gone;
        standIn.z = peer.fromZ + (peer.z - peer.fromZ) * gone;
        // Standing, walking, attacking or lying, with the game's own frames for it.
        float delta = Gdx.graphics.getDeltaTime();
        peer.still += delta;
        standIn.tex = figure.frame(Math.min(delta, 0.083f) * 60f, peer.still < Math.max(0.2f, peer.step * 1.6f), peer.winding, peer.attacks, downed.knocked(peer));
        standIn.updateDrawable();
    }

    private void removeStandIn(Peer peer) {
        peer.tag.removeFrom(shared);
        peer.tag.remove();
        Sprite standIn = peer.standIn;
        if (standIn == null) return;
        Game game = Game.instance;
        if (game != null && game.level != null && game.level.non_collidable_entities != null) {
            game.level.non_collidable_entities.removeValue(standIn, true);
        }
        if (shared != null && shared.non_collidable_entities != null) {
            shared.non_collidable_entities.removeValue(standIn, true);
        }
        peer.standIn = null;
    }

    // Figures and names

    /** This player's figure, as kept in the settings (the thief if none, or one this version does not offer). */
    static String myFigure() {
        String kept = Figure.known(Settings.get(Settings.FIGURE, Figure.DEFAULT));
        return kept == null ? Figure.DEFAULT : kept;
    }

    /**
     * This player's figure from now on: kept in the settings and told to the other games, which draw this player
     * with it. A name that is not one of Figure.NAMES changes nothing. Says whether the name was taken.
     */
    boolean chooseFigure(String name) {
        String chosen = Figure.known(name);
        if (chosen == null) {
            log("figure: \"" + name + "\" is not one of " + java.util.Arrays.toString(Figure.NAMES) + "; still the " + myFigure());
            return false;
        }
        boolean news = !chosen.equals(myFigure());
        Settings.set(Settings.FIGURE, chosen);
        if (news) {
            log("figure: this player is now drawn as the " + chosen + " in the other game");
            sendFigure();
        }
        return true;
    }

    /** The F7 key: the next figure, said on screen. */
    void nextFigure() {
        String next = Figure.next(myFigure());
        chooseFigure(next);
        MenuLine.show("The other players see you as: " + Figure.label(next) + " (" + Figure.place(next) + " of " + Figure.NAMES.length + ", F7 for the next)", 3f);
    }

    /** Tells the other games which figure this player chose (the host: every joiner, and the roster again). */
    private void sendFigure() {
        if (!connected()) return;
        send(Link.FIGURE, myFigure().getBytes(Characters.UTF8));
        if (hosting) rosterDirty = true;
        log("figure: told the other game this player is the " + myFigure());
    }

    /** A player's game said which figure they chose; shown from the next frame on. */
    private void figureSaid(Peer peer, String name) {
        String chosen = Figure.known(name);
        log("figure: the other player chose the " + (chosen != null ? chosen : "\"" + name + "\", which this game does not offer, so the thief") + " (" + peer + ")");
        peer.figure = chosen != null ? chosen : Figure.DEFAULT;
    }

    // The other players

    /** Every other player in the session, ordered by slot (the host first, on a joiner). A list that never changes: a new one is made when someone comes or goes. */
    List<Peer> peers() {
        return peersView;
    }

    /** The player in this slot, or null. */
    Peer peer(int slot) {
        for (Peer peer : peers) {
            if (peer.slot == slot) return peer;
        }
        return null;
    }

    /** This game's own slot (0 on the host). */
    int mySlot() {
        return mySlot;
    }

    /** Joiner: the host's Peer (slot 0). Null on the host and when not joined. */
    Peer hostPeer() {
        return hosting ? null : peer(0);
    }

    /** The first other player (the lowest slot; on a joiner, the host), or null: "the other player" of logs and tests made for two. */
    Peer firstPeer() {
        return peersView.isEmpty() ? null : peersView.get(0);
    }

    // What a Feature may ask of Main.

    boolean hosting() {
        return hosting;
    }

    /** Host: sends this level to every joiner again (it changed in a way they must see, or for everyone's sake). */
    void resendLevel() {
        if (hosting) levelToAll = true;
    }

    /** Host: sends this level to this player again, alone (their game left the level by a way no rule held back). */
    void resendLevel(Peer peer) {
        if (hosting && peer != null && peers.contains(peer)) peer.levelOwed = true;
    }

    /**
     * Sends a message: from a joiner, to the host; from the host, to every joiner. Quietly does nothing when there
     * is no connection.
     */
    void send(byte type, byte[] body) {
        if (hosting) {
            for (Peer peer : peersView) peer.link.send(type, body);
        } else if (link != null) {
            link.send(type, body);
        }
    }

    /**
     * Sends a message to one player. From the host, on their connection. From a joiner, to the host directly, or
     * to another joiner through the host (Link.TO), for the types Link.direct names only.
     */
    void sendTo(Peer peer, byte type, byte[] body) {
        if (peer == null || !peers.contains(peer)) return;
        if (hosting) {
            peer.link.send(type, body);
        } else if (link != null) {
            if (peer.isHost()) {
                link.send(type, body);
            } else if (Link.direct(type) && Link.passable(type, body.length)) {
                link.send(Link.TO, wrapped(peer.slot, type, body));
            } else {
                log("not sent to " + peer + ": a message of type " + type + " goes from one joiner to another only if Link.direct names it");
            }
        }
    }

    /** A line for this player: on the screen, and in the log. */
    void tell(String text) {
        log(text);
        menu.say(text);
        if (Game.instance != null) Game.ShowMessage(text, 4f);
    }

    static void log(String text) {
        System.out.println("[Delver Multiplayer] " + text);
        LogFile.write(text);
    }
}
