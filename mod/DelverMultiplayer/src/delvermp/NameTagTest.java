package delvermp;

import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.entities.Text;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

import java.io.File;

/**
 * Test-only behaviour for the name tag (NameTag) and the other player's figure, used with Dev's options
 * (DELVERMP_TEST). Its own options:
 *
 *   tagtour=T    T seconds after this game shows the other player in a level, go round them: stand 2, 3, 4, 5 and 6
 *                tiles from them at each of sixteen directions in turn (put, not walked; a spot that is not open
 *                floor in sight of them is passed over), 2.5 seconds at each, turned to look at them; logs
 *                where the tag is, which way it faces and whether this game's camera is on its front side; up to
 *                four rounds of it (60 pictures at most)
 *   figurecycle=S  every S seconds while this game shows the other player in a dungeon level, this player's
 *                next figure (as F7 gives it), so that the other game sees each of them in turn
 *   tagshots=DIR with tagtour, a picture of the screen 1.5 seconds into each spot, DIR/tag-N-FIGURE-D-A.png
 *                (D tiles away, A degrees round from the other player)
 *
 * And while testing, every five seconds a line for each other player shown: the figure they are drawn as, from
 * the front or the back, and their tag. With several other players, "the other player" of the options above is
 * the first other player (the lowest slot) shown in this level.
 */
final class NameTagTest {
    private static final float[] DISTANCES = {2f, 3f, 4f, 5f, 6f};
    private static final int DIRECTIONS = 16;
    private static final float HOLD = 2.5f, SHOOT = 1.5f;

    private final Main main;
    private final float tourAt;
    private final String shots = Dev.value("tagshots");
    private float clock = -1f, spotClock, reportClock;
    private int spot = -1, pictures, spotsThisRound, rounds;
    private boolean shot;
    private float atDistance, atAngle;
    private Level tourLevel;
    private final float cycleEvery = Dev.value("figurecycle") == null ? -1f : Float.parseFloat(Dev.value("figurecycle"));
    private float cycleClock;

    NameTagTest(Main main) {
        this.main = main;
        tourAt = Dev.value("tagtour") == null ? -1f : Float.parseFloat(Dev.value("tagtour"));
        if (shots != null) new File(shots).mkdirs();
    }

    void frame(Game game, float delta) {
        Peer other = null;
        for (Peer peer : main.peers()) {
            if (peer.standIn() != null) {
                other = peer;
                break;
            }
        }
        Sprite standIn = other == null ? null : other.standIn();
        reportClock += delta;
        if (reportClock >= 5f) {
            reportClock = 0f;
            for (Peer peer : main.peers()) {
                if (peer.standIn() != null) Main.log("tag test: " + describe(game, peer));
            }
        }
        if (cycleEvery > 0f && standIn != null && game.level.levelName != null && game.level.levelName.startsWith("Dungeon")
                && (cycleClock += delta) >= cycleEvery) {
            cycleClock = 0f;
            Main.log("tag test: the next figure");
            main.nextFigure();
        }
        if (tourAt < 0f || standIn == null) return;
        if (game.level != tourLevel) {
            // Counted from when the other player is shown in this level; a new level starts the tour again.
            tourLevel = game.level;
            clock = 0f;
            spot = -1;
            rounds = spotsThisRound = 0;
        }
        clock += delta;
        if (clock < tourAt || spot > DISTANCES.length * DIRECTIONS) return;
        Player me = game.player;
        if (spot < 0 || (spotClock += delta) >= HOLD) {
            if (!nextSpot(game, standIn)) return;
        }
        me.rot = (float) Math.atan2(standIn.x - me.x, standIn.y - me.y);
        if (!shot && spotClock >= SHOOT) {
            shot = true;
            Main.log("tag test: at " + atDistance + " tiles, " + Math.round(atAngle) + " degrees round: " + describe(game, other));
            if (shots != null) {
                String name = "tag-" + (++pictures) + "-" + other.figureShown().replace(' ', '_') + "-" + Math.round(atDistance) + "-" + Math.round(atAngle) + ".png";
                Dev.picture(shots + "/" + name);
                Main.log("tag test: picture " + name);
            }
        }
    }

    /** The next open spot of the tour in sight of the other player; false when the tour is over. */
    private boolean nextSpot(Game game, Sprite standIn) {
        Level level = game.level;
        Player me = game.player;
        Tile theirs = level.getTile((int) standIn.x, (int) standIn.y);
        while (++spot < DISTANCES.length * DIRECTIONS) {
            float far = DISTANCES[spot / DIRECTIONS];
            float angle = (spot % DIRECTIONS) * 360f / DIRECTIONS;
            float x = standIn.x + (float) Math.cos(Math.toRadians(angle)) * far, y = standIn.y + (float) Math.sin(Math.toRadians(angle)) * far;
            Tile tile = level.getTile((int) x, (int) y);
            if (tile == null || theirs == null || !tile.IsFree() || tile.isWater() || Math.abs(tile.floorHeight - theirs.floorHeight) > 0.3f
                    || tile.ceilHeight - tile.floorHeight < 1f || level.checkEntityCollision(x, y, tile.floorHeight + 0.5f, 0.3f) != null || !level.canSee(x, y, standIn.x, standIn.y) || !level.canSee(standIn.x, standIn.y, x, y)) continue;
            me.x = x;
            me.y = y;
            me.z = tile.floorHeight + 0.5f;
            me.xa = me.ya = 0f;
            spotClock = 0f;
            shot = false;
            atDistance = far;
            atAngle = angle;
            Main.log("tag test: standing " + far + " tiles from the other player, " + Math.round(angle) + " degrees round");
            spotsThisRound++;
            return true;
        }
        if (spotsThisRound > 0 && rounds < 3 && pictures < 60) {
            // Round again (the other player may be showing another figure by now).
            rounds++;
            spotsThisRound = 0;
            spot = -1;
            Main.log("tag test: round " + (rounds + 1) + " of the tour");
            return nextSpot(game, standIn);
        }
        if (spot == DISTANCES.length * DIRECTIONS) Main.log("tag test: the tour is over (" + pictures + " pictures)");
        spot = DISTANCES.length * DIRECTIONS + 1;
        return false;
    }

    private String describe(Game game, Peer peer) {
        Sprite standIn = peer.standIn();
        String sheet = standIn.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableSprite
                && ((com.interrupt.dungeoneer.gfx.drawables.DrawableSprite) standIn.drawable).atlas != null
                ? ((com.interrupt.dungeoneer.gfx.drawables.DrawableSprite) standIn.drawable).atlas.name : "none";
        boolean back = main.backs.showsBack(peer);
        String who = peer == main.firstPeer() ? "the other player" : peer.toString();
        StringBuilder out = new StringBuilder(who + " is drawn as the " + peer.figureShown() + " (" + standIn.spriteAtlas + ", frame " + standIn.tex
                + ") from the " + (back ? "BACK" : "front") + " (drawn from " + sheet + (back ? "'s back sheet" : "") + ")" + (peer == main.firstPeer() ? " (" + peer + ")" : "")
                + " at " + Backs.round(standIn.x) + ", " + Backs.round(standIn.y));
        Text tag = peer.nameTag();
        if (tag == null) return out.append("; no name tag").toString();
        out.append("; name tag \"").append(tag.text).append("\" ").append(Backs.round(tag.z - standIn.z)).append(" above them");
        if (GameManager.renderer != null && GameManager.renderer.camera != null) {
            float cx = GameManager.renderer.camera.position.x, cy = GameManager.renderer.camera.position.z;
            double r = Math.toRadians(tag.rotation.z);
            // The letters face along (sin r, cos r): the camera is on their front side when that points its way.
            double front = Math.sin(r) * (cx - tag.x) + Math.cos(r) * (cy - tag.y);
            out.append(", facing ").append(Math.round(tag.rotation.z)).append(" degrees, the camera ")
                    .append(Backs.round((float) Math.hypot(cx - tag.x, cy - tag.y))).append(" tiles away on its ").append(front > 0 ? "front" : "BACK").append(" side")
                    .append(tag.hidden ? " (not drawn: the camera is in the other player)" : "");
        }
        return out.toString();
    }
}
