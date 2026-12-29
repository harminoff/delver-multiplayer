package delvermp;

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
 * The messages are Shorthand's: only what changed since that joiner was last told, in the whole list too.
 */
final class Updates {
    static final float EVERY = 0.05f;
    private static final float WHOLE_EVERY = 5f, WHOLE_AT_LEAST = 20f, WHOLE_THINGS = 500f;
    /** Each thing near has its turn to be told again, changed or not, in one of this many sendings. */
    private static final int TURNS = 20;
    /** A thing in the distance has its turn in one of this many sendings. */
    private static final int SELDOM = 5;

    private final Main main;
    private final Map<Peer, View> views = new IdentityHashMap<Peer, View>();
    private float clock;
    private int turn;

    /** What one joiner has been told. */
    private static final class View {
        final Peer peer;
        final Shorthand.Said said = new Shorthand.Said();
        /** The first time, everything. */
        float sinceWhole = WHOLE_AT_LEAST;
        boolean whole, wants, again;

        View(Peer peer) {
            this.peer = peer;
        }
    }

    Updates(Main main) {
        this.main = main;
    }

    /** A new level, or none: nobody has been told anything. */
    void clear() {
        views.clear();
        clock = 0f;
    }

    void left(Peer peer) {
        views.remove(peer);
    }

    /** This player is told everything afresh at the next chance: they have just been sent the level, or asked. */
    void afresh(Peer peer) {
        views.remove(peer);
    }

    /** A thing is gone (the feature says so itself). */
    void gone(int number) {
        for (View view : views.values()) view.said.forget(number);
    }

    /**
     * Every frame: whether it is time to tell (soon: whatever the time). If so, tell() each thing anyone wants(), then send().
     */
    boolean begin(int epoch, float delta, boolean soon) {
        clock += delta;
        for (View view : views.values()) view.sinceWhole += delta;
        if (clock < EVERY && !soon) return false;
        if (clock >= EVERY) {
            clock = 0f;
            turn = (turn + 1) % TURNS;
        }
        for (Peer peer : main.peers()) {
            View view = views.get(peer);
            if (view == null) views.put(peer, view = new View(peer));
            int known = view.said.known();
            view.whole = view.sinceWhole >= Math.min(WHOLE_AT_LEAST, WHOLE_EVERY * Math.max(1f, known / WHOLE_THINGS));
            // Not everyone's whole list in the same frame, after the first.
            if (view.whole) view.sinceWhole = known == 0 ? -0.3f * (peer.slot % 8) : 0f;
            view.said.begin(epoch, view.whole);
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
    void tell(int number, int[] record) {
        for (View view : views.values()) {
            if (view.wants && (view.again || !Arrays.equals(record, view.said.of(number)))) view.said.tell(number, record);
        }
    }

    /** Sends each joiner what they are to be told. */
    void send(byte type) {
        for (View view : views.values()) {
            if (view.said.things() > 0 || view.whole) main.sendTo(view.peer, type, view.said.done());
        }
    }
}
