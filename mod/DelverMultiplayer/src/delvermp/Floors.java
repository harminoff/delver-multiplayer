package delvermp;

import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Pathfinding;

import java.lang.reflect.Method;
import java.util.function.Predicate;

/**
 * The other mod Custom Game (delverfloors), when it is there: its levels are many floors laid side by side on the map but
 * seen and walked as one above another, so two places far apart on the map can be a few steps apart. Found by name, as
 * neither mod needs the other; without it, or in an ordinary level, everything here changes nothing and costs one look.
 *
 * What goes over the wire for a level of floors: the
 * layout, as text, in a FLOORS message just before the LEVEL it belongs to (host to joiner), and a byte at the end of
 * HELLO saying the joiner's game knows FLOORS (Session). A host never sends a level of floors to a game that did not say
 * so: that game would take it as a plain level.
 */
final class Floors {
    private static boolean looked;
    private static Method on, layout, take, paths, quickCopies, partner, nameTags, shift, turn, experienceHeld, partnersKill, floor, floors,
            exitFloor, watching, others;

    private Floors() {
    }

    /** Whether Custom Game is in this game at all, in a version that can share its levels. */
    static boolean known() {
        if (!looked) {
            looked = true;
            try {
                Class<?> coop = Class.forName("delverfloors.Coop");
                layout = coop.getMethod("layout", Level.class);
                take = coop.getMethod("take", Level.class, String.class);
                paths = coop.getMethod("paths", Pathfinding.class, Level.class);
                quickCopies = coop.getMethod("quickCopies");
                partner = coop.getMethod("partner", Predicate.class);
                nameTags = coop.getMethod("nameTags", Entity[].class);
                shift = coop.getMethod("shift", float.class, float.class, float.class, float.class, float[].class);
                turn = coop.getMethod("turn", Monster.class, Player.class, float.class, float.class, Player.class, float.class);
                experienceHeld = coop.getMethod("experienceHeld", Monster.class);
                partnersKill = coop.getMethod("partnersKill", Monster.class);
                floor = coop.getMethod("floor", float.class, float.class);
                floors = coop.getMethod("floors");
                exitFloor = coop.getMethod("exitFloor");
                watching = coop.getMethod("watching", boolean.class, float.class, float.class);
                others = coop.getMethod("others", Player[].class, boolean[].class, boolean[].class);
                on = coop.getMethod("on", Level.class);
                Main.log("floors: Custom Game is here, so its levels of floors can be shared");
            } catch (ClassNotFoundException absent) {
                // not installed
            } catch (Throwable older) {
                on = null;
                Main.log("floors: this Custom Game can't share its levels: " + older);
            }
        }
        return on != null;
    }

    private static Object call(Method method, Object... with) {
        try {
            return method.invoke(null, with);
        } catch (Exception problem) {
            throw new IllegalStateException("Custom Game: " + (problem.getCause() != null ? problem.getCause() : problem), problem);
        }
    }

    /** Whether this level is one of floors, being played. */
    static boolean on(Level level) {
        return level != null && known() && (Boolean) call(on, level);
    }

    /** The layout of a level of floors, to send with it; null for any other level. */
    static String layout(Level level) {
        return on(level) ? (String) call(layout, level) : null;
    }

    /** Joiner: makes the level just taken from the host one of floors, before it is set going. */
    static boolean take(Level level, String text) {
        return known() && (Boolean) call(take, level, text);
    }

    /** A map of the way to a player for a level of floors, set up quickly; false when that can't be done here. */
    static boolean paths(Pathfinding into, Level level) {
        return level != null && known() && (Boolean) call(paths, into, level);
    }

    static void quickCopies() {
        if (known()) call(quickCopies);
    }

    /** What this mod gives its turn, or places, so Custom Game leaves it alone; null when nobody shares the level. */
    static void partner(Predicate<Object> runs) {
        if (known()) call(partner, runs);
    }

    /** The other players' name tags this frame: the only writing Custom Game draws on other floors. */
    static void nameTags(Entity[] tags) {
        if (known()) call(nameTags, (Object) tags);
    }

    /** How far to move something at the first place to stand on the second's floor, right above or below itself; 0, 0 in any other level. */
    static float[] shift(Level level, float fromX, float fromY, float toX, float toY) {
        float[] by = new float[2];
        if (on(level)) call(shift, fromX, fromY, toX, toY, by);
        return by;
    }

    /** The same, into by, for a caller that already knows the level being played is one of floors (on). */
    static void shift(float fromX, float fromY, float toX, float toY, float[] by) {
        call(shift, fromX, fromY, toX, toY, by);
    }

    /** Host, in a level of floors: a monster's turn against a joiner, whose stand-in is already at the stacked spot on its floor. */
    static void turn(Monster monster, Player other, float realX, float realY, Player mine, float delta) {
        call(turn, monster, other, realX, realY, mine, delta);
    }

    /** In a level of floors only (on): the floor a place is on, how many there are, and the one with the way out (-1: none). */
    static int floor(float x, float y) {
        return (Integer) call(floor, x, y);
    }

    static int floors() {
        return (Integer) call(floors);
    }

    static int exitFloor() {
        return (Integer) call(exitFloor);
    }

    /** Whether this player's eyes are by another player, at (x, y), and not by their body: that floor is then the one drawn round. */
    static void watching(boolean on, float x, float y) {
        if (known()) call(watching, on, x, y);
    }

    /** Host: every other player in this level as they stand, whether each is down, and whether each carries the orb (for the chase). */
    static void others(Player[] at, boolean[] down, boolean[] carries) {
        if (known()) call(others, at, down, carries);
    }

    /** Whether Custom Game holds this monster's experience back for the frame (it was not this game's player's doing). */
    static boolean experienceHeld(Monster monster) {
        return known() && (Boolean) call(experienceHeld, monster);
    }

    /** Another player's kill: Custom Game keeps its experience off here. */
    static void partnersKill(Monster monster) {
        if (known()) call(partnersKill, monster);
    }
}
