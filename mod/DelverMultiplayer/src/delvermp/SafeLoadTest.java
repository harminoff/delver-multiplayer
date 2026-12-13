package delvermp;

import com.esotericsoftware.kryo.io.Output;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Sword;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.serializers.KryoSerializer;

/**
 * Checks SafeLoad's gate inside a test game (option gatecheck): once a game is being played, it reads with the
 * same code that reads what the other game sends, and logs each answer:
 *
 *   - an item (a sword) written as the mod writes entities: read back;
 *   - a harmless class that is not on the gate's list (java.util.Date) written the same way: refused;
 *   - this player's own character as the mod sends it: read back;
 *   - the same character with one of its items said to be a java.util.Date: refused.
 *
 * Nothing here is sent anywhere, and nothing made is put in a level.
 */
final class SafeLoadTest {
    private static boolean done;

    private SafeLoadTest() {
    }

    static void frame() {
        if (done || !Dev.has("gatecheck")) return;
        Game game = Main.playing();
        if (game == null || game.player == null) return;
        done = true;
        int passed = 0, failed = 0;

        Sword sword = new Sword();
        byte[] swordBytes = EntityBytes.write(sword);
        Entity back = swordBytes == null ? null : EntityBytes.read(swordBytes);
        if (back instanceof Sword) passed++; else failed++;
        Main.log("gate check: a sword written and read back: " + (back instanceof Sword ? "read" : "NOT read"));

        byte[] dateBytes;
        synchronized (KryoSerializer.class) {
            try {
                Output out = new Output(256, 4096);
                SafeLoad.kryo().writeClassAndObject(out, new java.util.Date(0L));
                dateBytes = out.toBytes();
            } catch (Throwable problem) {
                dateBytes = null;
                Main.log("gate check: could not write a date: " + problem);
            }
        }
        Entity date = dateBytes == null ? null : EntityBytes.read(dateBytes);
        boolean dateRefused = dateBytes != null && date == null && "java.util.Date".equals(SafeLoad.lastRefused());
        if (dateRefused) passed++; else failed++;
        Main.log("gate check: a java.util.Date as an entity: " + (dateRefused ? "refused" : "NOT refused"));

        Player player = game.player;
        byte[] mine = Characters.write(player, false);
        Player read = mine == null ? null : Characters.read(mine);
        if (read != null) passed++; else failed++;
        Main.log("gate check: this player's character: " + (read != null ? "read" : "NOT read"));

        String json = mine == null ? "" : new String(mine, Characters.UTF8);
        String tampered = json.replaceFirst("\"class\"\\s*:\\s*\"[^\"]*\"", "\"class\": \"java.util.Date\"");
        if (tampered.equals(json)) tampered = null;
        Player bad = tampered == null ? null : Characters.read(tampered.getBytes(Characters.UTF8));
        boolean badRefused = tampered != null && bad == null;
        if (badRefused) passed++; else failed++;
        Main.log("gate check: the character with an item said to be a java.util.Date: " + (tampered == null ? "could not be made" : badRefused ? "refused" : "NOT refused"));

        Main.log("gate check: " + passed + " passed, " + failed + " failed");
    }
}
