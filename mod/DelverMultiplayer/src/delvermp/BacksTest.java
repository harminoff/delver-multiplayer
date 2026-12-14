package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.awt.image.BufferedImage;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Test-only behaviour for the back views (Backs), used with Dev's options (DELVERMP_TEST). Its own options:
 *
 *   backart=DIR  write each back sheet as it is made to DIR/back_SHEET.png, and for each monster on it a
 *                picture of its frames, front above back, enlarged, to DIR/pair_SHEET_NAME.png (DIR under test\)
 *   backhash     log, for every sheet handled, "backs: hash SHEET WIDTH HEIGHT CRC" in the format of the
 *                shipped backs' backs.txt (ShippedBacks), to check that list against the game's art
 *   look         keep this player turned to the nearest monster, living or dying
 *   watch        keep this player turned to the other player (to see their front and back; with snap, pictures
 *                are taken while the other player is shown, monster or not). With several, "the other player"
 *                here and below is the first other player (the lowest slot) shown in this level
 *   shift=T:D    T seconds after this game first had both players in a dungeon level, stand D tiles further
 *                from the other player (towards them if D is negative), along the line between them or up
 *                to 60 degrees off it, as far as the floor goes (put, not walked)
 *   shiftturn=A  with shift: A degrees round from that line (to see a monster and the other player side by side)
 *   snap=DIR     whenever a monster is in sight, a picture of the screen to DIR every third second of the
 *                PC's clock, named host-SECONDS.png or join-SECONDS.png: the two games' pictures of one name
 *                are of the same moment (to a frame or two); and when a monster near this player starts dying,
 *                pictures as it falls and of what it leaves (host-dying-N.png, join-dying-N.png)
 *
 * And while testing, every two seconds each living monster near this player is logged with the way it
 * faces, which view this game shows and the PC's clock; and every ten seconds, the frames each monster has
 * been drawn with from the front, from behind and dying.
 */
final class BacksTest {
    private static final SimpleDateFormat CLOCK = new SimpleDateFormat("HH:mm:ss.SSS");

    private final Main main;
    private final Backs backs;
    private final String artFolder = Dev.value("backart"), snapFolder = Dev.value("snap");
    private final boolean look = Dev.has("look"), watch = Dev.has("watch");
    private final float shiftAt, shiftBy;
    private boolean shifted;
    private float clock = -1f, reportClock;
    private long lastSnap;
    private final java.util.Set<Monster> living = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Monster, Boolean>());
    private float dyingClock = -1f;
    private int dyingShots;
    private final Map<String, java.util.TreeSet<Integer>> frames = new java.util.TreeMap<String, java.util.TreeSet<Integer>>();
    private boolean framesChanged;
    private float framesClock;
    private int snaps;

    private BacksTest(Main main, Backs backs) {
        this.main = main;
        this.backs = backs;
        String shift = Dev.value("shift");
        if (shift != null && shift.contains(":")) {
            shiftAt = Float.parseFloat(shift.substring(0, shift.indexOf(':')));
            shiftBy = Float.parseFloat(shift.substring(shift.indexOf(':') + 1));
        } else {
            shiftAt = shiftBy = -1f;
        }
    }

    static BacksTest ifWanted(Main main, Backs backs) {
        return Dev.on() ? new BacksTest(main, backs) : null;
    }

    private static boolean inDungeon(Level level) {
        return level.levelName != null && level.levelName.startsWith("Dungeon");
    }

    void frame(Game game, boolean together) {
        float delta = Gdx.graphics.getDeltaTime();
        Player me = game.player;
        Monster nearest = nearest(game.level, me, false);
        Monster watched = look ? nearest(game.level, me, true) : null;
        if (watched != null) me.rot = (float) Math.atan2(watched.x - me.x, watched.y - me.y);
        Peer other = shown();
        if (watch && together && other != null) me.rot = (float) Math.atan2(other.x() - me.x, other.y() - me.y);

        if (clock < 0f && together && inDungeon(game.level)) clock = 0f;
        if (clock >= 0f) clock += delta;
        if (!shifted && shiftAt >= 0f && clock >= shiftAt && together && other != null) {
            shifted = true;
            float sign = Math.signum(shiftBy);
            double way = Math.atan2(sign * (me.y - other.y()), sign * (me.x - other.x()));
            if (Dev.value("shiftturn") != null) way += Math.toRadians(Float.parseFloat(Dev.value("shiftturn")));
            // As far as the floor goes, up to D tiles: straight on, or if a wall comes first, up to 60 degrees
            // to either side, wherever gets furthest.
            float x = me.x, y = me.y;
            for (int turn = 0; turn < 5 && Math.hypot(x - me.x, y - me.y) < Math.abs(shiftBy) - 0.01f; turn++) {
                double angle = way + (turn == 0 ? 0 : (turn % 2 == 0 ? 1 : -1) * ((turn + 1) / 2) * Math.PI / 6);
                float fx = me.x, fy = me.y;
                for (float step = 0.25f; step <= Math.abs(shiftBy) + 0.001f; step += 0.25f) {
                    float nx = me.x + (float) Math.cos(angle) * step, ny = me.y + (float) Math.sin(angle) * step;
                    if (!game.level.getTile((int) nx, (int) ny).IsFree()) break;
                    fx = nx;
                    fy = ny;
                }
                if (Math.hypot(fx - me.x, fy - me.y) > Math.hypot(x - me.x, y - me.y)) {
                    x = fx;
                    y = fy;
                }
            }
            Main.log("backs test: stepping " + Backs.round((float) Math.hypot(x - me.x, y - me.y)) + " tiles " + (shiftBy < 0 ? "towards" : "further from") + " the other player, from " + Backs.round(me.x) + ", " + Backs.round(me.y)
                    + " to " + Backs.round(x) + ", " + Backs.round(y));
            me.x = x;
            me.y = y;
            me.xa = me.ya = 0f;
        }

        // A monster that starts dying: pictures as it falls and of what is left.
        if (snapFolder != null) {
            for (Entity entity : game.level.entities) {
                if (!(entity instanceof Monster) || !entity.isActive) continue;
                Monster monster = (Monster) entity;
                boolean alive = monster.isAlive();
                if (alive) living.add(monster);
                else if (living.remove(monster) && dyingClock < 0f && Math.hypot(monster.x - me.x, monster.y - me.y) < 10f) {
                    dyingClock = 0f;
                    dyingShots = 0;
                    Main.log("backs test: " + monster.name + " at " + Backs.round(monster.x) + ", " + Backs.round(monster.y) + " started dying (frame " + monster.tex + ")");
                }
            }
            if (dyingClock >= 0f) {
                dyingClock += delta;
                float[] at = {0.05f, 0.35f, 0.7f, 2f, 4f};
                if (dyingShots < at.length && dyingClock >= at[dyingShots]) {
                    snapNamed((main.hosting() ? "host" : "join") + "-dying-" + dyingShots);
                    dyingShots++;
                }
                if (dyingShots >= at.length) dyingClock = -1f;
            }
        }

        if (snapFolder != null && (nearest != null || (watch && other != null)) && snaps < 60) {
            long now = System.currentTimeMillis() / 3000L;
            if (lastSnap != 0 && now != lastSnap) snap(now * 3L);
            lastSnap = now;
        }

        // Which frames each monster was drawn with, from either side.
        for (Entity entity : game.level.entities) {
            if (!(entity instanceof Monster) || !entity.isActive) continue;
            Monster monster = (Monster) entity;
            String key = monster.name + (backs.showsBack(monster) ? " from behind" : monster.isAlive() ? " from the front" : " dying, in front art");
            java.util.TreeSet<Integer> seen = frames.get(key);
            if (seen == null) frames.put(key, seen = new java.util.TreeSet<Integer>());
            if (seen.add(monster.tex)) framesChanged = true;
        }
        framesClock += delta;
        if (framesChanged && framesClock >= 10f) {
            framesClock = 0f;
            framesChanged = false;
            Main.log("backs test: frames drawn so far: " + frames);
        }

        reportClock += delta;
        if (reportClock < 2f) return;
        reportClock = 0f;
        StringBuilder line = new StringBuilder("backs test: at " + CLOCK.format(new Date()) + " this game's camera at " + Backs.round(me.x) + ", " + Backs.round(me.y));
        int listed = 0;
        for (Entity entity : game.level.entities) {
            if (!(entity instanceof Monster) || !entity.isActive) continue;
            Monster monster = (Monster) entity;
            float far = (float) Math.hypot(monster.x - me.x, monster.y - me.y);
            if (far > 10f) continue;
            listed++;
            line.append("; ").append(monster.name).append(" at ").append(Backs.round(monster.x)).append(", ").append(Backs.round(monster.y))
                    .append(monster.isAlive() ? "" : " (dying)").append(" facing ").append(Math.round(backs.facing(monster)))
                    .append(", the camera ").append(Math.round(Math.abs(Backs.wrap(backs.facing(monster) - Backs.degrees(me.y - monster.y, me.x - monster.x)))))
                    .append(" round, shows its ").append(backs.showsBack(monster) ? "BACK" : "front").append(", frame ").append(monster.tex);
            if (main.hosting()) {
                Peer target = together ? main.monsters.targetOf(monster) : null;
                line.append(", goes for ").append(target == null ? "this player" : target == main.firstPeer() ? "the other player" : target.toString())
                        .append(monster.alerted ? "" : " (not alerted)").append(monster.fleeing ? " (fleeing)" : "");
            }
        }
        if (listed == 0) line.append("; no monsters near");
        line.append("; ").append(backs.changes).append(" changes of view so far");
        Main.log(line.toString());
    }

    /** "The other player" of the options above: the first other player (the lowest slot) shown in this level, or null. */
    private Peer shown() {
        for (Peer peer : main.peers()) {
            if (peer.standIn() != null) return peer;
        }
        return null;
    }

    /** The nearest living monster within 12 tiles (or dying, too, if asked). */
    private static Monster nearest(Level level, Player me, boolean dying) {
        Monster best = null;
        float bestAt = 12f;
        for (Entity entity : level.entities) {
            if (!(entity instanceof Monster) || !entity.isActive || !(dying || ((Monster) entity).isAlive())) continue;
            float d = (float) Math.hypot(entity.x - me.x, entity.y - me.y);
            if (d < bestAt) {
                bestAt = d;
                best = (Monster) entity;
            }
        }
        return best;
    }

    private void snap(long seconds) {
        snaps++;
        snapNamed((main.hosting() ? "host-" : "join-") + seconds);
    }

    private void snapNamed(String name) {
        // This runs before the frame is drawn, so the finished picture is the one on screen.
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap picture = ScreenUtils.getFrameBufferPixmap(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        Pixmap upright = new Pixmap(picture.getWidth(), picture.getHeight(), Pixmap.Format.RGB888);
        for (int y = 0; y < picture.getHeight(); y++) {
            upright.drawPixmap(picture, 0, y, 0, picture.getHeight() - 1 - y, picture.getWidth(), 1);
        }
        PixmapIO.writePNG(new FileHandle(snapFolder + "/" + name + ".png"), upright);
        picture.dispose();
        upright.dispose();
        Main.log("backs test: picture " + name + ".png at " + CLOCK.format(new Date()));
    }

    /** On the worker: the sheet and, per monster, its frames front above back, enlarged. */
    void dump(Backs.Sheet sheet, int[] back, List<BackPainter.Job> jobs) {
        if (artFolder == null) return;
        try {
            File folder = new File(artFolder);
            folder.mkdirs();
            int w = sheet.width, h = sheet.height, c = w / sheet.columns;
            BufferedImage whole = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) whole.setRGB(x, y, argb(back[y * w + x]));
            }
            String base = new File(sheet.front.filename).getName().replace(".png", "");
            javax.imageio.ImageIO.write(whole, "png", new File(folder, "back_" + base + ".png"));
            Map<String, List<Integer>> frames = new LinkedHashMap<String, List<Integer>>();
            for (BackPainter.Job job : jobs) {
                List<Integer> list = frames.get(job.monster);
                if (list == null) frames.put(job.monster, list = new ArrayList<Integer>());
                list.add(job.frame);
            }
            int scale = Math.max(1, 96 / c);
            for (Map.Entry<String, List<Integer>> entry : frames.entrySet()) {
                List<Integer> list = entry.getValue();
                Collections.sort(list);
                int cell = c * scale + 4;
                BufferedImage pair = new BufferedImage(list.size() * cell, 2 * cell, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < pair.getHeight(); y++) {
                    for (int x = 0; x < pair.getWidth(); x++) pair.setRGB(x, y, 0x5a5a64);
                }
                for (int k = 0; k < list.size(); k++) {
                    int frame = list.get(k), fx = (frame % sheet.columns) * c, fy = (frame / sheet.columns) * c;
                    if (fy + c > h) continue;
                    for (int y = 0; y < c * scale; y++) {
                        for (int x = 0; x < c * scale; x++) {
                            int i = (fy + y / scale) * w + fx + x / scale;
                            int front = sheet.frontPixels[i], behind = back[i];
                            if ((front & 0xff) >= 128) pair.setRGB(k * cell + x, y, front >>> 8);
                            if ((behind & 0xff) >= 128) pair.setRGB(k * cell + x, cell + y, behind >>> 8);
                        }
                    }
                }
                javax.imageio.ImageIO.write(pair, "png", new File(folder, "pair_" + base + "_" + entry.getKey().replace(' ', '_') + ".png"));
            }
            Main.log("backs test: wrote the back of " + sheet.name + " and " + frames.size() + " side-by-side pictures to " + folder.getAbsolutePath());
        } catch (Throwable problem) {
            Main.log("backs test: could not write the pictures of " + sheet.name + ": " + problem);
        }
    }

    private static int argb(int rgba) {
        return (rgba >>> 8) | (rgba << 24);
    }
}
