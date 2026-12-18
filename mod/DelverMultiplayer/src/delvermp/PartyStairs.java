package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.entities.items.QuestItem;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.input.ReadableKeys;
import com.interrupt.dungeoneer.tiles.ExitTile;
import com.interrupt.managers.StringManager;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The floor changes only when every living player is at the same stairs.
 *
 * In the game a player takes the stairs by pressing Use on them (Player.Use picks the entity in the middle
 * of the screen, Stairs.use calls Game.changeLevel). While two games are connected, that Use press is taken
 * out of the game's input before the game ticks, so the game never sees it; instead the player is "at the
 * stairs" for as long as they stay within reach of them, and both games say so to each other. When every
 * player still standing is at the same stairs, and nobody is knocked down (who could still be revived), the
 * host's game takes them in the game's own way (Stairs.changeLevel) and Main's level transfer brings the
 * joiner along. A player who is out (Downed: ran out of time) does not count and comes along: when that is
 * the host, the host's game takes the stairs the joiner is at, with the host up again (Downed.goWithParty),
 * since the host's game is the one that changes level.
 *
 * The game's other way between levels in normal play is a warp (TriggeredWarp: in the base game's levels,
 * the camp's waterfall cave and its way into the intro, and the Well's pit, with ways back). It is a
 * trigger, fired by Use, by walking into it or by another trigger; its tick
 * is where it notices a touch and where a fired warp goes, so its tick is held back (the game's own
 * skipTick) until the party goes through it, and a Use on it or a touch counts as being at it. Where a warp
 * is set off by another trigger (the portal of the level a new game begins in: walking into its flash fires
 * the warp, which stands a little way off), a player at that trigger when the warp fires is at the warp,
 * and so is one who comes to it once it has fired. Whether a warp fired is the host's game's to say (its
 * triggers are the ones that run, for both players), so the host's game also says when the other player is
 * at such a warp (Link.AT), going by where they stand.
 *
 * The way out of the dungeon is the stairs up from the first dungeon level (Game.changeLevel). The game lets a
 * player out only with the orb in their pack, and wins the run. Here the party goes out together, as through
 * any stairs, and the orb counts in either player's pack: each game says with its READY whether its player
 * carries the orb (and whether the escape has begun, the game's isHoldingOrb, set for good when the orb is
 * first picked up). Without the orb in either pack, a Use on the way out shows the game's own message and
 * nobody waits there. With it, the host's game goes out the game's own way when its player carries the orb,
 * and otherwise makes the same call the game makes for a player who does (GameApplication.ShowGameOverScreen):
 * the warp to the game's ending level, which Main sends to the joiner as any other level. The escape begins
 * in both games when either player picks up the orb: the game ties its harder monsters, its music and which
 * triggers and people a level keeps to that flag.
 *
 * On most first floors the way out is no stairs but a door in the wall, part of the level's tiles (ExitTile), which
 * lets out whoever uses it with the orb in their own pack. Such a door is taken here as stairs up where it is (exits):
 * a Use on it waits for the party, and the orb counts in anyone's pack.
 *
 * A Custom Game level of floors (Floors) is the run's first level and its only one: its door (an ExitTile by the start)
 * is the way out, whatever the level's number, and the party going through it goes to the game's ending, as the door
 * takes a player who carries the orb.
 *
 * More than two players. Every game says its READY to the host, which passes it on, so every game knows where
 * every player waits. The host takes the party through when every player who is not out is in the level and at
 * the same stairs (or warp), and nobody is knocked down; a player who leaves the session, or runs out of time,
 * no longer counts, so a party waiting only for them goes. The waiting line names who the party waits for.
 * The orb counts in anyone's pack, and the escape begins in every game when anyone picks it up. Only the host's
 * game knows when a player stands where a fired warp is set off: it tells that player alone (AT).
 */
final class PartyStairs extends Feature {
    /** How far from the stairs a player may stand and still be at them, in tiles. */
    static final float REACH = 1.5f;
    /** The game's own reach for using stairs (Stairs.use). */
    private static final float USE_REACH = 1.1f;
    /** The same two for a door in the wall, from the middle of its tile: nobody can stand in it. */
    private static final float DOOR_REACH = 2.2f;
    /** Two reports of the stairs are the same stairs when this near, in tiles. */
    private static final float SAME = 0.75f;
    private static final float SAY_EVERY = 1f, SHOW_EVERY = 2f, GO_TIMEOUT = 3f;
    static final byte NONE = 0, DOWN = 1, UP = 2, WARP = 3;

    /** What this player is at, waiting for the party; null when not waiting. */
    private Entity mine;

    /** What one other player's game last said with its READY. */
    private static final class Waiting {
        byte kind;
        float x, y;
        /** The orb in their pack, and whether the escape has begun in their game. */
        boolean orb, escape;
        /** Whether their game takes the door out of the dungeon as stairs (0.5.3). */
        boolean knowsDoor;
    }

    /** Every other player's READY, by Peer (none yet: waiting at nothing). */
    private final Map<Peer, Waiting> waiting = new IdentityHashMap<Peer, Waiting>();
    /** Host, out: the standing player the party goes with (whose stairs it takes). */
    private Peer goingWith;

    /** Host: the party is going through this, since "goingClock" seconds. */
    private Entity goingThrough;
    private float goingClock;

    /** The level this game was last given or sent; a change that is not one is the game going alone. */
    private Level knownLevel;
    /** The game knownLevel was in: a new game (a new run begun) is not a change of level. */
    private Game knownGame;
    private boolean askedAgain;

    private float sayClock, showClock;
    private byte saidKind = -1;
    private String lastStatus = "";
    private Field triggerStatus;
    /** For the test helper: the last stairs (or warp) a Use press was caught on. */
    Entity lastCaught;
    /** The last warp that fired and was held back, so the log says it once. */
    private TriggeredWarp heldBack;
    /**
     * For each warp (and stairs with an id) of the level in hand, the triggers that set it off (straight, or through
     * other triggers).
     */
    private final java.util.IdentityHashMap<Entity, Trigger[]> setOffBy = new java.util.IdentityHashMap<Entity, Trigger[]>();
    /** The last trigger that opens stairs held back once it had been set off, so the log says it once. */
    private Trigger heldOpener;
    private Level setOffLevel;
    /** The warps that have fired (and were held back) in the level in hand. */
    private final java.util.IdentityHashMap<TriggeredWarp, Boolean> firedHere = new java.util.IdentityHashMap<TriggeredWarp, Boolean>();
    /** Host: the warp each other player is at by this game's reckoning (it fired, and they stand where it is set off). */
    private final Map<Peer, TriggeredWarp> theirHeld = new IdentityHashMap<Peer, TriggeredWarp>();
    /** Joiner: seconds since the host said the party goes (nobody is "at" anything until the level changes); under 0 when not. */
    private float toldToGo = -1f;
    private byte saidOrb = -1;
    static final byte HAS_ORB = 1, ESCAPING = 2, WAY_OUT_HERE = 4, KNOWS_DOOR = 8;
    /**
     * Joiner: whether the host's game says the stairs up in the shared level are the way out; null until it has
     * said. Where the stairs up lead is the host's player's: a player who came down by the camp's warp goes back
     * to the camp by them (Game.doLevelExit), and the joiner's own game does not know that way.
     */
    private static Boolean hostSaysWayOut;

    // What other features and the test helper may ask.

    /** What this player is waiting at, or null. */
    Entity mine() {
        return mine;
    }

    /** What that player is waiting at (NONE, DOWN, UP, WARP), as their game last said. */
    byte kind(Peer peer) {
        Waiting said = peer == null ? null : waiting.get(peer);
        return said == null ? NONE : said.kind;
    }

    /** Whether that player's game says the orb is in their pack. */
    boolean carriesOrb(Peer peer) {
        Waiting said = peer == null ? null : waiting.get(peer);
        return said != null && said.orb;
    }

    private Waiting of(Peer peer) {
        Waiting said = waiting.get(peer);
        if (said == null) {
            said = new Waiting();
            waiting.put(peer, said);
        }
        return said;
    }

    /** Puts this player at the stairs (or warp), as a Use press on them does. */
    void ready(Entity at, String how) {
        if (mine != at) Main.log("at the " + name(at) + " (" + how + ")");
        mine = at;
        showClock = SHOW_EVERY;
        say();
    }

    @Override
    void frame(Game game, boolean together) {
        Player player = game.player;
        Level level = game.level;
        if (player == null || level == null) return;   // between levels, or just left for the menu
        StairsGate.install(this);
        boolean host = main.hosting();

        if (!host && knownLevel != null && level != knownLevel && !askedAgain) {
            // Something the rule could not hold back took this game off the shared level.
            askedAgain = true;
            mine = null;
            main.send(Link.RESEND, new byte[0]);
            Main.log("this game left the shared level on its own (to " + level.levelName + "); asking the host for it again");
        }
        if (goingThrough != null) {
            goingClock += Gdx.graphics.getDeltaTime();
            if (goingClock > GO_TIMEOUT) {
                Main.log("the " + name(goingThrough) + " did not take the party anywhere");
                goingThrough = null;
            }
        }

        if (toldToGo >= 0f && (toldToGo += Gdx.graphics.getDeltaTime()) > GO_TIMEOUT) toldToGo = -1f;
        for (Iterator<Map.Entry<Peer, TriggeredWarp>> it = theirHeld.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Peer, TriggeredWarp> held = it.next();
            Peer peer = held.getKey();
            TriggeredWarp warp = held.getValue();
            if (!host || !main.peers().contains(peer) || !peer.here() || main.downed.down(peer) || !warp.isActive || !inLevel(level, warp)
                    || !near(peer.x(), peer.y(), warp, player)) {
                Main.log(them(peer) + " left the " + name(warp));
                it.remove();
            }
        }
        holdWarps(game);
        catchUse(game);

        if (mine != null && (main.downed.meDown() || !mine.isActive || !inLevel(level, mine) || !near(player.x, player.y, mine, player))) {
            boolean walkedOff = !main.downed.meDown() && mine.isActive && inLevel(level, mine);
            Main.log("left the " + name(mine) + (main.downed.meDown() ? " (down)" : ""));
            // Said on screen too: the waiting line just stopping would not tell a player why.
            if (walkedOff && main.connected()) {
                Game.ShowMessage("You left the " + name(mine) + ": the party will not go without you\nPress " + useKey() + " on them again to wait there", SHOW_EVERY + 1f);
                showClock = -1f;   // this stays up a little longer than a waiting line would
            }
            mine = null;
        }
        if (mine != null && wayOut(game, mine) && !orbInParty(player)) {
            // Nobody carries the orb (any more): the game would not let this player out.
            cannotLeave("waiting at it, and no one carries the orb now");
            mine = null;
        }
        sayClock += Gdx.graphics.getDeltaTime();
        if (sayClock >= SAY_EVERY || kind(mine) != saidKind || orb(player) != saidOrb) say();

        // A player knocked down can still be revived, so nobody goes; a player who is out does not count, and
        // comes along.
        Downed downed = main.downed;
        if (host && goingThrough == null) {
            Entity through = partyAt(game, downed);
            if (through != null && !downed.meOut()) {
                go(game, through);
                return;
            }
            if (through != null) {
                Main.log("this player is out and " + (main.peers().size() > 1 ? "everyone standing" : "the other player") + " is at the " + name(through)
                        + ": the party goes, and this player with it");
                // Where that player stands, or (when their game has said it is at the stairs before saying where it
                // stands) at the stairs themselves.
                float x = goingWith.x(), y = goingWith.y(), z = goingWith.z();
                if (!near(x, y, through, player)) {
                    x = through.x;
                    y = through.y;
                    com.interrupt.dungeoneer.tiles.Tile tile = game.level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
                    if (tile != null) z = tile.getFloorHeight(x, y) + 0.5f;
                }
                downed.goWithParty(game, x, y, z);
                go(game, through);
                return;
            }
        }
        status(downed);
    }

    /**
     * Host: what the party goes through now, or null. Every player who is not out must be in this level and at the
     * same stairs (or warp), and nobody knocked down. This player's own (mine) when they count; when they are out,
     * what the first standing player is at (goingWith), if going through it takes the party somewhere.
     */
    private Entity partyAt(Game game, Downed downed) {
        goingWith = null;
        if (downed.anyKnocked()) return null;
        boolean meCounts = !downed.meOut();
        if (meCounts && mine == null) return null;
        Entity at = meCounts ? mine : null;
        for (Peer peer : main.peers()) {
            if (downed.out(peer)) continue;
            if (!peer.here()) return null;
            if (at == null) {
                at = theirs(game, peer);
                if (at == null) return null;
                goingWith = peer;
            } else if (!same(at, peer)) {
                return null;
            }
        }
        return at;
    }

    /**
     * Host: the stairs (or warp) this player is at, if going through them takes the party somewhere (the way out
     * only with the orb in someone's pack).
     */
    private Entity theirs(Game game, Peer peer) {
        TriggeredWarp held = theirHeld.get(peer);
        if (held != null) return held;
        Waiting said = waiting.get(peer);
        if (said == null || said.kind == NONE) return null;
        for (Array<Entity> entities : lists(game.level)) {
            for (int i = 0; i < entities.size; i++) {
                Entity entity = entities.get(i);
                if (!entity.isActive || kind(entity) != said.kind || Math.hypot(said.x - entity.x, said.y - entity.y) > SAME) continue;
                // The way out, as the game holds it, only with the orb in someone's pack.
                return wayOut(game, entity) && !orbInParty(game.player) ? null : entity;
            }
        }
        return null;
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type == Link.READY) {
            if (body.remaining() < 9) return true;
            Waiting said = of(from);
            said.kind = body.get();
            said.x = body.getFloat();
            said.y = body.getFloat();
            // A game on 0.3.3 or before says nothing of the orb.
            boolean saysOrb = body.remaining() > 0;
            byte orb = saysOrb ? body.get() : 0;
            boolean had = said.orb;
            said.orb = (orb & HAS_ORB) != 0;
            said.escape = (orb & ESCAPING) != 0;
            said.knowsDoor = (orb & KNOWS_DOOR) != 0;
            // Where the stairs up lead is the host's word only.
            if (!main.hosting() && from.isHost() && saysOrb) hostSaysWayOut = (orb & WAY_OUT_HERE) != 0;
            if (said.orb != had) Main.log(said.orb ? them(from) + " carries the orb" : them(from) + " no longer carries the orb");
            if (said.escape && game.player != null && !game.player.isHoldingOrb) escapeBegins(game, from);
            return true;
        }
        if (type == Link.AT) {
            // The host's game: a warp fired with this player where it is set off.
            if (main.hosting() || !from.isHost() || body.remaining() < 8 || main.downed.meDown() || toldToGo >= 0f) return true;
            float x = body.getFloat(), y = body.getFloat();
            for (Array<Entity> entities : lists(game.level)) {
                for (int i = 0; i < entities.size; i++) {
                    Entity entity = entities.get(i);
                    if (entity instanceof TriggeredWarp && entity.isActive && Math.hypot(x - entity.x, y - entity.y) <= SAME) {
                        firedHere.put((TriggeredWarp) entity, Boolean.TRUE);
                        if (mine != entity) ready(entity, "it fired, the host's game says");
                        return true;
                    }
                }
            }
            return true;
        }
        if (type == Link.GO) {
            if (main.hosting() || !from.isHost()) return true;   // the host's word only
            byte kind = body.remaining() > 0 ? body.get() : NONE;
            mine = null;
            waiting.clear();
            toldToGo = 0f;
            String what = kind == UP && wayOutHere(game) ? WAY_OUT : label(kind);
            main.tell((main.downed.anyDown() ? "Everyone standing is at the " : "Everyone is at the ") + what + ": the party goes");
            return true;
        }
        if (type == Link.RESEND) {
            if (main.hosting()) {
                Main.log(them(from) + "'s game left this level on its own; sending it again");
                main.resendLevel(from);
            }
            return true;
        }
        return false;
    }

    @Override
    void levelShared(Game game) {
        String test = StairsGate.tookTestChange();
        if (test != null && knownLevel != null && game.level != knownLevel) {
            Main.log("this game changed level by " + test + " (a test helper's, let through)");
        } else if (main.hosting() && knownLevel != null && game.level != knownLevel && goingThrough == null && game == knownGame) {
            // Every way the game has between levels is held by the rule or by StairsGate; one that was not, was
            // new to this mod: loud, so a log shows it.
            Main.log("WARNING: this game changed level without the party (not through the stairs rule), from " + knownLevel.levelName + " to "
                    + game.level.levelName + "; the other players are brought along");
        }
        knownGame = game;
        if (game.level != knownLevel) {
            mine = null;
            toldToGo = -1f;
            if (!main.hosting()) hostSaysWayOut = null;
            if (goingThrough != null) Main.log("the party went through the " + name(goingThrough) + " to " + game.level.levelName);
        }
        knownLevel = game.level;
        askedAgain = false;
        goingThrough = null;
        // Each game says again where it waits once it has the level; what was said before was of the last one.
        for (Waiting said : waiting.values()) said.kind = NONE;
        lastStatus = "";
        say();
        describe(game.level);
    }

    @Override
    void levelSentTo(Game game, Peer peer) {
        // Host: this player has just been given the level alone: they wait at nothing yet, and hear this game's
        // READY (with whether the stairs up are the way out) at once.
        Waiting said = waiting.get(peer);
        if (said != null) said.kind = NONE;
        theirHeld.remove(peer);
        say();
    }

    @Override
    void left(Peer peer) {
        // Gone: the party no longer waits for them (the next frame may take it through).
        Waiting said = waiting.remove(peer);
        TriggeredWarp held = theirHeld.remove(peer);
        if ((said != null && said.kind != NONE) || held != null) Main.log(peer + " left the session while at the stairs");
        if (goingWith == peer) goingWith = null;
    }

    @Override
    void stopped() {
        mine = null;
        waiting.clear();
        goingWith = null;
        hostSaysWayOut = null;
        saidOrb = -1;
        goingThrough = null;
        theirHeld.clear();
        firedHere.clear();
        knownLevel = null;
        knownGame = null;
        StairsGate.uninstall();
        askedAgain = false;
        saidKind = -1;
        lastStatus = "";
    }

    /**
     * StairsGate: the game is about to change level through these stairs (or this warp); null lets it, anything
     * else is why not. Only while other players are connected to this co-op game, and only for the stairs (or
     * warp) the host's game is taking the party through (go). A player who was near them waits there instead.
     */
    String refuse(Stairs stairs, TriggeredWarp warp) {
        Game game = Game.instance;
        if (game == null || game.player == null || game.level == null || !main.connected() || !main.session.isSessionGame(game)) return null;
        Entity through = stairs != null ? stairs : warp;
        if (through != null && through == goingThrough) return null;
        String what = through == null ? "nothing named" : "the " + name(through) + " at " + through.x + ", " + through.y;
        if (main.hosting() && goingThrough != null) return what + ", while the party goes through the " + name(goingThrough);
        Player player = game.player;
        if (through == null || !inLevel(game.level, through) || main.downed.meDown()) return what + (through != null && !inLevel(game.level, through) ? ", not in this level" : "");
        if (!near(player.x, player.y, through, player)) return what + ", " + Math.round(distance(player, through) * 10f) / 10f + " tiles from this player";
        if (wayOut(game, through) && !orbInParty(player)) {
            cannotLeave("the game went to take it on its own");
            return what + ", and no one carries the orb";
        }
        if (warp != null) setWaiting(warp);
        ready(through, "the game went to take it on its own; it waits for the party");
        return what + "; this player waits there instead";
    }

    /** Host: everyone standing is here. Takes the stairs (or warp) the game's own way. */
    private void go(Game game, Entity through) {
        byte kind = kind(through);
        goingThrough = through;
        goingClock = 0f;
        mine = null;
        Peer carrier = orbCarrier();
        waiting.clear();
        theirHeld.clear();
        goingWith = null;
        main.send(Link.GO, new byte[] {kind});
        main.tell((main.downed.anyDown() ? "Everyone standing is at the " : "Everyone is at the ") + name(through) + ": the party goes");
        // A level of floors' door: the game's change of level would go by the level's number, which is not the first's.
        boolean floorsDoor = isDoor(through) && Floors.on(game.level);
        if (through instanceof Stairs && wayOut(game, through) && (floorsDoor || !holdsOrb(game.player) && carrier != null)) {
            // The game's own check looks only in this player's pack; the orb is in another player's. What the
            // game does for a player carrying it out: the warp to the ending.
            Main.log("the party goes out of the " + (floorsDoor ? "level of floors" : "dungeon") + " with the orb, which "
                    + (holdsOrb(game.player) || carrier == null ? "this player" : them(carrier)) + " carries");
            GameApplication.ShowGameOverScreen(true);
        } else if (through instanceof Stairs) {
            // Game.changeLevel: the level change screen, or for the way out, the game's own checks.
            if (wayOut(game, through)) Main.log("the party goes out of the dungeon with the orb, which this player carries");
            ((Stairs) through).changeLevel(game.level);
        } else if (through instanceof TriggeredWarp) {
            through.skipTick = false;
            setWaiting((TriggeredWarp) through);
            ((TriggeredWarp) through).fire(null);
        }
    }

    /**
     * Warps do not tick (so do not notice a touch, and a fired one does not go) unless the party is going
     * through them. Walking into one, or a Use on it the game got anyway, puts the player at it.
     */
    private void holdWarps(Game game) {
        Player player = game.player;
        if (game.level != setOffLevel) {
            setOffLevel = game.level;
            setOffBy.clear();
            firedHere.clear();
            theirHeld.clear();
        }
        for (Array<Entity> entities : lists(game.level)) {
            for (int i = 0; i < entities.size; i++) {
                Entity entity = entities.get(i);
                if (entity instanceof TriggeredWarp && entity.isActive) holdWarp((TriggeredWarp) entity, player);
                else if (entity instanceof Stairs && entity.isActive && entity.id != null && !entity.id.isEmpty()) holdOpeners((Stairs) entity, player);
            }
        }
    }

    /**
     * Stairs that a trigger sets off (the camp's stairs down open by the button beside them, a ButtonDecal: the
     * trigger names their id and Stairs.onTrigger changes level at once). Such a trigger does not tick (so a touch
     * or a press of it does nothing) unless the party is going down those stairs; one that was set off anyway goes
     * back to waiting, and the player near it or the stairs is at the stairs, as a Use on them does.
     */
    private void holdOpeners(Stairs stairs, Player player) {
        if (Dev.has("noopeners")) return;   // the test of what happens without it (with opens)
        // Held even while the party goes down these stairs: go() takes them itself, and a trigger let tick then
        // would take them a second time.
        for (Trigger opener : setOffBy(stairs)) {
            if (!opener.isActive || opener.getTriggerStatus() == Trigger.TriggerStatus.DESTROYED) continue;
            opener.skipTick = true;
            boolean setOff = opener.getTriggerStatus() == Trigger.TriggerStatus.TRIGGERED;
            if (setOff) {
                setWaiting(opener);
                if (opener != heldOpener) Main.log("held back the " + opener.getClass().getSimpleName() + " that opens the " + name(stairs) + ", which had been set off");
                heldOpener = opener;
            }
            if (main.downed.meDown() || mine == stairs || toldToGo >= 0f || stairs == goingThrough) continue;
            if (setOff) {
                if (near(player.x, player.y, stairs, player)) ready(stairs, "set off the " + opener.getClass().getSimpleName() + " that opens them");
            } else if (touching(player.x, player.y, player, opener)) {
                ready(stairs, "walked into the " + opener.getClass().getSimpleName() + " that opens them");
            }
        }
    }

    /** For the test helper: the triggers of the level in hand that open these stairs (none for stairs without an id). */
    Trigger[] openers(Stairs stairs) {
        Game game = Game.instance;
        if (stairs == null || stairs.id == null || stairs.id.isEmpty() || game == null || game.level != setOffLevel) return new Trigger[0];
        return setOffBy(stairs);
    }

    /** The stairs this trigger opens (it is among those that set them off), or null. Fixtures leaves a Use on it to this. */
    Stairs opens(Entity entity) {
        if (Dev.has("noopeners")) return null;   // the test of what happens without it
        Game game = Game.instance;
        if (!(entity instanceof Trigger) || entity instanceof TriggeredWarp || game == null || game.level == null || game.level != setOffLevel) return null;
        for (Array<Entity> entities : lists(game.level)) {
            for (int i = 0; i < entities.size; i++) {
                Entity at = entities.get(i);
                if (!(at instanceof Stairs) || !at.isActive || at.id == null || at.id.isEmpty()) continue;
                for (Trigger opener : setOffBy(at)) if (opener == entity) return (Stairs) at;
            }
        }
        return null;
    }

    private void holdWarp(TriggeredWarp warp, Player player) {
        if (warp == goingThrough) return;
        warp.skipTick = true;
        if (main.downed.meDown()) return;
        boolean fired = warp.getTriggerStatus() == Trigger.TriggerStatus.TRIGGERED;
        if (fired) {
            setWaiting(warp);
            if (warp != heldBack) Main.log("held back the " + name(warp) + ", which had fired");
            heldBack = warp;
            firedHere.put(warp, Boolean.TRUE);
        }
        boolean hasFired = firedHere.containsKey(warp);
        // Another player, who is where a warp that has fired is set off (the host's game is the one that knows).
        if (hasFired && main.hosting()) {
            for (Peer peer : main.peers()) {
                if (!peer.here() || theirHeld.get(peer) == warp || main.downed.down(peer) || !near(peer.x(), peer.y(), warp, player)) continue;
                theirHeld.put(peer, warp);
                Main.log(them(peer) + " is at the " + name(warp) + " (it fired, and they stand where it is set off)");
                main.sendTo(peer, Link.AT, ByteBuffer.allocate(8).putFloat(warp.x).putFloat(warp.y).array());
            }
        }
        if (mine == warp || toldToGo >= 0f) return;
        if (touching(player.x, player.y, player, warp)) ready(warp, "walked into it");
        else if (hasFired && near(player.x, player.y, warp, player)) ready(warp, fired ? "it fired" : "it has fired");
    }

    /** Whether a player at x, y stands in a trigger that a touch sets off. */
    private static boolean touching(float x, float y, Player player, Trigger trigger) {
        return trigger.triggerType != Trigger.TriggerType.USE && Math.abs(x - trigger.x) < trigger.collision.x + player.collision.x
                && Math.abs(y - trigger.y) < trigger.collision.y + player.collision.y && Math.abs(player.z - trigger.z) < 1f;
    }

    /** At the stairs or warp: within reach of them, or within reach of or in a trigger that sets them off. */
    private boolean near(float x, float y, Entity at, Player player) {
        if (Math.hypot(x - at.x, y - at.y) <= (isDoor(at) ? DOOR_REACH : REACH)) return true;
        if (!(at instanceof TriggeredWarp) && !(at instanceof Stairs)) return false;
        for (Trigger trigger : setOffBy(at)) {
            if (trigger.isActive && (Math.hypot(x - trigger.x, y - trigger.y) <= REACH || touching(x, y, player, trigger))) return true;
        }
        return false;
    }

    /** The level's triggers that set the warp (or stairs) off: those naming it, and (three deep at most) those naming them. */
    private Trigger[] setOffBy(Entity warp) {
        Trigger[] known = setOffBy.get(warp);
        if (known != null) return known;
        java.util.ArrayList<Trigger> found = new java.util.ArrayList<Trigger>();
        java.util.ArrayList<String> names = new java.util.ArrayList<String>();
        if (warp.id != null && !warp.id.isEmpty()) names.add(warp.id);
        for (int depth = 0; depth < 3 && !names.isEmpty(); depth++) {
            java.util.ArrayList<String> next = new java.util.ArrayList<String>();
            for (Array<Entity> entities : lists(setOffLevel)) {
                for (int i = 0; i < entities.size; i++) {
                    Entity entity = entities.get(i);
                    if (!(entity instanceof Trigger) || entity instanceof TriggeredWarp || found.contains(entity)) continue;
                    Trigger trigger = (Trigger) entity;
                    if (trigger.triggersId == null || trigger.triggersId.isEmpty()) continue;
                    for (String target : trigger.triggersId.split(",")) {
                        if (!names.contains(target.trim())) continue;
                        found.add(trigger);
                        if (trigger.id != null && !trigger.id.isEmpty()) next.add(trigger.id);
                        break;
                    }
                }
            }
            names = next;
        }
        known = found.toArray(new Trigger[0]);
        setOffBy.put(warp, known);
        if (known.length > 0) {
            StringBuilder said = new StringBuilder();
            for (Trigger trigger : known) said.append(said.length() == 0 ? "" : "; ").append(trigger.getClass().getSimpleName()).append(" (").append(trigger.triggerType).append(") at ").append(trigger.x).append(", ").append(trigger.y);
            Main.log("the " + name(warp) + " is set off by " + said);
        }
        return known;
    }

    /** A Use press on stairs (or a warp) is taken from the game's input; the player is at them instead. */
    private void catchUse(Game game) {
        Player player = game.player;
        if (main.downed.meDown() || !Use.pressed(game)) return;
        Entity centered = Use.picked(game);
        boolean stairs = centered instanceof Stairs && distance(player, centered) <= USE_REACH;
        boolean warp = centered instanceof TriggeredWarp && centered.isActive;
        // A trigger that opens stairs (the camp's button beside its stairs down) is those stairs.
        Stairs opened = stairs || warp ? null : opens(centered);
        if (opened != null) {
            Use.consume(game);
            lastCaught = opened;
            Main.log("Use on the " + centered.getClass().getSimpleName() + " that opens the " + name(opened) + ": it is those stairs");
            if (wayOut(game, opened) && !orbInParty(player)) {
                cannotLeave("Use on it, and no one carries the orb");
                return;
            }
            ready(opened, "Use on the " + centered.getClass().getSimpleName() + " that opens them");
            return;
        }
        if (centered == null && (centered = doorUsed(game)) != null) stairs = true;
        if (!stairs && !warp) return;
        Use.consume(game);
        lastCaught = centered;
        if (stairs && wayOut(game, centered) && !orbInParty(player)) {
            cannotLeave("Use on it, and no one carries the orb");
            return;
        }
        ready(centered, "Use");
    }

    // The door out of the dungeon (an ExitTile in the level's tiles)

    private static Level exitsOf;
    private static final Array<Entity> exits = new Array<Entity>();

    /** The level's doors out, each as stairs up in the middle of its tile. These are never put in the level. */
    private static Array<Entity> exits(Level level) {
        if (level == exitsOf) return exits;
        exits.clear();
        exitsOf = level;
        if (level.tiles == null || Dev.has("nodoor")) return exits;   // nodoor: the test of what happens without it
        for (int i = 0; i < level.tiles.length; i++) {
            if (!(level.tiles[i] instanceof ExitTile)) continue;
            Stairs door = new Stairs(Stairs.StairDirection.up);
            door.x = i % level.width + 0.5f;
            door.y = i / level.width + 0.5f;
            exits.add(door);
        }
        return exits;
    }

    private static boolean isDoor(Entity at) {
        return exits.contains(at, true);
    }

    /** The door out a Use now would reach, as the game looks for it (Player.Use) when nothing else is in the way. */
    private static Entity doorUsed(Game game) {
        if (exits(game.level).size == 0 || Game.camera == null) return null;
        for (int i = 1; i < 10; i++) {
            float step = i / 6f * 0.95f;
            int x = (int) Math.floor(game.player.x + Game.camera.direction.x * step), y = (int) Math.floor(game.player.y + Game.camera.direction.z * step);
            com.interrupt.dungeoneer.tiles.Tile tile = game.level.getTile(x, y);
            if (tile == null || !tile.blockMotion) continue;
            for (int at = 0; at < exits.size; at++) {
                Entity door = exits.get(at);
                if ((int) door.x == x && (int) door.y == y) return door;
            }
            return null;
        }
        return null;
    }

    // The way out and the orb

    private static final String WAY_OUT = "way out";

    /** Whether this is the way out of the dungeon, as Game.changeLevel has it: the stairs up from the first dungeon level. */
    static boolean wayOut(Game game, Entity at) {
        return at instanceof Stairs && ((Stairs) at).direction == Stairs.StairDirection.up && wayOutHere(game);
    }

    /**
     * Whether the stairs up in this level are the way out: in the first dungeon level, for a player who did not
     * come down by a warp they would go back through (Game.changeLevel). The host's player's say, in both games.
     */
    static boolean wayOutHere(Game game) {
        if (game == null || game.player == null) return false;
        Boolean host = hostSaysWayOut;
        if (host != null) return host;   // only ever set in the joiner's game
        // A Custom Game level of floors stands for the dungeon's first level: its door leads out.
        if (game.player.getCurrentTravelKey() == null && Floors.on(game.level)) return true;
        return game.player.levelNum == 1 && game.player.getCurrentTravelKey() == null;
    }

    /** Whether the orb is in this player's pack, as the game's own check for the way out looks for it. */
    static boolean holdsOrb(Player player) {
        if (player == null || player.inventory == null) return false;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item instanceof QuestItem) return true;
        }
        return false;
    }

    /**
     * This player has run out of time: the orb, if they carry it, is put down where they fell, so another player can
     * take it on. (A player who is only knocked down keeps it: they may yet be revived.)
     */
    void putDownOrb(Game game) {
        Player player = game.player;
        for (int i = player.inventory.size - 1; i >= 0; i--) {
            Item item = player.inventory.get(i);
            if (!(item instanceof QuestItem)) continue;
            player.dropItem(item, game.level, 0f);
            Main.log("orb: put down where this player fell, at " + item.x + ", " + item.y);
            main.tell("You dropped the orb where you fell");
        }
    }

    /**
     * Host: a player is gone, and their character is kept as it last was. The orb can't go with them, or the others could
     * not win the run: it is taken out of what is kept, and lies where they stood (by this player, when they were in
     * another level). carried is what their game last said of their pack, which is newer than the character kept.
     */
    void orbStays(Game game, Peer gone, boolean carried, boolean there, float x, float y, float z) {
        if (game == null || game.gameOver || game.level == null || game.player == null || game.getSaveSlot() != CoopSave.RUN_SLOT) return;
        QuestItem orb = null;
        try {
            Player kept = gone.id == null ? null : Characters.read(CoopSave.character(gone.id));
            if (kept != null && holdsOrb(kept)) {
                for (int i = kept.inventory.size - 1; i >= 0; i--) {
                    if (!(kept.inventory.get(i) instanceof QuestItem)) continue;
                    orb = (QuestItem) kept.inventory.get(i);
                    kept.removeFromInventory(orb);
                }
                byte[] without = Characters.write(kept, false);
                if (without != null && CoopSave.storeCharacter(gone.id, without)) Main.log("orb: taken out of the character kept for " + gone);
            }
        } catch (RuntimeException unreadable) {
            Main.log("orb: the character kept for " + gone + " could not be read: " + unreadable);
        }
        if (orb == null && !carried) return;
        // Somebody has it, or it lies in the level already (put down just before they went).
        if (orbInParty(game.player) || orbLies(game.level)) return;
        if (orb == null) orb = new QuestItem(x, y);
        orb.x = there ? x : game.player.x;
        orb.y = there ? y : game.player.y;
        orb.z = (there ? z : game.player.z) + 0.1f;
        orb.xa = orb.ya = orb.za = 0f;
        orb.isActive = true;
        orb.isDynamic = true;
        orb.ignorePlayerCollision = true;
        game.level.SpawnEntity(orb);
        Main.log("orb: left where " + gone + (there ? " stood" : " was last known, by this player") + ", at " + orb.x + ", " + orb.y);
        main.tell(gone.name() + " left: the orb lies where they " + (there ? "stood" : "were last seen"));
    }

    private static boolean orbLies(Level level) {
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (Entity entity : list) if (entity instanceof QuestItem && entity.isActive) return true;
        }
        return false;
    }

    /** Whether the orb is in anyone's pack. */
    boolean orbInParty(Player player) {
        return holdsOrb(player) || (main.connected() && orbCarrier() != null);
    }

    /** Another player whose game says the orb is in their pack, or null. */
    private Peer orbCarrier() {
        for (Peer peer : main.peers()) {
            if (carriesOrb(peer)) return peer;
        }
        return null;
    }

    /** What this game says of the orb with its READY (and the host's, whether the stairs up here are the way out). */
    private byte orb(Player player) {
        if (player == null) return KNOWS_DOOR;
        boolean wayOutHere = main.hosting() && wayOutHere(Game.instance);
        return (byte) ((holdsOrb(player) ? HAS_ORB : 0) | (player.isHoldingOrb ? ESCAPING : 0) | (wayOutHere ? WAY_OUT_HERE : 0) | KNOWS_DOOR);
    }

    /** The game's own message for a player at the way out without the orb. */
    private void cannotLeave(String how) {
        Main.log("the way out stays shut (" + how + ")");
        Game.ShowMessage(StringManager.get("game.Game.cannotLeaveText"), 4f, 1f);
        showClock = 0f;
    }

    /**
     * Another player picked up the orb: the escape begins in this game too, as the orb's pickup begins it in
     * theirs (QuestItem.doQuestThing: the flag, kept for good, and the action music).
     */
    private void escapeBegins(Game game, Peer who) {
        game.player.isHoldingOrb = true;
        Level level = game.level;
        if (level != null) Audio.playMusic(level.actionMusic, level.loopMusic);
        main.tell((main.peers().size() > 1 ? who.name() : "The other player") + " has the orb: get out of the dungeon together");
        Main.log("the escape begins in this game too: " + them(who) + " picked up the orb");
        say();
    }

    /** A fired warp goes back to waiting, so it does not go when it next ticks. */
    private void setWaiting(Trigger warp) {
        try {
            if (triggerStatus == null) {
                triggerStatus = Trigger.class.getDeclaredField("triggerStatus");
                triggerStatus.setAccessible(true);
            }
            triggerStatus.set(warp, Trigger.TriggerStatus.WAITING);
        } catch (Throwable problem) {
            Main.log("could not hold a warp back: " + problem);
        }
    }

    /** Whether this player is at these stairs (or warp), as their game says (or, for a fired warp, the host's game). */
    private boolean same(Entity at, Peer peer) {
        if (theirHeld.get(peer) == at) return true;
        Waiting said = waiting.get(peer);
        // A game before 0.5.3 never says it waits at the door: beside it is at it.
        if (isDoor(at) && said != null && !said.knowsDoor) return peer.here() && Math.hypot(peer.x() - at.x, peer.y() - at.y) <= DOOR_REACH;
        return said != null && said.kind != NONE && said.kind == kind(at) && Math.hypot(said.x - at.x, said.y - at.y) <= SAME;
    }

    private void say() {
        sayClock = 0f;
        saidKind = kind(mine);
        saidOrb = orb(Game.instance == null ? null : Game.instance.player);
        ByteBuffer body = ByteBuffer.allocate(10);
        body.put(saidKind).putFloat(mine == null ? 0f : mine.x).putFloat(mine == null ? 0f : mine.y).put(saidOrb);
        main.send(Link.READY, body.array());
    }

    /**
     * Tells this player who the party is waiting for, and on a second line what to do: a player who has never read
     * the rules learns it from these (a waiting player, that the party goes only together; the others, where to
     * go and which key to press).
     */
    private void status(Downed downed) {
        String text = "", hint = "";
        List<Peer> peers = main.peers();
        if (mine != null) {
            List<Peer> arriving = new ArrayList<Peer>(), knocked = new ArrayList<Peer>(), notThere = new ArrayList<Peer>();
            boolean anyOut = false;
            for (Peer peer : peers) {
                if (downed.out(peer)) anyOut = true;
                else if (!peer.here()) arriving.add(peer);
                else if (downed.knocked(peer)) knocked.add(peer);
                else if (!same(mine, peer)) notThere.add(peer);
            }
            String together = "The party " + verb(mine) + " only when everyone is here";
            if (!arriving.isEmpty()) {
                text = "Waiting at the " + name(mine) + " for " + names(arriving) + " to arrive";
                hint = together;
            } else if (!knocked.isEmpty()) {
                text = "The stairs stay shut while " + names(knocked) + (knocked.size() > 1 ? " are" : " is") + " down: revive them first";
            } else if (!notThere.isEmpty()) {
                text = "Waiting at the " + name(mine) + " for " + names(notThere);
                hint = together;
            } else if (anyOut) {
                text = "Everyone standing is at the " + name(mine);
            } else {
                text = "Everyone is at the " + name(mine);
            }
        } else if (!downed.meDown()) {
            List<Peer> there = new ArrayList<Peer>();
            byte kind = NONE;
            for (Peer peer : peers) {
                byte theirs = kind(peer) != NONE ? kind(peer) : theirHeld.containsKey(peer) ? WARP : NONE;
                if (theirs == NONE || !peer.here() || downed.down(peer)) continue;
                there.add(peer);
                if (kind == NONE) kind = theirs;
            }
            if (!there.isEmpty()) {
                text = (peers.size() > 1 ? names(there) : "The other player") + (there.size() > 1 ? " are" : " is") + " waiting at the " + label(kind);
                String verb = kind == UP && wayOutHere(Game.instance) ? "leaves" : verb(kind);
                hint = "Go there and press " + useKey() + ": the party " + verb + " together";
            }
        }
        showClock += Gdx.graphics.getDeltaTime();
        if (!text.equals(lastStatus)) {
            lastStatus = text;
            if (!text.isEmpty()) Main.log(text + (hint.isEmpty() ? "" : " (on screen also: " + hint + ")"));
            showClock = SHOW_EVERY;
        }
        // Downed's line (time left, a revive) is the one on screen while it has one.
        if (!text.isEmpty() && showClock >= SHOW_EVERY && !downed.showing()) {
            showClock = 0f;
            Game.ShowMessage(hint.isEmpty() ? text : text + "\n" + hint, SHOW_EVERY + 0.5f);
        }
    }

    /** What the party does through these stairs (or warp): "goes down", "leaves", ... */
    private static String verb(Entity at) {
        return wayOut(Game.instance, at) ? "leaves" : verb(kind(at));
    }

    private static String verb(byte kind) {
        return kind == DOWN ? "goes down" : kind == UP ? "goes up" : "goes through";
    }

    /** The name of the key the game uses for Use, as the game shows it ("E"); "Use" with a gamepad or none. */
    private static String useKey() {
        Game game = Game.instance;
        if (game != null && game.input != null && game.input.usingGamepad) return "Use";
        Integer key = Actions.keyBindings.get(Actions.Action.USE);
        String name = key == null ? null : ReadableKeys.keyNames.get(key);
        return name == null || name.isEmpty() || name.startsWith("input.") ? "Use" : name;
    }

    /** Players' names in a row: "Ben", "Ben and Cy", "Ben, Cy and Di". */
    static String nameList(List<Peer> who) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < who.size(); i++) {
            if (i > 0) out.append(i == who.size() - 1 ? " and " : ", ");
            out.append(who.get(i).name());
        }
        return out.toString();
    }

    /** Who, for a line on screen: "the other player" when there is only one other player, else their names. */
    private String names(List<Peer> who) {
        return main.peers().size() > 1 ? nameList(who) : "the other player";
    }

    /** For the log: "the other player" with two players, else who ("player 2 (Ben)"). */
    private String them(Peer peer) {
        return main.peers().size() > 1 ? String.valueOf(peer) : "the other player";
    }

    /** For the log: the ways out of a level the rule knows about. */
    private void describe(Level level) {
        StringBuilder out = new StringBuilder();
        for (Array<Entity> entities : lists(level)) for (Entity entity : entities) {
            // The joiner's game learns whether the stairs up are the way out from the host's next READY.
            if (entity instanceof Stairs) {
                out.append("; ").append(main.hosting() ? name(entity) : label(kind(entity))).append(" at ").append(entity.x).append(", ").append(entity.y);
                // Stairs a trigger sets off (Stairs.onTrigger changes level at once): StairsGate holds those.
                String setOff = setOffNames(level, entity.id);
                if (entity.id != null && !entity.id.isEmpty()) out.append(" (id ").append(entity.id).append(setOff.isEmpty() ? "" : ", set off by " + setOff).append(')');
            }
            if (entity instanceof TriggeredWarp) {
                TriggeredWarp warp = (TriggeredWarp) entity;
                out.append("; warp to ").append(warp.levelName).append(" (").append(warp.triggerType).append(warp.isExit ? ", a way back" : "").append(") at ").append(warp.x).append(", ").append(warp.y);
            }
        }
        Main.log("ways out of " + level.levelName + (out.length() == 0 ? ": none found" : out.toString()));
    }

    /** For the log: the triggers of the level that name this id (none for an empty id). */
    private static String setOffNames(Level level, String id) {
        if (id == null || id.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        // By index: describe() is iterating these same lists (a libGDX Array's iterator cannot be nested).
        for (Array<Entity> entities : lists(level)) for (int i = 0; i < entities.size; i++) {
            Entity entity = entities.get(i);
            if (!(entity instanceof Trigger)) continue;
            Trigger trigger = (Trigger) entity;
            if (trigger.triggersId == null) continue;
            for (String target : trigger.triggersId.split(",")) {
                if (!target.trim().equals(id)) continue;
                out.append(out.length() == 0 ? "" : ", ").append(trigger.getClass().getSimpleName()).append(" (").append(trigger.triggerType).append(") at ").append(trigger.x).append(", ").append(trigger.y);
                break;
            }
        }
        return out.toString();
    }

    private static boolean inLevel(Level level, Entity entity) {
        for (Array<Entity> entities : lists(level)) {
            if (entities.contains(entity, true)) return true;
        }
        return false;
    }

    /** The level's three lists of entities (stairs are usually among the static ones), and its doors out. */
    @SuppressWarnings("unchecked")
    private static Array<Entity>[] lists(Level level) {
        Array<Entity> none = new Array<Entity>(0);
        return new Array[] {
            level.entities == null ? none : level.entities,
            level.static_entities == null ? none : level.static_entities,
            level.non_collidable_entities == null ? none : level.non_collidable_entities,
            exits(level),
        };
    }

    private static float distance(Entity a, Entity b) {
        return (float) Math.hypot(a.x - b.x, a.y - b.y);
    }

    static byte kind(Entity at) {
        if (at instanceof Stairs) return ((Stairs) at).direction == Stairs.StairDirection.up ? UP : DOWN;
        if (at instanceof TriggeredWarp) return WARP;
        return NONE;
    }

    private static String label(byte kind) {
        return kind == DOWN ? "stairs down" : kind == UP ? "stairs up" : kind == WARP ? "way through" : "stairs";
    }

    static String name(Entity at) {
        if (at instanceof TriggeredWarp) return "way to " + ((TriggeredWarp) at).levelName;
        if (wayOut(Game.instance, at)) return WAY_OUT;
        return label(kind(at));
    }
}
