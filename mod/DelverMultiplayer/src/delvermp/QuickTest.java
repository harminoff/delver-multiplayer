package delvermp;

import com.badlogic.gdx.Input;
import com.interrupt.dungeoneer.game.Game;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Test-only behaviour for quick messages (QuickMessages), used with Dev's options (DELVERMP_TEST). Every key is
 * pressed as a player's key is: through the game's own input, after this mod's frame (Use.keyAsAKey), so a key
 * the mod failed to catch there would never be seen. Times are seconds after this game was first in the shared
 * level with another player (the hint line appears then). Its own options:
 *
 *   say=T:N[+T:N...]  at T, press the quick key; a second later the number key N, 0 for Give gold (the list shows meanwhile)
 *   sayburst=T:N:K    at T, K presses of the quick key and N, one pair a frame (the limit lets three through)
 *   sayhold=T:N:S     at T, the quick key pressed, then the number key N put down every frame for S seconds
 *                     without coming up, as a key held with the keyboard's repeat, then up (one message)
 *   saybad=T          at T, send what no game should: a joiner, SAY with 0, 10 and 255 and an empty SAY; the host,
 *                     SAID with the numbers 0 and 200, from slot 250 (nobody), and cut short. Each is dropped
 *                     and logged by the receiving game, with nothing shown and no exception
 *   sayflood=T:N      at T, N messages "Over here" sent straight to the wire, past this game's own limit, as a
 *                     changed game could: the host (and each receiver) takes four and drops the rest
 *   barkey=T:N        at T, the number key N with no list open: the game takes it for its hotbar as usual (the
 *                     log says the hotbar before and a second after; say= logs the same, where nothing changes)
 *   quick=on|off      the quick messages setting (Settings.QUICK), set at start and kept
 *   sayshots=DIR      pictures: DIR/list-ROLE-N.png when the list has been open half a second, and
 *                     DIR/said-ROLE-N.png 0.7 seconds after another player's message is shown (ROLE is host or
 *                     the slot, join1, join2...); eight of each at most
 *
 * And while testing, the log says each message shown, and each time the list opens or closes.
 */
final class QuickTest {
    private final QuickMessages quick;
    private final List<float[]> says = new ArrayList<float[]>();
    private float[] burst, hold;
    private float badAt = -1f;
    private float[] flood, barKey;
    private float barKeyAfter = -1f;
    private int barKeyNumber;
    private final String shots = Dev.value("sayshots");
    private float start = -1f;
    private float listShotAt = -1f, saidShotAt = -1f;
    private int listShots, saidShots, burstLeft;
    private float holdUntil = -1f;
    private int holdKey;
    private boolean wasOpen;

    QuickTest(QuickMessages quick) {
        this.quick = quick;
        String say = Dev.value("say");
        if (say != null) {
            for (String one : say.split("\\+")) {
                String[] parts = one.split(":");
                if (parts.length == 2) says.add(new float[] {Float.parseFloat(parts[0]), Float.parseFloat(parts[1]), 0f});
            }
        }
        burst = numbers(Dev.value("sayburst"), 3);
        hold = numbers(Dev.value("sayhold"), 3);
        flood = numbers(Dev.value("sayflood"), 2);
        barKey = numbers(Dev.value("barkey"), 2);
        if (Dev.value("saybad") != null) badAt = Float.parseFloat(Dev.value("saybad"));
        if (shots != null) new File(shots).mkdirs();
        if (Dev.value("quick") != null) {
            Settings.set(Settings.QUICK, !Dev.value("quick").equalsIgnoreCase("off"));
            Main.log("test: quick messages " + (QuickMessages.on() ? "on" : "off") + " (" + Settings.fileName() + ")");
        }
    }

    private static float[] numbers(String value, int count) {
        if (value == null) return null;
        String[] parts = value.split(":");
        if (parts.length != count) return null;
        float[] out = new float[count];
        for (int i = 0; i < count; i++) out[i] = Float.parseFloat(parts[i]);
        return out;
    }

    void frame(Game game, boolean together, float now) {
        if (start < 0f) {
            if (!together) return;
            start = now;
            Main.log("test: quick messages clock starts (quick key " + QuickMessages.keyName() + ")");
        }
        float clock = now - start;
        for (float[] one : says) {
            if (one[2] == 0f && clock > one[0]) {
                one[2] = 1f;
                Main.log("test: pressing " + QuickMessages.keyName() + " (the quick key)");
                press(QuickMessages.key());
            } else if (one[2] == 1f && clock > one[0] + 1f) {
                one[2] = 2f;
                Main.log("test: pressing " + (int) one[1] + " (the list is " + (quick.listOpen() ? "open" : "closed") + "); " + hotbar(game, (int) one[1]));
                press(Input.Keys.NUM_0 + (int) one[1]);
            } else if (one[2] == 2f && clock > one[0] + 2f) {
                one[2] = 3f;
                Main.log("test: a second after pressing " + (int) one[1] + ": " + hotbar(game, (int) one[1]));
            }
        }
        if (barKey != null && clock > barKey[0]) {
            Main.log("test: pressing " + (int) barKey[1] + " with no list open; " + hotbar(game, (int) barKey[1]));
            press(Input.Keys.NUM_0 + (int) barKey[1]);
            barKeyAfter = clock + 1f;
            barKeyNumber = (int) barKey[1];
            barKey = null;
        }
        if (barKeyAfter >= 0f && clock > barKeyAfter) {
            barKeyAfter = -1f;
            Main.log("test: a second after pressing " + barKeyNumber + " with no list open: " + hotbar(game, barKeyNumber));
        }
        if (burst != null && clock > burst[0]) {
            burstLeft = (int) burst[2];
            Main.log("test: a burst of " + burstLeft + " quick messages " + (int) burst[1]);
            burst[0] = Float.MAX_VALUE;
        }
        if (burstLeft > 0) {
            burstLeft--;
            press(QuickMessages.key());
            press(Input.Keys.NUM_0 + (int) burst[1]);
        }
        if (hold != null && clock > hold[0]) {
            Main.log("test: holding " + (int) hold[1] + " down for " + hold[2] + " seconds after the quick key");
            press(QuickMessages.key());
            holdKey = Input.Keys.NUM_0 + (int) hold[1];
            holdUntil = clock + hold[2];
            hold = null;
        }
        if (holdUntil >= 0f) {
            if (clock < holdUntil) {
                Use.keyAsAKey(holdKey, true);
            } else {
                Use.keyAsAKey(holdKey, false);
                holdUntil = -1f;
                Main.log("test: let go of the held key");
            }
        }
        if (badAt >= 0f && clock > badAt) {
            badAt = -1f;
            sendBad();
        }
        if (flood != null && clock > flood[0]) {
            int count = (int) flood[1];
            flood = null;
            for (int i = 0; i < count; i++) {
                if (quick.main.hosting()) quick.main.send(Link.SAID, new byte[] {0, 2});
                else quick.main.send(Link.SAY, new byte[] {2});
            }
            Main.log("test: sent " + count + " quick messages 2 at once, past this game's own limit");
        }
        // Pictures.
        boolean open = quick.listOpen();
        if (open && !wasOpen) listShotAt = clock + 0.5f;
        wasOpen = open;
        if (shots != null && listShotAt >= 0f && clock > listShotAt && listShots < 8) {
            listShotAt = -1f;
            picture("list", ++listShots);
        }
        if (shots != null && saidShotAt >= 0f && now > saidShotAt && saidShots < 8) {
            saidShotAt = -1f;
            picture("said", ++saidShots);
        }
    }

    /** A message from another player was shown: a picture of it shortly. */
    void shown(Peer sender, int number) {
        if (shots != null && saidShotAt < 0f) saidShotAt = quick.now() + 0.7f;
    }

    /** What the hotbar says now: the slot selected, and what the slot of this number holds (and how many). */
    private static String hotbar(Game game, int number) {
        com.interrupt.dungeoneer.entities.Player player = game.player;
        if (player == null) return "no player";
        Object item = number >= 1 && number - 1 < player.inventory.size ? player.inventory.get(number - 1) : null;
        String held = item == null ? "nothing" : ((com.interrupt.dungeoneer.entities.Item) item).name;
        if (item instanceof com.interrupt.dungeoneer.entities.items.Food || item instanceof com.interrupt.dungeoneer.entities.items.Potion) held += " (used if the key reached the game)";
        return "hotbar slot selected " + player.selectedBarItem + ", slot " + number + " holds " + held;
    }

    private static void press(int key) {
        Use.keyAsAKey(key, true);
        Use.keyAsAKey(key, false);
    }

    private void picture(String what, int n) {
        Main main = quick.main;
        String role = main.hosting() ? "host" : "join" + main.mySlot();
        String file = shots + "/" + what + "-" + role + "-" + n + ".png";
        Dev.picture(file);
        Main.log("test: picture " + file);
    }

    private void sendBad() {
        Main main = quick.main;
        if (main.hosting()) {
            main.send(Link.SAID, new byte[] {0, 0});
            main.send(Link.SAID, new byte[] {0, (byte) 200});
            main.send(Link.SAID, new byte[] {(byte) 250, 1});
            main.send(Link.SAID, new byte[] {0});
            Main.log("test: sent SAID with 0 and 200, from slot 250, and cut short");
        } else {
            main.send(Link.SAY, new byte[] {0});
            main.send(Link.SAY, new byte[] {10});
            main.send(Link.SAY, new byte[] {(byte) 255});
            main.send(Link.SAY, new byte[0]);
            Main.log("test: sent SAY with 0, 10 and 255, and empty");
        }
    }
}
