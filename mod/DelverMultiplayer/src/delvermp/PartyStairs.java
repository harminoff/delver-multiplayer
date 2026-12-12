package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Stairs;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * The floor changes only when every living player is at the same stairs.
 *
 * In the game a player takes the stairs by pressing Use on them (Player.Use picks the entity in the middle
 * of the screen, Stairs.use calls Game.changeLevel). While two games are connected, that Use press is taken
 * out of the game's input before the game ticks, so the game never sees it; instead the player is "at the
 * stairs" for as long as they stay within reach of them, and both games say so to each other. When every
 * player who is not down is at the same stairs, and nobody is down, the host's game takes them in the
 * game's own way (Stairs.changeLevel) and Main's level transfer brings the joiner along.
 *
 * The game's other way between levels in normal play is a warp (TriggeredWarp: in the base game's levels,
 * the camp's waterfall cave and its way into the intro, and the Well's pit, with ways back). It is a
 * trigger, fired by Use, by walking into it or by another trigger; its tick
 * is where it notices a touch and where a fired warp goes, so its tick is held back (the game's own
 * skipTick) until the party goes through it, and a Use on it or a touch counts as being at it.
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
    private Method pickEntity;
    private boolean pickFailed;
    private Field triggerStatus;
    /** For the test helper: the last stairs (or warp) a Use press was caught on. */
    Entity lastCaught;
    /** The last warp that fired and was held back, so the log says it once. */
    private TriggeredWarp heldBack;

    // What other features and the test helper may ask.

    /** What this player is waiting at, or null. */
    Entity mine() {
        return mine;
    }

    byte theirKind() {
        return theirKind;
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

        holdWarps(game);
        catchUse(game);

        if (mine != null && (main.downed.meDown() || !mine.isActive || !inLevel(level, mine) || distance(player, mine) > REACH)) {
            Main.log("left the " + name(mine) + (main.downed.meDown() ? " (down)" : ""));
            mine = null;
        }
        sayClock += Gdx.graphics.getDeltaTime();
        if (sayClock >= SAY_EVERY || kind(mine) != saidKind) say();

        Downed downed = main.downed;
        if (host && goingThrough == null && mine != null && together && same(mine) && !downed.anyDown()) {
            go(game);
            return;
        }
        status(together, downed);
    }

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type == Link.READY) {
            if (body.remaining() < 9) return true;
            theirKind = body.get();
            theirX = body.getFloat();
            theirY = body.getFloat();
            return true;
        }
        if (type == Link.GO) {
            byte kind = body.remaining() > 0 ? body.get() : NONE;
            mine = null;
            theirKind = NONE;
            main.tell("Everyone is at the " + label(kind) + ": the party goes");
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
        goingThrough = null;
        knownLevel = null;
        askedAgain = false;
        saidKind = -1;
        lastStatus = "";
    }

    /** Host: everyone is here. Takes the stairs (or warp) the game's own way. */
    private void go(Game game) {
        Entity through = mine;
        byte kind = kind(through);
        goingThrough = through;
        goingClock = 0f;
        mine = null;
        theirKind = NONE;
        main.send(Link.GO, new byte[] {kind});
        main.tell("Everyone is at the " + name(through) + ": the party goes");
        if (through instanceof Stairs) {
            // Game.changeLevel: the level change screen, or for the way out, the game's own checks.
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
        }
        boolean touching = warp.triggerType != Trigger.TriggerType.USE && Math.abs(player.x - warp.x) < warp.collision.x + player.collision.x
                && Math.abs(player.y - warp.y) < warp.collision.y + player.collision.y && Math.abs(player.z - warp.z) < 1f;
        if ((fired && distance(player, warp) <= REACH) || (touching && mine != warp)) ready(warp, fired ? "it fired" : "walked into it");
    }

    /** A Use press on stairs (or a warp) is taken from the game's input; the player is at them instead. */
    private void catchUse(Game game) {
        Player player = game.player;
        GameInput input = game.input;
        if (input == null || player.isDead || main.downed.meDown() || OverlayManager.instance == null) return;
        if (OverlayManager.instance.shouldPauseGame()) return;
        if (OverlayManager.instance.current() != null && OverlayManager.instance.current().catchInput) return;
        if (!input.doUseAction() && !(Player.controllerState != null && Player.controllerState.buttonEvents.contains(Actions.Action.USE, true))) return;
        Entity centered = picked(game);
        boolean stairs = centered instanceof Stairs && distance(player, centered) <= USE_REACH;
        boolean warp = centered instanceof TriggeredWarp && centered.isActive;
        if (!stairs && !warp) return;
        consumeUse(input);
        lastCaught = centered;
        ready(centered, "Use");
    }

    /** What the game's Use would act on: the entity in the middle of the screen (Player.pickEntity). */
    private Entity picked(Game game) {
        if (pickFailed) return null;
        try {
            if (pickEntity == null) {
                pickEntity = Player.class.getDeclaredMethod("pickEntity", Level.class, int.class, int.class, float.class);
                pickEntity.setAccessible(true);
            }
            return (Entity) pickEntity.invoke(game.player, game.level, Gdx.graphics.getWidth() / 2, Gdx.graphics.getHeight() / 2, 0.7f);
        } catch (Throwable problem) {
            pickFailed = true;
            Main.log("cannot see what the player is using, so the stairs are not held back: " + problem);
            return null;
        }
    }

    /** Takes this frame's Use press out of the game's input, from the keyboard, mouse and gamepad. */
    private static void consumeUse(GameInput input) {
        Integer key = Actions.keyBindings.get(Actions.Action.USE);
        if (key != null) {
            while (input.keyEvents.removeValue(key)) {
                // every copy
            }
        }
        Options options = Options.instance;
        if (options != null) {
            if (options.mouseButton1Action == Actions.Action.USE) clearFlag(input, "newlyPressedMouse1");
            if (options.mouseButton2Action == Actions.Action.USE) clearFlag(input, "newlyPressedMouse2");
            if (options.mouseButton3Action == Actions.Action.USE) clearFlag(input, "newlyPressedMouse3");
        }
        if (Player.controllerState != null) {
            while (Player.controllerState.buttonEvents.removeValue(Actions.Action.USE, true)) {
                // every copy
            }
        }
        if (input.gamepadManager != null && input.gamepadManager.controllerState != null) {
            while (input.gamepadManager.controllerState.buttonEvents.removeValue(Actions.Action.USE, true)) {
                // every copy
            }
        }
    }

    private static void clearFlag(GameInput input, String name) {
        try {
            Field field = GameInput.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setBoolean(input, false);
        } catch (Throwable problem) {
            Main.log("could not clear " + name + ": " + problem);
        }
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
        return theirKind == kind(at) && Math.hypot(theirX - at.x, theirY - at.y) <= SAME;
    }

    private void say() {
        sayClock = 0f;
        saidKind = kind(mine);
        ByteBuffer body = ByteBuffer.allocate(9);
        body.put(saidKind).putFloat(mine == null ? 0f : mine.x).putFloat(mine == null ? 0f : mine.y);
        main.send(Link.READY, body.array());
    }

    /** Tells this player who the party is waiting for. */
    private void status(boolean together, Downed downed) {
        String text = "";
        if (mine != null) {
            if (!together) text = "Waiting at the " + name(mine) + " for the other player to arrive";
            else if (downed.otherDown()) text = "The stairs stay shut while the other player is down: revive them first";
            else if (same(mine)) text = "Everyone is at the " + name(mine);
            else text = "Waiting at the " + name(mine) + " for the other player";
        } else if (together && theirKind != NONE && !downed.meDown()) {
            text = downed.otherDown() ? "" : "The other player is waiting at the " + label(theirKind);
        }
        showClock += Gdx.graphics.getDeltaTime();
        if (!text.equals(lastStatus)) {
            lastStatus = text;
            if (!text.isEmpty()) Main.log(text);
            showClock = SHOW_EVERY;
        }
        if (!text.isEmpty() && showClock >= SHOW_EVERY && downed.reviving() == 0f) {
            showClock = 0f;
            Game.ShowMessage(text, SHOW_EVERY + 0.5f);
        }
    }

    /** For the log: the ways out of a level the rule knows about. */
    private static void describe(Level level) {
        StringBuilder out = new StringBuilder();
        for (Array<Entity> entities : lists(level)) for (Entity entity : entities) {
            if (entity instanceof Stairs) out.append("; ").append(name(entity)).append(" at ").append(entity.x).append(", ").append(entity.y);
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
        return label(kind(at));
    }
}
