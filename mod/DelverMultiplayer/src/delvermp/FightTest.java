package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.entities.items.Bow;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.dungeoneer.entities.items.Potion;
import com.interrupt.dungeoneer.entities.items.Wand;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;

/**
 * Test-only fighting, for games with nobody at the keyboard. Off unless DELVERMP_TEST names these options
 * (times are seconds since this game first had both players in a dungeon level):
 *
 *   arm=ITEM    on reaching a dungeon level, put the item called ITEM (from data/items.dat: "Iron sword",
 *               "Shortbow", "Missile wand", "Fire wand", "Iron dagger", ...) in this player's hands; a bow
 *               comes with 99 arrows and a wand with 99 charges
 *   fight=T     from T on, attack through the game's own input: hold the attack key for a full charge, let
 *               go, rest, again, always turned to the target
 *   toss=T      from T on, throw what is in hand the game's own way (hold the drop key, let go), and take a
 *               new ITEM in hand after each throw
 *   aim=player  the target is the nearest other player's stand-in (to show the players don't hurt each
 *               other); otherwise the nearest living monster in sight
 *   reach       before each attack, stand 0.9 tiles from the target (put there, not walked)
 *   pitch=R     look up (R > 0) or down (R < 0) by R radians while attacking (0 unless given); a potion
 *               thrown down breaks on the floor just ahead
 *   potion=TYPE make an armed potion one of the game's potion types (magic, poison, paralyze, health, ...),
 *               so what its explosion does is known
 *   fightfor=S  stop S seconds after starting (40 unless given)
 *   away=T      at T, go (put, not walked) to a free tile more than 17 tiles from every other player, where
 *               the game runs nothing near them for this player
 *   bait=ITEM   (host) from 2 seconds after both players are in a dungeon level, once there is a monster, lay the item called ITEM (a potion, say)
 *               on the floor 0.6 tiles behind the living monster nearest the first other player shown (as they see it), to show what a
 *               joiner's game does to the host's items caught in its explosions
 *
 * "Both players" above means this player and at least one other. And while testing, every change in this
 * player's experience, level or kill count is logged.
 *
 * With three games: one joiner fights (arm=, fight=, reach: it is put beside the monster wherever it is) while
 * the other only watches; the fighter's log should say the kill was "this player"'s and its experience went up,
 * the watcher's and the host's that the kill was that player's, and the watcher's experience should not move.
 */
final class FightTest {
    private static final float HOLD = 0.9f, REST = 0.9f;

    private final Mirror mirror;
    private final String arm = Dev.value("arm");
    private final float fightAt = seconds("fight"), tossAt = seconds("toss"), lasting = Dev.value("fightfor") == null ? 40f : seconds("fightfor");
    private final boolean aimAtPlayer = "player".equals(Dev.value("aim")), reach = Dev.has("reach");
    private final float pitch = Dev.value("pitch") == null ? 0f : seconds("pitch");
    private final String potion = Dev.value("potion");
    private final float awayAt = seconds("away");
    private boolean gone;
    private final String bait = Dev.value("bait");
    private boolean baited;

    private Level level;
    private boolean armed;
    private float clock = -1f, phaseClock;
    private boolean holding;
    private int attacks;
    private int lastExp = -1, lastLevel, lastKills;
    private Entity lastTarget;
    private boolean saidNone;

    private FightTest(Mirror mirror) {
        this.mirror = mirror;
    }

    static FightTest ifWanted(Mirror mirror) {
        return MirrorTest.ON ? new FightTest(mirror) : null;
    }

    private static float seconds(String option) {
        String value = Dev.value(option);
        try {
            return value == null ? -1f : Float.parseFloat(value.trim());
        } catch (NumberFormatException bad) {
            return -1f;
        }
    }

    void levelShared(Game game) {
        if (level != game.level) {
            release(game);
            level = game.level;
            clock = -1f;
            holding = false;
            phaseClock = 0f;
        }
    }

    void frame(Game game, boolean together) {
        Player me = game.player;
        logExperience(me);
        if (game.level != level || !inDungeon(game)) return;
        if (arm != null && !armed) {
            armed = true;
            arm(me, "on reaching " + game.level.levelName);
        }
        if (clock < 0f) {
            if (!together) return;
            clock = 0f;
        }
        float delta = Gdx.graphics.getDeltaTime();
        clock += delta;
        if (bait != null && !baited && mirror.main.hosting() && clock >= 2f) baited = layBait(game, clock > 30f);
        if (!gone && awayAt >= 0f && clock >= awayAt) {
            gone = true;
            goAway(game);
        }
        float start = fightAt >= 0f ? fightAt : tossAt;
        if (start < 0f || clock < start) return;
        if (clock > start + lasting || me.isDead) {
            release(game);
            return;
        }
        Entity target = target(game);
        if (target == null) {
            if (lastTarget != null || attacks == 0 && !saidNone) Main.log("fight test: nothing to attack");
            saidNone = true;
            lastTarget = null;
            release(game);
            return;
        }
        if (target != lastTarget) {
            lastTarget = target;
            Main.log("fight test: target " + name(target) + " at " + Mirror.round(target.x) + ", " + Mirror.round(target.y) + ", "
                    + Mirror.round(distance(me, target)) + " tiles away");
        }
        boolean throwing = fightAt < 0f;
        phaseClock += delta;
        if (!holding && phaseClock >= REST) {
            holding = true;
            phaseClock = 0f;
            if (throwing && me.GetHeldItem() == null && arm != null) arm(me, "for the next throw");
            if (reach) standBy(game, target);
            attacks++;
            Main.log("fight test: " + (throwing ? "throw " : "attack ") + attacks + " with " + heldName(me) + " at " + name(target) + ", "
                    + Mirror.round(distance(me, target)) + " tiles away");
        } else if (holding && phaseClock >= HOLD) {
            holding = false;
            phaseClock = 0f;
        }
        face(me, target, pitch);
        key(game.input, throwing ? Actions.Action.DROP : Actions.Action.ATTACK, holding);
    }

    private void release(Game game) {
        if (!holding || game == null) return;
        holding = false;
        key(game.input, Actions.Action.ATTACK, false);
        key(game.input, Actions.Action.DROP, false);
    }

    private static void key(GameInput input, Actions.Action action, boolean down) {
        Integer key = Actions.keyBindings.get(action);
        if (input != null && key != null && key >= 0 && key < input.keysDown.length) input.keysDown[key] = down;
    }

    /** The stand-in of the other player nearest this one, or null when none is shown. */
    private Entity nearestPlayer(Player me) {
        Entity best = null;
        for (Peer peer : mirror.main.peers()) {
            Entity standIn = peer.standIn();
            if (standIn != null && (best == null || distance(me, standIn) < distance(me, best))) best = standIn;
        }
        return best;
    }

    /** The first other player shown in this level (the lowest slot), or null. */
    private Peer firstShown() {
        for (Peer peer : mirror.main.peers()) {
            if (peer.standIn() != null) return peer;
        }
        return null;
    }

    private Entity target(Game game) {
        Player me = game.player;
        if (aimAtPlayer) return nearestPlayer(me);
        Entity best = null;
        float bestDistance = 8f;
        if (mirror.main.hosting()) {
            for (Entity entity : game.level.entities) {
                if (entity instanceof Monster) best = nearer(game, me, entity, best, bestDistance, reach);
                if (best != null) bestDistance = distance(me, best);
            }
        } else {
            for (IntMap.Entry<Entity> entry : mirror.ids.entries()) {
                best = nearer(game, me, entry.value, best, bestDistance, reach);
                if (best != null) bestDistance = distance(me, best);
            }
        }
        return best;
    }

    /** The nearer of the two living monsters; in sight, unless the player is to be put beside it. */
    private static Entity nearer(Game game, Player me, Entity entity, Entity best, float bestDistance, boolean anywhere) {
        if (!(entity instanceof Monster) || !entity.isActive || !((Monster) entity).isAlive()) return best;
        float d = distance(me, entity);
        if (d >= bestDistance || !(anywhere || game.level.canSee(me.x, me.y, entity.x, entity.y))) return best;
        return entity;
    }

    private static void face(Player me, Entity target, float pitch) {
        me.rot = (float) Math.atan2(target.x - me.x, target.y - me.y);
        me.yrot = pitch;
    }

    /** Stands 0.9 tiles from the target: short of it on the line from here, or else on any free side of it. */
    private static void standBy(Game game, Entity target) {
        Player me = game.player;
        double from = Math.atan2(me.y - target.y, me.x - target.x);
        for (int i = 0; i < 16; i++) {
            double angle = from + (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2) * Math.PI / 8;
            float x = target.x + (float) Math.cos(angle) * 0.9f, y = target.y + (float) Math.sin(angle) * 0.9f;
            if (!game.level.isFree(x, y, me.z, me.collision, 0.5f, false, null)) continue;
            me.x = x;
            me.y = y;
            me.xa = 0f;
            me.ya = 0f;
            return;
        }
    }

    /** To a free, flat tile out of the game's reach of every other player here (more than 17 tiles either way). */
    private void goAway(Game game) {
        Level level = game.level;
        Player me = game.player;
        java.util.List<Peer> others = new java.util.ArrayList<Peer>();
        for (Peer peer : mirror.main.peers()) {
            if (peer.here()) others.add(peer);
        }
        for (int y = 1; y < level.height - 1; y++) {
            for (int x = 1; x < level.width - 1; x++) {
                boolean near = false;
                for (Peer peer : others) near |= Math.abs(x + 0.5f - peer.x()) <= 18f && Math.abs(y + 0.5f - peer.y()) <= 18f;
                if (near) continue;
                com.interrupt.dungeoneer.tiles.Tile tile = level.getTile(x, y);
                if (!tile.IsFree() || tile.isWater() || tile.ceilHeight - tile.floorHeight < 1f) continue;
                if (level.checkEntityCollision(x + 0.5f, y + 0.5f, tile.floorHeight + 0.5f, 0.3f) != null) continue;
                me.x = x + 0.5f;
                me.y = y + 0.5f;
                me.z = tile.floorHeight + 0.5f;
                me.xa = 0f;
                me.ya = 0f;
                StringBuilder far = new StringBuilder();
                for (Peer peer : others) {
                    far.append(far.length() == 0 ? "" : ", ").append(Mirror.round((float) Math.hypot(me.x - peer.x(), me.y - peer.y()))).append(" from ").append(peer);
                }
                Main.log("fight test: went away to " + me.x + ", " + me.y + " (tiles " + far + ")");
                return;
            }
        }
        Main.log("fight test: nowhere out of reach of the other players to go");
    }

    /** Host: the bait item, lying 0.6 tiles behind the living monster nearest the first other player shown. */
    private boolean layBait(Game game, boolean last) {
        Peer shown = firstShown();
        float[] other = shown == null ? null : shown.standInAt();
        Monster nearest = null;
        float best = Float.MAX_VALUE;
        for (Entity entity : game.level.entities) {
            if (!(entity instanceof Monster) || !entity.isActive || !((Monster) entity).isAlive() || other == null) continue;
            float d = (float) Math.hypot(entity.x - other[0], entity.y - other[1]);
            if (d < best) {
                best = d;
                nearest = (Monster) entity;
            }
        }
        Item item = Game.GetItemManager().FindItem(bait, Item.ItemCondition.normal);
        if (nearest == null || item == null) {
            if (item == null || last) Main.log("fight test: no " + (item == null ? "item called " + bait : "monster") + " for the bait");
            return item == null || last;
        }
        // Behind the monster, as seen from the other player: in reach of what explodes at the monster, out of anyone's way.
        float dx = nearest.x - other[0], dy = nearest.y - other[1], length = Math.max(0.01f, (float) Math.hypot(dx, dy));
        item.x = nearest.x + dx / length * 0.6f;
        item.y = nearest.y + dy / length * 0.6f;
        item.z = nearest.z;
        game.level.SpawnEntity(item);
        Main.log("fight test: laid " + bait + " at " + Mirror.round(item.x) + ", " + Mirror.round(item.y) + " beside " + nearest.name);
        return true;
    }

    private void arm(Player me, String why) {
        Item item = Game.GetItemManager().FindItem(arm, Item.ItemCondition.normal);
        if (item == null) {
            Main.log("fight test: no item called " + arm);
            return;
        }
        if (item instanceof Wand) ((Wand) item).charges = 99;
        if (item instanceof Potion && potion != null) {
            try {
                ((Potion) item).potionType = Potion.PotionType.valueOf(potion);
            } catch (IllegalArgumentException unknown) {
                Main.log("fight test: no potion type " + potion);
            }
        }
        if (item instanceof Bow) {
            Item arrows = Game.GetItemManager().FindItem("Arrows", Item.ItemCondition.normal);
            if (arrows instanceof ItemStack) {
                ((ItemStack) arrows).count = 99;
                me.addToInventory(arrows, false);
            }
        }
        if (!me.addToInventory(item, false)) {
            // Full: in place of whatever is in hand.
            int slot = me.heldItem != null ? me.heldItem : 0;
            me.inventory.set(slot, item);
        }
        me.equip(item, false);
        Main.log("fight test: " + heldName(me) + (item instanceof Potion ? " (" + ((Potion) item).potionType + ")" : "") + " in hand, " + why);
    }

    private void logExperience(Player me) {
        int kills = me.history.monstersKilled;
        if (lastExp >= 0 && (me.exp != lastExp || me.level != lastLevel || kills != lastKills)) {
            Main.log("fight test: this player's experience " + lastExp + " to " + me.exp + ", level " + lastLevel + " to " + me.level
                    + ", kills " + lastKills + " to " + kills + (me.isDead ? " (while down)" : ""));
        }
        lastExp = me.exp;
        lastLevel = me.level;
        lastKills = kills;
    }

    private String name(Entity entity) {
        if (entity instanceof Sprite) {
            for (Peer peer : mirror.main.peers()) {
                if (entity == peer.standIn()) return peer.toString();
            }
        }
        int number = mirror.ids.of(entity);
        return Ids.describe(entity) + (number == 0 ? "" : " " + number);
    }

    private static String heldName(Player me) {
        Item held = me.GetHeldItem();
        return held == null ? "nothing" : held.name == null ? held.getClass().getSimpleName() : held.name;
    }

    private static float distance(Entity a, Entity b) {
        return (float) Math.hypot(a.x - b.x, a.y - b.y);
    }

    private static boolean inDungeon(Game game) {
        String name = game.level.levelName;
        return name != null && name.startsWith("Dungeon");
    }
}
