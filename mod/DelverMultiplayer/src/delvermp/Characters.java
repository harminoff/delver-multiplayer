package delvermp;

import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.utils.JsonUtil;

import java.nio.charset.Charset;
import java.util.Map;
import java.util.TreeMap;

/**
 * A joiner's character as the host keeps it: the player written exactly as the game writes its own
 * player.dat (JsonUtil, the game's JSON of the whole Player), and read back the way the game loads one.
 *
 * That format, and not the Kryo the mod uses for entities in a level, because it is the one the game itself
 * saves a character in and restores it from (Game.save writes player.dat, Game.load reads it before the
 * player's level): level, experience, health, gold, stats, inventory, equipped items, keys, the potions
 * known, the run's statistics. A Player written with the level's Kryo would also carry its drawable and
 * other state a save never holds, and no game code reads one back. The JSON holds no reference into a
 * level: the inventory and equipment are written whole, as in a save.
 */
final class Characters {
    static final Charset UTF8 = Charset.forName("UTF-8");
    /** A character is some tens of kilobytes; anything past this is not one. */
    static final int LARGEST = 4 * 1024 * 1024;

    private Characters() {
    }

    /**
     * The player as the game would save it, or null. A player knocked down or out (Downed) is written as getting
     * up would leave them (standing, solid, touching what they walk into, with a quarter of their health), so a
     * character saved while down comes back standing.
     */
    static byte[] write(Player player, boolean down) {
        Item hovering = player.hovering;
        int hp = player.hp;
        boolean solid = player.isSolid, touchesNothing = player.inEditor;
        com.interrupt.dungeoneer.gfx.animation.lerp3d.LerpedAnimation dying = player.dyingAnimation;
        try {
            player.hovering = null;   // something under the mouse in the level, not the player's
            if (down) {
                player.dyingAnimation = null;
                player.hp = Math.max(1, player.maxHp / 4);
                player.isSolid = true;
                player.inEditor = false;
            }
            String json = JsonUtil.toJson(player);
            // JsonUtil answers "{}" when it could not write the object.
            if (json == null || json.length() < 100) return null;
            return json.getBytes(UTF8);
        } catch (Throwable problem) {
            Main.log("could not write the character: " + problem);
            return null;
        } finally {
            player.hovering = hovering;
            player.hp = hp;
            player.isSolid = solid;
            player.inEditor = touchesNothing;
            player.dyingAnimation = dying;
        }
    }

    /** A character read back the way the game loads player.dat, or null if it is not one. */
    static Player read(byte[] json) {
        if (json == null || json.length < 100 || json.length > LARGEST) return null;
        try {
            String text = new String(json, UTF8);
            String refused = SafeLoad.jsonRefusal(text);
            if (refused != null) {
                Main.log("did not read a character of " + json.length + " bytes: it names " + refused + ", which is not taken from another game");
                return null;
            }
            Player player = JsonUtil.fromJson(Player.class, text);
            return player != null && player.maxHp > 0 && player.inventory != null ? player : null;
        } catch (Throwable unreadable) {
            Main.log("could not read a character of " + json.length + " bytes: " + unreadable);
            return null;
        }
    }

    /** For the logs and the tests: what a character is, in one line. */
    static String describe(Player player) {
        if (player == null) return "(none)";
        StringBuilder out = new StringBuilder();
        out.append("level ").append(player.level).append(", experience ").append(player.exp)
                .append(", health ").append(player.hp).append(" of ").append(player.maxHp)
                .append(", gold ").append(player.gold).append(", keys ").append(player.keys)
                .append(", stats ").append(player.STR).append('/').append(player.DEF).append('/').append(player.DEX)
                .append('/').append(player.SPD).append('/').append(player.INT)
                .append("; inventory [");
        boolean first = true;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item == null) continue;
            if (!first) out.append(", ");
            first = false;
            out.append(i).append(':').append(name(item));
        }
        out.append("]; equipped {");
        first = true;
        Map<String, Item> equipped = new TreeMap<String, Item>();
        if (player.equippedItems != null) {
            for (Map.Entry<String, Item> entry : player.equippedItems.entrySet()) {
                if (entry.getValue() != null) equipped.put(entry.getKey(), entry.getValue());
            }
        }
        for (Map.Entry<String, Item> entry : equipped.entrySet()) {
            if (!first) out.append(", ");
            first = false;
            out.append(entry.getKey()).append('=').append(name(entry.getValue()));
        }
        out.append("}; in hand ").append(player.heldItem);
        return out.toString();
    }

    private static String name(Item item) {
        String name = item.name == null ? item.getClass().getSimpleName() : item.name;
        if (item instanceof ItemStack) name += " x" + ((ItemStack) item).count;
        return name;
    }

    /**
     * Changes when anything a pickup, a drop, a level-up or the shop changes does: gold, level, experience,
     * keys, what is in each pack slot and each equipment slot, and stack counts. Health is left out (the
     * regular sends cover it).
     */
    static long fingerprint(Player player) {
        long sum = 17;
        sum = sum * 31 + player.gold;
        sum = sum * 31 + player.level;
        sum = sum * 31 + player.exp;
        sum = sum * 31 + player.maxHp;
        sum = sum * 31 + player.keys;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            sum = sum * 31 + (item == null ? 0 : System.identityHashCode(item));
            if (item instanceof ItemStack) sum = sum * 31 + ((ItemStack) item).count;
        }
        if (player.equippedItems != null) {
            for (Map.Entry<String, Item> entry : player.equippedItems.entrySet()) {
                sum = sum * 31 + entry.getKey().hashCode() * 7 + (entry.getValue() == null ? 0 : System.identityHashCode(entry.getValue()));
            }
        }
        return sum;
    }
}
