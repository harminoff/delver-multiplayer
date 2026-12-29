package delvermp;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl.LwjglFiles;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.GdxNativesLoader;
import com.esotericsoftware.kryo.io.Input;
import com.esotericsoftware.kryo.io.Output;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Potion;
import com.interrupt.dungeoneer.entities.items.Sword;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.LocalizedString;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.managers.StringManager;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Pretend players: one small program that is many guests of a test host at once, for seeing what a big party costs the
 * host without a game open for each. Test only; it is no part of the mod players get. Started by tools/run-crowd.sh.
 *
 * To the host each is a guest like any other. It joins with the mod's own code for the connection (PacketLink over the
 * stand-in for Steam, or a SocketLink), says who it is, takes the level, walks about in it, says where it is twenty times
 * a second, answers pings, sends its character every ten seconds and goes to the stairs when the host waits there. It
 * has no game: it draws nothing, runs no monsters, picks nothing up and can't be hurt. So this shows what the host's
 * processor, memory and upload have to bear; it can't show whether a real guest's game copes, or looks right.
 *
 * The level is read once (through SafeLoad, as a guest's game does), for where one can walk, and all of them share it.
 * Each has a thread of its own, so one that is held up holds up no other. It only ever connects to this PC.
 *
 * Options, in DELVERMP_TEST (a comma list, as a test game's; the port is DELVERMP_PORT):
 *   players=N    how many (default 7). The host needs party=N+1 or more
 *   gap=S        seconds between one joining and the next (default 0.5)
 *   walk=HOW     apart (default): spread evenly over the whole level, each walking about in a part of its own
 *                groups:N  the same in groups of N; together: all round the host, going where it goes; still: apart, not moving
 *   reach=N      how far from its own place one walks, in tiles (default 10)
 *   hit=N        once a second each hits the nearest monster within two tiles for N health (default: no fighting)
 *   shoot=S      every S seconds each shoots an arrow the way it is going, eighteen tiles through whatever is there, for the
 *                others to be shown (default: no shooting)
 *   load=S       how long one takes to load a level, hearing and saying nothing meanwhile (default 2)
 *   say=N        a "crowd:" line every N seconds (default 10)
 *   quit=N       all leave N seconds after this starts (default: when the host goes)
 *   socket       connect by address, not over the stand-in for Steam
 *   nochar       send no characters
 *   lag=, refuse=   as for a test game over the stand-in (StandInCarrier)
 */
final class Crowd {
    /** Tiles a second. */
    private static final float WALK = 2.5f;
    /** How many times a second a pretend game "draws": reads what came and sends what is due. */
    private static final int TICK = 15;
    private static final long SECOND = 1000000000L;
    private static final int[][] SIDES = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    private static final int players = Math.max(1, (int) number("players", 7f));
    private static final int reach = Math.max(1, (int) number("reach", 10f)), hit = (int) number("hit", 0f);
    private static final float load = number("load", 2f), shoot = number("shoot", 0f);
    /** An arrow's speed (the game's units: tiles in a sixtieth of a second), and how long it flies. */
    private static final float ARROW = 0.2f;
    private static final long FLIES = 1500000000L;
    private static final String walk = Dev.value("walk") == null ? "apart" : Dev.value("walk");
    private static final int group = walk.startsWith("groups:") ? Math.max(1, Integer.parseInt(walk.substring(7))) : 1;
    private static final boolean together = walk.equals("together"), still = walk.equals("still");
    private static final long started = System.nanoTime();

    /** What is told of by Shorthand, and how many numbers each says of a thing (Mirror, Fixtures, Loot, Main). */
    private static final String[] KINDS = {"monsters", "fixtures", "items", "players"};
    private static final int MONSTERS = 0, FIXTURES = 1, ITEMS = 2, PLAYERS = 3;
    private static final int[] FIELDS = {7, 11, 4, 6};

    private static volatile boolean leaving;
    /** The host's mods as it last said them: the same ones are said back (this program has none of its own). */
    private static volatile String mods = "";
    /** What each sends as its character: a new one, written as the game writes its own; null if it could not be made. */
    private static byte[] character;
    /** Whether arrows can be shot: one could be written as the game writes one. */
    private static boolean arrows;
    private static final Map<Integer, FutureTask<Place>> places = new HashMap<Integer, FutureTask<Place>>();

    private Crowd() {
    }

    private static float number(String option, float otherwise) {
        String value = Dev.value(option);
        return value == null || value.trim().isEmpty() ? otherwise : Float.parseFloat(value.trim());
    }

    private static void say(String text) {
        System.out.println("crowd: " + text);
    }

    public static void main(String[] none) throws Exception {
        if (!walk.equals("apart") && !together && !still && !walk.startsWith("groups:")) throw new IllegalArgumentException("walk=" + walk);
        noGame();
        if (!Dev.has("nochar")) {
            try {
                Player player = new Player();
                player.hp = player.maxHp = 8;
                player.gold = 40;
                // As many things as make it about as long as a new character of the game's (some 7 KB).
                for (int i = 0; i < 24; i++) {
                    Item item = i % 2 == 0 ? new Sword() : new Potion();
                    item.name = "Pretend thing " + (i + 1);
                    item.x = item.y = i + 0.5f;
                    item.cost = 10 + i;
                    player.inventory.add(item);
                }
                character = Characters.write(player, false);
            } catch (Throwable problem) {
                say("no characters will be sent: " + problem);
            }
        }
        if (shoot > 0f) {
            byte[] arrow = EntityBytes.write(new Missile());
            arrows = arrow != null;
            say(arrows ? "each shoots an arrow (" + arrow.length + " bytes) every " + shoot + " seconds" : "no arrows: one could not be written");
        }
        say(players + " pretend players, " + walk + ", for the host on port " + Main.PORT + (Dev.has("socket") ? " by socket" : " over the stand-in")
                + "; a character is " + (character == null ? "not sent" : character.length + " bytes"));
        List<Guest> guests = new ArrayList<Guest>();
        for (int i = 0; i < players; i++) guests.add(new Guest(i));
        float gap = number("gap", 0.5f), quit = number("quit", 0f), every = Math.max(1f, number("say", 10f));
        int begun = 0;
        long lastSaid = System.nanoTime();
        while (true) {
            Thread.sleep(50);
            long now = System.nanoTime();
            // The first one alone, until the host has let it in (to its run or its waiting room): the host may still be starting.
            if (begun == 0 || begun < players && !leaving && (guests.get(0).welcomed || guests.get(0).roomReady) && now - guests.get(begun - 1).began > gap * SECOND) guests.get(begun++).start();
            if (quit > 0f && now - started > quit * SECOND) leaving = true;
            if (now - lastSaid > every * SECOND) {
                report(guests, (now - lastSaid) / (double) SECOND);
                lastSaid = now;
            }
            int done = 0;
            for (Guest guest : guests) if (guest.over) done++;
            if (done == players || leaving && done >= begun || guests.get(0).over && !guests.get(0).welcomed) break;
        }
        int in = 0, lost = 0;
        Map<String, Integer> ends = new HashMap<String, Integer>();
        for (Guest guest : guests) {
            if (guest.welcomed) in++;
            if (guest.end == null) continue;
            if (!guest.hostSaidSo) lost++;
            Integer n = ends.get(guest.end);
            ends.put(guest.end, n == null ? 1 : n + 1);
        }
        say("over after " + (System.nanoTime() - started) / SECOND + " s: " + in + " of " + players + " were let in, " + lost + " were lost" + (ends.isEmpty() ? "" : " " + ends));
        System.exit(in == players && lost == 0 ? 0 : 1);
    }

    /**
     * What the things in a level ask for as they are read, with no game here: the game's table of texts (empty: each
     * text is then its own name), libGDX's library for its maths, files, and an application to complain to (what it is
     * told goes to the log). They are only read; of a level, only its tiles are looked at. And SafeLoad lets through the
     * classes a game has met in its own files: the one of those that levels hold is met here, in bytes of this program's own.
     */
    private static void noGame() throws Exception {
        GdxNativesLoader.load();
        StringManager.localizedStrings = new HashMap<String, LocalizedString>();
        Output known = new Output(1024, -1);
        SafeLoad.kryo().writeClassAndObject(known, new BoundingBox());
        SafeLoad.kryo().readClassAndObject(new Input(known.toBytes()));
        Gdx.files = new LwjglFiles();
        Gdx.app = (Application) java.lang.reflect.Proxy.newProxyInstance(Crowd.class.getClassLoader(), new Class<?>[] {Application.class}, new java.lang.reflect.InvocationHandler() {
            @Override
            public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] given) {
                if (method.getName().equals("getType")) return Application.ApplicationType.HeadlessDesktop;
                if (given != null && given.length >= 2 && (method.getName().equals("error") || method.getName().equals("log"))) {
                    System.out.println("the game's code says: " + given[0] + ": " + given[1]);
                }
                return method.getReturnType() == int.class ? (Object) 0 : method.getReturnType() == long.class ? (Object) 0L : null;
            }
        });
    }

    /** One line for them all, over the time since the last. */
    private static void report(List<Guest> guests, double seconds) {
        int in = 0, here = 0, welcomed = 0, unknown = 0, stale = 0, monsters = 0, hits = 0, missed = 0, flown = 0, lost = 0, hung = 0, frames = Integer.MAX_VALUE, slowest = 0;
        long trips = 0L, answers = 0L, worstTrip = 0L, bytesIn = 0L, bytesOut = 0L, most = 0L;
        long[] told = new long[KINDS.length], toldIn = new long[KINDS.length];
        List<Long> waits = new ArrayList<Long>(), others = new ArrayList<Long>();
        int level = 0;
        for (Guest guest : guests) {
            synchronized (guest) {
                if (guest.welcomed) welcomed++;
                if (guest.over) continue;
                if (guest.welcomed) in++;
                Link link = guest.link;
                if (link != null) {
                    long gotNow = link.wireIn - guest.inAt;
                    bytesIn += gotNow;
                    most = Math.max(most, gotNow);
                    bytesOut += link.wireOut - guest.outAt;
                    guest.inAt = link.wireIn;
                    guest.outAt = link.wireOut;
                }
                if (guest.place != null) {
                    here++;
                    level = Math.max(level, guest.levelId);
                    waits.add(guest.wait);
                    if (guest.otherWait > 0L) others.add(guest.otherWait);
                    monsters = Math.max(monsters, guest.monsters.size());
                }
                trips += guest.trips;
                answers += guest.answers;
                worstTrip = Math.max(worstTrip, guest.worstTrip);
                if (guest.hostFrames >= 0) frames = Math.min(frames, guest.hostFrames);
                slowest = Math.max(slowest, guest.hostSlowest);
                unknown += guest.unknown;
                for (int i = 0; i < guest.heard.length; i++) {
                    Shorthand.Heard heard = guest.heard[i];
                    missed += heard.missed;
                    told[i] += heard.things;
                    toldIn[i] += heard.bytes;
                    heard.things = heard.bytes = 0L;
                }
                stale += guest.stale;
                hits += guest.hits;
                flown += guest.flown;
                lost += guest.lost;
                hung += guest.hung;
                guest.flown = 0;
                guest.trips = guest.answers = guest.worstTrip = guest.wait = guest.otherWait = 0L;
                guest.hostFrames = -1;
                guest.hostSlowest = 0;
            }
        }
        if (in == 0) {
            say((System.nanoTime() - started) / SECOND + " s: " + (welcomed == 0 ? "nobody is in the run yet" : "nobody is in any more"));
            return;
        }
        double kb = 1024.0 * seconds;
        StringBuilder each = new StringBuilder();
        for (int i = 0; i < KINDS.length; i++) {
            if (told[i] > 0L) each.append(each.length() == 0 ? "; bytes for each time one was told: " : ", ").append(KINDS[i]).append(' ').append(tenths(toldIn[i] / (double) told[i]));
        }
        if (missed > 0) each.append(", ").append(missed).append(" MESSAGES MISSED");
        say((System.nanoTime() - started) / SECOND + " s: " + in + " in the run" + (welcomed > in ? " (" + (welcomed - in) + " gone)" : "") + ", " + here + " in level " + level
                + (answers == 0L ? "" : "; round trip " + millis(trips / answers) + ", worst " + millis(worstTrip))
                + "; longest wait for the host's place: " + middle(waits) + "; for another player's: " + middle(others)
                + "; got " + tenths(bytesIn / kb / in) + " KB a second each, most " + tenths(most / kb) + ", " + tenths(bytesIn / kb) + " in all; sent " + tenths(bytesOut / kb) + " in all"
                + (frames == Integer.MAX_VALUE ? "" : "; the host: " + frames + " frames a second at the least, slowest " + slowest + " ms")
                + "; " + monsters + " monsters known, " + unknown + " unknown, " + stale + " stale" + each + (hit > 0 ? "; " + hits + " hits" : "")
                + "; " + flown + " things shown in flight, " + lost + " never begun, " + hung + " never ended");
    }

    private static String middle(List<Long> times) {
        if (times.isEmpty()) return "none yet";
        java.util.Collections.sort(times);
        return millis(times.get(times.size() / 2)) + " for most, " + millis(times.get(times.size() - 1)) + " worst";
    }

    private static String millis(long nanos) {
        return Math.round(nanos / 1e6) + " ms";
    }

    private static String tenths(double value) {
        return String.valueOf(Math.round(value * 10.0) / 10.0);
    }

    // A level, as far as walking goes

    /** Where one can walk in a level, and each player's own part of it. Read once, and never changed after. */
    private static final class Place {
        final int width, height;
        final boolean[] open;
        final float[] floor;
        /** Each pretend player's own tile. */
        final int[] homes = new int[players];

        Place(Level level, float hostX, float hostY) {
            width = level.width;
            height = level.height;
            open = new boolean[width * height];
            floor = new float[width * height];
            for (int x = 1; x < width - 1; x++) {
                for (int y = 1; y < height - 1; y++) {
                    Tile tile = level.getTile(x, y);
                    if (tile == null || !tile.IsFree()) continue;
                    open[x + y * width] = true;
                    floor[x + y * width] = tile.getFloorHeight(x + 0.5f, y + 0.5f);
                }
            }
            // Only parts big enough to walk in; a level can hold corners nobody can get to.
            List<Integer> free = new ArrayList<Integer>();
            boolean[] seen = new boolean[open.length];
            for (int from = 0; from < open.length; from++) {
                if (!open[from] || seen[from]) continue;
                List<Integer> part = new ArrayList<Integer>();
                part.add(from);
                seen[from] = true;
                for (int i = 0; i < part.size(); i++) {
                    for (int[] side : SIDES) {
                        int to = part.get(i) + side[0] + side[1] * width;
                        if (seen[to] || !step(part.get(i), to)) continue;
                        seen[to] = true;
                        part.add(to);
                    }
                }
                if (part.size() >= 30) free.addAll(part);
            }
            if (free.isEmpty()) free.add((int) hostX + (int) hostY * width);
            spread(free, (int) hostX, (int) hostY);
        }

        /** Whether one can walk from this tile to the one beside it, and back. */
        boolean step(int from, int to) {
            return open[to] && Math.abs(floor[to] - floor[from]) <= 0.6f;
        }

        /** Each group's place is the free tile furthest from the host's and from every one before it. */
        private void spread(List<Integer> free, int hostX, int hostY) {
            int[] away = new int[free.size()];
            Arrays.fill(away, Integer.MAX_VALUE);
            int x = hostX, y = hostY;
            for (int i = 0; i < homes.length; i++) {
                if (i % group != 0) {
                    homes[i] = homes[i - 1];
                    continue;
                }
                int best = 0;
                for (int k = 0; k < away.length; k++) {
                    int dx = free.get(k) % width - x, dy = free.get(k) / width - y;
                    away[k] = Math.min(away[k], dx * dx + dy * dy);
                    if (away[k] > away[best]) best = k;
                }
                homes[i] = free.get(best);
                x = homes[i] % width;
                y = homes[i] / width;
            }
        }
    }

    /** The level of this message, read by the first who asks (the others wait for it). */
    private static FutureTask<Place> place(final int id, final byte[] message) {
        FutureTask<Place> reading;
        synchronized (places) {
            reading = places.get(id);
            if (reading != null) return reading;
            places.clear();
            reading = new FutureTask<Place>(new Callable<Place>() {
                @Override
                public Place call() throws Exception {
                    long began = System.nanoTime();
                    ByteBuffer body = ByteBuffer.wrap(message);
                    float x = body.getFloat(8), y = body.getFloat(12);
                    Level level = SafeLoad.level(Arrays.copyOfRange(message, 24, message.length));
                    if (level == null) throw new IOException("the level did not read");
                    Place made = new Place(level, x, y);
                    say("level " + id + " (" + level.levelName + ", " + made.width + " by " + made.height + ", " + message.length / 1024 + " KB) read in " + millis(System.nanoTime() - began));
                    return made;
                }
            });
            places.put(id, reading);
        }
        reading.run();
        return reading;
    }

    // One pretend player

    private static final class Guest extends Thread {
        final int index;
        final Random random;
        volatile boolean welcomed, over;
        /** In the host's waiting room, and said to be ready. */
        volatile boolean roomReady;
        volatile long began;
        /** Why it is no longer in, when that was not its own doing; and whether the host said so, as it does when it closes. */
        volatile String end;
        volatile boolean hostSaidSo;

        // The connection
        private Packets hub;
        Link link;
        private String modsSaid;
        private boolean asked, refusedForMods;
        private String refused;

        // The level
        private Place place;
        private int levelId, epoch;
        private float x, y, z, rot;
        private int from, to, dx, dy;
        private float hostX, hostY;
        private boolean hostHere;
        private byte hostWaitsAt;
        private float hostAtX, hostAtY;
        private final ArrayDeque<Integer> route = new ArrayDeque<Integer>();
        /** The host's monsters as told: x, y, and whether alive. */
        private final Map<Integer, float[]> monsters = new HashMap<Integer, float[]>();
        private final Set<Integer> askedFor = new HashSet<Integer>();

        // When each thing was last sent
        private long placed, pinged, stated, characterSent, hitAt, moved;
        private int charactersSent;

        // Since the last report (under this guest's lock)
        long trips, answers, worstTrip, wait, otherWait, inAt, outAt;
        int hostFrames = -1, hostSlowest, unknown, stale, hits;
        /** Things in flight shown to this one; told of without their beginning; and gone quiet without an end. */
        int flown, lost, hung;
        /** Those shown now, by whose they are and their number: when they were last heard of. */
        private final Map<Long, Long> flying = new HashMap<Long, Long>();
        /** This one's own arrow. */
        private long shotAt, stateAt;
        private int shot;
        private boolean inAir;
        private float arrowX, arrowY, arrowZ, arrowXa, arrowYa;
        private long hostSaid, slowest, longest, lastTick;
        private final Map<Integer, Long> othersSaid = new HashMap<Integer, Long>();

        Guest(int index) {
            super("pretend player " + (index + 1));
            this.index = index;
            random = new Random(index);
            setDaemon(true);
        }

        @Override
        public synchronized void start() {
            began = System.nanoTime();
            super.start();
        }

        @Override
        public void run() {
            try {
                // The host may be starting still, and may say no once for its mods.
                while (!leaving && !welcomed && !hostSaidSo && System.nanoTime() - began < 120L * SECOND) {
                    if (!connect()) {
                        Thread.sleep(1000);
                        continue;
                    }
                    play();
                    if (refusedForMods) {
                        refusedForMods = false;
                        continue;
                    }
                    if (refused != null) break;
                    if (!welcomed) Thread.sleep(1000);
                }
                if (refused != null) end = "refused: " + refused;
                else if (!welcomed && !leaving) end = "never let in";
                else if (!leaving && !hostSaidSo) end = link.why() != null ? link.why() : "the host closed the connection";
            } catch (Throwable problem) {
                end = "failed: " + problem;
                problem.printStackTrace();
            } finally {
                over = true;
                place = null;
            }
        }

        private boolean connect() {
            asked = false;
            roomReady = false;
            refused = null;
            inAt = outAt = 0L;
            if (Dev.has("socket")) {
                try {
                    Socket socket = new Socket();
                    socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), Main.PORT), 3000);
                    link = new SocketLink(socket);
                    return true;
                } catch (IOException notYet) {
                    return false;
                }
            }
            hub = new Packets(new StandInCarrier("pretend" + (index + 1)), null);
            link = hub.connect(StandInCarrier.HOST);
            return true;
        }

        private void play() throws Exception {
            lastTick = System.nanoTime();
            while (link.open()) {
                long now = System.nanoTime();
                synchronized (this) {
                    slowest = Math.max(slowest, now - lastTick);
                    lastTick = now;
                    if (hub != null) hub.frame();
                    if (!asked) hello();
                    for (Link.Message message = link.poll(); message != null; message = link.poll()) {
                        if (message.type == Link.LEVEL) {
                            takeLevel(message.body);
                            continue;
                        }
                        received(message.type, ByteBuffer.wrap(message.body));
                    }
                    if (refused != null) {
                        link.close();
                        break;
                    }
                    if (leaving) {
                        leave();
                        return;
                    }
                    if (welcomed) act(System.nanoTime());
                    if (hub != null) hub.flush();
                }
                Thread.sleep(TICK);
            }
            if (hub != null) hub.closeAll();
        }

        private void leave() throws InterruptedException {
            link.send(Link.BYE, new byte[0]);
            if (hub == null) {
                link.finish(1000);
                return;
            }
            link.close();
            for (int i = 0; i < 20; i++) {
                hub.frame();
                Thread.sleep(25);
            }
            hub.closeAll();
        }

        private void hello() throws IOException {
            asked = true;
            modsSaid = mods;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(Session.protocol());
            out.writeUTF(String.format("pretend-player-%04d", index + 1));
            out.writeUTF("Pretend " + (index + 1));
            out.writeUTF("");
            out.writeUTF(figure());
            out.writeUTF(modsSaid);
            link.send(Link.HELLO, bytes.toByteArray());
        }

        private String figure() {
            return Figure.NAMES[index % Figure.NAMES.length];
        }

        /** Loading: a real game hears and says nothing until it is in the level. */
        private void takeLevel(byte[] message) throws Exception {
            place = null;
            monsters.clear();
            askedFor.clear();
            othersSaid.clear();
            route.clear();
            hostHere = false;
            hostWaitsAt = PartyStairs.NONE;
            long until = System.nanoTime() + (long) (load * SECOND);
            ByteBuffer body = ByteBuffer.wrap(message);
            levelId = body.getInt();
            body.getInt();
            hostX = body.getFloat();
            hostY = body.getFloat();
            Place taken = place(levelId, message).get();
            long left = until - System.nanoTime();
            if (left > 0L) Thread.sleep(left / 1000000L);
            place = taken;
            if (together) beside();
            else {
                stand(place.homes[index]);
                if (group > 1) for (int i = index % group * 2; i > 0; i--) stand(next());
            }
            moved = lastTick = System.nanoTime();
            hostSaid = 0L;
            characterSent = 0L;
        }

        private void stand(int tile) {
            from = to = tile;
            x = tile % place.width + 0.5f;
            y = tile / place.width + 0.5f;
            z = place.floor[tile] + 0.5f;
        }

        /** On an open tile near the host. */
        private void beside() {
            List<Integer> near = new ArrayList<Integer>();
            for (int r = 3; near.isEmpty() && r < 12; r += 2) {
                for (int tx = Math.max(1, (int) hostX - r); tx <= Math.min(place.width - 2, (int) hostX + r); tx++) {
                    for (int ty = Math.max(1, (int) hostY - r); ty <= Math.min(place.height - 2, (int) hostY + r); ty++) {
                        if (place.open[tx + ty * place.width]) near.add(tx + ty * place.width);
                    }
                }
            }
            stand(near.isEmpty() ? place.homes[index] : near.get(random.nextInt(near.size())));
            route.clear();
        }

        // What the host says

        private void received(byte type, ByteBuffer body) throws IOException {
            long now = System.nanoTime();
            switch (type) {
                case Link.MODS:
                    mods = new String(body.array(), Characters.UTF8);
                    return;
                case Link.REFUSE:
                    refused = new String(body.array(), Characters.UTF8);
                    // The host's mods are known now: the same ones are said the next time.
                    if (!modsSaid.equals(mods)) {
                        refusedForMods = true;
                    } else {
                        say(getName() + " was refused: " + refused);
                    }
                    return;
                case Link.ROOM: {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    DataOutputStream out = new DataOutputStream(bytes);
                    out.writeByte(1);
                    out.writeUTF(figure());
                    out.writeUTF(mods);
                    out.writeByte(0);
                    // Said once: the host answers every change with the room again.
                    if (!roomReady) link.send(Link.ROOM, bytes.toByteArray());
                    roomReady = true;
                    return;
                }
                case Link.WELCOME:
                    welcomed = true;
                    link.send(Link.FIGURE, figure().getBytes(Characters.UTF8));
                    return;
                case Link.END:
                    hostSaidSo = true;
                    end = "the host ended it: " + new String(body.array(), Characters.UTF8);
                    return;
                case Link.PING: {
                    ByteBuffer answer = ByteBuffer.allocate(14).putLong(body.getLong());
                    answer.putShort((short) (1000 / TICK)).putShort((short) Math.min(65535L, slowest / 1000000L)).putShort((short) Math.min(65535L, longest / 1000000L));
                    slowest = longest = 0L;
                    link.send(Link.PONG, answer.array());
                    return;
                }
                case Link.PONG: {
                    long trip = now - body.getLong();
                    trips += trip;
                    answers++;
                    worstTrip = Math.max(worstTrip, trip);
                    int frames = body.getShort() & 0xffff;
                    hostFrames = hostFrames < 0 ? frames : Math.min(hostFrames, frames);
                    hostSlowest = Math.max(hostSlowest, body.getShort() & 0xffff);
                    return;
                }
                case Link.PLACES: {
                    Shorthand.Heard said = heard[PLAYERS];
                    if (!said.read(body, 0) || place == null) return;
                    for (int i = 0; i < said.count; i++) {
                        int slot = said.numbers[i];
                        int[] at = said.records[i];
                        boolean here = at[5] == levelId;
                        if (slot == 0) hostHere = here;
                        if (!here) continue;
                        if (slot != 0) {
                            Long before = othersSaid.put(slot, now);
                            if (before != null) otherWait = Math.max(otherWait, now - before);
                            continue;
                        }
                        hostX = Shorthand.place(at[0]);
                        hostY = Shorthand.place(at[1]);
                        if (hostSaid != 0L) {
                            wait = Math.max(wait, now - hostSaid);
                            longest = Math.max(longest, now - hostSaid);
                        }
                        hostSaid = now;
                    }
                    return;
                }
                case Link.FROM: {
                    int slot = body.get() & 0xff;
                    byte inner = body.get();
                    if (inner >= Link.FLY_SPAWN && inner <= Link.FLY_GONE) flight(inner, slot, body, now);
                    return;
                }
                case Link.READY:
                    hostWaitsAt = body.get();
                    hostAtX = body.getFloat();
                    hostAtY = body.getFloat();
                    return;
                case Link.FLY_SPAWN:
                case Link.FLY_STATE:
                case Link.FLY_GONE:
                    flight(type, 0, body, now);
                    return;
                case Link.MIRROR_MANIFEST:
                    manifest(body);
                    return;
                case Link.LOOT_MANIFEST:
                    reported(Link.LOOT_REPORT, itemsEpoch = body.getInt(), body.getInt());
                    heard[ITEMS].clear();
                    return;
                case Link.FIX_MANIFEST:
                    reported(Link.FIX_REPORT, fixturesEpoch = body.getInt(), body.getInt());
                    heard[FIXTURES].clear();
                    return;
                case Link.MIRROR_SPAWN:
                    if (body.getInt() != epoch) return;
                    int number = body.getInt();
                    askedFor.remove(number);
                    if (!monsters.containsKey(number)) monsters.put(number, new float[] {-99f, -99f, 0f});
                    return;
                case Link.MIRROR_DESPAWN:
                case Link.MIRROR_DIED:
                    if (body.getInt() == epoch) monsters.remove(body.getInt());
                    return;
                case Link.MIRROR_STATE:
                    state(body);
                    return;
                case Link.FIX_STATE:
                    heard[FIXTURES].read(body, fixturesEpoch);
                    if (heard[FIXTURES].lost()) link.send(Link.FIX_ASK, ByteBuffer.allocate(8).putInt(fixturesEpoch).putInt(0).array());
                    return;
                case Link.LOOT_STATE:
                    heard[ITEMS].read(body, itemsEpoch);
                    if (heard[ITEMS].lost()) link.send(Link.LOOT_ASK, ByteBuffer.allocate(8).putInt(itemsEpoch).putInt(0).array());
                    return;
                default:
                    // The rest changes only what a real game shows.
            }
        }

        /** Something in flight in this player's game: only that each is told of from its beginning to its end is looked at. */
        private void flight(byte type, int slot, ByteBuffer body, long now) {
            if (place == null || body.getInt() != epoch) return;
            int first = body.getInt();
            if (type == Link.FLY_SPAWN) {
                flying.put(((long) slot << 32) + first, now);
                flown++;
            } else if (type == Link.FLY_GONE) {
                if (flying.remove(((long) slot << 32) + first) == null) lost++;
            } else {
                for (int i = 0; i < first; i++) {
                    long key = ((long) slot << 32) + body.getInt();
                    body.position(body.position() + 24);
                    if (flying.containsKey(key)) flying.put(key, now);
                    else lost++;
                }
            }
        }

        /** This one's own arrows: one in the air at a time. */
        private void shoot(long now) {
            if (inAir && now - stateAt >= SECOND / 20) {
                float ticks = (now - stateAt) * 60f / SECOND;
                stateAt = now;
                arrowX += arrowXa * ticks;
                arrowY += arrowYa * ticks;
                if (now - shotAt >= FLIES) {
                    inAir = false;
                    link.send(Link.FLY_GONE, ByteBuffer.allocate(21).putInt(epoch).putInt(shot).putFloat(arrowX).putFloat(arrowY).putFloat(arrowZ).put(Flight.STOPPED).array());
                } else {
                    link.send(Link.FLY_STATE, ByteBuffer.allocate(36).putInt(epoch).putInt(1).putInt(shot).putFloat(arrowX).putFloat(arrowY).putFloat(arrowZ)
                            .putFloat(arrowXa).putFloat(arrowYa).putFloat(0f).array());
                }
            } else if (!inAir && now - shotAt >= (long) (shoot * SECOND)) {
                // Not all of them at once.
                shotAt = shotAt == 0L ? now - (long) (random.nextFloat() * shoot * SECOND) : now;
                if (shotAt != now) return;
                stateAt = now;
                inAir = true;
                Missile thing = new Missile();
                thing.x = arrowX = x;
                thing.y = arrowY = y;
                thing.z = arrowZ = z;
                arrowXa = (float) Math.sin(rot) * ARROW;
                arrowYa = (float) Math.cos(rot) * ARROW;
                byte[] arrow = EntityBytes.write(thing);
                link.send(Link.FLY_SPAWN, ByteBuffer.allocate(8 + arrow.length).putInt(epoch).putInt(++shot).put(arrow).array());
            }
        }

        /** What it was last told of each thing. */
        final Shorthand.Heard[] heard = new Shorthand.Heard[KINDS.length];
        private int fixturesEpoch, itemsEpoch;

        {
            for (int i = 0; i < heard.length; i++) heard[i] = new Shorthand.Heard(FIELDS[i]);
        }

        /** The list of the level's monsters, as Ids writes it. */
        private void manifest(ByteBuffer body) {
            monsters.clear();
            flying.clear();
            inAir = false;
            epoch = body.getInt();
            heard[MONSTERS].clear();
            int count = body.getInt();
            for (int i = 0; i < count; i++) {
                int number = body.getInt();
                body.get();
                int name = body.getShort();
                body.position(body.position() + name);
                monsters.put(number, new float[] {body.getFloat(), body.getFloat(), 1f});
                body.getFloat();
            }
            reported(Link.MIRROR_REPORT, epoch, count);
        }

        /** Everything on the host's list was found: a pretend player has the level as it came. */
        private void reported(byte type, int epoch, int count) {
            link.send(type, ByteBuffer.allocate(24).putInt(epoch).putInt(count).putInt(count).putInt(0).putInt(0).putInt(0).array());
        }

        /** How the monsters are. */
        private void state(ByteBuffer body) {
            Shorthand.Heard said = heard[MONSTERS];
            boolean taken = said.read(body, epoch);
            if (said.lost()) link.send(Link.MIRROR_ASK, ByteBuffer.allocate(8).putInt(epoch).putInt(0).array());
            if (!taken) return;
            boolean all = said.list;
            Set<Integer> listed = all ? new HashSet<Integer>() : null;
            for (int i = 0; i < said.count; i++) {
                int number = said.numbers[i];
                int[] now = said.records[i];
                if (all) listed.add(number);
                float[] known = monsters.get(number);
                if (known == null) {
                    if (!askedFor.add(number)) continue;
                    unknown++;
                    link.send(Link.MIRROR_ASK, ByteBuffer.allocate(8).putInt(epoch).putInt(number).array());
                    continue;
                }
                known[0] = Shorthand.place(now[0]);
                known[1] = Shorthand.place(now[1]);
                known[2] = now[6] & 1;
            }
            if (!all) return;
            for (java.util.Iterator<Integer> it = monsters.keySet().iterator(); it.hasNext(); ) {
                if (listed.contains(it.next())) continue;
                stale++;
                it.remove();
            }
        }

        // What it does and says

        private void act(long now) {
            if (place != null) {
                float delta = Math.min(0.1f, (now - moved) / (float) SECOND);
                moved = now;
                if (!still) walk(WALK * delta);
                if (hit > 0 && now - hitAt > SECOND) strike(now);
                if (arrows && epoch != 0) shoot(now);
                for (java.util.Iterator<Long> it = flying.values().iterator(); it.hasNext(); ) {
                    if (now - it.next() < 3L * SECOND) continue;
                    it.remove();
                    hung++;
                }
            }
            if (now - placed >= SECOND / 20) {
                placed = now;
                link.send(Link.POSITION, ByteBuffer.allocate(22).putInt(place == null ? 0 : levelId).putFloat(x).putFloat(y).putFloat(z).putFloat(rot)
                        .put((byte) 0).put((byte) (hits & 0xff)).array());
            }
            if (place == null) return;
            if (now - pinged >= SECOND) {
                pinged = now;
                link.send(Link.PING, ByteBuffer.allocate(8).putLong(now).array());
            }
            if (now - stated >= SECOND) {
                stated = now;
                // Where the host waits, so does everyone (from wherever they are).
                link.send(Link.READY, ByteBuffer.allocate(10).put(hostWaitsAt).putFloat(hostWaitsAt == 0 ? 0f : hostAtX).putFloat(hostWaitsAt == 0 ? 0f : hostAtY)
                        .put((byte) 0).array());
                // Up, never down.
                link.send(Link.DOWNED, ByteBuffer.allocate(12).put((byte) 0).putFloat(0f).putFloat(0f).put((byte) 0).put((byte) 0).put((byte) -1).array());
            }
            // Not all of them in the same second.
            if (character != null && now - characterSent >= 10L * SECOND) {
                characterSent = characterSent == 0L ? now - random.nextInt(8) * SECOND : now;
                link.send(Link.CHARACTER, ByteBuffer.allocate(4 + character.length).putInt(++charactersSent).put(character).array());
            }
        }

        private void strike(long now) {
            int nearest = 0;
            double best = 2.0;
            for (Map.Entry<Integer, float[]> one : monsters.entrySet()) {
                double away = Math.hypot(one.getValue()[0] - x, one.getValue()[1] - y);
                if (one.getValue()[2] == 0f || away >= best) continue;
                best = away;
                nearest = one.getKey();
            }
            if (nearest == 0) return;
            hitAt = now;
            hits++;
            byte[] with = "a pretend sword".getBytes(Characters.UTF8);
            link.send(Link.MIRROR_HURT, ByteBuffer.allocate(27 + with.length).putInt(epoch).putInt(nearest).putInt(hit).putFloat(0f).putFloat(0f).putFloat(0f)
                    .put((byte) 0).putShort((short) with.length).put(with).array());
        }

        private void walk(float step) {
            float wayX = to % place.width + 0.5f - x, wayY = to / place.width + 0.5f - y, away = (float) Math.hypot(wayX, wayY);
            if (away <= step) {
                x = to % place.width + 0.5f;
                y = to / place.width + 0.5f;
                int going = next();
                dx = going % place.width - to % place.width;
                dy = going / place.width - to / place.width;
                from = to;
                to = going;
            } else {
                x += wayX / away * step;
                y += wayY / away * step;
                rot = (float) Math.atan2(wayX, wayY);
            }
            z = place.floor[(int) x + (int) y * place.width] + 0.5f;
        }

        /** The tile to walk to from this one: along the way to the host, or about its own part, mostly straight on and back only from a dead end. */
        private int next() {
            int homeX = place.homes[index] % place.width, homeY = place.homes[index] / place.width, far = reach;
            if (together && hostHere) {
                homeX = (int) hostX;
                homeY = (int) hostY;
                far = 3;
                int tx = to % place.width, ty = to / place.width;
                if (Math.abs(tx - homeX) > far || Math.abs(ty - homeY) > far) {
                    if (route.isEmpty() && !routeTo(homeX, homeY)) {
                        beside();
                        return to;
                    }
                    return route.remove();
                }
                route.clear();
            }
            List<Integer> ways = new ArrayList<Integer>();
            int straight = -1, back = -1;
            for (int[] side : SIDES) {
                int tile = to + side[0] + side[1] * place.width;
                if (!place.step(to, tile)) continue;
                if (tile == from) {
                    back = tile;
                    continue;
                }
                if (Math.abs(tile % place.width - homeX) > far || Math.abs(tile / place.width - homeY) > far) continue;
                // Not into the host's face.
                if (together && Math.hypot(tile % place.width + 0.5f - hostX, tile / place.width + 0.5f - hostY) < 1.4) continue;
                ways.add(tile);
                if (side[0] == dx && side[1] == dy) straight = tile;
            }
            if (straight >= 0 && random.nextInt(4) > 0) return straight;
            if (!ways.isEmpty()) return ways.get(random.nextInt(ways.size()));
            return back >= 0 ? back : to;
        }

        /** A few steps of the way to this tile, if there is one not too long. */
        private boolean routeTo(int homeX, int homeY) {
            Map<Integer, Integer> came = new HashMap<Integer, Integer>();
            ArrayDeque<Integer> open = new ArrayDeque<Integer>();
            open.add(to);
            came.put(to, to);
            while (!open.isEmpty() && came.size() < 3000) {
                int at = open.remove();
                if (Math.abs(at % place.width - homeX) <= 2 && Math.abs(at / place.width - homeY) <= 2) {
                    for (int tile = at; tile != to; tile = came.get(tile)) route.addFirst(tile);
                    // The host walks on: only the beginning of the way, then it is looked for again.
                    while (route.size() > 6) route.removeLast();
                    return !route.isEmpty();
                }
                for (int[] side : SIDES) {
                    int tile = at + side[0] + side[1] * place.width;
                    if (came.containsKey(tile) || !place.step(at, tile)) continue;
                    came.put(tile, at);
                    open.add(tile);
                }
            }
            return false;
        }
    }
}
