package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.animation.SpriteAnimation;
import com.interrupt.dungeoneer.gfx.drawables.DrawableSprite;
import com.interrupt.managers.MonsterManager;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;

/**
 * Monsters seen from behind. Delver draws every monster from the front, whichever way it goes; this gives
 * each monster sheet the game has loaded a back sheet and draws a monster with it while it faces away from
 * this game's camera. A back sheet made ahead of time ships with the mod for each of the game's own sheets
 * (ShippedBacks), used only when the loaded front is exactly the game's; any other front (a texture mod's, a
 * mod's own sheet, one with no shipped back) gets a back painted from it at run time (BackPainter).
 *
 * Which way a monster faces is worked out here: the game's own Monster.rotation does not keep it (it snaps
 * whenever the monster stands still, and freezes while it attacks). An alerted, hostile monster that is not
 * fleeing faces the player it goes for (on the host, the player its last turn ran against);
 * otherwise, while it walks, it faces the spot it walks to (the game's own aim, which a push from a crowd
 * does not change), and once it stands it keeps facing that way; one that has not moved since this game first
 * saw it faces the way the game's rotation had it then. Its turn is eased (TURN_RATE). The host sends the result with each
 * monster's state (Mirror), and the joiner turns its copies the same way.
 *
 * Front or back is then each game's own: the monster shows its back once it faces at least TO_BACK degrees
 * away from the line to this game's camera, and its front again once that is TO_FRONT degrees or less, and
 * never changes twice within DWELL seconds. Dying monsters, corpses and anything not a Monster keep the game's
 * own art.
 *
 * The view is switched through the monster's drawable (DrawableSprite.atlas, which the game never saves or
 * sends, and keeps until its next texture refresh): Entity.spriteAtlas and everything else the game writes is
 * left as it was. The back sheets are not the game's: they stay out of TextureAtlas's cache.
 */
final class Backs {
    /** Degrees between a monster's facing and the line to the camera: back from TO_BACK on, front again at TO_FRONT. */
    static final float TO_BACK = 110f, TO_FRONT = 70f;
    /** Seconds a view is kept at least. */
    static final float DWELL = 0.3f;
    /** Degrees a second a monster's facing turns at most. */
    static final float TURN_RATE = 540f;
    /** Slower than this (tiles a second) is standing. */
    private static final float MOVING = 0.3f;

    private static final String[] ANIMATIONS = {"walkAnimation", "attackAnimation", "rangedAttackAnimation", "castAnimation",
            "hurtAnimation", "dieAnimation", "dodgeAnimation"};
    private static final Field[] ANIMATION_FIELDS = fields(ANIMATIONS);

    private final Main main;
    /** The back sheets, by the name of the game's atlas each was made from. */
    private final Map<String, Sheet> sheets = new LinkedHashMap<String, Sheet>();
    /** The frames to paint in each sheet, from the monster list they were read from. */
    private MonsterManager jobsFrom;
    private final Map<String, List<BackPainter.Job>> jobs = new HashMap<String, List<BackPainter.Job>>();
    private ExecutorService worker;
    /** The backs shipped with the mod, for the game's own sheets (used on the worker only). */
    private final ShippedBacks shipped = new ShippedBacks();
    /** The sheet being made, which part of it, and the worker's part under way. */
    private Sheet working;
    private int stage;
    private static final int PAINTING = 1, LAYING_OUT = 2;
    private Future<?> step;
    private boolean saidNoArt;

    private Level facesLevel;
    private final IdentityHashMap<Monster, Face> faces = new IdentityHashMap<Monster, Face>();
    /** The drawables now showing a back sheet, so that they can be given the game's own back. */
    private final IdentityHashMap<DrawableSprite, Sheet> switched = new IdentityHashMap<DrawableSprite, Sheet>();
    private float pruneClock;
    /** Each other player's stand-in (Peer.standIn, Main's) as last seen here, and which of its views this game shows. */
    private final IdentityHashMap<Peer, Entity> standIns = new IdentityHashMap<Peer, Entity>();
    private final IdentityHashMap<Peer, Face> playerFaces = new IdentityHashMap<Peer, Face>();

    private final BacksTest test;
    /** In a test, every change of view is logged. */
    private final boolean logChanges = Dev.on();
    int changes, framesBack;

    /** A back sheet and the game's atlas it was made from. */
    static final class Sheet {
        final String name;
        TextureAtlas front;
        Texture frontTexture;
        TextureAtlas back;
        String failure;
        int width, height, columns;
        int[] frontPixels;
        Pixmap backPixmap;
        TextureAtlas made;
        long readMs, paintMs, uploadMs, layoutMs;
        BackPainter.Result result;
        /** Whether the back is the one shipped with the mod (ShippedBacks), not painted. */
        boolean shipped;

        Sheet(String name) {
            this.name = name;
        }
    }

    /** Which way a monster faces, and which of its views this game shows. */
    static final class Face {
        /** Degrees, world x towards world y. */
        float angle, wanted;
        boolean back, seen, directional, checked;
        float since;
        float lastX, lastY, moveClock;
        int changes;
    }

    Backs(Main main) {
        this.main = main;
        test = BacksTest.ifWanted(main, this);
    }

    /**
     * Every frame, before the game ticks and draws. With a game that is not the co-op one (or none), every
     * monster gets the game's own art back.
     */
    void frame(Game game, boolean together) {
        if (game == null) {
            restoreAll();
            return;
        }
        try {
            keepSheets();
        } catch (Throwable problem) {
            if (!saidNoArt) {
                saidNoArt = true;
                Main.log("backs: could not make the back views, so monsters show their fronts: " + problem);
                LogFile.problem("back views", problem);
            }
        }
        if (test != null) test.frame(game, together);
        view(game, together);
    }

    // The sheets

    /** Makes a back sheet for each monster sheet, and again whenever the game's sheet is a new one. */
    private void keepSheets() {
        MonsterManager manager = Game.GetMonsterManager();
        if (manager == null || manager.monsters == null) return;
        if (manager != jobsFrom) readJobs(manager);
        if (step != null) {
            if (!step.isDone()) return;
            nextStep();
            return;
        }
        for (Map.Entry<String, List<BackPainter.Job>> entry : jobs.entrySet()) {
            String name = entry.getKey();
            TextureAtlas front = TextureAtlas.cachedAtlases.get(name);
            Sheet sheet = sheets.get(name);
            if (front == null) continue;
            if (sheet != null && sheet.front == front && (front.texture == sheet.frontTexture || !front.didLoad)) continue;
            // New, or the game's art was loaded again (a texture refresh, a mod's sheet): made again.
            if (sheet != null) drop(sheet, "the game's sheet " + name + " is a new one");
            start(name, front, entry.getValue());
            return;   // one sheet at a time
        }
    }

    /** Which frames of which sheet each monster in the game's list uses. */
    private void readJobs(MonsterManager manager) {
        jobsFrom = manager;
        jobs.clear();
        Map<String, Map<Integer, BackPainter.Job>> byFrame = new HashMap<String, Map<Integer, BackPainter.Job>>();
        int monsters = 0, skipped = 0;
        for (Map.Entry<String, com.badlogic.gdx.utils.Array<Monster>> theme : manager.monsters.entrySet()) {
            for (Monster monster : theme.getValue()) {
                String atlas = atlasName(monster);
                if (atlas == null) continue;
                if (directional(monster)) {
                    // Already drawn from more than one side (a mod's monster): left as it is.
                    skipped++;
                    continue;
                }
                monsters++;
                BackPainter.Recipe recipe = BackPainter.recipeFor(theme.getKey(), monster.name);
                Map<Integer, BackPainter.Job> frames = byFrame.get(atlas);
                if (frames == null) byFrame.put(atlas, frames = new HashMap<Integer, BackPainter.Job>());
                Map<Integer, Boolean> mine = new LinkedHashMap<Integer, Boolean>();
                mine.put(monster.tex, false);
                mine.put(monster.tex + 1, false);
                SpriteAnimation attack = animation(monster, 1);
                if (attack == null && monster.hasAttackAnim) mine.put(monster.tex + 2, false);
                for (int i = 0; i < ANIMATION_FIELDS.length; i++) {
                    SpriteAnimation animation = animation(monster, i);
                    if (animation == null) continue;
                    boolean dying = ANIMATIONS[i].equals("dieAnimation");
                    for (int frame = animation.start; frame <= animation.end && frame - animation.start < 256; frame++) {
                        Boolean was = mine.get(frame);
                        mine.put(frame, (was != null && was) || dying);
                    }
                }
                for (Map.Entry<Integer, Boolean> frame : mine.entrySet()) {
                    // The first monster to use a frame paints it.
                    if (frames.containsKey(frame.getKey())) continue;
                    frames.put(frame.getKey(), new BackPainter.Job(frame.getKey(), recipe, monster.tex, frame.getValue(), monster.name));
                }
            }
        }
        for (Map.Entry<String, Map<Integer, BackPainter.Job>> entry : byFrame.entrySet()) {
            jobs.put(entry.getKey(), new ArrayList<BackPainter.Job>(entry.getValue().values()));
        }
        Main.log("backs: " + monsters + " monsters on " + jobs.size() + " sheets " + jobs.keySet()
                + (skipped > 0 ? "; " + skipped + " already drawn from several sides, left alone" : ""));
    }

    /**
     * Starts making a sheet's back. Only what needs the game's thread runs there (making the texture, a few
     * milliseconds); reading the picture, painting and laying the atlas out run on a worker thread.
     */
    private void start(String name, final TextureAtlas front, final List<BackPainter.Job> list) {
        final Sheet sheet = new Sheet(name);
        sheets.put(name, sheet);
        try {
            front.loadIfNeeded();
            if (front.texture == null) throw new IllegalStateException("the game's sheet has no texture");
        } catch (Throwable problem) {
            fail(sheet, problem);
            return;
        }
        sheet.front = front;
        sheet.frontTexture = front.texture;
        sheet.columns = front.columns;
        final String filename = front.filename;
        final String base = sheetFile(filename);
        final int textureWidth = front.texture.getWidth(), textureHeight = front.texture.getHeight();
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread thread = new Thread(r, "Delver Multiplayer back views");
                    thread.setDaemon(true);
                    thread.setPriority(Thread.MIN_PRIORITY);
                    return thread;
                }
            });
        }
        working = sheet;
        stage = PAINTING;
        step = worker.submit(new Runnable() {
            @Override
            public void run() {
                long began = System.nanoTime();
                Pixmap picture = Art.loadPixmap(filename);
                try {
                    sheet.width = picture.getWidth();
                    sheet.height = picture.getHeight();
                    if (sheet.width != textureWidth || sheet.height != textureHeight) {
                        throw new IllegalStateException("the sheet's picture (" + sheet.width + " by " + sheet.height + ") is not the game's texture ("
                                + textureWidth + " by " + textureHeight + ")");
                    }
                    sheet.frontPixels = pixels(picture);
                } finally {
                    picture.dispose();
                }
                sheet.readMs = (System.nanoTime() - began) / 1000000L;
                began = System.nanoTime();
                // Made ahead of time and shipped with the mod, when the front is the game's own; else painted.
                int[] back = shipped.backFor(base, sheet.frontPixels, sheet.width, sheet.height);
                if (back != null) {
                    sheet.shipped = true;
                } else {
                    BackPainter.Result result = new BackPainter.Result();
                    back = BackPainter.derive(sheet.frontPixels, sheet.width, sheet.height, sheet.columns, list, result);
                    sheet.result = result;
                }
                Pixmap pixmap = new Pixmap(sheet.width, sheet.height, Pixmap.Format.RGBA8888);
                ByteBuffer bytes = pixmap.getPixels();
                bytes.clear();
                for (int pixel : back) bytes.putInt(pixel);
                bytes.flip();
                sheet.backPixmap = pixmap;
                sheet.paintMs = (System.nanoTime() - began) / 1000000L;
                if (test != null) test.dump(sheet, back, list);
                sheet.frontPixels = null;
            }
        });
    }

    /** The worker has done its part of the sheet being made: the next part. */
    private void nextStep() {
        final Sheet sheet = working;
        Future<?> done = step;
        step = null;
        try {
            done.get();
        } catch (Throwable problem) {
            working = null;
            if (sheet.backPixmap != null) sheet.backPixmap.dispose();
            sheet.backPixmap = null;
            fail(sheet, problem instanceof java.util.concurrent.ExecutionException && problem.getCause() != null ? problem.getCause() : problem);
            return;
        }
        // The game moved on meanwhile (its art loaded again): this one is not wanted.
        boolean wanted = sheets.get(sheet.name) == sheet;
        if (stage == PAINTING) {
            if (!wanted) {
                sheet.backPixmap.dispose();
                working = null;
                return;
            }
            long began = System.nanoTime();
            final Texture texture = new Texture(sheet.backPixmap);
            if (sheet.front.filter) texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            sheet.uploadMs = (System.nanoTime() - began) / 1000000L;
            stage = LAYING_OUT;
            step = worker.submit(new Runnable() {
                @Override
                public void run() {
                    long began = System.nanoTime();
                    try {
                        // As the game makes its own sheets, but from this picture (and outside its cache).
                        TextureAtlas front = sheet.front;
                        TextureAtlas atlas = new TextureAtlas(sheet.columns, texture, sheet.backPixmap);
                        atlas.name = front.name;
                        atlas.filename = front.filename;
                        atlas.scale = front.scale;
                        atlas.y_offset = front.y_offset;
                        atlas.shader = front.shader;
                        atlas.filter = front.filter;
                        atlas.rowScale = front.rowScale;
                        // Made already: nothing for the game to load (it would look for a file).
                        atlas.didLoad = true;
                        sheet.made = atlas;
                    } finally {
                        sheet.backPixmap.dispose();
                        sheet.backPixmap = null;
                        sheet.layoutMs = (System.nanoTime() - began) / 1000000L;
                    }
                }
            });
            return;
        }
        working = null;
        if (!wanted) {
            sheet.made.texture.dispose();
            return;
        }
        sheet.back = sheet.made;
        sheet.made = null;
        BackPainter.Result r = sheet.result;
        String what = sheet.shipped ? "the shipped sheet; on another thread read in " + sheet.readMs + " ms, read the shipped back in " + sheet.paintMs + " ms"
                : r.painted + " frames painted, " + r.flat + " lying frames and " + r.empty + " empty ones kept; on another thread read in "
                + sheet.readMs + " ms, painted in " + sheet.paintMs + " ms";
        Main.log("backs: made the back of " + sheet.name + " (" + sheet.front.filename + ", " + sheet.width + " by " + sheet.height + ", cells of "
                + sheet.width / sheet.columns + "): " + what + ", laid out in " + sheet.layoutMs + " ms; on the game's thread made a texture in "
                + sheet.uploadMs + " ms");
    }

    private void fail(Sheet sheet, Throwable problem) {
        sheet.failure = String.valueOf(problem);
        sheet.frontPixels = null;
        Main.log("backs: " + sheet.name + " keeps its fronts: " + problem);
    }

    /** A sheet no longer wanted: whatever shows it goes back to the game's own, and its texture is freed. */
    private void drop(Sheet sheet, String why) {
        for (Iterator<Map.Entry<DrawableSprite, Sheet>> it = switched.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<DrawableSprite, Sheet> entry = it.next();
            if (entry.getValue() != sheet) continue;
            if (entry.getKey().atlas == sheet.back) entry.getKey().refreshTextureAtlas();
            it.remove();
        }
        if (sheet.back != null && sheet.back.texture != null) sheet.back.texture.dispose();
        sheet.back = null;
        sheets.remove(sheet.name);
        Main.log("backs: dropped the back of " + sheet.name + " (" + why + ")");
    }

    /** The name of a sheet's file without folder or ".png" (entities_dungeon), as ShippedBacks names it. */
    static String sheetFile(String filename) {
        String base = new java.io.File(String.valueOf(filename)).getName();
        return base.toLowerCase(java.util.Locale.ROOT).endsWith(".png") ? base.substring(0, base.length() - 4) : base;
    }

    /** RGBA8888 ints, row by row from the top, whatever the picture's own format. */
    static int[] pixels(Pixmap pixmap) {
        Pixmap rgba = pixmap;
        if (pixmap.getFormat() != Pixmap.Format.RGBA8888) {
            rgba = new Pixmap(pixmap.getWidth(), pixmap.getHeight(), Pixmap.Format.RGBA8888);
            rgba.setBlending(Pixmap.Blending.None);
            rgba.drawPixmap(pixmap, 0, 0);
        }
        try {
            ByteBuffer bytes = rgba.getPixels();
            int[] out = new int[rgba.getWidth() * rgba.getHeight()];
            bytes.position(0);
            for (int i = 0; i < out.length; i++) out[i] = bytes.getInt();
            bytes.position(0);
            return out;
        } finally {
            if (rgba != pixmap) rgba.dispose();
        }
    }

    // The view

    private void view(Game game, boolean together) {
        Level level = game.level;
        if (level != facesLevel) {
            facesLevel = level;
            faces.clear();
            switched.clear();
        }
        if (GameManager.renderer == null || GameManager.renderer.camera == null) return;
        Vector3 camera = GameManager.renderer.camera.position;
        float cameraX = camera.x, cameraY = camera.z;
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.1f);
        boolean hosting = main.hosting();
        framesBack = 0;
        floors = Floors.on(level);
        Array<Entity> entities = level.entities;
        for (int i = 0; i < entities.size; i++) {
            Entity entity = entities.get(i);
            if (!(entity instanceof Monster) || !(entity.drawable instanceof DrawableSprite)) continue;
            Monster monster = (Monster) entity;
            DrawableSprite drawable = (DrawableSprite) entity.drawable;
            Sheet sheet = sheetShowing(drawable);
            if (sheet == null) continue;
            Face face = faces.get(monster);
            if (face == null) {
                faces.put(monster, face = new Face());
                face.directional = directional(monster);
                face.lastX = monster.x;
                face.lastY = monster.y;
            }
            boolean back = false;
            boolean alive = entity.isActive && monster.isAlive() && !(!hosting && main.mirror.hostSaysDead(monster));
            if (alive && !face.directional) {
                turn(game, monster, face, together, hosting, delta);
                back = decide(monster, face, cameraX, cameraY, delta);
            } else {
                face.back = false;
            }
            TextureAtlas wanted = back && sheet.back != null ? sheet.back : sheet.front;
            if (drawable.atlas != wanted) drawable.atlas = wanted;
            if (wanted == sheet.back) {
                switched.put(drawable, sheet);
                framesBack++;
            } else {
                switched.remove(drawable);
            }
        }
        viewPlayers(cameraX, cameraY, delta);
        pruneClock += delta;
        if (pruneClock > 2f) {
            pruneClock = 0f;
            for (Iterator<Monster> it = faces.keySet().iterator(); it.hasNext(); ) {
                Monster monster = it.next();
                if (!monster.isActive || !entities.contains(monster, true)) it.remove();
            }
        }
    }

    /**
     * Every other player, drawn as one of the game's monsters (Figure): from behind while they look away from
     * this game's camera. Which way each looks is what their own game sends with their position; front or back
     * is settled as for a monster, each player on their own. Knocked down, they lie as the game draws it.
     */
    private void viewPlayers(float cameraX, float cameraY, float delta) {
        java.util.List<Peer> peers = main.peers();
        // Players who have left (a new Peer comes for anyone who joins again) are forgotten.
        standIns.keySet().retainAll(peers);
        playerFaces.keySet().retainAll(peers);
        for (Peer peer : peers) viewPlayer(peer, cameraX, cameraY, delta);
    }

    private void viewPlayer(Peer peer, float cameraX, float cameraY, float delta) {
        Entity standIn = peer.standIn();
        if (standIn == null || !(standIn.drawable instanceof DrawableSprite)) {
            standIns.remove(peer);
            playerFaces.remove(peer);
            return;
        }
        DrawableSprite drawable = (DrawableSprite) standIn.drawable;
        Sheet sheet = sheetShowing(drawable);
        if (sheet == null) return;
        Face face = playerFaces.get(peer);
        if (standIn != standIns.get(peer) || face == null) {
            standIns.put(peer, standIn);
            playerFaces.put(peer, face = new Face());
        }
        boolean back = false;
        if (main.downed.knocked(peer)) {
            face.back = false;
            face.checked = false;
        } else {
            // A player's rot is atan2(x, y) of the way they look.
            double rot = peer.rot();
            face.angle = degrees((float) Math.cos(rot), (float) Math.sin(rot));
            float[] at = stacked(standIn, cameraX, cameraY);
            float away = Math.abs(wrap(face.angle - degrees(cameraY - at[1], cameraX - at[0])));
            int settled = settle(face, away, delta);
            back = face.back;
            if (logChanges && settled != SAME) {
                Main.log("backs: " + (peer == main.firstPeer() ? "the other player" : peer.toString()) + " at " + round(standIn.x) + ", " + round(standIn.y)
                        + (settled == FIRST ? " first seen from the " : " now seen from the ") + (back ? "back" : "front") + " (looking " + Math.round(face.angle)
                        + ", the camera " + Math.round(away) + " degrees round from that; frame " + standIn.tex + (settled == FIRST ? "" : ", change " + face.changes)
                        + (peer == main.firstPeer() ? "; " + peer : "") + ")");
            }
        }
        TextureAtlas wanted = back && sheet.back != null ? sheet.back : sheet.front;
        if (drawable.atlas != wanted) drawable.atlas = wanted;
        if (wanted == sheet.back) switched.put(drawable, sheet);
        else switched.remove(drawable);
    }

    /** Whether this game shows this player's back now (they look away from this game's camera). */
    boolean showsBack(Peer peer) {
        if (peer == null) return false;
        Entity standIn = standIns.get(peer);
        Face face = playerFaces.get(peer);
        return standIn != null && face != null && face.back && standIn == peer.standIn() && standIn.drawable instanceof DrawableSprite
                && switched.containsKey(standIn.drawable);
    }

    /** The sheet whose front or back the drawable shows now; null if it shows another atlas. */
    private Sheet sheetShowing(DrawableSprite drawable) {
        TextureAtlas atlas = drawable.atlas;
        if (atlas == null) return null;
        for (Sheet sheet : sheets.values()) {
            if (atlas == sheet.front || (atlas == sheet.back && atlas != null)) return sheet;
        }
        return null;
    }

    /** Turns the monster's facing towards the way it should face, at TURN_RATE at most. */
    private void turn(Game game, Monster monster, Face face, boolean together, boolean hosting, float delta) {
        float hostSays = hosting ? Float.NaN : main.mirror.hostFacing(monster);
        if (!face.seen) {
            face.seen = true;
            // At first sight, the way the game's rotation has it (rotation z is 0 facing +x, -90 facing +y).
            face.angle = face.wanted = Float.isNaN(hostSays) ? -monster.getRotation().z : hostSays;
        }
        // Whether it is on the move, over a fifth of a second at a time; and which way it means to go then:
        // towards the spot it walks to (the game's own aim, which a push from a crowd does not change), or
        // the way it went when that spot is reached.
        face.moveClock += delta;
        float movedAngle = Float.NaN;
        if (face.moveClock >= 0.2f) {
            float dx = monster.x - face.lastX, dy = monster.y - face.lastY;
            if (Math.hypot(dx, dy) > MOVING * face.moveClock) {
                float tx = monster.targetx - monster.x, ty = monster.targety - monster.y;
                movedAngle = Math.abs(tx) + Math.abs(ty) > 0.3f ? degrees(ty, tx) : degrees(dy, dx);
            }
            face.lastX = monster.x;
            face.lastY = monster.y;
            face.moveClock = 0f;
        }
        if (!Float.isNaN(hostSays)) {
            face.wanted = hostSays;
        } else if (monster.hostile && monster.alerted && !monster.fleeing) {
            // Facing whoever it goes for.
            float tx, ty;
            Peer target = hosting && together ? main.monsters.targetOf(monster) : null;
            if (target != null && target.here()) {
                tx = target.x();
                ty = target.y();
            } else {
                tx = game.player.x;
                ty = game.player.y;
            }
            if (Math.abs(tx - monster.x) + Math.abs(ty - monster.y) > 0.05f) face.wanted = degrees(ty - monster.y, tx - monster.x);
        } else if (!Float.isNaN(movedAngle)) {
            face.wanted = movedAngle;
        }
        float step = TURN_RATE * delta;
        float off = wrap(face.wanted - face.angle);
        face.angle = wrap(face.angle + Math.max(-step, Math.min(step, off)));
    }

    /** Whether this frame's level is a Custom Game level of floors (Floors). */
    private boolean floors;
    private final float[] stackedAt = new float[2];

    /**
     * Where a thing is seen from the camera: where it is, or in a level of floors, the spot on the camera's floor right
     * above or below it (Custom Game draws another floor's things there).
     */
    private float[] stacked(Entity thing, float cameraX, float cameraY) {
        stackedAt[0] = thing.x;
        stackedAt[1] = thing.y;
        if (!floors) return stackedAt;
        float[] by = new float[2];
        Floors.shift(thing.x, thing.y, cameraX, cameraY, by);
        stackedAt[0] += by[0];
        stackedAt[1] += by[1];
        return stackedAt;
    }

    /** Front or back, from where this game's camera is, with the dead band and the dwell. */
    private boolean decide(Monster monster, Face face, float cameraX, float cameraY, float delta) {
        float[] at = stacked(monster, cameraX, cameraY);
        float toCamera = degrees(cameraY - at[1], cameraX - at[0]);
        float away = Math.abs(wrap(face.angle - toCamera));
        int settled = settle(face, away, delta);
        if (settled == FIRST) {
            if (logChanges) {
                Main.log("backs: " + monster.name + " at " + round(monster.x) + ", " + round(monster.y) + " first seen from the " + (face.back ? "back" : "front")
                        + " (facing " + Math.round(face.angle) + ", the camera " + Math.round(away) + " degrees round from that)");
            }
            return face.back;
        }
        if (settled == CHANGED) {
            changes++;
            if (logChanges) {
                Main.log("backs: " + monster.name + " at " + round(monster.x) + ", " + round(monster.y) + " now shows its " + (face.back ? "back" : "front")
                        + " (facing " + Math.round(face.angle) + ", the camera " + Math.round(away) + " degrees round from that; frame " + monster.tex
                        + ", change " + face.changes + " for it)");
            }
        }
        return face.back;
    }

    private static final int SAME = 0, FIRST = 1, CHANGED = 2;

    /** Front or back for a facing `away` degrees round from the line to the camera; says whether the view is the first or a new one. */
    private static int settle(Face face, float away, float delta) {
        if (!face.checked) {
            // First look: whichever side is nearer.
            face.checked = true;
            face.back = away > 90f;
            face.since = 0f;
            return FIRST;
        }
        face.since += delta;
        boolean was = face.back;
        if (face.since >= DWELL) {
            if (!face.back && away >= TO_BACK) face.back = true;
            else if (face.back && away <= TO_FRONT) face.back = false;
        }
        if (face.back == was) return SAME;
        face.since = 0f;
        face.changes++;
        return CHANGED;
    }

    /** Host: the way the monster faces, for the joiner (degrees); its game rotation's way if not worked out yet. */
    float facing(Monster monster) {
        Face face = faces.get(monster);
        return face != null && face.seen ? face.angle : -monster.getRotation().z;
    }

    /** Whether this game shows the monster's back now. */
    boolean showsBack(Monster monster) {
        Face face = faces.get(monster);
        return face != null && face.back && monster.drawable instanceof DrawableSprite && switched.containsKey(monster.drawable);
    }

    /** Every monster this changed shows the game's own art again. */
    void restoreAll() {
        for (DrawableSprite drawable : switched.keySet()) drawable.refreshTextureAtlas();
        switched.clear();
        faces.clear();
        facesLevel = null;
        standIns.clear();
        playerFaces.clear();
    }

    // Helpers

    /** The name of the game's atlas the monster is drawn from, as DrawableSprite.refreshTextureAtlas finds it. */
    private static String atlasName(Entity monster) {
        if (monster.spriteAtlas != null && TextureAtlas.cachedAtlases.get(monster.spriteAtlas) != null) return monster.spriteAtlas;
        return monster.artType == null ? null : monster.artType.toString();
    }

    /** Whether any of its animations already picks a frame by the side it is seen from. */
    private static boolean directional(Monster monster) {
        for (int i = 0; i < ANIMATION_FIELDS.length; i++) {
            SpriteAnimation animation = animation(monster, i);
            if (animation != null && animation.directions > 1) return true;
        }
        return false;
    }

    private static SpriteAnimation animation(Monster monster, int index) {
        Field field = ANIMATION_FIELDS[index];
        if (field == null) return null;
        try {
            return (SpriteAnimation) field.get(monster);
        } catch (IllegalAccessException impossible) {
            return null;
        }
    }

    private static Field[] fields(String... names) {
        Field[] out = new Field[names.length];
        for (int i = 0; i < names.length; i++) {
            try {
                out[i] = Monster.class.getDeclaredField(names[i]);
                out[i].setAccessible(true);
            } catch (Throwable missing) {
                out[i] = null;
            }
        }
        return out;
    }

    static float degrees(float y, float x) {
        return (float) Math.toDegrees(Math.atan2(y, x));
    }

    /** An angle in (-180, 180]. */
    static float wrap(float degrees) {
        float a = degrees % 360f;
        if (a > 180f) a -= 360f;
        if (a <= -180f) a += 360f;
        return a;
    }

    static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
