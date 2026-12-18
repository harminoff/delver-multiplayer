package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.gfx.animation.lerp3d.LerpFrame;
import com.interrupt.dungeoneer.gfx.animation.lerp3d.LerpedAnimation;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.input.ReadableKeys;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.tiles.Tile;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Knocked down, revived, or out until the next floor, after Gunfire Reborn's revive.
 *
 * A player who runs out of health is knocked down where they fell, with a limited time to be revived: 16
 * seconds the first time in a run, 2 seconds less each further time, never under 4. While knocked down they
 * can crawl slowly and do nothing else; monsters leave them alone and nothing hurts them. The other player
 * revives them by standing within reach and holding Use for three seconds, doing nothing else meanwhile;
 * the countdown stops while they do, and letting go or stepping away starts the revive over. Revived, they
 * have a quarter of their health. If the time runs out they are out for now: nobody can revive them, the
 * other game no longer shows them, and their view follows the other player until the party reaches another
 * floor, where they stand beside the other player again with a quarter of their health. When nobody is left
 * standing the run ends, in both games, as an ordinary death does.
 *
 * The game kills its player in its own tick: the first thing Game.tick does is "health at or below zero
 * and not yet dead: die", and once the dying animation has finished it ends the run and deletes the save.
 * This feature runs before that tick every frame, after everything else in the mod that can hurt the
 * player (it is last on Main's list), so it sees the fall to zero first. Every other way health reaches
 * zero (monsters, traps, arrows, poison, lava) happens inside a tick, after that tick's check, so it is seen
 * here at the start of the next frame.
 *
 * Both states use the game's own "dead" switch, with a fall the game never finishes: Player.isDead stops the
 * game's movement, attacks, Use, items and inventory, the pause menu, status effects and all damage; the
 * game ends the run only when isDead is set and the dying animation has stopped, and the one given here
 * plays for a month. Health is kept at 1. The game still runs the player's physics (Player.tick moves the
 * player by xa and ya against the level), so crawling is the game's own movement keys read here, while the
 * game ignores them, and turned into a slow xa and ya; the game's collision does the rest.
 *
 * The camera is the game's: GlRenderer puts it at the player's eyes plus the dying animation's offset and
 * turn, then applies the player's pitch and heading. Knocked down, the offset is the fall to the floor. Out,
 * the animation's last frames hold an offset that is set here every frame to put the eyes a little behind
 * and above the player followed, as far back as the level is open, looking the way they look (the mouse turns
 * the view around them). The body stays where the time ran out, made not solid (Entity.isSolid) so nothing
 * steps on it, bumps into it or finds it, and with Player.inEditor set (the game's switch that stops the
 * player picking up or touching what it walks into). It is kept in the level, on the floor where it was,
 * because that is where every part of the game and the mod expects a player to be: the host's level sent to
 * a joiner carries the host's position, the joiner's position goes to the host twenty times a second, and a
 * save holds it. The host's monsters already go for another player while this one is down (Monsters asks
 * meDown), a joiner's position counts for nothing on the host while they are down (Monsters and Fixtures
 * ask down(peer)), and the dead body takes no damage.
 *
 * isSolid and inEditor are saved with a player, so they are put back before anything saves one: on getting
 * up, in Characters.write for a character sent while down, and when the host's game takes the party to
 * another floor while the host is out (PartyStairs, through goWithParty), in which case the host is up again
 * before the game saves. The weapon in hand is held low (the game's own item-change transition, held at its
 * start) and rises when the player is up.
 *
 * Each game owns its own player: it counts down, says when that player goes down, runs out or gets up, and
 * says how long is left (Link.DOWNED, which the host passes on, so every game knows every player's state). The
 * host decides when nobody is left standing, and tells everyone (ALL_DOWN).
 *
 * More than two players. Any standing player can revive any knocked-down one: the reviver sends REVIVING and
 * REVIVE to that player alone (Main.sendTo). Only one reviver counts at a time, the first whose word arrives;
 * the knocked-down player's game decides, and says who it is in its DOWNED (the reviver's slot, at the end).
 * Another player holding Use over them meanwhile is told someone already is, and counts nothing until that
 * revive stops. Holding Use with several knocked-down players in reach revives the nearest, and keeps to them
 * while they stay in reach. An out player's view follows the nearest standing player in the level, and moves
 * on to the next nearest when that one goes down or leaves. The run ends when every player is down or out.
 *
 * A Custom Game level of floors (Floors) is one level, so no next floor ever comes as a new level. There a player who is
 * out is back, beside the player who got there, when a standing player stands on a floor the party has not been on:
 * before the orb is taken, one deeper than any a standing player has stood on; once it is taken (the escape), one higher
 * than any a standing player has stood on since. A player who runs out of time puts the orb down where they fell, in any level (PartyStairs.putDownOrb). Each game reckons this for its own player, and its view of a player on another floor is drawn round that floor.
 */
final class Downed extends Feature {
    static final float REVIVE_SECONDS = 3f;
    /** How near a knocked-down player a reviver must stand, in tiles (about where the game lets you use things). */
    static final float REVIVE_REACH = 1.25f;
    /** Time to be revived in: the first knock-down of a run, then this much less each time, never under the last. */
    static final float FIRST_ALLOWED = 16f, LESS_EACH = 2f, LEAST_ALLOWED = 4f;
    /** Crawling speed in tiles a second; a walk is about 2.4. */
    static final float CRAWL_SPEED = 0.5f;
    /** What a DOWNED message says of a player. */
    static final byte UP = 0, KNOCKED = 1, OUT = 2;

    private static final float STATE_EVERY = 1f, STATE_EVERY_DOWN = 0.25f, PROGRESS_EVERY = 0.1f;
    /** A revive in progress stops the countdown for this long after each word of it from the other game. */
    private static final float PAUSE_HOLD = 0.4f;
    private static final float STATUS_EVERY = 0.1f;
    /** Out: the view sits this far behind the player followed (at most) and this far above their eyes. */
    private static final float WATCH_BACK = 1.4f, WATCH_LIFT = 0.2f;
    /** Turning with the keys while knocked down, radians a second. */
    private static final float CRAWL_TURN = 2f;

    /** In a DOWNED message, the reviver's slot when nobody is reviving. */
    private static final int NOBODY = 255;

    // This player
    private byte state = UP;
    private float left, allowed;
    /** Knock-downs of this character in this run, and which character that is (its Player.randomSeed). */
    private int timesDown;
    private float countFor = Float.NaN;
    /** The level this player ran out of time in, and (joiner) the host's number for it. */
    private Level outIn;
    private int outInId;
    /** The revive the reviver last reported (seconds held), and how long ago they said so. */
    private float beingRevived, sinceRevivedWord = 99f;
    /** Who is reviving this player: the first to start, the only one that counts; null when nobody is. */
    private Peer reviver;
    /** Another player was told no (someone already revives this player): logged once each. */
    private final Map<Peer, Boolean> turnedAway = new IdentityHashMap<Peer, Boolean>();
    private boolean paused;
    /** Back for a new floor: stand beside the party once the level is shared. */
    private boolean returning;

    /** What this game knows of one other player, from their game's DOWNED. */
    private static final class Other {
        byte state = UP;
        float left, allowed;
        int times;
        /** A revive has stopped their countdown, and by whom (a slot; NOBODY when no one). */
        boolean paused;
        int reviverSlot = NOBODY;
        int lastWhole = -1;
        /** Out on the floor the party left, so up on this one: an "out" their game said before it had the new level is old news. */
        boolean comingBack;
    }

    /** Every other player's state, by Peer; one not here yet is up. */
    private final Map<Peer, Other> others = new IdentityHashMap<Peer, Other>();
    /** The shared level as last seen here (host: the level; joiner: the host's number for it). */
    private Level lastLevel;
    private int lastLevelId;

    /** The run is ending (nobody was left standing); nothing more is caught in that game. */
    private boolean ending;
    private Game endedGame;
    /** Seconds the Use key has been held over a knocked-down player (target); 0 when not reviving. */
    private float reviving;
    /** The knocked-down player this one is reviving, or would revive with Use (in reach); null when none. */
    private Peer target;
    /** Holding Use over a player someone else is already reviving: who that someone is (else null). */
    private Peer blockedBy;
    private boolean inReach;
    private float stateClock, progressClock, statusClock;
    private int lastWhole = -1;
    /** Out: the player whose view this one follows; null when nobody standing is in the level. */
    private Peer following;
    /** Out: attack was held last frame (a new press goes to the next player), how long out, and whether that was told. */
    private boolean attackHeld, switchTold;
    private float outFor;
    /** Seconds out before the line that says how to watch someone else: after the one that says this player is out. */
    private static final float TELL_SWITCH = 4.5f;
    /** Out: the player followed as the view has it (place and turning), the way round them and how far back; and their speeds. */
    private float aimX, aimY, aimZ, aimRot, turnShown, backShown, straightFor;
    private final float[] speeds = new float[7];
    /** Seconds the level is open straight behind the player followed before the view goes back there. */
    private static final float STRAIGHT_AFTER = 0.6f;

    /** Crawling, for the log: where it began, and for how long. */
    private boolean crawling;
    private float crawlX, crawlY, crawlFor;

    /** The camera of a player knocked down or out: the game's dying animation, with frames of our own. */
    private LerpedAnimation view;
    /** Out: the offset from the body to the eyes that watch, and the camera's turn (none), shared by the last frames. */
    private final Vector3 watchAt = new Vector3(), watchTurn = new Vector3();
    private boolean watchFresh;
    private float followX, followY, followZ, orbit, setRot, watchTurnFrom;

    /** Keys taken out of the game's input while reviving (attack, drop), given back from the keyboard afterwards. */
    private final Array<Integer> heldBack = new Array<Integer>();
    private static Field[] mouseFlags;

    /** Out: what is heard, from where the view is. */
    private final Ears ears = new Ears();

    /** Level of floors: the level reckoned in, the deepest floor a standing player has stood on, and the highest since the
     * escape began (NOT_YET until then), and for each other player the floor they stand on and for how long. */
    private Level floorsOf;
    private int deepest, highest;
    private final Map<Peer, float[]> standsOn = new IdentityHashMap<Peer, float[]>();
    private static final int NOT_YET = Integer.MAX_VALUE;
    /** A player counts as on a floor once they have stood on its ground this long (not while falling past). */
    private static final float STAND_FOR = 0.4f;

    /** For the stand-in of a knocked-down player: darker. */
    private final Color downTint = new Color(0.6f, 0.2f, 0.2f, 1f);

    // What other features and the tests may ask. meDown and down(peer) mean "leave this player alone".

    /** Whether this game's player is knocked down or out. */
    boolean meDown() {
        return state != UP;
    }

    /** Whether anyone (this player or another) is knocked down or out. */
    boolean anyDown() {
        if (meDown()) return true;
        for (Peer peer : main.peers()) {
            if (down(peer)) return true;
        }
        return false;
    }

    boolean meKnocked() {
        return state == KNOCKED;
    }

    boolean meOut() {
        return state == OUT;
    }

    /** Whether anyone is knocked down and can still be revived (the stairs stay shut). */
    boolean anyKnocked() {
        if (meKnocked()) return true;
        for (Peer peer : main.peers()) {
            if (knocked(peer)) return true;
        }
        return false;
    }

    // The same of one other player, as their game last said (a player this game has heard nothing from is up).

    /** Whether this player is knocked down or out ("leave them alone"), as far as this game knows. */
    boolean down(Peer peer) {
        return stateOf(peer) != UP;
    }

    /** Whether this player is knocked down (can still be revived). */
    boolean knocked(Peer peer) {
        return stateOf(peer) == KNOCKED;
    }

    /** Whether this player is out until the next floor. */
    boolean out(Peer peer) {
        return stateOf(peer) == OUT;
    }

    /** Seconds this player has left to be revived in (knocked down); 0 when not known. */
    float secondsLeft(Peer peer) {
        Other other = peer == null ? null : others.get(peer);
        return other == null || other.state != KNOCKED ? 0f : other.left;
    }

    /** Who is reviving this (knocked-down) player, as their game says; null when nobody is, or not known. */
    Peer revivedBy(Peer peer) {
        Other other = peer == null ? null : others.get(peer);
        if (other == null || other.state != KNOCKED || !other.paused || other.reviverSlot == NOBODY) return null;
        return other.reviverSlot == main.mySlot() ? null : main.peer(other.reviverSlot);
    }

    /** Whether that player's game says this game's player is the one reviving them. */
    boolean revivedByMe(Peer peer) {
        Other other = peer == null ? null : others.get(peer);
        return other != null && other.state == KNOCKED && other.paused && other.reviverSlot == main.mySlot();
    }

    /** Who is reviving this game's player now (the one revive that counts), or null. */
    Peer myReviver() {
        return paused ? reviver : null;
    }

    /** Out: the player whose view this one follows, or null. */
    Peer following() {
        return state == OUT ? following : null;
    }

    private byte stateOf(Peer peer) {
        Other other = peer == null ? null : others.get(peer);
        return other == null ? UP : other.state;
    }

    private Other of(Peer peer) {
        Other other = others.get(peer);
        if (other == null) {
            other = new Other();
            others.put(peer, other);
        }
        return other;
    }

    // Stand-ins until every feature is converted: "the other player" is the first other player (main.firstPeer()).

    /** Seconds the Use key has been held over a knocked-down player (revivingWhom()); 0 when not reviving. */
    float reviving() {
        return reviving;
    }

    /** The knocked-down player this one is reviving, or would revive with a Use press now; null when none. */
    Peer revivingWhom() {
        return target;
    }

    /** Seconds this player has left to be revived in (knocked down), and had in all. */
    float secondsLeft() {
        return left;
    }

    float secondsAllowed() {
        return allowed;
    }

    int timesDown() {
        return timesDown;
    }

    /**
     * Whether a Use press now is a revive's: this player stands in reach of a knocked-down player. (As of the
     * last frame: this feature runs after the ones that ask.) They leave the press alone, so that it picks
     * nothing up and opens nothing.
     */
    boolean reviveInReach() {
        return inReach;
    }

    /** Whether this feature has something on screen all the time now (other features keep theirs back). */
    boolean showing() {
        return state == KNOCKED || reviving > 0f || (state == UP && anyKnocked());
    }

    /** Out: where the watching eyes are (x, y, height), or null. */
    float[] watchingFrom(Player player) {
        if (state != OUT || player == null) return null;
        return new float[] {player.x + watchAt.x, player.y + watchAt.z, player.z + player.getStepUpValue() + player.eyeHeight + watchAt.y};
    }

    /** For the tests: as if this character had already been knocked down this many times in this run. */
    void pretendKnockDowns(Player player, int times) {
        countFor = player.randomSeed;
        timesDown = times;
        Main.log("knock-downs this run set to " + times + " (by the test): the next allows " + round(allowedFor(times + 1)) + " s");
    }

    static float allowedFor(int knockDown) {
        return Math.max(LEAST_ALLOWED, FIRST_ALLOWED - LESS_EACH * (knockDown - 1));
    }

    @Override
    void frame(Game game, boolean together) {
        if (game.gameOver || game.player == null || game.level == null) return;
        if (ending) {
            if (game == endedGame) return;
            // The game started the run again after everyone was down: a new run.
            ending = false;
            state = UP;
            others.clear();
        }
        Player player = game.player;
        count(player);
        float delta = Gdx.graphics.getDeltaTime();
        if (state == UP && player.hp <= 0 && !player.isDead) knockDown(game);
        if (state == KNOCKED) countDown(game, delta);
        if (state == KNOCKED) crawl(game, delta);
        else if (state == OUT) watch(game, delta);
        if (state == OUT && !ending) {
            float[] view = watchingFrom(player);
            ears.at(game, view[0], view[1], delta);
        } else {
            ears.off();
        }
        floors(game, delta);
        revive(game, delta);
        showStandIns();
        status(delta);

        stateClock += delta;
        if (stateClock >= (state == KNOCKED ? STATE_EVERY_DOWN : STATE_EVERY)) sendState();
        if (main.hosting()) checkNobodyStanding(game);
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type == Link.DOWNED) {
            Other other = of(from);
            byte was = other.state;
            byte said = body.remaining() > 0 ? body.get() : UP;
            if (other.comingBack && said == OUT) return true;   // said on the floor before (see levelShared)
            if (other.comingBack && said == UP) was = OUT;   // their game says they are back: say so here
            other.comingBack = false;
            other.state = said;
            if (body.remaining() >= 10) {
                other.left = body.getFloat();
                other.allowed = body.getFloat();
                other.times = body.get();
                other.paused = body.get() != 0;
            }
            // From protocol 5: who is reviving them (a slot), so a second reviver can be told someone already is.
            other.reviverSlot = body.remaining() > 0 ? body.get() & 0xff : NOBODY;
            if (other.state == KNOCKED && was != KNOCKED) {
                other.lastWhole = -1;
                Main.log(them(from) + " is knocked down (their knock-down " + other.times + " this run): " + round(other.allowed) + " s to revive them");
                Audio.playSound("sfx_death.mp3", 0.3f);
            }
            if (other.state == KNOCKED) {
                int whole = (int) Math.ceil(other.left);
                if (whole != other.lastWhole) {
                    other.lastWhole = whole;
                    Main.log(them(from) + " is down: " + whole + " s left" + (other.paused ? " (stopped: a revive is in progress"
                            + (other.reviverSlot == NOBODY || main.peers().size() < 2 ? "" : ", by " + slotName(other.reviverSlot)) + ")" : ""));
                }
            }
            if (other.state == OUT && was != OUT) {
                main.tell(Partner(from) + " ran out of time: they will be back " + whenBack(game));
            }
            if (other.state == UP && was != UP) main.tell(was == OUT ? Partner(from) + " is back" : Partner(from) + " is back up");
            if (main.hosting()) checkNobodyStanding(game);
            return true;
        }
        if (type == Link.REVIVING) {
            float progress = body.remaining() >= 4 ? body.getFloat() : 0f;
            if (state != KNOCKED) return true;
            if (reviver != null && reviver != from && revivedNow()) {
                // Someone else started first: theirs is the revive that counts (and the reviver's game is told so by
                // this game's DOWNED, which names them).
                if (progress > 0f && turnedAway.put(from, Boolean.TRUE) == null) {
                    Main.log(them(from) + " is trying to revive this player too; " + them(reviver) + " already is, so theirs counts");
                }
                return true;
            }
            if (progress > 0f && (beingRevived == 0f || reviver != from)) {
                Main.log("being revived" + (main.peers().size() > 1 ? " by " + from : ""));
            }
            if (progress == 0f && beingRevived > 0f) Main.log("the revive stopped at " + round(beingRevived) + " s: it starts over");
            reviver = progress > 0f ? from : reviver;
            beingRevived = progress;
            sinceRevivedWord = 0f;
            return true;
        }
        if (type == Link.REVIVE) {
            // Only from the one reviving (or, when no revive is known, from whoever sent it, as with two players).
            boolean theirs = reviver == null || reviver == from || !revivedNow();
            if (state == KNOCKED && !ending && theirs) getUp(game, main.peers().size() > 1 ? "You were revived by " + from.name() : "You were revived");
            else sendState();
            return true;
        }
        if (type == Link.ALL_DOWN) {
            if (!from.isHost()) return true;   // the host's word only
            if (!ending) end(game, "Nobody is left standing: the run is over");
            return true;
        }
        return false;
    }

    @Override
    void levelShared(Game game) {
        ears.off();
        Player player = game.player;
        boolean newFloor = main.hosting() ? game.level != lastLevel : main.sharedLevelId() != lastLevelId;
        lastLevel = game.level;
        lastLevelId = main.sharedLevelId();
        // Out: back when the party is on another floor. The host's level may also be sent again, to everyone or
        // to one joiner (who left it on their own, or joined late), without anyone changing floor.
        if (state == OUT && (main.hosting() ? game.level != outIn : main.sharedLevelId() != outInId)) {
            getUp(game, "You are back with the party");
            standBeside(game);
        } else if (returning && state == UP) {
            standBeside(game);
        }
        returning = false;
        // The players who were out on the floor the party left come back on this one.
        if (newFloor) {
            for (Other other : others.values()) {
                if (other.state != OUT) continue;
                other.state = UP;
                other.comingBack = true;
            }
        }
        following = null;
        if (player != null) sendState();
    }

    @Override
    void levelSentTo(Game game, Peer peer) {
        // Host: a player given the level alone (late, or asked again) hears this player's state at once.
        if (game.player != null) sendState();
    }

    @Override
    void joined(Peer peer) {
        Game game = Main.playing();
        if (game != null && game.player != null) sendState();
    }

    @Override
    void left(Peer peer) {
        others.remove(peer);
        turnedAway.remove(peer);
        Game game = Game.instance;
        if (target == peer) {
            if (reviving > 0f) Main.log("stopped reviving: " + them(peer) + " is gone");
            reviving = 0f;
            target = null;
            inReach = false;
            if (game != null && game.input != null) giveBackHands(game.input);
        }
        if (blockedBy == peer) blockedBy = null;
        if (reviver == peer) {
            if (beingRevived > 0f) Main.log("the revive stopped: " + them(peer) + " is gone");
            reviver = null;
            beingRevived = 0f;
        }
        if (following == peer) {
            Main.log("no longer watching " + peer + ": they are gone");
            following = null;
        }
        standsOn.remove(peer);
    }

    @Override
    void stopped() {
        ears.off();
        others.clear();
        turnedAway.clear();
        inReach = false;
        if (reviving > 0f) Main.log("stopped reviving: the other player is gone");
        reviving = 0f;
        target = null;
        blockedBy = null;
        reviver = null;
        following = null;
        returning = false;
        lastLevel = null;
        lastLevelId = 0;
        floorsOf = null;
        standsOn.clear();
        Floors.watching(false, 0f, 0f);
        Game game = Game.instance;
        if (game != null && game.input != null) giveBackHands(game.input);
        // Nobody is left to revive this player or to follow, and a player who leaves keeps their character
        // (RULES.md, "Leaving"), so this game's player is not left lying there for good: they get up.
        if (state != UP && !ending && game != null && game.player != null && !game.gameOver) {
            getUp(game, state == OUT ? "Nobody is left to follow: you get up" : "Nobody is left to revive you: you get up");
        }
    }

    /**
     * Host, out: the party is going to another floor through what a standing player stands at. This player goes
     * too, up again, from there (x, y, z: where the party leaves from).
     */
    void goWithParty(Game game, float x, float y, float z) {
        if (state != OUT) return;
        Player player = game.player;
        // Where the party leaves from (a warp keeps it as the way back).
        player.x = x;
        player.y = y;
        player.z = z;
        getUp(game, "The party goes on: you are back with it");
        returning = true;
    }

    // Down, up, out

    /** Knock-downs are counted for each character, so a new run (a new character) starts from none. */
    private void count(Player player) {
        if (player.randomSeed == countFor) return;
        if (!Float.isNaN(countFor)) Main.log("a new character: knock-downs are counted from none");
        countFor = player.randomSeed;
        timesDown = 0;
    }

    private void knockDown(Game game) {
        Player player = game.player;
        int was = player.hp;
        timesDown++;
        allowed = allowedFor(timesDown);
        left = allowed;
        state = KNOCKED;
        lastWhole = -1;
        beingRevived = 0f;
        sinceRevivedWord = 99f;
        reviver = null;
        turnedAway.clear();
        paused = false;
        if (reviving > 0f && target != null) sendProgress(target, 0f);
        reviving = 0f;
        target = null;
        blockedBy = null;
        inReach = false;
        crawling = false;
        giveBackHands(game.input);
        player.isDead = true;
        player.attackCharge = 0f;
        player.hp = 1;
        player.xa = 0f;
        player.ya = 0f;
        if (game.getShowingMenu()) game.toggleInventory();
        if (player.yrot < -0.2f) player.yrot = -0.05f;
        view = lying();
        player.dyingAnimation = view;
        keepDown(player);
        Audio.playSound("sfx_death.mp3", 0.6f);
        sendState();
        Main.log("knocked down (health was " + was + " of " + player.maxHp + "; knock-down " + timesDown + " this run): "
                + round(allowed) + " s to be revived; the save is kept");
    }

    /** Keeps a knocked-down or out player down: alive to the game, the fall never finished, touching nothing. */
    private void keepDown(Player player) {
        player.isDead = true;
        if (player.hp < 1) player.hp = 1;
        player.inEditor = true;
        player.attackCharge = 0f;
        // The weapon held low: the game's own change of item, held at its start (it rises when this stops;
        // the game ends it only while drawing an item, so it is not left on with empty hands).
        boolean holding = player.GetHeldItem() != null;
        player.doingHeldItemTransition = holding;
        player.heldItemTransition = 0f;
        player.heldItemTransitionEnd = 20f;
        if (view == null || player.dyingAnimation != view || !view.playing) {
            view = state == OUT ? watching(player) : lying();
            player.dyingAnimation = view;
        }
    }

    /** Whether a revive of this player is going on now (the reviver's last word is fresh). */
    private boolean revivedNow() {
        return beingRevived > 0f && sinceRevivedWord < PAUSE_HOLD;
    }

    private void countDown(Game game, float delta) {
        sinceRevivedWord += delta;
        boolean nowPaused = revivedNow();
        if (nowPaused != paused) {
            paused = nowPaused;
            Main.log(paused ? "the countdown stops at " + round(left) + " s: a revive is in progress" + (main.peers().size() > 1 && reviver != null ? " (" + reviver + ")" : "")
                    : "the countdown runs again from " + round(left) + " s");
            if (!paused) {
                beingRevived = 0f;
                reviver = null;
                turnedAway.clear();
            }
            sendState();
        }
        if (!paused) left -= delta;
        int whole = (int) Math.ceil(Math.max(0f, left));
        if (whole != lastWhole) {
            lastWhole = whole;
            Main.log("down: " + whole + " s left" + (paused ? " (stopped while being revived)" : ""));
        }
        if (left <= 0f) runOut(game);
    }

    private void runOut(Game game) {
        Player player = game.player;
        state = OUT;
        left = 0f;
        outFor = 0f;
        switchTold = false;
        attackHeld = true;   // an attack still held from the fight is no press
        outIn = game.level;
        outInId = main.sharedLevelId();
        beingRevived = 0f;
        reviver = null;
        turnedAway.clear();
        following = null;
        paused = false;
        if (crawling) stopCrawling(player);
        player.isSolid = false;
        player.xa = 0f;
        player.ya = 0f;
        view = watching(player);
        player.dyingAnimation = view;
        player.yrot = -0.25f;
        keepDown(player);
        sendState();
        main.stairs.putDownOrb(game);
        main.tell("Out of time: you will be back " + whenBack(game));
        Main.log("out of time after knock-down " + timesDown + ": out until " + (Floors.on(game.level) ? "the party reaches a new floor" : "the next floor") + "; the body stays at " + round(player.x) + ", " + round(player.y)
                + " in " + game.level.levelName + ", not solid, touching nothing");
    }

    private void getUp(Game game, String why) {
        Player player = game.player;
        byte was = state;
        if (crawling) stopCrawling(player);
        state = UP;
        left = 0f;
        beingRevived = 0f;
        reviver = null;
        turnedAway.clear();
        following = null;
        paused = false;
        player.isDead = false;
        player.dyingAnimation = null;
        view = null;
        player.isSolid = true;
        player.inEditor = false;
        if (player.GetHeldItem() == null) player.doingHeldItemTransition = false;
        player.xa = 0f;
        player.ya = 0f;
        player.hp = Math.max(1, player.maxHp / 4);
        sendState();
        main.tell(why);
        Main.log("up again" + (was == OUT ? " (was out)" : "") + ": health " + player.hp + " of " + player.maxHp + " at " + round(player.x) + ", " + round(player.y));
    }

    /** When a player who is out is back, in words. */
    private String whenBack(Game game) {
        if (game == null || game.player == null || !main.isShared(game.level) || !Floors.on(game.level)) return "at the next floor";
        boolean more = game.player.isHoldingOrb ? highest == NOT_YET || highest > 0 : deepest < Floors.floors() - 1;
        return more ? "when the party reaches a new floor" : "when the party gets out";
    }

    /**
     * In a level of floors (Custom Game), every frame: whose floor this player's view is on (the player they follow while
     * out), how far the party has been, and this player back beside one who has gone further, if they are out.
     */
    private void floors(Game game, float delta) {
        Level level = game.level;
        boolean on = main.isShared(level) && Floors.on(level);
        Floors.watching(on && state == OUT && following != null && !ending, following == null ? 0f : following.x(), following == null ? 0f : following.y());
        if (!on) {
            floorsOf = null;
            return;
        }
        Player player = game.player;
        if (floorsOf != level) {
            floorsOf = level;
            deepest = -1;
            highest = NOT_YET;
            standsOn.clear();
        }
        boolean escape = player.isHoldingOrb;
        if (state == UP && standing(level, player.x, player.y, player.z)) {
            int mine = Floors.floor(player.x, player.y);
            deepest = Math.max(deepest, mine);
            if (escape) highest = Math.min(highest, mine);
        }
        Peer further = null;
        int furtherFloor = -1;
        for (Peer peer : main.peers()) {
            if (!peer.here()) {
                standsOn.remove(peer);
                continue;
            }
            int k = Floors.floor(peer.x(), peer.y());
            float[] stood = standsOn.get(peer);
            if (stood == null) standsOn.put(peer, stood = new float[] {-1f, 0f});
            boolean stands = !down(peer) && standing(level, peer.x(), peer.y(), peer.z());
            if (!stands || stood[0] != k) {
                stood[0] = k;
                stood[1] = 0f;
            } else {
                stood[1] += delta;
            }
            if (!stands || stood[1] < STAND_FOR) continue;
            boolean newFloor = escape ? highest != NOT_YET && k < highest : k > deepest;
            if (newFloor && further == null) {
                further = peer;
                furtherFloor = k;
            }
            deepest = Math.max(deepest, k);
            if (escape) highest = Math.min(highest, k);
        }
        if (further == null || state != OUT || ending) return;
        Main.log("out, and " + (main.peers().size() > 1 ? further.toString() : "the other player") + " stands on a floor the party had not been on ("
                + (furtherFloor + 1) + " of " + Floors.floors() + (escape ? ", higher than any since the orb was taken" : "") + "): back with them");
        player.x = further.x();
        player.y = further.y();
        player.z = further.z();
        getUp(game, "You are back with " + (main.peers().size() > 1 ? further.name() : "your partner"));
        standBeside(game);
    }

    /** Whether a player at x, y with their middle at z stands on the ground of that square (not falling past it). */
    private static boolean standing(Level level, float x, float y, float z) {
        Tile tile = level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
        return tile != null && Math.abs(z - 0.5f - tile.getFloorHeight(x, y)) < 0.35f;
    }

    /** Back for a new floor: one free tile beside where the level put this player (beside the party). */
    private void standBeside(Game game) {
        Level level = game.level;
        Player player = game.player;
        int px = (int) player.x, py = (int) player.y;
        Tile here = level.getTileOrNull(px, py);
        if (here == null) return;
        int[][] steps = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int[] step : steps) {
            Tile tile = level.getTileOrNull(px + step[0], py + step[1]);
            if (tile == null || !tile.IsFree() || tile.isWater() || Math.abs(tile.floorHeight - here.floorHeight) > 0.3f) continue;
            if (level.checkEntityCollision(px + step[0] + 0.5f, py + step[1] + 0.5f, tile.floorHeight + 0.5f, 0.3f) != null) continue;
            player.x = px + step[0] + 0.5f;
            player.y = py + step[1] + 0.5f;
            player.z = tile.floorHeight + 0.5f;
            player.xa = 0f;
            player.ya = 0f;
            Main.log("back beside " + (main.peers().size() > 1 ? "the party" : "the other player") + ", at " + player.x + ", " + player.y + " in " + level.levelName + ": health " + player.hp + " of " + player.maxHp);
            return;
        }
        Main.log("back where " + (main.peers().size() > 1 ? "the party is" : "the other player is") + ", at " + player.x + ", " + player.y + " (nowhere free beside them): health " + player.hp + " of " + player.maxHp);
    }

    /** Ends the run as the game ends it for a death: the next tick finds no health, and it dies. */
    private void end(Game game, String why) {
        ending = true;
        endedGame = game;
        ears.off();
        reviving = 0f;
        target = null;
        blockedBy = null;
        inReach = false;
        giveBackHands(game.input);
        Player player = game.player;
        player.isSolid = true;
        player.inEditor = false;
        if (player.GetHeldItem() == null) player.doingHeldItemTransition = false;
        player.isDead = false;
        player.dyingAnimation = null;
        view = null;
        player.hp = 0;
        main.tell(why);
        Main.log("the run ends: " + why);
    }

    /** Host: when every player is knocked down or out, the run ends for everyone. */
    private void checkNobodyStanding(Game game) {
        List<Peer> peers = main.peers();
        if (ending || state == UP || peers.isEmpty()) return;
        for (Peer peer : peers) {
            if (!down(peer)) return;
        }
        StringBuilder rest = new StringBuilder();
        if (peers.size() == 1) {
            rest.append("the other ").append(name(stateOf(peers.get(0))));
        } else {
            for (Peer peer : peers) rest.append(rest.length() == 0 ? "" : ", ").append(peer).append(' ').append(name(stateOf(peer)));
        }
        Main.log("nobody is left standing: this player is " + name(state) + ", " + rest);
        main.send(Link.ALL_DOWN, new byte[0]);
        end(game, "Nobody is left standing: the run is over");
    }

    // Crawling

    /** Knocked down: the game's own movement keys, which it ignores while its player is down, move them at a crawl. */
    private void crawl(Game game, float delta) {
        Player player = game.player;
        keepDown(player);
        // Looking ahead along the floor, not into it, so the way to crawl stays in view.
        player.yrot = Math.max(-0.45f, Math.min(0.6f, player.yrot));
        GameInput input = game.input;
        float forward = 0f, side = 0f;
        boolean free = input != null && OverlayManager.instance != null && !OverlayManager.instance.shouldPauseGame()
                && (OverlayManager.instance.current() == null || !OverlayManager.instance.current().catchInput);
        if (free) {
            if (input.isMoveForwardPressed()) forward += 1f;
            if (input.isMoveBackwardsPressed()) forward -= 1f;
            if (input.isStrafeLeftPressed()) side += 1f;
            if (input.isStrafeRightPressed()) side -= 1f;
            if (input.isTurnLeftPressed()) player.rot += CRAWL_TURN * delta;
            if (input.isTurnRightPressed()) player.rot -= CRAWL_TURN * delta;
            if (input.usingGamepad && Player.controllerState != null) {
                forward -= Player.controllerState.controllerMove.y;
                side -= Player.controllerState.controllerMove.x;
            }
        }
        float length = (float) Math.hypot(forward, side);
        if (length > 1f) {
            forward /= length;
            side /= length;
        }
        // As the game turns its movement keys into motion (Player.tick): forward along the heading, side across.
        float speed = CRAWL_SPEED / 60f;   // tiles a tick of the game (a sixtieth of a second)
        double rot = player.rot;
        player.xa = (float) (side * Math.cos(rot) + forward * Math.sin(rot)) * speed;
        player.ya = (float) (forward * Math.cos(rot) - side * Math.sin(rot)) * speed;
        boolean moving = length > 0.05f;
        if (moving && !crawling) {
            crawling = true;
            crawlX = player.x;
            crawlY = player.y;
            crawlFor = 0f;
            Main.log("crawling from " + round(player.x) + ", " + round(player.y));
        } else if (moving) {
            crawlFor += delta;
        } else if (crawling) {
            stopCrawling(player);
        }
    }

    private void stopCrawling(Player player) {
        crawling = false;
        float distance = (float) Math.hypot(player.x - crawlX, player.y - crawlY);
        Main.log("stopped crawling at " + round(player.x) + ", " + round(player.y) + ": " + round(distance) + " tiles in " + round(crawlFor) + " s"
                + (crawlFor > 0.2f ? " (" + round(distance / crawlFor) + " tiles a second)" : ""));
    }

    // Watching

    /**
     * Out: whom to follow. The one followed so far while they are in the level and standing; else the standing
     * player nearest to where the view is now (to the body, when there is no view yet); null when nobody is.
     */
    private Peer whomToFollow(Player player) {
        if (following != null && main.peers().contains(following) && following.here() && !down(following)) return following;
        float fromX = watchFresh ? player.x : followX, fromY = watchFresh ? player.y : followY;
        Peer best = null;
        double nearest = Double.MAX_VALUE;
        for (Peer peer : main.peers()) {
            if (!peer.here() || down(peer)) continue;
            double away = Math.hypot(peer.x() - fromX, peer.y() - fromY);
            if (away < nearest) {
                nearest = away;
                best = peer;
            }
        }
        return best;
    }

    /** Whether this player can be watched: in this level, and standing. */
    private boolean watchable(Peer peer) {
        return peer.here() && !down(peer);
    }

    /** Out: the player to watch after a new press of attack (key, mouse or gamepad): the next by slot, round and round; null for no change. */
    private Peer nextToWatch(Game game) {
        GameInput input = game.input;
        boolean free = input != null && (OverlayManager.instance == null || (!OverlayManager.instance.shouldPauseGame()
                && (OverlayManager.instance.current() == null || !OverlayManager.instance.current().catchInput)));
        // With a menu open the press is the menu's, and so is one still held as it closes.
        boolean held = !free || input.isAttackPressed() || (Player.controllerState != null && Player.controllerState.attack);
        boolean pressed = held && !attackHeld && free;
        attackHeld = held;
        if (!pressed || following == null) return null;
        Peer first = null, after = null;
        for (Peer peer : main.peers()) {   // by slot
            if (peer == following || !watchable(peer)) continue;
            if (first == null) first = peer;
            if (after == null && peer.slot() > following.slot()) after = peer;
        }
        return after != null ? after : first;
    }

    /** Out: says once how to watch someone else, when there is someone else. */
    private void tellSwitch(Game game, float delta) {
        outFor += delta;
        if (switchTold || outFor < TELL_SWITCH || following == null) return;
        int others = 0;
        for (Peer peer : main.peers()) if (watchable(peer)) others++;
        if (others < 2) return;
        switchTold = true;
        main.tell("Watching " + following.name() + ". " + attackName(game.input) + ": watch someone else");
    }

    private static String attackName(GameInput input) {
        if (input != null && input.usingGamepad) return "Attack";
        Options options = Options.instance;
        if (options != null && options.mouseButton1Action == Actions.Action.ATTACK) return "Left click";
        if (options != null && options.mouseButton2Action == Actions.Action.ATTACK) return "Right click";
        Integer key = Actions.keyBindings.get(Actions.Action.ATTACK);
        String name = key == null ? null : ReadableKeys.keyNames.get(key);
        return name == null || name.isEmpty() ? "Attack" : name;
    }

    /**
     * Out: the view follows a standing player, a little behind and above them, as far back as the level is open: the
     * nearest at first, then whoever this player goes on to with attack.
     */
    private void watch(Game game, float delta) {
        Player player = game.player;
        player.isSolid = false;
        player.xa = 0f;
        player.ya = 0f;
        keepDown(player);
        float eyes = player.z + player.getStepUpValue() + player.eyeHeight;
        Peer next = nextToWatch(game);
        Peer whom = next != null ? next : whomToFollow(player);
        if (next != null) watchFresh = true;   // a cut, not a flight through the walls between them
        if (whom != following) {
            if (whom != null) {
                Main.log("out: watching " + (main.peers().size() > 1 ? whom.toString() : "the other player")
                        + (following != null ? " now (" + following + " is " + (main.peers().contains(following) ? name(stateOf(following)) : "gone") + ")" : ""));
                if (following != null) main.tell("Watching " + whom.name() + " now");
            } else {
                Main.log("out: nobody standing is in this level to watch; the view stays where it is");
            }
            following = whom;
        }
        tellSwitch(game, delta);
        if (whom == null) {
            // Nobody to follow (everyone standing is between levels): the view stays where it is.
            watchFresh = true;
            return;
        }
        // Where they are comes from their game twenty times a second, and their stand-in goes from one to the next; the
        // view follows more softly still. Their turning is followed more slowly than their walking: a player looks about
        // all the time, and the view goes round them at arm's length.
        Sprite shown = whom.standIn();
        float toAimX = shown == null ? whom.x() : shown.x, toAimY = shown == null ? whom.y() : shown.y, toAimZ = shown == null ? whom.z() : shown.z;
        boolean jump = watchFresh || Math.hypot(toAimX - aimX, toAimY - aimY) > 3f;
        if (jump) {
            aimX = toAimX;
            aimY = toAimY;
            aimZ = toAimZ;
            aimRot = whom.rot();
            java.util.Arrays.fill(speeds, 0f);
        } else {
            aimX = follow(aimX, toAimX, 0, 0.12f, delta);
            aimY = follow(aimY, toAimY, 1, 0.12f, delta);
            aimZ = follow(aimZ, toAimZ, 2, 0.15f, delta);
            aimRot = follow(aimRot, aimRot + angle(whom.rot() - aimRot), 3, 0.35f, delta);
        }
        // The mouse turns the view around the player followed (Player.rotateCamera works while down).
        orbit = angle(orbit + angle(player.rot - setRot));
        float wanted = aimRot + orbit;

        Level level = game.level;
        float ox = aimX, oy = aimY, oz = aimZ;
        float height = oz + player.eyeHeight + WATCH_LIFT;
        Tile theirs = level.getTileOrNull((int) Math.floor(ox), (int) Math.floor(oy));
        if (theirs != null) height = Math.max(theirs.floorHeight + 0.2f, Math.min(height, theirs.ceilHeight - 0.08f));
        // Behind them if the level is open there, else the nearest way round them that is. The way chosen last time is
        // kept while it still does, and straight behind only comes back once it has been open a while: taking whichever
        // was best each frame swung the view from side to side along a wall.
        float[] turns = {0f, 0.5f, -0.5f, 1f, -1f, 1.5f, -1.5f, 2f, -2f, 2.6f, -2.6f, (float) Math.PI};
        float straight = open(level, ox, oy, wanted, height);
        straightFor = straight >= WATCH_BACK - 0.25f ? straightFor + delta : 0f;
        if (jump || straightFor >= STRAIGHT_AFTER) watchTurnFrom = 0f;
        float back = open(level, ox, oy, wanted + watchTurnFrom, height);
        if (back < 0.9f) {
            float best = back + 0.3f, bestTurn = watchTurnFrom;
            for (float turn : turns) {
                float far = open(level, ox, oy, wanted + turn, height);
                if (far <= best) continue;
                best = far;
                bestTurn = turn;
                if (far >= 0.9f) break;
            }
            watchTurnFrom = bestTurn;
        }
        if (jump) {
            turnShown = watchTurnFrom;
            followZ = height;
        } else {
            turnShown = follow(turnShown, turnShown + angle(watchTurnFrom - turnShown), 4, 0.25f, delta);
            followZ = follow(followZ, height, 5, 0.15f, delta);
        }
        // In quickly where a wall is in the way, and never past the margin open() keeps from it; out again slowly.
        float around = wanted + turnShown;
        float room = open(level, ox, oy, around, height);
        backShown = jump ? room : Math.min(room + 0.1f, Math.max(0f, follow(backShown, room, 6, room < backShown ? 0.1f : 0.35f, delta)));
        watchFresh = false;
        followX = ox - (float) Math.sin(around) * backShown;
        followY = oy - (float) Math.cos(around) * backShown;
        // Looking at them, a little down at their middle; the mouse moves the view round them, not up and down.
        float apart = backShown, rot = around;
        player.rot = rot;
        setRot = rot;
        float pitch = (float) -Math.atan2(followZ - (oz - 0.1f), Math.max(0.3f, apart));
        player.yrot = Math.max(-1.2f, Math.min(0.3f, pitch));
        // The camera is at the body's eyes plus this (x, height, y), as GlRenderer adds it.
        watchAt.set(followX - player.x, followZ - eyes, followY - player.y);
    }

    /** A value going softly towards another, without overshooting: in about this many seconds, at any frame rate. */
    private float follow(float now, float to, int which, float seconds, float delta) {
        float omega = 2f / seconds, gone = (float) Math.exp(-omega * delta);
        float off = now - to, push = (speeds[which] + omega * off) * delta;
        speeds[which] = (speeds[which] - omega * push) * gone;
        return to + (off + push) * gone;
    }

    /** How far back from (x, y), away from the way the angle faces, the level is open at that height (up to WATCH_BACK, off the walls). */
    private static float open(Level level, float x, float y, float facing, float height) {
        float dx = (float) -Math.sin(facing), dy = (float) -Math.cos(facing);
        float clear = 0f, shut = -1f;
        for (float d = 0.1f; d <= WATCH_BACK + 0.001f; d += 0.1f) {
            if (!open(level, x + dx * d, y + dy * d, height)) {
                shut = d;
                break;
            }
            clear = d;
        }
        // To the place itself, not the tenth of a tile before it: in steps, the view would hop along a wall.
        for (int i = 0; shut > 0f && i < 6; i++) {
            float middle = (clear + shut) / 2f;
            if (open(level, x + dx * middle, y + dy * middle, height)) clear = middle;
            else shut = middle;
        }
        return Math.max(0f, clear - 0.1f);
    }

    private static boolean open(Level level, float px, float py, float height) {
        for (int corner = 0; corner < 4; corner++) {
            float cx = px + ((corner & 1) == 0 ? -0.12f : 0.12f), cy = py + ((corner & 2) == 0 ? -0.12f : 0.12f);
            Tile tile = level.getTileOrNull((int) Math.floor(cx), (int) Math.floor(cy));
            if (tile == null || !tile.IsFree() || tile.IsSolid() || tile.ceilHeight <= height + 0.06f || tile.floorHeight >= height - 0.15f) return false;
        }
        return true;
    }

    /** An angle brought into -pi..pi. */
    private static float angle(float radians) {
        double a = radians % (Math.PI * 2);
        if (a > Math.PI) a -= Math.PI * 2;
        if (a < -Math.PI) a += Math.PI * 2;
        return (float) a;
    }

    // Reviving

    /**
     * The knocked-down player a Use held now would revive: the one being revived while still in reach, else the
     * nearest in reach; null when none (or this player cannot revive anyone now).
     */
    private Peer reviveTarget(Player player) {
        if (state != UP || player.isDead) return null;
        if (target != null && inReviveReach(player, target)) return target;
        Peer best = null;
        double nearest = Double.MAX_VALUE;
        for (Peer peer : main.peers()) {
            if (!inReviveReach(player, peer)) continue;
            double away = Math.hypot(player.x - peer.x(), player.y - peer.y());
            if (away < nearest) {
                nearest = away;
                best = peer;
            }
        }
        return best;
    }

    private boolean inReviveReach(Player player, Peer peer) {
        return main.peers().contains(peer) && peer.here() && knocked(peer) && Math.hypot(player.x - peer.x(), player.y - peer.y()) <= REVIVE_REACH;
    }

    /**
     * Holding Use over a knocked-down player for three seconds gets them up; nothing else meanwhile. Only the first
     * to start counts: while that player's game says someone else is reviving them, holding Use here does nothing
     * but say so.
     */
    private void revive(Game game, float delta) {
        Player player = game.player;
        Peer whom = reviveTarget(player);
        if (whom != target && reviving > 0f && target != null) {
            Main.log("stopped reviving " + them(target) + " after " + round(reviving) + " s (" + them(target) + " is " + name(stateOf(target)) + ")");
            sendProgress(target, 0f);
            reviving = 0f;
        }
        target = whom;
        inReach = whom != null;
        // A Use press beside them is the revive's: the game uses nothing else with it.
        if (inReach && Use.pressed(game)) Use.consume(game);
        // Not with a menu open: menus no longer stop the game while connected (Menus), but the keys are theirs.
        boolean holding = inReach && useHeld(game) && Menus.free();
        // Someone else is already reviving them (their game says so): this player's revive does not count.
        Peer other = holding ? revivedBy(whom) : null;
        if (other != blockedBy) {
            if (other != null) Main.log((main.peers().size() > 1 ? other.toString() : "someone") + " is already reviving " + them(whom) + ": this player's revive does not count");
            blockedBy = other;
        }
        if (!holding || other != null) {
            if (reviving > 0f) {
                Main.log("stopped reviving after " + round(reviving) + " s" + (whom == null ? "" : other != null ? " (" + other + " is reviving " + them(whom) + ")" : ""));
                if (whom != null) sendProgress(whom, 0f);
            }
            reviving = 0f;
            giveBackHands(game.input);
            return;
        }
        holdBackHands(game);
        if (reviving == 0f) Main.log("reviving " + them(whom) + " (" + round(secondsLeft(whom)) + " s left)");
        reviving += delta;
        progressClock += delta;
        if (progressClock >= PROGRESS_EVERY || reviving == delta) sendProgress(whom, reviving);
        if (reviving < REVIVE_SECONDS) return;
        Main.log("revived " + them(whom) + " after " + round(reviving) + " s");
        reviving = 0f;
        giveBackHands(game.input);
        main.sendTo(whom, Link.REVIVE, new byte[0]);
        // Up as far as this game is concerned; their game confirms it (or says they had just run out).
        of(whom).state = UP;
        target = null;
        inReach = false;
        main.tell("You revived " + partner(whom));
    }

    private void sendProgress(Peer whom, float progress) {
        progressClock = 0f;
        main.sendTo(whom, Link.REVIVING, ByteBuffer.allocate(4).putFloat(progress).array());
    }

    /** Whether the Use key (or button) is held down, as the game reads it. */
    static boolean useHeld(Game game) {
        if (game.input != null && game.input.isActionRequested(Actions.Action.USE)) return true;
        return Player.controllerState != null && Player.controllerState.use;
    }

    /** Reviving: no attack, no items, no pack this frame; the keys held for them come back from the keyboard after. */
    private void holdBackHands(Game game) {
        Player player = game.player;
        GameInput input = game.input;
        player.attackCharge = 0f;
        if (Player.controllerState != null) Player.controllerState.attack = false;
        if (input == null) return;
        for (Actions.Action action : new Actions.Action[] {Actions.Action.ATTACK, Actions.Action.DROP}) {
            Integer key = Actions.keyBindings.get(action);
            if (key != null && key > 0 && key < input.keysDown.length && input.keysDown[key]) {
                input.keysDown[key] = false;
                if (!heldBack.contains(key, false)) heldBack.add(key);
            }
        }
        for (Actions.Action action : new Actions.Action[] {Actions.Action.INVENTORY, Actions.Action.ITEM_NEXT, Actions.Action.ITEM_PREVIOUS, Actions.Action.MAP}) {
            Integer key = Actions.keyBindings.get(action);
            if (key != null) while (input.keyEvents.removeValue(key)) {
                // every copy
            }
        }
        for (int key = 7; key <= 16; key++) {   // the number keys: the hotbar
            while (input.keyEvents.removeValue(key)) {
                // every copy
            }
        }
        Options options = Options.instance;
        Field[] flags = mouseFlags();
        if (options != null && flags != null) {
            Actions.Action[] buttons = {options.mouseButton1Action, options.mouseButton2Action, options.mouseButton3Action};
            for (int i = 0; i < 3; i++) {
                if (buttons[i] != Actions.Action.ATTACK) continue;
                setFlag(flags[i], input);
                setFlag(flags[3 + i], input);
            }
            setFlag(flags[6], input);
            setFlag(flags[7], input);
        }
    }

    private void giveBackHands(GameInput input) {
        if (heldBack.size == 0) return;
        if (input != null) {
            for (Integer key : heldBack) {
                if (key > 0 && key < input.keysDown.length) input.keysDown[key] = Gdx.input.isKeyPressed(key);
            }
        }
        heldBack.clear();
    }

    /** GameInput's mouse buttons held and newly pressed, and the wheel: private, so found by name once. */
    private static Field[] mouseFlags() {
        if (mouseFlags != null) return mouseFlags.length == 0 ? null : mouseFlags;
        String[] names = {"isPressedMouse1", "isPressedMouse2", "isPressedMouse3", "newlyPressedMouse1", "newlyPressedMouse2", "newlyPressedMouse3",
            "newlyMouseScrollUp", "newlyMouseScrollDown"};
        try {
            Field[] found = new Field[names.length];
            for (int i = 0; i < names.length; i++) {
                found[i] = GameInput.class.getDeclaredField(names[i]);
                found[i].setAccessible(true);
            }
            mouseFlags = found;
        } catch (Throwable problem) {
            Main.log("cannot hold the mouse back while reviving: " + problem);
            mouseFlags = new Field[0];
            return null;
        }
        return mouseFlags;
    }

    private static void setFlag(Field field, GameInput input) {
        try {
            field.setBoolean(input, false);
        } catch (Throwable ignored) {
            // left as it is
        }
    }

    // What is shown

    /** Every other player's stand-in as their state has it: lying and darker when knocked down, not shown when out. */
    private void showStandIns() {
        for (Peer peer : main.peers()) {
            Sprite standIn = peer.standIn();
            if (standIn == null) continue;
            byte theirs = stateOf(peer);
            if (theirs == OUT) {
                standIn.hidden = true;
            } else if (theirs == KNOCKED) {
                // Lying on the floor (Main's Figure shows the game's own frame for it), and darker.
                standIn.hidden = false;
                standIn.color = downTint;
            } else if (standIn.color == downTint || standIn.hidden) {
                standIn.hidden = false;
                standIn.color = Color.WHITE;
            }
        }
    }

    /**
     * One line on screen for the state of things, refreshed often so it neither stacks up nor flickers. That somebody
     * is out is said once, when it happens: nothing can be done about it, so it is not said again.
     */
    private void status(float delta) {
        statusClock += delta;
        String text = null;
        boolean many = main.peers().size() > 1;
        if (state == KNOCKED) {
            int seconds = (int) Math.ceil(Math.max(0f, left));
            text = paused ? "Being revived" + (many && reviver != null ? " by " + reviver.name() : "") + ": " + percent(beingRevived) + "%\n" + seconds + " s left (stopped)"
                    : "You are down: " + seconds + " s left\nCrawl with the move keys; " + (many ? "the others" : "your partner") + " can revive you";
        } else if (reviving > 0f && target != null) {
            text = "Reviving " + partner(target) + ": " + percent(reviving) + "%";
        } else if (blockedBy != null && target != null) {
            text = blockedBy.name() + " is already reviving " + partner(target);
        } else if (state == UP && anyKnocked()) {
            // The one to go to: in reach first, else the nearest knocked down; said with who is reviving them.
            Peer down = target != null ? target : nearestKnocked();
            Peer by = revivedBy(down);
            if (down != null && by != null) {
                text = Partner(down) + " is down: " + by.name() + " is reviving them";
            } else if (down != null) {
                int more = 0;
                for (Peer peer : main.peers()) if (peer != down && knocked(peer)) more++;
                text = Partner(down) + " is down: " + (int) Math.ceil(Math.max(0f, secondsLeft(down))) + " s left" + (more > 0 ? " (and " + more + " more)" : "")
                        + "\nStand over them and hold " + useKey() + " for " + (int) REVIVE_SECONDS + " seconds";
            }
        }
        if (text != null && statusClock >= STATUS_EVERY) {
            statusClock = 0f;
            Game.ShowMessage(text, 0.5f);
        }
    }

    /** The knocked-down player nearest to this one in the level, else any knocked down; null when none. */
    private Peer nearestKnocked() {
        Player player = Game.instance == null ? null : Game.instance.player;
        Peer best = null;
        double nearest = Double.MAX_VALUE;
        for (Peer peer : main.peers()) {
            if (!knocked(peer)) continue;
            double away = player == null || !peer.here() ? Double.MAX_VALUE / 2 : Math.hypot(player.x - peer.x(), player.y - peer.y());
            if (best == null || away < nearest) {
                nearest = away;
                best = peer;
            }
        }
        return best;
    }

    /** For the log: "the other player" with two players, else who ("player 2 (Ben)"). */
    private String them(Peer peer) {
        return main.peers().size() > 1 ? String.valueOf(peer) : "the other player";
    }

    /** On screen: "your partner" with two players, else their name. */
    private String partner(Peer peer) {
        return main.peers().size() > 1 ? peer.name() : "your partner";
    }

    private String Partner(Peer peer) {
        return main.peers().size() > 1 ? peer.name() : "Your partner";
    }

    private String slotName(int slot) {
        if (slot == main.mySlot()) return "this player";
        Peer peer = main.peer(slot);
        return peer == null ? "player " + slot : peer.toString();
    }

    private static String useKey() {
        Integer key = Actions.keyBindings.get(Actions.Action.USE);
        String name = key == null ? null : ReadableKeys.keyNames.get(key);
        return name == null || name.isEmpty() ? "Use" : name;
    }

    private static int percent(float seconds) {
        return Math.min(100, (int) (100f * seconds / REVIVE_SECONDS));
    }

    private void sendState() {
        stateClock = 0f;
        ByteBuffer body = ByteBuffer.allocate(12);
        body.put(state).putFloat(Math.max(0f, left)).putFloat(allowed).put((byte) Math.min(127, timesDown)).put((byte) (paused ? 1 : 0));
        // Who is reviving this player (from protocol 5; after the old fields, which a reader that stops there keeps).
        body.put((byte) (paused && reviver != null ? reviver.slot() : NOBODY));
        main.send(Link.DOWNED, body.array());
    }

    static String name(byte state) {
        return state == KNOCKED ? "knocked down" : state == OUT ? "out" : "up";
    }

    /** A fall to the floor, as the game's own death has, that holds its last pose instead of ending. */
    private static LerpedAnimation lying() {
        Vector3 lying = new Vector3(0f, -0.3f, 0.1f), turned = new Vector3(0f, 0f, 40f);
        Array<LerpFrame> frames = new Array<LerpFrame>();
        frames.add(new LerpFrame(new Vector3(), new Vector3(), 275f));
        frames.add(new LerpFrame(lying, turned, 1e9f));
        frames.add(new LerpFrame(new Vector3(lying), new Vector3(turned), 10f));
        LerpedAnimation animation = new LerpedAnimation(frames);
        animation.play(6f, Interpolation.pow4In);
        return animation;
    }

    /**
     * Out: from where the eyes are now to the watching place over about a second, then held there for a month.
     * The last two frames share watchAt and watchTurn, which watch() sets every frame.
     */
    private LerpedAnimation watching(Player player) {
        LerpedAnimation before = player.dyingAnimation;
        Vector3 fromAt = before == null ? new Vector3() : new Vector3(before.curTransform);
        Vector3 fromTurn = before == null ? new Vector3() : new Vector3(before.curRotation);
        watchAt.set(fromAt);
        watchTurn.set(0f, 0f, 0f);
        watchFresh = true;
        orbit = 0f;
        watchTurnFrom = 0f;
        setRot = player.rot;
        Array<LerpFrame> frames = new Array<LerpFrame>();
        frames.add(new LerpFrame(fromAt, fromTurn, 60f));
        frames.add(new LerpFrame(watchAt, watchTurn, 1e9f));
        frames.add(new LerpFrame(watchAt, watchTurn, 10f));
        LerpedAnimation animation = new LerpedAnimation(frames);
        animation.play(1f, Interpolation.smooth);
        return animation;
    }

    private static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
