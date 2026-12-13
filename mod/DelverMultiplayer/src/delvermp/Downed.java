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
 * and above the other player, as far back as the level is open, looking the way they look (the mouse turns
 * the view around them). The body stays where the time ran out, made not solid (Entity.isSolid) so nothing
 * steps on it, bumps into it or finds it, and with Player.inEditor set (the game's switch that stops the
 * player picking up or touching what it walks into). It is kept in the level, on the floor where it was,
 * because that is where every part of the game and the mod expects a player to be: the host's level sent to
 * a joiner carries the host's position, the joiner's position goes to the host twenty times a second, and a
 * save holds it. The host's monsters already go for the other player while this one is down (Monsters asks
 * meDown), the joiner's position counts for nothing on the host while they are down (Monsters and Fixtures
 * ask otherDown), and the dead body takes no damage.
 *
 * isSolid and inEditor are saved with a player, so they are put back before anything saves one: on getting
 * up, in Characters.write for a character sent while down, and when the host's game takes the party to
 * another floor while the host is out (PartyStairs, through goWithParty), in which case the host is up again
 * before the game saves. The weapon in hand is held low (the game's own item-change transition, held at its
 * start) and rises when the player is up.
 *
 * Each game owns its own player: it counts down, says when that player goes down, runs out or gets up, and
 * says how long is left. The host decides when nobody is left standing, and tells the joiner.
 */
final class Downed extends Feature {
    static final float REVIVE_SECONDS = 3f;
    /** How near the other player a reviver must stand, in tiles (about where the game lets you use things). */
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
    private static final float STATUS_EVERY = 0.1f, REMIND_EVERY = 15f;
    /** Out: the view sits this far behind the other player (at most) and this far above their eyes. */
    private static final float WATCH_BACK = 1.4f, WATCH_LIFT = 0.2f;
    /** Turning with the keys while knocked down, radians a second. */
    private static final float CRAWL_TURN = 2f;

    // This player
    private byte state = UP;
    private float left, allowed;
    /** Knock-downs of this character in this run, and which character that is (its Player.randomSeed). */
    private int timesDown;
    private float countFor = Float.NaN;
    /** The level this player ran out of time in. */
    private Level outIn;
    /** The revive the other game last reported (seconds held), and how long ago it said so. */
    private float beingRevived, sinceRevivedWord = 99f;
    private boolean paused;
    /** Back for a new floor: stand beside the other player once the level is shared. */
    private boolean returning;

    // The other player
    private byte otherState = UP;
    private float otherLeft, otherAllowed;
    private int otherTimes;
    private boolean otherPaused;

    /** The run is ending (nobody was left standing); nothing more is caught in that game. */
    private boolean ending;
    private Game endedGame;
    /** Seconds the Use key has been held over the knocked-down other player; 0 when not reviving. */
    private float reviving;
    private boolean inReach;
    private float stateClock, progressClock, statusClock, remindClock;
    private int lastWhole = -1, otherLastWhole = -1;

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

    /** For the stand-in of a knocked-down player: darker. */
    private final Color downTint = new Color(0.6f, 0.2f, 0.2f, 1f);

    // What other features and the tests may ask. meDown and otherDown mean "leave this player alone".

    /** Whether this game's player is knocked down or out. */
    boolean meDown() {
        return state != UP;
    }

    /** Whether the other player is knocked down or out, as far as this game knows. */
    @Deprecated   // stand-in until the feature is converted: down(peer)
    boolean otherDown() {
        return otherState != UP;
    }

    boolean anyDown() {
        return meDown() || otherDown();
    }

    boolean meKnocked() {
        return state == KNOCKED;
    }

    boolean meOut() {
        return state == OUT;
    }

    @Deprecated   // stand-in until the feature is converted: knocked(peer)
    boolean otherKnocked() {
        return otherState == KNOCKED;
    }

    @Deprecated   // stand-in until the feature is converted: out(peer)
    boolean otherOut() {
        return otherState == OUT;
    }

    /** Whether a player is knocked down and can still be revived (the stairs stay shut). */
    boolean anyKnocked() {
        return meKnocked() || otherKnocked();
    }

    // The same of one other player (protocol 5). Until this feature is converted, only the first other player
    // (main.firstPeer()) is known here; every other player reads as up.

    /** Whether this player is knocked down or out ("leave them alone"), as far as this game knows. */
    boolean down(Peer peer) {
        return peer != null && peer == main.firstPeer() && otherDown();
    }

    /** Whether this player is knocked down (can still be revived). */
    boolean knocked(Peer peer) {
        return peer != null && peer == main.firstPeer() && otherKnocked();
    }

    /** Whether this player is out until the next floor. */
    boolean out(Peer peer) {
        return peer != null && peer == main.firstPeer() && otherOut();
    }

    /** Seconds this player has left to be revived in (knocked down); 0 when not known. */
    float secondsLeft(Peer peer) {
        return peer != null && peer == main.firstPeer() ? otherLeft : 0f;
    }

    /** Seconds the Use key has been held over the knocked-down other player; 0 when not reviving. */
    float reviving() {
        return reviving;
    }

    /** Seconds this player has left to be revived in (knocked down), and had in all. */
    float secondsLeft() {
        return left;
    }

    float secondsAllowed() {
        return allowed;
    }

    @Deprecated   // stand-in until the feature is converted: secondsLeft(peer)
    float otherSecondsLeft() {
        return otherLeft;
    }

    int timesDown() {
        return timesDown;
    }

    /**
     * Whether a Use press now is a revive's: this player stands in reach of their knocked-down partner. (As of
     * the last frame: this feature runs after the ones that ask.) They leave the press alone, so that it
     * picks nothing up and opens nothing.
     */
    boolean reviveInReach() {
        return inReach;
    }

    /** Whether this feature has something on screen all the time now (other features keep theirs back). */
    boolean showing() {
        return state == KNOCKED || reviving > 0f || (state == UP && otherState == KNOCKED);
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
            state = otherState = UP;
        }
        Player player = game.player;
        count(player);
        float delta = Gdx.graphics.getDeltaTime();
        if (state == UP && player.hp <= 0 && !player.isDead) knockDown(game);
        if (state == KNOCKED) countDown(game, delta);
        if (state == KNOCKED) crawl(game, delta);
        else if (state == OUT) watch(game, together, delta);
        revive(game, together, delta);
        showStandIn();
        status(delta);

        stateClock += delta;
        if (stateClock >= (state == KNOCKED ? STATE_EVERY_DOWN : STATE_EVERY)) sendState();
        if (main.hosting()) checkNobodyStanding(game);
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type == Link.DOWNED) {
            byte was = otherState;
            otherState = body.remaining() > 0 ? body.get() : UP;
            if (body.remaining() >= 10) {
                otherLeft = body.getFloat();
                otherAllowed = body.getFloat();
                otherTimes = body.get();
                otherPaused = body.get() != 0;
            }
            if (otherState == KNOCKED && was != KNOCKED) {
                otherLastWhole = -1;
                Main.log("the other player is knocked down (their knock-down " + otherTimes + " this run): " + round(otherAllowed) + " s to revive them");
                Audio.playSound("sfx_death.mp3", 0.3f);
            }
            if (otherState == KNOCKED) {
                int whole = (int) Math.ceil(otherLeft);
                if (whole != otherLastWhole) {
                    otherLastWhole = whole;
                    Main.log("the other player is down: " + whole + " s left" + (otherPaused ? " (stopped: a revive is in progress)" : ""));
                }
            }
            if (otherState == OUT && was != OUT) {
                remindClock = 0f;
                main.tell("Your partner ran out of time: they will be back at the next floor");
            }
            if (otherState == UP && was != UP) main.tell(was == OUT ? "Your partner is back" : "Your partner is back up");
            if (main.hosting()) checkNobodyStanding(game);
            return true;
        }
        if (type == Link.REVIVING) {
            float progress = body.remaining() >= 4 ? body.getFloat() : 0f;
            if (state != KNOCKED) return true;
            if (progress > 0f && beingRevived == 0f) Main.log("being revived");
            if (progress == 0f && beingRevived > 0f) Main.log("the revive stopped at " + round(beingRevived) + " s: it starts over");
            beingRevived = progress;
            sinceRevivedWord = 0f;
            return true;
        }
        if (type == Link.REVIVE) {
            if (state == KNOCKED && !ending) getUp(game, "You were revived");
            else sendState();
            return true;
        }
        if (type == Link.ALL_DOWN) {
            if (!ending) end(game, "Nobody is left standing: the run is over");
            return true;
        }
        return false;
    }

    @Override
    void levelShared(Game game) {
        Player player = game.player;
        // Out: back when the party is on another floor. The joiner is given a level only for that (a joiner
        // who leaves is up again before rejoining); the host's level may also be sent again for a joiner.
        if (state == OUT && (!main.hosting() || game.level != outIn)) {
            getUp(game, "You are back with the party");
            standBeside(game);
        } else if (returning && state == UP) {
            standBeside(game);
        }
        returning = false;
        // The other player was out on the floor this one left: they come back on this one.
        if (otherState == OUT && main.hosting() && game.level != outIn) otherState = UP;
        if (player != null) sendState();
    }

    @Override
    void stopped() {
        otherState = UP;
        otherPaused = false;
        inReach = false;
        if (reviving > 0f) Main.log("stopped reviving: the other player is gone");
        reviving = 0f;
        returning = false;
        Game game = Game.instance;
        if (game != null && game.input != null) giveBackHands(game.input);
        // Nobody is left to revive this player or to follow, and a player who leaves keeps their character
        // (RULES.md, "Leaving"), so this game's player is not left lying there for good: they get up.
        if (state != UP && !ending && game != null && game.player != null && !game.gameOver) {
            getUp(game, state == OUT ? "Nobody is left to follow: you get up" : "Nobody is left to revive you: you get up");
        }
    }

    /** Host, out: the party is going to another floor through what the other player stands at. This player goes too, up again. */
    void goWithParty(Game game) {
        if (state != OUT) return;
        Player player = game.player;
        // Where the party leaves from (a warp keeps it as the way back).
        player.x = main.otherX();
        player.y = main.otherY();
        player.z = main.otherZ();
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
        paused = false;
        reviving = 0f;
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

    private void countDown(Game game, float delta) {
        sinceRevivedWord += delta;
        boolean nowPaused = beingRevived > 0f && sinceRevivedWord < PAUSE_HOLD;
        if (nowPaused != paused) {
            paused = nowPaused;
            Main.log(paused ? "the countdown stops at " + round(left) + " s: a revive is in progress" : "the countdown runs again from " + round(left) + " s");
            if (!paused) beingRevived = 0f;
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
        outIn = game.level;
        beingRevived = 0f;
        paused = false;
        if (crawling) stopCrawling(player);
        player.isSolid = false;
        player.xa = 0f;
        player.ya = 0f;
        view = watching(player);
        player.dyingAnimation = view;
        player.yrot = -0.25f;
        keepDown(player);
        remindClock = 0f;
        sendState();
        main.tell("Out of time: you will be back at the next floor");
        Main.log("out of time after knock-down " + timesDown + ": out until the next floor; the body stays at " + round(player.x) + ", " + round(player.y)
                + " in " + game.level.levelName + ", not solid, touching nothing");
    }

    private void getUp(Game game, String why) {
        Player player = game.player;
        byte was = state;
        if (crawling) stopCrawling(player);
        state = UP;
        left = 0f;
        beingRevived = 0f;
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

    /** Back for a new floor: one free tile beside where the other player is (or, for the host, will be put). */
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
            Main.log("back beside the other player, at " + player.x + ", " + player.y + " in " + level.levelName + ": health " + player.hp + " of " + player.maxHp);
            return;
        }
        Main.log("back where the other player is, at " + player.x + ", " + player.y + " (nowhere free beside them): health " + player.hp + " of " + player.maxHp);
    }

    /** Ends the run as the game ends it for a death: the next tick finds no health, and it dies. */
    private void end(Game game, String why) {
        ending = true;
        endedGame = game;
        reviving = 0f;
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

    private void checkNobodyStanding(Game game) {
        if (ending || state == UP || otherState == UP) return;
        Main.log("nobody is left standing: this player is " + name(state) + ", the other " + name(otherState));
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

    /** Out: the view follows the other player, a little behind and above them, as far back as the level is open. */
    private void watch(Game game, boolean together, float delta) {
        Player player = game.player;
        player.isSolid = false;
        player.xa = 0f;
        player.ya = 0f;
        keepDown(player);
        float eyes = player.z + player.getStepUpValue() + player.eyeHeight;
        if (!together) {
            // Nobody to follow (the other player is between levels): the view stays where it is.
            watchFresh = true;
            return;
        }
        // The mouse turns the view around the other player (Player.rotateCamera works while down).
        orbit = angle(orbit + angle(player.rot - setRot));
        float wanted = main.otherRot() + orbit;

        Level level = game.level;
        float ox = main.otherX(), oy = main.otherY();
        float height = main.otherZ() + player.eyeHeight + WATCH_LIFT;
        Tile theirs = level.getTileOrNull((int) Math.floor(ox), (int) Math.floor(oy));
        if (theirs != null) height = Math.max(theirs.floorHeight + 0.2f, Math.min(height, theirs.ceilHeight - 0.08f));
        // Behind them if the level is open there, else the nearest way round them that is (the same as last
        // time while it still is, so the view does not swing about).
        float chosen = 0f, back = -1f, best = -1f, bestTurn = 0f;
        float[] turns = {0f, 0.5f, -0.5f, 1f, -1f, 1.5f, -1.5f, 2f, -2f, 2.6f, -2.6f, (float) Math.PI};
        float straight = open(level, ox, oy, wanted, height);
        if (straight >= WATCH_BACK - 0.25f) {
            chosen = 0f;
            back = straight;
        } else {
            float again = open(level, ox, oy, wanted + watchTurnFrom, height);
            if (again >= 0.9f) {
                chosen = watchTurnFrom;
                back = again;
            }
            for (int i = 0; back < 0f && i < turns.length; i++) {
                float far = i == 0 ? straight : open(level, ox, oy, wanted + turns[i], height);
                if (far >= 0.9f) {
                    chosen = turns[i];
                    back = far;
                } else if (far > best) {
                    best = far;
                    bestTurn = turns[i];
                }
            }
            if (back < 0f) {
                chosen = bestTurn;
                back = Math.max(0f, best);
            }
        }
        watchTurnFrom = chosen;
        float around = wanted + chosen;
        float x = ox - (float) Math.sin(around) * back, y = oy - (float) Math.cos(around) * back;
        boolean jump = Math.hypot(x - followX, y - followY) > 3f;
        if (watchFresh || jump) {
            followX = x;
            followY = y;
            followZ = height;
            watchFresh = false;
        } else {
            float ease = Math.min(1f, delta * 6f);
            followX += (x - followX) * ease;
            followY += (y - followY) * ease;
            followZ += (height - followZ) * ease;
        }
        // Looking at them, a little down at their middle; the mouse moves the view round them, not up and down.
        float toX = ox - followX, toY = oy - followY, apart = (float) Math.hypot(toX, toY);
        float rot = apart > 0.1f ? (float) Math.atan2(toX, toY) : around;
        player.rot = rot;
        setRot = rot;
        float pitch = (float) -Math.atan2(followZ - (main.otherZ() - 0.1f), Math.max(0.3f, apart));
        player.yrot = Math.max(-1.2f, Math.min(0.3f, pitch));
        // The camera is at the body's eyes plus this (x, height, y), as GlRenderer adds it.
        watchAt.set(followX - player.x, followZ - eyes, followY - player.y);
    }

    /** How far back from (x, y), away from the way the angle faces, the level is open at that height (up to WATCH_BACK, off the walls). */
    private static float open(Level level, float x, float y, float facing, float height) {
        float dx = (float) -Math.sin(facing), dy = (float) -Math.cos(facing);
        float clear = 0f;
        for (float d = 0.1f; d <= WATCH_BACK + 0.001f; d += 0.1f) {
            float px = x + dx * d, py = y + dy * d;
            boolean ok = true;
            for (int corner = 0; corner < 4 && ok; corner++) {
                float cx = px + ((corner & 1) == 0 ? -0.12f : 0.12f), cy = py + ((corner & 2) == 0 ? -0.12f : 0.12f);
                Tile tile = level.getTileOrNull((int) Math.floor(cx), (int) Math.floor(cy));
                ok = tile != null && tile.IsFree() && !tile.IsSolid() && tile.ceilHeight > height + 0.06f && tile.floorHeight < height - 0.15f;
            }
            if (!ok) break;
            clear = d;
        }
        return Math.max(0f, clear - 0.1f);
    }

    /** An angle brought into -pi..pi. */
    private static float angle(float radians) {
        double a = radians % (Math.PI * 2);
        if (a > Math.PI) a -= Math.PI * 2;
        if (a < -Math.PI) a += Math.PI * 2;
        return (float) a;
    }

    // Reviving

    /** Holding Use over the knocked-down other player for three seconds gets them up; nothing else meanwhile. */
    private void revive(Game game, boolean together, float delta) {
        Player player = game.player;
        inReach = together && otherState == KNOCKED && state == UP && !player.isDead
                && Math.hypot(player.x - main.otherX(), player.y - main.otherY()) <= REVIVE_REACH;
        // A Use press beside them is the revive's: the game uses nothing else with it.
        if (inReach && Use.pressed(game)) Use.consume(game);
        // Not with a menu open: menus no longer stop the game while connected (Menus), but the keys are theirs.
        boolean holding = inReach && useHeld(game) && Menus.free();
        if (!holding) {
            if (reviving > 0f) {
                Main.log("stopped reviving after " + round(reviving) + " s" + (otherState != KNOCKED ? " (the other player is " + name(otherState) + ")" : ""));
                sendProgress(0f);
            }
            reviving = 0f;
            giveBackHands(game.input);
            return;
        }
        holdBackHands(game);
        if (reviving == 0f) Main.log("reviving the other player (" + round(otherLeft) + " s left)");
        reviving += delta;
        progressClock += delta;
        if (progressClock >= PROGRESS_EVERY || reviving == delta) sendProgress(reviving);
        if (reviving < REVIVE_SECONDS) return;
        Main.log("revived the other player after " + round(reviving) + " s");
        reviving = 0f;
        giveBackHands(game.input);
        main.send(Link.REVIVE, new byte[0]);
        // Up as far as this game is concerned; their game confirms it (or says they had just run out).
        otherState = UP;
        main.tell("You revived your partner");
    }

    private void sendProgress(float progress) {
        progressClock = 0f;
        main.send(Link.REVIVING, ByteBuffer.allocate(4).putFloat(progress).array());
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

    private void showStandIn() {
        Sprite standIn = main.standIn();
        if (standIn == null) return;
        if (otherState == OUT) {
            standIn.hidden = true;
        } else if (otherState == KNOCKED) {
            // Lying on the floor (Main's Figure shows the game's own frame for it), and darker.
            standIn.hidden = false;
            standIn.color = downTint;
        } else if (standIn.color == downTint || standIn.hidden) {
            standIn.hidden = false;
            standIn.color = Color.WHITE;
        }
    }

    /** One line on screen for the state of things, refreshed often so it neither stacks up nor flickers. */
    private void status(float delta) {
        statusClock += delta;
        remindClock += delta;
        String text = null;
        if (state == KNOCKED) {
            int seconds = (int) Math.ceil(Math.max(0f, left));
            text = paused ? "Being revived: " + percent(beingRevived) + "%\n" + seconds + " s left (stopped)"
                    : "You are down: " + seconds + " s left\nCrawl with the move keys; your partner can revive you";
        } else if (reviving > 0f) {
            text = "Reviving your partner: " + percent(reviving) + "%";
        } else if (state == UP && otherState == KNOCKED) {
            text = "Your partner is down: " + (int) Math.ceil(Math.max(0f, otherLeft)) + " s left\nStand over them and hold " + useKey() + " for "
                    + (int) REVIVE_SECONDS + " seconds";
        } else if (remindClock >= REMIND_EVERY && (state == OUT || (state == UP && otherState == OUT))) {
            remindClock = 0f;
            Game.ShowMessage(state == OUT ? "You are out: you will be back at the next floor"
                    : "Your partner is out: they will be back at the next floor", 3f);
            return;
        }
        if (text != null && statusClock >= STATUS_EVERY) {
            statusClock = 0f;
            Game.ShowMessage(text, 0.5f);
        }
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
        ByteBuffer body = ByteBuffer.allocate(11);
        body.put(state).putFloat(Math.max(0f, left)).putFloat(allowed).put((byte) Math.min(127, timesDown)).put((byte) (paused ? 1 : 0));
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
