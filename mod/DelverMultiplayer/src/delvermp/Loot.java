package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.IntSet;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.entities.Bomb;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.FusedBomb;
import com.interrupt.dungeoneer.entities.items.Gold;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.dungeoneer.entities.items.Key;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.managers.StringManager;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * One set of items for every game: the items lying in the shared level are the host's, and each joiner's
 * game shows them. Whoever picks one up first has it; an item any player puts down lies in the shared
 * level; gold is the finder's, and a player can give some of theirs to another.
 *
 * Host: every item lying in the level gets a number all games know it by (Ids, with a manifest of its
 * own, as Mirror does for monsters). An item that appears later (a monster's drops, what a crate gives,
 * what the host's player drops or throws) gets the next number and is sent whole (EntityBytes); one that
 * goes (picked up, smashed) is taken away in the joiners' games. Where each lies is sent twenty times a
 * second, only those that moved, and the full list once a second. A player who joins while the host is in
 * the level gets the level alone (levelSentTo) and a manifest of the numbers as they are now, alone; the
 * others are not disturbed. What one joiner's game could not find, or asks for, goes to that joiner alone.
 *
 * Many players: the host answers each pickup in the order the asks arrive, so of any number of players
 * reaching for one item exactly one gets it (the host's own player too: its game takes an item only while
 * it still lies there, and an item given to a joiner has left the host's level in the same moment). The one
 * who asked gets GIVE or REFUSE (with who got there first); everyone else is told it is gone. An item a
 * joiner drops is PLACED (or RETURNED) to that joiner and sent whole to everyone else. A joiner's game says
 * GOT once it has an item it was given; if a player leaves with a GIVE not yet acknowledged, the host looks
 * at the character it keeps for them (Session, CoopSave): an item that is not in it never reached them, and
 * goes back into the level where it lay (gold, keys and stacked things, which leave no trace of their own in
 * a character, are not put back). A joiner's game takes loot messages only from the host.
 *
 * Joiner: its copies of the host's items never run themselves (Entity.skipTick, as Mirror's monsters): they
 * lie where the host says. Anything lying that this game made by itself (its own copy of a crate breaking,
 * say) is taken away at once. A pickup goes through the host: a Use press on an item is taken out of the
 * game's input (Use), and so is a click on one with the cursor free (the game's drag-from-the-world); the
 * host answers GIVE, with the item as it has it, which this game then picks up the game's own way (Item's
 * pickup, so stacks, keys, gold, sounds and the pickup animation are the game's), or REFUSE when the host's
 * player got it first. Items set to be picked up by walking into them (Item.isPickup) are asked for when
 * the player touches them. Anything that still takes one of the host's items in this game without asking
 * (a path not caught above) is noticed the next frame and asked for after the fact; a refusal takes it
 * back out of the inventory.
 *
 * An item the joiner drops, tosses, throws or drags out of the inventory falls in this game as the game
 * makes it fall; once it lies still (or after two seconds) it is sent to the host, which puts it in its
 * level and numbers it (PLACED); this game's copy then lies where the host has it. An item the host cannot
 * take (the party has changed level meanwhile) is sent back and goes into the inventory again.
 *
 * Gold: whoever picks it up has all of it (until 0.5.2 the host split each find evenly). GIVE still says how
 * much of it is the joiner's, which is now the whole find, so an older joiner's game does the same.
 *
 * Giving gold (giveGold, from the Multiplayer window's Give gold page): the gold leaves the giver at once. A
 * joiner sends PAY to the host (a token of its own, the slot it is for, how much); the host adds it to its own
 * player or sends it on as GOLD, and answers PAY with whether it was done; if not, the giver has it back. An
 * older host knows no PAY and never answers: the gold comes back after PAY_TIMEOUT. An older joiner who is given
 * gold takes GOLD as a find it has all of, so it has the gold, only with other words.
 */
final class Loot extends Feature {
    /** What is shared: items lying in a level, except an arrow in flight or a lit bomb (those are attacks). */
    static final Ids.Kind KIND = new Ids.Kind() {
        @Override
        public boolean is(Entity entity) {
            return lying(entity);
        }
    };

    /** Joiner: whether the host's game says where this item is (so Custom Game moves it nowhere itself). */
    boolean hosts(Entity entity) {
        return ids.of(entity) != 0 || awaitingManifest && lying(entity);
    }

    static boolean lying(Entity entity) {
        if (!(entity instanceof Item) || !entity.persists || !entity.isActive) return false;
        if (entity instanceof Missile && Math.abs(entity.xa) + Math.abs(entity.ya) + Math.abs(entity.za) > 0.002f) return false;
        return !(entity instanceof FusedBomb && ((FusedBomb) entity).isLit);
    }

    private static final float SEND_EVERY = 0.05f, ALL_EVERY = 1f;
    /** How long the joiner waits for an answer to a pickup before it may ask again. */
    private static final float ASK_TIMEOUT = 5f;
    /** The game's own reach for using an item (Item.use). */
    private static final float USE_REACH = 1.1f;
    /** A dropped item is sent once it has lain still this long, or once it has been falling this long. */
    private static final float STILL_FOR = 0.1f, FALLING_FOR = 2f;
    private static final byte ALL = 1;
    /** One entry of a state message: number, x, y, z, roll. */
    private static final int ENTRY = 4 + 16;

    /** How a pickup was asked for. LATE: this game had already taken it (a path not caught beforehand). */
    static final byte BY_USE = 0, BY_CLICK = 1, BY_TOUCH = 2, LATE = 3;
    /** Why the host refused. */
    static final byte GONE = 0, OLD_LEVEL = 1, MOVING = 2, UNREADABLE = 3;

    /**
     * GOT, joiner to host (protocol 5): this game has the item the host gave it (level, number). Not passed on.
     * Kept here beside the other loot types' use; it belongs with them in Link (LOOT_GOT, in the loot range).
     */
    static final byte LOOT_GOT = Link.LOOT_GOT;

    final Ids ids = new Ids();
    private Level level;
    private int epoch;

    // Host
    private int levelsShared;
    /** The highest number the manifest gave out; anything after it appeared later. */
    int manifestTop;
    private float sendClock, allClock;
    private final IntMap<float[]> sent = new IntMap<float[]>();
    private final IntSet present = new IntSet();
    /** Who took each item that went in this level (by number): a slot, the host's 0. For a refusal's message. */
    private final IntMap<Integer> takenBy = new IntMap<Integer>();
    /** Items given to each joiner that their game has not yet said it has (GOT). */
    private final Map<Peer, Array<Promise>> promised = new HashMap<Peer, Array<Promise>>();

    /** An item the host gave a joiner, kept until their game says it has it (see the class comment). */
    private static final class Promise {
        final int epoch, number, tag;
        final Item item;
        final float x, y, z;

        Promise(int epoch, int number, int tag, Item item) {
            this.epoch = epoch;
            this.number = number;
            this.tag = tag;
            this.item = item;
            x = item.x;
            y = item.y;
            z = item.z;
        }
    }

    // Joiner
    private boolean awaitingManifest, ready;
    /** Where the host last said each numbered item lies: x, y, z, roll, and 1 once this game has put it there. */
    private final IntMap<float[]> target = new IntMap<float[]>();
    private final IntSet asked = new IntSet();
    /** Pickups waiting for the host's answer, by level and number (see key). */
    private final Map<Long, Asked> requested = new HashMap<Long, Asked>();
    /** Items this player put down, waiting for the host to take them into its level. */
    private final Map<Entity, Dropped> dropped = new IdentityHashMap<Entity, Dropped>();
    private final IntMap<Dropped> droppedByToken = new IntMap<Dropped>();
    /** Items to put down again once this game is back in the shared level (no room in the pack). */
    private final Array<Item> toPutDown = new Array<Item>();
    private int tokens;
    /** What this player had in hand, pack, equipment or cursor at the last frame; a new lying item that was is a drop. */
    private Set<Entity> ownedBefore = identitySet(), ownedNow = identitySet();
    private int goldBefore, keysBefore;
    private final Array<Entity> scratch = new Array<Entity>();
    /** The host's items that are picked up by walking into them; their own flag is off while this game shows them. */
    private final Set<Entity> byTouch = identitySet();

    /** For the logs and the test: what happened over the run. */
    int given, refused, takenByHost, dropsSent, dropsPlaced, strays, putBack;

    private static Method pickup, pickEntity;

    private final LootTest test = LootTest.ON ? new LootTest(this) : null;

    private static final class Asked {
        final int number;
        final byte how;
        final Entity entity;
        float age;
        /** LATE only: the gold this game added, or 1 for a key, when it took it. */
        int amount;

        Asked(int number, byte how, Entity entity) {
            this.number = number;
            this.how = how;
            this.entity = entity;
        }
    }

    private static final class Dropped {
        final Item item;
        final int token;
        float age, still;
        boolean sent;

        Dropped(Item item, int token) {
            this.item = item;
            this.token = token;
        }
    }

    private void restoreTouch() {
        for (Entity entity : byTouch) ((Item) entity).isPickup = true;
        byTouch.clear();
    }

    private static Set<Entity> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>());
    }

    private static long key(int epoch, int number) {
        return ((long) epoch << 32) | (number & 0xffffffffL);
    }

    @Override
    void levelShared(Game game) {
        level = game.level;
        sent.clear();
        target.clear();
        asked.clear();
        restoreTouch();
        sendClock = 0f;
        allClock = ALL_EVERY;
        if (main.hosting()) {
            main.send(Link.LOOT_MANIFEST, numberLevel(game));
        } else {
            ids.clear();
            epoch = 0;
            ready = false;
            awaitingManifest = true;
            // Drops not yet sent fell in the level just left: they go back into the pack.
            for (Iterator<Map.Entry<Entity, Dropped>> it = dropped.entrySet().iterator(); it.hasNext(); ) {
                Dropped drop = it.next().getValue();
                if (drop.sent) continue;
                it.remove();
                droppedByToken.remove(drop.token);
                giveBack(game, drop.item, "it had not reached the host when the level changed");
            }
            // Pickups asked for in the level just left are answered by the host all the same (GIVE or REFUSE).
            ownedBefore.clear();
        }
        if (test != null) test.levelShared(game);
    }

    /** Host: a new level for the party: numbers its items from 1 and gives the manifest to send. */
    private byte[] numberLevel(Game game) {
        epoch = ++levelsShared;
        byte[] manifest = ids.numberAndDescribe(level, KIND, epoch);
        manifestTop = ids.size();
        takenBy.clear();
        for (Map.Entry<Peer, Array<Promise>> entry : promised.entrySet()) {
            if (entry.getValue().size > 0) {
                Main.log("loot: " + entry.getValue().size + " item(s) given to " + entry.getKey() + " in the level left were not acknowledged; they stay theirs");
            }
        }
        promised.clear();
        Main.log("loot: level " + epoch + " (" + level.levelName + ") has " + ids.size() + " item(s) lying, numbered 1 to " + ids.size()
                + count(level));
        return manifest;
    }

    /**
     * Host: the level went to this player alone (they joined, or came back, while the party is in it). They get
     * the numbers as they are now, alone; the other joiners keep theirs. Items lying here not numbered yet are
     * not in it: this player's game takes its copies away, and the next frame numbers them and sends them whole
     * to everyone.
     */
    @Override
    void levelSentTo(Game game, Peer peer) {
        if (!main.hosting()) return;
        if (level != game.level) {
            // Nobody had this level from Loot's side (everyone else had gone): a fresh start, for them alone.
            level = game.level;
            sent.clear();
            sendClock = 0f;
            allClock = ALL_EVERY;
            main.sendTo(peer, Link.LOOT_MANIFEST, numberLevel(game));
            Main.log("loot: the level went to " + peer + " alone, with nobody else in it: numbered afresh");
        } else {
            main.sendTo(peer, Link.LOOT_MANIFEST, describeNumbered());
            Main.log("loot: the level went to " + peer + " alone: sent them the " + ids.size() + " item number(s) of level " + epoch + " as they are now"
                    + count(level));
        }
        if (test != null) test.levelSentTo(game, peer);
    }

    /**
     * The manifest of the items numbered now, in the order the level packs them (Ids' format: level, count, then
     * each one's number, list, class and place), for a player who has just been sent this level.
     */
    private byte[] describeNumbered() {
        Array<Entity> chosen = new Array<Entity>();
        IntArray tags = new IntArray();
        Array<byte[]> names = new Array<byte[]>();
        int size = 8;
        Array<Entity>[] lists = Ids.lists(level);
        for (int tag = 0; tag < lists.length; tag++) {
            if (lists[tag] == null) continue;
            for (Entity entity : lists[tag]) {
                if (!entity.persists || !entity.isActive || ids.of(entity) == 0) continue;
                byte[] name = entity.getClass().getName().getBytes(Characters.UTF8);
                chosen.add(entity);
                tags.add(tag);
                names.add(name);
                size += 4 + 1 + 2 + name.length + 12;
            }
        }
        ByteBuffer out = ByteBuffer.allocate(size);
        out.putInt(epoch).putInt(chosen.size);
        for (int i = 0; i < chosen.size; i++) {
            Entity entity = chosen.get(i);
            out.putInt(ids.of(entity)).put((byte) tags.get(i));
            out.putShort((short) names.get(i).length).put(names.get(i));
            out.putFloat(entity.x).putFloat(entity.y).putFloat(entity.z);
        }
        return out.array();
    }

    /** A player went, the session going on: on the host, what was given to them and never reached them comes back. */
    @Override
    void left(Peer peer) {
        Array<Promise> owed = promised.remove(peer);
        if (!main.hosting() || owed == null || owed.size == 0) return;
        Player kept = null;
        try {
            kept = peer.id == null ? null : Characters.read(CoopSave.character(peer.id));
        } catch (RuntimeException unreadable) {
            Main.log("loot: the character kept for " + peer + " could not be read: " + unreadable);
        }
        for (Promise promise : owed) putBack(peer, promise, kept);
    }

    /** One item given to a player who left before their game said it had it. */
    private void putBack(Peer peer, Promise promise, Player kept) {
        Item item = promise.item;
        String what = name(item) + " " + promise.number + " (given to " + peer + ")";
        if (item instanceof Gold || item instanceof Key || item instanceof Missile || item instanceof ItemStack) {
            Main.log("loot: " + what + " was not acknowledged; gold, keys and stacked things leave no trace in a character, so it is not put back");
            return;
        }
        int had = kept == null ? 0 : holding(kept, item);
        if (had > 0) {
            Main.log("loot: " + what + " was not acknowledged, but the character kept for them holds it; it stays theirs");
            return;
        }
        Game game = Main.playing();
        if (game == null || promise.epoch != epoch || level == null || game.level != level) {
            Main.log("loot: " + what + " never reached them, but it was in a level the party has left; it stays lost");
            return;
        }
        item.x = promise.x;
        item.y = promise.y;
        item.z = promise.z;
        item.xa = 0f;
        item.ya = 0f;
        item.za = 0f;
        item.isActive = true;
        EntityBytes.place(level, item, promise.tag < 0 || promise.tag > 2 ? 0 : promise.tag);
        int number = ids.assign(item);
        remember(number, item);
        takenBy.remove(promise.number);
        putBack++;
        spawn(number, item, promise.tag, "put back: it never reached " + peer, null, null);
        Main.log("loot: " + what + " never reached them" + (kept == null ? " (no character kept for them)" : " (not in the character kept for them)")
                + "; it lies here again as " + number + " at " + round(item.x) + ", " + round(item.y));
    }

    /** How many items of this one's class and name a character holds (pack and equipment). */
    private static int holding(Player player, Item item) {
        int count = 0;
        for (int i = 0; i < player.inventory.size; i++) {
            if (same(player.inventory.get(i), item)) count++;
        }
        for (Item worn : player.equippedItems.values()) {
            if (same(worn, item)) count++;
        }
        return count;
    }

    private static boolean same(Item a, Item b) {
        if (a == null || b == null || a.getClass() != b.getClass()) return false;
        return a.name == null ? b.name == null : a.name.equals(b.name);
    }

    @Override
    void stopped() {
        restoreTouch();   // this game's level is its own world again
        ids.clear();
        sent.clear();
        target.clear();
        asked.clear();
        requested.clear();
        dropped.clear();
        droppedByToken.clear();
        ownedBefore.clear();
        takenBy.clear();
        promised.clear();
        level = null;
        ready = false;
        awaitingManifest = false;
        // Gold on its way stays as it is: the host that would have answered keeps this player's character.
        paying.clear();
        if (test != null) test.stopped();
    }

    @Override
    void frame(Game game, boolean together) {
        tickPaying(game);
        if (level == null || game.level != level) return;
        if (test != null) test.frame(game, together);
        if (main.hosting()) host(game);
        else join(game);
    }

    // Host

    private void host(Game game) {
        float delta = Gdx.graphics.getDeltaTime();
        sendClock += delta;
        allClock += delta;
        boolean send = sendClock >= SEND_EVERY;
        if (send) sendClock = 0f;
        boolean all = send && allClock >= ALL_EVERY;
        if (all) allClock = 0f;

        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1024);
        DataOutputStream out = new DataOutputStream(bytes);
        int count = 0;
        present.clear();
        try {
            Array<Entity>[] lists = Ids.lists(level);
            for (int tag = 0; tag < lists.length; tag++) {
                Array<Entity> list = lists[tag];
                if (list == null) continue;
                for (int i = 0; i < list.size; i++) {
                    Entity entity = list.get(i);
                    int number = ids.of(entity);
                    if (number == 0) {
                        if (!lying(entity)) continue;
                        number = ids.assign(entity);
                        spawn(number, entity, tag, "appeared");
                    } else if (!entity.isActive) {
                        continue;
                    }
                    present.add(number);
                    if (!send || (!all && !changed(number, entity))) continue;
                    remember(number, entity);
                    out.writeInt(number);
                    out.writeFloat(entity.x);
                    out.writeFloat(entity.y);
                    out.writeFloat(entity.z);
                    out.writeFloat(entity.roll);
                    count++;
                }
            }
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }

        // Gone from the level: picked up by the host's player, smashed, burnt...
        Player player = game.player;
        IntArray numbers = ids.numbers().toArray();
        for (int i = 0; i < numbers.size; i++) {
            int number = numbers.get(i);
            if (present.contains(number)) continue;
            Entity gone = ids.forget(number);
            sent.remove(number);
            boolean held = gone instanceof Item && player.inventory.contains((Item) gone, true);
            if (held) takenByHost++;
            if (held || gone instanceof Gold || gone instanceof Key || gone instanceof Missile || gone instanceof ItemStack) takenBy.put(number, 0);
            ByteBuffer body = ByteBuffer.allocate(8);
            body.putInt(epoch).putInt(number);
            main.send(Link.LOOT_DESPAWN, body.array());
            Main.log("loot: " + name(gone) + " " + number + " is gone from the host's level" + (held ? " (the host's player took it)" : "")
                    + (gone instanceof Gold ? " (" + ((Gold) gone).goldAmount + " gold)" : ""));
        }

        if (send && (count > 0 || all)) {
            ByteBuffer body = ByteBuffer.allocate(9 + bytes.size());
            body.putInt(epoch).put(all ? ALL : 0).putInt(count).put(bytes.toByteArray());
            main.send(Link.LOOT_STATE, body.array());
        }
    }

    // Giving gold

    /** The most gold one gift may be: far more than a run holds, and far from where the sums would run over. */
    static final int MOST_GOLD = 1000000;
    /** How long a joiner waits for the host's word on a gift before the gold comes back. */
    private static final float PAY_TIMEOUT = 8f;

    /** Joiner: gold this player gave, not yet answered by the host. */
    private static final class Pay {
        final Peer to;
        final int amount;
        float age;
        /** No answer in time: the gold is back here. Kept, so that a late yes takes it away again. */
        boolean back;

        Pay(Peer to, int amount) {
            this.to = to;
            this.amount = amount;
        }
    }

    private final Map<Integer, Pay> paying = new HashMap<Integer, Pay>();
    private int payTokens;

    /** This player gives another some of their gold. The player is told how it went. */
    void giveGold(Game game, Peer to, int amount) {
        Player player = game.player;
        if (amount <= 0 || amount > MOST_GOLD || player.gold < amount) {
            main.tell("You don't have that much gold");
            return;
        }
        if (!main.peers().contains(to) || !to.here()) {
            main.tell(to.name() + " is not here to take it");
            return;
        }
        addGold(player, -amount);
        if (main.hosting()) {
            sendGift(to, amount, 0);
            main.tell("You gave " + to.name() + " " + amount + " gold");
        } else {
            int token = ++payTokens;
            paying.put(token, new Pay(to, amount));
            ByteBuffer body = ByteBuffer.allocate(9);
            body.putInt(token).put((byte) to.slot()).putInt(amount);
            main.send(Link.LOOT_PAY, body.array());
        }
        Main.log("loot: giving " + to + " " + amount + " gold; this player's gold now " + player.gold);
    }

    private void addGold(Player player, int amount) {
        player.gold = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, (long) player.gold + amount));
        goldBefore = player.gold;
    }

    /** Host: gold for this joiner from the player in slot giver. The last byte says it is a gift, not a find. */
    private void sendGift(Peer to, int amount, int giver) {
        ByteBuffer body = ByteBuffer.allocate(10);
        body.putInt(amount).putInt(amount).put((byte) giver).put((byte) 1);
        main.sendTo(to, Link.LOOT_GOLD, body.array());
    }

    /** Someone gave this player gold, which they now have. */
    private void gotGold(Player player, Peer from, int amount) {
        main.tell((from != null ? from.name() : "Another player") + " gave you " + amount + " gold");
        try {
            Audio.playSound("pu_gold.mp3", 0.3f);
        } catch (Throwable quiet) {
            // the gold is there without its sound
        }
        Main.log("loot: " + (from != null ? from : "a player") + " gave this player " + amount + " gold; gold now " + player.gold);
    }

    /** Host: a joiner gives gold to the host's player or to another joiner. */
    private void pay(Game game, ByteBuffer body, Peer from) {
        int token = body.getInt(), slot = body.get() & 0xff, amount = body.getInt();
        Peer to = slot == 0 ? null : main.peer(slot);
        boolean done = amount > 0 && amount <= MOST_GOLD && (slot == 0 || (to != null && to != from && to.here()));
        if (done && slot == 0) {
            addGold(game.player, amount);
            gotGold(game.player, from, amount);
        } else if (done) {
            sendGift(to, amount, from.slot());
        }
        ByteBuffer answer = ByteBuffer.allocate(5);
        answer.putInt(token).put((byte) (done ? 1 : 0));
        main.sendTo(from, Link.LOOT_PAY, answer.array());
        Main.log("loot: " + from + " gives " + amount + " gold to " + (slot == 0 ? "the host" : to != null ? to : "slot " + slot)
                + (done ? "" : ": not done, it goes back to them"));
    }

    /** Joiner: the host's word on gold this player gave. */
    private void paid(Game game, ByteBuffer body) {
        Pay pay = paying.remove(body.getInt());
        boolean done = body.get() != 0;
        if (pay == null) return;
        if (done) {
            if (pay.back) addGold(game.player, -pay.amount);
            main.tell("You gave " + pay.to.name() + " " + pay.amount + " gold");
        } else {
            if (!pay.back) addGold(game.player, pay.amount);
            main.tell(pay.to.name() + " could not take it. Your gold is back");
        }
        Main.log("loot: the host " + (done ? "passed on" : "sent back") + " " + pay.amount + " gold for " + pay.to + "; this player's gold now " + game.player.gold);
    }

    private void tickPaying(Game game) {
        if (paying.isEmpty()) return;
        float delta = Gdx.graphics.getDeltaTime();
        for (Pay pay : paying.values()) {
            if (pay.back || (pay.age += delta) < PAY_TIMEOUT) continue;
            pay.back = true;
            addGold(game.player, pay.amount);
            main.tell("Your gold is back: the host's game did not answer. It may need a newer version of the mod");
        }
    }

    private boolean changed(int number, Entity entity) {
        float[] last = sent.get(number);
        return last == null || Math.abs(last[0] - entity.x) + Math.abs(last[1] - entity.y) + Math.abs(last[2] - entity.z) > 0.0005f
                || Math.abs(last[3] - entity.roll) > 0.5f;
    }

    private void remember(int number, Entity entity) {
        float[] last = sent.get(number);
        if (last == null) sent.put(number, last = new float[4]);
        last[0] = entity.x;
        last[1] = entity.y;
        last[2] = entity.z;
        last[3] = entity.roll;
    }

    private void spawn(int number, Entity entity, int tag, String why) {
        spawn(number, entity, tag, why, null, null);
    }

    /**
     * Sends the whole item, as a save would hold it, for the joiners to put in their levels: to one player when
     * only is given, else to every joiner but except (if given).
     */
    private void spawn(int number, Entity entity, int tag, String why, Peer only, Peer except) {
        byte[] whole = EntityBytes.write(entity);
        if (whole == null) return;
        ByteBuffer body = ByteBuffer.allocate(9 + whole.length);
        body.putInt(epoch).putInt(number).put((byte) tag).put(whole);
        sendSome(Link.LOOT_SPAWN, body.array(), only, except);
        Main.log("loot: sent " + name(entity) + " " + number + " (" + why + ") at " + round(entity.x) + ", " + round(entity.y) + ", "
                + whole.length + " bytes" + (only != null ? " to " + only : except != null && main.peers().size() > 1 ? " to all but " + except : ""));
    }

    /** To one player (only), or to every joiner but one (except), or to every joiner. */
    private void sendSome(byte type, byte[] body, Peer only, Peer except) {
        if (only != null) {
            main.sendTo(only, type, body);
        } else if (except == null) {
            main.send(type, body);
        } else {
            for (Peer peer : main.peers()) {
                if (peer != except) main.sendTo(peer, type, body);
            }
        }
    }

    private void despawn(int number, Peer only, Peer except) {
        ByteBuffer body = ByteBuffer.allocate(8);
        body.putInt(epoch).putInt(number);
        sendSome(Link.LOOT_DESPAWN, body.array(), only, except);
    }

    /** Host: one joiner could not find, or asked for, this item: it goes to them alone, or they are told it is gone. */
    private void resend(int number, String why, Peer to) {
        Entity entity = ids.get(number);
        int tag = entity == null || !entity.isActive ? -1 : Ids.listOf(level, entity);
        if (tag < 0) {
            Main.log("loot: " + to + " " + why + " item " + number + ", which is gone here");
            despawn(number, to, null);
            return;
        }
        spawn(number, entity, tag, why, to, null);
    }

    /** Host: a joiner wants an item. First come: they get it only if it is still lying here. */
    private void take(Game game, ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt();
        byte how = body.get();
        Entity entity = theirs == epoch && game.level == level ? ids.get(number) : null;
        byte why = theirs != epoch || game.level != level ? OLD_LEVEL : GONE;
        boolean moving = entity != null && !(entity instanceof Gold) && !(entity instanceof Missile)
                && (Math.abs(entity.xa) >= 0.01f || Math.abs(entity.ya) >= 0.01f || Math.abs(entity.za) >= 0.01f);
        boolean there = entity instanceof Item && entity.isActive && Ids.listOf(level, entity) >= 0;
        byte[] whole = there && !moving ? EntityBytes.write(entity) : null;
        if (!there || moving || whole == null) {
            if (there) why = moving ? MOVING : UNREADABLE;
            refused++;
            Integer taker = why == GONE ? takenBy.get(number) : null;
            ByteBuffer answer = ByteBuffer.allocate(11);
            answer.putInt(theirs).putInt(number).put(how).put(why).put((byte) (taker == null ? 255 : taker));
            main.sendTo(from, Link.LOOT_REFUSE, answer.array());
            Main.log("loot: refused " + from + " item " + number + " (" + reason(why) + (entity != null ? ", " + name(entity) : "")
                    + (taker != null ? "; player " + taker + " has it" : "") + ")");
            return;
        }
        Item item = (Item) entity;
        int share = 0;
        if (item instanceof Gold) {
            int amount = ((Gold) item).goldAmount;
            share = amount;
            Main.log("loot: " + from + " found " + amount + " gold, all theirs");
        }
        ids.forget(number);
        sent.remove(number);
        int tag = Ids.listOf(level, item);
        EntityBytes.remove(level, item);
        item.isActive = false;
        takenBy.put(number, from.slot);
        // The host's world runs the triggers; the joiner's game is told not to.
        if (item.triggersOnPickup != null && !item.triggersOnPickup.isEmpty()) level.trigger(item, item.triggersOnPickup, item.name);
        given++;
        Array<Promise> owed = promised.get(from);
        if (owed == null) promised.put(from, owed = new Array<Promise>());
        owed.add(new Promise(epoch, number, tag, item));
        ByteBuffer answer = ByteBuffer.allocate(13 + whole.length);
        answer.putInt(theirs).putInt(number).put(how).putInt(share).put(whole);
        main.sendTo(from, Link.LOOT_GIVE, answer.array());
        // Everyone else: it is gone (their own ask for it, if any, is answered with a refusal when it comes).
        despawn(number, null, from);
        Main.log("loot: gave " + from + " " + name(item) + " " + number + " (" + how(how) + ")");
    }

    /** Host: a joiner's game has the item it was given. */
    private void got(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt();
        Array<Promise> owed = promised.get(from);
        if (owed == null) return;
        for (int i = 0; i < owed.size; i++) {
            if (owed.get(i).epoch == theirs && owed.get(i).number == number) {
                owed.removeIndex(i);
                return;
            }
        }
    }

    /** Host: a joiner put an item down. It goes into this level, gets the next number, and goes to everyone else. */
    private void drop(Game game, ByteBuffer body, Peer from) {
        int theirs = body.getInt(), token = body.getInt(), tag = body.get();
        byte[] whole = new byte[body.remaining()];
        body.get(whole);
        Entity entity = theirs == epoch && game.level == level ? EntityBytes.read(whole) : null;
        if (!(entity instanceof Item)) {
            ByteBuffer answer = ByteBuffer.allocate(4);
            answer.putInt(token);
            main.sendTo(from, Link.LOOT_RETURNED, answer.array());
            Main.log("loot: sent back an item " + from + " dropped" + (theirs != epoch ? " in level " + theirs + " (now " + epoch + ")" : ", which could not be read"));
            return;
        }
        entity.isActive = true;
        int list = tag < 0 || tag > 2 ? 0 : tag;
        EntityBytes.place(level, entity, list);
        int number = ids.assign(entity);
        remember(number, entity);
        dropsPlaced++;
        ByteBuffer answer = ByteBuffer.allocate(12);
        answer.putInt(epoch).putInt(token).putInt(number);
        main.sendTo(from, Link.LOOT_PLACED, answer.array());
        Main.log("loot: " + from + " dropped " + name(entity) + "; it lies here as " + number + " at " + round(entity.x) + ", " + round(entity.y));
        if (main.peers().size() > 1) spawn(number, entity, list, "dropped by " + from, null, from);
    }

    // Messages

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type < Link.LOOT_MANIFEST || type > Link.LOOT_TEST) return false;
        try {
            if (type == Link.LOOT_TEST) {
                if (test != null && (main.hosting() || from.isHost())) test.received(body, game, from);
            } else if (main.hosting()) {
                if (type == Link.LOOT_REPORT) report(body, from);
                else if (type == Link.LOOT_ASK) askedFor(body, from);
                else if (type == Link.LOOT_TAKE) take(game, body, from);
                else if (type == Link.LOOT_DROP) drop(game, body, from);
                else if (type == LOOT_GOT) got(body, from);
                else if (type == Link.LOOT_PAY) pay(game, body, from);
            } else if (!from.isHost()) {
                Main.log("loot: a message of type " + type + " came from " + from + ", not the host; ignored");
            } else if (type == Link.LOOT_GIVE && test != null && test.loseGive(body.getInt(4))) {
                Main.log("loot test: the host's GIVE of item " + body.getInt(4) + " is dropped here, as if it never arrived");
            } else if (type == Link.LOOT_MANIFEST) {
                manifest(game, body);
            } else if (type == Link.LOOT_SPAWN) {
                spawned(game, body);
            } else if (type == Link.LOOT_DESPAWN) {
                despawned(game, body);
            } else if (type == Link.LOOT_STATE) {
                state(game, body);
            } else if (type == Link.LOOT_GIVE) {
                given(game, body);
            } else if (type == Link.LOOT_REFUSE) {
                refused(game, body);
            } else if (type == Link.LOOT_PLACED) {
                placed(game, body);
            } else if (type == Link.LOOT_RETURNED) {
                returned(game, body);
            } else if (type == Link.LOOT_GOLD) {
                gold(game, body);
            } else if (type == Link.LOOT_PAY) {
                paid(game, body);
            }
        } catch (RuntimeException bad) {
            Main.log("loot: a message of type " + type + " could not be read: " + bad);
            bad.printStackTrace();
        }
        return true;
    }

    private void report(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), listed = body.getInt(), matched = body.getInt(), outOfOrder = body.getInt(), extra = body.getInt();
        int missing = body.getInt();
        if (missing < 0 || missing > body.remaining() / 4) throw new IllegalArgumentException("a report of " + missing + " missing item(s) in " + body.remaining() + " bytes");
        StringBuilder which = new StringBuilder();
        for (int i = 0; i < missing; i++) {
            int number = body.getInt();
            which.append(i == 0 ? " " : ", ").append(number);
            if (theirs == epoch) resend(number, "could not find", from);
        }
        Main.log("loot: " + from + " matched " + matched + " of " + listed + " item(s) in level " + theirs
                + (theirs == epoch ? "" : " (an old level; now " + epoch + ")") + "; " + outOfOrder + " out of order, "
                + missing + " missing" + which + ", " + extra + " extra of its own taken away");
    }

    private void askedFor(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt();
        if (theirs == epoch) resend(number, "asked for", from);
    }

    private boolean current(Game game, int theirs) {
        return ready && theirs == epoch && game.level == level;
    }

    /** Joiner: claims the host's numbers for the items this game loaded with the level. */
    private void manifest(Game game, ByteBuffer body) {
        if (!awaitingManifest || game.level != level) {
            Main.log("loot: a list of items arrived for a level this game is not in; ignored");
            return;
        }
        Ids.Match match = ids.claim(level, KIND, body);
        epoch = match.epoch;
        for (Entity extra : match.extra) {
            EntityBytes.remove(level, extra);
            Main.log("loot: took away " + name(extra) + " at " + round(extra.x) + ", " + round(extra.y) + ": not in the host's list");
        }
        for (IntMap.Entry<Entity> entry : ids.entries()) target.put(entry.key, where(entry.value));
        awaitingManifest = false;
        ready = true;
        goldBefore = game.player.gold;
        keysBefore = game.player.keys;
        owned(game.player, ownedBefore);

        ByteBuffer report = ByteBuffer.allocate(24 + 4 * match.missing.size);
        report.putInt(epoch).putInt(match.listed).putInt(match.matched).putInt(match.outOfOrder).putInt(match.extra.size).putInt(match.missing.size);
        for (int number : match.missing) report.putInt(number);
        main.send(Link.LOOT_REPORT, report.array());
        Main.log("loot: level " + epoch + " (" + level.levelName + "): matched " + match.matched + " of " + match.listed
                + " of the host's items, " + match.outOfOrder + " out of order, " + match.missing.size + " missing"
                + (match.missing.size == 0 ? "" : " " + match.missing) + ", " + match.extra.size + " extra taken away" + count(level));

        // Anything that had to wait for the shared level goes down now.
        for (Item item : toPutDown) putDown(game, item, "it would not fit in the pack");
        toPutDown.clear();
    }

    private void spawned(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt(), tag = body.get();
        if (!current(game, theirs)) return;
        byte[] whole = new byte[body.remaining()];
        body.get(whole);
        Entity entity = EntityBytes.read(whole);
        if (entity == null) return;
        Entity old = ids.forget(number);
        if (old != null) EntityBytes.remove(level, old);
        EntityBytes.place(level, entity, tag);
        ids.bind(number, entity);
        asked.remove(number);
        target.put(number, where(entity));
        Main.log("loot: " + name(entity) + " " + number + " arrived from the host at " + round(entity.x) + ", " + round(entity.y)
                + (old != null ? " (in place of the copy here)" : ""));
    }

    private void despawned(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt();
        if (!current(game, theirs)) return;
        Entity mine = ids.get(number);
        // This game took it by itself since its last frame: ask after the fact, so the host's refusal undoes it.
        if (mine != null && !mine.isActive) tookWithoutAsking(game, mine);
        if (requested.containsKey(key(theirs, number))) {
            // This game asked for it; the host's answer (REFUSE) follows and says what happens.
            Entity entity = ids.forget(number);
            target.remove(number);
            if (entity != null && entity.isActive) EntityBytes.remove(level, entity);
            Main.log("loot: " + name(entity) + " " + number + " went on the host while this game was asking for it");
            return;
        }
        forgetHere(number, "gone on the host");
    }

    private void forgetHere(int number, String why) {
        Entity entity = ids.forget(number);
        target.remove(number);
        if (entity != null) EntityBytes.remove(level, entity);
        Main.log("loot: took away " + name(entity) + " " + number + " (" + why + ")"
                + (entity != null ? " at " + round(entity.x) + ", " + round(entity.y) : ", which this game did not have"));
    }

    private void state(Game game, ByteBuffer body) {
        int theirs = body.getInt();
        boolean all = (body.get() & ALL) != 0;
        int count = body.getInt();
        if (!current(game, theirs) || body.remaining() < count * ENTRY) return;
        IntSet listed = all ? new IntSet(count) : null;
        for (int i = 0; i < count; i++) {
            int number = body.getInt();
            float x = body.getFloat(), y = body.getFloat(), z = body.getFloat(), roll = body.getFloat();
            if (listed != null) listed.add(number);
            float[] at = target.get(number);
            if (ids.get(number) == null || at == null) {
                if (!requested.containsKey(key(epoch, number)) && asked.add(number)) {
                    ByteBuffer ask = ByteBuffer.allocate(8);
                    ask.putInt(epoch).putInt(number);
                    main.send(Link.LOOT_ASK, ask.array());
                    Main.log("loot: the host has an item " + number + " this game does not; asked for it");
                }
                continue;
            }
            at[0] = x;
            at[1] = y;
            at[2] = z;
            at[3] = roll;
        }
        if (!all) return;
        IntArray mine = ids.numbers().toArray();
        int stale = 0;
        for (int i = 0; i < mine.size; i++) {
            int number = mine.get(i);
            Entity entity = ids.get(number);
            if (!listed.contains(number) && entity != null && !entity.isActive) tookWithoutAsking(game, entity);
            if (!listed.contains(number) && !requested.containsKey(key(epoch, number))) {
                stale++;
                forgetHere(number, "not in the host's full list");
            }
        }
        allStates++;
        // In play every half a minute, and whenever the two games disagreed; in a test every five seconds.
        if (stale > 0 || count != ids.size() || allStates % (test != null ? 5 : 30) == 1) {
            Main.log("loot check: level " + epoch + ", the host lists " + count + " item(s), this game has " + ids.size() + " numbered"
                    + (stale > 0 ? ", " + stale + " stale taken away" : "") + "; over the run: " + given + " given, " + refused + " refused, "
                    + dropsPlaced + " drops placed, " + strays + " strays taken away");
        }
    }

    private int allStates;

    /** Joiner: the host says this player has the item. It is picked up the game's own way. */
    private void given(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt();
        byte how = body.get();
        int share = body.getInt();
        byte[] whole = new byte[body.remaining()];
        body.get(whole);
        Asked asked = requested.remove(key(theirs, number));
        Entity local = null;
        if (theirs == epoch && game.level == level) {
            local = ids.forget(number);
            target.remove(number);
        } else if (asked != null) {
            local = asked.entity;
        }
        Player player = game.player;
        if (how != LATE && (asked == null || asked.how != LATE) && local != null && !local.isActive && hasTaken(player, local)) {
            // The game took its copy by itself before the answer came: that copy is the one the host gave.
            Asked late = new Asked(number, LATE, local);
            late.amount = local instanceof Gold ? ((Gold) local).goldAmount : 0;
            asked = late;
            Main.log("loot: this game had already taken its copy of " + name(local) + " " + number + "; keeping that one");
        }
        if (how == LATE || (asked != null && asked.how == LATE)) {
            // This game already has it; only gold needs putting right (it took the whole find).
            int had = asked != null ? asked.amount : 0;
            if (local instanceof Gold && had > share) {
                player.gold -= had - share;
                goldBefore = player.gold;
                Main.log("loot: kept " + share + " of the " + had + " gold this game had taken; the rest is the host's (gold now " + player.gold + ")");
            }
            if (local != null && level != null) EntityBytes.remove(level, local);
            given++;
            acknowledge(theirs, number);
            Main.log("loot: the host agrees this player has " + name(local) + " " + number);
            return;
        }
        Entity read = EntityBytes.read(whole);
        Item item = read instanceof Item ? (Item) read : local instanceof Item ? (Item) local : null;
        if (local != null && level != null && game.level == level) EntityBytes.remove(level, local);
        if (item == null) {
            Main.log("loot: the host gave item " + number + " but it could not be read");
            return;
        }
        acknowledge(theirs, number);
        if (local != null) {
            item.x = local.x;
            item.y = local.y;
            item.z = local.z;
        } else {
            item.x = player.x;
            item.y = player.y;
            item.z = player.z;
        }
        given++;
        pickUp(game, item, how, share, number);
    }

    /** Joiner: tells the host this game has the item it gave (GOT), so it is not put back should this player leave. */
    private void acknowledge(int theirs, int number) {
        if (test != null && test.withholdAck(number)) {
            Main.log("loot test: not telling the host this game has item " + number);
            return;
        }
        ByteBuffer body = ByteBuffer.allocate(8);
        body.putInt(theirs).putInt(number);
        main.send(LOOT_GOT, body.array());
    }

    /** Whether this player's game took the item into the pack, the cursor, the gold or the keys by itself. */
    private static boolean hasTaken(Player player, Entity entity) {
        // Gold, keys, arrows and stacks go out of play only by being taken (arrows and stacks into a stack in the pack).
        if (entity instanceof Gold || entity instanceof Key || entity instanceof Missile || entity instanceof ItemStack) return true;
        if (entity instanceof Item && player.inventory.contains((Item) entity, true)) return true;
        return Game.hud != null && Game.hud.dragging == entity;
    }

    /** Puts an item the host gave into this player's hands or pack, as the game's own pickup does. */
    private void pickUp(Game game, Item item, byte how, int share, int number) {
        Player player = game.player;
        if (item instanceof Gold) ((Gold) item).goldAmount = share;
        item.isActive = true;
        item.xa = 0f;
        item.ya = 0f;
        item.za = 0f;
        String trigger = item.triggersOnPickup;
        item.triggersOnPickup = null;   // the host's world ran it
        int gold = player.gold, keys = player.keys;
        boolean dragged = false;
        try {
            if (how == BY_CLICK && !(item instanceof Gold) && !(item instanceof Key) && Game.hud != null && Game.hud.dragging == null
                    && Gdx.input.isButtonPressed(0)) {
                // A click on it with the cursor free starts dragging it, as the game does.
                item.isActive = false;
                Game.hud.dragging = item;
                Game.dragging = item;
                Game.hud.refresh();
                dragged = true;
            } else if (how == BY_TOUCH) {
                item.doPickup(player);
            } else {
                pickupMethod().invoke(item, player);
            }
        } catch (Throwable problem) {
            Main.log("loot: could not pick up " + name(item) + ": " + problem);
        }
        item.triggersOnPickup = trigger;
        boolean took = dragged || !item.isActive || player.gold > gold || player.keys > keys;
        goldBefore = player.gold;
        keysBefore = player.keys;
        if (!took) {
            putDown(game, item, "it did not fit");
            return;
        }
        Main.log("loot: picked up " + name(item) + " " + number + " (" + how(how) + ")"
                + (item instanceof Gold ? ": " + share + " gold, now " + player.gold : "")
                + (dragged ? ", in hand on the cursor" : "") + (player.inventory.contains(item, true) ? "; it is in the pack" : ""));
    }

    private void refused(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt();
        byte how = body.get(), why = body.get();
        int taker = body.hasRemaining() ? body.get() & 0xff : 255;
        Asked asked = requested.remove(key(theirs, number));
        refused++;
        if (asked != null && asked.how == LATE) {
            undo(game, asked);
            // This game's copy is spent. If the host still has the item (it was moving), it sends it again.
            if (current(game, theirs) && ids.get(number) == asked.entity) {
                ids.forget(number);
                target.remove(number);
                if (why == MOVING || why == UNREADABLE) {
                    ByteBuffer ask = ByteBuffer.allocate(8);
                    ask.putInt(epoch).putInt(number);
                    main.send(Link.LOOT_ASK, ask.array());
                }
            }
        }
        Peer first = taker == 255 || taker == main.mySlot() ? null : main.peer(taker);
        if (why == GONE && taker != main.mySlot()) Game.ShowMessage(first != null ? first.name() + " got there first" : "Someone else got there first", 1.5f);
        Main.log("loot: the host refused item " + number + " (" + reason(why) + ", asked " + how(how) + ")"
                + (taker == 255 ? "" : taker == main.mySlot() ? "; this player has it already" : "; " + (first != null ? first : "player " + taker) + " has it"));
    }

    /** Takes back an item this game took without asking, which the host says was not this player's. */
    private void undo(Game game, Asked asked) {
        Player player = game.player;
        Entity entity = asked.entity;
        String what = "";
        if (entity instanceof Gold) {
            player.gold -= asked.amount;
            goldBefore = player.gold;
            what = asked.amount + " gold";
        } else if (entity instanceof Key) {
            player.keys = Math.max(0, player.keys - 1);
            keysBefore = player.keys;
            what = "a key";
        } else if (entity instanceof Item && player.inventory.contains((Item) entity, true)) {
            player.removeFromInventory((Item) entity);
            what = "it from the pack";
        } else if (Game.hud != null && Game.hud.dragging == entity) {
            Game.hud.dragging = null;
            Game.dragging = null;
            Game.hud.refresh();
            what = "it from the cursor";
        } else if (entity instanceof Missile || entity instanceof ItemStack) {
            String type = entity instanceof Missile ? ((Missile) entity).stackType : ((ItemStack) entity).stackType;
            int count = entity instanceof ItemStack ? ((ItemStack) entity).count : 1;
            for (Item held : player.inventory) {
                if (held instanceof ItemStack && type != null && type.equalsIgnoreCase(((ItemStack) held).stackType)) {
                    ((ItemStack) held).count -= count;
                    if (((ItemStack) held).count <= 0) player.removeFromInventory(held);
                    what = count + " from the stack";
                    break;
                }
            }
        }
        if (entity != null && level != null) EntityBytes.remove(level, entity);
        Game.RefreshUI();
        Main.log("loot: took back " + name(entity) + " " + asked.number + ": " + (what.isEmpty() ? "nothing to take back" : what));
    }

    private void placed(Game game, ByteBuffer body) {
        int theirs = body.getInt(), token = body.getInt(), number = body.getInt();
        Dropped drop = droppedByToken.remove(token);
        if (drop == null) return;
        dropped.remove(drop.item);
        dropsPlaced++;
        if (!current(game, theirs) || Ids.listOf(level, drop.item) < 0) {
            Main.log("loot: " + name(drop.item) + " lies in level " + theirs + " on the host (this game has left it)");
            return;
        }
        ids.bind(number, drop.item);
        target.put(number, where(drop.item));
        Main.log("loot: " + name(drop.item) + " that this player dropped lies on the host as " + number + " at " + round(drop.item.x) + ", " + round(drop.item.y));
    }

    private void returned(Game game, ByteBuffer body) {
        int token = body.getInt();
        Dropped drop = droppedByToken.remove(token);
        if (drop == null) return;
        dropped.remove(drop.item);
        if (level != null) EntityBytes.remove(level, drop.item);
        giveBack(game, drop.item, "the host could not put it in its level");
    }

    private void gold(Game game, ByteBuffer body) {
        int share = body.getInt(), found = body.getInt();
        int finder = body.hasRemaining() ? body.get() & 0xff : 0;
        boolean gift = body.hasRemaining() && body.get() != 0;
        if (share < 0 || share > found) throw new IllegalArgumentException("a share of " + share + " of " + found + " gold");
        Player player = game.player;
        addGold(player, share);
        Peer who = main.peer(finder);
        if (gift) {
            gotGold(player, who, share);
            return;
        }
        // Only a host of 0.5.2 or before, which splits each find.
        main.tell((who != null ? who.name() : "Another player") + " found " + found + " gold: " + share + " is yours");
        Main.log("loot: " + (who != null ? who : "player " + finder) + " found " + found + " gold; this player's share is " + share + ", gold now " + player.gold);
    }

    // Joiner, every frame

    private void join(Game game) {
        if (awaitingManifest) {
            // Until the host's list arrives the loaded items stay exactly where the host packed them.
            for (Array<Entity> list : Ids.lists(level)) {
                if (list == null) continue;
                for (int i = 0; i < list.size; i++) {
                    if (lying(list.get(i))) list.get(i).skipTick = true;
                }
            }
            return;
        }
        if (!ready) return;
        Player player = game.player;
        float delta = Gdx.graphics.getDeltaTime();
        owned(player, ownedNow);

        // The host's items: lie where the host says, never run here.
        float ease = Math.min(1f, delta * 20f);
        scratch.clear();
        for (IntMap.Entry<Entity> entry : ids.entries()) {
            Entity entity = entry.value;
            if (!entity.isActive) {
                scratch.add(entity);
                continue;
            }
            float[] at = target.get(entry.key);
            entity.skipTick = true;
            entity.xa = 0f;
            entity.ya = 0f;
            entity.za = 0f;
            if (at != null) {
                float dx = at[0] - entity.x, dy = at[1] - entity.y, dz = at[2] - entity.z;
                float k = at[4] == 0f || dx * dx + dy * dy > 9f ? 1f : ease;
                at[4] = 1f;
                entity.x += dx * k;
                entity.y += dy * k;
                entity.z += dz * k;
                entity.roll = at[3];
            }
            entity.updateDrawable();
            // The player's own collision would pick these up by itself (Item.encroached); this game asks instead.
            if (entity instanceof Item && ((Item) entity).isPickup) {
                ((Item) entity).isPickup = false;
                byTouch.add(entity);
            }
            if (entity instanceof Item && byTouch.contains(entity) && !player.isDead && touching(player, (Item) entity)
                    && !requested.containsKey(key(epoch, entry.key)) && fits(player, (Item) entity)) {
                ask(entry.key, entity, BY_TOUCH);
            }
        }
        for (Entity entity : scratch) tookWithoutAsking(game, entity);

        catchClick(game);
        catchUse(game);

        // Lying items with no number: this player's drops, or things this game made by itself.
        scratch.clear();
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity entity = list.get(i);
                if (ids.of(entity) != 0 || !lying(entity) || dropped.containsKey(entity)) continue;
                if (ownedBefore.contains(entity) || shopping()) startDrop((Item) entity, "dropped");
                else scratch.add(entity);
            }
        }
        for (Entity stray : scratch) {
            EntityBytes.remove(level, stray);
            strays++;
            Main.log("loot: took away " + name(stray) + " at " + round(stray.x) + ", " + round(stray.y) + ", which this game made itself");
        }
        tickDrops(game, delta);

        for (Iterator<Asked> it = requested.values().iterator(); it.hasNext(); ) {
            Asked asked = it.next();
            if (asked.how != LATE && (asked.age += delta) > ASK_TIMEOUT) {
                it.remove();
                Main.log("loot: no answer from the host about item " + asked.number + "; it may be asked for again");
            }
        }
        Set<Entity> swap = ownedBefore;
        ownedBefore = ownedNow;
        ownedNow = swap;
        goldBefore = player.gold;
        keysBefore = player.keys;
    }

    /** A Use press on an item lying in the shared level is this feature's: it asks the host. */
    private void catchUse(Game game) {
        Player player = game.player;
        if (main.downed.reviveInReach() || !Use.pressed(game)) return;
        Entity centered = Use.picked(game);
        if (!(centered instanceof Item)) return;
        int number = ids.of(centered);
        if (number == 0 && !lying(centered) && !dropped.containsKey(centered)) return;   // an arrow in flight, a lit bomb
        Use.consume(game);
        if (number == 0) {
            Main.log("loot: Use on " + name(centered) + ", which the host has not taken into its level yet; nothing happens");
            return;
        }
        if (requested.containsKey(key(epoch, number))) return;
        if (Math.hypot(player.x - centered.x, player.y - centered.y) > USE_REACH) return;
        if (!fits(player, (Item) centered)) {
            Game.ShowMessage(StringManager.get("entities.Item.noRoomText"), 1f, 1f);
            return;
        }
        ask(number, centered, BY_USE);
    }

    /**
     * With the cursor free (inventory open), a click on an item in the world picks it up (gold and keys)
     * or starts dragging it. The click is hidden from the game the way the game hides one on its own
     * buttons (GameInput.uiTouchPointer), and asked of the host instead.
     */
    private void catchClick(Game game) {
        GameInput input = game.input;
        Player player = game.player;
        if (input == null || player.isDead || input.isCursorCatched() || !Gdx.input.justTouched() || !Gdx.input.isButtonPressed(0)) return;
        if (input.uiTouchPointer != null || input.lastTouchedPointer == null) return;
        if (Game.hud != null && Game.hud.dragging != null) return;
        if (OverlayManager.instance != null && OverlayManager.instance.current() != null && OverlayManager.instance.current().catchInput) return;
        int pointer = input.lastTouchedPointer;
        Entity touching = pick(game, Gdx.input.getX(pointer), Gdx.input.getY(pointer), 0.9f);
        if (!(touching instanceof Item) || !touching.isActive) return;
        int number = ids.of(touching);
        if (number == 0 && !lying(touching) && !dropped.containsKey(touching)) return;
        input.uiTouchPointer = pointer;
        if (number == 0 || requested.containsKey(key(epoch, number))) return;
        if (touching instanceof Key && Math.hypot(player.x - touching.x, player.y - touching.y) > USE_REACH) return;
        if (!(touching instanceof Gold) && !(touching instanceof Key) && !fits(player, (Item) touching)) return;
        ask(number, touching, BY_CLICK);
    }

    private void ask(int number, Entity entity, byte how) {
        requested.put(key(epoch, number), new Asked(number, how, entity));
        ByteBuffer body = ByteBuffer.allocate(9);
        body.putInt(epoch).putInt(number).put(how);
        main.send(Link.LOOT_TAKE, body.array());
        Main.log("loot: asked the host for " + name(entity) + " " + number + " (" + how(how) + ")");
    }

    /**
     * One of the host's items was taken out of play by this game itself, by a way not caught beforehand:
     * if this player has it now, the host is asked after the fact; otherwise it goes back where it was.
     */
    private void tookWithoutAsking(Game game, Entity entity) {
        int number = ids.of(entity);
        Asked waiting = requested.get(key(epoch, number));
        if (number == 0 || (waiting != null && waiting.how == LATE)) return;
        Player player = game.player;
        owned(player, ownedNow);
        int amount = 0;
        boolean has = ownedNow.contains(entity);
        if (entity instanceof Gold && player.gold > goldBefore) {
            amount = Math.min(player.gold - goldBefore, ((Gold) entity).goldAmount);
            has = true;
        } else if (entity instanceof Key && player.keys > keysBefore) {
            amount = 1;
            has = true;
        } else if ((entity instanceof Missile || entity instanceof ItemStack) && !has) {
            String type = entity instanceof Missile ? ((Missile) entity).stackType : ((ItemStack) entity).stackType;
            for (Item held : player.inventory) {
                if (held instanceof ItemStack && type != null && type.equalsIgnoreCase(((ItemStack) held).stackType)) has = true;
            }
        }
        if (!has) {
            entity.isActive = true;
            // A potion goes off when hit, pushed or walked into, leaving a bomb where it lay. The host's potion
            // has not gone off; the bomb this game made of it goes, or it would go off here again and again.
            int bombs = takeBombsOf(entity);
            Main.log("loot: " + name(entity) + " " + number + " went out of play in this game by itself; it is still the host's, so it stays"
                    + (bombs > 0 ? " (and the bomb it made here is taken away)" : ""));
            return;
        }
        Asked asked = new Asked(number, LATE, entity);
        asked.amount = amount;
        requested.put(key(epoch, number), asked);
        // Already asked for (and taken here meanwhile by another way): the host's answer to that settles it.
        if (waiting == null) {
            ByteBuffer body = ByteBuffer.allocate(9);
            body.putInt(epoch).putInt(number).put(LATE);
            main.send(Link.LOOT_TAKE, body.array());
        }
        Main.log("loot: this game took " + name(entity) + " " + number + " without asking (" + (amount > 0 ? amount + "" : "into the pack")
                + "); " + (waiting == null ? "asking the host after the fact" : "the host's answer to the earlier ask settles it"));
    }

    /** How near a bomb lies to the item it was made of, once it has had a tick to move. */
    private static final float BOMB_NEAR = 0.5f;

    /**
     * Joiner: whether one of the host's items has just gone out of play here by itself near this place (a
     * potion going off: Flight sends neither the bomb it makes nor its explosion's light).
     */
    boolean hostItemWentOffNear(float x, float y) {
        if (main.hosting() || !ready) return false;
        for (IntMap.Entry<Entity> entry : ids.entries()) {
            Entity item = entry.value;
            if (!item.isActive && Math.abs(item.x - x) < BOMB_NEAR && Math.abs(item.y - y) < BOMB_NEAR) return true;
        }
        return false;
    }

    private int takeBombsOf(Entity item) {
        int taken = 0;
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (int i = list.size - 1; i >= 0; i--) {
                Entity entity = list.get(i);
                if (entity instanceof Bomb && Math.abs(entity.x - item.x) < BOMB_NEAR && Math.abs(entity.y - item.y) < BOMB_NEAR
                        && !Flight.isCopy(entity) && !dropped.containsKey(entity)) {
                    EntityBytes.remove(level, entity);
                    taken++;
                }
            }
        }
        return taken;
    }

    // Joiner: drops

    /**
     * Joiner: something this player threw, shot or lit that has come to rest in the shared level (Flight)
     * becomes one of their drops and goes to the host, rather than being taken away as this game's own
     * making. Says whether it was taken on.
     */
    boolean adopt(Item item) {
        if (main.hosting() || !ready || level == null || dropped.containsKey(item) || ids.of(item) != 0 || !lying(item)) return false;
        if (Ids.listOf(level, item) < 0) return false;
        startDrop(item, "shot or threw, and it came to rest:");
        return true;
    }

    /** Joiner: whether this is one of this player's drops (falling, or on its way to the host, or waiting for its number). */
    boolean isDrop(Entity entity) {
        return dropped.containsKey(entity);
    }

    /** Joiner: whether this is one of this player's drops already sent to the host, held still until the host numbers it. */
    boolean isSentDrop(Entity entity) {
        Dropped drop = dropped.get(entity);
        return drop != null && drop.sent;
    }

    /** For the test logs: why adopt said no. */
    String whyNotAdopted(Item item) {
        return "ready " + ready + ", already dropped " + dropped.containsKey(item) + ", number " + ids.of(item) + ", persists " + item.persists
                + ", active " + item.isActive + ", moving " + (Math.abs(item.xa) + Math.abs(item.ya) + Math.abs(item.za)) + ", list " + (level == null ? -9 : Ids.listOf(level, item));
    }

    private void startDrop(Item item, String how) {
        Dropped drop = new Dropped(item, ++tokens);
        dropped.put(item, drop);
        droppedByToken.put(drop.token, drop);
        Main.log("loot: this player " + how + " " + name(item) + " at " + round(item.x) + ", " + round(item.y));
    }

    private void tickDrops(Game game, float delta) {
        for (Iterator<Map.Entry<Entity, Dropped>> it = dropped.entrySet().iterator(); it.hasNext(); ) {
            Dropped drop = it.next().getValue();
            Item item = drop.item;
            boolean here = Ids.listOf(level, item) >= 0;
            if (!drop.sent) {
                if (!item.isActive || !here) {
                    it.remove();
                    droppedByToken.remove(drop.token);
                    Main.log("loot: " + name(item) + " that this player dropped is out of play before reaching the host ("
                            + (ownedNow.contains(item) ? "picked up again" : "gone, as it would be alone") + ")");
                    continue;
                }
                drop.age += delta;
                boolean moving = Math.abs(item.xa) + Math.abs(item.ya) + Math.abs(item.za) > 0.002f;
                drop.still = moving ? 0f : drop.still + delta;
                if (drop.still < STILL_FOR && drop.age < FALLING_FOR) continue;
                int tag = Ids.listOf(level, item);
                item.xa = 0f;
                item.ya = 0f;
                item.za = 0f;
                byte[] whole = EntityBytes.write(item);
                if (whole == null) {
                    it.remove();
                    droppedByToken.remove(drop.token);
                    continue;
                }
                ByteBuffer body = ByteBuffer.allocate(9 + whole.length);
                body.putInt(epoch).putInt(drop.token).put((byte) tag).put(whole);
                main.send(Link.LOOT_DROP, body.array());
                drop.sent = true;
                dropsSent++;
                Main.log("loot: sent " + name(item) + " that this player dropped to the host, lying at " + round(item.x) + ", " + round(item.y)
                        + " after " + round(drop.age) + " s, " + whole.length + " bytes");
            }
            // Sent: it waits for the host's number, and meanwhile nothing in this game moves or takes it.
            if (!item.isActive && here) item.isActive = true;
            item.skipTick = true;
            item.xa = 0f;
            item.ya = 0f;
            item.za = 0f;
        }
    }

    /** An item that must leave the pack again lies down at the player's feet as a fresh drop. */
    private void putDown(Game game, Item item, String why) {
        if (!ready || game.level != level) {
            if (!toPutDown.contains(item, true)) toPutDown.add(item);
            return;
        }
        game.player.dropItem(item, game.level, 0f);
        startDrop(item, "put down (" + why + ")");
    }

    /** An item this player dropped that never reached the shared level goes back into the pack. */
    private void giveBack(Game game, Item item, String why) {
        item.isActive = true;
        if (game.player.addToInventory(item, false)) {
            Main.log("loot: " + name(item) + " is back in this player's pack (" + why + ")");
        } else {
            Main.log("loot: " + name(item) + " could not go back into the pack (" + why + "); it is put down again");
            putDown(game, item, "no room in the pack");
        }
    }

    // Helpers

    /** This player's items: pack, equipment, and the one on the cursor. */
    private static void owned(Player player, Set<Entity> into) {
        into.clear();
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item != null) into.add(item);
        }
        for (Item item : player.equippedItems.values()) {
            if (item != null) into.add(item);
        }
        if (Game.hud != null && Game.hud.dragging != null) into.add(Game.hud.dragging);
        if (Game.dragging != null) into.add(Game.dragging);
    }

    /** A shop's purchase that does not fit is put down by the shop: it is this player's too. */
    private static boolean shopping() {
        return OverlayManager.instance != null && OverlayManager.instance.current() instanceof com.interrupt.dungeoneer.overlays.ShopOverlay;
    }

    /** Whether the game's own pickup would find room for it (Player.addToInventory, Missile.pickup). */
    static boolean fits(Player player, Item item) {
        if (item instanceof Gold || item instanceof Key) return true;
        String stack = item instanceof Missile ? ((Missile) item).stackType : item instanceof ItemStack ? ((ItemStack) item).stackType : null;
        if (stack != null) {
            for (Item held : player.inventory) {
                if (held instanceof ItemStack && stack.equalsIgnoreCase(((ItemStack) held).stackType)) return true;
            }
        }
        return player.inventory.size < player.inventorySize || player.inventory.contains(null, true);
    }

    /** Whether the player stands where walking into a pickup item takes it (Item.tick's pickup box). */
    private static boolean touching(Player player, Item item) {
        float half = item.pickupDistance / 2f;
        return Math.abs(player.x - item.x) < half + player.collision.x && Math.abs(player.y - item.y) < half + player.collision.y
                && Math.abs(player.z - item.z) < item.pickupDistance + player.collision.z;
    }

    private static float[] where(Entity entity) {
        return new float[] {entity.x, entity.y, entity.z, entity.roll, 0f};
    }

    private static Method pickupMethod() throws Exception {
        if (pickup == null) {
            pickup = Item.class.getDeclaredMethod("pickup", Player.class);
            pickup.setAccessible(true);
        }
        return pickup;
    }

    /** The game's own Player.pickEntity at a point on the screen. */
    static Entity pick(Game game, int x, int y, float reach) {
        try {
            if (pickEntity == null) {
                pickEntity = Player.class.getDeclaredMethod("pickEntity", Level.class, int.class, int.class, float.class);
                pickEntity.setAccessible(true);
            }
            return (Entity) pickEntity.invoke(game.player, game.level, x, y, reach);
        } catch (Throwable problem) {
            return null;
        }
    }

    /** How many items lie in the level, for the log. */
    private static String count(Level level) {
        int lying = 0, gold = 0;
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (Entity entity : list) {
                if (lying(entity)) {
                    lying++;
                    if (entity instanceof Gold) gold += ((Gold) entity).goldAmount;
                }
            }
        }
        return " (" + lying + " lying in all, " + gold + " gold among them)";
    }

    static String name(Entity entity) {
        if (entity == null) return "nothing";
        if (entity instanceof Item && ((Item) entity).name != null && !((Item) entity).name.isEmpty()) {
            return entity.getClass().getSimpleName() + " \"" + ((Item) entity).name + "\"";
        }
        return entity.getClass().getSimpleName();
    }

    private static String how(byte how) {
        return how == BY_USE ? "Use" : how == BY_CLICK ? "click" : how == BY_TOUCH ? "walked into it" : how == LATE ? "after the fact" : "?";
    }

    private static String reason(byte why) {
        return why == GONE ? "gone: another player got there first" : why == OLD_LEVEL ? "an old level" : why == MOVING ? "still moving" : "could not be sent";
    }

    // For the test helper

    Level level() {
        return level;
    }

    boolean ready() {
        return ready;
    }

    int epoch() {
        return epoch;
    }

    boolean asking(int number) {
        return requested.containsKey(key(epoch, number));
    }

    static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
