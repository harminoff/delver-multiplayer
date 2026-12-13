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
import java.util.concurrent.atomic.AtomicReference;

/**
 * Delver Multiplayer, proof of concept: two games, one level, each player sees the other move.
 *
 * It needs a code mod loader (see the README). One game hosts a co-op run (F9) and one joins it (F10);
 * Session decides which save each game plays and who may join. The host sends the level it is standing
 * in, the same bytes the game writes to a save, and the joiner loads them in place of its own level. From
 * then on each sends where its player is twenty times a second, and shows the other as a sprite. When the
 * host changes level it sends the new one and the joiner follows. Everything else shared is a Feature.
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

    private ServerSocket server;
    private boolean hosting;
    private Link link;
    /** Steam: lobbies, friends, and the P2P carrier, once Steam is up. */
    final Steam steam = new Steam(this);
    /** The links over packets (Steam P2P, or in tests its stand-in); null until one is wanted. */
    private Packets packets;
    /** A connection made on another thread, waiting for the game's thread to take it up. */
    private final AtomicReference<Link> arrived = new AtomicReference<Link>();
    /** Something to tell the player, from another thread. */
    private volatile String notice;

    /** The level both games have, and the number the host gave it; 0 when this game is not in one. */
    private Level shared;
    private int sharedId;
    private int levelsSent;
    private boolean levelOwed;

    /** Where the other player last said they were, and in which shared level. */
    private boolean theirsKnown;
    private int theirLevel;
    private float theirX, theirY, theirZ, theirRot;
    /** What the other player is doing, as their game last said: winding up an attack, and their count of attacks. */
    private boolean theirWinding;
    private int theirAttacks;
    /** Seconds since their position last changed. */
    private float theirStill = 99f;
    /** This player's attacks so far (a count that wraps), and whether one was under way last frame. */
    private int myAttacks;
    private boolean wasSwinging;
    private final Figure figure = new Figure();
    private Sprite standIn;
    /** The figure the other player chose (Link.FIGURE; the thief until their game says), and their name (Session). */
    private String theirFigure = Figure.DEFAULT;
    private String theirName = "";
    /** The other player's name over their stand-in. */
    private final NameTag nameTag = new NameTag();

    final Monsters monsters = new Monsters();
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
    /** Each piece of shared play; see Feature. New ones go on this list, one a line. */
    private final Feature[] features = {
        menus,   // first: the others ask whether a menu stops the game
        monsters,
        mirror,
        new CoopTest(),
        flight,   // after Mirror (its level count) and before Loot (a landed arrow is a drop before Loot sweeps strays)
        loot,
        fixtures,
        echoes,   // after Monsters (which runs the traps) and Fixtures (its numbers)
        stairs,
        downed,   // last: it must see a fall to zero health from anything above before the game's tick does
    };
    /** Messages received, in order, waiting for a level to be in play. */
    private final Array<Link.Message> mail = new Array<Link.Message>();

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
            try {
                frame();
                // What this frame queued goes now rather than a frame later.
                if (packets != null) packets.flush();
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
            }
            Gdx.app.postRunnable(this);
        }
    };

    private void frame() {
        if (!closingWatched) watchClosing();
        if (!modsLogged && Game.modManager != null && Game.modManager.modsFound != null) {
            modsLogged = true;
            log("mods in use: " + Game.modManager.modsFound);
        }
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
        Link newcomer = arrived.getAndSet(null);
        if (newcomer != null) session.arrived(newcomer);
        if (link != null) receive();
        if (link != null && !link.open()) {
            Link lost = link;
            link = null;
            theirsKnown = false;
            theirFigure = Figure.DEFAULT;
            theirName = "";
            mail.clear();
            removeStandIn();
            for (Feature feature : features) feature.stopped();
            if (hosting) {
                tell(lost.why() != null ? "The other player is gone: " + lost.why() : "The other player left");
                steam.partyFull(false);
            }
            session.linkLost(lost.why());
        }

        Game game = playing();
        boolean coop = game != null && session.isSessionGame(game);
        // Only the co-op game is ever shared: the host's run, the joiner's scratch game. Never another.
        if (game == null || link == null || !coop) {
            backs.frame(coop ? game : null, false);
            return;
        }

        if (hosting && (levelOwed || game.level != shared)) sendLevel(game);
        readMail(game);
        if (!hosting && sharedId != 0 && game.level != shared) {
            // Took stairs alone: this game is on its own level until the host next changes level.
            sharedId = 0;
            tell("You left the host's level");
        }
        sendPosition(game);
        boolean together = together(game);
        showStandIn(game, together);
        for (Feature feature : features) feature.frame(game, together);
        backs.frame(game, together);
        // After Downed has said whether the stand-in shows, and after it has been placed.
        nameTag.frame(game, standIn, figure, theirName, downed.otherKnocked());
    }

    /**
     * Deals with what has arrived, in the order it was sent. A message this game cannot read is dropped on its
     * own (it once stayed in the mail and failed again every frame until the mod gave up on everything); many
     * of them close the connection, as a game that keeps sending what cannot be read is broken or hostile.
     */
    private void readMail(Game game) {
        for (int i = 0; i < mail.size; i++) {
            Link.Message message = mail.get(i);
            try {
                if (message.type == Link.LEVEL) {
                    takeLevel(game, message.body);
                    continue;
                }
                ByteBuffer body = ByteBuffer.wrap(message.body);
                for (Feature feature : features) {
                    if (feature.received(message.type, body, game)) break;
                }
            } catch (Throwable unreadable) {
                badMessage(message, unreadable);
                if (link == null) break;
            }
        }
        mail.clear();
    }

    private int badMessages;
    private long badSince;

    /** A message from the other game that could not be dealt with. */
    private void badMessage(Link.Message message, Throwable problem) {
        long now = System.currentTimeMillis();
        if (now - badSince > 60000L) {
            badSince = now;
            badMessages = 0;
        }
        badMessages++;
        if (badMessages <= 3) {
            log("dropped a message of type " + message.type + " (" + message.body.length + " bytes) that could not be read: " + problem);
            if (badMessages == 1) LogFile.problem("a message could not be read", problem);
        }
        if (badMessages >= BAD_MESSAGES && link != null) {
            log("the other game sent " + badMessages + " messages in a minute that could not be read: closing the connection");
            tell("The other game kept sending what this game cannot read: disconnected");
            link.close();
        }
    }

    /** Whether both players are in the same level, each knowing where the other is. */
    private boolean together(Game game) {
        return theirsKnown && sharedId != 0 && theirLevel == sharedId && game.level == shared;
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
                    Link old = Main.this.arrived.getAndSet(newcomer);
                    if (old != null) old.close();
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
            Link old = arrived.getAndSet(packets().connect(StandInCarrier.HOST));
            if (old != null) old.close();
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
        Link old = arrived.getAndSet(hub.connect(peer));
        if (old != null) old.close();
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
                        Link old = arrived.getAndSet(new SocketLink(listening.accept()));
                        if (old != null) old.close();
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
                    arrived.set(new SocketLink(socket));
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
        Link unused = arrived.getAndSet(null);
        if (unused != null) unused.close();
        if (packets != null) packets.closeAll();
        steam.leave();
        mail.clear();
        theirsKnown = false;
        theirFigure = Figure.DEFAULT;
        theirName = "";
        removeStandIn();
        shared = null;
        sharedId = 0;
        for (Feature feature : features) feature.stopped();
    }

    /** Session: this connection is the other player's now (the host has let them in, or let this game in). */
    void adopt(Link newcomer) {
        if (link != null && link != newcomer) {
            link.close();
            removeStandIn();
            for (Feature feature : features) feature.stopped();
        }
        link = newcomer;
        theirsKnown = false;
        theirFigure = Figure.DEFAULT;
        mail.clear();
        levelOwed = hosting;
        if (hosting) steam.partyFull(true);
        log("the other player's connection is " + newcomer.carrierName());
        sendFigure();
        if (!hosting) {
            shared = null;
            sharedId = 0;
        }
    }

    boolean connected() {
        return link != null && link.open();
    }

    /** Closes the connection once what is queued has gone (at most this long). */
    void finishLink(long millis) {
        if (link != null) link.finish(millis);
    }

    /** Whether this level is the one both games share. */
    boolean isShared(Level level) {
        return level != null && level == shared && sharedId != 0;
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

    private void receive() {
        for (Link.Message message = link.poll(); message != null; message = link.poll()) {
            if (Link.isSession(message.type)) {
                session.received(message);
            } else if (message.type == Link.POSITION && message.body.length >= 20) {
                ByteBuffer body = ByteBuffer.wrap(message.body);
                theirLevel = body.getInt();
                float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
                if (Math.abs(x - theirX) + Math.abs(y - theirY) > 0.004f) theirStill = 0f;
                theirX = x;
                theirY = y;
                theirZ = z;
                theirRot = body.getFloat();
                if (body.remaining() >= 2) {
                    theirWinding = (body.get() & 1) != 0;
                    theirAttacks = body.get() & 0xff;
                }
                theirsKnown = true;
            } else if (message.type == Link.FIGURE) {
                theirFigureSaid(new String(message.body, Characters.UTF8));
            } else if (!(hosting && message.type == Link.LEVEL)) {
                mail.add(message);
            }
        }
    }

    private void sendLevel(Game game) {
        levelOwed = false;
        shared = game.level;
        removeStandIn();
        byte[] level = pack(game.level);
        if (level == null) {
            sharedId = 0;
            tell("Could not send this level to the other player");
            return;
        }
        sharedId = ++levelsSent;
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
            link.send(Link.LEVEL, bytes.toByteArray());
            log("sent level " + sharedId + " (" + game.level.levelName + ", " + level.length / 1024 + " KB)");
            for (Feature feature : features) feature.levelShared(game);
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

            removeStandIn();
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
            level.init(Level.Source.LEVEL_LOAD);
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
            if (dev != null) dev.levelTaken(game);
            for (Feature feature : features) feature.levelShared(game);
            tell("You are in the host's level");
            log("took level " + id + " (" + level.levelName + ", " + bytes.length / 1024 + " KB)");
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
        ByteBuffer body = ByteBuffer.allocate(22);
        body.putInt(game.level == shared ? sharedId : 0);
        body.putFloat(player.x).putFloat(player.y).putFloat(player.z).putFloat(player.rot);
        body.put((byte) (armed && player.attackCharge > 0f ? 1 : 0)).put((byte) myAttacks);
        link.send(Link.POSITION, body.array());
    }

    private void showStandIn(Game game, boolean together) {
        if (!together) {
            removeStandIn();
            return;
        }
        boolean fresh = standIn == null;
        boolean changed = figure.use(theirFigure);
        if (fresh) {
            figure.fresh();
            standIn = new Sprite(theirX, theirY, theirZ, figure.idle());
            standIn.id = "delvermp-player";
            standIn.setSpriteAtlas(figure.atlas());
            standIn.persists = false;   // never written to a save or sent with a level
            standIn.isSolid = false;
            standIn.fullbrite = true;
            standIn.color = Color.WHITE;
            log("the other player is in view of this level at " + theirX + ", " + theirY + ", drawn as the " + figure.name());
        } else if (changed) {
            // Their new figure at once: its sheet (Backs turns it to the back sheet's when they look away) and its frames.
            standIn.setSpriteAtlas(figure.atlas());
            log("figure: the other player's stand-in now shows the " + figure.name() + " (" + figure.atlas() + ")");
        }
        // A save takes it out of the level (it does not persist); it goes back the next frame.
        Array<Entity> loose = game.level.non_collidable_entities;
        if (!loose.contains(standIn, true)) loose.add(standIn);
        float dx = theirX - standIn.x, dy = theirY - standIn.y, dz = theirZ - standIn.z;
        // Eased between updates; a jump (stairs, a teleport) is not walked.
        float ease = fresh || dx * dx + dy * dy > 9f ? 1f : Math.min(1f, Gdx.graphics.getDeltaTime() * 15f);
        standIn.x += dx * ease;
        standIn.y += dy * ease;
        standIn.z += dz * ease;
        // Standing, walking, attacking or lying, with the game's own frames for it.
        float delta = Gdx.graphics.getDeltaTime();
        theirStill += delta;
        standIn.tex = figure.frame(Math.min(delta, 0.083f) * 60f, theirStill < 0.2f, theirWinding, theirAttacks, downed.otherKnocked());
        standIn.updateDrawable();
    }

    private void removeStandIn() {
        nameTag.removeFrom(shared);
        nameTag.remove();
        if (standIn == null) return;
        Game game = Game.instance;
        if (game != null && game.level != null && game.level.non_collidable_entities != null) {
            game.level.non_collidable_entities.removeValue(standIn, true);
        }
        if (shared != null && shared.non_collidable_entities != null) {
            shared.non_collidable_entities.removeValue(standIn, true);
        }
        standIn = null;
    }

    // Figures and names

    /** This player's figure, as kept in the settings (the thief if none, or one this version does not offer). */
    static String myFigure() {
        String kept = Figure.known(Settings.get(Settings.FIGURE, Figure.DEFAULT));
        return kept == null ? Figure.DEFAULT : kept;
    }

    /**
     * This player's figure from now on: kept in the settings and told to the other game, which draws this player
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
        MenuLine.show("Your partner sees you as: " + Figure.label(next) + " (" + Figure.place(next) + " of " + Figure.NAMES.length + ", F7 for the next)", 3f);
    }

    /** Tells the other game which figure this player chose. */
    private void sendFigure() {
        if (link == null) return;
        link.send(Link.FIGURE, myFigure().getBytes(Characters.UTF8));
        log("figure: told the other game this player is the " + myFigure());
    }

    /** The other game said which figure its player chose; shown from the next frame on. */
    private void theirFigureSaid(String name) {
        String chosen = Figure.known(name);
        log("figure: the other player chose the " + (chosen != null ? chosen : "\"" + name + "\", which this game does not offer, so the thief"));
        theirFigure = chosen != null ? chosen : Figure.DEFAULT;
    }

    /** Session: the other player's name, for their name tag. */
    void otherName(String name) {
        theirName = Identity.cleanName(name);
    }

    /** For tests: the other player's name tag, or null when it is not shown. */
    com.interrupt.dungeoneer.entities.Text nameTag() {
        return nameTag.tag();
    }

    /** For tests: the figure the other player's stand-in shows. */
    String otherFigure() {
        return figure.name();
    }

    /** For Backs: whether the other player is knocked down. */
    boolean otherDown() {
        return downed.otherKnocked();
    }

    /** For the dev helper: where the stand-in is drawn, or null when the other player is not shown. */
    float[] standInAt() {
        return standIn == null ? null : new float[] {standIn.x, standIn.y, standIn.z};
    }

    // What a Feature may ask of Main.

    boolean hosting() {
        return hosting;
    }

    /** Host: sends this level to the other game again (its game left the level by a way no rule held back). */
    void resendLevel() {
        if (hosting) levelOwed = true;
    }

    /** Sends a message to the other game; quietly does nothing when there is no connection. */
    void send(byte type, byte[] body) {
        if (link != null) link.send(type, body);
    }

    /** Where the other player last said they were. Only meaningful while "together". */
    float otherX() {
        return theirX;
    }

    float otherY() {
        return theirY;
    }

    float otherZ() {
        return theirZ;
    }

    float otherRot() {
        return theirRot;
    }

    /** The sprite that shows the other player in this game's level, or null when they are not shown. */
    Sprite standIn() {
        return standIn;
    }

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
