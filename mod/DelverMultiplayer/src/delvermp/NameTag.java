package delvermp;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.entities.Text;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.DrawableText;
import com.interrupt.dungeoneer.ui.FontBounds;

/**
 * A player's name over their head (each other player has one NameTag, in their Peer, each with its own Text, so
 * the tags of several players never take each other's place or out of a level): the game's own in-world text (Text, drawn as DrawableText), small,
 * centred, in a colour of its own, fully lit like the stand-in, a little above the top of the figure's
 * standing frame. From further than NEAR tiles the letters are drawn larger, so that they stay readable. Like the stand-in it is never saved or sent (persists is off; Main.pack and the game's own
 * save leave it out, and it goes back the next frame), and it is taken out of the level wherever the
 * stand-in is: at a level change, when the other player is not shown, and when the session ends.
 *
 * The game draws a Text's letters in the plane its rotation gives it, not turned to the camera, so the tag is
 * turned to face this game's camera every frame (its rotation z, degrees: the letters face along (sin, cos) of
 * it in world x and y). Text sets isDynamic off, which the game takes to mean "never moves": its tick then runs
 * no physics (nothing pulls the tag to the floor; it stays where it is put), and the level's own adding
 * (Level.addEntity, and a level as it loads) would file it with the static entities, which are kept by place.
 * So the tag goes straight into the level's non-collidable list, as the stand-in does, never through the
 * level's adding, and is moved by hand each frame after the stand-in has been (it follows the stand-in's
 * eased position, so it does not jitter).
 *
 * Settings.NAME_TAGS "off" hides every tag (each checks it every frame, so the setting takes at once).
 */
final class NameTag {
    /** Text scale near by: letters about a tenth of a tile high. */
    static final float SCALE = 0.4f;
    /**
     * Past NEAR tiles the letters grow with the distance, up to FAR tiles, so a name further off reads about as
     * large as at NEAR tiles instead of shrinking to a few pixels.
     */
    static final float NEAR = 3f, FAR = 6f;
    /** Nearer than this (standing in the other player, as after the party takes the stairs) the tag is not drawn. */
    static final float TOO_NEAR = 0.5f;
    /** Tiles between the top of the figure's head and the bottom of the letters. */
    static final float GAP = 0.08f;
    /** A soft green, friendly and unlike the game's white messages (the colour of the mod's lines on the menu too). */
    static final Color COLOUR = new Color(MenuLine.COLOUR);

    private Text tag;
    private Level in;
    private String name, logged;
    private String headFor;
    private float head = 0.5f;
    /** The letters' colour; and whether shown whatever Settings.NAME_TAGS says (a quick message's line is). */
    private final Color colour;
    private final boolean always;
    /** Lines of text above where a name goes (QuickMessages puts what a player says over their name). */
    float lift;

    /** A player's name tag. */
    NameTag() {
        this(COLOUR, false);
    }

    /** Text over a player in this colour, shown whatever the name tags setting says when always (QuickMessages). */
    NameTag(Color colour, boolean always) {
        this.colour = new Color(colour);
        this.always = always;
    }

    /**
     * Every frame of a shared level, after the stand-in has been placed and Downed has said whether it shows.
     *
     * @param standIn the player's stand-in, or null when they are not shown
     * @param figure  the figure the stand-in shows (for the height of its head)
     * @param who     the player's name
     */
    void frame(Game game, Sprite standIn, Figure figure, String who, boolean down) {
        if (standIn == null || standIn.hidden || who == null || who.isEmpty() || (!always && !Settings.on(Settings.NAME_TAGS, true))) {
            remove();
            return;
        }
        Level level = game.level;
        if (tag != null && in != level) remove();
        if (tag == null) {
            tag = new Text();
            tag.id = "delvermp-name";
            tag.persists = false;   // never written to a save or sent with a level
            tag.isSolid = false;
            tag.fullbrite = true;
            tag.textAlignment = DrawableText.TextAlignment.CENTER;
            tag.substituteControlLiterals = false;
            tag.textColor.set(colour);
            tag.scale = SCALE;
            in = level;
            name = null;
        }
        if (!who.equals(name)) {
            name = who;
            tag.text = printable(who);
            if (!tag.text.equals(logged) && !always) {
                logged = tag.text;
                Main.log("name tag: \"" + tag.text + "\" over a player");
            }
        }
        // A save takes it out of the level (it does not persist); it goes back the next frame.
        Array<Entity> loose = level.non_collidable_entities;
        if (!loose.contains(tag, true)) loose.add(tag);

        if (!figure.name().equals(headFor)) {
            headFor = figure.name();
            head = headHeight(figure);
        }
        // Lying, the figure is no taller than a body on the floor.
        float top = down ? 0.05f : head;
        tag.x = standIn.x;
        tag.y = standIn.y;
        float distance = NEAR;
        if (GameManager.renderer != null && GameManager.renderer.camera != null) {
            // The camera's x and z are the world's x and y.
            Vector3 camera = GameManager.renderer.camera.position;
            // In a Custom Game level of floors, a player on another floor is drawn at the spot on the camera's floor right
            // above or below where they stand.
            float[] by = Floors.shift(level, tag.x, tag.y, camera.x, camera.z);
            float x = tag.x + by[0], y = tag.y + by[1];
            tag.rotation.z = (float) Math.toDegrees(Math.atan2(camera.x - x, camera.z - y));
            distance = (float) Math.hypot(camera.x - x, camera.z - y);
        }
        // Over the camera itself the letters would be edge-on or a smear: the renderer skips a hidden entity.
        tag.hidden = distance < TOO_NEAR;
        tag.scale = SCALE * Math.max(NEAR, Math.min(FAR, distance)) / NEAR;
        BitmapFont font = GameManager.renderer == null ? null : GameManager.renderer.font;
        float textHeight = font == null ? 0.1f : FontBounds.GetBounds(font, tag.text).height * tag.scale * 0.025f;
        // The game draws a line of text with its middle at z - 0.5 + its height (DrawableText in GlRenderer).
        tag.z = standIn.z + top + GAP + 0.5f - textHeight * 0.5f + lift * textHeight;
        tag.updateDrawable();
    }

    /** Where the tag is drawn, or null when it is not (for tests). */
    Text tag() {
        return tag;
    }

    /** Takes the tag out of whatever level it was put in (and the one being played). */
    void remove() {
        if (tag == null) return;
        if (in != null && in.non_collidable_entities != null) in.non_collidable_entities.removeValue(tag, true);
        Game game = Game.instance;
        if (game != null && game.level != null && game.level.non_collidable_entities != null) game.level.non_collidable_entities.removeValue(tag, true);
        tag = null;
        in = null;
        name = null;
    }

    /** Takes it out of this level too (Main's shared level, which may not be the one being played). */
    void removeFrom(Level level) {
        if (tag != null && level != null && level.non_collidable_entities != null) level.non_collidable_entities.removeValue(tag, true);
    }

    /**
     * The top of the figure's standing frame above its z, as the game draws a sprite: the frame's clipped
     * height, about its middle less the sheet's offsets.
     */
    private static float headHeight(Figure figure) {
        try {
            TextureAtlas atlas = TextureAtlas.getCachedRegion(figure.atlas());
            if (atlas == null) return 0.5f;
            Vector2 size = atlas.getClippedSizeMod(figure.idle()), offset = atlas.getSpriteOffset(figure.idle());
            float top = -(offset.y * atlas.scale + atlas.y_offset) + size.y * atlas.scale * 0.5f;
            Main.log("name tag: the " + figure.name() + "'s head is " + Backs.round(top) + " above its middle");
            return Math.max(0f, Math.min(1.5f, top));
        } catch (Throwable problem) {
            return 0.5f;
        }
    }

    /** The name in letters the game's font has: any other becomes a question mark (the game's text has no fallback). */
    static String printable(String name) {
        BitmapFont font = GameManager.renderer == null ? null : GameManager.renderer.font;
        if (font == null) return name;
        BitmapFont.BitmapFontData data = font.getData();
        boolean question = data.getGlyph('?') != null;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (data.getGlyph(c) != null) out.append(c);
            else if (question) out.append('?');
        }
        String clean = out.toString().replace("?", question ? "?" : "").trim();
        return clean.replace("?", "").trim().isEmpty() ? "Player" : clean;
    }
}
