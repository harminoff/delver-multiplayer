package delvermp;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * Monsters are tougher when more people play. The one place that says how much (factor), and the host's
 * game's way of giving each monster its toughness exactly once.
 *
 * The rule: a monster's health and maximum health are multiplied by 1 + PER_PLAYER x (players - 1), counting
 * the host and every joiner in the session when the monster is first seen (knocked down and out players are
 * still in the session, so they count). Its damage, and how many monsters there are, stay the game's. A monster
 * keeps the factor it was given: a player joining or leaving later changes nothing for monsters already there,
 * and a monster that appears later (the game's spawns, a spawner, a corpse rising, a slime splitting) gets the
 * count at that moment. Its experience is multiplied by the same factor, whoever kills it (Fight).
 *
 * Only the host's co-op game does this (the host's game runs the world), every frame it plays the run, whether
 * or not anyone has joined: alone, monsters are left as the game made them and unmarked, so a monster first seen
 * while the host was alone gets its toughness when someone joins. A single-player game, and a joiner's game, are never touched. It runs before the
 * level or a new monster is sent to anyone, and Mirror asks for any monster that appears in the middle of a
 * frame before sending it, so every joiner's copy has the host's health and maximum health from the start.
 *
 * How "already done" is remembered: in the monster itself, in the field the game keeps a creature's experience
 * points in (Actor.exp). The game only ever reads or adds to that for its player; a monster's experience on
 * death is worked out from its level, and Actor.exp of a monster is 0 in the game's data. The field is saved
 * with the monster in the level (levels left and come back to, and the co-op save), and goes with the level and
 * with a monster sent whole to the joiners, without any class of the mod in either. The value is MARK in the
 * top half and the factor in hundredths in the bottom half (150 for x1.5), so a value a level's maker might
 * once have typed in is not taken for a mark. A monster without the mark (a new one, or one in a co-op save
 * made before this) is given its toughness once, when first seen.
 */
final class Toughness {
    /** How much each player beyond the first adds to a monster's health, as a share of its own: 0.5 is half as much again. */
    static final float PER_PLAYER = 0.5f;

    /** The top half of Actor.exp on a monster that has been given its toughness; the bottom half is the factor in hundredths. */
    private static final int MARK = 0x4D500000, MARK_MASK = 0xFFFF0000, FACTOR_MASK = 0xFFFF;

    /** Test option toughlog: each monster given its toughness, and each level's monsters as the host finds them. */
    private static final boolean LOG = Dev.has("toughlog");

    private final Main main;

    /** The level last looked at; a new one gets a line in the log saying what was found in it. */
    private Level level;
    /** Host alone: monsters made tougher than the game made them, watched for their death (see watchAlone). */
    private final IdentityHashMap<Monster, Boolean> watched = new IdentityHashMap<Monster, Boolean>();
    /** For the log: monsters given their toughness this session. */
    private int scaledInAll;

    Toughness(Main main) {
        this.main = main;
    }

    /** The host's game is not playing a co-op run: nothing of the last one is kept. */
    void idle() {
        level = null;
        watched.clear();
    }

    // The one answer to "how tough now"

    /** The factor for this many players, the host among them: 1 alone, 1.5 for two, 2.5 for four, 4.5 for eight. */
    static float factor(int players) {
        return 1f + PER_PLAYER * (Math.max(1, players) - 1);
    }

    /** The players in the run now, host included: this game and every other player in its session. */
    int playersNow() {
        return 1 + main.peers().size();
    }

    // What a monster carries

    /** Which numbers are a factor for two players and up, in hundredths. */
    private static final boolean[] PERCENTS = new boolean[Math.round(factor(Session.mostPlayers()) * 100f) + 1];

    static {
        for (int players = 2; players <= Session.mostPlayers(); players++) PERCENTS[Math.round(factor(players) * 100f)] = true;
    }

    /** The factor a monster was given, in hundredths (150 for x1.5), or 0 if it has not been given one. */
    static int percent(Monster monster) {
        if ((monster.exp & MARK_MASK) != MARK) return 0;
        // Only a factor this game could have given: anything else is not a mark (and is never paid for).
        int percent = monster.exp & FACTOR_MASK;
        return percent < PERCENTS.length && PERCENTS[percent] ? percent : 0;
    }

    /** The factor a monster was given (1 for one that has none). */
    static float given(Monster monster) {
        int percent = percent(monster);
        return percent <= 0 ? 1f : percent / 100f;
    }

    /** What the game's Monster.die gives the player in its seat: 3 and the monster's level, unless it gives none. */
    static int gameExperience(Monster monster) {
        return monster.givesExp ? 3 + monster.level : 0;
    }

    /** What the monster would be worth were it giving experience (Custom Game holds it back for a frame at a time). */
    static int experienceIfGiven(Monster monster) {
        int base = 3 + monster.level;
        return Math.max(base, Math.round(base * given(monster)));
    }

    /** What the monster is worth to whoever kills it: the game's experience times the factor it was given. */
    static int experience(Monster monster) {
        int base = gameExperience(monster);
        return base <= 0 ? 0 : Math.max(base, Math.round(base * given(monster)));
    }

    // The host

    /**
     * Host, every frame its co-op game plays the run (connected or not), before anything is sent: every monster
     * in the level without its toughness gets it, and with nobody joined, deaths of tougher monsters pay their
     * extra experience here (with someone joined, Fight does).
     */
    void frame(Game game, boolean connected) {
        Level now = game.level;
        boolean fresh = now != level;
        if (fresh) {
            level = now;
            watched.clear();
        }
        if (connected) watched.clear();
        int found = 0, scaledNow = 0;
        Map<Integer, Integer> before = fresh ? new TreeMap<Integer, Integer>() : null;
        StringBuilder each = fresh && LOG ? new StringBuilder() : null;
        for (Array<Entity> list : Ids.lists(now)) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity entity = list.get(i);
                if (!(entity instanceof Monster)) continue;
                Monster monster = (Monster) entity;
                int had = percent(monster);
                if (scale(monster)) scaledNow++;
                if (!connected && monster.isActive && percent(monster) > 100) watched.put(monster, Boolean.TRUE);
                if (!fresh || !monster.isActive) continue;
                found++;
                if (had > 0) {
                    Integer count = before.get(had);
                    before.put(had, count == null ? 1 : count + 1);
                }
                if (each != null) {
                    each.append(each.length() == 0 ? ": " : "; ").append(monster.name).append(' ').append(monster.hp).append(" of ").append(monster.maxHp)
                            .append(percent(monster) == 0 ? " (as the game made it)" : " x" + percent(monster) / 100f + (had > 0 ? " (before)" : " (now)"));
                }
            }
        }
        if (fresh) {
            StringBuilder already = new StringBuilder();
            int alreadyCount = 0;
            for (Map.Entry<Integer, Integer> entry : before.entrySet()) {
                already.append(already.length() == 0 ? " (" : ", ").append(entry.getValue()).append(" at x").append(entry.getKey() / 100f);
                alreadyCount += entry.getValue();
            }
            if (already.length() > 0) already.append(')');
            Main.log("toughness: " + now.levelName + " has " + found + " monster(s): " + alreadyCount + " given their toughness before" + already
                    + ", " + scaledNow + " given it now at x" + factor(playersNow()) + " (" + playersNow() + " player(s))"
                    + (each != null ? each : ""));
        }
        if (!connected) watchAlone(game);
    }

    /**
     * Host: gives this monster its toughness for the players in the run now, unless it already has it (or is
     * dying or gone). Returns whether it did.
     */
    boolean scale(Monster monster) {
        if (!main.hosting() || percent(monster) > 0 || monster.hp <= 0 || !monster.isActive) return false;
        int players = playersNow();
        // Alone, a monster is left as the game made it and without a mark: it gets its toughness if someone joins.
        if (players < 2) return false;
        float factor = factor(players);
        int percent = Math.round(factor * 100f);
        int hpWas = monster.hp, maxWas = monster.maxHp;
        if (percent != 100) {
            int max = Math.max(monster.maxHp, Math.round(monster.maxHp * factor));
            monster.hp = monster.hp >= monster.maxHp ? max : Math.max(1, Math.round(monster.hp * factor));
            monster.maxHp = max;
        }
        monster.exp = MARK | (percent & FACTOR_MASK);
        scaledInAll++;
        if (LOG) {
            Main.log("toughness: " + monster.name + " at " + Mirror.round(monster.x) + ", " + Mirror.round(monster.y) + ": health " + hpWas + " of " + maxWas
                    + " to " + monster.hp + " of " + monster.maxHp + ", x" + (percent / 100f) + " for " + players + " player(s); worth "
                    + experience(monster) + " experience (the game's " + gameExperience(monster) + "); " + scaledInAll + " given their toughness this session");
        }
        return true;
    }

    /**
     * Host with nobody joined: a monster made tougher earlier (while someone was in the run) that dies now gave
     * the host's player only the game's experience; the rest is added here. With someone joined, Fight does it
     * for the host's kills and gives the joiners theirs.
     */
    private void watchAlone(Game game) {
        Iterator<Map.Entry<Monster, Boolean>> it = watched.entrySet().iterator();
        while (it.hasNext()) {
            Monster monster = it.next().getKey();
            if (monster.isActive) continue;
            it.remove();
            if (monster.hp > 0) continue;   // taken away, not killed
            int extra = experience(monster) - gameExperience(monster);
            if (extra <= 0 || game.player == null) continue;
            int was = game.player.exp;
            game.player.addExperience(extra);
            Main.log("toughness: " + monster.name + " died, x" + given(monster) + " tough; the host's player gets " + extra + " experience more than the game's "
                    + gameExperience(monster) + ": " + was + " to " + game.player.exp);
        }
    }
}
