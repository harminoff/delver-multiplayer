package delvermp;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.gfx.GlRenderer;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.overlays.MapOverlay;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.ui.UiSkin;

import java.lang.reflect.Field;

/**
 * The other players on this game's maps, so that players who have lost each other can find each other again.
 *
 * The game has two maps, both drawn from one picture of the level (GlRenderer's map texture, four pixels a
 * tile, only the tiles this game's player has seen filled in):
 *
 *   - the small map in the top right corner of the screen, always there unless the player hides the game's
 *     interface: twenty tiles across, centred on the player, with the player's white arrow in the middle
 *     (GlRenderer.drawUI, with nothing the mod can hook in it). Other players inside it are a square of their
 *     colour; players further off are an arrow of their colour on its edge, pointing the way to them.
 *   - the whole map (MapOverlay, the map key), a stage of the game's own with the level's picture and the
 *     player's pulsing arrow. Other players are a square of their colour with their name beside it.
 *
 * Neither is changed. The small map's marks are an Actor of the mod's, first in the game's own HUD stage
 * (Game.ui), which the game draws right after the small map; it draws in the small map's own coordinates
 * (the renderer's 2D camera), so it lands where the game drew. The whole map's marks are an Actor added to
 * that map's stage (its ui field, read by reflection) under the player's own arrow, placed as the game places
 * that arrow (from the level picture's Image, by reflection too). Both actors are taken out when the session
 * ends; each only draws while the mod's frame has run lately (it is connected and a shared level is played).
 *
 * Every player has a colour by slot (COLOURS), the same in every game. A knocked-down player's mark flashes
 * between their colour and red (and their name on the whole map says "down"), so the others can find them in
 * time to revive them; it is shown on the small map's edge too. An "out" player (not to be revived on this
 * floor) is a dim grey square where they fell, named "out" on the whole map, and is not pointed to from the
 * small map's edge. A player in another level, or whose game has not said where they are, is not shown.
 *
 * Each game keeps its own record of the tiles its player has seen, and the marks do not look at it: a player
 * in a part of the level this game has not seen is still shown, on the dark of the unseen map.
 *
 * No message of its own: where each player is comes from Link.POSITION (Peer), and who is down from Downed.
 */
final class MapMarks extends Feature {
    /** A colour for each slot (the host is 0), the same in every game; none is white (this player's own arrow) or green (the stairs). */
    static final Color[] COLOURS = {
        new Color(1.00f, 0.85f, 0.20f, 1f),   // 0 yellow (the host)
        new Color(0.30f, 0.90f, 1.00f, 1f),   // 1 cyan
        new Color(1.00f, 0.45f, 0.80f, 1f),   // 2 pink
        new Color(1.00f, 0.55f, 0.15f, 1f),   // 3 orange
        new Color(0.60f, 1.00f, 0.35f, 1f),   // 4 lime
        new Color(0.70f, 0.55f, 1.00f, 1f),   // 5 violet
        new Color(0.20f, 0.75f, 0.65f, 1f),   // 6 teal
        new Color(0.85f, 0.65f, 0.45f, 1f),   // 7 tan
    };
    static final Color DOWN = new Color(1f, 0.15f, 0.15f, 1f);
    static final Color OUT = new Color(0.55f, 0.55f, 0.55f, 0.7f);
    /** A knocked-down player's mark changes colour this many times a second. */
    static final float FLASHES = 3f;
    /** The small map shows this many tiles across, centred on the player (GlRenderer.drawUI). */
    static final float SMALL_TILES = 20f;
    /** The game's item sprite of the map arrow (the player's own marker on both maps). */
    static final int ARROW_SPRITE = 62;

    /** The marks are drawn only while the mod's frame has run within this long (connected, a shared level played). */
    private static final long LIVE_NANOS = 300000000L;
    private volatile long lastFrame;

    private final SmallMarks small = new SmallMarks();
    private final WholeMarks whole = new WholeMarks();
    private MapOverlay decorated;
    private boolean smallLogged;
    private final MapMarksTest test = Dev.on() ? new MapMarksTest(this) : null;

    private static Field uiField, mapImageField, markerField, tableField;
    private static boolean fieldsFailed;

    @Override
    void frame(Game game, boolean together) {
        lastFrame = System.nanoTime();
        Stage hud = Game.ui;
        if (hud != null && small.getStage() != hud) {
            // The game clears its HUD stage when it builds the HUD again (a new game, a resize): put the marks back.
            small.remove();
            hud.getRoot().addActorAt(0, small);
            if (!smallLogged) {
                smallLogged = true;
                Main.log("map marks: other players are shown on the small map (and on the whole map when it is opened)");
            }
        }
        Overlay current = OverlayManager.instance == null ? null : OverlayManager.instance.current();
        if (current instanceof MapOverlay && current != decorated) decorate((MapOverlay) current);
        if (test != null) test.frame(game);
    }

    /** One player going changes nothing for the others; the marks read main.peers() as they draw. */
    @Override
    void left(Peer peer) {
    }

    @Override
    void stopped() {
        small.remove();
        whole.remove();
        decorated = null;
        smallLogged = false;
    }

    private boolean live() {
        return System.nanoTime() - lastFrame < LIVE_NANOS && main != null && main.connected();
    }

    /** Puts the whole map's marks into this map's stage, under the player's own arrow. */
    private void decorate(MapOverlay map) {
        Stage stage = (Stage) read(uiField(), map);
        if (stage == null) return;   // not shown yet: the next frame
        decorated = map;
        whole.remove();
        whole.map = map;
        Actor arrow = (Actor) read(markerField, map);
        if (arrow != null && arrow.getParent() == stage.getRoot()) stage.getRoot().addActorBefore(arrow, whole);
        else stage.addActor(whole);
        Main.log("map marks: the whole map is open; " + describe());
    }

    /** Whether this player is shown on the maps now, and if so how: null when not. */
    private String stateOf(Peer peer) {
        if (!peer.here()) return null;
        Downed downed = main.downed;
        if (downed.out(peer)) return "out";
        if (downed.knocked(peer)) return "down";
        return "up";
    }

    /** Where the player is, as this game shows them: their figure's eased place when it is drawn, else their word. */
    private static float[] placeOf(Peer peer) {
        Sprite standIn = peer.standIn();
        if (standIn != null) return new float[] {standIn.x, standIn.y};
        return new float[] {peer.x(), peer.y()};
    }

    /** The order marks are drawn in, each over the ones before: out players, those up, the knocked down. */
    private static int rank(String state) {
        return "out".equals(state) ? 0 : "down".equals(state) ? 2 : 1;
    }

    static Color colourOf(int slot) {
        return COLOURS[Math.abs(slot) % COLOURS.length];
    }

    /** The colour to draw this player's mark in now (a knocked-down player's flashes). */
    private static Color markColour(Peer peer, String state, Color into) {
        if ("out".equals(state)) return into.set(OUT);
        if ("down".equals(state) && ((int) (System.nanoTime() / 1000000L * FLASHES * 2f / 1000f)) % 2 == 1) return into.set(DOWN);
        return into.set(colourOf(peer.slot()));
    }

    /** The name as the game's font can draw it, short enough for the map. */
    static String label(Peer peer, String state) {
        String name = NameTag.printable(peer.name()).replace("<", "").replace(">", "").replace(";", "").trim();
        if (name.isEmpty()) name = peer.isHost() ? "The host" : "Player " + peer.slot();
        if (name.length() > 16) name = name.substring(0, 16).trim();
        if ("down".equals(state)) return name + " (down)";
        if ("out".equals(state)) return name + " (out)";
        return name;
    }

    /** For the log and the tests: every other player, where they are and how the small map shows them. */
    String describe() {
        Game game = Main.playing();
        if (game == null || game.player == null) return "no game";
        StringBuilder out = new StringBuilder();
        int shown = 0;
        for (Peer peer : main.peers()) {
            String state = stateOf(peer);
            if (out.length() > 0) out.append("; ");
            out.append(peer).append(' ');
            if (state == null) {
                out.append("not shown (not in this level)");
                continue;
            }
            shown++;
            float[] at = placeOf(peer);
            float dx = at[0] - game.player.x, dy = at[1] - game.player.y;
            out.append(state).append(" at ").append(Backs.round(at[0])).append(", ").append(Backs.round(at[1]))
                    .append(" (").append(Backs.round((float) Math.hypot(dx, dy))).append(" tiles away; small map: ");
            if ("out".equals(state) && !inside(dx, dy)) out.append("not shown, out and off it");
            else out.append(inside(dx, dy) ? "inside" : "on its edge");
            Level level = game.level;
            int tx = (int) Math.floor(at[0]), ty = (int) Math.floor(at[1]);
            com.interrupt.dungeoneer.tiles.Tile tile = level == null ? null : level.getTileOrNull(tx, ty);
            out.append("; tile ").append(tile == null ? "none" : tile.seen ? "seen here" : "not seen here").append(')');
        }
        return shown + " of " + main.peers().size() + " shown: " + out;
    }

    /** Whether a player this far from this one (tiles) falls inside the small map, mark and all. */
    private static boolean inside(float dx, float dy) {
        float half = SMALL_TILES / 2f - 0.6f;
        return Math.abs(dx) <= half && Math.abs(dy) <= half;
    }

    // ---------------------------------------------------------------------------------------------------------

    /** The marks on the small map: in the game's HUD stage, drawn in the renderer's 2D camera like the map. */
    private final class SmallMarks extends Actor {
        private final Matrix4 saved = new Matrix4();
        private final Color was = new Color(), colour = new Color();

        SmallMarks() {
            setTouchable(Touchable.disabled);
        }

        @Override
        public void draw(Batch batch, float parentAlpha) {
            if (!live()) return;
            GlRenderer renderer = GameManager.renderer;
            Game game = Game.instance;
            if (renderer == null || renderer.miniMap == null || renderer.camera2D == null || renderer.flashRegion == null) return;
            if (Options.instance == null || Options.instance.hideUI || game == null || game.player == null || game.level == null) return;
            if (main.peers().isEmpty()) return;
            saved.set(batch.getProjectionMatrix());
            was.set(batch.getColor());
            batch.setProjectionMatrix(renderer.camera2D.combined);
            try {
                drawMarks(batch, renderer, game.player);
            } finally {
                batch.setColor(was);
                batch.setProjectionMatrix(saved);
            }
        }

        private void drawMarks(Batch batch, GlRenderer renderer, Player me) {
            // As GlRenderer.drawUI places the small map: a square of this size in the top right corner.
            float mapSize = 175f * Options.instance.uiSize * Game.getDynamicUiScale();
            float left = renderer.camera2D.viewportWidth / 2f - mapSize * 1.05f;
            float bottom = renderer.camera2D.viewportHeight / 2f - mapSize * 1.05f;
            float centreX = left + mapSize / 2f, centreY = bottom + mapSize / 2f;
            float perTile = mapSize / SMALL_TILES;
            float square = Math.max(4f, perTile * 1.6f), border = Math.max(1f, square / 5f);
            // The arrow's art fills about the middle half of its sprite's height.
            float arrow = Math.max(12f, mapSize / 3.5f);
            float reach = (mapSize / 2f - arrow * 0.34f) / perTile;
            TextureRegion arrowArt = arrowRegion();
            int pinned = 0;
            // The edge arrows first, then the squares over them (where a player is beats which way one is); in
            // each, out players first, then those up, then the knocked down, each drawn over the ones before.
            for (int pass = 0; pass < 6; pass++) {
                boolean squares = pass >= 3;
                for (Peer peer : main.peers()) {
                    String state = stateOf(peer);
                    if (state == null || rank(state) != pass % 3) continue;
                    float[] at = placeOf(peer);
                    // The map's y runs down the screen (the level picture's rows go down).
                    float dx = at[0] - me.x, dy = -(at[1] - me.y);
                    if (inside(dx, dy) != squares) continue;
                    markColour(peer, state, colour);
                    if (squares) {
                        drawSquare(batch, renderer, centreX + dx * perTile, centreY + dy * perTile, square, border, colour, 1f);
                    } else if (!"out".equals(state) && arrowArt != null) {
                        // Pinned to the edge, pointing the way to them.
                        boolean sides = Math.abs(dx) >= Math.abs(dy);
                        float scale = reach / Math.max(Math.abs(dx), Math.abs(dy));
                        float x = centreX + dx * scale * perTile, y = centreY + dy * scale * perTile;
                        // Several players the same way: each further arrow slides along the edge until it stands clear.
                        float limit = reach * perTile, step = arrow * 0.45f;
                        for (int tries = 0; tries < 8 && crowded(x, y, pinned, step); tries++) {
                            float shift = step * ((tries / 2) + 1) * (tries % 2 == 0 ? 1f : -1f);
                            if (sides) y = Math.max(centreY - limit, Math.min(centreY + limit, centreY + dy * scale * perTile + shift));
                            else x = Math.max(centreX - limit, Math.min(centreX + limit, centreX + dx * scale * perTile + shift));
                        }
                        if (pinned * 2 + 2 > arrows.length) arrows = java.util.Arrays.copyOf(arrows, arrows.length * 2);
                        arrows[pinned * 2] = x;
                        arrows[pinned * 2 + 1] = y;
                        pinned++;
                        float degrees = (float) Math.toDegrees(Math.atan2(-dx, dy));
                        batch.setColor(0f, 0f, 0f, 0.8f);
                        batch.draw(arrowArt, x - arrow / 2f, y - arrow / 2f, arrow / 2f, arrow / 2f, arrow, arrow, 1.25f, 1.25f, degrees);
                        batch.setColor(colour.r, colour.g, colour.b, 1f);
                        batch.draw(arrowArt, x - arrow / 2f, y - arrow / 2f, arrow / 2f, arrow / 2f, arrow, arrow, 1f, 1f, degrees);
                    }
                }
            }
        }

        /** The edge arrows drawn so far this draw: x, y in pairs. */
        private float[] arrows = new float[16];

        private boolean crowded(float x, float y, int pinned, float apart) {
            for (int i = 0; i < pinned; i++) {
                if (Math.abs(arrows[i * 2] - x) < apart && Math.abs(arrows[i * 2 + 1] - y) < apart) return true;
            }
            return false;
        }
    }

    /** The marks on the whole map: in that map's own stage, placed as the game places the player's arrow. */
    private final class WholeMarks extends Actor {
        MapOverlay map;
        private final Color was = new Color(), colour = new Color(), fontWas = new Color();
        private final Vector2 at = new Vector2();
        private final GlyphLayout layout = new GlyphLayout();
        /** This draw's shown players, their states and their marks' places (x, y in pairs). */
        private Peer[] shownPeers = new Peer[8];
        private String[] shownStates = new String[8];
        private float[] shownAt = new float[16];
        /** The names placed so far in this draw: x, y, width, height in fours. */
        private float[] plates = new float[32];

        WholeMarks() {
            setTouchable(Touchable.disabled);
        }

        /** Whether a name's plate here would cover a name placed before it, another player's mark or this player's arrow. */
        private boolean clashes(float x, float y, float w, float h, int placed, int count, int self, float mark, Actor own) {
            for (int p = 0; p < placed; p++) {
                if (overlap(x, y, w, h, plates[p * 4], plates[p * 4 + 1], plates[p * 4 + 2], plates[p * 4 + 3])) return true;
            }
            for (int m = 0; m < count; m++) {
                if (m == self) continue;
                if (overlap(x, y, w, h, shownAt[m * 2] - mark / 2f, shownAt[m * 2 + 1] - mark / 2f, mark, mark)) return true;
            }
            return own != null && overlap(x, y, w, h, own.getX() + 2f, own.getY() + 2f, own.getWidth() - 4f, own.getHeight() - 4f);
        }

        @Override
        public void draw(Batch batch, float parentAlpha) {
            if (!live() || map == null) return;
            GlRenderer renderer = GameManager.renderer;
            Game game = Game.instance;
            if (renderer == null || renderer.flashRegion == null || game == null || game.level == null || game.player == null) return;
            Actor image = (Actor) read(mapImageField, map);
            if (image == null || main.peers().isEmpty()) return;
            Actor table = (Actor) read(tableField, map);
            float alpha = parentAlpha * (table == null ? 1f : table.getColor().a);
            if (alpha <= 0.01f) return;
            Level level = game.level;
            was.set(batch.getColor());
            BitmapFont font = null;
            float fontScaleX = 1f, fontScaleY = 1f;
            try {
                font = UiSkin.getSkin().getFont("default-font");
                fontScaleX = font.getData().scaleX;
                fontScaleY = font.getData().scaleY;
                fontWas.set(font.getColor());
            } catch (Throwable none) {
                font = null;
            }
            // Names stay on the parchment left of the side panel with the level's name (the map's table holds
            // the level picture's cell, then that panel).
            Vector2 corner = image.localToStageCoordinates(new Vector2(0f, 0f));
            float leftEdge = corner.x, rightEdge = corner.x + image.getWidth();
            if (table instanceof com.badlogic.gdx.scenes.scene2d.Group && ((com.badlogic.gdx.scenes.scene2d.Group) table).getChildren().size > 1) {
                Actor side = ((com.badlogic.gdx.scenes.scene2d.Group) table).getChildren().get(1);
                rightEdge = Math.max(rightEdge, side.localToStageCoordinates(new Vector2(0f, 0f)).x - 2f);
                leftEdge = Math.min(leftEdge, table.localToStageCoordinates(new Vector2(0f, 0f)).x + 10f);
            }
            float square = 5f, border = 1f;
            try {
                // Where each shown player's mark goes, in the order they are drawn (rank).
                int count = 0;
                for (int pass = 0; pass < 3; pass++) {
                    for (Peer peer : main.peers()) {
                        String state = stateOf(peer);
                        if (state == null || rank(state) != pass) continue;
                        float[] place = placeOf(peer);
                        // As MapOverlay.tick places the player's own arrow.
                        at.set(image.getWidth() * ((place[0] + 0.5f) / level.width), image.getHeight() * (1f - (place[1] + 0.5f) / level.height));
                        image.localToStageCoordinates(at);
                        if (count == shownPeers.length) {
                            shownPeers = java.util.Arrays.copyOf(shownPeers, count * 2);
                            shownStates = java.util.Arrays.copyOf(shownStates, count * 2);
                            shownAt = java.util.Arrays.copyOf(shownAt, count * 4);
                        }
                        shownPeers[count] = peer;
                        shownStates[count] = state;
                        shownAt[count * 2] = at.x;
                        shownAt[count * 2 + 1] = at.y;
                        count++;
                    }
                }
                // The names first, each where it covers no other name and no mark; then the marks over them.
                if (font != null) {
                    font.getData().setScale(0.45f);
                    Actor own = (Actor) read(markerField, map);
                    int placed = 0;
                    // The knocked down's names find a place first, the out players' last.
                    for (int i = count - 1; i >= 0; i--) {
                        String text = label(shownPeers[i], shownStates[i]);
                        layout.setText(font, text);
                        float w = layout.width + 2f, h = layout.height + 2.4f;
                        float mx = shownAt[i * 2], my = shownAt[i * 2 + 1];
                        float bestX = mx + square, bestY = my - h / 2f;
                        for (int c = 0; c < CANDIDATES.length; c++) {
                            float x = CANDIDATES[c][0] > 0 ? mx + square : mx - square - w;
                            float y = my - h / 2f + CANDIDATES[c][1] * (h + 0.5f);
                            if (x < leftEdge - 2f || x + w > rightEdge) continue;
                            if (clashes(x, y, w, h, placed, count, i, square + border * 2f, own)) continue;
                            bestX = x;
                            bestY = y;
                            break;
                        }
                        if (placed * 4 + 4 > plates.length) plates = java.util.Arrays.copyOf(plates, plates.length * 2);
                        plates[placed * 4] = bestX;
                        plates[placed * 4 + 1] = bestY;
                        plates[placed * 4 + 2] = w;
                        plates[placed * 4 + 3] = h;
                        placed++;
                        String state = shownStates[i];
                        Color textColour = "down".equals(state) ? DOWN : "out".equals(state) ? OUT : colourOf(shownPeers[i].slot());
                        // A dark plate under the letters: the map is light parchment, and the colours are light.
                        batch.setColor(0f, 0f, 0f, 0.6f * alpha);
                        batch.draw(renderer.flashRegion, bestX, bestY, w, h);
                        float textX = bestX + 1f, textY = bestY + h / 2f + layout.height / 2f;
                        font.setColor(0f, 0f, 0f, 0.9f * alpha);
                        font.draw(batch, text, textX + 0.5f, textY - 0.5f);
                        font.setColor(textColour.r, textColour.g, textColour.b, Math.max(textColour.a, 0.9f) * alpha);
                        font.draw(batch, text, textX, textY);
                    }
                }
                for (int i = 0; i < count; i++) {
                    markColour(shownPeers[i], shownStates[i], colour);
                    drawSquare(batch, renderer, shownAt[i * 2], shownAt[i * 2 + 1], square, border, colour, alpha);
                }
                java.util.Arrays.fill(shownPeers, null);
            } finally {
                if (font != null) {
                    font.getData().setScale(fontScaleX, fontScaleY);
                    font.setColor(fontWas);
                }
                batch.setColor(was);
            }
        }
    }

    /** Where a name may go beside its mark, in the order tried: right or left (1, -1), and lines up or down from level. */
    private static final int[][] CANDIDATES = {{1, 0}, {-1, 0}, {1, -1}, {-1, -1}, {1, 1}, {-1, 1}, {1, -2}, {-1, -2}, {1, 2}, {-1, 2}};

    private static boolean overlap(float ax, float ay, float aw, float ah, float bx, float by, float bw, float bh) {
        return ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah;
    }

    /** A filled square of the colour with a dark border, centred on x, y. */
    private static void drawSquare(Batch batch, GlRenderer renderer, float x, float y, float size, float border, Color colour, float alpha) {
        float outer = size + border * 2f;
        batch.setColor(0f, 0f, 0f, 0.85f * alpha * Math.max(colour.a, 0.6f));
        batch.draw(renderer.flashRegion, x - outer / 2f, y - outer / 2f, outer, outer);
        batch.setColor(colour.r, colour.g, colour.b, colour.a * alpha);
        batch.draw(renderer.flashRegion, x - size / 2f, y - size / 2f, size, size);
    }

    private static TextureRegion arrowRegion() {
        try {
            TextureAtlas items = TextureAtlas.getCachedRegion("item");
            return items == null ? null : items.getSprite(ARROW_SPRITE);
        } catch (Throwable none) {
            return null;
        }
    }

    // Reflection on the game's map and overlay (their fields are not public).

    private static Field uiField() {
        if (uiField == null && !fieldsFailed) {
            try {
                uiField = Overlay.class.getDeclaredField("ui");
                uiField.setAccessible(true);
                mapImageField = MapOverlay.class.getDeclaredField("mapImage");
                mapImageField.setAccessible(true);
                markerField = MapOverlay.class.getDeclaredField("markerImage");
                markerField.setAccessible(true);
                tableField = MapOverlay.class.getDeclaredField("mainTable");
                tableField.setAccessible(true);
            } catch (Throwable problem) {
                fieldsFailed = true;
                uiField = null;
                Main.log("map marks: the game's map could not be read (" + problem + "); only the small map shows other players");
            }
        }
        return uiField;
    }

    private static Object read(Field field, Object from) {
        if (field == null || from == null) return null;
        try {
            return field.get(from);
        } catch (Throwable problem) {
            return null;
        }
    }

    /** For tests: whether the whole map open now carries the marks. */
    boolean onWholeMap(MapOverlay map) {
        return map != null && map == decorated && whole.getStage() != null;
    }

    /** For tests: whether the small map's marks are in the game's HUD stage now. */
    boolean onSmallMap() {
        return Game.ui != null && small.getStage() == Game.ui;
    }
}
