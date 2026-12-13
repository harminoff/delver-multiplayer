package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Bomb;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Explosion;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Trap;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.entities.spells.Teleport;
import com.interrupt.dungeoneer.entities.projectiles.BeamProjectile;
import com.interrupt.dungeoneer.entities.projectiles.MagicMissileProjectile;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.entities.projectiles.Projectile;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Pathfinding;
import com.interrupt.dungeoneer.gfx.animation.SpriteAnimation;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.partitioning.SpatialHash;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Makes the host's monsters, and what they shoot, deal with two players, without changing any of the
 * game's classes.
 *
 * A monster finds "the player" in two places: the game's player seat, and the game's map of the way to
 * the player. Each frame, before the game runs, every living monster that is nearer the other player is
 * given its turn here instead of in the game's own loop, with the other player's stand-in in the seat and
 * the other player's map in place. The game's loop then skips that monster (it has a flag for that).
 *
 * Everything else that finds what is near it (a monster walking into someone, an arrow, a spell, an
 * explosion) asks the level's spatial hash, which the other player is never in. For the turns run here
 * the level's hash is one (JoinerHash) that also finds the stand-in, so those monsters stop at the other
 * player and their arrows, spells and explosions hit them. The monsters' missiles and bombs (a monster's
 * thrown potion), and explosions and traps, take their turn here for that reason, with the host's player
 * in its own seat; the host's own weapons, spells and thrown potions take theirs in the game's loop, where
 * the stand-in is not found, so the players never hurt each other.
 *
 * What is done to the stand-in is sent to the other game: a swing to be rolled against that player's
 * armour (Link.HIT), or damage already decided (Link.HURT); what moved it, a monster's knockback or an
 * explosion's push (Link.PUSH); and a status effect put on it (Link.AFFLICT). The other game does each to
 * its own player by the game's own rules, in the order they happened.
 *
 * Traps: the game's trap looks for what stands on it in the level's list and in the player seat, where the
 * stand-in never is, so the stand-in on a trap sets it off here as the game's own player does.
 *
 * Teleport traps: the game's trap sends everything standing on it, and this game's player, to a place
 * picked from the trap's own position, never the other player. When a trap goes off with the stand-in on
 * it, the stand-in is sent by the game's own teleport with the same pick, and the other game is told where
 * its player now is (Link.MOVED).
 *
 * Experience: the stand-in passes what it is given on to the host's player, and shares the host's player's
 * record of kills, so a monster that dies in its turn here counts as it would anywhere else in the host's
 * game. (Whose kill it then is, and what the host's player keeps of it, is Fight's business.) A dying monster far from the host's player but near the other player
 * is run here until it is gone, since the game's loop would leave it half-dead out of the host's reach.
 *
 * In the joiner's game the monsters are held still: the host's game is the one that runs them.
 */
final class Monsters extends Feature {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    /** The animations a monster swings or casts with; one under way finishes against its first target. */
    private static final Field[] ATTACKS = fields("attackAnimation", "rangedAttackAnimation", "castAnimation");
    /** How hard a monster standing inside the other player is pushed out, a sixtieth of a second. */
    private static final float SHOVE = 0.03f;

    @Deprecated   // stand-in until the feature is converted: remote(peer)
    final RemotePlayer other = new RemotePlayer();
    private Paths hostPaths, otherPaths;
    private Level pathsLevel;
    private Level hashLevel;
    private final Color flashWas = new Color();
    /** For the dev helper: how many monsters took their turn against the other player last frame. */
    int tookOver;
    /** How many hits of each kind (RemotePlayer.MELEE, SHOT, BLAST) have been sent, for the test logs. */
    final int[] sent = new int[3];
    /** Joiner: what the host's monsters did to this player, waiting to be worked out here. */
    private final Array<RemotePlayer.Hit> hitsWaiting = new Array<RemotePlayer.Hit>();
    /** The monsters that took their turn here this frame, and last frame. */
    private Set<Monster> here = identitySet(), before = identitySet();
    private final Array<Entity> finished = new Array<Entity>();
    private final HazardTest test = HazardTest.ifWanted(this);
    /** Trap's own "set" flag (true while it is ready to go off), "triggered" and the time before it sets itself again. */
    private static Field trapSet, trapTriggered, trapReset;
    private static boolean trapSetMissing, trapFieldsMissing;
    /** For the logs: pushes and status effects sent or taken, teleports done for the other player. */
    int pushes, afflictions, teleports;

    @Override
    void frame(Game game, boolean together) {
        if (main.hosting()) {
            if (!together) return;
            host(game, main.otherX(), main.otherY(), main.otherZ());
            if (test != null) test.frame(game, main.otherX(), main.otherY());
            sendHits();
        } else {
            if (together) hold(game);
            takeHits(game, together);
        }
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type != Link.HIT && type != Link.HURT && type != Link.PUSH && type != Link.AFFLICT && type != Link.MOVED) return false;
        if (main.hosting()) return true;
        if (type == Link.MOVED) {
            if (body.remaining() >= 16) moved(game, body.getInt(), body.getFloat(), body.getFloat(), body.getFloat());
            return true;
        }
        if (type == Link.PUSH && body.remaining() >= 13) {
            byte how = body.get();
            float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
            if ((how == RemotePlayer.KNOCK || how == RemotePlayer.SHOVE) && sane(x) && sane(y) && sane(z)) {
                hitsWaiting.add(new RemotePlayer.Hit(false, 0, null, how, "", x, y, z, -1));
            }
            return true;
        }
        if (type == Link.AFFLICT && body.remaining() >= 5) {
            int effect = body.get();
            float timer = body.getFloat();
            if (effect >= 0 && effect < StatusEffect.StatusEffectType.values().length && timer > 0f && timer < 1e6f) {
                hitsWaiting.add(new RemotePlayer.Hit(false, 0, null, RemotePlayer.AFFLICT, "", timer, 0f, 0f, effect));
            }
            return true;
        }
        Weapon.DamageType[] kinds = Weapon.DamageType.values();
        if (type == Link.HIT && body.remaining() == 9) {
            boolean roll = body.get() != 0;
            int amount = body.getInt(), kind = body.getInt();
            hitsWaiting.add(new RemotePlayer.Hit(roll, amount, kind < 0 || kind >= kinds.length ? Weapon.DamageType.PHYSICAL : kinds[kind], RemotePlayer.MELEE, ""));
        } else if (type == Link.HURT && body.remaining() >= 11) {
            byte how = body.get();
            int amount = body.getInt(), kind = body.getInt();
            byte[] name = new byte[Math.min(body.getShort() & 0xffff, body.remaining())];
            body.get(name);
            hitsWaiting.add(new RemotePlayer.Hit(false, amount, kind < 0 || kind >= kinds.length ? Weapon.DamageType.PHYSICAL : kinds[kind], how, new String(name, UTF8)));
        }
        return true;
    }

    @Override
    void levelShared(Game game) {
        if (test != null) test.levelShared(game, main.hosting());
    }

    /** Whether the monster's last turn was taken here, against the other player. */
    @Deprecated   // stand-in until the feature is converted: targetOf(monster)
    boolean tookTurnHere(Monster monster) {
        return here.contains(monster);
    }

    // The same per player (protocol 5). Until this feature is converted, monsters know only the first other
    // player (main.firstPeer()): every other player has no stand-in here and nothing happens to them.

    /** Host: the player whose stand-in the monster's last turn was taken against, or null (the host's own player, or none). */
    Peer targetOf(Monster monster) {
        return here.contains(monster) ? main.firstPeer() : null;
    }

    /** Host: the stand-in monsters see for this player (in the seat for their turns, in the hash), or null when there is none. */
    RemotePlayer remote(Peer peer) {
        return peer != null && peer == main.firstPeer() ? other : null;
    }

    /** Host: whether this player stands where the game's teleport at (x, y) would take them along. */
    boolean standsOn(Peer peer, float x, float y) {
        return peer != null && peer == main.firstPeer() && standsOn(x, y);
    }

    /** Host: a teleport at (x, y) went off with this player on it: they are sent as the game sends what stands there. */
    void teleport(Peer peer, Level level, float x, float y, String what) {
        if (peer != null && peer == main.firstPeer()) teleportOther(level, x, y, what);
    }

    @Override
    void stopped() {
        stop();
        hitsWaiting.clear();
    }

    private void sendHits() {
        for (RemotePlayer.Hit hit : other.hits) {
            int kind = hit.type == null ? -1 : hit.type.ordinal();
            if (hit.how == RemotePlayer.KNOCK || hit.how == RemotePlayer.SHOVE) {
                ByteBuffer body = ByteBuffer.allocate(13);
                body.put(hit.how).putFloat(hit.x).putFloat(hit.y).putFloat(hit.z);
                main.send(Link.PUSH, body.array());
                pushes++;
                Main.log((hit.how == RemotePlayer.KNOCK ? "a monster (" + hit.by + ") knocked the other player back " : "pushed the other player (" + hit.by + ") ")
                        + Mirror.round(hit.x) + ", " + Mirror.round(hit.y) + (hit.how == RemotePlayer.SHOVE ? ", " + Mirror.round(hit.z) : ""));
                continue;
            }
            if (hit.how == RemotePlayer.AFFLICT) {
                ByteBuffer body = ByteBuffer.allocate(5);
                body.put((byte) hit.effect).putFloat(hit.x);
                main.send(Link.AFFLICT, body.array());
                afflictions++;
                Main.log("put " + StatusEffect.StatusEffectType.values()[hit.effect] + " on the other player for " + Math.round(hit.x) + " ticks (" + hit.by + ")");
                continue;
            }
            if (hit.how == RemotePlayer.MELEE) {
                ByteBuffer body = ByteBuffer.allocate(9);
                body.put((byte) (hit.roll ? 1 : 0)).putInt(hit.amount).putInt(kind);
                main.send(Link.HIT, body.array());
                Main.log("a monster (" + hit.by + ") " + (hit.roll ? "attacked the other player with strength " : "did the other player damage of ") + hit.amount);
            } else {
                byte[] name = hit.by.getBytes(UTF8);
                if (name.length > 200) name = java.util.Arrays.copyOf(name, 200);
                ByteBuffer body = ByteBuffer.allocate(11 + name.length);
                body.put(hit.how).putInt(hit.amount).putInt(kind).putShort((short) name.length).put(name);
                main.send(Link.HURT, body.array());
                Main.log("hit the other player for " + hit.amount + " " + hit.type + ": " + cause(hit));
            }
            if (hit.how >= 0 && hit.how < sent.length) sent[hit.how]++;
        }
        other.hits.clear();
    }

    /** Works out, with this player's own armour and luck, what the host's monsters did. */
    private void takeHits(Game game, boolean together) {
        // A downed player takes nothing: what was already on its way when they fell is dropped.
        if (together && !main.downed.meDown()) {
            Player player = game.player;
            // The game moves a player a monster hit only if the swing landed.
            boolean landed = false;
            for (RemotePlayer.Hit hit : hitsWaiting) {
                int before = player.hp;
                if (hit.how == RemotePlayer.KNOCK) {
                    if (!landed) continue;
                    player.xa = hit.x;
                    player.ya = hit.y;
                    pushes++;
                    Main.log("knocked back by the host's monster: " + Mirror.round(hit.x) + ", " + Mirror.round(hit.y));
                } else if (hit.how == RemotePlayer.SHOVE) {
                    player.applyPhysicsImpulse(new Vector3(hit.x, hit.y, hit.z));
                    pushes++;
                    Main.log("pushed by the host's world: " + Mirror.round(hit.x) + ", " + Mirror.round(hit.y) + ", " + Mirror.round(hit.z));
                } else if (hit.how == RemotePlayer.AFFLICT) {
                    StatusEffect.StatusEffectType kind = StatusEffect.StatusEffectType.values()[hit.effect];
                    StatusEffect effect = StatusEffect.getStatusEffect(kind);
                    if (effect == null) continue;
                    effect.timer = hit.x;
                    player.addStatusEffect(effect);
                    afflictions++;
                    Main.log("the host's world put " + kind + " on this player for " + Math.round(hit.x) + " ticks");
                } else if (hit.how == RemotePlayer.MELEE) {
                    int dealt = hit.roll ? player.damageRoll(hit.amount, hit.type, null) : player.takeDamage(hit.amount, hit.type, null);
                    landed = dealt > 0;
                    if (dealt > 0) player.hitEffect(game.level, hit.type);
                    Main.log("hit by the host's monster: health " + before + " to " + player.hp);
                } else {
                    // As the game does to its own player when a missile or an explosion reaches them.
                    player.hit(0f, 0f, hit.amount, 0f, hit.type, null);
                    Main.log("hit by the host's " + cause(hit) + ": health " + before + " to " + player.hp);
                }
            }
        }
        hitsWaiting.clear();
    }

    /** For the logs: "arrow from ARCHER", "explosion", "explosion (bomb)". */
    private static String cause(RemotePlayer.Hit hit) {
        if (hit.how != RemotePlayer.BLAST || hit.by.startsWith("explosion")) return hit.by;
        return hit.by.isEmpty() ? "explosion" : "explosion (" + hit.by + ")";
    }

    /** Host: gives the monsters nearer the other player, and what monsters shoot, their turn here. */
    private void host(Game game, float x, float y, float z) {
        Level level = game.level;
        Player mine = game.player;
        other.x = x;
        other.y = y;
        other.z = z;
        other.xa = other.ya = other.za = 0f;
        other.hp = other.maxHp;
        // A monster that dies in a turn taken against the other player credits whoever is in the game's
        // player seat then: the experience and the kill go on to this game's player, as for any death in
        // this game (Fight takes them back when the kill was the other player's).
        other.credit = mine;
        other.history = mine.history;

        if (hostPaths == null) {
            hostPaths = new Paths();
            hostPaths.InitForLevel(level);
            Game.pathfinding = hostPaths;
            otherPaths = new Paths();
            otherPaths.who = other;
            pathsLevel = null;
        }
        hostPaths.who = mine;
        if (pathsLevel != level) {
            otherPaths.InitForLevel(level);
            pathsLevel = level;
        }
        JoinerHash hash = hashFor(level, mine);

        tookOver = 0;
        if (game.gameOver || (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame())) return;
        // Monsters ignore a downed player: while the other player is down nothing takes its turn against
        // them, so every monster goes for this game's player in the game's own loop.
        if (main.downed.otherDown()) return;
        Set<Monster> last = before;
        before = here;
        here = last;
        here.clear();
        // The game's own measure of a turn: sixtieths of a second, never more than five at once.
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.083f) * 60f * game.GetGameTimeScale();
        otherPaths.tick(delta);

        int hostHp = mine.hp;
        float flashTimer = Game.flashTimer, flashLength = Game.flashLength;
        flashWas.set(Game.flashColor);
        Array<Entity> entities = level.entities;
        try {
            game.player = other;
            Game.pathfinding = otherPaths;
            for (int i = 0; i < entities.size; i++) {
                Entity entity = entities.get(i);
                if (!(entity instanceof Monster) || !entity.isActive) continue;
                Monster monster = (Monster) entity;
                if (!monster.isAlive()) {
                    // The dying finish in the game's own loop, which also clears them away; but the game runs
                    // nothing over 17 tiles from its player, so one dying by the other player, far from this
                    // one, finishes here (and dies, giving its loot and experience).
                    if (outOfReach(monster, mine) && !outOfReach(monster, other)) {
                        monster.skipTick = true;
                        monster.tick(level, delta);
                        other.knocked();
                    }
                    continue;
                }
                if (!turnHere(monster, mine)) continue;
                monster.skipTick = true;
                other.turnOf = monster.name;
                if (inside(monster)) {
                    // Overlapping already (the other player walked into it): it is pushed out, and does
                    // not collide with them until it is.
                    shoveOut(monster, delta);
                    hash.extra = null;
                } else {
                    hash.extra = other;
                }
                monster.tick(level, delta);
                hash.extra = null;
                other.knocked();
                here.add(monster);
                tookOver++;
            }
        } finally {
            hash.extra = null;
            game.player = mine;
            Game.pathfinding = hostPaths;
            // A hit on the other player is not a hit on this one: the screen does not flash for it. (A
            // swing at this player finished during one of these turns still does.)
            if (mine.hp >= hostHp) {
                Game.flashTimer = flashTimer;
                Game.flashLength = flashLength;
                Game.flashColor.set(flashWas);
            }
        }

        // Then the monsters' missiles and spells, explosions, bombs and traps, wherever they are, with the
        // host's player back in its seat: they can hit either player, whichever they reach.
        try {
            hash.extra = other;
            hazards(level, level.non_collidable_entities, delta);
            hazards(level, level.entities, delta);
        } finally {
            hash.extra = null;
            other.turnOf = "";
        }
    }

    /**
     * Whether a monster takes this turn here, against the other player. A swing or a spell already under
     * way finishes against whoever it was begun at; otherwise it goes for whichever player is nearer.
     */
    private boolean turnHere(Monster monster, Player mine) {
        // ...and while this game's player is down, every monster goes for the other one.
        if (main.downed.meDown()) return true;
        if (attacking(monster)) return before.contains(monster);
        return distance2(monster, other) < distance2(monster, mine);
    }

    /** Runs the turn of everything on the list that can hurt a player and is not the host's own. */
    private void hazards(Level level, Array<Entity> list, float delta) {
        finished.clear();
        // Things spawned meanwhile (an explosion where a spell lands) join the end of the list, and take
        // their turn here too, as they would in the game's loop.
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!entity.isActive || !hazard(entity)) continue;
            entity.skipTick = true;
            other.turnOf = describe(entity);
            // An arrow tests a Player's body half a tile along x and y from where the player is (the game's
            // CachePools.getAABB adds 0.5 for any Player). For the stand-in, it is moved back by as much for
            // the arrow's turn, so an arrow that reaches the other player hits them.
            boolean arrow = entity instanceof Missile;
            float x = other.x, y = other.y;
            if (arrow) {
                other.x = x - 0.5f;
                other.y = y - 0.5f;
            }
            int size = list.size;
            if (entity instanceof Trap) stepOn((Trap) entity);
            boolean wasSet = teleportTrap(entity) && trapSet((Trap) entity);
            // Where it was: the game's teleport moves everything dynamic on it, the trap itself too.
            float trapX = entity.x, trapY = entity.y;
            try {
                entity.tick(level, delta);
            } finally {
                other.x = x;
                other.y = y;
            }
            other.knocked();
            if (wasSet && !trapSet((Trap) entity) && standsOn(trapX, trapY)) teleportOther(level, trapX, trapY, "a teleport trap");
            if (!entity.isActive) finished.add(entity);
            // A monster's potion that breaks makes a bomb, which is the monster's too.
            if (entity.owner instanceof Monster) {
                for (int j = size; j < list.size; j++) {
                    Entity spawned = list.get(j);
                    if (spawned instanceof Bomb && spawned.owner == null) spawned.owner = entity.owner;
                }
            }
        }
        // The game's loop would clear these away after their turn; it skips them this frame.
        for (Entity entity : finished) {
            entity.onDispose();
            list.removeValue(entity, true);
        }
        finished.clear();
    }

    /**
     * A monster's arrow, spell or thrown thing (or a bomb from its potion), or an explosion or trap (which
     * hurt everyone). Not a monster (they have their own turns) and nothing a player threw or cast (the
     * players don't hurt each other): a bomb is a thrown potion going off, so it is a player's unless a
     * monster's potion made it. (A player's explosions go off in the game's own loop, where the other player
     * is not found: the game's spells and potions make them and they explode on their first turn.)
     */
    private static boolean hazard(Entity entity) {
        if (entity instanceof Monster) return false;
        if (entity.owner instanceof Monster) return true;
        return entity instanceof Explosion || entity instanceof Trap;
    }

    private static boolean teleportTrap(Entity entity) {
        return entity instanceof Trap && ((Trap) entity).trapType == Trap.TrapType.teleport;
    }

    /** Whether the trap is ready to go off (the game's own flag; it goes false the moment the trap fires). */
    private static boolean trapSet(Trap trap) {
        if (trapSetMissing) return false;
        try {
            if (trapSet == null) {
                trapSet = Trap.class.getDeclaredField("set");
                trapSet.setAccessible(true);
            }
            return trapSet.getBoolean(trap);
        } catch (Throwable missing) {
            trapSetMissing = true;
            Main.log("monsters: no field set in Trap; teleport traps will not send the other player");
            return false;
        }
    }

    /**
     * A trap the other player stands on is set off, and kept from setting itself again while they stand
     * there, as the game's trap does for its own player (its own flags, set before its turn).
     */
    private void stepOn(Trap trap) {
        if (trapFieldsMissing || !standsOn(trap.x, trap.y) || !(trap.z + 1f > other.z)) return;
        try {
            if (trapTriggered == null) {
                trapTriggered = Trap.class.getDeclaredField("triggered");
                trapTriggered.setAccessible(true);
                trapReset = Trap.class.getDeclaredField("resetTimer");
                trapReset.setAccessible(true);
            }
            if (!trapTriggered.getBoolean(trap) && trapSet(trap)) {
                Main.log("the other player stepped on a trap (" + trap.trapType + ") at " + Mirror.round(trap.x) + ", " + Mirror.round(trap.y));
            }
            trapTriggered.setBoolean(trap, true);
            trapReset.setFloat(trap, 200f);
        } catch (Throwable missing) {
            trapFieldsMissing = true;
            Main.log("monsters: Trap's fields are not as expected (" + missing + "); the other player does not set traps off");
        }
    }

    /** Whether the other player stands where the game's teleport would take them along (its own measure). */
    @Deprecated   // stand-in until the feature is converted: standsOn(peer, x, y)
    boolean standsOn(float x, float y) {
        if (main.downed.otherDown()) return false;
        return Math.abs(other.x - x) < 0.5f + other.collision.x && Math.abs(other.y - y) < 0.5f + other.collision.y;
    }

    /**
     * Host: a teleport at (x, y) went off with the other player on it. The stand-in is sent by the game's own
     * teleport, with the pick the game makes from that place, and the other game is told where its player is.
     */
    @Deprecated   // stand-in until the feature is converted: teleport(peer, level, x, y, what)
    void teleportOther(Level level, float x, float y, String what) {
        Player mine = Game.instance == null ? null : Game.instance.player;
        int mineHp = mine == null ? 0 : mine.hp;
        float wasX = other.x, wasY = other.y;
        int seed = (int) x * level.width + (int) y;   // as the game's teleport picks for everything on it
        new Teleport().teleport(other, seed);
        // The game's teleport kills what stands where it lands; never this game's player for the other's landing.
        if (mine != null && mineHp > 0 && mine.hp <= 0) mine.hp = mineHp;
        if (other.x == wasX && other.y == wasY) {
            Main.log(what + " went off under the other player, but the game found nowhere to send them");
            return;
        }
        ByteBuffer body = ByteBuffer.allocate(16);
        body.putInt(main.mirror.epoch()).putFloat(other.x).putFloat(other.y).putFloat(other.z);
        main.send(Link.MOVED, body.array());
        teleports++;
        Main.log(what + " sent the other player from " + Mirror.round(wasX) + ", " + Mirror.round(wasY) + " to "
                + Mirror.round(other.x) + ", " + Mirror.round(other.y) + ", " + Mirror.round(other.z));
    }

    /** Joiner: the host's teleport sent this player elsewhere. */
    private void moved(Game game, int theirs, float x, float y, float z) {
        if (!main.mirror.ready() || theirs != main.mirror.epoch() || game.level == null) {
            Main.log("a teleport for a level no longer here was left alone");
            return;
        }
        if (!sane(x) || !sane(y) || !sane(z) || x < 0f || y < 0f || x > game.level.width || y > game.level.height) return;
        Player player = game.player;
        float wasX = player.x, wasY = player.y;
        player.x = x;
        player.y = y;
        player.z = z;
        player.xa = player.ya = player.za = 0f;
        player.history.teleported();
        new Blink().show(new Vector3(x, y, z), game.level, player);
        teleports++;
        Main.log("a teleport trap on the host sent this player from " + Mirror.round(wasX) + ", " + Mirror.round(wasY) + " to "
                + Mirror.round(x) + ", " + Mirror.round(y) + ", " + Mirror.round(z));
    }

    /** The game's own teleport, only for its flash and sound where a player lands. Never cast. */
    private static final class Blink extends Teleport {
        void show(Vector3 at, Level level, Entity who) {
            doCastEffect(at, level, who);
        }
    }

    private static boolean sane(float f) {
        return !Float.isNaN(f) && !Float.isInfinite(f) && Math.abs(f) < 10000f;
    }

    /** Whether the game would not run this monster for that player: more than 17 tiles away either way. */
    private static boolean outOfReach(Entity monster, Entity player) {
        return Math.abs(player.x - monster.x) > 17f || Math.abs(player.y - monster.y) > 17f;
    }

    /** For the logs: what hit the other player. */
    private static String describe(Entity entity) {
        Entity owner = entity instanceof Explosion ? ((Explosion) entity).owner : entity.owner;
        String from = owner instanceof Monster ? " from " + ((Monster) owner).name : "";
        if (entity instanceof Missile) return "arrow" + from;
        if (entity instanceof MagicMissileProjectile) return "magic missile" + from;
        if (entity instanceof BeamProjectile) return "beam" + from;
        if (entity instanceof Projectile) return "projectile" + from;
        if (entity instanceof Explosion) return "explosion" + from;
        if (entity instanceof Bomb) return "bomb";
        if (entity instanceof Trap) return "trap";
        if (entity instanceof Item && ((Item) entity).name != null) return ((Item) entity).name + from;
        return entity.getClass().getSimpleName() + from;
    }

    /** Whether the monster and the other player overlap, as the level's collision checks would see it. */
    private boolean inside(Monster monster) {
        return Math.abs(monster.x - other.x) < monster.collision.x + other.collision.x
                && Math.abs(monster.y - other.y) < monster.collision.y + other.collision.y
                && monster.z > other.z - monster.collision.z
                && monster.z < other.z + other.collision.z;
    }

    private void shoveOut(Monster monster, float delta) {
        float dx = monster.x - other.x, dy = monster.y - other.y;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 0.001f) {
            dx = 1f;   // exactly on top: any way out will do
            dy = 0f;
            length = 1f;
        }
        monster.xa += dx / length * SHOVE * delta;
        monster.ya += dy / length * SHOVE * delta;
    }

    private static boolean attacking(Monster monster) {
        for (Field field : ATTACKS) {
            try {
                SpriteAnimation animation = (SpriteAnimation) field.get(monster);
                if (animation != null && animation.playing) return true;
            } catch (IllegalAccessException hidden) {
                // treated as not attacking
            }
        }
        return false;
    }

    /** The level's spatial hash, made one that can also find the other player. */
    private JoinerHash hashFor(Level level, Player mine) {
        if (level.spatialhash instanceof JoinerHash) return (JoinerHash) level.spatialhash;
        JoinerHash hash = new JoinerHash();
        level.spatialhash = hash;
        level.updateSpatialHash(mine);   // filled now, not at the game's next turn
        hashLevel = level;
        return hash;
    }

    /** Joiner: this game's own monsters stand still. */
    private void hold(Game game) {
        Array<Entity> entities = game.level.entities;
        for (int i = 0; i < entities.size; i++) {
            Entity entity = entities.get(i);
            if (entity instanceof Monster && entity.isActive && ((Monster) entity).isAlive()) entity.skipTick = true;
        }
    }

    /** Puts the game's single map and the level's plain spatial hash back, for playing alone. */
    private void stop() {
        Game game = Game.instance;
        if (hashLevel != null && hashLevel.spatialhash instanceof JoinerHash) {
            hashLevel.spatialhash = new SpatialHash(JoinerHash.CELL);
            if (game != null && game.level == hashLevel && game.player != null) hashLevel.updateSpatialHash(game.player);
        }
        hashLevel = null;
        here.clear();
        before.clear();
        other.hits.clear();
        if (hostPaths == null) return;
        hostPaths = null;
        otherPaths = null;
        pathsLevel = null;
        Pathfinding plain = new Pathfinding();
        if (game != null && game.level != null) plain.InitForLevel(game.level);
        Game.pathfinding = plain;
    }

    private static float distance2(Entity a, Entity b) {
        float dx = a.x - b.x, dy = a.y - b.y;
        return dx * dx + dy * dy;
    }

    private static Set<Monster> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<Monster, Boolean>());
    }

    private static Field[] fields(String... names) {
        Array<Field> found = new Array<Field>(Field.class);
        for (String name : names) {
            try {
                Field field = Monster.class.getDeclaredField(name);
                field.setAccessible(true);
                found.add(field);
            } catch (Throwable missing) {
                Main.log("monsters: no field " + name + " in Monster; that kind of attack may change target half way");
            }
        }
        return found.toArray();
    }
}
