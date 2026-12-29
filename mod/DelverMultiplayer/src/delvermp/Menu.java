package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.EventListener;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.Drawable;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.game.Colors;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.input.ControllerState;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.overlays.PauseOverlay;
import com.interrupt.dungeoneer.overlays.WindowOverlay;
import com.interrupt.dungeoneer.screens.BaseScreen;
import com.interrupt.dungeoneer.screens.MainMenuScreen;
import com.interrupt.dungeoneer.screens.OverlayWrapperScreen;
import com.interrupt.dungeoneer.ui.UiSkin;
import com.interrupt.managers.StringManager;

import java.lang.reflect.Field;

/**
 * The multiplayer menu: a "Multiplayer" button on the game's main menu and on its pause menu, and the window
 * it opens, made of the game's own menu parts (its WindowOverlay, its skin, its buttons). Everything the keys
 * do can be done here: host the co-op run or a new one, join a Steam friend or an address, leave. The window
 * also holds what used to be set in text files: the address to join, the name shown to the other players (when
 * Steam gives none), the figure the other players see and whether names are shown over heads.
 *
 * No game class is changed: the buttons are added to tables the game has already built, each time it builds
 * them. The main menu's row of buttons is a private field of the game's, read by name; if it cannot be read
 * the button is put on the menu's stage instead, in a corner.
 *
 * Hosting from the window opens a waiting room first (Session): the window then shows how many players the
 * room takes (the host has Fewer and More; also on the page while hosting a run), a row for everyone in
 * it (the same rows in every game), how each looks and whether each guest is ready, with the host's Start,
 * a Remove on each guest's row, Close and an invite list of online Steam friends, and a guest's Ready and Leave. A joiner's window opens by itself when they get into a
 * host's room, on the menu or over their game.
 *
 * The Mods page (from 0.5.0, Mods): the host's way to switch the mods that change the game on and off before a run
 * ("Changes the game (everyone needs it)", with tick boxes; "Only for you (art, sound)" listed), and a refused
 * joiner's list of the host's mods against its own, each with what to do: Open page for a Workshop item it lacks
 * (its Workshop page, where Steam shows the item's real title and the player subscribes if they want it: the mod
 * never subscribes to an id another game named), Switch on or Switch off for one it has, or ask the host for one
 * that is not on the Workshop. It opens by itself
 * when a join is refused for mods, from the Mods button of the main page and the room, and from a run in the
 * friends or public list whose lobby says it needs other mods. Switching is only on the main menu, outside a
 * session (or in the host's room with nobody in it), and says when a restart of Delver is needed.
 *
 * Hosting and joining start from the main menu or a game being played, never from inside another screen, so
 * a choice made in the window closes it first and is carried out a frame or two later (Session.canAct).
 * What the mod has to say meanwhile ("Connecting", a refusal) shows on a line at the foot of the main menu,
 * where the keys used to say nothing at all.
 *
 * All of it works with a controller, through the game's own way of doing it: the main menu's list of entries
 * (forController) and the window's buttonOrder, which holds everything on a page that can be pressed, in order. The
 * window adds what the game's lacks for pages that change: what is chosen is kept, or begun again on a new page; B
 * goes back a page, as Escape does; a chosen tick box or text field shows that it is. Only the typing itself needs a
 * keyboard (on a Steam Deck, Steam's own on the screen).
 */
final class Menu {
    private static final float SAID_FOR = 8f;
    /** The setting that keeps the address last typed to join. */
    private static final String ADDRESS = "address";

    private final Main main;
    private Screen menuScreen;
    private TextButton menuButton;
    private Label menuLine;
    /** The steps of the Give gold page's Less and More; after the last one below what the player has, all of it. */
    private static final int[] GIFTS = {1, 5, 10, 25, 50, 100, 250, 500, 1000, 2500, 5000};
    private Overlay pauseSeen;
    private TextButton pauseButton;
    private Runnable wanted;
    private float wantedFor;
    private String said = "";
    private float saidClock = SAID_FOR;
    private Window open;
    private TextField.TextFieldStyle fieldStyle;
    private MenuTest test;
    private boolean testAsked;
    private Session.State lastState = Session.State.IDLE;

    Menu(Main main) {
        this.main = main;
    }

    /** Something the mod told the player: kept for the main menu's line and the window's. */
    void say(String text) {
        said = text == null ? "" : text;
        saidClock = 0f;
    }

    void frame() {
        float delta = Gdx.graphics.getDeltaTime();
        saidClock += delta;
        if (!testAsked) {
            testAsked = true;
            test = MenuTest.ifWanted(this);
        }
        if (test != null) test.frame();
        GameApplication app = GameApplication.instance;
        Screen screen = app == null ? null : app.getScreen();
        Session.State state = main.session.state();
        if (state == Session.State.IN_ROOM && lastState != Session.State.IN_ROOM && open == null) showRoom(screen);
        lastState = state;
        // Kept until the page is shown: the screen may not be one it can open on yet (a level still loading).
        if (main.session.modsRefused() && (main.session.hostMods() == null || showMods(screen, main.session.hostMods()))) main.session.modsPageShown();
        try {
            if (screen instanceof MainMenuScreen) onMainMenu((MainMenuScreen) screen);
            Overlay current = OverlayManager.instance == null ? null : OverlayManager.instance.current();
            if (current instanceof PauseOverlay) onPauseMenu((PauseOverlay) current);
        } catch (Throwable problem) {
            if (menuScreen != screen) Main.log("menu: could not add to the game's menu: " + problem);
            menuScreen = screen;
        }
        if (wanted != null) {
            wantedFor += delta;
            if (Session.canAct() && !(screen instanceof OverlayWrapperScreen)) {
                Runnable now = wanted;
                wanted = null;
                now.run();
            } else if (wantedFor > 5f) {
                wanted = null;
                main.tell("Not now: wait until the game or the menu is up");
            }
        }
    }

    /** Opens the window on the waiting room: over the main menu, or over the game being played. */
    private void showRoom(Screen screen) {
        if (screen instanceof MainMenuScreen) {
            GameApplication.SetScreen(new OverlayWrapperScreen(new Window(false)));
        } else if (Main.playing() != null && OverlayManager.instance != null) {
            OverlayManager.instance.push(new Window(true));
        } else {
            return;
        }
        Main.log("menu: opened the window on the waiting room");
    }

    /** Opens the window on the host's mods against this game's (after a refusal for mods). */
    /** Opens the window on the host's mods; false when this screen cannot show it yet. */
    private boolean showMods(Screen screen, java.util.List<Mods.Entry> host) {
        if (open != null) {
            open.openMods(host);
        } else if (screen instanceof MainMenuScreen) {
            GameApplication.SetScreen(new OverlayWrapperScreen(new Window(false).withMods(host)));
        } else if (Main.playing() != null && OverlayManager.instance != null) {
            OverlayManager.instance.push(new Window(true).withMods(host));
        } else {
            return false;
        }
        Main.log("menu: opened the window on the host's mods");
        return true;
    }

    /** Opens the window on its Give gold page, over the game being played (the quick key, then 0). */
    void openGiveGold() {
        if (open != null || Main.playing() == null || OverlayManager.instance == null) return;
        if (!main.connected() || main.peers().isEmpty()) {
            main.tell("Nobody is here to give gold to");
        } else if (main.downed.meDown()) {
            main.tell("Not while you are down");
        } else {
            OverlayManager.instance.push(new Window(true).withGold());
            Main.log("menu: opened the window on Give gold");
        }
    }

    // The game's own menus

    private void onMainMenu(MainMenuScreen screen) throws Exception {
        if (screen != menuScreen || menuButton == null || menuButton.getStage() == null) {
            Field field = MainMenuScreen.class.getDeclaredField("buttonTable");
            field.setAccessible(true);
            Table row = (Table) field.get(screen);
            if (row == null || row.getChildren().size == 0 || row.getStage() == null) return;   // not built yet
            menuScreen = screen;
            menuButton = button("Multiplayer", new Runnable() {
                @Override
                public void run() {
                    GameApplication.SetScreen(new OverlayWrapperScreen(new Window(false)));
                }
            });
            row.add(menuButton).align(16).height(20f);
            row.pack();
            forController(screen, menuButton);
            menuLine = new Label("", UiSkin.getSkin().get(Label.LabelStyle.class));
            menuLine.setAlignment(1);
            menuLine.setWrap(true);   // a long line (why a join failed) takes two rows, not the screen's edge
            Table foot = new Table();
            foot.setFillParent(true);
            foot.bottom().padBottom(4f);
            foot.setTouchable(Touchable.disabled);
            foot.add(menuLine).width(row.getStage().getWidth() * 0.9f);
            row.getStage().addActor(foot);
            Main.log("menu: the Multiplayer button is on the main menu");
        }
        if (menuLine != null) menuLine.setText(line());
    }

    /**
     * Puts the button on the list the main menu goes through with a controller (the three saves, Options), at its
     * end. The game makes the list again whenever it makes the menu's buttons again, and this follows.
     */
    private static void forController(MainMenuScreen screen, final TextButton button) {
        try {
            Field field = BaseScreen.class.getDeclaredField("gamepadEntries");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Array<BaseScreen.GamepadEntry> entries = (Array<BaseScreen.GamepadEntry>) field.get(screen);
            BaseScreen.GamepadEntryListener press = screen.new GamepadEntryListener() {
                @Override
                public void onPress() {
                    click(button);
                }
            };
            entries.add(screen.new GamepadEntry(button, press, screen.new GamepadEntryListener()));
        } catch (Throwable noGamepad) {
            Main.log("menu: the main menu's button is for the mouse only: " + noGamepad);
        }
    }

    private void onPauseMenu(PauseOverlay pause) {
        if (pause == pauseSeen && pauseButton != null && pauseButton.getStage() != null) return;
        if (pause.stageTable == null || pause.stageTable.getChildren().size == 0) return;
        Actor frame = pause.stageTable.getChildren().first();
        if (!(frame instanceof Table) || ((Table) frame).getChildren().size == 0) return;
        Actor content = ((Table) frame).getChildren().first();
        if (!(content instanceof Table)) return;
        pauseSeen = pause;
        final PauseOverlay closing = pause;
        pauseButton = button("Multiplayer", new Runnable() {
            @Override
            public void run() {
                OverlayManager.instance.remove(closing);
                OverlayManager.instance.push(new Window(true));
            }
        });
        Actor quit = addAboveQuit((Table) content, pauseButton);
        try {
            Field order = WindowOverlay.class.getDeclaredField("buttonOrder");
            order.setAccessible(true);
            @SuppressWarnings("unchecked")
            Array<Actor> buttons = (Array<Actor>) order.get(pause);
            int at = quit == null ? -1 : buttons.indexOf(quit, true);
            if (at >= 0) buttons.insert(at, pauseButton);
            else buttons.add(pauseButton);
        } catch (Throwable noGamepad) {
            // the button still works with the mouse
        }
        Main.log("menu: the Multiplayer button is on the pause menu");
    }

    /**
     * Puts a button on the pause menu just above the game's Quit, so Quit stays the last button (a little apart) whatever
     * other mods add, and gives back Quit (null if it isn't found: the button then goes at the end). The game lays the
     * menu out as one column (its heading, Resume, Options, Quit), so the column is laid again with the button in place.
     */
    private static Actor addAboveQuit(Table content, Actor button) {
        String quitText = StringManager.get("overlays.PauseOverlay.quitButton").trim();
        Actor quit = null;
        for (Actor a : content.getChildren()) {
            if (a instanceof TextButton && ((TextButton) a).getText().toString().trim().equals(quitText)) quit = a;
        }
        if (quit == null) {
            content.row();
            content.add(button).padTop(1f).fillX();
            return null;
        }
        Array<Actor> was = new Array<Actor>(content.getChildren());
        content.clearChildren();
        for (Actor a : was) {
            if (a == quit) {
                content.add(button).padBottom(1f).fillX();
                content.row();
                content.add(a).padTop(6f).fillX();
            } else if (a instanceof Label) {
                content.add(a).padBottom(8f);
            } else {
                content.add(a).padBottom(1f).fillX();
            }
            content.row();
        }
        return quit;
    }

    // What to show

    /** One line on where multiplayer stands, or the last thing said while nothing is going on. */
    String line() {
        Session.State state = main.session.state();
        switch (state) {
            case ROOM: return roomLine();
            case IN_ROOM: return "In " + main.session.roomHost() + "'s waiting room";
            case STARTING_HOST: return "Starting the co-op run...";
            case STARTING_JOIN: return "Joining...";
            case CONNECTING:
            case ASKING: return "Connecting...";
            case HOSTING: return main.connected() ? "Hosting: " + others() + (main.peers().size() > 1 ? " are" : " is") + " with you" : "Hosting: waiting for a player";
            case JOINED: return "In " + host() + "'s co-op run" + (joinersBesideMe() == null ? "" : ", with " + joinersBesideMe());
            default: return saidClock < SAID_FOR ? said : "";
        }
    }

    private String others() {
        String names = main.session.othersNames();
        return names == null || names.isEmpty() ? "nobody" : names;
    }

    /** Joiner: the other joiners in the run ("Ben and Cy"), or null when the host is the only other player. */
    private String joinersBesideMe() {
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (Peer peer : main.peers()) {
            if (!peer.isHost()) names.add(peer.name());
        }
        return Session.names(names);
    }

    /** The host's waiting room in a line: who is in it and who is ready. */
    private String roomLine() {
        Session session = main.session;
        int guests = session.roomGuests();
        if (guests == 0) return "Waiting room open";
        String waiting = session.notReady();
        return "Waiting room: " + (guests + 1) + " of " + session.roomSize() + " players, "
                + (waiting == null ? "everyone is ready" : waiting + " not ready");
    }

    private String host() {
        Peer host = main.hostPeer();
        return host == null ? "the host" : host.name();
    }

    // Carrying a choice out

    private void later(Runnable action) {
        wanted = action;
        wantedFor = 0f;
    }

    private TextButton button(String text, final Runnable action) {
        TextButton made = new TextButton(" " + text + " ", UiSkin.getSkin().get(TextButton.TextButtonStyle.class));
        made.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                action.run();
            }
        });
        return made;
    }

    /** The game's skin has no text field of its own: one made from its font and its button art. */
    private TextField.TextFieldStyle fieldStyle() {
        if (fieldStyle != null) return fieldStyle;
        Skin skin = UiSkin.getSkin();
        Pixmap dot = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        dot.setColor(Color.WHITE);
        dot.fill();
        TextureRegionDrawable white = new TextureRegionDrawable(new TextureRegion(new Texture(dot)));
        dot.dispose();
        TextField.TextFieldStyle style = new TextField.TextFieldStyle();
        style.font = skin.getFont("default-font");
        style.fontColor = Color.WHITE;
        Drawable cursor = white.tint(Color.WHITE);
        cursor.setMinWidth(1f);
        style.cursor = cursor;
        style.selection = white.tint(new Color(0.3f, 0.4f, 0.7f, 1f));
        style.background = skin.getDrawable("down");
        fieldStyle = style;
        return style;
    }

    // For tests (Dev: menu=...)

    /** Presses the Multiplayer button of whichever of the game's menus is showing. */
    boolean pressOpen() {
        Overlay current = OverlayManager.instance == null ? null : OverlayManager.instance.current();
        Screen screen = GameApplication.instance == null ? null : GameApplication.instance.getScreen();
        // The main menu's button only on the main menu: one left from before a game would take the game away.
        TextButton target = current instanceof PauseOverlay ? pauseButton : screen instanceof MainMenuScreen ? menuButton : null;
        return target != null && target.getStage() != null && click(target);
    }

    /** Presses the window's button with this text, or ticks its box with it. */
    boolean press(String text) {
        Actor found = open == null ? null : open.find(text);
        return found != null && click(found);
    }

    boolean type(String field, String text) {
        return open != null && open.type(field, text);
    }

    boolean showing() {
        return open != null;
    }

    /** The heading of the page the window shows, or null when it is not open. */
    String page() {
        return open == null ? null : open.heading;
    }

    /** What the window has chosen for a controller, or null when nothing is (or it is not open). */
    String chosen() {
        return open == null ? null : open.keyAt(open.chosenAt());
    }

    Main main() {
        return main;
    }

    private static boolean click(Actor actor) {
        boolean any = false;
        for (EventListener listener : actor.getListeners()) {
            if (listener instanceof ClickListener) {
                ((ClickListener) listener).clicked(new InputEvent(), 0f, 0f);
                any = true;
            }
        }
        return any;
    }

    // The window

    final class Window extends WindowOverlay {
        private final boolean inGame;
        private Session.State shown;
        private boolean shownConnected;
        private Label status;
        private TextField address, name;
        private final Array<Actor> pressable = new Array<Actor>();
        /** The second page: the player's own name and looks. The third: Steam friends who are hosting. */
        private boolean playerPage, friendsPage, invitePage, publicPage;
        /** The Mods page: the host's list to compare with (null: this game's own mods, to switch), the part shown. */
        private boolean modsPage;
        private java.util.List<Mods.Entry> modsHost;
        private int modsPart;
        private String friendsShown = "", roomShown = "", partyShown = "";
        /** The invite page: online friends when it was opened, which of them were invited, the page of them shown. */
        private java.util.List<Steam.Friend> online = new java.util.ArrayList<Steam.Friend>();
        private final java.util.Set<Long> invited = new java.util.HashSet<Long>();
        private int invitePart;
        /** The room's players and the Give gold page's: which part of them is shown, when they are more than PLAYERS_A_PART. */
        private int playersPart;
        private static final int PLAYERS_A_PART = 8;
        private float lookClock;
        /** The heading of the page shown ("Multiplayer", "Waiting room", "Your player", ...). */
        private String heading = "";

        Window(boolean inGame) {
            this.inGame = inGame;
            // On the main menu there is no game behind the window to dim (the game's own Options does the same).
            this.dimScreen = inGame;
        }

        /** The Give gold page: how much a press gives, what it shows (drawn again when that changes), its age. */
        private boolean goldPage, goldAlone;
        private int giving = 10;
        private String goldShown = "";
        private float goldAge;

        Window withGold() {
            goldPage = true;
            playersPart = 0;
            goldAlone = stageTable == null;   // opened on this page (the quick key): Back closes the window
            goldAge = 0f;
            return this;
        }

        /** Shown first on the Mods page, against the host's list. */
        Window withMods(java.util.List<Mods.Entry> host) {
            modsPage = true;
            modsHost = host;
            modsPart = 0;
            Mods.refresh();
            return this;
        }

        /** Goes to the Mods page: the host's list against this game's, or (null) this game's own to switch. */
        void openMods(java.util.List<Mods.Entry> host) {
            keep();
            withMods(host);
            if (stageTable != null) makeLayout();
        }

        /**
         * The game's own layout, then shrunk if the page is taller than the screen. A small game window has
         * little room (the game sizes its windows by the screen), and a waiting room of eight players (PLAYERS_A_PART) with a
         * Remove button each, or a long note, would otherwise run off the top and bottom.
         */
        @Override
        protected void makeLayout() {
            String page = heading, was = keyAt(gamepadSelectionIndex);
            super.makeLayout();
            fitToScreen();
            chooseAgain(page, was);
        }

        /**
         * What a controller has chosen, after the page was made again. The game keeps only its number, for windows that
         * never change: here the same number could be another button (someone came into the room), or none at all, which
         * stops the game when it is pressed. So the same button is found again; one that is gone leaves the choice where
         * it was on the page; and another page begins at its first.
         */
        private void chooseAgain(String page, String was) {
            lastGamepadSelectionIndex = null;
            if (gamepadSelectionIndex == null) return;
            int at = 0;
            if (page.equals(heading)) {
                at = Math.min(gamepadSelectionIndex, buttonOrder.size - 1);
                for (int i = 0; i < buttonOrder.size; i++) {
                    if (was != null && was.equals(keyAt(i))) at = i;
                }
            }
            gamepadSelectionIndex = buttonOrder.size == 0 ? null : at;
        }

        Integer chosenAt() {
            return gamepadSelectionIndex;
        }

        /** What tells the button, tick box or field at this place from the page's others: its name, else its text. */
        String keyAt(Integer place) {
            if (place == null || place < 0 || place >= buttonOrder.size) return null;
            Actor actor = buttonOrder.get(place);
            if (actor.getName() != null) return actor.getName();
            return actor instanceof TextButton ? ((TextButton) actor).getText().toString().trim() : null;
        }

        private void fitToScreen() {
            if (stageTable == null || ui == null) return;
            stageTable.setTransform(false);
            stageTable.setScale(1f);
            // Laid out once first: a wrapped line (a Mods page note) knows its height only once it has a width.
            stageTable.invalidateHierarchy();
            stageTable.validate();
            float tall = stageTable.getPrefHeight(), wide = stageTable.getPrefWidth();
            float room = ui.getHeight(), across = ui.getWidth();
            if (tall <= 0f || room <= 0f) return;
            float scale = room * 0.95f / tall;
            if (wide > 0f && across > 0f) scale = Math.min(scale, across * 0.95f / wide);
            if (scale >= 0.97f / 0.95f) return;
            stageTable.setTransform(true);
            stageTable.setOrigin(ui.getWidth() / 2f, ui.getHeight() / 2f);
            stageTable.setScale(scale);
            int percent = Math.round(scale * 100f);
            if (percent != shrunkTo) Main.log("menu: the page is larger than the screen; shown at " + percent + "% of its size");
            shrunkTo = percent;
        }

        /** The last size a too-tall page was shrunk to, in percent, so the log says it once. */
        private int shrunkTo = 100;

        @Override
        public void onShow() {
            super.onShow();
            final Overlay me = this;
            ui.addListener(new InputListener() {
                @Override
                public boolean keyDown(InputEvent event, int keycode) {
                    if (keycode == 131 || keycode == 4) back("Escape");
                    return false;
                }
            });
            open = this;
            Main.log("menu: the window is showing" + (inGame ? " (in a game)" : ""));
        }

        @Override
        public void onHide() {
            super.onHide();
            keep();
            if (open == this) open = null;
        }

        @Override
        public void tick(float delta) {
            ControllerState pad = Game.gamepadManager.controllerState;
            if (pad.menuButtonEvents.contains(ControllerState.MenuButtons.CANCEL, true)) {
                // The game's own answer to B closes the whole window.
                pad.clearEvents();
                pad.resetState();
                back("a controller's B");
            }
            super.tick(delta);
            showChosen(address);
            showChosen(name);
            Session.State state = main.session.state();
            if (stageTable != null && (state != shown || main.connected() != shownConnected)) {
                keep();
                makeLayout();
            }
            if (status != null) status.setText(statusText());
            if (stageTable != null && shown == Session.State.HOSTING && !playerPage && !partyShown.equals(partyNow())) makeLayout();
            if (stageTable != null && main.session.inRoom() && !playerPage && !invitePage && !modsPage && !roomShown.equals(main.session.roomNow())) makeLayout();
            if (goldPage && stageTable != null) {
                goldAge += delta;
                if (!goldShown.equals(goldNow())) makeLayout();
            }
            if ((friendsPage || publicPage) && stageTable != null) {
                lookClock += delta;
                if (lookClock > 4f) {
                    lookClock = 0f;
                    main.steam.look();
                }
                if (!friendsShown.equals(friendsNow())) makeLayout();
            }
        }

        /** A field chosen with a controller takes the colour the game gives a chosen line (it does so for buttons only). */
        private void showChosen(TextField field) {
            if (field == null) return;
            boolean chosen = gamepadSelectionIndex != null && gamepadSelectionIndex < buttonOrder.size && buttonOrder.get(gamepadSelectionIndex) == field;
            field.setColor(chosen ? Colors.PARALYZE : Color.WHITE);
        }

        /** The hosting page's "N of M players", as one string: the page is drawn again when it changes. */
        private String partyNow() {
            return (main.peers().size() + 1) + "/" + Session.partySize();
        }

        private String statusText() {
            String now = line();
            return now.isEmpty() ? "Multiplayer is off" : now;
        }

        private void close() {
            OverlayManager.instance.remove(this);
        }

        /**
         * Escape, or a controller's B: what the page's Back button does, a page back (the main page or the room from the others), and
         * from the main page or the room, the window closes. It never leaves a room or a run.
         */
        private void back(String key) {
            Actor back = find("Back");
            if (back == null || !click(back)) close();
            Main.log("menu: " + key + ": the window " + (open == this ? "shows \"" + heading + "\"" : "is closed"));
        }

        /** Closes every menu that is up, then carries the choice out from the main menu or the game. */
        private void choose(final Runnable action) {
            keep();
            if (inGame) OverlayManager.instance.clear();
            else close();
            later(action);
        }

        /** Keeps what the fields hold. */
        private void keep() {
            if (address != null && !address.getText().trim().equals(Settings.get(ADDRESS, ""))) {
                Settings.set(ADDRESS, address.getText().trim());
                Settings.save();
            }
            if (name != null && !Identity.fromSteam()) Identity.rename(name.getText());
        }

        Actor find(String text) {
            for (Actor actor : pressable) {
                String label = actor instanceof TextButton ? ((TextButton) actor).getText().toString() : actor instanceof CheckBox ? ((CheckBox) actor).getText().toString() : "";
                if (label.trim().equalsIgnoreCase(text.trim()) || (actor.getName() != null && actor.getName().equalsIgnoreCase(text.trim()))) return actor;
            }
            return null;
        }

        boolean type(String field, String text) {
            TextField target = "address".equalsIgnoreCase(field) ? address : "name".equalsIgnoreCase(field) ? name : null;
            if (target == null) return false;
            target.setText("");
            ui.setKeyboardFocus(target);
            for (int i = 0; i < text.length(); i++) ui.keyTyped(text.charAt(i));
            return target.getText().equals(text);
        }

        private TextButton add(Table table, String text, Runnable action) {
            TextButton made = button(text, action);
            pressable.add(made);
            buttonOrder.add(made);
            return made;
        }

        /** A tick box a controller can come to: its text shows when it is chosen (the game's skin has no other sign). */
        private void add(CheckBox box) {
            if (!pressable.contains(box, true)) pressable.add(box);
            addGamepadButtonOrder(box, box.getLabel());
        }

        /** A text field a controller can come to: pressed, it takes what is typed next. */
        private void add(final TextField field, String called) {
            field.setName(called);
            field.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    ui.setKeyboardFocus(field);
                    if (gamepadSelectionIndex != null) say("Type it now. Steam Deck: Steam + X opens the keyboard");
                }
            });
            buttonOrder.add(field);
        }

        private Label label(String text) {
            return new Label(text, UiSkin.getSkin().get(Label.LabelStyle.class));
        }

        @Override
        public Table makeContent() {
            final Session session = main.session;
            shown = session.state();
            shownConnected = main.connected();
            pressable.clear();
            buttonOrder.clear();
            buttonLabels.clear();
            address = null;
            name = null;
            Table content = new Table();
            boolean room = shown == Session.State.ROOM || shown == Session.State.IN_ROOM;
            if (!room) invitePage = false;
            if (shown != Session.State.IDLE) publicPage = false;
            if (!canGive()) goldPage = false;
            Label header = label(goldPage ? "Give gold" : modsPage ? (modsHost != null ? "The host's mods" : "Mods") : playerPage ? "Your player" : invitePage ? "Invite a Steam friend" : room ? "Waiting room"
                    : friendsPage && shown == Session.State.IDLE ? "Steam friends hosting" : publicPage ? "Public games" : "Multiplayer");
            heading = header.getText().toString();
            header.setAlignment(1);
            content.add(header).colspan(3).width(210f).padBottom(2f);
            content.row();
            if (goldPage) {
                status = null;
                goldPage(content);
                return content;
            }
            if (modsPage) {
                status = null;
                modsPage(content);
                return content;
            }
            if (playerPage) {
                status = null;
                playerPage(content);
                return content;
            }
            if (friendsPage && shown == Session.State.IDLE) {
                status = null;
                friendsPage(content);
                return content;
            }
            if (publicPage) {
                status = null;
                publicPage(content);
                return content;
            }
            if (invitePage) {
                status = null;
                invitePage(content);
                return content;
            }
            if (room) {
                roomPage(content);
                return content;
            }
            friendsPage = false;
            status = label(statusText());
            status.setAlignment(1);
            status.setWrap(true);
            status.setColor(0.93f, 0.79f, 0.19f, 1f);
            content.add(status).colspan(3).width(210f).padBottom(6f);
            content.row();

            boolean idle = shown == Session.State.IDLE;
            if (idle) {
                boolean saved = CoopSave.runSaved();
                content.add(add(content, saved ? "Continue the co-op run" : "Host a co-op run", new Runnable() {
                    @Override
                    public void run() {
                        keep();
                        session.openRoom(false);
                    }
                })).colspan(3).fillX().padBottom(1f);
                content.row();
                if (saved) {
                    content.add(add(content, "Host a new run", new Runnable() {
                        @Override
                        public void run() {
                            keep();
                            session.openRoom(true);
                        }
                    })).colspan(3).fillX().padBottom(1f);
                    content.row();
                }
                content.add(add(content, "Join a Steam friend", new Runnable() {
                    @Override
                    public void run() {
                        if (StandInCarrier.wanted()) {
                            // A test's stand-in for Steam has one host and no list.
                            choose(new Runnable() {
                                @Override
                                public void run() {
                                    session.join(null);
                                }
                            });
                            return;
                        }
                        keep();
                        friendsPage = true;
                        lookClock = 0f;
                        main.steam.look();
                        makeLayout();
                    }
                })).colspan(3).fillX().padBottom(1f).padTop(4f);
                content.row();
                if (!StandInCarrier.wanted()) {
                    content.add(add(content, "Find a public game", new Runnable() {
                        @Override
                        public void run() {
                            keep();
                            publicPage = true;
                            lookClock = 0f;
                            main.steam.look();
                            makeLayout();
                        }
                    })).colspan(3).fillX().padBottom(1f);
                    content.row();
                }
                address = new TextField(Settings.get(ADDRESS, ""), fieldStyle());
                address.setMessageText("host's address");
                add(address, "Address");
                content.add(address).colspan(2).fillX().expandX().height(16f).padRight(4f).padTop(4f);
                TextButton join = add(content, "Join", new Runnable() {
                    @Override
                    public void run() {
                        final String where = address.getText().trim();
                        if (where.isEmpty()) {
                            say("Type the host's address first");
                            return;
                        }
                        choose(new Runnable() {
                            @Override
                            public void run() {
                                session.join(where);
                            }
                        });
                    }
                });
                join.setName("Join address");
                content.add(join).padTop(4f);
                content.row();
            } else {
                final boolean hosting = shown == Session.State.HOSTING || shown == Session.State.STARTING_HOST;
                content.add(add(content, hosting ? "End the session" : "Leave", new Runnable() {
                    @Override
                    public void run() {
                        choose(new Runnable() {
                            @Override
                            public void run() {
                                session.stopKey();
                            }
                        });
                    }
                })).colspan(3).fillX().padBottom(1f);
                content.row();
                if (shown == Session.State.HOSTING) {
                    partyShown = partyNow();
                    sizeRow(content, (main.peers().size() + 1) + " of " + Session.partySize() + " players", true);
                }
                if (canGive()) {
                    content.add(add(content, "Give gold", new Runnable() {
                        @Override
                        public void run() {
                            withGold();
                            makeLayout();
                        }
                    })).colspan(3).fillX().padTop(4f);
                    content.row();
                }
            }

            Table foot = new Table();
            foot.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    close();
                }
            })).align(8).expandX();
            foot.add(modsButton(content)).padRight(4f);
            foot.add(add(content, "Your player", new Runnable() {
                @Override
                public void run() {
                    keep();
                    playerPage = true;
                    makeLayout();
                }
            })).align(16);
            content.add(foot).colspan(3).fillX().padTop(8f);
            return content;
        }

        private boolean canGive() {
            return inGame && main.connected() && !main.peers().isEmpty() && Main.playing() != null;
        }

        /** What the Give gold page shows, as one string. */
        private String goldNow() {
            Game game = Main.playing();
            StringBuilder now = new StringBuilder().append(game == null ? 0 : game.player.gold).append('/').append(giving).append('/').append(goldSaid());
            for (Peer peer : main.peers()) now.append('/').append(peer.slot()).append(peer.here()).append(peer.name());
            return now.toString();
        }

        /** The last thing the mod told the player since the page opened (how a gift went), for a few seconds. */
        private String goldSaid() {
            return saidClock < goldAge && saidClock < 6f ? said : "";
        }

        /** Give gold: how much (Less, More, up to all of it), and a button for each other player. */
        private void goldPage(Table content) {
            goldShown = goldNow();
            final Game game = Main.playing();
            final int gold = game.player.gold;
            final int amount = Math.min(giving, gold);
            content.add(note(gold == 0 ? "You have no gold." : "You have " + gold + " gold.", Color.WHITE)).colspan(3).width(210f).padTop(4f);
            content.row();
            if (gold > 0) {
                Table row = new Table();
                row.add(add(content, "Less", new Runnable() {
                    @Override
                    public void run() {
                        int less = 1;
                        for (int one : GIFTS) if (one < amount) less = one;
                        giving = less;
                        makeLayout();
                    }
                }));
                Label much = label(amount + " gold" + (amount == gold ? " (all)" : ""));
                much.setAlignment(1);
                row.add(much).expandX().fillX();
                row.add(add(content, "More", new Runnable() {
                    @Override
                    public void run() {
                        int more = gold;
                        for (int i = GIFTS.length - 1; i >= 0; i--) if (GIFTS[i] > amount && GIFTS[i] < gold) more = GIFTS[i];
                        giving = more;
                        makeLayout();
                    }
                }));
                content.add(row).colspan(3).fillX().padTop(4f).padBottom(4f);
                content.row();
                java.util.List<Peer> all = main.peers();
                int first = firstShown(all.size());
                for (final Peer peer : all.subList(first, Math.min(all.size(), first + PLAYERS_A_PART))) {
                    String who = shortName(peer.name(), 20);
                    if (peer.here()) {
                        TextButton give = add(content, "Give to " + who, new Runnable() {
                            @Override
                            public void run() {
                                Game now = Main.playing();
                                if (now != null) main.loot.giveGold(now, peer, amount);
                                makeLayout();
                            }
                        });
                        content.add(give).colspan(3).fillX().padTop(2f);
                    } else {
                        content.add(note(who + " is not on this floor yet", Color.GRAY)).colspan(3).width(210f).padTop(2f);
                    }
                    content.row();
                }
                nextPlayers(content, all.size());
            }
            content.add(note(goldSaid(), new Color(0.93f, 0.79f, 0.19f, 1f))).colspan(3).width(210f).padTop(4f);
            content.row();
            content.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    goldPage = false;
                    if (goldAlone) close();
                    else makeLayout();
                }
            })).colspan(3).align(8).padTop(4f);
        }

        /**
         * The Mods button of the main page and the room: this game's own mods, or, for a player in someone's room or
         * run, the host's against theirs.
         */
        private TextButton modsButton(Table content) {
            return add(content, "Mods", new Runnable() {
                @Override
                public void run() {
                    Session.State state = main.session.state();
                    boolean guest = state == Session.State.IN_ROOM || state == Session.State.STARTING_JOIN || state == Session.State.JOINED;
                    openMods(guest ? main.session.hostMods() : null);
                }
            });
        }

        /** What the friends page shows now, as one string: the page is drawn again when it changes. */
        private String friendsNow() {
            Steam steam = main.steam;
            StringBuilder all = new StringBuilder(steam.ready() ? "up " : "down ").append(steam.looks() == 0 ? "looking" : "looked");
            for (Steam.Hosting one : publicPage ? steam.publicHosting() : steam.friendsHosting()) {
                all.append('|').append(one.lobby).append(one.sameVersion).append(one.full).append(one.waiting).append(one.name);
            }
            return all.toString();
        }

        /** A listed run whose host has other mods: says so, with a button to the host's mods (named "Mods friend N"). */
        private Table otherMods(Table content, String who, final Steam.Hosting one, String which) {
            Table line = new Table();
            Label reason = label(who + ": needs other mods");
            reason.setColor(0.6f, 0.6f, 0.6f, 1f);
            line.add(reason).align(8).expandX();
            TextButton see = add(content, "Mods", new Runnable() {
                @Override
                public void run() {
                    try {
                        openMods(Mods.parse(one.modList));
                    } catch (java.io.IOException unreadable) {
                        Main.log("menu: the lobby's list of mods does not read: " + unreadable.getMessage());
                        say("That host's list of mods was not given: join to see it");
                    }
                }
            });
            see.setName("Mods " + which);
            line.add(see).padLeft(4f);
            return line;
        }

        /** Steam friends who are hosting a co-op run, each with a button to join them. */
        private void friendsPage(Table content) {
            final Steam steam = main.steam;
            friendsShown = friendsNow();
            if (!steam.ready()) {
                content.add(label("Steam is not running.")).colspan(3).padTop(6f);
                content.row();
                content.add(label("Start Delver from Steam to join a friend.")).colspan(3).padTop(2f);
                content.row();
            } else if (steam.looks() == 0) {
                content.add(label("Looking...")).colspan(3).padTop(6f);
                content.row();
            } else if (steam.friendsHosting().isEmpty()) {
                content.add(label("No Steam friend is hosting right now.")).colspan(3).padTop(6f);
                content.row();
                content.add(label("A host can also invite you from Steam.")).colspan(3).padTop(2f);
                content.row();
            } else {
                int listed = 0;
                for (final Steam.Hosting one : steam.friendsHosting()) {
                    if (++listed > 6) break;
                    String who = one.name == null || one.name.isEmpty() ? "A friend" : one.name.length() > 22 ? one.name.substring(0, 21) + "..." : one.name;
                    if (!one.sameVersion || one.full) {
                        Label reason = label(who + (one.full ? ": party is full" : ": another version of the mod"));
                        reason.setColor(0.6f, 0.6f, 0.6f, 1f);
                        content.add(reason).colspan(3).padTop(2f);
                    } else if (!one.modsMatch) {
                        content.add(otherMods(content, who, one, "friend " + listed)).colspan(3).fillX().padTop(2f);
                    } else {
                        TextButton join = add(content, "Join " + who, new Runnable() {
                            @Override
                            public void run() {
                                choose(new Runnable() {
                                    @Override
                                    public void run() {
                                        main.session.steamJoinRequested(one.lobby, one.owner);
                                    }
                                });
                            }
                        });
                        join.setName("Join friend " + listed);
                        content.add(join).colspan(3).fillX().padTop(2f);
                    }
                    content.row();
                }
            }
            Table foot = new Table();
            foot.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    friendsPage = false;
                    makeLayout();
                }
            })).align(8).expandX();
            if (steam.ready()) {
                foot.add(add(content, "Refresh", new Runnable() {
                    @Override
                    public void run() {
                        lookClock = 0f;
                        main.steam.look();
                    }
                })).align(16);
            }
            content.add(foot).colspan(3).fillX().padTop(8f);
        }

        /**
         * How many players the room or run takes, with how many are in it ("3 of 5 players"), and on the host's
         * page the buttons that change it ("Fewer", "More"; Session.choosePartySize). Every game in a room shows
         * the host's number.
         */
        private void sizeRow(Table content, String text, boolean host) {
            final Session session = main.session;
            Table line = new Table();
            Label said = label(text);
            said.setColor(0.7f, 0.7f, 0.7f, 1f);
            line.add(said).align(8).expandX();
            if (host && session.canChooseSize()) {
                final int size = Session.partySize();
                TextButton fewer = add(content, "Fewer", new Runnable() {
                    @Override
                    public void run() {
                        session.choosePartySize(Session.nextSize(size, false));
                        makeLayout();
                    }
                });
                fewer.setName("Fewer players");
                TextButton more = add(content, "More", new Runnable() {
                    @Override
                    public void run() {
                        session.choosePartySize(Session.nextSize(size, true));
                        makeLayout();
                    }
                });
                more.setName("More players");
                line.add(fewer).padLeft(4f);
                line.add(more).padLeft(2f);
            }
            content.add(line).colspan(3).fillX().padTop(1f).padBottom(1f);
            content.row();
        }

        /** The first of the players the page shows now, of this many; the part goes back to the first when it is past the last. */
        private int firstShown(int players) {
            if (playersPart * PLAYERS_A_PART >= players) playersPart = 0;
            return playersPart * PLAYERS_A_PART;
        }

        /** Under the players, when they are more than one part: which are shown, and a button to the next. */
        private void nextPlayers(Table content, int players) {
            if (players <= PLAYERS_A_PART) return;
            int first = firstShown(players);
            Table line = new Table();
            Label which = label((first + 1) + " to " + Math.min(players, first + PLAYERS_A_PART) + " of " + players);
            which.setColor(0.7f, 0.7f, 0.7f, 1f);
            line.add(which).align(8).expandX();
            TextButton next = add(content, "Next", new Runnable() {
                @Override
                public void run() {
                    playersPart++;
                    makeLayout();
                }
            });
            next.setName("Next players");
            line.add(next).padLeft(4f);
            content.add(line).colspan(3).fillX().padTop(2f);
            content.row();
        }

        /**
         * One player in the room: how they look, their name, a word on them, and on the host's page a Remove
         * button for a guest (named "Remove N", N counting the guests from 1 in the order shown).
         */
        private void playerRow(Table content, String figure, String name, String note, boolean lit, final int removeNumber) {
            Table line = new Table();
            TextureRegion picture = figure == null ? null : Figure.picture(figure);
            // Small: eight players (PLAYERS_A_PART), each with a Remove, fit the window in a 1280 by 720 game shrunk to about 85%.
            if (picture != null) line.add(new Image(new TextureRegionDrawable(picture))).size(16f).padRight(4f);
            else line.add().size(16f).padRight(4f);
            int longest = removeNumber > 0 ? 10 : 18;
            String shownName = name.length() > longest ? name.substring(0, longest - 2) + "..." : name;
            Label who = label(shownName);
            if (figure == null) who.setColor(0.6f, 0.6f, 0.6f, 1f);
            line.add(who).align(8).expandX();
            Label word = label(note);
            word.setColor(lit ? new Color(0.5f, 0.9f, 0.4f, 1f) : new Color(0.6f, 0.6f, 0.6f, 1f));
            line.add(word).align(16).padLeft(2f);
            if (removeNumber > 0) {
                TextButton remove = add(content, "Remove", new Runnable() {
                    @Override
                    public void run() {
                        main.session.removeGuest(removeNumber);
                    }
                });
                remove.setName("Remove " + removeNumber);
                line.add(remove).padLeft(4f);
            }
            content.add(line).colspan(3).fillX().padTop(1f);
            content.row();
        }

        /** The waiting room: everyone in it (the same rows in every game), and what each player can do there. */
        private void roomPage(Table content) {
            final Session session = main.session;
            roomShown = session.roomNow();
            boolean host = shown == Session.State.ROOM;
            java.util.List<Session.RoomRow> rows = session.roomRows();
            int guests = Math.max(0, rows.size() - 1);
            int size = session.roomSize();
            boolean full = rows.size() >= size;
            String said;
            if (host) {
                String waiting = session.notReady();
                if (guests == 0) said = Session.publicChosen() ? "Waiting for players to join" : "Waiting for friends to join";
                else if (waiting != null) said = waiting + (waiting.contains(" and ") ? " are" : " is") + " not ready yet";
                else said = "Everyone is ready";
            } else {
                said = session.myReady() ? "Waiting for " + session.roomHost() + " to start" : "Tick Ready when you are";
            }
            status = null;
            Label top = label(said);
            top.setAlignment(1);
            top.setWrap(true);
            top.setColor(0.93f, 0.79f, 0.19f, 1f);
            content.add(top).colspan(3).width(210f).padBottom(2f);
            content.row();
            Label run = label(session.roomRunText());
            run.setAlignment(1);
            run.setWrap(true);   // "The saved co-op run, below the camp" is wider than the window
            run.setColor(0.7f, 0.7f, 0.7f, 1f);
            content.add(run).colspan(3).width(210f).padBottom(2f);
            content.row();
            sizeRow(content, rows.size() + " of " + size + " players", host);
            int number = 0, first = firstShown(rows.size()), at = 0;
            for (Session.RoomRow row : rows) {
                boolean here = at >= first && at < first + PLAYERS_A_PART;
                at++;
                if (host && !row.host) number++;
                if (!here) continue;
                String note = row.host ? "host" : row.ready ? "ready" : "not ready";
                String name = row.name + (row.you && !host ? " (you)" : "");
                playerRow(content, row.figure, name, note, row.host || row.ready, host && !row.host ? number : 0);
            }
            nextPlayers(content, rows.size());
            if (!full) playerRow(content, null, size - rows.size() == 1 ? "(a free place)" : "(" + (size - rows.size()) + " free places)", "", false, 0);
            String back = host ? session.returningGuests() : session.roomReturning() ? "you" : null;
            if (back != null) {
                Label kept = label(host ? back + (back.contains(" and ") ? " have characters" : " has a character") + " in this run" : "Your character from this run is kept");
                kept.setColor(0.7f, 0.7f, 0.7f, 1f);
                kept.setWrap(true);
                kept.setAlignment(1);
                content.add(kept).colspan(3).width(210f).padTop(2f);
                content.row();
            }
            java.util.List<String> modsChanged = host ? session.runModsChanged() : null;
            if (modsChanged != null) {
                Label warn = label("This run was played with other mods");
                warn.setColor(0.93f, 0.55f, 0.19f, 1f);
                warn.setWrap(true);
                warn.setAlignment(1);
                content.add(warn).colspan(3).width(210f).padTop(2f);
                content.row();
                for (int i = 0; i < Math.min(3, modsChanged.size()); i++) {
                    String line = modsChanged.get(i);
                    if (i == 2 && modsChanged.size() > 3) line = "and " + (modsChanged.size() - 2) + " more";
                    Label one = label(line);
                    one.setColor(0.7f, 0.7f, 0.7f, 1f);
                    one.setWrap(true);
                    one.setAlignment(1);
                    content.add(one).colspan(3).width(210f);
                    content.row();
                }
            }
            if (host) {
                final CheckBox open = new CheckBox(" Public: anyone can join", UiSkin.getSkin());
                open.setChecked(Session.publicChosen());
                open.addListener(new ClickListener() {
                    @Override
                    public void clicked(InputEvent event, float x, float y) {
                        session.setPublic(open.isChecked());
                        makeLayout();
                    }
                });
                open.setName("Public");
                add(open);
                content.add(open).colspan(3).padTop(4f);
                content.row();
                if (Session.publicChosen()) {
                    Label who = label("Strangers see your Steam name");
                    who.setColor(0.6f, 0.6f, 0.6f, 1f);
                    content.add(who).colspan(3);
                    content.row();
                }
                TextButton start = add(content, "Start the run", new Runnable() {
                    @Override
                    public void run() {
                        String waiting = session.notReady();
                        if (waiting != null) {
                            say(waiting + (waiting.contains(" and ") ? " are" : " is") + " not ready yet");
                            return;
                        }
                        choose(new Runnable() {
                            @Override
                            public void run() {
                                session.startRoom();
                            }
                        });
                    }
                });
                content.add(start).colspan(3).fillX().padTop(4f).padBottom(1f);
                content.row();
                if (!full && main.steam.ready()) {
                    content.add(add(content, "Invite a Steam friend", new Runnable() {
                        @Override
                        public void run() {
                            invitePage = true;
                            invitePart = 0;
                            online = main.steam.onlineFriends();
                            makeLayout();
                        }
                    })).colspan(3).fillX().padBottom(1f);
                    content.row();
                } else if (!full) {
                    Label off = label("Steam is off: join by address");
                    off.setColor(0.6f, 0.6f, 0.6f, 1f);
                    off.setWrap(true);
                    off.setAlignment(1);
                    content.add(off).colspan(3).width(210f).padBottom(2f);
                    content.row();
                }
                content.add(add(content, "Close the room", new Runnable() {
                    @Override
                    public void run() {
                        session.closeRoom();
                    }
                })).colspan(3).fillX().padBottom(1f);
                content.row();
            } else {
                final CheckBox ready = new CheckBox(" Ready", UiSkin.getSkin());
                ready.setChecked(session.myReady());
                ready.addListener(new ClickListener() {
                    @Override
                    public void clicked(InputEvent event, float x, float y) {
                        session.setReady(ready.isChecked());
                    }
                });
                ready.setName("Ready");
                add(ready);
                content.add(ready).colspan(3).padTop(4f).padBottom(2f);
                content.row();
                content.add(add(content, "Leave the room", new Runnable() {
                    @Override
                    public void run() {
                        session.stopKey();
                    }
                })).colspan(3).fillX().padBottom(1f);
                content.row();
            }
            Table foot = new Table();
            foot.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    close();
                }
            })).align(8).expandX();
            foot.add(modsButton(content)).padRight(4f);
            foot.add(add(content, "Your player", new Runnable() {
                @Override
                public void run() {
                    keep();
                    playerPage = true;
                    makeLayout();
                }
            })).align(16);
            content.add(foot).colspan(3).fillX().padTop(6f);
        }

        /** Public runs found on Steam, each with a button to join it; a run that cannot be joined says why. */
        private void publicPage(Table content) {
            final Steam steam = main.steam;
            friendsShown = friendsNow();
            if (!steam.ready()) {
                content.add(label("Steam is not running.")).colspan(3).padTop(6f);
                content.row();
                content.add(label("Start Delver from Steam to find a game.")).colspan(3).padTop(2f);
                content.row();
            } else if (steam.looks() == 0) {
                content.add(label("Looking...")).colspan(3).padTop(6f);
                content.row();
            } else if (steam.publicHosting().isEmpty()) {
                content.add(label("No public game right now.")).colspan(3).padTop(6f);
                content.row();
                content.add(label("Host one and tick Public in your room.")).colspan(3).padTop(2f);
                content.row();
            } else {
                int listed = 0;
                for (final Steam.Hosting one : steam.publicHosting()) {
                    if (++listed > 6) break;
                    final String who = one.name.length() > 18 ? one.name.substring(0, 17) + "..." : one.name;
                    String what = one.waiting ? "waiting" : "playing";
                    if (!one.sameVersion || one.full) {
                        Label reason = label(who + (one.full ? ": full" : ": another version"));
                        reason.setColor(0.6f, 0.6f, 0.6f, 1f);
                        content.add(reason).colspan(3).padTop(2f);
                    } else if (!one.modsMatch) {
                        content.add(otherMods(content, who, one, "public " + listed)).colspan(3).fillX().padTop(2f);
                    } else {
                        TextButton join = add(content, "Join " + who + " (" + what + (one.friend ? ", friend" : "") + ")", new Runnable() {
                            @Override
                            public void run() {
                                choose(new Runnable() {
                                    @Override
                                    public void run() {
                                        main.session.publicJoinRequested(one.lobby, one.owner, who);
                                    }
                                });
                            }
                        });
                        join.setName("Join public " + listed);
                        content.add(join).colspan(3).fillX().padTop(2f);
                    }
                    content.row();
                }
                Label note = label("Strangers: their game can't run anything on yours, but they can cheat or crash it.");
                note.setColor(0.6f, 0.6f, 0.6f, 1f);
                note.setWrap(true);
                note.setAlignment(1);
                content.add(note).colspan(3).width(210f).padTop(4f);
                content.row();
            }
            Table foot = new Table();
            foot.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    publicPage = false;
                    makeLayout();
                }
            })).align(8).expandX();
            if (steam.ready()) {
                foot.add(add(content, "Refresh", new Runnable() {
                    @Override
                    public void run() {
                        lookClock = 0f;
                        main.steam.look();
                    }
                })).align(16);
            }
            content.add(foot).colspan(3).fillX().padTop(8f);
        }

        /** The host's online Steam friends, six at a time, each with a button that sends them Steam's invite. */
        private void invitePage(Table content) {
            final Steam steam = main.steam;
            if (!steam.ready()) {
                content.add(label("Steam is not running.")).colspan(3).padTop(6f);
                content.row();
            } else if (!steam.canInvite()) {
                content.add(label("The Steam lobby is not ready yet.")).colspan(3).padTop(6f);
                content.row();
            } else if (online.isEmpty()) {
                content.add(label("None of your Steam friends is online.")).colspan(3).padTop(6f);
                content.row();
            } else {
                int from = invitePart * 6;
                if (from >= online.size()) from = invitePart = 0;
                for (int i = from; i < Math.min(from + 6, online.size()); i++) {
                    final Steam.Friend friend = online.get(i);
                    final String who = friend.name.isEmpty() ? "A friend" : friend.name.length() > 20 ? friend.name.substring(0, 19) + "..." : friend.name;
                    boolean sent = invited.contains(friend.id);
                    TextButton invite = add(content, sent ? who + ": invited" : "Invite " + who, new Runnable() {
                        @Override
                        public void run() {
                            if (invited.contains(friend.id)) return;
                            if (steam.invite(friend.id)) {
                                invited.add(friend.id);
                                say("Invited " + who + ": Steam shows them a message to join");
                            } else {
                                say(Dev.on() ? "Not sent: a test game never invites anyone" : "Steam did not send the invite");
                            }
                            makeLayout();
                        }
                    });
                    invite.setName("Invite friend " + (i + 1));
                    content.add(invite).colspan(3).fillX().padTop(2f);
                    content.row();
                }
                Label note = label("Steam shows them a message with a button to join.");
                note.setColor(0.6f, 0.6f, 0.6f, 1f);
                note.setWrap(true);
                note.setAlignment(1);
                content.add(note).colspan(3).width(210f).padTop(4f);
                content.row();
            }
            Table foot = new Table();
            foot.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    invitePage = false;
                    makeLayout();
                }
            })).align(8).expandX();
            if (online.size() > 6) {
                foot.add(add(content, "More", new Runnable() {
                    @Override
                    public void run() {
                        invitePart++;
                        makeLayout();
                    }
                })).padRight(4f);
            }
            if (steam.ready()) {
                foot.add(add(content, "Refresh", new Runnable() {
                    @Override
                    public void run() {
                        online = steam.onlineFriends();
                        makeLayout();
                    }
                })).align(16);
            }
            content.add(foot).colspan(3).fillX().padTop(8f);
        }


        /** A name cut to fit a row. */
        private String shortName(String name, int longest) {
            return name.length() > longest ? name.substring(0, longest - 2).trim() + "..." : name;
        }

        /** The Mods page's first line of each mod, set a little apart from the one before. */
        private final java.util.Set<Actor> spaced = new java.util.HashSet<Actor>();

        /** The wrapped lines note() made, laid out at the window's width. */
        private final java.util.Set<Actor> notes = new java.util.HashSet<Actor>();

        private Label note(String text, Color color) {
            Label note = label(text);
            notes.add(note);
            note.setColor(color);
            note.setWrap(true);
            note.setAlignment(1);
            return note;
        }

        /**
         * The Mods page. With the host's list (modsHost): each of the host's mods against this game's, with what to
         * do, then this game's mods the host does not use. Without: this game's own mods, the ones that change the
         * game with a tick box each. Eight rows a part, with More for the next.
         */
        private void modsPage(Table content) {
            final Session session = main.session;
            final String why = session.whyNoModSwitch();
            java.util.List<Actor> rows = new java.util.ArrayList<Actor>();
            Color grey = new Color(0.6f, 0.6f, 0.6f, 1f), lit = new Color(0.5f, 0.9f, 0.4f, 1f), warn = new Color(0.93f, 0.55f, 0.19f, 1f);
            boolean allGood = true, switchable = false, workshopMissing = false;
            if (modsHost == null) {
                Label section = label("Changes the game (everyone needs it)");
                section.setColor(0.93f, 0.79f, 0.19f, 1f);
                rows.add(section);
                int listed = 0;
                java.util.Set<String> names = new java.util.HashSet<String>(), twice = new java.util.HashSet<String>();
                for (Mods.Installed mod : Mods.installed()) {
                    if (!names.add(mod.name)) twice.add(mod.name);
                }
                for (final Mods.Installed mod : Mods.installed()) {
                    if (!mod.counted()) continue;
                    listed++;
                    final CheckBox tick = new CheckBox(" " + shortName(mod.name, 28) + (mod.code ? " (code)" : ""), UiSkin.getSkin());
                    tick.left();
                    tick.setChecked(mod.on());
                    String folder = new java.io.File(mod.path).getName();
                    tick.setName(twice.contains(mod.name) ? folder : mod.name);
                    if (why != null) tick.setColor(grey);
                    tick.addListener(new ClickListener() {
                        @Override
                        public void clicked(InputEvent event, float x, float y) {
                            String whyNot = main.session.whyNoModSwitch();
                            if (whyNot != null) {
                                say(whyNot);
                                makeLayout();
                                return;
                            }
                            boolean on = tick.isChecked();
                            Mods.setOn(mod, on);
                            main.steam.modsChanged();
                            say(mod.name + (on ? " is on" : " is off") + (Mods.needsRestart(mod, on) ? ": restart Delver for it to take effect" : " from the next run"));
                            makeLayout();
                        }
                    });
                    rows.add(tick);
                    // Two of one name (a Workshop item and a copy of it in mods, or two versions): told apart by where they are.
                    if (twice.contains(mod.name)) {
                        boolean local = mod.path.replace('\\', '/').startsWith("mods/");
                        Label where = label("      " + (local ? "in the folder mods/" + shortName(folder, 24) : "from the Workshop"));
                        where.setColor(grey);
                        rows.add(where);
                    }
                }
                if (listed == 0) rows.add(note("None: your mods change only how things look and sound", grey));
                Label other = label("Only for you (art, sound)");
                other.setColor(0.93f, 0.79f, 0.19f, 1f);
                rows.add(other);
                int others = 0;
                for (Mods.Installed mod : Mods.installed()) {
                    if (mod.counted() || mod.ours) continue;
                    others++;
                    Label name = label(shortName(mod.name, 28) + (mod.on() ? "" : " (off)"));
                    name.setColor(grey);
                    rows.add(name);
                }
                if (others == 0) rows.add(note("None", grey));
            } else {
                java.util.List<Mods.Row> compared = Mods.compare(modsHost);
                int number = 0;
                for (final Mods.Row row : compared) {
                    number++;
                    if (row.kind != Mods.Kind.HAVE) allGood = false;
                    Table line = new Table();
                    String word;
                    Color color = grey;
                    TextButton action = null;
                    String help = null;
                    final long item = row.host != null ? row.host.workshopId() : 0L;
                    switch (row.kind) {
                        case HAVE:
                            word = "you have it";
                            color = lit;
                            break;
                        case SWITCHED_OFF:
                            word = "off";
                            color = warn;
                            switchable = true;
                            action = switchButton(content, row.mine, true, "Switch on " + number);
                            break;
                        case EXTRA:
                            word = "host has not";
                            color = warn;
                            switchable = true;
                            action = switchButton(content, row.mine, false, "Switch off " + number);
                            break;
                        case OTHER_VERSION:
                            word = "other version";
                            color = warn;
                            help = item > 0L ? "Workshop item " + item + ". Restart Delver from Steam to update it, or ask the host to update theirs"
                                    : "Ask the host for their copy of " + row.name();
                            break;
                        default:
                            word = "missing";
                            color = warn;
                            help = item > 0L ? "Workshop item " + item : "Ask the host for " + row.name() + ": it is not on the Workshop";
                            break;
                    }
                    if ((row.kind == Mods.Kind.MISSING || row.kind == Mods.Kind.OTHER_VERSION) && item > 0L) {
                        // Never subscribed to from here: the id came from another game and could name anything. The
                        // page shows Steam's own title, and the player decides there.
                        workshopMissing = true;
                        action = button("Open page", new Runnable() {
                            @Override
                            public void run() {
                                if (main.steam.openWorkshopPage(item)) {
                                    say("Look at the page Steam opened: subscribe there if it is what you expect, then restart Delver");
                                } else if (Dev.on()) {
                                    say("Not done: a test game opens no pages");
                                } else {
                                    say("Open Workshop item " + item + " in Steam");
                                }
                                makeLayout();
                            }
                        });
                        action.setName("Open page " + number);
                    }
                    // The name and what it is on one line (a long name wraps rather than being cut), then what to
                    // do: the help and the button on the line below.
                    Label name = label(row.name());
                    name.setWrap(true);
                    line.add(name).width(150f).align(8).expandX();
                    Label said = label(word);
                    said.setColor(color);
                    line.add(said).align(18).padLeft(3f);
                    rows.add(line);
                    spaced.add(line);
                    if (action != null || help != null) {
                        Table todo = new Table();
                        if (help != null) {
                            Label told = label(help);
                            told.setWrap(true);
                            told.setColor(grey);
                            todo.add(told).width(action != null ? 165f : 225f).align(8).padLeft(8f).expandX();
                        } else {
                            todo.add().expandX();
                        }
                        if (action != null) todo.add(action).align(18).padLeft(4f);
                        rows.add(todo);
                    }
                }
                if (compared.isEmpty()) rows.add(note("Neither of you has mods that change the game", grey));
            }
            int perPart = 8;
            int parts = Math.max(1, (rows.size() + perPart - 1) / perPart);
            if (modsPart >= parts) modsPart = 0;
            if (modsHost != null) {
                Label top = note(allGood ? "Your mods match the host's" : "Make yours match, then join again", allGood ? lit : new Color(0.93f, 0.79f, 0.19f, 1f));
                content.add(top).colspan(3).width(210f).padBottom(2f);
                content.row();
            }
            for (int i = modsPart * perPart; i < Math.min(rows.size(), (modsPart + 1) * perPart); i++) {
                Actor row = rows.get(i);
                if (notes.contains(row)) content.add(row).colspan(3).width(210f).padTop(1f);
                else content.add(row).colspan(3).fillX().align(8).padTop(spaced.contains(row) && i > modsPart * perPart ? 5f : 1f);
                content.row();
                press(row);
            }
            String restart = Mods.restartText();
            if (restart != null) {
                content.add(note(restart + ". Close Delver and start it again from Steam", warn)).colspan(3).width(210f).padTop(4f);
                content.row();
            }
            if (workshopMissing) {
                content.add(note("Workshop mods can run code on your PC: get only mods you trust.", warn)).colspan(3).width(210f).padTop(4f);
                content.row();
            }
            if (why != null && (modsHost == null || switchable)) {
                content.add(note(why, grey)).colspan(3).width(210f).padTop(2f);
                content.row();
            }
            Table foot = new Table();
            foot.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    modsPage = false;
                    modsHost = null;
                    makeLayout();
                }
            })).align(8).expandX();
            if (parts > 1) {
                foot.add(add(content, "More (" + (modsPart + 1) + "/" + parts + ")", new Runnable() {
                    @Override
                    public void run() {
                        modsPart++;
                        makeLayout();
                    }
                })).align(16);
            }
            content.add(foot).colspan(3).fillX().padTop(6f);
        }

        /** Switch on or Switch off for one of this game's mods, from the host's list. */
        private TextButton switchButton(Table content, final Mods.Installed mod, final boolean on, String name) {
            TextButton made = button(on ? "Switch on" : "Switch off", new Runnable() {
                @Override
                public void run() {
                    String whyNot = main.session.whyNoModSwitch();
                    if (whyNot != null) {
                        say(whyNot);
                        return;
                    }
                    Mods.setOn(mod, on);
                    say(mod.name + (on ? " is on" : " is off") + (Mods.needsRestart(mod, on) ? ": restart Delver for it to take effect" : ""));
                    makeLayout();
                }
            });
            made.setName(name);
            return made;
        }

        /** What a shown row of the Mods page has to press: in the tests' list and the gamepad's order. */
        private void press(Actor row) {
            if (row instanceof CheckBox) {
                add((CheckBox) row);
            } else if (row instanceof TextButton) {
                if (!pressable.contains(row, true)) pressable.add(row);
                buttonOrder.add(row);
            } else if (row instanceof Table) {
                for (Actor child : ((Table) row).getChildren()) press(child);
            }
        }

        /** The player's own choices: what they are called, how they look to the other players, names over heads. */
        private void playerPage(Table content) {
            content.add(label("Name")).align(8).padRight(6f).padTop(6f);
            if (Identity.fromSteam()) {
                content.add(label(Identity.name())).colspan(2).align(8).expandX().padTop(6f);
            } else {
                name = new TextField(Identity.name(), fieldStyle());
                name.setMaxLength(32);
                add(name, "Name");
                content.add(name).colspan(2).fillX().expandX().height(16f).padTop(6f);
            }
            content.row();
            options(content);
            content.add(add(content, "Back", new Runnable() {
                @Override
                public void run() {
                    keep();
                    playerPage = false;
                    makeLayout();
                }
            })).colspan(3).align(8).padTop(8f);
        }

        /** How this player looks to the others, and names over heads. */
        private void options(Table content) {
            final String mine = Main.myFigure();
            content.add(label("Figure")).align(8).padRight(6f).padTop(4f);
            Table chooser = new Table();
            TextButton before = add(content, "Prev", new Runnable() {
                @Override
                public void run() {
                    figure(Figure.previous(mine));
                }
            });
            before.setName("Previous figure");
            TextButton after = add(content, "Next", new Runnable() {
                @Override
                public void run() {
                    figure(Figure.next(mine));
                }
            });
            after.setName("Next figure");
            chooser.add(before);
            TextureRegion picture = Figure.picture(mine);
            if (picture != null) chooser.add(new Image(new TextureRegionDrawable(picture))).size(28f).padLeft(4f);
            chooser.add(label(Figure.label(mine))).expandX().align(8).padLeft(4f).padRight(4f);
            chooser.add(after);
            content.add(chooser).colspan(2).fillX().padTop(4f);
            content.row();
            final CheckBox tags = new CheckBox(" Names over heads", UiSkin.getSkin());
            tags.setChecked(Settings.on(Settings.NAME_TAGS, true));
            tags.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    Settings.set(Settings.NAME_TAGS, tags.isChecked());
                    Main.log("menu: name tags " + (tags.isChecked() ? "on" : "off"));
                }
            });
            tags.setName("Names over heads");
            add(tags);
            content.add(tags).colspan(3).align(8).padTop(4f);
            content.row();
            final CheckBox connection = new CheckBox(" Show ping while playing", UiSkin.getSkin());
            connection.setChecked(Readout.on());
            connection.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    Settings.set(Settings.READOUT, connection.isChecked());
                    Main.log("menu: ping and speed on the screen " + (connection.isChecked() ? "on" : "off"));
                }
            });
            connection.setName("Show ping");
            add(connection);
            content.add(connection).colspan(3).align(8).padTop(2f);
            content.row();
            final CheckBox quick = new CheckBox(QuickMessages.menuLabel(), UiSkin.getSkin());
            quick.setChecked(QuickMessages.on());
            quick.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    Settings.set(Settings.QUICK, quick.isChecked());
                    Main.log("menu: quick messages " + (quick.isChecked() ? "on" : "off"));
                }
            });
            quick.setName("Quick messages");
            add(quick);
            content.add(quick).colspan(3).align(8).padTop(2f);
            content.row();
        }

        private void figure(String chosen) {
            keep();
            main.chooseFigure(chosen);
            makeLayout();
        }
    }
}
