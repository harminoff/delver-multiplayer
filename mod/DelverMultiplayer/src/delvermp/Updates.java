package delvermp;

import com.badlogic.gdx.utils.IntMap;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Host: tells each joiner how the level's things of one kind stand (Mirror's monsters, Fixtures, Loot's items), by where
 * that joiner is (Sight). With everyone in one place everyone is told the same; a party that splits up in a big level is not sent
 * each other's surroundings twenty times a second.
 *
 *   near a joiner      each thing that changed, twenty times a second, and each again about once a second anyway, which
 *                      puts right what that game did by itself (it runs nothing further off)
 *   in the distance    each thing that changed, four times a second: as far as the level is drawn, and in a level of floors
 *                      anything more than a few floors above or below, which can be seen at most down a shaft
 *   far from them      nothing: it is past what the game draws. As it comes near, or they do, it has changed since they
 *                      were last told, so they are told at once
 *   everything         every five seconds, less often where there are more than five hundred things (every twenty at the
 *                      least), marked as the whole list: what is not in it is taken away in their game; at once for a new
 *                      level and for a player who has just been sent it
 *
 * A joiner who is out watches another player, who may be anywhere: what is near any player is near them.
 *
 * On the joiner's side this is nothing new: their games have always been told only of what changed, with the whole list now
 * and then, so this plays with every version of the same protocol. The messages are the feature's own: the level's number,
 * flags (ALL for the whole list), how many, then for each its number and its record. The monsters are told in Shorthand to
 * a joiner whose game knows it.
 */
final class Updates {
    static final float EVERY = 0.05f;
    /** Bit 0 of a message's flags: every thing is listed, so any not listed is gone. */
    static final byte ALL = 1;
    private static final float WHOLE_EVERY = 5f, WHOLE_AT_LEAST = 20f, WHOLE_THINGS = 500f;
    /** Each thing near has its turn to be told again, changed or not, in one of this many sendings. */
    private static final int TURNS = 20;
    /** A thing in the distance has its turn in one of this many sendings. */
    private static final int SELDOM = 5;

    private final Main main;
    /** The type of the messages in Shorthand, or 0 for none. */
    private final byte shorthand;
    private final Map<Peer, View> views = new IdentityHashMap<Peer, View>();
    private float clock;
    private int turn;

    /** What one joiner has been told. */
    private static final class View {
        final Peer peer;
        final IntMap<byte[]> told = new IntMap<byte[]>();
        final ByteArrayOutputStream out = new ByteArrayOutputStream(1024);
        /** The first time, everything. */
        float sinceWhole = WHOLE_AT_LEAST;
        boolean whole, wants, again;
        int count;
        /** Told in Shorthand: how many messages since the last whole list, and the thing last put into this one. */
        final boolean brief;
        int since, last;

        View(Peer peer, boolean brief) {
            this.peer = peer;
            this.brief = brief;
        }
    }

    Updates(Main main) {
        this(main, (byte) 0);
    }

    /** For the monsters: a joiner whose game knows Shorthand is told in that, in messages of this type. */
    Updates(Main main, byte shorthand) {
        this.main = main;
        this.shorthand = shorthand;
    }

    /** A new level, or none: nobody has been told anything. */
    void clear() {
        views.clear();
        clock = 0f;
    }

    void left(Peer peer) {
        views.remove(peer);
    }

    /** This player is told everything at the next chance: they have just been sent the level. */
    void afresh(Peer peer) {
        views.remove(peer);
    }

    /** A thing is gone (the feature says so itself). */
    void gone(int number) {
        for (View view : views.values()) view.told.remove(number);
    }

    /**
     * Every frame: whether it is time to tell (soon: whatever the time). If so, tell() each thing anyone wants(), then send().
     */
    boolean begin(float delta, boolean soon) {
        clock += delta;
        for (View view : views.values()) view.sinceWhole += delta;
        if (clock < EVERY && !soon) return false;
        if (clock >= EVERY) {
            clock = 0f;
            turn = (turn + 1) % TURNS;
        }
        for (Peer peer : main.peers()) {
            View view = views.get(peer);
            if (view == null) views.put(peer, view = new View(peer, shorthand != 0 && main.session.knowsShorthand(peer)));
            view.whole = view.sinceWhole >= Math.min(WHOLE_AT_LEAST, WHOLE_EVERY * Math.max(1f, view.told.size / WHOLE_THINGS));
            // Not everyone's whole list in the same frame, after the first.
            if (view.whole) view.sinceWhole = view.told.size == 0 ? -0.3f * (peer.slot % 8) : 0f;
            view.out.reset();
            view.count = 0;
            view.last = 0;
        }
        return true;
    }

    /** Whether anyone may have to be told of this thing now; if so, tell() them next. */
    boolean wants(int number, float x, float y, float z) {
        boolean any = false, its = (number + turn) % TURNS == 0, seldom = (number + turn) % SELDOM == 0;
        int floor = main.sight.floor(x, y);
        for (View view : views.values()) {
            int how = view.whole ? Sight.CLOSE : main.sight.how(view.peer, x, y, z, floor);
            view.wants = how == Sight.CLOSE || how == Sight.DISTANT && seldom;
            view.again = view.whole || how == Sight.CLOSE && its;
            any |= view.wants;
        }
        return any;
    }

    /** The thing just asked about, as it is now. The record is kept: a new one each time. */
    void tell(int number, byte[] record) {
        for (View view : views.values()) {
            if (!view.wants) continue;
            byte[] before = view.told.get(number);
            if (!view.again && Arrays.equals(record, before)) continue;
            view.told.put(number, record);
            view.count++;
            if (view.brief) {
                Shorthand.write(view.out, number - view.last, view.whole ? null : before, record);
                view.last = number;
                continue;
            }
            view.out.write(number >>> 24);
            view.out.write(number >>> 16);
            view.out.write(number >>> 8);
            view.out.write(number);
            view.out.write(record, 0, record.length);
        }
    }

    /** Sends each joiner what they are to be told. */
    void send(byte type, int epoch) {
        for (View view : views.values()) {
            if (view.count == 0 && !view.whole) continue;
            if (view.brief) {
                ByteArrayOutputStream brief = new ByteArrayOutputStream(6 + view.out.size());
                Shorthand.begin(brief, epoch, view.whole, view.since);
                byte[] things = view.out.toByteArray();
                brief.write(things, 0, things.length);
                view.since = view.whole ? 0 : view.since + 1;
                main.sendTo(view.peer, shorthand, brief.toByteArray());
                continue;
            }
            ByteBuffer body = ByteBuffer.allocate(9 + view.out.size());
            body.putInt(epoch).put(view.whole ? ALL : 0).putInt(view.count).put(view.out.toByteArray());
            main.sendTo(view.peer, type, body.array());
        }
    }

    /**
     * A place, to a five-hundredth of a tile: something that only trembles is not told again and again, and the numbers
     * compress better.
     */
    static float place(float at) {
        return Math.round(at * 512f) / 512f;
    }
}
