package delvermp;

import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;

/**
 * How well a shared run is running, in the log: lines beginning "measure:", every half a minute while connected and in
 * a level (tests: measure=N for every N seconds). Nothing here changes how the game plays.
 *
 * What is measured, over the time since the last such lines:
 *   this game   frames a second and the slowest frame; how busy the game's thread was (waiting for the next frame is not
 *               busy: near 100% there is nothing left for more monsters or players); this mod's share of a frame, which
 *               on the host holds the turns of the monsters that go for other players (Monsters); how much memory
 *               is used up and thrown away, and the stops Java made to clean it up
 *   each player the round trip to their game (Link.PING, once a second, answered by Link.PONG); the longest wait between
 *               two of their positions, which come twenty times a second, so far above 50 ms is a stall somewhere on the
 *               way (or in either game: see the slowest frames); what went each way; and, from their own answer,
 *               their frames, slowest frame and longest wait for this game. A guest hears of another guest through the host,
 *               which sends on only two positions a second of one who is far off: half a second's wait is no stall there
 *   what was sent, by what it was about, before compression
 *
 * A level change ends the time measured, as loading one is slow in its own way. Players are named by number only, so
 * these lines can be sent to anyone. Game thread only.
 */
final class Meter {
    private static final long MILLI = 1000000L, SECOND = 1000L * MILLI;
    private static final long PING_EVERY = SECOND;
    /** After a level begins, the first positions come late while both games settle: not counted as stalls. */
    private static final long SETTLE = 3L * SECOND;
    /** A time measured shorter than this says too little to be worth lines in the log. */
    private static final long SHORTEST = 5L * SECOND;
    private static final long SLOW = 50L * MILLI;

    private final Main main;
    private final long every;

    // This game, since the lines before.
    private Level level;
    private boolean counting;
    private long since, lastBegin;
    private long frames, slowestFrame, slowFrames, modTime, slowestMod;
    private long allocatedAt, modAllocated, busyAt, cleanedAt, cleanTimeAt;
    private final long[] sentAt = new long[Link.SENT.length];
    // This frame.
    private long begin, beginAllocated;

    private final java.lang.management.ThreadMXBean thread = ManagementFactory.getThreadMXBean();
    private final java.util.List<GarbageCollectorMXBean> cleaners = ManagementFactory.getGarbageCollectorMXBeans();
    private boolean allocationKnown = true;
    /** The slowest frame since Readout last looked. */
    long frameToShow;

    /** What is measured about one other player; kept in their Peer. */
    static final class Line {
        long since, outAt, inAt, refusedAt;
        // Pings not answered yet, by when they went (0 none); a round trip over eight seconds is not counted.
        private final long[] asked = new long[8];
        private int next;
        private long lastAsked;
        int pings, answers;
        long trips, longestTrip;
        // Their positions.
        private int inLevel;
        private long levelSince, lastPosition;
        long longestWait;
        /** The same, since this game last answered a ping of theirs. */
        long waitToTell, frameToTell;
        /** For the screen (Readout): the last round trip, 0 when none is known, and the longest wait since it last looked. */
        long lastTrip, waitToShow;
        // What their game says of itself.
        int toldFrames = -1, toldSlowest, toldWait;

        void restart(long now, Link link) {
            since = now;
            pings = answers = 0;
            trips = longestTrip = longestWait = 0L;
            toldFrames = -1;
            toldSlowest = toldWait = 0;
            java.util.Arrays.fill(asked, 0L);
            if (link != null) {
                outAt = link.wireOut;
                inAt = link.wireIn;
                refusedAt = link.refusals;
            }
        }
    }

    Meter(Main main) {
        this.main = main;
        long seconds = 30L;
        try {
            if (Dev.value("measure") != null) seconds = Math.max(1L, Long.parseLong(Dev.value("measure").trim()));
        } catch (NumberFormatException notOne) {
            // the usual time
        }
        every = seconds * SECOND;
    }

    // Each frame, from Main

    /** The mod's part of a frame begins. */
    void begin() {
        begin = System.nanoTime();
        beginAllocated = allocated();
        if (!counting) return;
        long took = begin - lastBegin;
        lastBegin = begin;
        frames++;
        slowestFrame = Math.max(slowestFrame, took);
        if (took > SLOW) slowFrames++;
        frameToShow = Math.max(frameToShow, took);
        for (Peer peer : main.peers()) peer.line.frameToTell = Math.max(peer.line.frameToTell, took);
    }

    /** The mod's part of a frame is over. */
    void end() {
        if (!counting) return;
        long took = System.nanoTime() - begin;
        modTime += took;
        slowestMod = Math.max(slowestMod, took);
        modAllocated += allocated() - beginAllocated;
    }

    /** A frame of a level played with others. */
    void frame(Game game) {
        long now = System.nanoTime();
        if (!counting || game.level != level) {
            finish(now);
            level = game.level;
            start(now);
        } else if (now - since >= every) {
            finish(now);
            start(now);
        }
        for (Peer peer : main.peers()) {
            if (peer.line.since == 0L) peer.line.restart(now, peer.link);
            if (peer.link != null && peer.here()) ask(peer, now);
        }
    }

    /** A frame in which nothing is shared: a menu, a level loading, nobody connected. */
    void idle() {
        if (!counting) return;
        finish(System.nanoTime());
        counting = false;
        level = null;
    }

    private void start(long now) {
        counting = true;
        since = now;
        lastBegin = begin;
        frames = slowestFrame = slowFrames = modTime = slowestMod = modAllocated = 0L;
        allocatedAt = beginAllocated;
        busyAt = busy();
        cleanedAt = cleaned();
        cleanTimeAt = cleanTime();
        System.arraycopy(Link.SENT, 0, sentAt, 0, sentAt.length);
        for (Peer peer : main.peers()) peer.line.restart(now, peer.link);
    }

    // The other players

    private void ask(Peer peer, long now) {
        Line line = peer.line;
        if (now - line.lastAsked < PING_EVERY) return;
        line.lastAsked = now;
        line.asked[line.next] = now;
        line.next = (line.next + 1) % line.asked.length;
        line.pings++;
        peer.link.send(Link.PING, ByteBuffer.allocate(8).putLong(now).array());
    }

    /** PING, from the player at the other end of a connection: answered at once, with how this game is doing. */
    void asked(Peer from, byte[] message) {
        long theirs = ByteBuffer.wrap(message).getLong();
        Line line = from.line;
        ByteBuffer body = ByteBuffer.allocate(14).putLong(theirs);
        body.putShort((short) Math.min(65535, com.badlogic.gdx.Gdx.graphics.getFramesPerSecond()));
        body.putShort(millis(line.frameToTell)).putShort(millis(line.waitToTell));
        line.frameToTell = line.waitToTell = 0L;
        from.link.send(Link.PONG, body.array());
    }

    /** PONG: the answer. One that answers nothing this game asked lately is left alone. */
    void answered(Peer from, byte[] message) {
        ByteBuffer body = ByteBuffer.wrap(message);
        long mine = body.getLong();
        Line line = from.line;
        for (int i = 0; i < line.asked.length; i++) {
            if (mine == 0L || line.asked[i] != mine) continue;
            line.asked[i] = 0L;
            long trip = System.nanoTime() - mine;
            line.answers++;
            line.trips += trip;
            line.longestTrip = Math.max(line.longestTrip, trip);
            line.lastTrip = trip;
            if (body.remaining() < 6) return;
            int told = body.getShort() & 0xffff;
            line.toldFrames = line.toldFrames < 0 ? told : Math.min(line.toldFrames, told);
            line.toldSlowest = Math.max(line.toldSlowest, body.getShort() & 0xffff);
            line.toldWait = Math.max(line.toldWait, body.getShort() & 0xffff);
            return;
        }
    }

    /** How long since anything was heard of where this player is, in a level both are in; 0 until it has settled. */
    static long quiet(Peer peer) {
        long now = System.nanoTime();
        Line line = peer.line;
        return !peer.here() || line.inLevel != peer.level || now - line.levelSince < SETTLE ? 0L : now - line.lastPosition;
    }

    /** A player's position came: how long since the one before, in the same level. */
    void position(Peer from) {
        Line line = from.line;
        long now = System.nanoTime();
        int in = from.level;
        if (in == 0 || in != main.sharedLevelId() || in != line.inLevel) {
            line.inLevel = in;
            line.levelSince = now;
        } else if (now - line.levelSince > SETTLE) {
            long wait = now - line.lastPosition;
            line.longestWait = Math.max(line.longestWait, wait);
            line.waitToTell = Math.max(line.waitToTell, wait);
            line.waitToShow = Math.max(line.waitToShow, wait);
        }
        line.lastPosition = now;
    }

    // The log

    private void finish(long now) {
        if (!counting || level == null || now - since < Math.min(SHORTEST, every) || frames == 0L || main.peers().isEmpty()) return;
        double seconds = (now - since) / (double) SECOND;
        int monsters = 0;
        for (int i = 0; i < level.entities.size; i++) {
            Entity entity = level.entities.get(i);
            if (entity instanceof Monster && ((Monster) entity).isAlive()) monsters++;
        }
        long memory = allocated() - allocatedAt;
        Main.log("measure: " + Math.round(seconds) + " s in " + level.levelName + ", " + (main.hosting() ? "hosting, " : "")
                + (main.peers().size() + 1) + " players, " + monsters + " monsters of " + level.entities.size + " things: "
                + Math.round(frames / seconds) + " frames a second, slowest " + ms(slowestFrame) + ", " + slowFrames + " over " + ms(SLOW)
                + "; busy " + Math.round((busy() - busyAt) / (seconds * SECOND) * 100.0) + "%; this mod " + ms(modTime / frames) + " a frame, slowest " + ms(slowestMod)
                + (allocationKnown ? "; memory used up " + tenths(memory / seconds / 1048576.0) + " MB a second, " + tenths(modAllocated / seconds / 1048576.0) + " of it by this mod" : "")
                + "; Java cleaned up " + (cleaned() - cleanedAt) + " times, " + (cleanTime() - cleanTimeAt) + " ms in all");
        double out = 0.0, in = 0.0;
        for (Peer peer : main.peers()) {
            Line line = peer.line;
            double time = (now - line.since) / (double) SECOND;
            if (line.since == 0L || time < 1.0) continue;
            StringBuilder said = new StringBuilder("measure: player ").append(peer.slot);
            if (peer.link == null) {
                said.append(" (through the host): longest wait for a position ").append(ms(line.longestWait));
            } else {
                double up = (peer.link.wireOut - line.outAt) / time / 1024.0, down = (peer.link.wireIn - line.inAt) / time / 1024.0;
                out += up;
                in += down;
                said.append(' ').append(peer.link.carrierName()).append(": ");
                if (line.answers > 0) {
                    said.append("round trip ").append(ms(line.trips / line.answers)).append(", longest ").append(ms(line.longestTrip));
                } else {
                    said.append(line.pings > 1 ? "no round trip measured (an older version does not answer)" : "no round trip measured yet");
                }
                said.append("; longest wait for a position ").append(ms(line.longestWait));
                said.append("; sent ").append(tenths(up)).append(" KB a second, got ").append(tenths(down));
                long refused = peer.link.refusals - line.refusedAt;
                int waiting = peer.link.waiting();
                if (refused > 0) said.append("; ").append(refused).append(" refused and sent again");
                if (waiting > 0) said.append("; ").append(waiting).append(" still waiting to go");
                if (line.toldFrames >= 0) {
                    said.append("; their game: ").append(line.toldFrames).append(" frames a second at the least, slowest ").append(line.toldSlowest)
                            .append(" ms, longest wait for this player ").append(line.toldWait).append(" ms");
                }
            }
            Main.log(said.toString());
        }
        Main.log("measure: sent " + tenths(out) + " KB a second in all, got " + tenths(in) + "; sent, before compression: " + sentAbout(seconds));
    }

    private String sentAbout(double seconds) {
        java.util.Map<String, Long> about = new java.util.LinkedHashMap<String, Long>();
        long all = 0L;
        for (int type = 0; type < Link.SENT.length; type++) {
            long bytes = Link.SENT[type] - sentAt[type];
            if (bytes <= 0L) continue;
            all += bytes;
            Long before = about.get(about(type));
            about.put(about(type), before == null ? bytes : before + bytes);
        }
        StringBuilder said = new StringBuilder(tenths(all / seconds / 1024.0)).append(" KB a second");
        for (java.util.Map.Entry<String, Long> entry : about.entrySet()) {
            said.append(", ").append(entry.getKey()).append(' ').append(tenths(entry.getValue() / seconds / 1024.0));
        }
        return said.toString();
    }

    /** What a message type is about, by the ranges Link gives out. */
    private static String about(int type) {
        if (type == Link.LEVEL || type == Link.FLOORS) return "levels";
        if (type == Link.POSITION) return "this player's place";
        if (type == Link.FROM) return "other players' messages passed on";
        if (type >= 16 && type < 40) return "monsters";
        if (type >= 40 && type < 64) return "fights, stairs and falls";
        if (type >= 64 && type < 80) return "things in flight";
        if (type >= 80 && type < 96) return "doors and fixtures";
        if (type >= 96 && type < 112) return "items";
        return "the rest";
    }

    private static String ms(long nanos) {
        return nanos < 10L * MILLI ? tenths(nanos / (double) MILLI) + " ms" : Math.round(nanos / (double) MILLI) + " ms";
    }

    private static String tenths(double value) {
        return String.valueOf(Math.round(value * 10.0) / 10.0);
    }

    private static short millis(long nanos) {
        return (short) Math.min(65535L, nanos / MILLI);
    }

    // What Java says

    /** Bytes this thread has asked for since it began; 0 where Java does not say. */
    private long allocated() {
        if (!allocationKnown) return 0L;
        try {
            return ((com.sun.management.ThreadMXBean) thread).getThreadAllocatedBytes(Thread.currentThread().getId());
        } catch (Throwable notSaid) {
            allocationKnown = false;
            return 0L;
        }
    }

    /** How long this thread has been at work, not waiting (counted in steps of some 16 ms: true over seconds). */
    private long busy() {
        try {
            return thread.getCurrentThreadCpuTime();
        } catch (Throwable notSaid) {
            return 0L;
        }
    }

    private long cleaned() {
        long times = 0L;
        for (GarbageCollectorMXBean cleaner : cleaners) times += Math.max(0L, cleaner.getCollectionCount());
        return times;
    }

    private long cleanTime() {
        long millis = 0L;
        for (GarbageCollectorMXBean cleaner : cleaners) millis += Math.max(0L, cleaner.getCollectionTime());
        return millis;
    }
}
