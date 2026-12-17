package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.entities.items.QuestItem;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * Test behaviour for the stairs rule and knocked-down players, for games with nobody at the keyboard. Off
 * unless DELVERMP_TEST names one of these (times are seconds since this game first had another player in its
 * level, or with others=N, N other players):
 *
 *   stairs=T[:T...]    at each time, stand on the stairs down and press Use (the press goes through the
 *                      game's input, so the stairs rule has to catch it)
 *   upstairs=T[:T...]  the same with the stairs up
 *   warp=T[:T...]      the same with the level's warp (the game's other way between levels)
 *   padstairs=T[:T...] stand on the stairs down and press Use as a gamepad's button does (through the game's
 *                      GamepadManager, after this mod's frame, as the pad library may)
 *   sneak=T            stand on the stairs down and set them off as a trigger naming them does (Stairs.onTrigger,
 *                      which changes level at once, with no Use press): the backstop (StairsGate) has to hold it
 *   stepaway=T         step three tiles away from the stairs (or warp) this player waits at
 *   (Stairs a button opens, as the camp's stairs down: stairs= and padstairs= look at the button, and the press
 *   goes to it, as a player's does.) To see the faults these guard against, switch off a guard: nohold (the
 *   Use key's hold, Use), nopadhold (the gamepad's), noopeners (buttons that open stairs, PartyStairs), nogate
 *   (the level change screen's question, StairsGate). noopeners,nogate with stairs= at the camp is how 0.5.1
 *   behaved there: the host's press of the button takes the host's game down alone.
 *   portal=T           stand in the trigger that sets the level's warp off (the portal of the level a new
 *                      game begins in), with no Use press: walking into it is what the game asks for
 *   firewarp=T         fire the level's warp from where the player stands, as the game's own Use on it
 *                      would (the stairs rule has to hold it back)
 *   down=T[:T...]      at each time, set this player's health to zero
 *   downcount=N        when the clock starts, count N knock-downs already in this run (set directly)
 *   revive=T[@S][:T[@S]...]  at each time, stand on a knocked-down player and hold Use (the key, in the game's
 *                      input) until they are up (ten seconds at most): the player in slot S (0 the host, 1 and up
 *                      the joiners) if given, else the nearest knocked-down one, else the first other player
 *   tease=T[@S][:T...] at each time, stand on that player, hold Use for 1.2 seconds and let go
 *   crawl=T[:T...]     at each time, hold the move-forward key (in the game's input) for crawlfor=S seconds
 *                      (3 if not given), turned towards the first other player in the level
 *   others=N           start the clock only once N other players are in this game's level (default 1)
 *   deep               start the clock only in a dungeon level (a level named "Dungeon ..."), so the games of a
 *                      party whose host goes down with dungeon start their clocks together
 *   leave=T            leave the session at that time, as F11 does (Session.stopKey, called directly)
 *   wayout             host: in the first dungeon level, if it has no stairs up (some have none), put the game's
 *                      stairs up on a free tile near this player (Level.spawnStairs) and send the level again,
 *                      so the way out of the dungeon can be tried
 *   layorb=T           host: at that time, put the game's orb (a new QuestItem) on the floor a tile from this player
 *   takeorb=T          at that time, stand beside the orb and press Use on it (the game's own pickup, through
 *                      its input)
 *   pausemenu=T[:T...] at each time, open the game's pause menu (a new PauseOverlay, as Escape does) if no menu
 *                      is open, otherwise close the one on top
 *   endgame=T          at that time, in the game's ending level, stand at its TriggeredGameOver and use it as
 *                      the game's own Use on it does (Trigger.use, called directly: it is hidden, so not aimed at)
 *   nodoor             the way out that is a door in the wall is left to the game, as before 0.5.3 (PartyStairs)
 *   toending=T         host: at that time, leave as with the orb (the game's own call), which goes to the ending level
 *   talk=T             at that time, in the game's ending level, stand before the one to talk to, press Use as a
 *                      key, and go through what is said with presses of Use until it closes (what a player does)
 *   watchnext=T[:T]    at those times, press attack as its key does (an out player goes on to the next player to watch)
 *   watchclick=T[:T]   the same with the mouse's left button; watchpad=T[:T] with a gamepad's attack
 *   shake              while out, say every five seconds how unsteady the view is: how much the camera's speed
 *                      and turning change from one frame to the next, and how far the watched figure jumps in it
 *   coop               say every four seconds what the stairs rule and Downed think (on with any of the above),
 *                      and every second while anyone is down: who is down, the time left, where every player
 *                      and their stand-ins are, and, while out, where the view is and whom it follows
 *
 * The four-second line ends with "players:" and, for each other player by slot, their state (up, knocked down,
 * out) and what they wait at; the down report has the same for each.
 */
final class CoopTest extends Feature {
    private final float[] downStairs = times("stairs"), upStairs = times("upstairs"), warps = times("warp"), padStairs = times("padstairs");
    private final float sneakAt = time("sneak"), stepAwayAt = time("stepaway");
    private boolean sneakDone, stepAwayDone;
    private int padDone;
    /** The Use press on the stairs stood on goes in as a gamepad's (padstairs), not a key's. */
    private boolean byPad;
    private final float[] downs = times("down"), revives = times("revive"), teases = times("tease"), crawls = times("crawl");
    /** The slot each revive or tease is for (-1: the nearest knocked-down player). */
    private final int[] reviveSlots = slots("revive"), teaseSlots = slots("tease");
    private final int party = time("others") > 0f ? (int) time("others") : 1;
    private final boolean deep = Dev.has("deep");
    /** The player Use is held over, for the revive or tease under way. */
    private Peer holdingOver;
    private final float portalAt = time("portal");
    private boolean portalDone;
    private final float fireAt = time("firewarp"), leaveAt = time("leave"), crawlFor = time("crawlfor") > 0f ? time("crawlfor") : 3f;
    private final int downCount = (int) time("downcount");
    private final boolean wayOut = Dev.has("wayout");
    private final float layOrbAt = time("layorb"), takeOrbAt = time("takeorb"), endAt = time("endgame"), talkAt = time("talk"), toEndingAt = time("toending");
    private boolean toEnding;
    private final boolean shake = Dev.has("shake");
    private final float[][] switches = {times("watchnext"), times("watchclick"), times("watchpad")};
    private final int[] switched = new int[3];
    private int buttonFrames;
    private Entity talkTo;
    private float talkClock, talkPress;
    private boolean talked;
    private final float[] pauses = times("pausemenu");
    private int pauseDone;
    private boolean ended;
    private boolean wayOutDone, orbLaid, orbTaken;
    private Level endingSeen;
    /** The orb stood beside, waiting for the camera to catch up before Use is pressed; then checked. */
    private Item orbAim;
    private int orbFrames;
    private final boolean on = Dev.has("coop") || shake || switches[0].length + switches[1].length + switches[2].length > 0 || talkAt >= 0f || toEndingAt >= 0f || pauses.length > 0 || wayOut || layOrbAt >= 0f || takeOrbAt >= 0f || endAt >= 0f || downStairs.length > 0 || upStairs.length > 0 || warps.length > 0 || padStairs.length > 0 || sneakAt >= 0f || stepAwayAt >= 0f || downs.length > 0
            || revives.length > 0 || teases.length > 0 || crawls.length > 0 || fireAt >= 0f || leaveAt >= 0f || downCount >= 0 || portalAt >= 0f;

    private float clock = -1f, reportClock, downReportClock;
    private int downDone, upDone, warpDone, fellDone, reviveDone, teaseDone, crawlDone;
    private boolean fired, left;
    private boolean holdingUse;
    private float heldFor, holdLimit;
    private boolean crawlKey;
    private float crawledFor, crawlFromX, crawlFromY;
    /** Stairs (or warp) stood on, waiting for the camera to catch up before Use is pressed; then checked. */
    private Entity standing;
    private Level standingIn;
    private int frames;

    @Override
    void frame(Game game, boolean together) {
        if (!on || game.player == null || game.level == null) return;
        float delta = Gdx.graphics.getDeltaTime();
        Player player = game.player;
        if (clock < 0f) {
            int here = 0;
            for (Peer peer : main.peers()) if (peer.here()) here++;
            if (!together || here < party) return;
            if (deep && (game.level.levelName == null || !game.level.levelName.startsWith("Dungeon"))) return;
            clock = 0f;
            Main.log("coop test: " + (main.peers().size() > 1 ? here + " other players" : "both players") + " in " + game.level.levelName + "; the clock starts");
            if (downCount >= 0) main.downed.pretendKnockDowns(player, downCount);
        }
        clock += delta;

        if (wayOut && !wayOutDone && main.hosting() && player.levelNum == 1) {
            wayOutDone = true;
            makeWayOut(game);
        }
        if (!orbLaid && layOrbAt >= 0f && clock >= layOrbAt) {
            orbLaid = true;
            layOrb(game);
        }
        if (!orbTaken && takeOrbAt >= 0f && clock >= takeOrbAt) {
            orbTaken = true;
            standByOrb(game);
        }
        if (orbAim != null) pressOnOrb(game);
        if (pauseDone < pauses.length && clock >= pauses[pauseDone]) {
            pauseDone++;
            com.interrupt.dungeoneer.overlays.OverlayManager overlays = com.interrupt.dungeoneer.overlays.OverlayManager.instance;
            if (overlays.current() == null) {
                overlays.push(new com.interrupt.dungeoneer.overlays.PauseOverlay());
                Main.log("coop test: opened the pause menu; health " + player.hp + ", game clock " + Math.round(game.time));
            } else {
                Main.log("coop test: closing the " + overlays.current().getClass().getSimpleName() + "; health " + player.hp + ", game clock " + Math.round(game.time));
                overlays.pop();
            }
        }
        if (!ended && endAt >= 0f && clock >= endAt) {
            ended = true;
            useGameOver(game);
        }
        if (!toEnding && toEndingAt >= 0f && clock >= toEndingAt && main.hosting()) {
            toEnding = true;
            com.interrupt.dungeoneer.GameApplication.ShowGameOverScreen(true);
            return;
        }
        talk(game, delta);
        if (shake) measure(game, delta);
        attackPresses();
        if (standing != null) press(game);
        if (downDone < downStairs.length && clock >= downStairs[downDone]) {
            downDone++;
            stand(game, Stairs.StairDirection.down);
        } else if (upDone < upStairs.length && clock >= upStairs[upDone]) {
            upDone++;
            stand(game, Stairs.StairDirection.up);
        } else if (warpDone < warps.length && clock >= warps[warpDone]) {
            warpDone++;
            standOnWarp(game);
        } else if (padDone < padStairs.length && clock >= padStairs[padDone]) {
            padDone++;
            stand(game, Stairs.StairDirection.down);
            byPad = standing != null;
        }
        if (!sneakDone && sneakAt >= 0f && clock >= sneakAt) {
            sneakDone = true;
            sneak(game);
        }
        if (!stepAwayDone && stepAwayAt >= 0f && clock >= stepAwayAt) {
            stepAwayDone = true;
            stepAway(game);
        }
        if (!portalDone && portalAt >= 0f && clock >= portalAt) {
            portalDone = true;
            standInPortal(game);
        }
        if (!fired && fireAt >= 0f && clock >= fireAt) {
            fired = true;
            TriggeredWarp warp = warp(game.level);
            if (warp == null) {
                Main.log("coop test: no warp to fire in " + game.level.levelName);
            } else {
                Main.log("coop test: firing the warp to " + warp.levelName + " from " + Math.round(Math.hypot(player.x - warp.x, player.y - warp.y)) + " tiles away");
                warp.use(player, 0f, 0f);
            }
        }
        if (fellDone < downs.length && clock >= downs[fellDone]) {
            fellDone++;
            Main.log("coop test: health " + player.hp + " to 0");
            player.hp = 0;
        }
        if (reviveDone < revives.length && clock >= revives[reviveDone]) {
            standOnOther(game, reviveSlots[reviveDone], 10f, "until they are up");
            reviveDone++;
        }
        if (teaseDone < teases.length && clock >= teases[teaseDone]) {
            standOnOther(game, teaseSlots[teaseDone], 1.2f, "for 1.2 s, then letting go");
            teaseDone++;
        }
        if (holdingUse) {
            heldFor += delta;
            boolean done = heldFor > 0.5f && (holdingOver == null || !main.downed.knocked(holdingOver));
            hold(game.input, Actions.Action.USE, !done && heldFor < holdLimit);
            if (done || heldFor >= holdLimit) {
                holdingUse = false;
                Main.log("coop test: let go of Use after " + round(heldFor) + " s; " + who(holdingOver) + " is " + Downed.name(stateOf(holdingOver)));
                holdingOver = null;
            }
        }
        crawl(game, delta);
        if (!left && leaveAt >= 0f && clock >= leaveAt) {
            left = true;
            Main.log("coop test: leaving the session, as F11 does (" + (main.peers().size() > 1 ? "the others: " + states() : "the other player is " + Downed.name(stateOf(main.firstPeer())))
                    + ", this one " + Downed.name(myState()) + ")");
            // Before the next frame, as the key itself is read at the start of one, rather than in the middle of this
            // frame (the rest of which would then run on a game the session has just left).
            Gdx.app.postRunnable(new Runnable() {
                @Override
                public void run() {
                    main.session.stopKey();
                }
            });
            return;
        }

        if (game.level != endingSeen && Dev.ending(game)) {
            endingSeen = game.level;
            describeEnding(game);
        }
        reportClock += delta;
        if (reportClock >= 4f) {
            reportClock = 0f;
            Entity mine = main.stairs.mine();
            FileHandle save = Game.getFile("save/" + game.getSaveSlot() + "/");
            Peer first = main.firstPeer();
            Main.log("coop test t=" + Math.round(clock) + ": " + game.level.levelName + "; at " + (mine == null ? "nothing" : PartyStairs.name(mine))
                    + "; other at " + main.stairs.kind(first) + "; down: me " + main.downed.meDown() + ", other " + main.downed.down(first)
                    + "; health " + player.hp + " of " + player.maxHp + (player.isDead ? " (lying down)" : "")
                    + "; orb in pack " + PartyStairs.holdsOrb(player) + ", escape begun " + player.isHoldingOrb + ", level number " + player.levelNum
                    + "; save folder " + (save.exists() ? "there (" + save.list().length + " entries)" : "missing")
                    + "; players: " + states());
        }
        downReportClock += delta;
        if (downReportClock >= 1f && main.downed.anyDown()) {
            downReportClock = 0f;
            downReport(game);
        }
    }

    @Override
    void stopped() {
        Game game = Game.instance;
        if (holdingUse && game != null) hold(game.input, Actions.Action.USE, false);
        if (crawlKey && game != null) hold(game.input, Actions.Action.FORWARD, false);
        holdingUse = false;
        holdingOver = null;
        crawlKey = false;
    }

    /** One player going: only a revive held over them stops (the rest of the test goes on with the others). */
    @Override
    void left(Peer peer) {
        if (holdingUse && holdingOver == peer) {
            Game game = Game.instance;
            if (game != null) hold(game.input, Actions.Action.USE, false);
            holdingUse = false;
            holdingOver = null;
            Main.log("coop test: let go of Use: " + peer + " is gone");
        }
    }

    private byte myState() {
        Downed downed = main.downed;
        return downed.meKnocked() ? Downed.KNOCKED : downed.meOut() ? Downed.OUT : Downed.UP;
    }

    private byte stateOf(Peer peer) {
        Downed downed = main.downed;
        return downed.knocked(peer) ? Downed.KNOCKED : downed.out(peer) ? Downed.OUT : Downed.UP;
    }

    /** "the other player" with two players, else who. */
    private String who(Peer peer) {
        return peer == null ? "nobody" : main.peers().size() > 1 ? peer.toString() : "the other player";
    }

    /** Each other player by slot: their state (with the time left and who revives them) and what they wait at. */
    private String states() {
        Downed downed = main.downed;
        StringBuilder out = new StringBuilder();
        for (Peer peer : main.peers()) {
            if (out.length() > 0) out.append(", ");
            out.append(peer.slot()).append(' ').append(Downed.name(stateOf(peer)));
            if (downed.knocked(peer)) {
                out.append(" (").append(round(downed.secondsLeft(peer))).append(" s left");
                Peer by = downed.revivedBy(peer);
                if (by != null) out.append(", revived by ").append(by.slot());
                else if (downed.revivedByMe(peer)) out.append(", revived by this player");
                out.append(')');
            }
            byte kind = main.stairs.kind(peer);
            if (kind != PartyStairs.NONE) out.append(" at ").append(kind == PartyStairs.DOWN ? "stairs down" : kind == PartyStairs.UP ? "stairs up" : "warp");
            if (!peer.here()) out.append(" (not here)");
        }
        return out.length() == 0 ? "none" : out.toString();
    }

    /** Every second while anyone is down: what each game knows, and where everything is. */
    private void downReport(Game game) {
        Downed downed = main.downed;
        Player player = game.player;
        Peer first = main.firstPeer();
        boolean many = main.peers().size() > 1;
        StringBuilder out = new StringBuilder("coop test t=").append(round(clock)).append(" down report: me ").append(Downed.name(myState()));
        if (downed.meKnocked()) {
            out.append(" (").append(round(downed.secondsLeft())).append(" s of ").append(round(downed.secondsAllowed())).append(" left");
            if (many && downed.myReviver() != null) out.append(", revived by ").append(downed.myReviver().slot());
            out.append(")");
        }
        if (!many) {
            out.append(", other ").append(Downed.name(stateOf(first)));
            if (downed.knocked(first)) out.append(" (").append(round(downed.secondsLeft(first))).append(" s left)");
        } else {
            out.append(", others: ").append(states());
        }
        out.append("; me at ").append(round(player.x)).append(", ").append(round(player.y));
        out.append(" (").append(player.isSolid ? "solid" : "not solid").append(player.inEditor ? ", touching nothing" : "").append(")");
        for (Peer peer : main.peers()) {
            String whose = many ? "player " + peer.slot() : "other";
            if (peer.here()) out.append("; ").append(whose).append(" at ").append(round(peer.x())).append(", ").append(round(peer.y()));
            Sprite standIn = peer.standIn();
            String theirs = many ? whose + "'s stand-in" : "their stand-in";
            if (standIn != null) out.append("; ").append(theirs).append(" here at ").append(round(standIn.x)).append(", ").append(round(standIn.y)).append(standIn.hidden ? " (hidden)" : " (shown)");
            else out.append("; no ").append(many ? whose + " stand-in" : "stand-in").append(" here");
        }
        float[] view = downed.watchingFrom(player);
        if (view != null) {
            Peer followed = downed.following();
            out.append("; watching from ").append(round(view[0])).append(", ").append(round(view[1])).append(", height ").append(round(view[2]));
            if (followed != null) {
                out.append(" (").append(round((float) Math.hypot(view[0] - followed.x(), view[1] - followed.y()))).append(" from ")
                        .append(many ? "player " + followed.slot() : "the other player").append(")");
            } else {
                out.append(" (following nobody)");
            }
        }
        out.append("; health ").append(player.hp).append(" of ").append(player.maxHp);
        if (Game.messageTimer > 0f && Game.message.size > 0) out.append("; on screen: ").append(Game.message.toString(" / "));
        Main.log(out.toString());
    }

    /**
     * The player a revive or tease is for: the one in this slot if given, else the nearest knocked-down player in
     * the level, else the first other player in it.
     */
    private Peer reviveTarget(Game game, int slot) {
        if (slot >= 0) return main.peer(slot);
        Player player = game.player;
        Peer best = null, any = null;
        double nearest = Double.MAX_VALUE;
        for (Peer peer : main.peers()) {
            if (!peer.here()) continue;
            if (any == null) any = peer;
            if (!main.downed.knocked(peer)) continue;
            double away = Math.hypot(peer.x() - player.x, peer.y() - player.y);
            if (away < nearest) {
                nearest = away;
                best = peer;
            }
        }
        return best != null ? best : any;
    }

    /** Stands on a player (see reviveTarget) and holds Use, for at most this long. */
    private void standOnOther(Game game, int slot, float limit, String how) {
        Player player = game.player;
        Peer over = reviveTarget(game, slot);
        if (over != null && over.here()) {
            player.x = over.x() + 0.3f;
            player.y = over.y();
            player.z = over.z();
            player.xa = 0f;
            player.ya = 0f;
        }
        holdingUse = true;
        holdingOver = over;
        heldFor = 0f;
        holdLimit = limit;
        Main.log("coop test: standing on " + who(over) + " at " + round(player.x) + ", " + round(player.y) + " and holding Use " + how
                + " (" + who(over) + " is " + Downed.name(stateOf(over)) + ")");
    }

    /** Holds the move-forward key, in the game's own input, for crawlfor seconds at each crawl time. */
    private void crawl(Game game, float delta) {
        Player player = game.player;
        if (!crawlKey && crawlDone < crawls.length && clock >= crawls[crawlDone]) {
            crawlDone++;
            crawlKey = true;
            crawledFor = 0f;
            crawlFromX = player.x;
            crawlFromY = player.y;
            // Towards the first other player in the level (turned directly, as the mouse would), so the way ahead is open.
            Peer towards = null;
            for (Peer peer : main.peers()) if (towards == null && peer.here()) towards = peer;
            if (towards != null) player.rot = (float) Math.atan2(towards.x() - player.x, towards.y() - player.y);
            Main.log("coop test: holding the move-forward key for " + round(crawlFor) + " s, from " + round(player.x) + ", " + round(player.y)
                    + " towards the other player (this player is " + Downed.name(myState()) + ")");
        }
        if (!crawlKey) return;
        crawledFor += delta;
        boolean still = crawledFor < crawlFor;
        hold(game.input, Actions.Action.FORWARD, still);
        if (still) return;
        crawlKey = false;
        float distance = (float) Math.hypot(player.x - crawlFromX, player.y - crawlFromY);
        Main.log("coop test: let go of the move-forward key after " + round(crawledFor) + " s: moved " + round(distance) + " tiles to " + round(player.x) + ", "
                + round(player.y) + " (" + round(distance / crawledFor) + " tiles a second; this player is " + Downed.name(myState()) + ")");
    }

    /** Stands on the stairs and looks down at them; Use is pressed two frames later, once the camera is there. */
    @SuppressWarnings("unchecked")
    private void stand(Game game, Stairs.StairDirection direction) {
        Level level = game.level;
        Stairs stairs = direction == Stairs.StairDirection.down ? level.down : level.up;
        if (stairs == null) {
            for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
                if (list == null) continue;
                for (Entity entity : list) {
                    if (entity instanceof Stairs && ((Stairs) entity).direction == direction) stairs = (Stairs) entity;
                }
            }
        }
        if (stairs == null && direction == Stairs.StairDirection.up && faceDoor(game)) return;
        if (stairs == null) {
            Main.log("coop test: no stairs " + direction + " in " + level.levelName);
            return;
        }
        Player player = game.player;
        player.x = stairs.x;
        player.y = stairs.y + 0.05f;
        player.z = level.getTile((int) stairs.x, (int) stairs.y).floorHeight + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
        player.yrot = -1.2f;
        if (direction == Stairs.StairDirection.up) {
            // Stairs up are at the ceiling: a player looks up at them.
            float far = Math.max(0.05f, Math.abs(player.y - stairs.y));
            player.rot = (float) Math.PI;
            player.yrot = (float) Math.atan2(stairs.z - (player.z + player.eyeHeight), far);
        }
        standing = stairs;
        standingIn = level;
        frames = 0;
        Main.log("coop test: standing on the stairs " + direction + " at " + stairs.x + ", " + stairs.y + " in " + level.levelName);
        // Stairs a button opens (the camp's): a player presses the button, so the press aims at it.
        for (com.interrupt.dungeoneer.entities.triggers.Trigger opener : main.stairs.openers(stairs)) {
            if (!opener.isActive || opener.triggerType != com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.USE) continue;
            float h = (float) Math.hypot(opener.x - player.x, opener.y - player.y);
            player.rot = (float) Math.atan2(opener.x - player.x, opener.y - player.y);
            player.yrot = -(float) Math.atan2(player.z + player.eyeHeight - opener.z, Math.max(h, 0.05f));
            Main.log("coop test: looking at the " + opener.getClass().getSimpleName() + " at " + round(opener.x) + ", " + round(opener.y) + ", height " + round(opener.z)
                    + ", which opens them");
            break;
        }
    }

    /** Upstairs where the way out is a door in the wall (ExitTile): before it, looking at it; Use is pressed as at stairs. */
    private boolean faceDoor(Game game) {
        Level level = game.level;
        Player player = game.player;
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < level.tiles.length; i++) {
            if (!(level.tiles[i] instanceof com.interrupt.dungeoneer.tiles.ExitTile)) continue;
            int x = i % level.width, y = i / level.width;
            for (int[] side : sides) {
                Tile free = level.getTileOrNull(x + side[0], y + side[1]);
                if (free == null || !free.IsFree()) continue;
                player.x = x + 0.5f + side[0] * 0.85f;
                player.y = y + 0.5f + side[1] * 0.85f;
                player.z = free.floorHeight + 0.5f;
                player.xa = 0f;
                player.ya = 0f;
                player.rot = (float) Math.atan2(-side[0], -side[1]);
                player.yrot = 0f;
                standing = new Stairs(Stairs.StairDirection.up);
                standing.x = x + 0.5f;
                standing.y = y + 0.5f;
                standingIn = level;
                frames = 0;
                Main.log("coop test: standing before the door out at " + standing.x + ", " + standing.y + " in " + level.levelName);
                return true;
            }
        }
        return false;
    }

    /** In the game's ending level: its triggers and people, and where this player stands. */
    @SuppressWarnings("unchecked")
    private void describeEnding(Game game) {
        Level level = game.level;
        StringBuilder out = new StringBuilder();
        for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (entity instanceof com.interrupt.dungeoneer.entities.triggers.Trigger) {
                    com.interrupt.dungeoneer.entities.triggers.Trigger t = (com.interrupt.dungeoneer.entities.triggers.Trigger) entity;
                    out.append("; ").append(t.getClass().getSimpleName()).append(" (").append(t.triggerType).append(t.isActive ? "" : ", inactive")
                            .append(") at ").append(round(t.x)).append(", ").append(round(t.y)).append(t.id == null ? "" : " id " + t.id)
                            .append(t.triggersId == null || t.triggersId.isEmpty() ? "" : " sets off " + t.triggersId);
                } else if (entity instanceof com.interrupt.dungeoneer.entities.Npc || entity instanceof com.interrupt.dungeoneer.entities.Monster) {
                    out.append("; ").append(entity.getClass().getSimpleName()).append(" at ").append(round(entity.x)).append(", ").append(round(entity.y));
                }
            }
        }
        Main.log("coop test: in the game's ending level (" + level.levelFileName + "); this player at " + round(game.player.x) + ", " + round(game.player.y)
                + (out.length() == 0 ? "; no triggers or people" : out.toString()));
    }

    /** talk: the ending level's TriggeredMessage, by Use presses alone. */
    @SuppressWarnings("unchecked")
    private void talk(Game game, float delta) {
        if (talkAt < 0f || clock < talkAt || talked && talkTo == null) return;
        Player player = game.player;
        if (talkTo == null) {
            talked = true;
            for (Array<Entity> list : new Array[] {game.level.entities, game.level.static_entities, game.level.non_collidable_entities}) {
                for (int i = 0; list != null && i < list.size; i++) {
                    if (list.get(i) instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredMessage) talkTo = list.get(i);
                }
            }
            Main.log("coop test: " + (talkTo == null ? "nobody to talk to in " + game.level.levelName : "standing before the one to talk to at " + round(talkTo.x) + ", " + round(talkTo.y)));
            if (talkTo == null) return;
            player.x = talkTo.x - 0.5f;
            player.y = talkTo.y;
            player.z = game.level.getTile((int) player.x, (int) player.y).getFloorHeight(player.x, player.y) + 0.5f;
        }
        talkClock += delta;
        com.interrupt.dungeoneer.overlays.Overlay open = com.interrupt.dungeoneer.overlays.OverlayManager.instance.current();
        if (open == null) lookAtMiddle(player, talkTo);
        if ((talkPress += delta) < 1f) return;
        talkPress = 0f;
        if (Victory.showing()) return;
        Main.log("coop test: talk: " + (open == null ? "nothing open, the game would use " + (Use.picked(game) == talkTo ? "them" : "" + Use.picked(game)) + "; me at " + round(player.x) + ", " + round(player.y) + ", height " + round(player.z) + ", looking " + Game.camera.direction + ", them " + round(talkTo.z) : "the " + open.getClass().getSimpleName() + " is open")
                + "; they are " + ((com.interrupt.dungeoneer.entities.triggers.Trigger) talkTo).getTriggerStatus() + (talkTo.skipTick ? " (held)" : "") + endingTriggers(game.level));
        if (open instanceof com.interrupt.dungeoneer.overlays.MessageOverlay) ((com.interrupt.dungeoneer.overlays.MessageOverlay) open).next();
        else if (talkClock < 3f) Use.pressAsAKey();
        if (talkClock > 40f) talkTo = null;
    }

    /** What the end of the talk sets off, and how far that has got. */
    private static String endingTriggers(Level level) {
        StringBuilder out = new StringBuilder();
        for (Entity entity : new Array<Entity>(level.getEntitiesById("GAME_OVER"))) {
            out.append("; ").append(entity.getClass().getSimpleName()).append(" ").append(((com.interrupt.dungeoneer.entities.triggers.Trigger) entity).getTriggerStatus())
                    .append(entity.skipTick ? " (held)" : "").append(" list ").append(Ids.listOf(level, entity));
        }
        return out.toString();
    }

    private static void lookAtMiddle(Player me, Entity at) {
        float h = (float) Math.hypot(at.x - me.x, at.y - me.y);
        me.rot = (float) Math.atan2(at.x - me.x, at.y - me.y);
        me.yrot = -(float) Math.atan2(me.z + me.eyeHeight - (at.z - 0.5f + at.collision.z / 2f), Math.max(h, 0.05f));
    }

    private final float[] viewWas = new float[4], speedWas = new float[4];
    private int viewFrames;
    private float viewClock, pathSum, turnSum, figureSum, turnMost, figureMost;

    /** watchnext, watchclick, watchpad: attack for a few frames, put in where the keyboard, mouse and gamepad leave it. */
    private void attackPresses() {
        com.interrupt.dungeoneer.input.Actions.Action attack = com.interrupt.dungeoneer.input.Actions.Action.ATTACK;
        if (!Dev.has("menu")) TestKeys.frame();   // MenuTest does it when it runs: the key has to come up again
        if (buttonFrames > 0) {
            buttonFrames--;
            mouseDown(buttonFrames > 0);
        }
        for (int how = 0; how < 3; how++) {
            if (switched[how] >= switches[how].length || clock < switches[how][switched[how]]) continue;
            switched[how]++;
            Main.log("coop test: pressing attack (" + (how == 0 ? "its key" : how == 1 ? "left click" : "gamepad") + ")");
            if (how == 0) {
                TestKeys.press(com.interrupt.dungeoneer.input.Actions.keyBindings.get(attack), 4);
            } else if (how == 1) {
                buttonFrames = 5;
                mouseDown(true);
            } else {
                com.interrupt.dungeoneer.input.GamepadBinding pad = com.interrupt.dungeoneer.input.Actions.gamepadBindings.get(attack);
                if (pad == null) {   // no pad is attached: one lent for the press, in memory only
                    padLent = true;
                    pad = new com.interrupt.dungeoneer.input.GamepadBinding(1, com.interrupt.dungeoneer.input.GamepadBinding.GamepadInputType.BUTTON);
                    com.interrupt.dungeoneer.input.Actions.gamepadBindings.put(attack, pad);
                }
                com.interrupt.dungeoneer.game.Game.gamepadManager.matchButton(pad.number, pad.type, pad.modifier, 1f);
                padRelease = clock + 0.1f;
            }
        }
        if (padRelease > 0f && clock >= padRelease) {
            padRelease = 0f;
            com.interrupt.dungeoneer.input.GamepadBinding pad = com.interrupt.dungeoneer.input.Actions.gamepadBindings.get(attack);
            com.interrupt.dungeoneer.game.Game.gamepadManager.matchButton(pad.number, pad.type, pad.modifier, 0f);
            if (padLent) com.interrupt.dungeoneer.input.Actions.gamepadBindings.remove(attack);
            padLent = false;
        }
    }

    private float padRelease;
    private boolean padLent;

    private static void mouseDown(boolean down) {
        try {
            java.lang.reflect.Field field = Class.forName("org.lwjgl.input.Mouse").getDeclaredField("buttons");
            field.setAccessible(true);
            ((java.nio.ByteBuffer) field.get(null)).put(0, (byte) (down ? 1 : 0));
        } catch (Exception problem) {
            Main.log("coop test: cannot press the mouse: " + problem);
        }
    }

    /** shake: the camera as it was drawn last frame. */
    private void measure(Game game, float delta) {
        Peer whom = main.downed.following();
        if (whom == null || whom.standIn() == null || Game.camera == null || delta <= 0f) {
            viewFrames = 0;
            return;
        }
        float yaw = (float) Math.atan2(Game.camera.direction.x, Game.camera.direction.z);
        Sprite figure = whom.standIn();
        float[] now = {Game.camera.position.x, Game.camera.position.z, yaw,
                (float) Math.atan2(figure.x - Game.camera.position.x, figure.y - Game.camera.position.z) - yaw};
        for (int i = 2; i < 4; i++) {
            while (now[i] - viewWas[i] > Math.PI) now[i] -= 2f * (float) Math.PI;
            while (now[i] - viewWas[i] < -Math.PI) now[i] += 2f * (float) Math.PI;
        }
        float[] speed = new float[4];
        for (int i = 0; i < 4; i++) speed[i] = now[i] - viewWas[i];
        if (++viewFrames > 2) {
            pathSum += Math.hypot(speed[0] - speedWas[0], speed[1] - speedWas[1]);
            float turn = (float) Math.toDegrees(Math.abs(speed[2] - speedWas[2])), off = (float) Math.toDegrees(Math.abs(speed[3] - speedWas[3]));
            turnSum += turn;
            figureSum += off;
            turnMost = Math.max(turnMost, turn);
            figureMost = Math.max(figureMost, off);
            viewClock += delta;
        }
        System.arraycopy(now, 0, viewWas, 0, 4);
        System.arraycopy(speed, 0, speedWas, 0, 4);
        if (viewClock < 5f) return;
        Main.log("coop test: the view's unsteadiness a second: " + round(pathSum / viewClock * 100f) + " hundredths of a tile, " + round(turnSum / viewClock)
                + " degrees of turning (most in a frame " + round(turnMost) + "), the figure in it " + round(figureSum / viewClock) + " degrees (most " + round(figureMost) + ")");
        viewClock = pathSum = turnSum = figureSum = turnMost = figureMost = 0f;
    }

    /** endgame: the ending level's TriggeredGameOver, used as a Use on it would. */
    @SuppressWarnings("unchecked")
    private void useGameOver(Game game) {
        Level level = game.level;
        for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (!(entity instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredGameOver)) continue;
                Player player = game.player;
                player.x = entity.x - 0.6f;
                player.y = entity.y;
                player.xa = 0f;
                player.ya = 0f;
                Main.log("coop test: using the TriggeredGameOver at " + round(entity.x) + ", " + round(entity.y) + " in " + level.levelName
                        + " (won " + ((com.interrupt.dungeoneer.entities.triggers.TriggeredGameOver) entity).won + ")");
                entity.use(player, 0f, 0f);
                return;
            }
        }
        Main.log("coop test: no TriggeredGameOver in " + level.levelName);
    }

    /** Host, wayout: stairs up beside this player in the first dungeon level, if it has none, and the level sent again. */
    @SuppressWarnings("unchecked")
    private void makeWayOut(Game game) {
        Level level = game.level;
        Player player = game.player;
        if (player.levelNum != 1) {
            Main.log("coop test: " + level.levelName + " is level number " + player.levelNum + ", not the first dungeon level; no way out put");
            return;
        }
        for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (entity instanceof Stairs && ((Stairs) entity).direction == Stairs.StairDirection.up) {
                    Main.log("coop test: " + level.levelName + " has its own stairs up at " + entity.x + ", " + entity.y);
                    return;
                }
            }
        }
        int px = (int) player.x, py = (int) player.y;
        Tile here = level.getTileOrNull(px, py);
        for (int r = 1; r <= 10; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    Tile tile = level.getTileOrNull(px + dx, py + dy);
                    if (tile == null || !tile.IsFree() || tile.isWater() || here == null || Math.abs(tile.floorHeight - here.floorHeight) > 0.3f) continue;
                    Stairs up = level.spawnStairs(Stairs.StairDirection.up, px + dx, py + dy, tile.ceilHeight);
                    level.up = up;
                    Main.log("coop test: put stairs up at " + up.x + ", " + up.y + " in " + level.levelName + " (it had none); sending the level again");
                    main.resendLevel();
                    return;
                }
            }
        }
        Main.log("coop test: nowhere free near this player for stairs up");
    }

    /** Host, layorb: the game's orb on the floor a tile from this player. */
    private void layOrb(Game game) {
        Player player = game.player;
        Level level = game.level;
        float x = player.x + 1f, y = player.y;
        Tile tile = level.getTileOrNull((int) x, (int) y);
        if (tile == null || !tile.IsFree()) {
            x = player.x - 1f;
            tile = level.getTileOrNull((int) x, (int) y);
        }
        QuestItem orb = new QuestItem(x, y);
        orb.z = (tile == null ? player.z - 0.5f : tile.getFloorHeight(x, y)) + 0.5f;
        level.SpawnEntity(orb);
        Main.log("coop test: put the orb (" + orb.name + ") at " + round(x) + ", " + round(y) + " in " + level.levelName);
    }

    /** takeorb: beside the orb, looking at it; Use is pressed a few frames later, once the view has caught up. */
    @SuppressWarnings("unchecked")
    private void standByOrb(Game game) {
        Level level = game.level;
        Item orb = null;
        for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (entity instanceof QuestItem && entity.isActive) orb = (Item) entity;
            }
        }
        if (orb == null) {
            Main.log("coop test: no orb lying in " + level.levelName);
            return;
        }
        Player me = game.player;
        me.x = orb.x - 0.45f;
        me.y = orb.y;
        me.z = level.getTile((int) me.x, (int) me.y).getFloorHeight(me.x, me.y) + 0.5f;
        me.xa = 0f;
        me.ya = 0f;
        lookAt(me, orb);
        orbAim = orb;
        orbFrames = 0;
        Main.log("coop test: standing beside the orb at " + round(orb.x) + ", " + round(orb.y) + " to pick it up");
    }

    private void pressOnOrb(Game game) {
        orbFrames++;
        if (orbAim.isActive) lookAt(game.player, orbAim);
        if (orbFrames == 3) {
            Use.pressAsAKey();
            Main.log("coop test: pressing Use on the orb (the game would use " + (Use.picked(game) == orbAim ? "it" : Loot.name(Use.picked(game))) + ")");
        } else if (orbFrames == 30) {
            boolean lies = orbAim.isActive && Ids.listOf(game.level, orbAim) >= 0;
            Main.log("coop test: after the Use press, the orb " + (lies ? "still lies there" : "is gone from the floor")
                    + "; in this player's pack: " + PartyStairs.holdsOrb(game.player) + "; escape begun: " + game.player.isHoldingOrb);
            orbAim = null;
        }
    }

    private static void lookAt(Player me, Entity item) {
        float h = (float) Math.hypot(item.x - me.x, item.y - me.y);
        me.rot = (float) Math.atan2(item.x - me.x, item.y - me.y);
        me.yrot = -(float) Math.atan2(me.z + me.eyeHeight - (item.z - 0.34f), Math.max(h, 0.05f));
    }

    @SuppressWarnings("unchecked")
    private static TriggeredWarp warp(Level level) {
        TriggeredWarp warp = null;
        for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (entity instanceof TriggeredWarp && entity.isActive) warp = (TriggeredWarp) entity;
            }
        }
        return warp;
    }

    private void standInPortal(Game game) {
        Level level = game.level;
        TriggeredWarp warp = warp(level);
        com.interrupt.dungeoneer.entities.triggers.Trigger portal = null;
        if (warp != null && warp.id != null && !warp.id.isEmpty()) {
            for (Array<Entity> list : new Array[] {level.entities, level.static_entities, level.non_collidable_entities}) {
                if (list == null) continue;
                for (Entity entity : list) {
                    if (!(entity instanceof com.interrupt.dungeoneer.entities.triggers.Trigger) || entity instanceof TriggeredWarp || !entity.isActive) continue;
                    com.interrupt.dungeoneer.entities.triggers.Trigger trigger = (com.interrupt.dungeoneer.entities.triggers.Trigger) entity;
                    if (trigger.triggersId != null && java.util.Arrays.asList(trigger.triggersId.split(",")).contains(warp.id)) portal = trigger;
                }
            }
        }
        if (portal == null) {
            Main.log("coop test: no trigger sets off a warp in " + level.levelName);
            return;
        }
        Player player = game.player;
        player.x = portal.x;
        player.y = portal.y;
        player.xa = 0f;
        player.ya = 0f;
        Main.log("coop test: standing in the " + portal.getClass().getSimpleName() + " at " + portal.x + ", " + portal.y + " (" + portal.triggerType + "), which sets off the warp to "
                + warp.levelName + " at " + warp.x + ", " + warp.y + ", " + Math.round(Math.hypot(portal.x - warp.x, portal.y - warp.y) * 100) / 100f + " tiles from it");
    }

    private void standOnWarp(Game game) {
        Level level = game.level;
        TriggeredWarp warp = warp(level);
        if (warp == null) {
            Main.log("coop test: no warp in " + level.levelName);
            return;
        }
        Player player = game.player;
        player.x = warp.x;
        player.y = warp.y;
        player.z = level.getTile((int) warp.x, (int) warp.y).floorHeight + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
        player.yrot = -0.6f;
        standing = warp;
        standingIn = level;
        frames = 0;
        Main.log("coop test: standing on the warp to " + warp.levelName + " at " + warp.x + ", " + warp.y + " in " + level.levelName);
    }

    private void press(Game game) {
        frames++;
        if (frames == 3) {
            main.stairs.lastCaught = null;
            if (byPad) Use.pressAsAPad();
            else Use.pressAsAKey();
            Entity aimed = Use.picked(game);
            Main.log("coop test: pressing Use on the " + PartyStairs.name(standing) + (byPad ? " with the gamepad" : "") + " (the game would use "
                    + (aimed == null ? "nothing" : aimed == standing ? "them" : aimed.getClass().getSimpleName() + " at " + round(aimed.x) + ", " + round(aimed.y)) + ")");
        } else if (frames == 5) {
            Entity caught = main.stairs.lastCaught;
            if (caught != null && caught.x == standing.x && caught.y == standing.y) {
                Main.log("coop test: the Use press put this player at the " + PartyStairs.name(standing));
            } else if (game.level == standingIn && Ids.listOf(game.level, standing) < 0) {
                Main.log("coop test: the Use press on the door out was the game's own");
            } else if (game.level == standingIn && !main.downed.meDown()) {
                Main.log("coop test: the Use press did not reach the " + PartyStairs.name(standing) + "; putting this player there directly");
                main.stairs.ready(standing, "test helper");
            }
            standing = null;
            byPad = false;
        }
    }

    /** sneak: on the stairs down, set off as a trigger naming them would (no Use press at all). */
    private void sneak(Game game) {
        Level level = game.level;
        Stairs stairs = level.down;
        if (stairs == null) {
            Main.log("coop test: no stairs down to set off in " + level.levelName);
            return;
        }
        Player player = game.player;
        player.x = stairs.x;
        player.y = stairs.y + 0.05f;
        player.z = level.getTile((int) stairs.x, (int) stairs.y).floorHeight + 0.5f;
        player.xa = 0f;
        player.ya = 0f;
        Main.log("coop test: setting off the stairs down in " + level.levelName + " as a trigger naming them would (Stairs.onTrigger), with no Use press");
        stairs.onTrigger(null, null);
        Main.log("coop test: after setting off the stairs, the screen is " + (com.interrupt.dungeoneer.GameApplication.instance.getScreen() == com.interrupt.dungeoneer.GameApplication.instance.mainScreen ? "the level's" : "another (" + com.interrupt.dungeoneer.GameApplication.instance.getScreen().getClass().getSimpleName() + ")")
                + "; this player waits at " + (main.stairs.mine() == null ? "nothing" : "the " + PartyStairs.name(main.stairs.mine())));
    }

    /** stepaway: three tiles from what this player waits at, on a free tile at the same height. */
    private void stepAway(Game game) {
        Entity at = main.stairs.mine();
        Player player = game.player;
        float fromX = at != null ? at.x : player.x, fromY = at != null ? at.y : player.y;
        Level level = game.level;
        Tile here = level.getTileOrNull((int) player.x, (int) player.y);
        int[][] ways = {{3, 0}, {-3, 0}, {0, 3}, {0, -3}, {2, 2}, {-2, 2}, {2, -2}, {-2, -2}};
        for (int[] way : ways) {
            float x = fromX + way[0], y = fromY + way[1];
            Tile tile = level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
            if (tile == null || !tile.IsFree() || (here != null && Math.abs(tile.floorHeight - here.floorHeight) > 0.3f)) continue;
            player.x = (int) Math.floor(x) + 0.5f;
            player.y = (int) Math.floor(y) + 0.5f;
            player.z = tile.getFloorHeight(player.x, player.y) + 0.5f;
            player.xa = 0f;
            player.ya = 0f;
            Main.log("coop test: stepped away to " + round(player.x) + ", " + round(player.y) + ", " + round((float) Math.hypot(player.x - fromX, player.y - fromY))
                    + " tiles from " + (at == null ? "where it stood (it waited at nothing)" : "the " + PartyStairs.name(at)));
            return;
        }
        Main.log("coop test: nowhere free three tiles from the " + (at == null ? "player" : PartyStairs.name(at)) + " to step to");
    }

    /** Holds a key down (or lets it go) in the game's own input, as a key held on the keyboard does. */
    private static void hold(GameInput input, Actions.Action action, boolean down) {
        Integer key = Actions.keyBindings.get(action);
        if (input != null && key != null && key > 0 && key < input.keysDown.length) input.keysDown[key] = down;
    }

    private static float time(String option) {
        String value = Dev.value(option);
        if (value == null) return -1f;
        try {
            return Float.parseFloat(value.trim());
        } catch (NumberFormatException wrong) {
            Main.log("coop test: " + option + "=" + value + " is not a number of seconds");
            return -1f;
        }
    }

    /** T[:T...], each time perhaps with a slot after it (T@S), which is left out here (see slots). */
    private static float[] times(String option) {
        String value = Dev.value(option);
        if (value == null || value.trim().isEmpty()) return new float[0];
        String[] parts = value.split(":");
        float[] out = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            int at = part.indexOf('@');
            out[i] = Float.parseFloat(at < 0 ? part : part.substring(0, at));
        }
        return out;
    }

    /** The slot given with each time of T@S[:T@S...] (-1 for a time without one). */
    private static int[] slots(String option) {
        String value = Dev.value(option);
        if (value == null || value.trim().isEmpty()) return new int[0];
        String[] parts = value.split(":");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            int at = part.indexOf('@');
            out[i] = at < 0 ? -1 : Integer.parseInt(part.substring(at + 1).trim());
        }
        return out;
    }

    private static float round(float seconds) {
        return Math.round(seconds * 100f) / 100f;
    }
}
