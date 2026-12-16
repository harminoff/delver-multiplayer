package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Mover;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Key;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.input.Actions;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Test-only: the spider pit (levels/spider-pit.bin, reached from a shop level), and what sets things off in a level
 * (DELVERMP_TEST).
 *
 *   pit=T      host: T seconds after both players are in a dungeon level, take the game's own warp to the spider pit
 *   wiring     list, once a level, everything with an id or that sets something off, with what it sets off
 *   pitwatch   in the pit, log every mover that moves, every monster that comes and every trigger's change
 *   pitgo=T:X:Y+T:X:Y...   in the pit, T seconds after arriving, put this player at X, Y (on its floor)
 *   pitwalk=T:X:Y:S        in the pit, at T, face X, Y and hold the walk key for S seconds, as a player does
 */
final class PitTest extends Feature {
    private final float pitAt = Dev.value("pit") == null ? -1f : Float.parseFloat(Dev.value("pit"));
    private final boolean wiring = Dev.has("wiring"), watch = Dev.has("pitwatch");
    private final java.util.Map<Entity, String> seen = new java.util.IdentityHashMap<Entity, String>();
    private final float[][] go = plan("pitgo"), walk = plan("pitwalk");
    private int went;
    private boolean walking;
    private boolean gone;
    private float clock = -1f, look;
    private Level level;

    static boolean inPit(Level level) {
        return level != null && level.levelFileName != null && level.levelFileName.contains("spider-pit");
    }

    @Override
    void frame(Game game, boolean together) {
        if (pitAt < 0f && !wiring && !watch) return;
        float delta = Gdx.graphics.getDeltaTime();
        if (game.level != level) {
            level = game.level;
            clock = -1f;
            seen.clear();
            went = 0;
        }
        if (level == null || !together) return;
        if (clock < 0f) {
            clock = 0f;
            Main.log("pit test: both players in " + level.levelName + " (" + level.levelFileName + ")");
            if (wiring) list();
        }
        clock += delta;
        if (pitAt >= 0f && !gone && main.hosting() && clock > pitAt && level.levelName != null && level.levelName.startsWith("Dungeon")) {
            gone = true;
            TriggeredWarp warp = new TriggeredWarp();
            warp.levelToLoad = "levels/spider-pit.bin";
            warp.levelName = "PIT";
            warp.generated = false;
            Main.log("pit test: to the spider pit");
            game.warpToLevel("pit-test", warp);
            return;
        }
        if (inPit(level)) move(game);
        look += delta;
        if (watch && look > 0.1f) {
            look = 0f;
            for (Array<Entity> list : Ids.lists(level)) {
                for (int i = 0; list != null && i < list.size; i++) note(list.get(i));
            }
        }
    }

    private static float[][] plan(String option) {
        String value = Dev.value(option);
        if (value == null) return new float[0][];
        String[] steps = value.split("\\+");
        float[][] plan = new float[steps.length][];
        for (int i = 0; i < steps.length; i++) {
            String[] parts = steps[i].split(":");
            plan[i] = new float[parts.length];
            for (int n = 0; n < parts.length; n++) plan[i][n] = Float.parseFloat(parts[n].trim());
        }
        return plan;
    }

    private void move(Game game) {
        Player me = game.player;
        if (went < go.length && clock > go[went][0]) {
            me.x = go[went][1];
            me.y = go[went][2];
            me.z = level.getTile((int) me.x, (int) me.y).getFloorHeight(me.x, me.y) + 0.5f;
            me.xa = me.ya = me.za = 0f;
            Main.log("pit test: " + Mirror.round(clock) + " s, this player put at " + Mirror.round(me.x) + ", " + Mirror.round(me.y) + ", " + Mirror.round(me.z));
            went++;
        }
        boolean now = false;
        for (float[] step : walk) {
            if (clock < step[0] || clock > step[0] + step[3]) continue;
            now = true;
            me.rot = (float) Math.atan2(step[1] - me.x, step[2] - me.y);
        }
        Integer key = Actions.keyBindings.get(Actions.Action.FORWARD);
        if (now || walking) game.input.keysDown[key] = now;
        if (walking && !now) Main.log("pit test: " + Mirror.round(clock) + " s, walked as far as " + Mirror.round(me.x) + ", " + Mirror.round(me.y) + ", " + Mirror.round(me.z));
        walking = now;
    }

    private void note(Entity entity) {
        String now = entity instanceof Mover ? "at height " + Mirror.round(entity.z) : entity instanceof Monster ? "here"
                : entity instanceof Trigger ? String.valueOf(((Trigger) entity).getTriggerStatus()) : null;
        if (now == null) return;
        String before = seen.put(entity, now);
        if (now.equals(before) || before == null && !(entity instanceof Monster && clock > 1f)) return;
        Main.log("pit test: " + Mirror.round(clock) + " s, " + (entity instanceof Monster ? ((Monster) entity).name : entity.getClass().getSimpleName() + " " + entity.id)
                + " " + now + ", at " + Mirror.round(entity.x) + ", " + Mirror.round(entity.y));
    }

    private void list() {
        for (Array<Entity> list : Ids.lists(level)) {
            for (int i = 0; list != null && i < list.size; i++) describe(list.get(i), "");
        }
    }

    private static void describe(Entity entity, String indent) {
        StringBuilder text = new StringBuilder();
        for (Class<?> c = entity.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                String name = field.getName();
                if (Modifier.isStatic(field.getModifiers()) || !(name.equals("id") || name.startsWith("trigger") || name.startsWith("onlyTrig")
                        || name.equals("moverMode") || name.equals("moverEndMode") || name.equals("waitForTrigger") || name.equals("movesBy")
                        || name.startsWith("monster") || name.equals("spawnAmount"))) continue;
                try {
                    field.setAccessible(true);
                    Object value = field.get(entity);
                    if (value == null || "".equals(value)) continue;
                    text.append(", ").append(name).append(' ').append(value);
                } catch (Exception hidden) {
                }
            }
        }
        boolean wired = text.indexOf(", id ") >= 0 || text.indexOf("trigger") >= 0 || entity instanceof Key || entity instanceof Mover;
        if (!wired || entity instanceof Monster) return;
        Main.log("wiring: " + indent + entity.getClass().getSimpleName() + " " + (entity instanceof com.interrupt.dungeoneer.entities.Item
                ? ((com.interrupt.dungeoneer.entities.Item) entity).name + " " : "") + "at " + Mirror.round(entity.x) + ", " + Mirror.round(entity.y) + ", "
                + Mirror.round(entity.z) + " size " + entity.collision + (entity.isSolid ? " solid" : "") + (entity.persists ? "" : " not kept") + text);
    }
}
