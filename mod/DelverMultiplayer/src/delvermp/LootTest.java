package delvermp;

import com.badlogic.gdx.Gdx;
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
 */
final class LootTest {
    static final boolean ON = Dev.has("loot");

    private static final byte START = 1, SETUP = 2, GO = 3;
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
        if (!inDungeon(game)) return;
        dungeons++;
        boolean host = loot.main.hosting();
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
        if (game.level != level || steps.size == 0) return;
        float delta = Gdx.graphics.getDeltaTime();
        boolean host = loot.main.hosting();
        if (clock < 0f) {
            if (!host || !together) return;
            clock = 0f;
            Player me = game.player;
            hx = me.x;
            hy = me.y;
            ox = loot.main.otherX();
            oy = loot.main.otherY();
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

    void received(ByteBuffer body, Game game) {
        byte op = body.get();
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
        Integer key = Actions.keyBindings.get(Actions.Action.USE);
        if (key != null && game.input != null) game.input.keyEvents.add(key);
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
