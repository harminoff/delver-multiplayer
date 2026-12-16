package delvermp;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.IntArray;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.ui.UiSkin;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Quick messages: a short fixed list of things a player can say (Thanks, Over here, Help, ...), with the quick key
 * (T) and then a number key. What goes over the wire is the number, never text, so each game shows its own words
 * and nothing a stranger types is ever shown (Link.SAY, Link.SAID).
 *
 * How a player says one: the quick key opens a small list at the left of the screen; a number key 1 to 9 says that
 * line and closes the list; 0 opens the Multiplayer window's Give gold page instead; the quick key again closes it, and so does a menu opening or eight seconds passing.
 * While the list is open the number keys are kept from the game, so the hotbar does not change. Both keys are
 * caught as they reach the game's list of key events (Use.KeyCatcher), outside this mod's frame: the mod's frame
 * runs before the game takes in a frame's keys, and the game acts on a key and clears it in the same frame, so a
 * frame would never see the press (CLAUDE.md, "Things that cost time once"). The quick key is a letter the game
 * does not use: T, or the settings' quickkey, unless the player has bound it to one of the game's actions, in
 * which case the first free one of FALLBACK.
 *
 * What every other player sees: a line at the top left, "Ben: Over here! (to your left, 5 tiles)", where the
 * direction and distance are from this player's view of the sender when both are in the shared level; and the
 * words over the sender's figure, above their name, for a few seconds, so "Over here" also shows where. A sound
 * the game already has goes with it. The sender sees their own line ("You: Over here!"), so they know it went.
 *
 * The wire: a joiner sends SAY (the number) to the host; the host checks it and how often that player speaks
 * (TAKE_BURST, TAKE_REFILL), shows it, and passes it on to every other joiner as SAID (slot, number). The host's own
 * go out as SAID with slot 0. Each receiver checks the number and the rate again, per sender, so a changed game
 * that sends many cannot flood anyone, and the sender's own game holds its player to SEND_BURST and SEND_REFILL
 * (and says "Too fast"). A held key is one press (the game's own input takes a key that is already down only once).
 *
 * Settings.QUICK "off": the key does nothing (it goes to the game as any other key), and nothing anyone says is
 * shown or heard here. A host with them off still passes on what its joiners say to the others.
 */
final class QuickMessages extends Feature implements Use.KeyCatcher {
    /**
     * What a player can say, by number: the number key that says it, and the byte that goes over the wire. Index 0
     * is not used. No `;`, `<`, `>` or `[`: the game's font draws none of the first three, and `[` starts a colour.
     * A later version may add lines at the end; a number this game does not know is dropped.
     */
    static final String[] WORDS = {null, "Thanks!", "Over here!", "Help!", "Wait!", "Let's go!", "Yes", "No", "Sorry", "Take this"};
    static final int COUNT = WORDS.length - 1;
    /** Help is in red, everything else in white. */
    private static final int HELP = 3;

    /** The sender's own limit: this many at once, then one more every SEND_REFILL seconds. */
    static final float SEND_BURST = 3f, SEND_REFILL = 2f;
    /** The host's and each receiver's limit for one player: a little looser, as messages bunch on the way. */
    static final float TAKE_BURST = 4f, TAKE_REFILL = 1.5f;
    /** How long a line stays at the top left, the words over a player, and the list unanswered. */
    static final float LINE_SECONDS = 7f, OVER_HEAD_SECONDS = 5f, LIST_SECONDS = 8f;
    /** Lines at the top left at once (the oldest goes first). */
    static final int LINES = 5;
    /** The quick key when the settings name none, and the letters tried in turn when the game uses that one. */
    static final char DEFAULT_KEY = 'T';
    private static final String FALLBACK = "TYGHBNUZXV";

    private static final String NAME = "[#8CFF8C]", GREY = "[#A8A8A8]", KEY = "[#FFD24D]", RED = "[#FF7A6B]", END = "[]";
    /** The words over a player: a warm white, unlike the green of the name under them. */
    private static final Color OVER_HEAD = new Color(1f, 0.93f, 0.62f, 1f);

    private final long born = System.nanoTime();
    private long lastFrame;
    private boolean enabled = true;
    private int key = com.badlogic.gdx.Input.Keys.T;

    // The list, and the numbers picked from it since the last frame (both written by caught(), on the game's thread).
    private boolean open;
    private float openedAt;
    private final IntArray picked = new IntArray();
    /** 0 was pressed in the list: the Give gold page is to open (written by caught(), as picked is). */
    private boolean giveGold;

    private final Limit mine = new Limit(SEND_BURST, SEND_REFILL);
    private float tooFastAt = -9f;
    private final Map<Peer, Limit> limits = new IdentityHashMap<Peer, Limit>();
    private final Map<Peer, OverHead> overHead = new IdentityHashMap<Peer, OverHead>();
    private final List<Line> lines = new ArrayList<Line>();
    private boolean linesChanged, hinted;
    private int dropsLogged;
    private float dropsSince;

    // Drawn on the game's own HUD stage (Game.ui), never in a level.
    private Stage stage;
    private Table listTable, feedTable;
    private int listFor = -1, feedScale = -1;
    private static TextureRegionDrawable backing;

    private final QuickTest test = Dev.on() ? new QuickTest(this) : null;

    /** One player's rate: up to burst at once, then one more every refill seconds. */
    static final class Limit {
        private final float burst, refill;
        private float tokens, at;

        Limit(float burst, float refill) {
            this.burst = burst;
            this.refill = refill;
            tokens = burst;
        }

        boolean take(float now) {
            tokens = Math.min(burst, tokens + Math.max(0f, now - at) / refill);
            at = now;
            if (tokens < 1f) return false;
            tokens -= 1f;
            return true;
        }
    }

    private static final class Line {
        final String text, same;
        float until;
        int times = 1;

        Line(String text, String same, float until) {
            this.text = text;
            this.same = same;
            this.until = until;
        }

        String shown() {
            return times == 1 ? text : text + " " + GREY + "x" + times + END;
        }
    }

    private static final class OverHead {
        final NameTag tag = new NameTag(OVER_HEAD, true);
        String text;
        float until;
    }

    @Override
    void attach(Main main) {
        super.attach(main);
        Use.catcher = this;
    }

    /** Seconds since this game started, by the clock on the wall (the limits go by it). */
    float now() {
        return (System.nanoTime() - born) / 1e9f;
    }

    /** Whether quick messages are on for this player (Settings.QUICK). */
    static boolean on() {
        return Settings.on(Settings.QUICK, true);
    }

    /**
     * The quick key: the letter the settings name (T if none), or, when the game has one of its actions on it, the
     * first letter of FALLBACK it has none on. The number keys, F keys and Esc are never letters.
     */
    static int key() {
        String named = Settings.get(Settings.QUICK_KEY, String.valueOf(DEFAULT_KEY)).trim().toUpperCase(java.util.Locale.ROOT);
        String tried = (named.length() == 1 && named.charAt(0) >= 'A' && named.charAt(0) <= 'Z' ? named : "") + FALLBACK;
        for (int i = 0; i < tried.length(); i++) {
            int candidate = com.badlogic.gdx.Input.Keys.A + (tried.charAt(i) - 'A');
            if (!Actions.keyBindings.containsValue(candidate)) return candidate;
        }
        return com.badlogic.gdx.Input.Keys.T;
    }

    /** The quick key's letter, for the player. */
    static String keyName() {
        return String.valueOf((char) ('A' + key() - com.badlogic.gdx.Input.Keys.A));
    }

    /** What the Multiplayer window says of quick messages, on its tick box. */
    static String menuLabel() {
        return " Quick messages: " + keyName() + ", then 1 to " + COUNT;
    }

    // Keys

    /** On the game's thread, as a key reaches the game's list of key events (Use.HeldKeys), outside this mod's frame. */
    @Override
    public boolean caught(int pressed) {
        if (!enabled || System.nanoTime() - lastFrame > 300000000L) {
            open = false;
            return false;
        }
        if (pressed == key) {
            open = !open;
            openedAt = now();
            Main.log("quick message list " + (open ? "opened" : "closed") + " (" + keyName() + ")");
            return true;
        }
        if (!open) return false;
        int number = -1;
        if (pressed >= com.badlogic.gdx.Input.Keys.NUM_0 && pressed <= com.badlogic.gdx.Input.Keys.NUM_9) number = pressed - com.badlogic.gdx.Input.Keys.NUM_0;
        if (pressed >= com.badlogic.gdx.Input.Keys.NUMPAD_0 && pressed <= com.badlogic.gdx.Input.Keys.NUMPAD_9) number = pressed - com.badlogic.gdx.Input.Keys.NUMPAD_0;
        if (number < 0) return false;
        // A number the list has is said; 0 opens the Give gold page. Either way the hotbar does not take it.
        if (number == 0) {
            giveGold = true;
            open = false;
        }
        if (number >= 1 && number <= COUNT) {
            picked.add(number);
            open = false;
        }
        return true;
    }

    /** Whether the list is open (for tests). */
    boolean listOpen() {
        return open;
    }

    // Every frame

    @Override
    void frame(Game game, boolean together) {
        lastFrame = System.nanoTime();
        float now = now();
        boolean was = enabled;
        enabled = on();
        key = key();
        if (test != null) test.frame(game, together, now);
        if (!enabled) {
            if (was) Main.log("quick messages are off for this player");
            open = false;
            picked.clear();
            clearShown();
            return;
        }
        // A menu that takes the keys closes the list (Esc opens the pause menu as usual).
        if (open && OverlayManager.instance != null && OverlayManager.instance.current() != null && OverlayManager.instance.current().catchInput) open = false;
        if (open && now - openedAt > LIST_SECONDS) open = false;
        for (int i = 0; i < picked.size; i++) say(picked.get(i), now);
        picked.clear();
        if (giveGold) {
            giveGold = false;
            main.menu.openGiveGold();
        }
        if (!hinted && together) {
            hinted = true;
            addLine(GREY + "Quick messages: press " + keyName() + ", then a number" + END, now, 8f);
        }
        overHeads(game, now);
        draw(now);
    }

    /** This player says number n: to everyone else, and on this screen as "You: ...". */
    void say(int number, float now) {
        if (number < 1 || number > COUNT) return;
        if (!mine.take(now)) {
            Main.log("quick message: " + number + " (" + WORDS[number] + ") not sent: too fast");
            if (now - tooFastAt > 1f) {
                tooFastAt = now;
                addLine(GREY + "Too fast: wait a moment" + END, now, 3f);
            }
            return;
        }
        if (main.hosting()) main.send(Link.SAID, new byte[] {0, (byte) number});
        else main.send(Link.SAY, new byte[] {(byte) number});
        Main.log("quick message: sent " + number + " (" + WORDS[number] + ") to " + main.peers().size() + " other player(s)");
        addLine(GREY + "You:" + END + " " + words(number), "me " + number, now, LINE_SECONDS);
        sound("ui/ui_dialogue_next.mp3", 0.5f);
    }

    // Messages

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type == Link.SAY) {
            if (main.hosting()) fromJoiner(body, from);
            else dropped(from, "a SAY, which only the host takes");
            return true;
        }
        if (type == Link.SAID) {
            if (!main.hosting() && from.isHost()) fromHost(game, body);
            else dropped(from, "a SAID, which only the host sends");
            return true;
        }
        return false;
    }

    /** Host: a joiner says something. Shown here, and passed on to every other joiner. */
    private void fromJoiner(ByteBuffer body, Peer from) {
        if (body.remaining() < 1) {
            dropped(from, "an empty quick message");
            return;
        }
        int number = body.get() & 0xff;
        if (number < 1 || number > COUNT) {
            dropped(from, "quick message number " + number + ", which is not on the list");
            return;
        }
        if (!limit(from).take(now())) {
            dropped(from, "quick message " + number + ": too many too fast");
            return;
        }
        byte[] said = {(byte) from.slot(), (byte) number};
        int passed = 0;
        for (Peer other : main.peers()) {
            if (other == from) continue;
            main.sendTo(other, Link.SAID, said);
            passed++;
        }
        shown(Main.playing(), from, number, passed);
    }

    /** Joiner: the host says that a player (the host, or another joiner) says something. */
    private void fromHost(Game game, ByteBuffer body) {
        Peer host = main.hostPeer();
        if (body.remaining() < 2) {
            dropped(host, "a quick message cut short (" + body.remaining() + " bytes)");
            return;
        }
        int slot = body.get() & 0xff, number = body.get() & 0xff;
        if (slot == main.mySlot()) return;   // this player's own: shown when said
        Peer sender = main.peer(slot);
        if (sender == null) {
            dropped(host, "a quick message from slot " + slot + ", where nobody is");
            return;
        }
        if (number < 1 || number > COUNT) {
            dropped(sender, "quick message number " + number + ", which is not on the list");
            return;
        }
        if (!limit(sender).take(now())) {
            dropped(sender, "quick message " + number + ": too many too fast");
            return;
        }
        shown(game, sender, number, -1);
    }

    private Limit limit(Peer peer) {
        Limit limit = limits.get(peer);
        if (limit == null) limits.put(peer, limit = new Limit(TAKE_BURST, TAKE_REFILL));
        return limit;
    }

    /** A message not taken: logged, ten lines in ten seconds at most (a flood does not flood the log). */
    private void dropped(Peer from, String what) {
        float now = now();
        if (now - dropsSince > 10f) {
            if (dropsLogged > 10) Main.log("quick message: " + (dropsLogged - 10) + " more dropped and not logged");
            dropsSince = now;
            dropsLogged = 0;
        }
        if (++dropsLogged <= 10) Main.log("quick message: dropped " + what + " from " + from);
    }

    /** Someone else said number n: a line here, their words over them, and a sound. passed: how many it went on to (host), else -1. */
    private void shown(Game game, Peer sender, int number, int passed) {
        String where = game == null ? "" : where(game, sender);
        Main.log("quick message: " + sender + " says " + number + " (" + WORDS[number] + ")" + (where.isEmpty() ? "" : " " + where)
                + (passed >= 0 ? "; passed on to " + passed + " other joiner(s)" : "") + (enabled ? "" : "; not shown, quick messages are off here"));
        if (!enabled) return;
        float now = now();
        String name = NameTag.printable(sender.name()).replace("[", "[[");
        addLine(NAME + name + ":" + END + " " + words(number) + (where.isEmpty() ? "" : " " + GREY + where + END), sender.slot() + " " + number, now, LINE_SECONDS);
        OverHead over = overHead.get(sender);
        if (over == null) overHead.put(sender, over = new OverHead());
        over.text = WORDS[number];
        over.until = now + OVER_HEAD_SECONDS;
        sound("ui/ui_dialogue_open.mp3", 0.8f);
        if (test != null) test.shown(sender, number);
    }

    private static String words(int number) {
        return number == HELP ? RED + WORDS[number] + END : WORDS[number];
    }

    /**
     * Where the sender is from this player's view, when both are in the shared level: "(ahead, 6 tiles)", "(to your
     * left, ...)", "(to your right, ...)", "(behind you, ...)", "(beside you)"; else nothing.
     */
    private static String where(Game game, Peer sender) {
        if (!sender.here() || game.player == null || GameManager.renderer == null || GameManager.renderer.camera == null) return "";
        float dx = sender.x() - game.player.x, dy = sender.y() - game.player.y;
        float distance = (float) Math.hypot(dx, dy);
        if (distance < 1.5f) return "(beside you)";
        // The camera's x and z are the world's x and y. Its right is its direction crossed with its up, as the
        // projection draws it: so this holds however the world is laid out.
        Vector3 direction = GameManager.renderer.camera.direction, right = new Vector3(direction).crs(GameManager.renderer.camera.up);
        float ahead = dx * direction.x + dy * direction.z, side = dx * right.x + dy * right.z;
        float angle = (float) Math.toDegrees(Math.atan2(side, ahead));
        String way = Math.abs(angle) <= 35f ? "ahead" : Math.abs(angle) >= 135f ? "behind you" : angle > 0f ? "to your right" : "to your left";
        int tiles = Math.round(distance);
        return "(" + way + ", " + tiles + (tiles == 1 ? " tile)" : " tiles)");
    }

    private static void sound(String file, float volume) {
        try {
            Audio.playSound(file, volume);
        } catch (Throwable quiet) {
            // A sound is never in the way of the message.
        }
    }

    // Who comes and goes

    @Override
    void left(Peer peer) {
        limits.remove(peer);
        OverHead over = overHead.remove(peer);
        if (over != null) over.tag.remove();
    }

    @Override
    void stopped() {
        limits.clear();
        clearShown();
        open = false;
        picked.clear();
        hinted = false;
    }

    // What is drawn

    private void addLine(String text, float now, float seconds) {
        addLine(text, null, now, seconds);
    }

    /** A line; one the same as the last still shown (same, not null) counts up on it instead ("x3"). */
    private void addLine(String text, String same, float now, float seconds) {
        Line last = lines.isEmpty() ? null : lines.get(lines.size() - 1);
        if (same != null && last != null && same.equals(last.same)) {
            last.times++;
            last.until = now + seconds;
            linesChanged = true;
            return;
        }
        lines.add(new Line(text, same, now + seconds));
        while (lines.size() > LINES) lines.remove(0);
        linesChanged = true;
    }

    /** The words over each player who said something lately, above their name tag. */
    private void overHeads(Game game, float now) {
        boolean tags = Settings.on(Settings.NAME_TAGS, true);
        for (Iterator<Map.Entry<Peer, OverHead>> each = overHead.entrySet().iterator(); each.hasNext(); ) {
            Map.Entry<Peer, OverHead> entry = each.next();
            Peer peer = entry.getKey();
            OverHead over = entry.getValue();
            if (now > over.until) {
                over.tag.remove();
                each.remove();
                continue;
            }
            // Over the name when names are shown; where the name would be when they are not.
            over.tag.lift = tags ? 1.5f : 0f;
            over.tag.frame(game, peer.standIn(), peer.look, over.text, main.downed.knocked(peer));
        }
    }

    /** The list (when open) and the lines, on the game's HUD stage, sized for the screen. */
    private void draw(float now) {
        for (Iterator<Line> each = lines.iterator(); each.hasNext(); ) {
            if (now > each.next().until) {
                each.remove();
                linesChanged = true;
            }
        }
        Stage ui = Game.ui;
        if (ui != stage) {
            removeDrawn();
            stage = ui;
        }
        if (ui == null) return;
        // The game's font is a pixel font of 11-pixel lines: drawn at whole sizes, 1 up to 600 lines of screen.
        int scale = Math.max(1, Math.min(4, Math.round(ui.getHeight() / 450f)));
        float pad = 4f * scale;

        if (open) {
            if (listTable == null || listFor != key * 10 + scale) {
                if (listTable != null) listTable.remove();
                listFor = key * 10 + scale;
                listTable = table(scale);
                listTable.add(label("Quick message", scale)).left().padBottom(2f * scale);
                listTable.row();
                for (int n = 1; n <= COUNT; n++) {
                    listTable.add(label(KEY + n + END + "  " + words(n), scale)).left().padBottom(scale);
                    listTable.row();
                }
                listTable.add(label(KEY + "0" + END + "  Give gold", scale)).left().padTop(2f * scale);
                listTable.row();
                listTable.add(label(KEY + keyName() + END + "  " + GREY + "close" + END, scale)).left().padTop(2f * scale);
                listTable.pack();
            }
            listTable.setPosition(pad * 2f, Math.max(pad, (ui.getHeight() - listTable.getHeight()) / 2f));
            if (listTable.getStage() != ui) ui.addActor(listTable);
        } else if (listTable != null && listTable.getStage() != null) {
            listTable.remove();
        }

        if (linesChanged || feedScale != scale || (feedTable != null && feedTable.getStage() != ui && !lines.isEmpty())) {
            linesChanged = false;
            feedScale = scale;
            if (feedTable != null) feedTable.remove();
            feedTable = null;
            if (!lines.isEmpty()) {
                feedTable = table(scale);
                for (Line line : lines) {
                    feedTable.add(label(line.shown(), scale)).left().padBottom(scale);
                    feedTable.row();
                }
                feedTable.pack();
                ui.addActor(feedTable);
            }
        }
        // At the top left, under the hotbar's row (the game draws it across the top, a UI size high), and under the
        // player's status effects when there are any (the game lists them there from 2.5 UI sizes down, 0.4 apart).
        if (feedTable != null) {
            Game game = Game.instance;
            int effects = game == null || game.player == null || game.player.statusEffects == null ? 0 : game.player.statusEffects.size;
            float below = Game.GetUiSize() * (effects == 0 ? 1f : 2.5f + 0.4f * effects);
            feedTable.setPosition(pad * 2f, ui.getHeight() - below - pad - feedTable.getHeight());
        }
    }

    private static Table table(int scale) {
        Table table = new Table();
        table.setBackground(backing());
        table.pad(3f * scale, 4f * scale, 3f * scale, 4f * scale);
        table.setTouchable(Touchable.disabled);
        return table;
    }

    private static Label label(String text, int scale) {
        Label label = new Label(text, UiSkin.getSkin().get(Label.LabelStyle.class));
        label.setFontScale(scale);
        label.setTouchable(Touchable.disabled);
        return label;
    }

    /** A dark, half-clear strip behind the text, so that it reads over the level. */
    private static TextureRegionDrawable backing() {
        if (backing == null) {
            Pixmap pixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            pixel.setColor(0f, 0f, 0f, 0.55f);
            pixel.fill();
            backing = new TextureRegionDrawable(new TextureRegion(new Texture(pixel)));
            pixel.dispose();
        }
        return backing;
    }

    private void removeDrawn() {
        if (listTable != null) listTable.remove();
        if (feedTable != null) feedTable.remove();
        listTable = null;
        feedTable = null;
        listFor = -1;
        feedScale = -1;
    }

    /** Everything shown taken away: the lines, the list, the words over players. */
    private void clearShown() {
        lines.clear();
        linesChanged = false;
        removeDrawn();
        for (OverHead over : overHead.values()) over.tag.remove();
        overHead.clear();
    }
}
