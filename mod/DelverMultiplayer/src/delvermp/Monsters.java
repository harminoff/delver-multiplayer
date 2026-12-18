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
import com.interrupt.dungeoneer.entities.items.FusedBomb;
import com.interrupt.dungeoneer.entities.items.Potion;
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
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Makes the host's monsters, and what they shoot, deal with every player, without changing any of the
 * game's classes.
 *
 * A monster finds "the player" in two places: the game's player seat, and the game's map of the way to
 * the player. Each joiner has a stand-in here (RemotePlayer) and a map of their own (Paths). Each frame, before
 * the game runs, every living monster is given its target by the rule for more than two players: the nearest
 * player (the host's own included) who is standing and whom it could notice (in its sight, as the game's own
 * check sees it); when it notices none of them, simply the nearest; knocked-down and out players are left
 * alone. A swing or a spell already under way finishes against whoever it was begun at, and a monster keeps
 * the player it went for unless another is clearly nearer, so it does not turn back and forth between two at
 * the same distance. A monster whose target is a joiner is given its turn here instead of in the game's own
 * loop, with that joiner's stand-in in the seat and that joiner's map in place; the game's loop then skips it
 * (it has a flag for that). A monster whose target is the host's player takes its turn in the game's loop as
 * in a game alone. With one joiner this is the rule of two players: the nearer of the two.
 *
 * Everything else that finds what is near it (a monster walking into someone, an arrow, a spell, an
 * explosion) asks the level's spatial hash, which the joiners are never in. For the turns run here the
 * level's hash is one (JoinerHash) that also finds every standing joiner's stand-in, so those monsters stop at
 * the joiners and their arrows, spells and explosions hit them. The monsters' missiles and bombs (a monster's
 * thrown potion), and explosions and traps, take their turn here for that reason, with the host's player in
 * its own seat; the host's own weapons and spells take theirs in the game's loop, where no
 * stand-in is found, so they never hurt another player. Bombs and thrown potions do, whoever's (0.5.3).
 *
 * What is done to a stand-in is sent to that player's game alone: a swing to be rolled against their armour
 * (Link.HIT), or damage already decided (Link.HURT); what moved it, a monster's knockback or an explosion's
 * push (Link.PUSH); and a status effect put on it (Link.AFFLICT). That game does each to its own player by the
 * game's own rules, in the order they happened.
 *
 * Traps: the game's trap looks for what stands on it in the level's list and in the player seat, where no
 * stand-in ever is, so a stand-in on a trap sets it off here as the game's own player does.
 *
 * Teleport traps: the game's trap sends everything standing on it, and this game's player, to a place
 * picked from the trap's own position, never a joiner. When a trap goes off with a stand-in on it, the
 * stand-in is sent by the game's own teleport with the same pick, and that player's game is told where its
 * player now is (Link.MOVED).
 *
 * Experience: each stand-in passes what it is given on to the host's player, and shares the host's player's
 * record of kills, so a monster that dies in its turn here counts as it would anywhere else in the host's
 * game. (Whose kill it then is, and what the host's player keeps of it, is Fight's business.) A dying monster
 * far from the host's player but near a joiner is run here until it is gone, since the game's loop would leave
 * it half-dead out of the host's reach.
 *
 * In a joiner's game the monsters are held still: the host's game is the one that runs them, and what it sends
 * here is taken only from the host.
 *
 * A Custom Game level of floors (Floors): its floors lie side by side on the map, so a player one floor up stands far
 * off to the side. Here every distance between a monster and a player is taken as if the floors were stacked (the
 * player moved to the spot on the monster's floor right above or below them, the height between them counted too), and
 * a monster's turn against a joiner on another floor is taken by Custom Game (Floors.turn) with the joiner's stand-in at
 * that stacked spot, which works out whether the monster can see them through the floors. Custom Game gives every other
 * monster on another floor than the host's player its turn itself, against the host's player at the stacked spot; it
 * asks runs() first, and the answer holds for the frame whichever mod goes first.
 */
final class Monsters extends Feature {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    /** The animations a monster swings or casts with; one under way finishes against its first target. */
    private static final Field[] ATTACKS = fields("attackAnimation", "rangedAttackAnimation", "castAnimation");
    /** How hard a monster standing inside a joiner is pushed out, a sixtieth of a second. */
    private static final float SHOVE = 0.03f;
    /** How far the game's monsters look (and run at all) from their player, in tiles. */
    private static final float SIGHT = 17f;
    /** How much nearer (in tiles) another player must be before a monster turns from the one it went for. */
    private static final float HOLD = 0.5f;

    /** Host: one joiner as the monsters see them. */
    private static final class Target {
        final Peer peer;
        final RemotePlayer stand;
        /** Where the player really is, for their map of the way to them: stand is moved about for turns on other floors. */
        final RemotePlayer where;
        final Paths paths = new Paths();
        Level pathsLevel;
        /** For the arrow's turn: where the stand-in was before it was moved by half a tile. */
        float keptX, keptY;
        /** Hits of each kind (RemotePlayer.MELEE, SHOT, BLAST) sent to this player, for the test logs. */
        final int[] sent = new int[3];

        Target(Peer peer) {
            this.peer = peer;
            stand = new RemotePlayer(peer);
            where = new RemotePlayer(peer);
            paths.who = where;
        }
    }

    /** Host: every joiner's stand-in and map, made when they are first in the host's level, dropped when they go. */
    private final Map<Peer, Target> targets = new IdentityHashMap<Peer, Target>();
    /** Host, this frame: the joiners in this level who are standing (in the seat for their monsters, in the hash). */
    private final Array<Target> able = new Array<Target>(false, 4);
    private Paths hostPaths;
    private Level hashLevel;
    private final Color flashWas = new Color();
    /** For the dev helper: how many monsters took their turn against a joiner last frame (all joiners together). */
    int tookOver;
    /** How many hits of each kind (RemotePlayer.MELEE, SHOT, BLAST) have been sent, to all joiners, for the test logs. */
    final int[] sent = new int[3];
    /** Joiner: what the host's monsters did to this player, waiting to be worked out here. */
    private final Array<RemotePlayer.Hit> hitsWaiting = new Array<RemotePlayer.Hit>();
    /** Host: the monsters that took their turn here this frame, and last frame, with the joiner each went for. */
    private Map<Monster, Target> here = new IdentityHashMap<Monster, Target>(), before = new IdentityHashMap<Monster, Target>();
    private final Array<Entity> finished = new Array<Entity>();
    private final HazardTest test = HazardTest.ifWanted(this);
    /** Trap's own "set" flag (true while it is ready to go off), "triggered" and the time before it sets itself again. */
    private static Field trapSet, trapTriggered, trapReset;
    private static boolean trapSetMissing, trapFieldsMissing;
    /** For the logs: pushes and status effects sent or taken, teleports done for a joiner (all joiners together). */
    int pushes, afflictions, teleports;

    /** Host: whether the level of this frame's turns is a Custom Game level of floors (Floors). */
    private boolean floors;
    private final float[] by = new float[2];
    /**
     * Host, level of floors: what runs() told Custom Game of a monster before this game's turns of the frame were taken
     * (the player it goes for; NOBODY for the host's own), kept to for that frame.
     */
    private final Map<Monster, Object> promised = new IdentityHashMap<Monster, Object>();
    private static final Object HOSTS_OWN = new Object();
    private long promisedFrame = -1, turnsFrame = -1;

    /**
     * The first other player's stand-in (an empty one when there is none), for the dev helper's report.
     * Use remote(peer).
     */
    @Deprecated   // stand-in until the dev helper is converted: remote(peer)
    RemotePlayer other = new RemotePlayer();
    private final RemotePlayer nobody = other;

    @Override
    void frame(Game game, boolean together) {
        if (main.hosting()) {
            if (!together) {
                here.clear();
                return;
            }
            host(game);
            if (test != null) test.frame(game);
            sendHits();
        } else {
            if (together) hold(game);
            if (test != null) test.joinFrame(game);
            takeHits(game, together);
        }
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type != Link.HIT && type != Link.HURT && type != Link.PUSH && type != Link.AFFLICT && type != Link.MOVED) return false;
        // The host's world, host to joiner only: from anyone else (or on the host) it is not this game's to do.
        if (main.hosting() || from == null || !from.isHost()) return true;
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
        here.clear();
        before.clear();
        if (test != null) test.levelShared(game, main.hosting());
    }

    /** Host: the level went to one player alone; nothing here is per level for them (their stand-in comes when they are here). */
    @Override
    void levelSentTo(Game game, Peer peer) {
    }

    @Override
    void left(Peer peer) {
        Target gone = targets.remove(peer);
        if (gone == null) return;
        gone.stand.hits.clear();
        gone.paths.who = null;
        for (Iterator<Map.Entry<Monster, Object>> it = promised.entrySet().iterator(); it.hasNext(); ) {
            if (it.next().getValue() == gone) it.remove();
        }
        able.removeValue(gone, true);
        forget(here, gone);
        forget(before, gone);
        if (other == gone.stand) other = nobody;
    }

    @Override
    void stopped() {
        stop();
        hitsWaiting.clear();
    }

    private static void forget(Map<Monster, Target> turns, Target gone) {
        for (Iterator<Map.Entry<Monster, Target>> it = turns.entrySet().iterator(); it.hasNext(); ) {
            if (it.next().getValue() == gone) it.remove();
        }
    }

    // What other features may ask (host).

    /** Host: the player whose stand-in the monster's last turn was taken against, or null (the host's own player, or none). */
    Peer targetOf(Monster monster) {
        Target target = here.get(monster);
        return target == null ? null : target.peer;
    }

    /**
     * Host: the stand-in monsters see for this player (in the seat for their turns, in the hash), made the first
     * time it is asked for; null on a joiner, or for a player not in the session.
     */
    RemotePlayer remote(Peer peer) {
        Target target = target(peer);
        return target == null ? null : target.stand;
    }

    private Target target(Peer peer) {
        if (peer == null || !main.hosting()) return null;
        Target target = targets.get(peer);
        if (target == null && main.peers().contains(peer)) {
            target = new Target(peer);
            targets.put(peer, target);
        }
        return target;
    }

    /**
     * Host: whether this player stands where the game's teleport at (x, y) would take them along (its own
     * measure): they are in this level, standing, and that close.
     */
    boolean standsOn(Peer peer, float x, float y) {
        if (peer == null || !peer.here() || main.downed.down(peer)) return false;
        Target target = target(peer);
        return target != null && standsOn(target, x, y);
    }

    private static boolean standsOn(Target target, float x, float y) {
        RemotePlayer stand = target.stand;
        return Math.abs(stand.x - x) < 0.5f + stand.collision.x && Math.abs(stand.y - y) < 0.5f + stand.collision.y;
    }

    /**
     * Host: a teleport at (x, y) went off with this player on it. Their stand-in is sent by the game's own
     * teleport, with the pick the game makes from that place, and their game is told where its player is.
     */
    void teleport(Peer peer, Level level, float x, float y, String what) {
        Target target = target(peer);
        if (target != null) teleport(target, level, x, y, what);
    }

    // Host

    private void sendHits() {
        for (Peer peer : main.peers()) {
            Target target = targets.get(peer);
            if (target == null || target.stand.hits.size == 0) continue;
            sendHits(target);
        }
    }

    private void sendHits(Target target) {
        Peer peer = target.peer;
        for (RemotePlayer.Hit hit : target.stand.hits) {
            int kind = hit.type == null ? -1 : hit.type.ordinal();
            if (hit.how == RemotePlayer.KNOCK || hit.how == RemotePlayer.SHOVE) {
                ByteBuffer body = ByteBuffer.allocate(13);
                body.put(hit.how).putFloat(hit.x).putFloat(hit.y).putFloat(hit.z);
                main.sendTo(peer, Link.PUSH, body.array());
                pushes++;
                Main.log((hit.how == RemotePlayer.KNOCK ? "a monster (" + hit.by + ") knocked " + peer + " back " : "pushed " + peer + " (" + hit.by + ") ")
                        + Mirror.round(hit.x) + ", " + Mirror.round(hit.y) + (hit.how == RemotePlayer.SHOVE ? ", " + Mirror.round(hit.z) : ""));
                continue;
            }
            if (hit.how == RemotePlayer.AFFLICT) {
                ByteBuffer body = ByteBuffer.allocate(5);
                body.put((byte) hit.effect).putFloat(hit.x);
                main.sendTo(peer, Link.AFFLICT, body.array());
                afflictions++;
                Main.log("put " + StatusEffect.StatusEffectType.values()[hit.effect] + " on " + peer + " for " + Math.round(hit.x) + " ticks (" + hit.by + ")");
                continue;
            }
            if (hit.how == RemotePlayer.MELEE) {
                ByteBuffer body = ByteBuffer.allocate(9);
                body.put((byte) (hit.roll ? 1 : 0)).putInt(hit.amount).putInt(kind);
                main.sendTo(peer, Link.HIT, body.array());
                Main.log("a monster (" + hit.by + ") " + (hit.roll ? "attacked " + peer + " with strength " : "did " + peer + " damage of ") + hit.amount);
            } else {
                byte[] name = hit.by.getBytes(UTF8);
                if (name.length > 200) name = java.util.Arrays.copyOf(name, 200);
                ByteBuffer body = ByteBuffer.allocate(11 + name.length);
                body.put(hit.how).putInt(hit.amount).putInt(kind).putShort((short) name.length).put(name);
                main.sendTo(peer, Link.HURT, body.array());
                Main.log("hit " + peer + " for " + hit.amount + " " + hit.type + ": " + cause(hit));
            }
            if (hit.how >= 0 && hit.how < sent.length) {
                sent[hit.how]++;
                target.sent[hit.how]++;
            }
        }
        target.stand.hits.clear();
    }

    /** Joiner: works out, with this player's own armour and luck, what the host's monsters did. */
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

    /** Host: gives the monsters going for a joiner, and what monsters shoot, their turn here. */
    private void host(Game game) {
        Level level = game.level;
        Player mine = game.player;
        floors = Floors.on(level);
        turnsFrame = Gdx.graphics.getFrameId();
        if (promisedFrame != turnsFrame) promised.clear();
        // Every joiner in this level: their stand-in where they are, and the standing ones in play.
        able.clear();
        Peer first = main.firstPeer();
        other = nobody;
        for (Peer peer : main.peers()) {
            if (!peer.here()) continue;
            Target target = target(peer);
            if (target == null) continue;
            RemotePlayer stand = target.stand;
            stand.x = peer.x();
            stand.y = peer.y();
            stand.z = peer.z();
            stand.xa = stand.ya = stand.za = 0f;
            stand.hp = stand.maxHp;
            target.where.x = stand.x;
            target.where.y = stand.y;
            target.where.z = stand.z;
            // A monster that dies in a turn taken against a joiner credits whoever is in the game's player
            // seat then: the experience and the kill go on to this game's player, as for any death in this
            // game (Fight takes them back when the kill was a joiner's).
            stand.credit = mine;
            stand.history = mine.history;
            if (peer == first) other = stand;
            // Monsters ignore a downed player: nothing takes its turn against them, nothing finds them.
            if (!main.downed.down(peer)) able.add(target);
        }

        if (hostPaths == null) {
            hostPaths = new Paths();
            hostPaths.InitForLevel(level);
            Game.pathfinding = hostPaths;
        }
        hostPaths.who = mine;
        for (Target target : targets.values()) {
            if (target.pathsLevel != level && target.peer.here()) {
                target.paths.InitForLevel(level);
                target.pathsLevel = level;
            }
        }
        JoinerHash hash = hashFor(level, mine);

        tookOver = 0;
        if (game.gameOver || (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame())) return;
        if (able.size == 0) {
            // Every joiner here is down: every monster goes for this game's player in the game's own loop.
            here.clear();
            return;
        }
        Map<Monster, Target> last = before;
        before = here;
        here = last;
        here.clear();
        // The game's own measure of a turn: sixtieths of a second, never more than five at once.
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.083f) * 60f * game.GetGameTimeScale();
        for (Target target : able) target.paths.tick(delta);

        int hostHp = mine.hp;
        float flashTimer = Game.flashTimer, flashLength = Game.flashLength;
        flashWas.set(Game.flashColor);
        Array<Entity> entities = level.entities;
        try {
            for (int i = 0; i < entities.size; i++) {
                Entity entity = entities.get(i);
                if (!(entity instanceof Monster) || !entity.isActive) continue;
                Monster monster = (Monster) entity;
                if (!monster.isAlive()) {
                    // The dying finish in the game's own loop, which also clears them away; but the game runs
                    // nothing over 17 tiles from its player, so one dying by a joiner, far from this one,
                    // finishes here (and dies, giving its loot and experience).
                    if (!outOfReach(monster, mine)) continue;
                    Target near = null;
                    for (Target target : able) {
                        if (!outOfReach(monster, target.stand)) {
                            near = target;
                            break;
                        }
                    }
                    if (near == null) continue;
                    game.player = near.stand;
                    Game.pathfinding = near.paths;
                    monster.skipTick = true;
                    float nearX = near.stand.x, nearY = near.stand.y;
                    try {
                        // On another floor: at the stacked spot, so the game finds them near enough to finish it.
                        stack(near.stand, monster);
                        monster.tick(level, delta);
                    } finally {
                        near.stand.x = nearX;
                        near.stand.y = nearY;
                    }
                    near.stand.knocked();
                    continue;
                }
                // Custom Game gave it its turn already this frame (against this game's player, on another floor), or
                // holds it still.
                if (floors && monster.skipTick) continue;
                Target target = turnFor(level, monster, mine);
                if (target == null) continue;
                monster.skipTick = true;
                game.player = target.stand;
                Game.pathfinding = target.paths;
                hash.extras.clear();
                float realX = target.stand.x, realY = target.stand.y;
                // A level of floors: the joiner on another floor stands at the spot on the monster's floor stacked with
                // theirs for this turn, and is nothing to bump into there (they are not on that floor).
                boolean across = stack(target.stand, monster);
                for (Target one : able) {
                    one.stand.turnOf = monster.name;
                    if (one == target && across) continue;
                    if (inside(monster, one.stand)) {
                        // Overlapping already (that player walked into it): it is pushed out, and does not
                        // collide with them until it is.
                        shoveOut(monster, one.stand, delta);
                    } else {
                        hash.extras.add(one.stand);
                    }
                }
                try {
                    if (floors) Floors.turn(monster, target.stand, realX, realY, mine, delta);
                    else monster.tick(level, delta);
                } finally {
                    target.stand.x = realX;
                    target.stand.y = realY;
                }
                hash.extras.clear();
                for (Target one : able) one.stand.knocked();
                here.put(monster, target);
                tookOver++;
            }
        } finally {
            hash.extras.clear();
            game.player = mine;
            Game.pathfinding = hostPaths;
            // A hit on a joiner is not a hit on this player: the screen does not flash for it. (A swing at this
            // player finished during one of these turns still does.)
            if (mine.hp >= hostHp) {
                Game.flashTimer = flashTimer;
                Game.flashLength = flashLength;
                Game.flashColor.set(flashWas);
            }
        }

        // Then the monsters' missiles and spells, explosions, bombs and traps, wherever they are, with the
        // host's player back in its seat: they can hit any player, whichever they reach.
        try {
            for (Target one : able) hash.extras.add(one.stand);
            hazards(level, level.non_collidable_entities, delta);
            hazards(level, level.entities, delta);
        } finally {
            hash.extras.clear();
            for (Target one : able) one.stand.turnOf = "";
        }
    }

    /**
     * The joiner a monster takes this turn against, or null for the host's own player (the game's loop). A swing
     * or a spell already under way finishes against whoever it was begun at, if they can still be gone for;
     * otherwise the rule for several players chooses (nearest).
     */
    private Target turnFor(Level level, Monster monster, Player mine) {
        if (floors && promisedFrame == turnsFrame) {
            Object said = promised.get(monster);
            if (said != null) return said == HOSTS_OWN ? null : (Target) said;
        }
        return choose(level, monster, mine);
    }

    private Target choose(Level level, Monster monster, Player mine) {
        // While this game's player is down, every monster goes for a joiner.
        boolean hostCan = !main.downed.meDown();
        Target was = before.get(monster);
        if (attacking(monster)) {
            if (was != null && able.contains(was, true)) return was;
            if (was == null && hostCan) return null;
        }
        return nearest(level, monster, mine, hostCan, was);
    }

    /**
     * The nearest player standing (the host's own, null, among them while hostCan) that the monster could
     * notice: in its sight, past doors, within the game's 17 tiles, as the game's own monster looks. If it could
     * notice none, the nearest of all. The one it went for last frame (was; null is the host's player) keeps it
     * unless another is HOLD tiles nearer. With only one to choose from, nothing needs looking at.
     */
    private Target nearest(Level level, Monster monster, Player mine, boolean hostCan, Target was) {
        int candidates = able.size + (hostCan ? 1 : 0);
        if (candidates == 1) return hostCan ? null : able.get(0);
        Target best = null;
        boolean any = false, bestSeen = false;
        float bestScore = Float.MAX_VALUE;
        for (int i = hostCan ? -1 : 0; i < able.size; i++) {
            Target target = i < 0 ? null : able.get(i);
            Entity who = target == null ? mine : target.stand;
            float wx = who.x, wy = who.y;
            if (floors) {
                // Where they would stand on the monster's floor, were the floors stacked.
                Floors.shift(wx, wy, monster.x, monster.y, by);
                wx += by[0];
                wy += by[1];
            }
            boolean seen = !outOfReach(monster, who) && level.canSeeIncludingDoors(monster.x, monster.y, wx, wy, SIGHT);
            float score = (float) Math.sqrt(distance2(monster, who));
            if (target == was) score -= HOLD;   // was == null: the host's player (or a monster new this frame)
            if (!any || (seen && !bestSeen) || (seen == bestSeen && score < bestScore)) {
                any = true;
                best = target;
                bestSeen = seen;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * Host, for Custom Game in a level of floors: whether this thing's turn is taken here this frame (so Custom Game gives
     * it none). Asked before or after this game's turns of the frame; the answer is the same either way, as what is said
     * before them is kept to (promised).
     */
    boolean runs(Game game, Entity entity) {
        if (!main.hosting() || hostPaths == null || game.gameOver || able.size == 0) return false;
        if (OverlayManager.instance != null && OverlayManager.instance.shouldPauseGame()) return false;
        if (hazard(entity)) return true;
        if (!(entity instanceof Monster)) return false;
        Monster monster = (Monster) entity;
        long frame = Gdx.graphics.getFrameId();
        if (turnsFrame == frame) {
            // This game's turns are done: what they did.
            if (here.containsKey(monster)) return true;
            return !monster.isAlive() && monster.skipTick;
        }
        Player mine = game.player;
        if (!monster.isAlive()) {
            if (!outOfReach(monster, mine)) return false;
            for (Target target : able) if (!outOfReach(monster, target.stand)) return true;
            return false;
        }
        if (monster.skipTick) return false;
        if (promisedFrame != frame) {
            promised.clear();
            promisedFrame = frame;
        }
        Object said = promised.get(monster);
        if (said == null) {
            floors = Floors.on(game.level);
            Target target = choose(game.level, monster, mine);
            promised.put(monster, target == null ? HOSTS_OWN : target);
            said = target == null ? HOSTS_OWN : target;
        }
        return said != HOSTS_OWN;
    }

    /**
     * In a level of floors, puts a stand-in at the spot on the monster's floor stacked with where it is; true if that
     * moved it (it is on another floor). Nothing in any other level.
     */
    private boolean stack(RemotePlayer stand, Entity monster) {
        if (!floors) return false;
        Floors.shift(stand.x, stand.y, monster.x, monster.y, by);
        if (by[0] == 0f && by[1] == 0f) return false;
        stand.x += by[0];
        stand.y += by[1];
        return true;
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
            String what = describe(entity);
            // An arrow tests a Player's body half a tile along x and y from where the player is (the game's
            // CachePools.getAABB adds 0.5 for any Player). For the stand-ins, they are moved back by as much
            // for the arrow's turn, so an arrow that reaches a joiner hits them.
            boolean arrow = entity instanceof Missile;
            for (Target one : able) {
                one.stand.turnOf = what;
                one.keptX = one.stand.x;
                one.keptY = one.stand.y;
                if (arrow) {
                    one.stand.x -= 0.5f;
                    one.stand.y -= 0.5f;
                }
            }
            int size = list.size;
            if (entity instanceof Trap) {
                for (Target one : able) stepOn((Trap) entity, one);
            }
            boolean wasSet = teleportTrap(entity) && trapSet((Trap) entity);
            // Where it was: the game's teleport moves everything dynamic on it, the trap itself too.
            float trapX = entity.x, trapY = entity.y;
            try {
                entity.tick(level, delta);
            } finally {
                for (Target one : able) {
                    one.stand.x = one.keptX;
                    one.stand.y = one.keptY;
                }
            }
            for (Target one : able) one.stand.knocked();
            if (wasSet && !trapSet((Trap) entity)) {
                for (int t = 0; t < able.size; t++) {
                    Target one = able.get(t);
                    if (standsOn(one, trapX, trapY)) teleport(one, level, trapX, trapY, "a teleport trap");
                }
            }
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
     * hurt everyone), or any bomb with its fuse lit or potion thrown, whoever threw it: a player's hurts the other players too.
     * (A joiner's bomb is no bomb of this level's: each other game does what it does to its own player, see
     * Flight.) Not a monster (they have their own turns) and nothing else a player threw or cast, which goes
     * through the other players. (A player's spells burst in the game's own loop, where no joiner is found: they
     * explode on their first turn.)
     */
    private static boolean hazard(Entity entity) {
        if (entity instanceof Monster) return false;
        if (entity.owner instanceof Monster) return true;
        if (entity instanceof Bomb && !Flight.isCopy(entity)) return true;
        if (entity instanceof FusedBomb && ((FusedBomb) entity).isLit && !Flight.isCopy(entity)) return true;
        if (entity instanceof Potion && !Flight.isCopy(entity) && Math.abs(entity.xa) + Math.abs(entity.ya) + Math.abs(entity.za) > 0.1f) return true;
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
            Main.log("monsters: no field set in Trap; teleport traps will not send the joiners");
            return false;
        }
    }

    /**
     * A trap a joiner stands on is set off, and kept from setting itself again while they stand there, as the
     * game's trap does for its own player (its own flags, set before its turn).
     */
    private void stepOn(Trap trap, Target target) {
        if (trapFieldsMissing || !standsOn(target, trap.x, trap.y) || !(trap.z + 1f > target.stand.z)) return;
        try {
            if (trapTriggered == null) {
                trapTriggered = Trap.class.getDeclaredField("triggered");
                trapTriggered.setAccessible(true);
                trapReset = Trap.class.getDeclaredField("resetTimer");
                trapReset.setAccessible(true);
            }
            if (!trapTriggered.getBoolean(trap) && trapSet(trap)) {
                Main.log(target.peer + " stepped on a trap (" + trap.trapType + ") at " + Mirror.round(trap.x) + ", " + Mirror.round(trap.y));
            }
            trapTriggered.setBoolean(trap, true);
            trapReset.setFloat(trap, 200f);
        } catch (Throwable missing) {
            trapFieldsMissing = true;
            Main.log("monsters: Trap's fields are not as expected (" + missing + "); the joiners do not set traps off");
        }
    }

    private void teleport(Target target, Level level, float x, float y, String what) {
        RemotePlayer stand = target.stand;
        Player mine = Game.instance == null ? null : Game.instance.player;
        int mineHp = mine == null ? 0 : mine.hp;
        float wasX = stand.x, wasY = stand.y;
        int seed = (int) x * level.width + (int) y;   // as the game's teleport picks for everything on it
        new Teleport().teleport(stand, seed);
        // The game's teleport kills what stands where it lands; never this game's player for a joiner's landing.
        if (mine != null && mineHp > 0 && mine.hp <= 0) mine.hp = mineHp;
        if (stand.x == wasX && stand.y == wasY) {
            Main.log(what + " went off under " + target.peer + ", but the game found nowhere to send them");
            return;
        }
        ByteBuffer body = ByteBuffer.allocate(16);
        body.putInt(main.fixtures.epoch()).putFloat(stand.x).putFloat(stand.y).putFloat(stand.z);
        main.sendTo(target.peer, Link.MOVED, body.array());
        teleports++;
        Main.log(what + " sent " + target.peer + " from " + Mirror.round(wasX) + ", " + Mirror.round(wasY) + " to "
                + Mirror.round(stand.x) + ", " + Mirror.round(stand.y) + ", " + Mirror.round(stand.z));
    }

    /** Joiner: the host's teleport sent this player elsewhere (theirs: the host's count of levels shared, Fixtures'). */
    private void moved(Game game, int theirs, float x, float y, float z) {
        if (!main.fixtures.ready() || theirs != main.fixtures.epoch() || game.level == null) {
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

    /**
     * Whether the game would not run this monster for that player: more than 17 tiles away either way (in a level of
     * floors, from where the player would stand on the monster's floor).
     */
    private boolean outOfReach(Entity monster, Entity player) {
        float px = player.x, py = player.y;
        if (floors) {
            Floors.shift(px, py, monster.x, monster.y, by);
            px += by[0];
            py += by[1];
        }
        return Math.abs(px - monster.x) > SIGHT || Math.abs(py - monster.y) > SIGHT;
    }

    /** For the logs: what hit a joiner. */
    private static String describe(Entity entity) {
        Entity owner = entity instanceof Explosion ? ((Explosion) entity).owner : entity.owner;
        String from = owner instanceof Monster ? " from " + ((Monster) owner).name : "";
        if (entity instanceof Missile) return "arrow" + from;
        if (entity instanceof MagicMissileProjectile) return "magic missile" + from;
        if (entity instanceof BeamProjectile) return "beam" + from;
        if (entity instanceof Projectile) return "projectile" + from;
        if (entity instanceof Explosion) return "explosion" + from;
        if (entity instanceof Bomb) return "bomb" + from;
        if (entity instanceof Trap) return "trap";
        if (entity instanceof Item && ((Item) entity).name != null) return ((Item) entity).name + from;
        return entity.getClass().getSimpleName() + from;
    }

    /** Whether the monster and a stand-in overlap, as the level's collision checks would see it. */
    private static boolean inside(Monster monster, RemotePlayer stand) {
        return Math.abs(monster.x - stand.x) < monster.collision.x + stand.collision.x
                && Math.abs(monster.y - stand.y) < monster.collision.y + stand.collision.y
                && monster.z > stand.z - monster.collision.z
                && monster.z < stand.z + stand.collision.z;
    }

    private static void shoveOut(Monster monster, RemotePlayer stand, float delta) {
        float dx = monster.x - stand.x, dy = monster.y - stand.y;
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

    /** The level's spatial hash, made one that can also find the joiners. */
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
        able.clear();
        for (Target target : targets.values()) {
            target.stand.hits.clear();
            target.paths.who = null;
        }
        targets.clear();
        other = nobody;
        if (hostPaths == null) return;
        hostPaths = null;
        Pathfinding plain = new Pathfinding();
        // A level of floors' paths are set up quickly (the game's own way takes minutes on a big one).
        if (game != null && game.level != null && !Floors.paths(plain, game.level)) plain.InitForLevel(game.level);
        Game.pathfinding = plain;
    }

    // For the test helper (HazardTest).

    /** Host: hits of each kind (RemotePlayer.MELEE, SHOT, BLAST) sent to this player so far. */
    int[] sentTo(Peer peer) {
        Target target = targets.get(peer);
        return target == null ? new int[3] : target.sent;
    }

    /** Host: whether this player's stand-in was in play this frame (in this level and standing). */
    boolean inPlay(Peer peer) {
        Target target = targets.get(peer);
        return target != null && able.contains(target, true);
    }

    /** The square of how far apart they are along the map; in a level of floors, as stacked, and up and down too. */
    private float distance2(Entity a, Entity b) {
        if (!floors) {
            float dx = a.x - b.x, dy = a.y - b.y;
            return dx * dx + dy * dy;
        }
        Floors.shift(b.x, b.y, a.x, a.y, by);
        float dx = a.x - b.x - by[0], dy = a.y - b.y - by[1], dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz;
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
