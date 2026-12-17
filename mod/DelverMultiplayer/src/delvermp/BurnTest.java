package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.FusedBomb;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.managers.EntityManager;

/**
 * Test-only: burning furniture (DELVERMP_TEST).
 *
 *   burns          log, whenever it changes, which numbered doors and breakables have flames on them in this game
 *                  and how many: the same numbers, the same counts, at about the same times, in every game
 *   furniture=T    host: T seconds after both players are in a dungeon level, put a chair, a crate and a barrel
 *                  about a tile apart, two tiles from the first joiner
 *   faint          furniture= is of the kind the game stops running ten tiles from the host's own player
 *   torch=T[:N]    at T, strike the N (1) breakables nearest this player with fire, a blow a second each until it
 *                  has burned here once (so in the game that strikes, the coin the game tosses comes up)
 *   firebomb=T     at T, put a Fire Bomb in this player's hand (one that is no dud); FightTest's toss=T throws it
 *   beside=T       at T, stand beside the nearest thing that burns here (a fire's reach away) and stay there
 *   bombkind=NAME  the bomb firebomb= gives (Fire_Bomb unless given; Bomb, Arrow_Bomb)
 *   handbomb       that bomb is lit in the hand and goes off there
 *   torchdoor      torch= strikes doors that can break instead
 */
final class BurnTest extends Feature {
    private static final String[] FURNITURE = {"Chair", "Crate", "Barrel Vertical"};

    private final boolean burns = Dev.has("burns");
    private final float furnitureAt = number("furniture", 0, -1f), torchAt = number("torch", 0, -1f);
    private final boolean door = Dev.has("torchdoor");
    private final int torches = (int) number("torch", 1, 1f);
    private final float bombAt = number("firebomb", 0, -1f), besideAt = number("beside", 0, -1f);
    private final boolean wanted = burns || furnitureAt >= 0f || torchAt >= 0f || bombAt >= 0f || besideAt >= 0f;
    private final Array<Entity> struck = new Array<Entity>(), lit = new Array<Entity>();
    private boolean put, picked, bombed, beside;
    private int health = -1;
    private float clock = -1f, look, blow;
    private String last = "";
    private Level level;

    private static float number(String option, int part, float otherwise) {
        String value = Dev.value(option);
        if (value == null) return otherwise;
        String[] parts = value.split(":");
        return part < parts.length ? Float.parseFloat(parts[part].trim()) : otherwise;
    }

    @Override
    void frame(Game game, boolean together) {
        if (!wanted) return;
        float delta = Gdx.graphics.getDeltaTime();
        if (game.level != level) {
            level = game.level;
            clock = -1f;
        }
        if (level == null || level.levelName == null || !level.levelName.startsWith("Dungeon")) return;
        if (clock < 0f) {
            if (!together) return;
            clock = 0f;
        }
        clock += delta;
        Player me = game.player;
        if (furnitureAt >= 0f && clock > furnitureAt && !put && main.hosting()) {
            put = true;
            Peer peer = main.firstPeer();
            for (int i = 0; i < FURNITURE.length; i++) furnish(FURNITURE[i], peer, i);
        }
        if (torchAt >= 0f && clock > torchAt) strike(me, delta);
        if (bombAt >= 0f && clock > bombAt && !bombed) {
            bombed = true;
            FusedBomb bomb = (FusedBomb) find(Dev.value("bombkind") == null ? "Fire_Bomb" : Dev.value("bombkind"));
            bomb.wasSpawned = true;
            bomb.isDud = false;
            if (!me.addToInventory(bomb, false)) me.inventory.set(me.heldItem != null ? me.heldItem : 0, bomb);
            me.equip(bomb, false);
            if (Dev.has("handbomb")) {
                bomb.isLit = true;
                bomb.countdownTimer = 60f;
            }
            Main.log("burn test: a " + bomb.name + " in hand");
        }
        if (besideAt >= 0f && clock > besideAt && !beside) {
            Entity near = null;
            for (IntMap.Entry<Entity> entry : main.fixtures.ids.entries()) {
                Entity entity = entry.value;
                if (entity.isActive && flamesAt(entity) > 0 && (near == null || away(entity, me) < away(near, me))) near = entity;
            }
            if (near != null) {
                beside = true;
                me.x = near.x - 0.6f;
                me.y = near.y;
                Main.log("burn test: beside burning " + main.fixtures.ids.of(near));
            }
        }
        if (burns && health >= 0 && me.hp < health) Main.log("burn test: " + Mirror.round(clock) + " s, this player's health " + health + " to " + me.hp);
        health = me.hp;
        look += delta;
        if (burns && look > 0.1f) {
            look = 0f;
            String now = burning() + floor();
            if (!now.equals(last)) Main.log("burn test: " + Mirror.round(clock) + " s, burning here: " + (now.isEmpty() ? "nothing" : now));
            last = now;
        }
    }

    private static Entity find(String name) {
        for (String category : EntityManager.instance.entities.keySet()) {
            if (EntityManager.instance.entities.get(category).containsKey(name)) return EntityManager.instance.getEntity(category, name);
        }
        return null;
    }

    /** The flames on the floor: this game's own (each hangs from a particle) and the ones shown from other games. */
    private String floor() {
        int own = 0, shown = 0;
        for (Array<Entity> list : Ids.lists(level)) {
            for (int i = 0; list != null && i < list.size; i++) {
                Entity entity = list.get(i);
                if (entity instanceof Particle && entity.hasAttached(Fire.class)) own++;
                else if (entity instanceof Fire && entity.isActive && Flight.isCopy(entity)) shown++;
            }
        }
        return own + shown == 0 ? "" : "; on the floor " + own + " of this game's, " + shown + " shown";
    }

    private void furnish(String name, Peer peer, int i) {
        Entity thing = find(name);
        if (thing == null) {
            Main.log("burn test: the game has no " + name);
            return;
        }
        thing.x = peer.x() + 1.1f * (i - 1);
        thing.y = peer.y() + (i == 1 ? 1.2f : 0.3f);
        thing.z = peer.z();
        // The test is about flames, so nothing breaks of the first few blows.
        if (thing instanceof Breakable) ((Breakable) thing).hp += 6;
        if (Dev.has("faint")) thing.drawDistance = Entity.DrawDistance.NEAR;
        level.SpawnEntity(thing);
        Main.log("burn test: put " + name + " at " + Mirror.round(thing.x) + ", " + Mirror.round(thing.y));
    }

    private void strike(Player me, float delta) {
        if (!picked) {
            picked = true;
            for (int n = 0; n < torches; n++) {
                Entity near = null;
                for (int i = 0; i < level.entities.size; i++) {
                    Entity entity = level.entities.get(i);
                    if (!(door ? entity instanceof Door && ((Door) entity).breakable : entity instanceof Breakable) || !entity.isActive || struck.contains(entity, true)) continue;
                    if (near == null || away(entity, me) < away(near, me)) near = entity;
                }
                if (near == null) break;
                struck.add(near);
            }
            Main.log("burn test: striking " + struck.size + " with fire" + (struck.size == 0 ? "" : ", the nearest " + Mirror.round(away(struck.get(0), me)) + " tiles away"));
        }
        blow -= delta;
        if (blow > 0f) return;
        blow = 1f;
        for (int i = struck.size - 1; i >= 0; i--) {
            Entity entity = struck.get(i);
            if (entity.hasAttached(Fire.class) || !entity.isActive) struck.removeIndex(i);
            else {
                entity.hit(0f, 0f, 1, 0f, Weapon.DamageType.FIRE, me);
                if (entity.hasAttached(Fire.class)) {
                    Main.log("burn test: set " + main.fixtures.ids.of(entity) + " alight");
                    struck.removeIndex(i);
                }
            }
        }
    }

    /** Every numbered thing with flames at it, hanging from it or beside it, and how many. */
    private String burning() {
        StringBuilder text = new StringBuilder();
        IntArray numbers = main.fixtures.ids.numbers().toArray();
        numbers.sort();
        for (int n = 0; n < numbers.size; n++) {
            Entity entity = main.fixtures.ids.get(numbers.get(n));
            if (entity == null || !entity.isActive) continue;
            int count = flamesAt(entity);
            if (count > 0) text.append(text.length() == 0 ? "" : ", ").append(numbers.get(n)).append(" (").append(count).append(entity.outOfDrawDistance ? ", far off" : "").append(')');
        }
        return text.toString();
    }

    private int flamesAt(Entity entity) {
        int count = 0;
        if (entity.getAttached() != null) {
            for (int i = 0; i < entity.getAttached().size; i++) if (entity.getAttached().get(i) instanceof Fire) count++;
        }
        for (int i = 0; i < level.non_collidable_entities.size; i++) {
            Entity loose = level.non_collidable_entities.get(i);
            if (loose instanceof Fire && loose.isActive && !Flight.isCopy(loose) && away(loose, entity) < 0.6f) count++;
        }
        return count;
    }

    private static float away(Entity a, Entity b) {
        return (float) Math.hypot(a.x - b.x, a.y - b.y);
    }
}
