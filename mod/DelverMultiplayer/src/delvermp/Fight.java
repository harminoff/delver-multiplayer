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
import com.interrupt.dungeoneer.entities.areas.StatusEffectArea;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.entities.projectiles.Projectile;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.IdentityHashMap;

/**
 * The joiner fights the host's monsters, and a kill counts for the player who made it. A helper of Mirror,
 * which owns the numbers both games know the monsters by and calls this at the right moments.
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
 * in the game's own way, with its loot.
 *
 * Whose kill. A monster's experience and the kill go to the player who hurt it last, and to nobody else.
 * What the joiner did is known exactly: it arrives as MIRROR_HURT. Everything else that lowers a monster's
 * health happens inside the host's game, where the game keeps no record of who did it, so the host's game
 * looks at each monster's health once a frame: a loss the joiner did not send is the host's player's, unless
 * the joiner hurt the monster last and the host's player was not attacking just then (charging or swinging,
 * or with an arrow or a spell of theirs in flight). That loss is then burning, poison or a trap, and leaves
 * the monster with the joiner. A monster neither player had hurt, killed by a trap, counts for the host's
 * player, as the game counts it for its one player.
 *
 * The game itself gives every monster's experience and kill to the player of the game it dies in. For a
 * monster that is the joiner's, the host's game takes that away: the monster stops giving experience the
 * moment its health is gone, before the game finishes its death, and the kill the game counts is taken off
 * again. If a death was over before it could be seen coming (hurt and finished in one of the game's turns),
 * the experience is taken back afterwards.
 *
 * How much. A monster is worth what the game gives for it times the toughness the host's game gave it for the
 * number of players (Toughness): the joiner whose kill it is is sent that, and for the host's player's kill the
 * part the game did not give is added (hostKill).
 *
 * Kills. A monster that dies on the host dies in the joiner's game too (Link.MIRROR_DIED), through the
 * game's own Monster.die: the death sound, blood and the corpse, but no loot (the host's game drops that).
 * The message says whose kill it was; the joiner's game gives its player the experience and counts the kill
 * only when it was the joiner's. (Monsters makes sure a monster dying on the host credits the host's
 * player, even when it dies in a turn taken against the joiner; that is what is taken away here.)
 *
 * More than two players (protocol 5). Every joiner's game does the above for its own player: each sends its
 * own hits, and on the host each MIRROR_HURT is known to be from the joiner who sent it, so a monster is that
 * joiner's when their hit was the last to hurt it. A loss in the host's game is still the host's player's, or
 * stays with whichever joiner hurt the monster last while the host's player was not attacking. A death goes to
 * every joiner with whose kill it was (the joiner's slot); only that joiner's game gives its player the
 * experience and the kill, the others show the death. A drop in health on a copy that is not this joiner's own
 * hit (the host's, or another joiner's) bleeds and is heard. A joiner who leaves gives up what they were owed:
 * their monsters are the host's player's again.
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

    /** Whose a monster is: the player who hurt it last (a joiner: which one is said by their slot). */
    static final byte NOBODY = 0, HOST = 1, JOINER = 2;
    /** How long after the host's player was last seen attacking a loss of health still counts as theirs. */
    private static final float HOST_ACTED = 0.5f;

    /** Host: what is known of who has hurt a monster. */
    private static final class Claim {
        /** The monster's health when this game last looked. */
        int hp;
        byte by = NOBODY;
        /** When by is JOINER: which joiner. */
        Peer joiner;
        /** Its health is gone: whose it is no longer changes. */
        boolean settled;
        /** The experience it would have given the host's player, taken from it because it is the joiner's. */
        int taken = -1;
    }

    private final IdentityHashMap<Monster, Claim> claims = new IdentityHashMap<Monster, Claim>();
    private float hostClock, hostActed = -1000f;
    private long sensedFrame = -1;
    private float clock;

    // For the test logs.
    int hitsSent, hitsTaken, deaths;

    Fight(Mirror mirror) {
        this.mirror = mirror;
    }

    void clear() {
        tracks.clear();
        // A monster that had stopped giving experience and never died (the level was left first) gives it again.
        for (java.util.Map.Entry<Monster, Claim> entry : claims.entrySet()) {
            if (entry.getValue().taken >= 0) entry.getKey().givesExp = true;
        }
        claims.clear();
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
        if (damage <= 0 && stun <= 0.0001f && fromAreas(monster)) {
            // A puddle or a cloud it stands in, which puts its effect on again every frame: nobody's hit. The
            // host's level has the same one, and does the same to the host's monster.
            track.hp = monster.hp;
            monster.clearStatusEffects();
            return;
        }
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

    /** Whether every effect on the copy is one that an area of this level it stands in gives (a spider egg's puddle). */
    private boolean fromAreas(Monster monster) {
        Level level = mirror.level();
        if (level == null) return false;
        for (int i = 0; i < monster.statusEffects.size; i++) {
            if (!areaGives(level, monster, monster.statusEffects.get(i).statusEffectType)) return false;
        }
        return true;
    }

    private static boolean areaGives(Level level, Monster monster, StatusEffect.StatusEffectType type) {
        for (Array<Entity> list : Ids.lists(level)) {
            for (int i = 0; list != null && i < list.size; i++) {
                Entity entity = list.get(i);
                if (!(entity instanceof StatusEffectArea) || ((StatusEffectArea) entity).effectType != type) continue;
                // A little wide: the copy may have been moved on since the area last looked.
                if (Math.abs(entity.x - monster.x) < entity.collision.x + monster.collision.x + 0.25f
                        && Math.abs(entity.y - monster.y) < entity.collision.y + monster.collision.y + 0.25f) return true;
            }
        }
        return false;
    }

    /** What this player is holding, for the logs. */
    private static String held() {
        Game game = Game.instance;
        Item item = game == null || game.player == null ? null : game.player.GetHeldItem();
        if (item == null) return "bare hands or a thrown thing";
        String name = item.name == null ? item.getClass().getSimpleName() : item.name;
        if (item instanceof com.interrupt.dungeoneer.entities.items.Weapon) {
            com.interrupt.dungeoneer.entities.items.Weapon.DamageType type = ((com.interrupt.dungeoneer.entities.items.Weapon) item).getDamageType();
            if (type != null && type != com.interrupt.dungeoneer.entities.items.Weapon.DamageType.PHYSICAL) name += " (" + type + " damage)";
        }
        return name;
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
     * it) or experience of its own. The game counts a kill for its player whenever a monster dies; that kill
     * and the experience are this player's only when the monster was.
     */
    void died(Level level, Entity entity, String name, int number, int exp, byte by, int slot, float x, float y, float z) {
        Player player = Game.instance.player;
        int expWas = player.exp, levelWas = player.level, killsWas = player.history.monstersKilled;
        boolean mine = by == JOINER && slot == mirror.main.mySlot();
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
            // Monster.die counts one kill; taken off first when the kill is not this player's, so the count
            // is never a kill too high, even for a moment.
            if (!mine) player.history.monstersKilled--;
            monster.die(level);
            EntityBytes.remove(level, monster);
        } else if (mine) {
            player.history.addMonsterKill(null);
        }
        if (mine && exp > 0) player.addExperience(exp);
        deaths++;
        Main.log("fight: the host's " + name + " " + number + " died" + (shown ? " here too" : " (not shown here)") + ", the kill of " + whose(by, slot)
                + "; experience " + expWas + " to " + player.exp
                + (player.level != levelWas ? ", level " + levelWas + " to " + player.level : ", level " + player.level)
                + ", kills " + killsWas + " to " + player.history.monstersKilled);
    }

    /** Whose kill, for the logs: "this player", "the host's player", "player 2 (Ben)", or "nobody". */
    String whose(byte by, int slot) {
        Main main = mirror.main;
        if (by == HOST) return main.hosting() ? "the host's player (this player)" : "the host's player";
        if (by != JOINER) return "nobody";
        if (!main.hosting() && slot == main.mySlot()) return "this player (player " + slot + ")";
        Peer peer = main.peer(slot);
        return peer != null ? peer.toString() : "player " + slot;
    }

    // Host

    /** Host: what a joiner did to a monster, done to the real one the game's own way. */
    void hurt(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt(), damage = body.getInt();
        float pushX = body.getFloat(), pushY = body.getFloat(), stun = body.getFloat();
        int effectCount = body.get();
        if (effectCount < 0 || effectCount * 5 > body.remaining()) throw new IllegalArgumentException("a hit carrying " + effectCount + " effects, cut short");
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
            Main.log("fight: " + from + " hit monster " + number + " for " + damage + ", which is gone here");
            return;
        }
        Monster monster = (Monster) entity;
        int before = monster.hp;
        if (damage <= 0 && stun <= 0.0001f && Math.abs(pushX) + Math.abs(pushY) < 0.0001f && carriesAll(monster, effects)) {
            // No blow, only more of what it carries already: the effect lasts on, and nothing else happens. The
            // game's hit would play its sound and stop the monster in its tracks, and a joiner with an older
            // version sends one every frame for a monster standing in a puddle of its game's. (An effect that is
            // new to the monster, a thrown potion's, is a hit as before: it is alerted.)
            for (StatusEffect effect : effects) monster.addStatusEffect(effect);
            return;
        }
        Claim claim = claim(monster);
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
        // This joiner hurt it last. (A hit on one whose health was gone already changes nothing.)
        if (before > 0) {
            if (monster.hp < before) {
                claim.by = JOINER;
                claim.joiner = from;
            }
            claim.hp = monster.hp;
            if (monster.hp <= 0) settle(monster, claim);
        }
        hitsTaken++;
        Main.log("fight: " + from + " hit " + monster.name + " " + number + " with " + with + " for " + damage + carried + ": health " + before + " to " + monster.hp
                + " of " + monster.maxHp + (before > 0 && monster.hp <= 0 ? ", which kills it" : "") + "; it is " + whose(claim.by, slot(claim))
                + "'s now; " + hitsTaken + " hits from joiners in all");
    }

    private static boolean carriesAll(Monster monster, Array<StatusEffect> effects) {
        if (effects.size == 0 || monster.statusEffects == null) return false;
        for (int i = 0; i < effects.size; i++) {
            boolean has = false;
            for (int j = 0; j < monster.statusEffects.size; j++) {
                if (monster.statusEffects.get(j).statusEffectType == effects.get(i).statusEffectType) has = true;
            }
            if (!has) return false;
        }
        return true;
    }

    /** Host: something a joiner's game stuck in a monster (an arrow), for it to drop when it dies. */
    void loot(ByteBuffer body, Peer from) {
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
        Main.log("fight: " + from + "'s " + ((Item) read).name + " is in " + monster.name + " " + number + "'s loot");
    }

    /**
     * Host: this joiner has gone. The monsters they hurt last are the host's player's again, and give the
     * experience the game would give (what was held back for the joiner goes back on the monster).
     */
    void left(Peer peer) {
        int given = 0;
        for (java.util.Map.Entry<Monster, Claim> entry : claims.entrySet()) {
            Claim claim = entry.getValue();
            if (claim.joiner != peer) continue;
            claim.by = HOST;
            claim.joiner = null;
            if (claim.taken >= 0) {
                entry.getKey().givesExp = true;
                claim.taken = -1;
            }
            given++;
        }
        if (given > 0) Main.log("fight: " + peer + " left; the " + given + " monster(s) they hurt last are the host's player's again");
    }

    /** The slot of the joiner a claim names, or -1. */
    private static int slot(Claim claim) {
        return claim.by == JOINER && claim.joiner != null ? claim.joiner.slot() : -1;
    }

    /**
     * Host, once a frame: what the host's own game did to its monsters since the last look. A loss of health
     * the joiner did not send is the host's player's, or, on a monster the joiner hurt last while the host's
     * player was not attacking, nobody's doing (burning, poison, a trap) and still the joiner's.
     */
    void hostSense(Level level, Player mine) {
        hostClock += Gdx.graphics.getDeltaTime();
        if (hostAttacking(level, mine)) hostActed = hostClock;
        Array<Entity> entities = level.entities;
        for (int i = 0; i < entities.size; i++) {
            Entity entity = entities.get(i);
            if (!(entity instanceof Monster) || !entity.isActive) continue;
            Monster monster = (Monster) entity;
            Claim claim = claims.get(monster);
            if (claim == null) {
                claim = claim(monster);
                if (monster.hp <= 0) settle(monster, claim);
                continue;
            }
            if (claim.settled) continue;
            if (monster.hp < claim.hp) fromTheHostsGame(claim);
            claim.hp = monster.hp;
            if (monster.hp <= 0) settle(monster, claim);
        }
    }

    /**
     * Whose a monster is after losing health to something in the host's game: still the joiner's who hurt it
     * last while the host's player is not attacking (burning, poison, a trap), else the host's player's.
     */
    private void fromTheHostsGame(Claim claim) {
        if (claim.by == JOINER && claim.joiner != null && hostClock - hostActed > HOST_ACTED) return;
        claim.by = HOST;
        claim.joiner = null;
    }

    /** Whether the host's player is attacking: charging or swinging, or with an arrow or a spell in flight. */
    private static boolean hostAttacking(Level level, Player mine) {
        if (mine.attackCharge > 0f) return true;
        if (mine.handAnimation != null && mine.handAnimation.playing) return true;
        return flying(level.entities, mine) || flying(level.non_collidable_entities, mine);
    }

    private static boolean flying(Array<Entity> list, Player mine) {
        if (list == null) return false;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!entity.isActive || entity.owner != mine) continue;
            if (entity instanceof Projectile) return true;
            // An arrow in flight; one stuck in a wall or lying on the floor is not moving.
            if (entity instanceof Missile && Math.abs(entity.xa) + Math.abs(entity.ya) + Math.abs(entity.za) > 0.001f) return true;
        }
        return false;
    }

    private Claim claim(Monster monster) {
        Claim claim = claims.get(monster);
        if (claim == null) {
            claim = new Claim();
            claim.hp = monster.hp;
            claims.put(monster, claim);
        }
        return claim;
    }

    /** Its health is gone. One that is a joiner's gives the host's player nothing when the game finishes it. */
    private void settle(Monster monster, Claim claim) {
        claim.settled = true;
        // In a Custom Game level of floors, that mod holds back for the frame the experience of a monster the host's
        // player did not hurt (Floors): it is still the monster's to give, and the joiner's.
        boolean held = !monster.givesExp && Floors.experienceHeld(monster);
        if (claim.by == JOINER && (monster.givesExp || held)) {
            claim.taken = held ? Toughness.experienceIfGiven(monster) : experience(monster);
            monster.givesExp = false;
            if (held) Floors.partnersKill(monster);
        }
    }

    /** Whose kill a death on the host was (a joiner's: their slot), and the experience for that joiner. */
    static final class Kill {
        byte by;
        int slot = -1;
        int exp;
    }

    /**
     * Host: a monster has died the game's own way, which gave the host's player its experience (unless that
     * was taken from it in time) and a kill. Both are taken back when the monster was a joiner's.
     */
    Kill hostDied(Monster monster, Player mine) {
        Claim claim = claims.remove(monster);
        Kill kill = new Kill();
        if (claim == null) {
            kill.by = HOST;
            hostKill(monster, mine, null);
            return kill;
        }
        // Hurt and finished within one of the game's turns: the last loss was never looked at.
        if (!claim.settled && monster.hp < claim.hp) fromTheHostsGame(claim);
        // A joiner who has left since is owed nothing (left() hands their monsters back; this is for one that slipped by).
        boolean theirs = claim.by == JOINER && claim.joiner != null && mirror.main.peers().contains(claim.joiner);
        kill.by = theirs ? JOINER : HOST;
        if (!theirs) {
            hostKill(monster, mine, claim);
            return kill;
        }
        kill.slot = claim.joiner.slot();
        if (claim.taken >= 0) {
            kill.exp = claim.taken;
        } else {
            // The game gave the host's player its own experience for it; the joiner gets it times the toughness.
            kill.exp = experience(monster);
            int given = Toughness.gameExperience(monster);
            int had = mine.exp;
            mine.exp = Math.max(0, mine.exp - given);
            if (given > 0) Main.log("fight: " + monster.name + " was " + claim.joiner + "'s and died before that could be seen coming: the host's player's experience " + had + " back to " + mine.exp);
        }
        mine.history.monstersKilled = Math.max(0, mine.history.monstersKilled - 1);
        return kill;
    }

    /**
     * Host: a death that was the host's player's. The game gave them its own experience for it (unless it was
     * held back for a joiner who has since gone); the rest of what a tougher monster is worth is added here.
     */
    private void hostKill(Monster monster, Player mine, Claim claim) {
        int worth, given;
        if (monster.givesExp) {
            worth = experience(monster);
            given = Toughness.gameExperience(monster);
        } else if (claim != null && claim.taken >= 0) {
            // Held back for a joiner who left before left() could hand it back: the game gave nothing.
            worth = claim.taken;
            given = 0;
        } else {
            return;
        }
        int extra = worth - given;
        if (extra <= 0) return;
        int had = mine.exp;
        mine.addExperience(extra);
        Main.log("fight: " + monster.name + " was the host's player's kill, x" + Toughness.given(monster) + " tough: worth " + worth + " experience ("
                + given + " from the game, " + extra + " added); " + had + " to " + mine.exp);
    }

    /** MIRROR_DIED: level, number, experience, where, whose (NOBODY, HOST, JOINER), then the joiner's slot (0 unless JOINER). */
    static byte[] deathMessage(int epoch, int number, Monster monster, Kill kill) {
        ByteBuffer body = ByteBuffer.allocate(4 + 4 + 4 + 12 + 1 + 1);
        body.putInt(epoch).putInt(number).putInt(kill.exp);
        body.putFloat(monster.x).putFloat(monster.y).putFloat(monster.z);
        body.put(kill.by).put((byte) Math.max(0, kill.slot));
        return body.array();
    }

    /**
     * What the monster is worth to whoever kills it: what Monster.die gives the player in its seat, times the
     * toughness the monster was given for the number of players (Toughness).
     */
    static int experience(Monster monster) {
        return Toughness.experience(monster);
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
