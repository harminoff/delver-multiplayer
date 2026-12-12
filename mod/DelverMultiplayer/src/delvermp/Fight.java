package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;

/**
 * The joiner fights the host's monsters, and every kill counts for both players. A helper of Mirror, which
 * owns the numbers both games know the monsters by and calls this at the right moments.
 *
 * Joiner. Its copies of the host's monsters are monsters of the game's own, so whatever the joiner does to
 * one (a swing, an arrow, a spell, something thrown, an explosion) lands on it by the game's own rules: the
 * copy loses health, bleeds, makes its hit, hurt and death sounds, takes the status effect the hit carries
 * and is pushed back. None of the game's classes is changed to see that happen. The copies never run
 * themselves, so nothing of the joiner's game moves their health but the joiner's hits; every frame, before
 * the game runs, each copy is compared with what this game last made of it: lower health, a status effect
 * or a push is what the joiner did, and is sent to the host (Link.MIRROR_HURT). The copy then keeps its own
 * health until the host's next word puts it in step again.
 *
 * Host. The real monster is hit through the game's own Monster.hit, as the host's own weapons hit it: it
 * takes the damage, is alerted, knocked back and stunned, reacts in pain, and dies when its health is gone,
 * in the game's own way, with its loot and the experience for the host's player.
 *
 * Kills. A monster that dies on the host dies in the joiner's game too (Link.MIRROR_DIED), through the
 * game's own Monster.die: the death sound, blood, the corpse and the kill count, but no loot (the host's game
 * drops that) and the experience the host's player got. So each player gets the full experience for every
 * kill, whoever made it. (Monsters makes sure a monster dying on the host always credits the host's player,
 * even when it dies in a turn taken against the joiner.)
 */
final class Fight {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String HIT_SOUND = "hit.mp3,hit_02.mp3,hit_03.mp3,hit_04.mp3";
    /** How long damage sent to the host is expected back as the host's health, in seconds. */
    private static final float ECHO = 1.5f;
    private static final Field STUN = field("stuntime"), SPAWNS_LOOT = field("spawnsLoot"), SPAWNS = field("spawns");

    private final Mirror mirror;

    /** Joiner: what this game has made of each copy so far. */
    private static final class Track {
        /** The health this game last left the copy with: the host's word, or less a hit since sensed. */
        int hp;
        int lootSize;
        /** Damage sent to the host and not yet back in the host's word, and until when it is expected. */
        int pending;
        float pendingUntil;
    }

    private final IntMap<Track> tracks = new IntMap<Track>();
    private long sensedFrame = -1;
    private float clock;

    // For the test logs.
    int hitsSent, hitsTaken, deaths;

    Fight(Mirror mirror) {
        this.mirror = mirror;
    }

    void clear() {
        tracks.clear();
    }

    // Joiner

    /** A copy is in this game now (claimed from the level, or sent whole): what it is like is the baseline. */
    void watch(int number, Entity entity) {
        if (!(entity instanceof Monster)) return;
        Monster monster = (Monster) entity;
        Track track = new Track();
        track.hp = monster.hp;
        track.lootSize = monster.loot == null ? 0 : monster.loot.size;
        tracks.put(number, track);
        monster.clearStatusEffects();
        setFloat(STUN, monster, 0f);
    }

    void forget(int number) {
        tracks.remove(number);
    }

    /**
     * Once a frame, before anything of the host's is put on the copies: what the joiner's game did to them
     * since the last frame.
     */
    void senseAll() {
        long frame = Gdx.graphics.getFrameId();
        if (frame == sensedFrame) return;
        sensedFrame = frame;
        clock += Gdx.graphics.getDeltaTime();
        for (IntMap.Entry<Track> entry : tracks.entries()) {
            Entity entity = mirror.ids.get(entry.key);
            if (entity instanceof Monster) sense(entry.key, (Monster) entity, entry.value);
        }
    }

    private void sense(int number, Monster monster, Track track) {
        // Arrows that stuck in it go to the host's monster, to drop where the host's game drops its loot.
        if (monster.loot != null && monster.loot.size > track.lootSize) {
            for (int i = monster.loot.size - 1; i >= track.lootSize; i--) {
                Item item = monster.loot.removeIndex(i);
                byte[] whole = item == null ? null : EntityBytes.write(item);
                if (whole == null) continue;
                ByteBuffer body = ByteBuffer.allocate(8 + whole.length);
                body.putInt(mirror.epoch()).putInt(number).put(whole);
                mirror.main.send(Link.MIRROR_LOOT, body.array());
                Main.log("fight: " + (item.name == null ? item.getClass().getSimpleName() : item.name) + " stuck in " + monster.name + " " + number + "; sent to the host's monster's loot");
            }
        }
        int damage = track.hp - monster.hp;
        Array<StatusEffect> effects = monster.statusEffects;
        int effectCount = effects == null ? 0 : effects.size;
        if (damage <= 0 && effectCount == 0) {
            // Healed (or put back by the host): the baseline follows it.
            track.hp = monster.hp;
            return;
        }
        float stun = getFloat(STUN, monster);
        String with = held();
        byte[] name = with.getBytes(UTF8);
        if (name.length > 100) name = java.util.Arrays.copyOf(name, 100);
        ByteBuffer body = ByteBuffer.allocate(4 + 4 + 4 + 12 + 1 + effectCount * 5 + 2 + name.length);
        body.putInt(mirror.epoch()).putInt(number).putInt(Math.max(0, damage));
        body.putFloat(monster.xa).putFloat(monster.ya).putFloat(stun);
        body.put((byte) effectCount);
        StringBuilder carried = new StringBuilder();
        for (int i = 0; i < effectCount; i++) {
            StatusEffect effect = effects.get(i);
            body.put((byte) (effect.statusEffectType == null ? -1 : effect.statusEffectType.ordinal())).putFloat(effect.timer);
            carried.append(i == 0 ? ", carrying " : " and ").append(effect.statusEffectType);
        }
        body.putShort((short) name.length).put(name);
        mirror.main.send(Link.MIRROR_HURT, body.array());
        hitsSent++;
        Main.log("fight: hit " + monster.name + " " + number + " for " + Math.max(0, damage) + " with " + with + carried
                + " (its health here " + track.hp + " to " + monster.hp + ", pushed " + Mirror.round(monster.xa) + ", " + Mirror.round(monster.ya)
                + ", stunned " + Mirror.round(stun) + "); sent to the host, " + hitsSent + " in all");
        if (damage > 0) {
            track.pending += damage;
            track.pendingUntil = clock + ECHO;
        }
        track.hp = monster.hp;
        // The host's monster takes these; the copy is clean for the next hit (and draws as the host says).
        monster.clearStatusEffects();
        setFloat(STUN, monster, 0f);
    }

    /** What this player is holding, for the logs. */
    private static String held() {
        Game game = Game.instance;
        Item item = game == null || game.player == null ? null : game.player.GetHeldItem();
        return item == null ? "bare hands or a thrown thing" : item.name == null ? item.getClass().getSimpleName() : item.name;
    }

    /**
     * Joiner: the host's word on a copy's health. A drop that is not the echo of the joiner's own hit is
     * the host's player's (or a burn, or poison): the copy bleeds and the hit is heard here too.
     */
    void hostHealth(int number, Monster monster, int hp) {
        Track track = tracks.get(number);
        if (track == null) {
            monster.hp = hp;
            return;
        }
        if (track.pending > 0 && clock > track.pendingUntil) track.pending = 0;
        int drop = track.hp - hp;
        if (drop > 0) {
            int own = Math.min(drop, track.pending);
            track.pending -= own;
            if (drop > own) {
                Level level = mirror.level();
                if (level != null) monster.hitEffect(level, Weapon.DamageType.PHYSICAL);
                Audio.playPositionedSound(HIT_SOUND, new Vector3(monster.x, monster.y, monster.z), 0.8f, 1f, 12f);
                Main.log("fight: " + monster.name + " " + number + " lost " + (drop - own) + " health on the host, not to this player: health here "
                        + track.hp + " to " + hp + "; it bleeds here");
            }
        }
        monster.hp = hp;
        track.hp = hp;
    }

    /**
     * Joiner: the host's monster died. The copy dies the game's own way, without loot (the host's game drops
     * it) or experience of its own; this player gets the experience the host's player got.
     */
    void died(Level level, Entity entity, String name, int number, int exp, float x, float y, float z) {
        Player player = Game.instance.player;
        int expWas = player.exp, levelWas = player.level, killsWas = player.history.monstersKilled;
        boolean shown = entity instanceof Monster;
        if (shown) {
            Monster monster = (Monster) entity;
            monster.x = x;
            monster.y = y;
            monster.z = z;
            if (monster.hp > 0) monster.hp = 0;
            monster.loot = null;
            setBoolean(SPAWNS_LOOT, monster, false);
            clearSpawns(monster);
            monster.givesExp = false;
            monster.isActive = true;
            monster.skipTick = true;
            monster.die(level);
            EntityBytes.remove(level, monster);
        } else {
            player.history.addMonsterKill(null);
        }
        if (exp > 0) player.addExperience(exp);
        deaths++;
        Main.log("fight: the host's " + name + " " + number + " died" + (shown ? " here too" : " (not shown here)") + "; experience " + expWas + " to " + player.exp
                + (player.level != levelWas ? ", level " + levelWas + " to " + player.level : ", level " + player.level)
                + ", kills " + killsWas + " to " + player.history.monstersKilled);
    }

    // Host

    /** Host: what the joiner did to a monster, done to the real one the game's own way. */
    void hurt(ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt(), damage = body.getInt();
        float pushX = body.getFloat(), pushY = body.getFloat(), stun = body.getFloat();
        int effectCount = body.get();
        StatusEffect.StatusEffectType[] types = StatusEffect.StatusEffectType.values();
        Array<StatusEffect> effects = new Array<StatusEffect>();
        for (int i = 0; i < effectCount; i++) {
            int type = body.get();
            float timer = body.getFloat();
            StatusEffect effect = type < 0 || type >= types.length ? null : StatusEffect.getStatusEffect(types[type]);
            if (effect == null) continue;
            effect.timer = timer;
            effects.add(effect);
        }
        byte[] name = new byte[Math.min(body.getShort() & 0xffff, body.remaining())];
        body.get(name);
        String with = new String(name, UTF8);
        Entity entity = theirs == mirror.epoch() ? mirror.ids.get(number) : null;
        if (!(entity instanceof Monster) || !entity.isActive) {
            Main.log("fight: the joiner hit monster " + number + " for " + damage + ", which is gone here");
            return;
        }
        Monster monster = (Monster) entity;
        int before = monster.hp;
        // Monster.hit pushes it by (x, y) times its knockback and stuns it for five times that; the copy's
        // push and stun give both back.
        float knock = stun / 5f;
        if (knock > 0.0001f) {
            monster.hit(pushX / knock, pushY / knock, damage, knock / 1.1f, Weapon.DamageType.PHYSICAL, null);
        } else {
            monster.hit(0f, 0f, damage, 0f, Weapon.DamageType.PHYSICAL, null);
            monster.xa += pushX;
            monster.ya += pushY;
        }
        StringBuilder carried = new StringBuilder();
        for (StatusEffect effect : effects) {
            monster.addStatusEffect(effect);
            carried.append(carried.length() == 0 ? ", carrying " : " and ").append(effect.statusEffectType);
        }
        hitsTaken++;
        Main.log("fight: the joiner hit " + monster.name + " " + number + " with " + with + " for " + damage + carried + ": health " + before + " to " + monster.hp
                + " of " + monster.maxHp + (before > 0 && monster.hp <= 0 ? ", which kills it" : "") + "; " + hitsTaken + " hits from the joiner in all");
    }

    /** Host: something the joiner's game stuck in a monster (an arrow), for it to drop when it dies. */
    void loot(ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt();
        byte[] whole = new byte[body.remaining()];
        body.get(whole);
        Entity entity = theirs == mirror.epoch() ? mirror.ids.get(number) : null;
        Entity read = EntityBytes.read(whole);
        if (!(entity instanceof Monster) || !(read instanceof Item)) return;
        Monster monster = (Monster) entity;
        if (monster.loot == null) monster.loot = new Array<Item>();
        // As the game does with an arrow that sticks: one more in a stack of the same, or a stack of its own.
        boolean stacked = false;
        if (read instanceof ItemStack) {
            ItemStack stack = (ItemStack) read;
            for (Item item : monster.loot) {
                if (item instanceof ItemStack && stack.stackType != null && stack.stackType.equals(((ItemStack) item).stackType)) {
                    ((ItemStack) item).count += stack.count;
                    stacked = true;
                    break;
                }
            }
        }
        if (!stacked) monster.loot.add((Item) read);
        Main.log("fight: the joiner's " + ((Item) read).name + " is in " + monster.name + " " + number + "'s loot");
    }

    /** Host: the message for a monster that died here, with the experience it gave this game's player. */
    static byte[] deathMessage(int epoch, int number, Monster monster) {
        ByteBuffer body = ByteBuffer.allocate(4 + 4 + 4 + 12);
        body.putInt(epoch).putInt(number).putInt(experience(monster));
        body.putFloat(monster.x).putFloat(monster.y).putFloat(monster.z);
        return body.array();
    }

    /** What Monster.die gives the player in its seat. */
    static int experience(Monster monster) {
        return monster.givesExp ? 3 + monster.level : 0;
    }

    // Reflection on the monster's private parts

    private static void clearSpawns(Monster monster) {
        if (SPAWNS == null) return;
        try {
            Object spawns = SPAWNS.get(monster);
            if (spawns instanceof Array) ((Array<?>) spawns).clear();
        } catch (IllegalAccessException hidden) {
            // its spawns appear here, and the mirror takes away any monster among them
        }
    }

    private static Field field(String name) {
        try {
            Field field = Monster.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (Throwable missing) {
            Main.log("fight: no field " + name + " in Monster");
            return null;
        }
    }

    private static float getFloat(Field field, Object owner) {
        try {
            return field == null ? 0f : field.getFloat(owner);
        } catch (IllegalAccessException hidden) {
            return 0f;
        }
    }

    private static void setFloat(Field field, Object owner, float value) {
        try {
            if (field != null) field.setFloat(owner, value);
        } catch (IllegalAccessException hidden) {
            // left as it is
        }
    }

    private static void setBoolean(Field field, Object owner, boolean value) {
        try {
            if (field != null) field.setBoolean(owner, value);
        } catch (IllegalAccessException hidden) {
            // left as it is
        }
    }
}
