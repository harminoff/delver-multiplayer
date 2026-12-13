package delvermp;

import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.gfx.animation.SpriteAnimation;
import com.interrupt.managers.MonsterManager;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * How the other player looks in this game: one of the game's own figures, with the frames the game gives it
 * for standing, walking, attacking and lying on the floor. Each player chooses theirs (Settings.FIGURE, F7);
 * their game sends the name (Link.FIGURE) and this game draws them with it. The thief of the dungeon is the
 * default, and what a name this game does not offer becomes.
 *
 * The figures offered are the base game's monsters that have walk, attack and die animations and a back sheet
 * shipped with the mod (KINDS). Nothing is drawn by the mod and no art comes with it: each figure's frames are
 * looked up in the game's own list of monsters by its theme and name (so a mod that redraws the monster
 * redraws the other player), with the base game's sheet and frame numbers to fall back on. Seen from behind
 * (they look away from this game's camera), Backs shows the same frames from the sheet's back sheet.
 *
 * The other game says what its player is doing with each position (Main): whether they are winding up an
 * attack, and a count of the attacks they have made, so that none is missed between two positions. Walking
 * is seen from the positions themselves.
 */
final class Figure {
    static final String DEFAULT = "THIEF";

    /** A figure: where the game keeps it, and the base game's frames for it (data/monsters.dat in 1.08). */
    private static final class Kind {
        final String name, theme, label;
        String atlas;
        int idle, walkStart, walkEnd, attackStart, attackEnd, lying;
        float walkTicks, attackTicks;

        Kind(String name, String theme, String label, String atlas, int idle, int walkStart, int walkEnd, float walkTicks,
                int attackStart, int attackEnd, float attackTicks, int lying) {
            this.name = name;
            this.theme = theme;
            this.label = label;
            this.atlas = atlas;
            this.idle = idle;
            this.walkStart = walkStart;
            this.walkEnd = walkEnd;
            this.walkTicks = walkTicks;
            this.attackStart = attackStart;
            this.attackEnd = attackEnd;
            this.attackTicks = attackTicks;
            this.lying = lying;
        }

        Kind copy() {
            return new Kind(name, theme, label, atlas, idle, walkStart, walkEnd, walkTicks, attackStart, attackEnd, attackTicks, lying);
        }
    }

    /** The figures offered, in the order F7 goes through them. */
    private static final Kind[] KINDS = {
        new Kind("THIEF", "DUNGEON", "Thief", "entities_dungeon", 48, 48, 51, 30f, 52, 55, 30f, 62),
        new Kind("THIEF2", "DUNGEON", "Thief 2", "entities_dungeon", 80, 80, 83, 30f, 84, 88, 30f, 95),
        new Kind("DRUID", "DUNGEON", "Druid", "entities_dungeon", 64, 64, 67, 30f, 68, 72, 30f, 79),
        new Kind("DRUIDETTE", "DUNGEON", "Druidette", "entities_dungeon", 96, 96, 99, 30f, 105, 108, 30f, 115),
        new Kind("MAGE", "DUNGEON", "Mage", "entities_dungeon", 128, 128, 131, 30f, 132, 138, 30f, 145),
        new Kind("ZOMBIE", "CAVE", "Zombie", "entities_dungeon", 160, 160, 163, 50f, 164, 169, 40f, 176),
        new Kind("GOBLIN", "SEWER", "Goblin", "entities_sewer", 0, 0, 3, 35f, 4, 10, 60f, 17),
        new Kind("GOBLIN WARRIOR", "SEWER", "Goblin Warrior", "entities_sewer", 32, 32, 35, 35f, 36, 39, 40f, 46),
        new Kind("SKELETON", "UNDEAD", "Skeleton", "entities_undead", 0, 0, 3, 30f, 4, 8, 30f, 15),
    };

    /** The names of the figures offered, in order. */
    static final String[] NAMES = names();

    /** The figures as this game's monster list has them, once looked up, and the list they came from. */
    private static final Map<String, Kind> looked = new HashMap<String, Kind>();
    private static MonsterManager lookedIn;

    private Kind kind;
    private String shownFor;

    private float walkClock, attackClock = -1f;
    private int attacksSeen = -1;
    private String doing = "";

    // The figures offered

    /** The offered figure of that name (any case), or null for a name not offered. */
    static String known(String name) {
        Kind found = kind(name);
        return found == null ? null : found.name;
    }

    /** The figure after this one, round to the first again. */
    static String next(String name) {
        for (int i = 0; i < KINDS.length; i++) {
            if (KINDS[i].name.equals(known(name))) return KINDS[(i + 1) % KINDS.length].name;
        }
        return DEFAULT;
    }

    /** The figure before this one, round to the last again. */
    static String previous(String name) {
        for (int i = 0; i < KINDS.length; i++) {
            if (KINDS[i].name.equals(known(name))) return KINDS[(i + KINDS.length - 1) % KINDS.length].name;
        }
        return DEFAULT;
    }

    /** The figure standing, from the game's own sheet, for the menu to show; null when the game has not loaded it. */
    static com.badlogic.gdx.graphics.g2d.TextureRegion picture(String name) {
        Kind found = kind(name);
        if (found == null) return null;
        try {
            com.interrupt.dungeoneer.gfx.TextureAtlas atlas = com.interrupt.dungeoneer.gfx.TextureAtlas.getCachedRegion(found.atlas);
            return atlas == null ? null : atlas.getSprite(found.idle);
        } catch (Throwable notLoaded) {
            return null;
        }
    }

    /** The figure's name for the player ("Goblin Warrior"), and where it comes in the list. */
    static String label(String name) {
        Kind found = kind(name);
        return found == null ? String.valueOf(name) : found.label;
    }

    static int place(String name) {
        for (int i = 0; i < KINDS.length; i++) {
            if (KINDS[i].name.equals(known(name))) return i + 1;
        }
        return 0;
    }

    private static Kind kind(String name) {
        if (name == null) return null;
        String wanted = name.trim().toUpperCase(Locale.ROOT);
        for (Kind kind : KINDS) {
            if (kind.name.equals(wanted)) return kind;
        }
        return null;
    }

    private static String[] names() {
        String[] out = new String[KINDS.length];
        for (int i = 0; i < KINDS.length; i++) out[i] = KINDS[i].name;
        return out;
    }

    // The figure shown

    /**
     * Shows the named figure from now on (the thief when the name is not one offered), with the frames this
     * game's monster list has for it. Says whether the figure changed; nothing under way is carried over.
     */
    boolean use(String name) {
        String chosen = known(name);
        if (chosen == null) {
            if (name != null && !name.equals(shownFor)) Main.log("figure: \"" + name + "\" is not a figure this game offers; the thief instead");
            chosen = DEFAULT;
        }
        shownFor = name;
        if (kind != null && kind.name.equals(chosen)) return false;
        kind = lookUp(chosen);
        fresh();
        return true;
    }

    /** The name of the figure shown (THIEF until another is asked for). */
    String name() {
        return kind == null ? DEFAULT : kind.name;
    }

    String atlas() {
        return current().atlas;
    }

    /** The frame the figure stands in, for the height of its head. */
    int idle() {
        return current().idle;
    }

    private Kind current() {
        if (kind == null) use(DEFAULT);
        return kind;
    }

    /** The figure as the game's own list of monsters has it; the base game's frames when it has no such monster. */
    private static Kind lookUp(String name) {
        Kind base = kind(name);
        MonsterManager manager = Game.GetMonsterManager();
        if (manager != lookedIn) {
            looked.clear();
            lookedIn = manager;
        }
        Kind known = looked.get(name);
        if (known != null) return known;
        Kind found = base.copy();
        try {
            Monster monster = manager == null ? null : manager.GetMonster(base.theme, base.name);
            SpriteAnimation walk = animation(monster, "walkAnimation"), attack = animation(monster, "attackAnimation"), die = animation(monster, "dieAnimation");
            if (monster == null || walk == null || attack == null || die == null) {
                throw new IllegalStateException("the game has no " + base.name + " in " + base.theme + " with walk, attack and die animations");
            }
            found.idle = monster.tex;
            if (monster.spriteAtlas != null) found.atlas = monster.spriteAtlas;
            found.walkStart = walk.start;
            found.walkEnd = Math.max(walk.start, walk.end);
            if (walk.speed > 0f) found.walkTicks = walk.speed;
            found.attackStart = attack.start;
            found.attackEnd = Math.max(attack.start, attack.end);
            if (attack.speed > 0f) found.attackTicks = attack.speed;
            found.lying = Math.max(die.start, die.end);
            Main.log("the other player is drawn as the game's " + base.name + " (" + found.atlas + "): standing " + found.idle + ", walking " + found.walkStart
                    + " to " + found.walkEnd + ", attacking " + found.attackStart + " to " + found.attackEnd + ", lying " + found.lying);
        } catch (Throwable problem) {
            found = base.copy();
            Main.log("the other player is drawn with the base game's " + base.name + " frames (" + problem + ")");
        }
        if (manager != null) looked.put(name, found);
        return found;
    }

    /** A new stand-in, or a new figure: nothing is under way, and the attacks counted so far are not played. */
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
        Kind k = current();
        if (attacks != attacksSeen) {
            if (attacksSeen >= 0 && !down) attackClock = 0f;
            attacksSeen = attacks;
        }
        if (down) {
            attackClock = -1f;
            walkClock = 0f;
            return now("lying", k.lying);
        }
        if (attackClock >= 0f) {
            attackClock += ticks;
            if (attackClock < k.attackTicks) return now("attacking", step(k.attackStart, k.attackEnd, attackClock / k.attackTicks));
            attackClock = -1f;
        }
        if (winding) return now("winding up", k.attackStart);
        if (moving) {
            walkClock = (walkClock + ticks) % k.walkTicks;
            return now("walking", step(k.walkStart, k.walkEnd, walkClock / k.walkTicks));
        }
        walkClock = 0f;
        return now("standing", k.idle);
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
