package delvermp;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.screens.BaseScreen;
import com.interrupt.dungeoneer.screens.MainMenuScreen;
import com.interrupt.dungeoneer.ui.UiSkin;

import java.lang.reflect.Field;

/**
 * A line of text for the player, wherever they are: in a game, the game's own message (Game.ShowMessage); on
 * the main menu, which shows no messages, a small label of the game's UI skin at the top of the menu's own
 * screen on a dark strip, fading out after a few seconds. Nothing is added to a level.
 */
final class MenuLine {
    /** The mod's own colour for what it shows the player: a soft green, unlike the game's white messages. */
    static final Color COLOUR = new Color(0.55f, 1f, 0.55f, 1f);

    private static Field uiField;
    private static Label shown;
    private static TextureRegionDrawable backing;

    private MenuLine() {
    }

    /** Shows the text for about this long; says whether it could be shown. */
    static boolean show(String text, float seconds) {
        if (Main.playing() != null) {
            com.interrupt.dungeoneer.game.Game.ShowMessage(text, seconds);
            return true;
        }
        try {
            GameApplication app = GameApplication.instance;
            Object screen = app == null ? null : app.getScreen();
            if (!(screen instanceof MainMenuScreen)) return false;
            if (uiField == null) {
                uiField = BaseScreen.class.getDeclaredField("ui");
                uiField.setAccessible(true);
            }
            Stage ui = (Stage) uiField.get(screen);
            if (ui == null) return false;
            if (shown != null) shown.remove();
            Label.LabelStyle style = new Label.LabelStyle(UiSkin.getSkin().get(Label.LabelStyle.class));
            style.background = backing();
            Label label = new Label(text, style);
            label.setColor(new Color(COLOUR));
            // Small, and never wider than the screen: at the top, over the menu's own heading.
            label.setFontScale(1f);
            label.pack();
            float scale = Math.min(0.6f, (ui.getWidth() - 16f) / Math.max(1f, label.getPrefWidth()));
            label.setFontScale(scale);
            label.pack();
            label.setPosition((ui.getWidth() - label.getWidth()) / 2f, ui.getHeight() - label.getHeight() - 4f);
            label.addAction(Actions.sequence(Actions.delay(Math.max(0.5f, seconds - 1f)), Actions.fadeOut(1f), Actions.removeActor()));
            ui.addActor(label);
            shown = label;
            return true;
        } catch (Throwable problem) {
            Main.log("could not show a line on the menu: " + problem);
            return false;
        }
    }

    /** A dark, half-clear strip behind the line, so that it reads over whatever the menu has there. */
    private static TextureRegionDrawable backing() {
        if (backing == null) {
            Pixmap pixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            pixel.setColor(0f, 0f, 0f, 0.7f);
            pixel.fill();
            backing = new TextureRegionDrawable(new TextureRegion(new Texture(pixel)));
            pixel.dispose();
            backing.setLeftWidth(8f);
            backing.setRightWidth(8f);
            backing.setTopHeight(2f);
            backing.setBottomHeight(2f);
        }
        return backing;
    }
}
