package delvermp;

import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.gfx.animation.SpriteAnimation;

import java.lang.reflect.Field;

/**
 * How the other player looks in this game: one of the game's own figures, the thief of the dungeon, with the
 * frames the game gives it for standing, walking, attacking and lying on the floor. Nothing is drawn by the
 * mod and no art comes with it: the frames are looked up in the game's own list of monsters (so a mod that
 * redraws the thief redraws the other player), with the base game's frame numbers to fall back on. Seen
 * from behind (they look away from this game's camera), Backs shows the same frames from its back sheet.
 *
 * The other game says what its player is doing with each position (Main): whether they are winding up an
 * attack, and a count of the attacks they have made, so that none is missed between two positions. Walking
 * is seen from the positions themselves.
 */
final class Figure {
    private static final String THEME = "DUNGEON", NAME = "THIEF";

    String atlas = "entities_dungeon";
    private int idle = 48, lying = 62;
    private int walkStart = 48, walkEnd = 51, attackStart = 52, attackEnd = 55;
    /** How long each animation takes, in the game's ticks (sixtieths of a second). */
    private float walkTicks = 30f, attackTicks = 30f;
    private boolean looked;

    private float walkClock, attackClock = -1f;
    private int attacksSeen = -1;
    private String doing = "";

    /** Once a game is running: the frames the game itself has for the figure. */
    void look() {
        if (looked) return;
        looked = true;
        try {
            Monster thief = Game.GetMonsterManager().GetMonster(THEME, NAME);
            SpriteAnimation walk = animation(thief, "walkAnimation"), attack = animation(thief, "attackAnimation"), die = animation(thief, "dieAnimation");
            if (thief == null || walk == null || attack == null || die == null) throw new IllegalStateException("the game has no " + NAME + " with walk, attack and die animations");
            idle = thief.tex;
            if (thief.spriteAtlas != null) atlas = thief.spriteAtlas;
            walkStart = walk.start;
            walkEnd = Math.max(walk.start, walk.end);
            if (walk.speed > 0f) walkTicks = walk.speed;
            attackStart = attack.start;
            attackEnd = Math.max(attack.start, attack.end);
            if (attack.speed > 0f) attackTicks = attack.speed;
            lying = Math.max(die.start, die.end);
            Main.log("the other player is drawn as the game's " + NAME + " (" + atlas + "): standing " + idle + ", walking " + walkStart + " to " + walkEnd
                    + ", attacking " + attackStart + " to " + attackEnd + ", lying " + lying);
        } catch (Throwable problem) {
            Main.log("the other player is drawn with the base game's thief frames (" + problem + ")");
        }
    }

    /** A new stand-in: nothing is under way, and the attacks counted so far are not played. */
    void fresh() {
        walkClock = 0f;
        attackClock = -1f;
        attacksSeen = -1;
        doing = "";
    }

    /**
     * The frame to show now.
     *
     * @param ticks    the game's ticks since the last frame
     * @param moving   their position is changing
     * @param winding  they are winding up an attack
     * @param attacks  the count of attacks their game has sent
     * @param down     they are knocked down
     */
    int frame(float ticks, boolean moving, boolean winding, int attacks, boolean down) {
        if (attacks != attacksSeen) {
            if (attacksSeen >= 0 && !down) attackClock = 0f;
            attacksSeen = attacks;
        }
        if (down) {
            attackClock = -1f;
            walkClock = 0f;
            return now("lying", lying);
        }
        if (attackClock >= 0f) {
            attackClock += ticks;
            if (attackClock < attackTicks) return now("attacking", step(attackStart, attackEnd, attackClock / attackTicks));
            attackClock = -1f;
        }
        if (winding) return now("winding up", attackStart);
        if (moving) {
            walkClock = (walkClock + ticks) % walkTicks;
            return now("walking", step(walkStart, walkEnd, walkClock / walkTicks));
        }
        walkClock = 0f;
        return now("standing", idle);
    }

    private static int step(int start, int end, float part) {
        return Math.min(end, start + (int) ((end + 1 - start) * part));
    }

    private int now(String what, int frame) {
        if (!what.equals(doing)) {
            doing = what;
            if (Dev.on()) Main.log("figure: the other player is " + what + " (frame " + frame + ")");
        }
        return frame;
    }

    private static SpriteAnimation animation(Monster monster, String name) throws Exception {
        if (monster == null) return null;
        Field field = Monster.class.getDeclaredField(name);
        field.setAccessible(true);
        return (SpriteAnimation) field.get(monster);
    }
}
