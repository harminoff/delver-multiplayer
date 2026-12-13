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
 * unless DELVERMP_TEST names one of these (times are seconds since this game first had both players in a
 * level):
 *
 *   stairs=T[:T...]    at each time, stand on the stairs down and press Use (the press goes through the
 *                      game's input, so the stairs rule has to catch it)
 *   upstairs=T[:T...]  the same with the stairs up
 *   warp=T[:T...]      the same with the level's warp (the game's other way between levels)
 *   portal=T           stand in the trigger that sets the level's warp off (the portal of the level a new
 *                      game begins in), with no Use press: walking into it is what the game asks for
 *   firewarp=T         fire the level's warp from where the player stands, as the game's own Use on it
 *                      would (the stairs rule has to hold it back)
 *   down=T[:T...]      at each time, set this player's health to zero
 *   downcount=N        when the clock starts, count N knock-downs already in this run (set directly)
 *   revive=T[:T...]    at each time, stand on the other player and hold Use (the key, in the game's input)
 *                      until they are up (ten seconds at most)
 *   tease=T[:T...]     at each time, stand on the other player, hold Use for 1.2 seconds and let go
 *   crawl=T[:T...]     at each time, hold the move-forward key (in the game's input) for crawlfor=S seconds
 *                      (3 if not given)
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
 *   coop               say every four seconds what the stairs rule and Downed think (on with any of the above),
 *                      and every second while anyone is down: who is down, the time left, where both players
 *                      and the other player's stand-in are, and, while out, where the view is
 */
final class CoopTest extends Feature {
    private final float[] downStairs = times("stairs"), upStairs = times("upstairs"), warps = times("warp");
    private final float[] downs = times("down"), revives = times("revive"), teases = times("tease"), crawls = times("crawl");
    private final float portalAt = time("portal");
    private boolean portalDone;
    private final float fireAt = time("firewarp"), leaveAt = time("leave"), crawlFor = time("crawlfor") > 0f ? time("crawlfor") : 3f;
    private final int downCount = (int) time("downcount");
    private final boolean wayOut = Dev.has("wayout");
    private final float layOrbAt = time("layorb"), takeOrbAt = time("takeorb"), endAt = time("endgame");
    private final float[] pauses = times("pausemenu");
    private int pauseDone;
    private boolean ended;
    private boolean wayOutDone, orbLaid, orbTaken;
    private Level endingSeen;
    /** The orb stood beside, waiting for the camera to catch up before Use is pressed; then checked. */
    private Item orbAim;
    private int orbFrames;
    private final boolean on = Dev.has("coop") || pauses.length > 0 || wayOut || layOrbAt >= 0f || takeOrbAt >= 0f || endAt >= 0f || downStairs.length > 0 || upStairs.length > 0 || warps.length > 0 || downs.length > 0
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
            if (!together) return;
            clock = 0f;
            Main.log("coop test: both players in " + game.level.levelName + "; the clock starts");
            if (downCount >= 0) main.downed.pretendKnockDowns(player, downCount);
        }
        clock += delta;

        if (wayOut && !wayOutDone && main.hosting()) {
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
            reviveDone++;
            standOnOther(game, together, 10f, "until they are up");
        }
        if (teaseDone < teases.length && clock >= teases[teaseDone]) {
            teaseDone++;
            standOnOther(game, together, 1.2f, "for 1.2 s, then letting go");
        }
        if (holdingUse) {
            heldFor += delta;
            boolean done = heldFor > 0.5f && !main.downed.otherKnocked();
            hold(game.input, Actions.Action.USE, !done && heldFor < holdLimit);
            if (done || heldFor >= holdLimit) {
                holdingUse = false;
                Main.log("coop test: let go of Use after " + round(heldFor) + " s; the other player is " + Downed.name(otherState()));
            }
        }
        crawl(game, together, delta);
        if (!left && leaveAt >= 0f && clock >= leaveAt) {
            left = true;
            Main.log("coop test: leaving the session, as F11 does (the other player is " + Downed.name(otherState()) + ", this one " + Downed.name(myState()) + ")");
            main.session.stopKey();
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
            Main.log("coop test t=" + Math.round(clock) + ": " + game.level.levelName + "; at " + (mine == null ? "nothing" : PartyStairs.name(mine))
                    + "; other at " + main.stairs.theirKind() + "; down: me " + main.downed.meDown() + ", other " + main.downed.otherDown()
                    + "; health " + player.hp + " of " + player.maxHp + (player.isDead ? " (lying down)" : "")
                    + "; orb in pack " + PartyStairs.holdsOrb(player) + ", escape begun " + player.isHoldingOrb + ", level number " + player.levelNum
                    + "; save folder " + (save.exists() ? "there (" + save.list().length + " entries)" : "missing"));
        }
        downReportClock += delta;
        if (downReportClock >= 1f && main.downed.anyDown()) {
            downReportClock = 0f;
            downReport(game, together);
        }
    }

    @Override
    void stopped() {
        Game game = Game.instance;
        if (holdingUse && game != null) hold(game.input, Actions.Action.USE, false);
        if (crawlKey && game != null) hold(game.input, Actions.Action.FORWARD, false);
        holdingUse = false;
        crawlKey = false;
    }

    private byte myState() {
        Downed downed = main.downed;
        return downed.meKnocked() ? Downed.KNOCKED : downed.meOut() ? Downed.OUT : Downed.UP;
    }

    private byte otherState() {
        Downed downed = main.downed;
        return downed.otherKnocked() ? Downed.KNOCKED : downed.otherOut() ? Downed.OUT : Downed.UP;
    }

    /** Every second while anyone is down: what each game knows, and where everything is. */
    private void downReport(Game game, boolean together) {
        Downed downed = main.downed;
        Player player = game.player;
        StringBuilder out = new StringBuilder("coop test t=").append(round(clock)).append(" down report: me ").append(Downed.name(myState()));
        if (downed.meKnocked()) out.append(" (").append(round(downed.secondsLeft())).append(" s of ").append(round(downed.secondsAllowed())).append(" left)");
        out.append(", other ").append(Downed.name(otherState()));
        if (downed.otherKnocked()) out.append(" (").append(round(downed.otherSecondsLeft())).append(" s left)");
        out.append("; me at ").append(round(player.x)).append(", ").append(round(player.y));
        out.append(" (").append(player.isSolid ? "solid" : "not solid").append(player.inEditor ? ", touching nothing" : "").append(")");
        if (together) out.append("; other at ").append(round(main.otherX())).append(", ").append(round(main.otherY()));
        Sprite standIn = main.standIn();
        if (standIn != null) out.append("; their stand-in here at ").append(round(standIn.x)).append(", ").append(round(standIn.y)).append(standIn.hidden ? " (hidden)" : " (shown)");
        else out.append("; no stand-in here");
        float[] view = downed.watchingFrom(player);
        if (view != null) {
            out.append("; watching from ").append(round(view[0])).append(", ").append(round(view[1])).append(", height ").append(round(view[2]));
            if (together) out.append(" (").append(round((float) Math.hypot(view[0] - main.otherX(), view[1] - main.otherY()))).append(" from the other player)");
        }
        out.append("; health ").append(player.hp).append(" of ").append(player.maxHp);
        Main.log(out.toString());
    }

    /** Stands on the other player and holds Use, for at most this long. */
    private void standOnOther(Game game, boolean together, float limit, String how) {
        Player player = game.player;
        if (together) {
            player.x = main.otherX() + 0.3f;
            player.y = main.otherY();
            player.z = main.otherZ();
            player.xa = 0f;
            player.ya = 0f;
        }
        holdingUse = true;
        heldFor = 0f;
        holdLimit = limit;
        Main.log("coop test: standing on the other player at " + round(player.x) + ", " + round(player.y) + " and holding Use " + how
                + " (the other player is " + Downed.name(otherState()) + ")");
    }

    /** Holds the move-forward key, in the game's own input, for crawlfor seconds at each crawl time. */
    private void crawl(Game game, boolean together, float delta) {
        Player player = game.player;
        if (!crawlKey && crawlDone < crawls.length && clock >= crawls[crawlDone]) {
            crawlDone++;
            crawlKey = true;
            crawledFor = 0f;
            crawlFromX = player.x;
            crawlFromY = player.y;
            // Towards the other player (turned directly, as the mouse would), so the way ahead is open.
            if (together) player.rot = (float) Math.atan2(main.otherX() - player.x, main.otherY() - player.y);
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
        standing = stairs;
        standingIn = level;
        frames = 0;
        Main.log("coop test: standing on the stairs " + direction + " at " + stairs.x + ", " + stairs.y + " in " + level.levelName);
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
            Integer key = Actions.keyBindings.get(Actions.Action.USE);
            if (key != null && game.input != null) game.input.keyEvents.add(key);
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
            Integer key = Actions.keyBindings.get(Actions.Action.USE);
            if (key != null && game.input != null) game.input.keyEvents.add(key);
            Main.log("coop test: pressing Use on the " + PartyStairs.name(standing));
        } else if (frames == 5) {
            if (main.stairs.lastCaught == standing) {
                Main.log("coop test: the Use press put this player at the " + PartyStairs.name(standing));
            } else if (game.level == standingIn && !main.downed.meDown()) {
                Main.log("coop test: the Use press did not reach the " + PartyStairs.name(standing) + "; putting this player there directly");
                main.stairs.ready(standing, "test helper");
            }
            standing = null;
        }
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

    private static float[] times(String option) {
        String value = Dev.value(option);
        if (value == null || value.trim().isEmpty()) return new float[0];
        String[] parts = value.split(":");
        float[] out = new float[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = Float.parseFloat(parts[i].trim());
        return out;
    }

    private static float round(float seconds) {
        return Math.round(seconds * 100f) / 100f;
    }
}
