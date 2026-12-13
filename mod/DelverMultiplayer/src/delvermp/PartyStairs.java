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
import com.interrupt.managers.StringManager;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;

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
 */
final class PartyStairs extends Feature {
    /** How far from the stairs a player may stand and still be at them, in tiles. */
    static final float REACH = 1.5f;
    /** The game's own reach for using stairs (Stairs.use). */
    private static final float USE_REACH = 1.1f;
    /** Two reports of the stairs are the same stairs when this near, in tiles. */
    private static final float SAME = 0.75f;
    private static final float SAY_EVERY = 1f, SHOW_EVERY = 2f, GO_TIMEOUT = 3f;
    static final byte NONE = 0, DOWN = 1, UP = 2, WARP = 3;

    /** What this player is at, waiting for the party; null when not waiting. */
    private Entity mine;
    /** What the other player is at, as their game last said. */
    private byte theirKind;
    private float theirX, theirY;

    /** Host: the party is going through this, since "goingClock" seconds. */
    private Entity goingThrough;
    private float goingClock;

    /** The level this game was last given or sent; a change that is not one is the game going alone. */
    private Level knownLevel;
    private boolean askedAgain;

    private float sayClock, showClock;
    private byte saidKind = -1;
    private String lastStatus = "";
    private Field triggerStatus;
    /** For the test helper: the last stairs (or warp) a Use press was caught on. */
    Entity lastCaught;
    /** The last warp that fired and was held back, so the log says it once. */
    private TriggeredWarp heldBack;
    /** For each warp of the level in hand, the triggers that set it off (straight, or through other triggers). */
    private final java.util.IdentityHashMap<TriggeredWarp, Trigger[]> setOffBy = new java.util.IdentityHashMap<TriggeredWarp, Trigger[]>();
    private Level setOffLevel;
    /** The warps that have fired (and were held back) in the level in hand. */
    private final java.util.IdentityHashMap<TriggeredWarp, Boolean> firedHere = new java.util.IdentityHashMap<TriggeredWarp, Boolean>();
    /** Host: the warp the other player is at by this game's reckoning (it fired, and they stand where it is set off). */
    private TriggeredWarp theirHeld;
    private boolean togetherNow;
    /** Joiner: seconds since the host said the party goes (nobody is "at" anything until the level changes); under 0 when not. */
    private float toldToGo = -1f;
    /** What the other player's game last said of the orb: in their pack, and whether the escape has begun there. */
    private boolean theirOrb, theirEscape;
    private byte saidOrb = -1;
    static final byte HAS_ORB = 1, ESCAPING = 2, WAY_OUT_HERE = 4;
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

    @Deprecated   // stand-in until the feature is converted: kind(peer)
    byte theirKind() {
        return theirKind;
    }

    /**
     * Per player (protocol 5): what that player is waiting at (NONE, DOWN, UP, WARP), as their game last said.
     * Until this feature is converted only the first other player (main.firstPeer()) is heard; every other reads NONE.
     */
    byte kind(Peer peer) {
        return peer != null && peer == main.firstPeer() ? theirKind : NONE;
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

        togetherNow = together;
        if (toldToGo >= 0f && (toldToGo += Gdx.graphics.getDeltaTime()) > GO_TIMEOUT) toldToGo = -1f;
        if (theirHeld != null && (!host || !together || main.downed.otherDown() || !theirHeld.isActive || !inLevel(level, theirHeld)
                || !near(main.otherX(), main.otherY(), theirHeld, player))) {
            Main.log("the other player left the " + name(theirHeld));
            theirHeld = null;
        }
        holdWarps(game);
        catchUse(game);

        if (mine != null && (main.downed.meDown() || !mine.isActive || !inLevel(level, mine) || !near(player.x, player.y, mine, player))) {
            Main.log("left the " + name(mine) + (main.downed.meDown() ? " (down)" : ""));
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
        if (host && goingThrough == null && together && !downed.anyKnocked() && !(downed.meOut() && downed.otherOut())) {
            if (mine != null && (same(mine) || downed.otherOut())) {
                go(game, mine);
                return;
            }
            Entity theirs = !downed.meOut() ? null : theirHeld != null ? theirHeld : theirs(game);
            if (theirs != null) {
                Main.log("this player is out and the other player is at the " + name(theirs) + ": the party goes, and this player with it");
                downed.goWithParty(game);
                go(game, theirs);
                return;
            }
        }
        status(together, downed);
    }

    /**
     * Host, out: the stairs (or warp) the other player is at, if going through them takes the party somewhere
     * (the way out only with the orb in someone's pack).
     */
    private Entity theirs(Game game) {
        if (theirKind == NONE) return null;
        for (Array<Entity> entities : lists(game.level)) {
            for (int i = 0; i < entities.size; i++) {
                Entity entity = entities.get(i);
                if (!entity.isActive || kind(entity) != theirKind || Math.hypot(theirX - entity.x, theirY - entity.y) > SAME) continue;
                // The way out, as the game holds it, only with the orb in someone's pack.
                return wayOut(game, entity) && !orbInParty(game.player) ? null : entity;
            }
        }
        return null;
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type == Link.READY) {
            if (body.remaining() < 9) return true;
            theirKind = body.get();
            theirX = body.getFloat();
            theirY = body.getFloat();
            // A game on 0.3.3 or before says nothing of the orb.
            byte orb = body.remaining() > 0 ? body.get() : 0;
            boolean had = theirOrb;
            theirOrb = (orb & HAS_ORB) != 0;
            theirEscape = (orb & ESCAPING) != 0;
            if (!main.hosting() && body.position() > 9) hostSaysWayOut = (orb & WAY_OUT_HERE) != 0;
            if (theirOrb != had) Main.log(theirOrb ? "the other player carries the orb" : "the other player no longer carries the orb");
            if (theirEscape && game.player != null && !game.player.isHoldingOrb) escapeBegins(game);
            return true;
        }
        if (type == Link.AT) {
            // The host's game: a warp fired with this player where it is set off.
            if (main.hosting() || body.remaining() < 8 || main.downed.meDown() || toldToGo >= 0f) return true;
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
            byte kind = body.remaining() > 0 ? body.get() : NONE;
            mine = null;
            theirKind = NONE;
            toldToGo = 0f;
            String what = kind == UP && wayOutHere(game) ? WAY_OUT : label(kind);
            main.tell((main.downed.anyDown() ? "Everyone standing is at the " : "Everyone is at the ") + what + ": the party goes");
            return true;
        }
        if (type == Link.RESEND) {
            if (main.hosting()) {
                Main.log("the other player's game left this level on its own; sending it again");
                main.resendLevel();
            }
            return true;
        }
        return false;
    }

    @Override
    void levelShared(Game game) {
        if (main.hosting() && knownLevel != null && game.level != knownLevel && goingThrough == null) {
            Main.log("this game changed level without the party (not through the stairs rule)");
        }
        if (game.level != knownLevel) {
            mine = null;
            toldToGo = -1f;
            if (!main.hosting()) hostSaysWayOut = null;
            if (goingThrough != null) Main.log("the party went through the " + name(goingThrough) + " to " + game.level.levelName);
        }
        knownLevel = game.level;
        askedAgain = false;
        goingThrough = null;
        theirKind = NONE;
        lastStatus = "";
        say();
        describe(game.level);
    }

    @Override
    void stopped() {
        mine = null;
        theirKind = NONE;
        theirOrb = false;
        theirEscape = false;
        hostSaysWayOut = null;
        saidOrb = -1;
        goingThrough = null;
        theirHeld = null;
        firedHere.clear();
        knownLevel = null;
        askedAgain = false;
        saidKind = -1;
        lastStatus = "";
    }

    /** Host: everyone standing is here. Takes the stairs (or warp) the game's own way. */
    private void go(Game game, Entity through) {
        byte kind = kind(through);
        goingThrough = through;
        goingClock = 0f;
        mine = null;
        theirKind = NONE;
        theirHeld = null;
        main.send(Link.GO, new byte[] {kind});
        main.tell((main.downed.anyDown() ? "Everyone standing is at the " : "Everyone is at the ") + name(through) + ": the party goes");
        if (through instanceof Stairs && wayOut(game, through) && !holdsOrb(game.player) && theirOrb) {
            // The game's own check looks only in this player's pack; the orb is in the other player's. What the
            // game does for a player carrying it out: the warp to the ending.
            Main.log("the party goes out of the dungeon with the orb, which the other player carries");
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
            theirHeld = null;
        }
        for (Array<Entity> entities : lists(game.level)) {
            for (int i = 0; i < entities.size; i++) {
                Entity entity = entities.get(i);
                if (entity instanceof TriggeredWarp && entity.isActive) holdWarp((TriggeredWarp) entity, player);
            }
        }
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
        // The other player, who is where a warp that has fired is set off (the host's game is the one that knows).
        if (hasFired && main.hosting() && togetherNow && theirHeld != warp && !main.downed.otherDown()
                && near(main.otherX(), main.otherY(), warp, player)) {
            theirHeld = warp;
            Main.log("the other player is at the " + name(warp) + " (it fired, and they stand where it is set off)");
            main.send(Link.AT, ByteBuffer.allocate(8).putFloat(warp.x).putFloat(warp.y).array());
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

    /** At the stairs or warp: within reach of them, or for a warp, within reach of or in a trigger that sets it off. */
    private boolean near(float x, float y, Entity at, Player player) {
        if (Math.hypot(x - at.x, y - at.y) <= REACH) return true;
        if (!(at instanceof TriggeredWarp)) return false;
        for (Trigger trigger : setOffBy((TriggeredWarp) at)) {
            if (trigger.isActive && (Math.hypot(x - trigger.x, y - trigger.y) <= REACH || touching(x, y, player, trigger))) return true;
        }
        return false;
    }

    /** The level's triggers that set the warp off: those naming it, and (three deep at most) those naming them. */
    private Trigger[] setOffBy(TriggeredWarp warp) {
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
        if (!stairs && !warp) return;
        Use.consume(game);
        lastCaught = centered;
        if (stairs && wayOut(game, centered) && !orbInParty(player)) {
            cannotLeave("Use on it, and no one carries the orb");
            return;
        }
        ready(centered, "Use");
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

    /** Whether the orb is in either player's pack. */
    boolean orbInParty(Player player) {
        return holdsOrb(player) || (main.connected() && theirOrb);
    }

    /** What this game says of the orb with its READY (and the host's, whether the stairs up here are the way out). */
    private byte orb(Player player) {
        if (player == null) return 0;
        boolean wayOutHere = main.hosting() && wayOutHere(Game.instance);
        return (byte) ((holdsOrb(player) ? HAS_ORB : 0) | (player.isHoldingOrb ? ESCAPING : 0) | (wayOutHere ? WAY_OUT_HERE : 0));
    }

    /** The game's own message for a player at the way out without the orb. */
    private void cannotLeave(String how) {
        Main.log("the way out stays shut (" + how + ")");
        Game.ShowMessage(StringManager.get("game.Game.cannotLeaveText"), 4f, 1f);
        showClock = 0f;
    }

    /**
     * The other player picked up the orb: the escape begins in this game too, as the orb's pickup begins it in
     * theirs (QuestItem.doQuestThing: the flag, kept for good, and the action music).
     */
    private void escapeBegins(Game game) {
        game.player.isHoldingOrb = true;
        Level level = game.level;
        if (level != null) Audio.playMusic(level.actionMusic, level.loopMusic);
        main.tell("The other player has the orb: get out of the dungeon together");
        Main.log("the escape begins in this game too: the other player picked up the orb");
        say();
    }

    /** A fired warp goes back to waiting, so it does not go when it next ticks. */
    private void setWaiting(TriggeredWarp warp) {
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

    /** Whether the other player is at the same stairs (or warp) as this one. */
    private boolean same(Entity at) {
        return theirHeld == at || (theirKind == kind(at) && Math.hypot(theirX - at.x, theirY - at.y) <= SAME);
    }

    private void say() {
        sayClock = 0f;
        saidKind = kind(mine);
        saidOrb = orb(Game.instance == null ? null : Game.instance.player);
        ByteBuffer body = ByteBuffer.allocate(10);
        body.put(saidKind).putFloat(mine == null ? 0f : mine.x).putFloat(mine == null ? 0f : mine.y).put(saidOrb);
        main.send(Link.READY, body.array());
    }

    /** Tells this player who the party is waiting for. */
    private void status(boolean together, Downed downed) {
        String text = "";
        if (mine != null) {
            if (!together) text = "Waiting at the " + name(mine) + " for the other player to arrive";
            else if (downed.otherKnocked()) text = "The stairs stay shut while the other player is down: revive them first";
            else if (downed.otherOut()) text = "Everyone standing is at the " + name(mine);
            else if (same(mine)) text = "Everyone is at the " + name(mine);
            else text = "Waiting at the " + name(mine) + " for the other player";
        } else if (together && (theirKind != NONE || theirHeld != null) && !downed.meDown()) {
            text = downed.otherDown() ? "" : "The other player is waiting at the " + label(theirKind != NONE ? theirKind : WARP);
        }
        showClock += Gdx.graphics.getDeltaTime();
        if (!text.equals(lastStatus)) {
            lastStatus = text;
            if (!text.isEmpty()) Main.log(text);
            showClock = SHOW_EVERY;
        }
        // Downed's line (time left, a revive) is the one on screen while it has one.
        if (!text.isEmpty() && showClock >= SHOW_EVERY && !downed.showing()) {
            showClock = 0f;
            Game.ShowMessage(text, SHOW_EVERY + 0.5f);
        }
    }

    /** For the log: the ways out of a level the rule knows about. */
    private void describe(Level level) {
        StringBuilder out = new StringBuilder();
        for (Array<Entity> entities : lists(level)) for (Entity entity : entities) {
            // The joiner's game learns whether the stairs up are the way out from the host's next READY.
            if (entity instanceof Stairs) out.append("; ").append(main.hosting() ? name(entity) : label(kind(entity))).append(" at ").append(entity.x).append(", ").append(entity.y);
            if (entity instanceof TriggeredWarp) {
                TriggeredWarp warp = (TriggeredWarp) entity;
                out.append("; warp to ").append(warp.levelName).append(" (").append(warp.triggerType).append(warp.isExit ? ", a way back" : "").append(") at ").append(warp.x).append(", ").append(warp.y);
            }
        }
        Main.log("ways out of " + level.levelName + (out.length() == 0 ? ": none found" : out.toString()));
    }

    private static boolean inLevel(Level level, Entity entity) {
        for (Array<Entity> entities : lists(level)) {
            if (entities.contains(entity, true)) return true;
        }
        return false;
    }

    /** The level's three lists of entities (stairs are usually among the static ones). */
    @SuppressWarnings("unchecked")
    private static Array<Entity>[] lists(Level level) {
        Array<Entity> none = new Array<Entity>(0);
        return new Array[] {
            level.entities == null ? none : level.entities,
            level.static_entities == null ? none : level.static_entities,
            level.non_collidable_entities == null ? none : level.non_collidable_entities,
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
