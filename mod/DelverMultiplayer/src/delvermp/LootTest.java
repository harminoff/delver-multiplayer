package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.entities.items.Gold;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Test behaviour for Loot, for two games with nobody at the keyboard. Off unless DELVERMP_TEST names
 * "loot" (in both games; use it with Dev's dungeon and arena, and HazardTest's clear on the host). The
 * host's clock starts when both players are in a dungeon level and the host tells the joiner, so the two
 * follow one script. In the first dungeon level, at these seconds:
 *
 *    3  host: an item ("Test find A") appears between the players; 5 the host picks it up
 *    8  host: "Test find B" appears by the joiner; 10 the joiner picks it up
 *   13  host: takes "Test gift C" in hand and drops it with the Drop key; 16 the joiner picks it up
 *   19  joiner: the same with "Test gift D"; 22 the host picks it up
 *   25  host: a skeleton carrying "Test gold seven" (7 gold) and "Test loot E" appears beyond the joiner;
 *       26 it is killed; 30 the host picks up the gold (split 4 and 3); 33 the joiner picks up E
 *   23  host: "Test late L" appears by the joiner; 24 the joiner takes it by calling the game's Item.use
 *       directly, standing for a way of picking up that Loot does not catch beforehand (asked after the fact)
 *   25  joiner: an item of this game's own making appears beside the player (it should be taken away)
 *   36  host: "Test gold five" (5 gold) appears by the joiner; 38 the joiner picks it up (3 and 2)
 *   39.5 host: "Test touch T", picked up by walking into it, appears by the joiner; 40.5 the joiner steps on it
 *   42  host: "Test late gold" (4 gold) between the players; at 44.5 the host presses Use on it and the
 *       joiner takes it without asking (Item.use) in the same moment: the joiner's take must be undone
 *   48 and every 4.5 s, eight races: "Race item N" appears between the players, both stand at it, and
 *       both press Use in the same moment (the host from a frame before to three frames after telling
 *       the joiner "now")
 *   85  both list what they hold; 85.5 the joiner drops "Test gift H"; 86 the host takes the stairs down
 *       (H must end up in the joiner's pack again, or lying on the host's old floor, never lost)
 *
 * In the next dungeon level: 4 "Test find F" by the joiner, 6 the joiner picks it up; 9 the host drops
 * "Test gift G", 12 the joiner picks it up; 15 both list what they hold.
 *
 * Every pickup is a Use press put into the game's input with the player stood beside the item and
 * looking at it, and every drop is the Drop key held and let go; the items are put in a hand, the
 * skeleton killed, and the two "late" pickups made, directly.
 *
 * THE PARTY SCRIPT, for three or more games: "loot=N" on the host (N, the joiners it waits for) and
 * "loot=party" on every joiner (with Dev's dungeon, arena and HazardTest's clear on the host, arena on the
 * joiners). The host's clock starts when N joiners are in the first dungeon level; the host runs the whole
 * script and tells each joiner what to do (CMD), so a joiner's game has no clock of its own. Places are
 * along the arena's flat run from where the host stands (hx): items go one or two tiles along it, and the
 * joiners wait four tiles along. In the first dungeon level, at about these seconds (J joiners):
 *
 *    2  "Test find A" one tile along; the host picks it up
 *    6  and every 3 s, one per joiner: "Test find B<slot>" two tiles along; that joiner picks it up
 *       then, every 7 s, a drop by each player (host first): "Test gift C<slot>", dropped two tiles along with
 *       the Drop key, and 4.5 s later picked up by the next player (the last joiner's by the host)
 *       then gold: every player says how much they have; the host picks up 7 gold, then each joiner a pile of
 *       its own (11, 10, 13); every player says again, and the host checks each one's gain against the rule
 *       (an even share each, the finder keeps the rest) and that the gains add up to the gold put down
 *       then three races: "Race item R" two tiles along, every player stood round it, all pressing Use at
 *       once (the host a frame before, at the same time, or two frames after telling the joiners); every
 *       player says what it holds, and the host checks the item exists exactly once
 *       then, with a player 2: "Test promise P" and "Test promise Q" lie down; player 2 picks up both, but its
 *       game drops the host's GIVE of P (as if lost on the way) and keeps quiet about having Q (no GOT); then
 *       it leaves (F11) and closes. The host must put P back in the level and leave Q in player 2's character.
 *       The host's clock waits (up to 100 s) for player 2 to come back (tools/run-party.sh --again): the level
 *       goes to it alone, and 5 s later it says what it sees lying and holds, which must match the host's
 *       then a census: every player says what it holds; each test item made must be in exactly one place (a
 *       pack, or lying in the host's level), every joiner must see the same items lying as the host, and the
 *       gold of all the players must add up; then the host takes the stairs down
 *
 * In the next dungeon level (once N joiners are in it, or after 25 s with whoever is): each joiner picks up a
 * "Test find F<slot>"; then the census again. Each check logs a line with "right" or "WRONG".
 */
final class LootTest {
    static final boolean ON = Dev.has("loot");

    private static final byte START = 1, SETUP = 2, GO = 3, CMD = 4, REPLY = 5;
    /** What a CMD asks of the player in its slot (255: every joiner). */
    private static final byte PICK = 1, DROP = 2, REPORT = 3, TRAP = 4, LEAVE = 5;
    /** What a REPORT is for. */
    private static final int GOLD_BEFORE = 1, GOLD_AFTER = 2, CENSUS = 3, RACE_REPORT = 10, LATE = 50;
    /** The party script: on the host, the joiners it waits for; on a joiner, 1. 0: the two-game script. */
    private static final int PARTY = party();
    private static final float WAIT_FOR_RETURN = 100f, START_ANYWAY = 25f;

    private static int party() {
        String value = Dev.value("loot");
        if (value == null || value.trim().isEmpty()) return 0;
        try {
            return Math.max(1, Integer.parseInt(value.trim()));
        } catch (NumberFormatException joiner) {
            return 1;
        }
    }
    private static final int RACES = 8, LATE_RACE = 99;
    /** Frames after telling the joiner "now" that the host presses Use; -1: the host presses a frame before telling it. */
    private static final int[] RACE_DELAY = {-1, 0, 1, 2, 3, 1, 0, -1};

    private final Loot loot;
    private Level level;
    private int dungeons;
    private float clock = -1f;
    private int next;
    private final Array<Step> steps = new Array<Step>();
    /** Where the host stood, and where it saw the other player, when the clock started. */
    private float hx, hy, ox, oy;

    private Aim aim;
    private Item tossing;
    private int tossFrames;
    private Monster skeleton;
    private String facing;
    private float faceUntil;
    /** Host: frames left before pressing Use in a race; -1 when not racing. */
    private int raceIn = -1;
    private int raceNumber;

    private interface Act {
        void run(Game game);
    }

    private static final class Step {
        final float at;
        final Act act;

        Step(float at, Act act) {
            this.at = at;
            this.act = act;
        }
    }

    /** Stood beside an item, looking at it: Use is pressed three frames on, once the camera is there. */
    private static final class Aim {
        final Item target;
        final String name, label;
        int frames;

        Aim(Item target, String name, String label) {
            this.target = target;
            this.name = name;
            this.label = label;
        }
    }

    LootTest(Loot loot) {
        this.loot = loot;
    }

    void levelShared(Game game) {
        level = game.level;
        clock = -1f;
        next = 0;
        steps.clear();
        aim = null;
        tossing = null;
        raceIn = -1;
        goIn = -1;
        waiting = false;
        levelClock = 0f;
        // The party script counts any level after its first dungeon level (the one after Dungeon 2 is The Well).
        if (!inDungeon(game) && !(PARTY > 0 && dungeons > 0)) return;
        dungeons++;
        boolean host = loot.main.hosting();
        if (PARTY > 0) {
            // The host builds its script when its clock starts (it needs to know who is here); joiners have none.
            home = null;
            return;
        }
        if (dungeons == 1) {
            if (host) firstLevelHost();
            else firstLevelJoiner();
        } else if (dungeons == 2) {
            if (host) secondLevelHost();
            else secondLevelJoiner();
        }
    }

    void stopped() {
        Game game = Game.instance;
        if (game != null && game.input != null) hold(game.input, Actions.Action.DROP, false);
    }

    private void firstLevelHost() {
        steps.add(new Step(3f, g -> put(g, food(), "Test find A", hx + 0.6f, hy)));
        steps.add(new Step(5f, g -> pick(g, "Test find A", -1f)));
        steps.add(new Step(8f, g -> put(g, food(), "Test find B", ox - 0.6f, oy)));
        steps.add(new Step(13f, g -> giveAndToss(g, Game.GetItemManager().GetRandomWeapon(1), "Test gift C", 1f)));
        steps.add(new Step(22f, g -> pick(g, "Test gift D", -1f)));
        steps.add(new Step(23f, g -> put(g, food(), "Test late L", ox - 0.6f, oy)));
        steps.add(new Step(25f, this::skeleton));
        steps.add(new Step(26f, g -> {
            if (skeleton != null) {
                skeleton.hp = 0;
                Main.log("loot test: killed the skeleton at " + Loot.round(skeleton.x) + ", " + Loot.round(skeleton.y));
            }
        }));
        steps.add(new Step(29f, g -> {
            if (skeleton != null && skeleton.isActive) {
                skeleton.die(g.level);
                Main.log("loot test: the skeleton had not finished dying; made to");
            }
        }));
        steps.add(new Step(29.5f, g -> {
            // The two drops can land on top of each other, and then a Use press aimed at one takes the other:
            // the potion is moved half a tile towards the joiner (the joiner's copy follows it).
            Item gold = find(g, "Test gold seven"), potion = find(g, "Test loot E");
            if (gold == null || potion == null) return;
            potion.x = gold.x + (ox > gold.x ? 0.5f : -0.5f);
            potion.y = gold.y;
            Main.log("loot test: moved " + Loot.name(potion) + " to " + Loot.round(potion.x) + ", " + Loot.round(potion.y) + ", apart from the gold");
        }));
        steps.add(new Step(30f, g -> pick(g, "Test gold seven", -1f)));
        steps.add(new Step(36f, g -> {
            Gold gold = new Gold(5);
            put(g, gold, "Test gold five", ox - 0.6f, oy);
        }));
        steps.add(new Step(39.5f, g -> {
            Item armor = Game.GetItemManager().GetRandomArmor(1);
            if (armor != null) armor.isPickup = true;
            // On the joiner's side, away from the host (whose own game would take it if the host walked into it).
            put(g, armor, "Test touch T", ox - 1.1f, oy);
        }));
        steps.add(new Step(42f, g -> put(g, new Gold(4), "Test late gold", (hx + ox) / 2f, hy)));
        steps.add(new Step(42.5f, g -> raceSetup(g, LATE_RACE)));
        steps.add(new Step(44.5f, g -> raceGo(g, LATE_RACE)));
        steps.add(new Step(46.5f, g -> Main.log("loot test: late race: host gold " + g.player.gold)));
        for (int k = 1; k <= RACES; k++) {
            final int race = k;
            float at = 48f + 4.5f * (k - 1);
            steps.add(new Step(at, g -> put(g, food(), raceName(race), (hx + ox) / 2f, hy)));
            steps.add(new Step(at + 0.5f, g -> raceSetup(g, race)));
            steps.add(new Step(at + 2.5f, g -> raceGo(g, race)));
            steps.add(new Step(at + 4f, g -> Main.log("loot test: race " + race + ": the host holds \"" + raceName(race) + "\": " + holds(g.player, raceName(race)))));
        }
        steps.add(new Step(85f, g -> summary(g)));
        steps.add(new Step(86f, g -> {
            Main.log("loot test: taking the stairs down");
            StairsGate.letThrough("the loot test's own stairs down");
            GameApplication.ShowLevelChangeScreen(new Stairs(Stairs.StairDirection.down));
        }));
    }

    private void firstLevelJoiner() {
        steps.add(new Step(10f, g -> pick(g, "Test find B", 1f)));
        steps.add(new Step(13.5f, g -> face("Test gift C", 2.4f)));
        steps.add(new Step(16f, g -> pick(g, "Test gift C", 1f)));
        steps.add(new Step(19f, g -> giveAndToss(g, Game.GetItemManager().GetRandomArmor(1), "Test gift D", -1f)));
        steps.add(new Step(24f, g -> lateUse(g, "Test late L")));
        steps.add(new Step(25f, this::stray));
        steps.add(new Step(33f, g -> pick(g, "Test loot E", 1f)));
        steps.add(new Step(38f, g -> pick(g, "Test gold five", 1f)));
        steps.add(new Step(40.5f, g -> walkOnto(g, "Test touch T")));
        steps.add(new Step(46.5f, g -> Main.log("loot test: late race: joiner gold " + g.player.gold + ", holds the late gold's copy: "
                + (find(g, raceName(LATE_RACE)) != null))));
        for (int k = 1; k <= RACES; k++) {
            final int race = k;
            steps.add(new Step(48f + 4.5f * (k - 1) + 4f, g -> Main.log("loot test: race " + race + ": the joiner holds \"" + raceName(race) + "\": "
                    + holds(g.player, raceName(race)))));
        }
        steps.add(new Step(85f, g -> summary(g)));
        steps.add(new Step(85.5f, g -> giveAndToss(g, Game.GetItemManager().GetRandomArmor(1), "Test gift H", 1f)));
    }

    private static String raceName(int race) {
        return race == LATE_RACE ? "Test late gold" : "Race item " + race;
    }

    /**
     * Joiner: the game's own Item.use called directly on one of the host's items, standing for a way of
     * picking up the mod does not catch beforehand; Loot should notice and ask the host after the fact.
     */
    private void lateUse(Game game, String name) {
        Item item = find(game, name);
        if (item == null) {
            Main.log("loot test: no \"" + name + "\" for a pickup the mod does not catch");
            return;
        }
        stand(game, item, 1f);
        int gold = game.player.gold;
        item.use(game.player, 0f, 0f);
        Main.log("loot test: picked up " + Loot.name(item) + " by calling the game's Item.use directly (not caught beforehand): it "
                + (item.isActive ? "still lies here" : "is out of play") + ", holds it: " + holds(game.player, name) + ", gold " + gold + " -> " + game.player.gold);
    }

    /** Joiner: an item of this game's own making beside the player, which the host knows nothing of. */
    private void stray(Game game) {
        Item item = food();
        if (item == null) return;
        Player me = game.player;
        item.name = "Test stray";
        item.x = me.x;
        item.y = me.y + 0.6f;
        item.z = game.level.getTile((int) item.x, (int) item.y).getFloorHeight(item.x, item.y) + 0.5f;
        item.spawnChance = 1f;
        game.level.SpawnEntity(item);
        Main.log("loot test: put " + Loot.name(item) + " of this game's own making at " + Loot.round(item.x) + ", " + Loot.round(item.y));
    }

    /** Joiner: steps onto an item that is picked up by walking into it. */
    private void walkOnto(Game game, String name) {
        Item item = find(game, name);
        if (item == null) {
            Main.log("loot test: no \"" + name + "\" to walk into");
            return;
        }
        Player me = game.player;
        me.x = item.x + 0.1f;
        me.y = item.y;
        me.xa = 0f;
        me.ya = 0f;
        aim = null;
        Main.log("loot test: walked onto " + Loot.name(item) + " (picked up by touch: " + item.isPickup + ")");
        afterTouch = name;
        afterTouchAt = clock + 1f;
    }

    private String afterTouch;
    private float afterTouchAt;

    private void secondLevelHost() {
        steps.add(new Step(4f, g -> put(g, food(), "Test find F", ox - 0.6f, oy)));
        steps.add(new Step(9f, g -> giveAndToss(g, Game.GetItemManager().GetRandomArmor(1), "Test gift G", 1f)));
        steps.add(new Step(15f, g -> summary(g)));
    }

    private void secondLevelJoiner() {
        steps.add(new Step(6f, g -> pick(g, "Test find F", 1f)));
        steps.add(new Step(10f, g -> face("Test gift G", 1.9f)));
        steps.add(new Step(12f, g -> pick(g, "Test gift G", 1f)));
        steps.add(new Step(15f, g -> summary(g)));
    }

    void frame(Game game, boolean together) {
        if (game.level != level) return;
        if (PARTY > 0) {
            partyFrame(game);
            return;
        }
        if (steps.size == 0) return;
        float delta = Gdx.graphics.getDeltaTime();
        boolean host = loot.main.hosting();
        if (clock < 0f) {
            if (!host || !together) return;
            clock = 0f;
            Player me = game.player;
            hx = me.x;
            hy = me.y;
            Peer other = loot.main.peers().isEmpty() ? null : loot.main.peers().get(0);
            ox = other == null ? 0f : other.x();
            oy = other == null ? 0f : other.y();
            loot.main.send(Link.LOOT_TEST, new byte[] {START});
            Main.log("loot test: the clock starts in " + game.level.levelName + "; host at " + Loot.round(hx) + ", " + Loot.round(hy)
                    + ", the other player at " + Loot.round(ox) + ", " + Loot.round(oy));
        } else {
            clock += delta;
        }
        if (aim != null) aiming(game);
        if (tossing != null) tossingFrame(game);
        if (facing != null) {
            Item item = find(game, facing);
            if (item != null && clock < faceUntil) look(game.player, item);
            if (clock >= faceUntil) facing = null;
        }
        if (raceIn >= 0 && raceIn-- == 0) {
            press(game);
            Main.log("loot test: race " + raceNumber + ": the host presses Use");
        }
        if (goIn >= 0 && goIn-- == 0) {
            sendGo(raceNumber);
            Main.log("loot test: race " + raceNumber + ": told the joiner to press Use");
        }
        if (afterTouch != null && clock >= afterTouchAt) {
            Main.log("loot test: after walking onto \"" + afterTouch + "\", this player holds it: " + holds(game.player, afterTouch));
            afterTouch = null;
        }
        if (next < steps.size && clock >= steps.get(next).at && aim == null && tossing == null) {
            steps.get(next++).act.run(game);
        }
    }

    void received(ByteBuffer body, Game game, Peer from) {
        byte op = body.get();
        if (PARTY > 0) {
            partyReceived(op, body, game, from);
            return;
        }
        if (op == START) {
            if (level == game.level && steps.size > 0) {
                clock = 0f;
                Main.log("loot test: the host's clock starts; this game's too, in " + game.level.levelName);
            }
        } else if (op == SETUP) {
            int race = body.getInt();
            Item item = find(game, raceName(race));
            if (item == null) {
                Main.log("loot test: race " + race + ": this game has no \"" + raceName(race) + "\"");
                return;
            }
            stand(game, item, 1f);
            Main.log("loot test: race " + race + ": standing at the item, " + Loot.round(item.x) + ", " + Loot.round(item.y));
        } else if (op == GO) {
            int race = body.getInt();
            if (race == LATE_RACE) {
                lateUse(game, raceName(race));
                return;
            }
            press(game);
            Main.log("loot test: race " + race + ": the joiner presses Use (the game would use " + Loot.name(Use.picked(game)) + ")");
        }
    }

    // Steps

    private static Item food() {
        return Game.GetItemManager().GetRandomFood();
    }

    /** Host: puts an item on the floor here. */
    private void put(Game game, Item item, String name, float x, float y) {
        if (item == null) {
            Main.log("loot test: no item to put down as " + name);
            return;
        }
        Level here = game.level;
        item.name = name;
        item.x = x;
        item.y = y;
        item.z = here.getTile((int) x, (int) y).getFloorHeight(x, y) + 0.5f;
        item.isActive = true;
        item.spawnChance = 1f;
        here.SpawnEntity(item);
        if (PARTY > 0 && !(item instanceof Gold) && !made.contains(name)) made.add(name);
        Main.log("loot test: put " + Loot.name(item) + " at " + Loot.round(x) + ", " + Loot.round(y) + "; this player's gold " + game.player.gold);
    }

    /** Stands beside the named item (on the side given, +1 or -1 in x) and presses Use on it. */
    private void pick(Game game, String name, float side) {
        Item item = find(game, name);
        if (item == null) {
            Main.log("loot test: no \"" + name + "\" here to pick up");
            return;
        }
        stand(game, item, side);
        aim = new Aim(item, name, "pick up");
        Main.log("loot test: standing beside " + Loot.name(item) + " at " + Loot.round(item.x) + ", " + Loot.round(item.y)
                + " to pick it up; gold " + game.player.gold);
    }

    private void stand(Game game, Item item, float side) {
        Player me = game.player;
        me.x = item.x + side * 0.45f;
        me.y = item.y;
        me.z = game.level.getTile((int) me.x, (int) me.y).getFloorHeight(me.x, me.y) + 0.5f;
        me.xa = 0f;
        me.ya = 0f;
        look(me, item);
    }

    private static void look(Player me, Entity item) {
        float h = (float) Math.hypot(item.x - me.x, item.y - me.y);
        me.rot = (float) Math.atan2(item.x - me.x, item.y - me.y);
        me.yrot = -(float) Math.atan2(me.z + me.eyeHeight - (item.z - 0.34f), Math.max(h, 0.05f));
    }

    private void aiming(Game game) {
        aim.frames++;
        if (aim.target.isActive) look(game.player, aim.target);
        if (aim.frames == 3) {
            Entity seen = Use.picked(game);
            press(game);
            Main.log("loot test: pressing Use to " + aim.label + " \"" + aim.name + "\" (the game would use " + (seen == aim.target ? "it" : Loot.name(seen)) + ")");
        } else if (aim.frames == 30) {
            boolean lies = aim.target.isActive && Ids.listOf(game.level, aim.target) >= 0;
            Main.log("loot test: after the Use press, \"" + aim.name + "\" " + (lies ? "still lies here" : "is gone from here")
                    + "; this player holds it: " + holds(game.player, aim.name) + "; gold " + game.player.gold);
            aim = null;
            if (PARTY > 0) goHome(game);
        }
    }

    /** Puts the item in this player's hand, then drops it with the Drop key (held five frames), facing +x or -x. */
    private void giveAndToss(Game game, Item item, String name, float way) {
        Player me = game.player;
        item.name = name;
        if (!me.addToInventory(item, false)) {
            Main.log("loot test: no room for " + name);
            return;
        }
        me.ChangeHeldItem(me.inventory.indexOf(item, true), false);
        me.rot = (float) Math.atan2(way, 0f);
        me.yrot = -0.2f;
        tossing = item;
        tossFrames = 0;
        Main.log("loot test: " + Loot.name(item) + " is in this player's hand; dropping it with the Drop key");
    }

    private void tossingFrame(Game game) {
        tossFrames++;
        GameInput input = game.input;
        if (tossFrames == 3) hold(input, Actions.Action.DROP, true);
        if (tossFrames == 8) hold(input, Actions.Action.DROP, false);
        if (tossFrames == 9) {
            Main.log("loot test: let go of Drop; " + Loot.name(tossing) + " is " + (game.player.inventory.contains(tossing, true) ? "still in the pack" : "out of the pack")
                    + (tossing.isActive ? ", in the level at " + Loot.round(tossing.x) + ", " + Loot.round(tossing.y) : ""));
        }
        if (tossFrames == 90) {
            Main.log("loot test: " + Loot.name(tossing) + " lies at " + Loot.round(tossing.x) + ", " + Loot.round(tossing.y) + ", " + Loot.round(tossing.z)
                    + (Ids.listOf(game.level, tossing) >= 0 ? "" : " (not in this game's level)") + "; number " + loot.ids.of(tossing));
            tossing = null;
            if (PARTY > 0) goHome(game);
        }
    }

    private void face(String name, float seconds) {
        facing = name;
        faceUntil = clock + seconds;
    }

    private void skeleton(Game game) {
        Monster monster = Game.GetMonsterManager().GetMonster("UNDEAD", "SKELETON");
        if (monster == null) {
            Main.log("loot test: no skeleton");
            return;
        }
        Gold gold = new Gold(7);
        gold.name = "Test gold seven";
        Item potion = Game.GetItemManager().GetRandomPotion();
        potion.name = "Test loot E";
        monster.loot = new Array<Item>();
        monster.loot.add(gold);
        monster.loot.add(potion);
        float x = ox + 2f, y = oy;
        monster.x = x;
        monster.y = y;
        monster.z = game.level.getTile((int) x, (int) y).getFloorHeight(x, y) + 0.5f;
        game.level.SpawnEntity(monster);
        skeleton = monster;
        Main.log("loot test: put a skeleton carrying 7 gold and " + Loot.name(potion) + " at " + Loot.round(x) + ", " + Loot.round(y));
    }

    private void raceSetup(Game game, int race) {
        Item item = find(game, raceName(race));
        if (item == null) {
            Main.log("loot test: race " + race + ": no item");
            return;
        }
        stand(game, item, -1f);
        loot.main.send(Link.LOOT_TEST, ByteBuffer.allocate(5).put(SETUP).putInt(race).array());
        Main.log("loot test: race " + race + ": both players to stand at " + Loot.name(item) + " " + loot.ids.of(item) + " at " + Loot.round(item.x) + ", " + Loot.round(item.y));
    }

    private void raceGo(Game game, int race) {
        Item item = find(game, raceName(race));
        if (item != null) look(game.player, item);
        raceNumber = race;
        int delay = race == LATE_RACE ? 0 : RACE_DELAY[(race - 1) % RACE_DELAY.length];
        if (delay < 0) {
            press(game);
            Main.log("loot test: race " + race + ": the host presses Use, and tells the joiner to in " + -delay + " frame(s)");
            goIn = -delay;
            return;
        }
        raceIn = delay;
        sendGo(race);
        Main.log("loot test: race " + race + ": told the joiner to " + (race == LATE_RACE ? "take it without asking" : "press Use") + "; the host presses in " + raceIn + " frame(s)");
    }

    private int goIn = -1;

    private void sendGo(int race) {
        loot.main.send(Link.LOOT_TEST, ByteBuffer.allocate(5).put(GO).putInt(race).array());
    }

    private void summary(Game game) {
        Player me = game.player;
        StringBuilder held = new StringBuilder();
        int count = 0;
        for (Item item : me.inventory) {
            if (item != null && item.name != null && (item.name.startsWith("Test") || item.name.startsWith("Race"))) {
                held.append(count++ == 0 ? "" : ", ").append(item.name);
            }
        }
        Main.log("loot test: this player (" + (loot.main.hosting() ? "host" : "joiner") + ") holds " + count + " test item(s): " + held
                + "; gold " + me.gold + "; " + loot.ids.size() + " item(s) numbered in " + game.level.levelName);
    }

    // The party script (see the class comment)

    /** Host: the clock stands still while waiting for a player to come back. */
    private boolean waiting;
    private float waitClock, levelClock;
    /** Where this player waits between steps (party script), or null. */
    private float[] home;
    /** Host: test items made (or dropped by a joiner on the host's word) this run, and those left lying on the first floor. */
    private final List<String> made = new ArrayList<String>();
    private final Set<String> leftBehind = new HashSet<String>();
    /** Host: the gold piles picked up: amount, and the finder's slot. */
    private final List<int[]> piles = new ArrayList<int[]>();
    /** Host: what each player said, by report and slot (the host's own is slot 0). */
    private final Map<Integer, Map<Integer, Said>> said = new HashMap<Integer, Map<Integer, Said>>();
    /** Host: a player the level just went to alone, and the seconds until they are asked what they see. */
    private Peer latePeer;
    private float lateIn = -1f, lateCheckIn = -1f;
    private boolean lateDone;
    /** Joiner: the items whose GIVE this game drops, and whose GOT it keeps back (by name, then by number once asked). */
    private String loseName, withholdName;
    private int loseNumber, withholdNumber;

    /** What one player said in answer to a REPORT. */
    private static final class Said {
        final int gold;
        final List<String> held, lying;

        Said(int gold, List<String> held, List<String> lying) {
            this.gold = gold;
            this.held = held;
            this.lying = lying;
        }
    }

    /** Loot, on the host: the level just went to this player alone. */
    void levelSentTo(Game game, Peer peer) {
        if (PARTY == 0 || !loot.main.hosting() || clock < 0f || game.level != level) return;
        latePeer = peer;
        lateIn = 5f;
        lateDone = false;
        Main.log("loot test: the level went to " + peer + " alone; asking what it sees in 5 s");
    }

    /** Loot, on a joiner: whether to drop the host's GIVE of this item, as if it never arrived (once). */
    boolean loseGive(int number) {
        if (number == 0 || number != loseNumber) return false;
        loseNumber = 0;
        return true;
    }

    /** Loot, on a joiner: whether to keep back the GOT for this item (once). */
    boolean withholdAck(int number) {
        if (number == 0 || number != withholdNumber) return false;
        withholdNumber = 0;
        return true;
    }

    private void partyFrame(Game game) {
        float delta = Gdx.graphics.getDeltaTime();
        boolean host = loot.main.hosting();
        levelClock += delta;
        if (host && lateIn >= 0f && (lateIn -= delta) < 0f) lateReport(game);
        if (host && lateCheckIn >= 0f && (lateCheckIn -= delta) < 0f) lateCheck();
        if (aim != null) aiming(game);
        if (tossing != null) tossingFrame(game);
        if (!host) return;
        if (raceIn >= 0 && raceIn-- == 0) {
            press(game);
            Main.log("loot test: race " + raceNumber + ": the host presses Use");
        }
        if (goIn >= 0 && goIn-- == 0) {
            sendGo(raceNumber);
            Main.log("loot test: race " + raceNumber + ": told the joiners to press Use");
        }
        if (clock < 0f) {
            if (dungeons < 1 || dungeons > 2 || steps.size > 0 || next > 0) return;
            int here = herePeers().size();
            if (here < PARTY && !(dungeons == 2 && levelClock > START_ANYWAY && here > 0)) return;
            startParty(game);
            return;
        }
        if (waiting) {
            waitClock += delta;
            if (!lateDone && waitClock < WAIT_FOR_RETURN) return;
            waiting = false;
            Main.log("loot test: " + (lateDone ? "the player who left is back and has been checked" : "WRONG: nobody came back in " + (int) WAIT_FOR_RETURN + " s")
                    + "; the script goes on");
        }
        clock += delta;
        if (next < steps.size && clock >= steps.get(next).at && aim == null && tossing == null) {
            Step step = steps.get(next++);
            if (step.act != null) {
                step.act.run(game);
            } else if (!lateDone) {
                waiting = true;
                waitClock = 0f;
                Main.log("loot test: waiting (up to " + (int) WAIT_FOR_RETURN + " s) for player 2 to come back");
            }
        }
    }

    private List<Peer> herePeers() {
        List<Peer> here = new ArrayList<Peer>();
        for (Peer peer : loot.main.peers()) {
            if (peer.here()) here.add(peer);
        }
        return here;
    }

    private void startParty(Game game) {
        clock = 0f;
        next = 0;
        steps.clear();
        Player me = game.player;
        hx = me.x;
        hy = me.y;
        home = new float[] {hx, hy};
        List<Integer> slots = new ArrayList<Integer>();
        for (Peer peer : herePeers()) slots.add(peer.slot());
        if (run == 0) run = 10 + new java.util.Random().nextInt(90);
        runTag = " #" + run;
        ByteBuffer start = ByteBuffer.allocate(14);
        start.put(START).put((byte) 1).put((byte) dungeons).put((byte) slots.size()).putFloat(hx).putFloat(hy).put((byte) run);
        loot.main.send(Link.LOOT_TEST, start.array());
        Main.log("loot test: the party clock starts in " + game.level.levelName + " (dungeon level " + dungeons + ") with " + (slots.size() + 1)
                + " players (joiners in slots " + slots + "); host at " + Loot.round(hx) + ", " + Loot.round(hy) + "; this run's test items end in \"" + runTag + "\"");
        if (dungeons == 1) partyFirstLevel(slots);
        else partySecondLevel(slots);
    }

    /** This run's number (host: chosen when the clock first starts; joiner: from START), so items left from an earlier run are not counted. */
    private int run;
    private String runTag = "";

    /** A party test item's name: the name, then this run's tag. */
    private String n(String name) {
        return name + runTag;
    }

    private String partyRace(int race) {
        return n(raceName(race));
    }

    private void at(float time, Act act) {
        steps.add(new Step(time, act));
    }

    private void partyFirstLevel(final List<Integer> slots) {
        at(2f, g -> put(g, food(), n("Test find A"), hx + 1f, hy));
        at(3.5f, g -> pick(g, n("Test find A"), -1f));
        float t = 6f;
        for (final int slot : slots) {
            final String name = n("Test find B" + slot);
            at(t, g -> put(g, food(), name, hx + 2f, hy));
            at(t + 1.5f, g -> command(slot, PICK, 1f, 0f, name, ""));
            t += 3f;
        }

        // A drop by each player, picked up by the next.
        t += 1f;
        final List<Integer> everyone = new ArrayList<Integer>();
        everyone.add(0);
        everyone.addAll(slots);
        for (int i = 0; i < everyone.size(); i++) {
            final int dropper = everyone.get(i), picker = everyone.get((i + 1) % everyone.size());
            final String name = n("Test gift C" + dropper);
            at(t, g -> {
                made.add(name);
                if (dropper == 0) {
                    stand(g, hx + 2f, hy);
                    giveAndToss(g, Game.GetItemManager().GetRandomArmor(1), name, -1f);
                } else {
                    command(dropper, DROP, hx + 2f, hy, name, "");
                }
            });
            at(t + 4.5f, g -> {
                Main.log("loot test: " + name + ", dropped by player " + dropper + ", is for player " + picker + " to pick up");
                if (picker == 0) pick(g, name, 1f);
                else command(picker, PICK, 1f, 0f, name, "");
            });
            t += 7f;
        }

        // Gold, split among everyone.
        at(t, g -> report(g, GOLD_BEFORE));
        t += 2f;
        at(t, g -> putGold(g, 7, 0, hx + 1f));
        at(t + 1.5f, g -> pick(g, n("Test gold 7"), -1f));
        t += 3.5f;
        final int[] amounts = {11, 10, 13, 9, 8, 12, 14};
        for (int k = 0; k < slots.size(); k++) {
            final int slot = slots.get(k), amount = amounts[k % amounts.length];
            at(t, g -> putGold(g, amount, slot, hx + 2f));
            at(t + 1.5f, g -> command(slot, PICK, 1f, 0f, n("Test gold " + amount), ""));
            t += 3.5f;
        }
        at(t + 0.5f, g -> report(g, GOLD_AFTER));
        at(t + 3.5f, g -> checkGold());
        t += 5f;

        // Races: everyone at one item, all pressing Use at once.
        final int[] delays = {-1, 0, 2};
        for (int r = 1; r <= delays.length; r++) {
            final int race = r, delay = delays[r - 1];
            at(t, g -> put(g, food(), partyRace(race), hx + 2f, hy));
            at(t + 0.7f, g -> {
                Item item = find(g, partyRace(race));
                if (item == null) return;
                stand(g, item, -1f, 0f);
                loot.main.send(Link.LOOT_TEST, ByteBuffer.allocate(5).put(SETUP).putInt(race).array());
                Main.log("loot test: race " + race + ": every player to stand round " + Loot.name(item) + " " + loot.ids.of(item));
            });
            at(t + 2.5f, g -> {
                Item item = find(g, partyRace(race));
                if (item != null) look(g.player, item);
                raceNumber = race;
                if (delay < 0) {
                    press(g);
                    goIn = -delay;
                    Main.log("loot test: race " + race + ": the host presses Use, and tells the joiners to in " + -delay + " frame(s)");
                } else {
                    raceIn = delay;
                    sendGo(race);
                    Main.log("loot test: race " + race + ": told the joiners to press Use; the host presses in " + delay + " frame(s)");
                }
            });
            at(t + 4.2f, g -> report(g, RACE_REPORT + race));
            at(t + 6.5f, g -> checkRace(race));
            t += 7.5f;
        }

        // A player who leaves with an item on its way to them, and comes back.
        if (slots.contains(2)) {
            at(t, g -> {
                put(g, food(), n("Test promise P"), hx + 1f, hy);
                put(g, Game.GetItemManager().GetRandomArmor(1), n("Test promise Q"), hx + 3f, hy);
            });
            at(t + 1f, g -> command(2, TRAP, 0f, 0f, n("Test promise P"), n("Test promise Q")));
            at(t + 1.5f, g -> command(2, PICK, 1f, 0f, n("Test promise P"), ""));
            at(t + 4f, g -> command(2, PICK, -1f, 0f, n("Test promise Q"), ""));
            at(t + 7f, g -> command(2, LEAVE, 0f, 0f, "", ""));
            at(t + 10f, g -> Main.log("loot test: test items lying here now: " + lyingHere()));
            steps.add(new Step(t + 10.5f, null));
            t += 11.5f;
        }

        at(t, g -> report(g, CENSUS));
        at(t + 3.5f, g -> checkCensus(CENSUS, true));
        at(t + 5f, g -> summary(g));
        at(t + 6f, g -> {
            Main.log("loot test: taking the stairs down");
            StairsGate.letThrough("the loot test's own stairs down");
            GameApplication.ShowLevelChangeScreen(new Stairs(Stairs.StairDirection.down));
        });
    }

    private void partySecondLevel(List<Integer> slots) {
        float t = 3f;
        for (final int slot : slots) {
            final String name = n("Test find F" + slot);
            at(t, g -> put(g, food(), name, hx + 2f, hy));
            at(t + 1.5f, g -> command(slot, PICK, 1f, 0f, name, ""));
            t += 3f;
        }
        at(t + 1f, g -> report(g, CENSUS + 1));
        at(t + 4.5f, g -> checkCensus(CENSUS + 1, false));
        at(t + 5.5f, g -> summary(g));
    }

    private void putGold(Game game, int amount, int finder, float x) {
        put(game, new Gold(amount), n("Test gold " + amount), x, hy);
        piles.add(new int[] {amount, finder});
    }

    /** Host: tells the player in this slot (255: every joiner) to do something. */
    private void command(int slot, byte kind, float a, float b, String name, String other) {
        byte[] one = name.getBytes(Characters.UTF8), two = other.getBytes(Characters.UTF8);
        ByteBuffer body = ByteBuffer.allocate(3 + 8 + 4 + one.length + two.length);
        body.put(CMD).put((byte) slot).put(kind).putFloat(a).putFloat(b);
        body.putShort((short) one.length).put(one).putShort((short) two.length).put(two);
        Peer peer = slot == 255 ? null : loot.main.peer(slot);
        if (slot != 255 && peer == null) {
            Main.log("loot test: WRONG: no player " + slot + " to tell (kind " + kind + ", " + name + ")");
            return;
        }
        if (peer != null) loot.main.sendTo(peer, Link.LOOT_TEST, body.array());
        else loot.main.send(Link.LOOT_TEST, body.array());
        if (kind != REPORT) Main.log("loot test: told player " + slot + " to " + (kind == PICK ? "pick up" : kind == DROP ? "drop" : kind == TRAP ? "lose the GIVE of and keep quiet about" : "leave")
                + (name.isEmpty() ? "" : " \"" + name + "\"") + (other.isEmpty() ? "" : " and \"" + other + "\""));
    }

    /** Host: every player says how much gold it has, what it holds and what it sees lying; the host's own is noted now. */
    private void report(Game game, int tag) {
        said.put(tag, new HashMap<Integer, Said>());
        said.get(tag).put(0, new Said(game.player.gold, heldHere(game.player), lyingHere()));
        command(255, REPORT, tag, 0f, "", "");
        Main.log("loot test: asked every player for report " + tag + "; the host has " + game.player.gold + " gold, holds " + heldHere(game.player));
    }

    private void lateReport(Game game) {
        lateIn = -1f;
        if (latePeer == null || !loot.main.peers().contains(latePeer)) {
            Main.log("loot test: WRONG: the player the level went to is gone again");
            lateDone = true;
            return;
        }
        said.put(LATE, new HashMap<Integer, Said>());
        said.get(LATE).put(0, new Said(game.player.gold, heldHere(game.player), lyingHere()));
        command(latePeer.slot(), REPORT, LATE, 0f, "", "");
        lateCheckIn = 3f;
    }

    private void lateCheck() {
        lateCheckIn = -1f;
        Map<Integer, Said> got = said.get(LATE);
        Said host = got.get(0), theirs = latePeer == null ? null : got.get(latePeer.slot());
        if (theirs == null) {
            Main.log("loot test: late check: WRONG: no answer from " + latePeer);
        } else {
            List<String> mine = sorted(host.lying), seen = sorted(theirs.lying);
            boolean same = mine.equals(seen);
            Main.log("loot test: late check: " + latePeer + " sees " + seen.size() + " test item(s) lying, the host " + mine.size() + ": " + (same ? "the same: right" : "WRONG: host " + mine + ", theirs " + seen)
                    + "; it holds " + theirs.held + ", gold " + theirs.gold
                    + (made.contains(n("Test promise P")) ? "; \"Test promise P\" lies here: " + mine.contains(n("Test promise P")) + ", they hold \"Test promise Q\": " + theirs.held.contains(n("Test promise Q"))
                    + (mine.contains(n("Test promise P")) && theirs.held.contains(n("Test promise Q")) && !theirs.held.contains(n("Test promise P")) ? " (right)" : " (WRONG)") : ""));
        }
        lateDone = true;
    }

    private void checkGold() {
        Map<Integer, Said> before = said.get(GOLD_BEFORE), after = said.get(GOLD_AFTER);
        if (before == null || after == null) return;
        int players = before.size();
        Map<Integer, Integer> expect = new TreeMap<Integer, Integer>();
        for (Integer slot : before.keySet()) expect.put(slot, 0);
        int put = 0;
        for (int[] pile : piles) {
            int amount = pile[0], finder = pile[1], each = amount / players;
            put += amount;
            for (Integer slot : before.keySet()) expect.put(slot, expect.get(slot) + (slot == finder ? amount - each * (players - 1) : each));
        }
        StringBuilder line = new StringBuilder();
        boolean right = after.size() == players;
        int gained = 0;
        for (Integer slot : before.keySet()) {
            Said was = before.get(slot), now = after.get(slot);
            if (now == null) {
                line.append("; player ").append(slot).append(" did not say");
                right = false;
                continue;
            }
            int gain = now.gold - was.gold;
            gained += gain;
            right &= gain == expect.get(slot);
            line.append("; player ").append(slot).append(" ").append(was.gold).append(" -> ").append(now.gold).append(" (+").append(gain)
                    .append(", expected +").append(expect.get(slot)).append(")");
        }
        right &= gained == put;
        Main.log("loot test: gold check, " + players + " players, piles " + pilesText() + " = " + put + line + "; gained in all " + gained + ": "
                + (right ? "right" : "WRONG"));
    }

    private String pilesText() {
        StringBuilder out = new StringBuilder();
        for (int[] pile : piles) out.append(out.length() == 0 ? "" : " + ").append(pile[0]).append(" (found by player ").append(pile[1]).append(")");
        return out.toString();
    }

    private void checkRace(int race) {
        Map<Integer, Said> got = said.get(RACE_REPORT + race);
        if (got == null) return;
        String name = partyRace(race);
        List<Integer> holders = new ArrayList<Integer>();
        for (Map.Entry<Integer, Said> entry : got.entrySet()) {
            if (entry.getValue().held.contains(name)) holders.add(entry.getKey());
        }
        boolean lies = got.get(0).lying.contains(name);
        int times = holders.size() + (lies ? 1 : 0);
        Main.log("loot test: race " + race + ": " + got.size() + " players answered; held by " + (holders.isEmpty() ? "nobody" : "player(s) " + holders)
                + (lies ? ", still lying here" : "") + "; it exists " + times + " time(s): " + (times == 1 && got.size() == herePeers().size() + 1 ? "right" : "WRONG"));
    }

    private void checkCensus(int tag, boolean firstFloor) {
        Map<Integer, Said> got = said.get(tag);
        if (got == null) return;
        Said host = got.get(0);
        List<String> doubled = new ArrayList<String>(), lost = new ArrayList<String>(), where = new ArrayList<String>();
        for (String name : made) {
            if (leftBehind.contains(name)) continue;
            int times = 0;
            StringBuilder at = new StringBuilder();
            if (host.lying.contains(name)) {
                times++;
                at.append("lying");
            }
            for (Map.Entry<Integer, Said> entry : got.entrySet()) {
                for (String held : entry.getValue().held) {
                    if (held.equals(name)) {
                        times++;
                        at.append(at.length() == 0 ? "" : "+").append("player ").append(entry.getKey());
                    }
                }
            }
            where.add(name + ": " + (at.length() == 0 ? "nowhere" : at.toString()));
            if (times > 1) doubled.add(name);
            if (times == 0) lost.add(name);
        }
        StringBuilder views = new StringBuilder();
        boolean sameViews = true;
        List<String> mine = sorted(host.lying);
        int goldNow = 0;
        for (Map.Entry<Integer, Said> entry : got.entrySet()) {
            goldNow += entry.getValue().gold;
            if (entry.getKey() == 0) continue;
            boolean same = sorted(entry.getValue().lying).equals(mine);
            sameViews &= same;
            views.append("; player ").append(entry.getKey()).append(same ? " sees the same" : " sees " + sorted(entry.getValue().lying));
        }
        boolean everyone = got.size() == loot.main.peers().size() + 1;
        Main.log("loot test: census " + tag + ": " + got.size() + " players answered" + (everyone ? "" : " (WRONG: " + (loot.main.peers().size() + 1) + " in the session)")
                + "; " + where);
        Main.log("loot test: census " + tag + ": " + (made.size() - leftBehind.size()) + " test item(s) to find, " + doubled.size() + " doubled " + doubled + ", "
                + lost.size() + " lost " + lost + "; " + mine.size() + " lying here " + mine + views + "; gold of all players " + goldNow + ": "
                + (doubled.isEmpty() && lost.isEmpty() && sameViews && everyone ? "right" : "WRONG"));
        if (firstFloor) leftBehind.addAll(host.lying);
    }

    private static List<String> sorted(List<String> names) {
        List<String> out = new ArrayList<String>(names);
        Collections.sort(out);
        return out;
    }

    /** Test items in this player's pack and equipment (not gold). */
    private static List<String> heldHere(Player player) {
        List<String> out = new ArrayList<String>();
        for (Item item : player.inventory) {
            if (testItem(item)) out.add(item.name);
        }
        for (Item item : player.equippedItems.values()) {
            if (testItem(item) && !player.inventory.contains(item, true)) out.add(item.name);
        }
        return out;
    }

    /** Test items lying in the shared level, as this game numbers them (not gold). */
    private List<String> lyingHere() {
        List<String> out = new ArrayList<String>();
        for (IntMap.Entry<Entity> entry : loot.ids.entries()) {
            if (entry.value instanceof Item && entry.value.isActive && testItem((Item) entry.value)) out.add(((Item) entry.value).name);
        }
        return out;
    }

    private static boolean testItem(Item item) {
        return item != null && !(item instanceof Gold) && item.name != null && (item.name.startsWith("Test") || item.name.startsWith("Race"));
    }

    private void partyReceived(byte op, ByteBuffer body, Game game, Peer from) {
        boolean host = loot.main.hosting();
        if (host) {
            if (op != REPLY) return;
            int tag = body.getInt(), slot = body.get() & 0xff, gold = body.getInt();
            List<String> held = names(body), lying = names(body);
            if (slot != from.slot()) Main.log("loot test: WRONG: a report from " + from + " says it is player " + slot);
            Map<Integer, Said> got = said.get(tag);
            if (got != null) got.put(from.slot(), new Said(gold, held, lying));
            Main.log("loot test: report " + tag + " from " + from + ": gold " + gold + ", holds " + held + ", sees lying " + sorted(lying));
            return;
        }
        if (op == START) {
            body.get();   // the script
            int levelIndex = body.get(), joiners = body.get();
            float x = body.getFloat(), y = body.getFloat();
            run = body.hasRemaining() ? body.get() & 0xff : 0;
            runTag = " #" + run;
            int slot = loot.main.mySlot();
            home = new float[] {x + 4.2f, y + 0.25f * (slot - 2)};
            goHome(game);
            Main.log("loot test: the host's party clock starts in dungeon level " + levelIndex + " with " + joiners + " joiner(s); this game is player " + slot);
        } else if (op == SETUP) {
            int race = body.getInt();
            Item item = find(game, partyRace(race));
            if (item == null) {
                Main.log("loot test: race " + race + ": this game has no \"" + partyRace(race) + "\"");
                return;
            }
            int slot = loot.main.mySlot();
            float[][] round = {{0.45f, 0f}, {0f, -0.3f}, {0f, 0.3f}, {0.3f, 0.3f}, {0.3f, -0.3f}};
            float[] spot = round[(slot - 1) % round.length];
            stand(game, item, spot[0] / 0.45f, spot[1]);
            Main.log("loot test: race " + race + ": standing by the item at " + Loot.round(game.player.x) + ", " + Loot.round(game.player.y));
        } else if (op == GO) {
            int race = body.getInt();
            press(game);
            Main.log("loot test: race " + race + ": this player presses Use (the game would use " + Loot.name(Use.picked(game)) + ")");
        } else if (op == CMD) {
            int slot = body.get() & 0xff;
            byte kind = body.get();
            float a = body.getFloat(), b = body.getFloat();
            String name = text(body), other = text(body);
            if (slot != 255 && slot != loot.main.mySlot()) return;
            if (kind == PICK) {
                Item item = find(game, name);
                if (item != null && name.equals(loseName)) loseNumber = loot.ids.of(item);
                if (item != null && name.equals(withholdName)) withholdNumber = loot.ids.of(item);
                pickBeside(game, name, a, b);
            } else if (kind == DROP) {
                stand(game, a, b);
                giveAndToss(game, Game.GetItemManager().GetRandomArmor(1), name, -1f);
            } else if (kind == REPORT) {
                reply(game, (int) a);
            } else if (kind == TRAP) {
                loseName = name;
                withholdName = other;
                Main.log("loot test: this game will drop the host's GIVE of \"" + name + "\" and not say it has \"" + other + "\"");
            } else if (kind == LEAVE) {
                leave(game);
            }
        }
    }

    private void reply(Game game, int tag) {
        List<String> held = heldHere(game.player), lying = lyingHere();
        int size = 4 + 1 + 4 + 4;
        for (String name : held) size += 2 + name.getBytes(Characters.UTF8).length;
        for (String name : lying) size += 2 + name.getBytes(Characters.UTF8).length;
        ByteBuffer body = ByteBuffer.allocate(1 + size);
        body.put(REPLY).putInt(tag).put((byte) loot.main.mySlot()).putInt(game.player.gold);
        putNames(body, held);
        putNames(body, lying);
        loot.main.send(Link.LOOT_TEST, body.array());
        Main.log("loot test: report " + tag + ": this player (" + loot.main.mySlot() + ") has " + game.player.gold + " gold, holds " + held + ", sees lying " + sorted(lying));
    }

    private static void putNames(ByteBuffer body, List<String> names) {
        body.putShort((short) names.size());
        for (String name : names) {
            byte[] bytes = name.getBytes(Characters.UTF8);
            body.putShort((short) bytes.length).put(bytes);
        }
    }

    private static List<String> names(ByteBuffer body) {
        int count = body.getShort();
        if (count < 0 || count > 1000) throw new IllegalArgumentException(count + " names");
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < count; i++) out.add(text(body));
        return out;
    }

    private static String text(ByteBuffer body) {
        int length = body.getShort();
        if (length < 0 || length > body.remaining()) throw new IllegalArgumentException("a name of " + length + " bytes");
        byte[] bytes = new byte[length];
        body.get(bytes);
        return new String(bytes, Characters.UTF8);
    }

    /** Joiner: leaves the session as F11 does, and closes the game a few seconds later (for run-party's --again). */
    private void leave(Game game) {
        Main.log("loot test: leaving the session (F11), and closing the game in 4 s");
        final GameInput input = GameApplication.instance == null ? null : GameApplication.instance.input;
        if (input == null) return;
        input.keysDown[Input.Keys.F11] = true;
        Thread later = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(300);
                    Gdx.app.postRunnable(new Runnable() {
                        @Override
                        public void run() {
                            input.keysDown[Input.Keys.F11] = false;
                        }
                    });
                    Thread.sleep(4000);
                    Gdx.app.postRunnable(new Runnable() {
                        @Override
                        public void run() {
                            Main.log("loot test: closing the game");
                            Gdx.app.exit();
                        }
                    });
                } catch (InterruptedException stop) {
                    // nothing to do
                }
            }
        }, "Delver Multiplayer loot test");
        later.setDaemon(true);
        later.start();
    }

    /** Stands beside the named item (side +1 or -1 in x, and dy in y) and presses Use on it. */
    private void pickBeside(Game game, String name, float side, float dy) {
        Item item = find(game, name);
        if (item == null) {
            Main.log("loot test: no \"" + name + "\" here to pick up");
            if (PARTY > 0) goHome(game);
            return;
        }
        stand(game, item, side, dy);
        aim = new Aim(item, name, "pick up");
        Main.log("loot test: standing beside " + Loot.name(item) + " " + loot.ids.of(item) + " at " + Loot.round(item.x) + ", " + Loot.round(item.y)
                + " to pick it up; gold " + game.player.gold);
    }

    private void stand(Game game, Item item, float side, float dy) {
        Player me = game.player;
        me.x = item.x + side * 0.45f;
        me.y = item.y + dy;
        me.z = game.level.getTile((int) me.x, (int) me.y).getFloorHeight(me.x, me.y) + 0.5f;
        me.xa = 0f;
        me.ya = 0f;
        look(me, item);
    }

    private static void stand(Game game, float x, float y) {
        Player me = game.player;
        me.x = x;
        me.y = y;
        me.z = game.level.getTile((int) x, (int) y).getFloorHeight(x, y) + 0.5f;
        me.xa = 0f;
        me.ya = 0f;
    }

    private void goHome(Game game) {
        if (home == null || game.level != level) return;
        stand(game, home[0], home[1]);
    }

    // Helpers

    /** The named item lying in this game's level (on the joiner, one of the host's numbered items first). */
    private Item find(Game game, String name) {
        for (IntMap.Entry<Entity> entry : loot.ids.entries()) {
            if (entry.value instanceof Item && entry.value.isActive && name.equals(((Item) entry.value).name)) return (Item) entry.value;
        }
        for (Array<Entity> list : Ids.lists(game.level)) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (entity instanceof Item && entity.isActive && name.equals(((Item) entity).name)) return (Item) entity;
            }
        }
        return null;
    }

    private static boolean holds(Player player, String name) {
        for (Item item : player.inventory) {
            if (item != null && name.equals(item.name)) return true;
        }
        return false;
    }

    private static void press(Game game) {
        Use.pressAsAKey();
    }

    private static void hold(GameInput input, Actions.Action action, boolean down) {
        Integer key = Actions.keyBindings.get(action);
        if (input != null && key != null && key > 0 && key < input.keysDown.length) input.keysDown[key] = down;
    }

    private static boolean inDungeon(Game game) {
        String name = game.level.levelName;
        return name != null && name.startsWith("Dungeon");
    }
}
