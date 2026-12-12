package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.gfx.animation.lerp3d.LerpFrame;
import com.interrupt.dungeoneer.gfx.animation.lerp3d.LerpedAnimation;
import com.interrupt.dungeoneer.input.Actions;

import java.nio.ByteBuffer;

/**
 * A player who runs out of health is downed where they fell instead of dying, and the other player can
 * revive them by standing over them and holding Use for three seconds. When every player is down at once
 * the run ends, in both games, as an ordinary death does.
 *
 * The game kills its player in its own tick: the first thing Game.tick does is "health at or below zero
 * and not yet dead: die", and once the dying animation has finished it ends the run and deletes the save.
 * This feature runs before that tick every frame, after everything else in the mod that can hurt the
 * player (it is last on Main's list), so it sees the fall to zero first. Every other way health reaches
 * zero (monsters, traps, arrows, poison, lava) happens inside a tick, after that tick's check, so it is seen
 * here at the start of the next frame.
 *
 * Downed uses the game's own "dead" switch, with a fall the game never finishes: Player.isDead stops all
 * movement, attacks, use and inventory input, and makes the player take no damage (so nobody bleeds out);
 * the game ends the run only when isDead is set and the dying animation has stopped playing, and the one
 * given here holds its pose for years. Health is kept at 1, so a save made while downed loads alive.
 *
 * Each game owns its own player: it says when that player goes down or gets up. The host decides when
 * everyone is down, and tells the joiner, so the two games always agree.
 */
final class Downed extends Feature {
    static final float REVIVE_SECONDS = 3f;
    /** How near the other player a reviver must stand, in tiles (about where the game lets you use things). */
    static final float REVIVE_REACH = 1.25f;
    private static final float STATE_EVERY = 1f;
    private static final float REMIND_EVERY = 4f;

    private boolean down;
    /** The other player is down: as their game last said, or up because this game has just revived them. */
    private boolean otherDown;
    /** The run is ending (everyone was down); nothing more is caught. */
    private boolean ending;
    private float reviving;
    private float stateClock, remindClock;
    /** For the stand-in of a downed player: darker and lower, as if lying down. */
    private final Color downTint = new Color(0.6f, 0.2f, 0.2f, 1f);

    /** Whether this game's player is down. */
    boolean meDown() {
        return down;
    }

    /** Whether the other player is down, as far as this game knows. */
    boolean otherDown() {
        return otherDown;
    }

    boolean anyDown() {
        return down || otherDown;
    }

    /** Seconds the Use key has been held over the downed other player; 0 when not reviving. */
    float reviving() {
        return reviving;
    }

    @Override
    void frame(Game game, boolean together) {
        if (ending || game.gameOver) return;
        Player player = game.player;
        if (!down && player.hp <= 0 && !player.isDead) fall(game);
        if (down) lie(player);
        revive(game, together);
        showStandIn();

        stateClock += Gdx.graphics.getDeltaTime();
        if (stateClock >= STATE_EVERY) sendState();
        remindClock += Gdx.graphics.getDeltaTime();
        if (remindClock >= REMIND_EVERY) {
            remindClock = 0f;
            if (down) Game.ShowMessage("You are down: the other player can revive you", 2f);
            else if (otherDown && reviving == 0f) Game.ShowMessage("The other player is down: stand over them and hold Use", 2f);
        }
        if (main.hosting()) checkEveryoneDown(game);
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type == Link.DOWNED) {
            boolean was = otherDown;
            otherDown = body.remaining() > 0 && body.get() != 0;
            if (otherDown && !was) main.tell("The other player is down! Stand over them and hold Use for 3 seconds");
            if (!otherDown && was) main.tell("The other player is back up");
            if (main.hosting()) checkEveryoneDown(game);
            return true;
        }
        if (type == Link.REVIVE) {
            if (down && !ending) getUp(game, "You were revived");
            else sendState();
            return true;
        }
        if (type == Link.ALL_DOWN) {
            if (!ending) end(game, "Everyone is down: the run is over");
            return true;
        }
        return false;
    }

    @Override
    void levelShared(Game game) {
        sendState();
    }

    @Override
    void stopped() {
        otherDown = false;
        reviving = 0f;
        Game game = Game.instance;
        // Nobody is left to revive this player, and a player who leaves keeps their character (RULES.md,
        // "Leaving"), so this game's player is not left lying there for good: they get up.
        if (down && !ending && game != null && game.player != null && !game.gameOver) {
            getUp(game, "The other player left: you get up");
        }
    }

    private void fall(Game game) {
        Player player = game.player;
        int was = player.hp;
        down = true;
        reviving = 0f;
        player.isDead = true;
        player.dyingAnimation = lying();
        player.attackCharge = 0f;
        player.hp = 1;
        Audio.playSound("sfx_death.mp3", 0.6f);
        sendState();
        main.tell("You are down! The other player can revive you");
        Main.log("downed (health was " + was + " of " + player.maxHp + "); the save is kept");
    }

    /** Keeps a downed player down: where they fell, alive to the game, the fall never finished. */
    private void lie(Player player) {
        player.isDead = true;
        if (player.hp < 1) player.hp = 1;
        player.xa = 0f;
        player.ya = 0f;
        if (player.dyingAnimation == null || !player.dyingAnimation.playing) player.dyingAnimation = lying();
    }

    private void getUp(Game game, String why) {
        Player player = game.player;
        down = false;
        player.isDead = false;
        player.dyingAnimation = null;
        player.hp = Math.max(1, player.maxHp / 4);
        sendState();
        main.tell(why);
        Main.log("up again: health " + player.hp + " of " + player.maxHp);
    }

    /** Ends the run as the game ends it for a death: the next tick finds no health, and it dies. */
    private void end(Game game, String why) {
        ending = true;
        reviving = 0f;
        Player player = game.player;
        player.isDead = false;
        player.dyingAnimation = null;
        player.hp = 0;
        main.tell(why);
        Main.log("the run ends: " + why);
    }

    private void checkEveryoneDown(Game game) {
        if (ending || !down || !otherDown) return;
        main.send(Link.ALL_DOWN, new byte[0]);
        end(game, "Everyone is down: the run is over");
    }

    /** Holding Use over the downed other player for three seconds gets them up. */
    private void revive(Game game, boolean together) {
        Player player = game.player;
        boolean holding = together && otherDown && !down && useHeld(game)
                && Math.hypot(player.x - main.otherX(), player.y - main.otherY()) <= REVIVE_REACH;
        if (!holding) {
            if (reviving > 0f) Main.log("stopped reviving after " + round(reviving) + " s");
            reviving = 0f;
            return;
        }
        if (reviving == 0f) Main.log("reviving the other player");
        reviving += Gdx.graphics.getDeltaTime();
        if (reviving < REVIVE_SECONDS) {
            Game.ShowMessage("Reviving the other player: " + (int) (100f * reviving / REVIVE_SECONDS) + "%", 0.5f);
            return;
        }
        Main.log("revived the other player after " + round(reviving) + " s");
        reviving = 0f;
        main.send(Link.REVIVE, new byte[0]);
        // Up as far as this game is concerned; their game confirms it.
        otherDown = false;
        main.tell("You revived the other player");
    }

    /** Whether the Use key (or button) is held down, as the game reads it. */
    static boolean useHeld(Game game) {
        if (game.input != null && game.input.isActionRequested(Actions.Action.USE)) return true;
        return Player.controllerState != null && Player.controllerState.use;
    }

    private void showStandIn() {
        Sprite standIn = main.standIn();
        if (standIn == null) return;
        if (otherDown) {
            standIn.color = downTint;
            standIn.yOffset = -0.3f;
        } else if (standIn.color == downTint) {
            standIn.color = Color.WHITE;
            standIn.yOffset = 0f;
        }
    }

    private void sendState() {
        stateClock = 0f;
        main.send(Link.DOWNED, new byte[] {(byte) (down ? 1 : 0)});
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

    private static float round(float seconds) {
        return Math.round(seconds * 100f) / 100f;
    }
}
