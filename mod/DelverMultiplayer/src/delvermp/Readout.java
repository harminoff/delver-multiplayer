package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.interrupt.dungeoneer.game.Game;

/**
 * How the connection is doing, on the screen while playing with others: a small panel under the small map, for a player who ticked
 * "Show ping while playing" (Settings.READOUT, off unless ticked).
 *
 *   60 fps            this game's frames a second, and the slowest of the last second when it was slow enough to feel
 *   Ben  45 ms        the round trip to each player this game talks to: every guest on the host, the host on a guest. With
 *                     "late" and how long, when their position was held up on the way (or by their game) in the last second
 *   up 14, down 1     what goes each way, in kilobytes a second
 *
 * The numbers are Meter's, which measures whether or not they are shown.
 */
final class Readout extends Feature {
    private static final long MILLI = 1000000L;
    private static final float EVERY = 1f;
    /** From here on a round trip, or a wait beyond the usual, is one a player would feel; and one that spoils play. */
    private static final int FELT = 150, BAD = 300;
    /** A frame slower than this shows. */
    private static final int SLOW_FRAME = 50;
    private static final String GOOD = "[#B8E0B0]", FAIR = "[#FFD75E]", POOR = "[#FF6A5A]", PLAIN = "[#C0C0C0]", END = "[]";

    private float clock = EVERY;
    private long lookedAt, outAt, inAt;
    private Table shown;

    static boolean on() {
        return Settings.on(Settings.READOUT, false);
    }

    @Override
    void frame(Game game, boolean together) {
        Stage ui = Game.ui;
        if (!on() || ui == null) {
            stopped();
            return;
        }
        clock += Gdx.graphics.getDeltaTime();
        if (clock >= EVERY || shown != null && shown.getStage() != ui) {
            clock = 0f;
            make(ui);
        }
        if (shown != null) {
            float pad = 4f * scale(ui);
            // At the right, under the small map (which the game draws from the top, some two and a half UI sizes high).
            shown.setPosition(ui.getWidth() - shown.getWidth() - pad * 2f, ui.getHeight() - Game.GetUiSize() * 2.6f - pad - shown.getHeight());
        }
    }

    @Override
    void stopped() {
        if (shown != null) shown.remove();
        shown = null;
        clock = EVERY;
        lookedAt = 0L;
    }

    /** Whole sizes of the game's pixel font: smaller than QuickMessages', as this is there all the time. */
    private static int scale(Stage ui) {
        return Math.max(1, Math.min(4, Math.round(ui.getHeight() / 600f)));
    }

    private void make(Stage ui) {
        if (shown != null) shown.remove();
        int scale = scale(ui);
        shown = QuickMessages.table(scale);
        long slowest = main.meter.frameToShow / MILLI;
        main.meter.frameToShow = 0L;
        line(scale, Gdx.graphics.getFramesPerSecond() + " fps" + (slowest > SLOW_FRAME ? ", " + colour(slowest) + "slowest " + slowest + " ms" + END : ""));
        long now = System.nanoTime(), out = 0L, in = 0L;
        for (Peer peer : main.peers()) {
            if (peer.link == null) continue;
            out += peer.link.wireOut;
            in += peer.link.wireIn;
            line(scale, NameTag.printable(peer.name()).replace("[", "[[") + "  " + how(peer));
        }
        double seconds = (now - lookedAt) / 1e9;
        if (lookedAt != 0L && out >= outAt && in >= inAt) {
            line(scale, PLAIN + "up " + kilobytes(out - outAt, seconds) + ", down " + kilobytes(in - inAt, seconds) + " KB/s" + END);
        }
        lookedAt = now;
        outAt = out;
        inAt = in;
        shown.pack();
        ui.addActor(shown);
    }

    private void line(int scale, String text) {
        shown.add(QuickMessages.label(text, scale)).left().padBottom(scale);
        shown.row();
    }

    private static String how(Peer peer) {
        Meter.Line line = peer.line;
        long quiet = Meter.quiet(peer) / MILLI, late = Math.max(quiet, line.waitToShow / MILLI), trip = line.lastTrip / MILLI;
        line.waitToShow = 0L;
        if (!peer.here()) return PLAIN + "not in this level" + END;
        if (quiet > 2000L) return POOR + "silent for " + quiet / 1000L + " s" + END;
        // A game from before 0.6.3 does not answer.
        return (line.lastTrip == 0L ? PLAIN + "no ping" + END : colour(trip) + trip + " ms" + END) + (late > FELT ? ", " + colour(late) + "late " + late + " ms" + END : "");
    }

    private static String colour(long millis) {
        return millis < FELT ? GOOD : millis < BAD ? FAIR : POOR;
    }

    private static String kilobytes(long bytes, double seconds) {
        double each = bytes / 1024.0 / seconds;
        return each < 10.0 ? String.valueOf(Math.round(each * 10.0) / 10.0) : String.valueOf(Math.round(each));
    }
}
