package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.IntSet;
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
 * One set of items for both games: the items lying in the shared level are the host's, and the joiner's
 * game shows them. Whoever picks one up first has it; an item either player puts down lies in the shared
 * level; gold is split between the players.
 *
 * Host: every item lying in the level gets a number both games know it by (Ids, with a manifest of its
 * own, as Mirror does for monsters). An item that appears later (a monster's drops, what a crate gives,
 * what the host's player drops or throws) gets the next number and is sent whole (EntityBytes); one that
 * goes (picked up, smashed) is taken away in the joiner's game. Where each lies is sent twenty times a
 * second, only those that moved, and the full list once a second.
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
 * Gold: whoever picks it up keeps the odd coin and the other player gets the rest of half. The host splits
 * the host's own finds (its gold rose as one of the numbered Gold items went) and the joiner's (in GIVE).
 */
final class Loot extends Feature {
    /** What is shared: items lying in a level, except an arrow in flight or a lit bomb (those are attacks). */
    static final Ids.Kind KIND = new Ids.Kind() {
        @Override
        public boolean is(Entity entity) {
            return lying(entity);
        }
    };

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
    /** The host's player's gold as last seen, to tell how much of a numbered Gold that went they took. */
    private int goldSeen = -1;
    private boolean together;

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
    int given, refused, takenByHost, dropsSent, dropsPlaced, strays;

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
            epoch = ++levelsShared;
            byte[] manifest = ids.numberAndDescribe(level, KIND, epoch);
            manifestTop = ids.size();
            main.send(Link.LOOT_MANIFEST, manifest);
            goldSeen = game.player.gold;
            Main.log("loot: level " + epoch + " (" + level.levelName + ") has " + ids.size() + " item(s) lying, numbered 1 to " + ids.size()
                    + count(level));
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
        level = null;
        ready = false;
        awaitingManifest = false;
        goldSeen = -1;
        if (test != null) test.stopped();
    }

    @Override
    void frame(Game game, boolean together) {
        this.together = together;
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
        int goldGone = 0;
        Player player = game.player;
        IntArray numbers = ids.numbers().toArray();
        for (int i = 0; i < numbers.size; i++) {
            int number = numbers.get(i);
            if (present.contains(number)) continue;
            Entity gone = ids.forget(number);
            sent.remove(number);
            boolean held = gone instanceof Item && player.inventory.contains((Item) gone, true);
            if (gone instanceof Gold) goldGone += ((Gold) gone).goldAmount;
            if (held) takenByHost++;
            ByteBuffer body = ByteBuffer.allocate(8);
            body.putInt(epoch).putInt(number);
            main.send(Link.LOOT_DESPAWN, body.array());
            Main.log("loot: " + name(gone) + " " + number + " is gone from the host's level" + (held ? " (the host's player took it)" : "")
                    + (gone instanceof Gold ? " (" + ((Gold) gone).goldAmount + " gold)" : ""));
        }
        splitHostGold(player, goldGone);

        if (send && (count > 0 || all)) {
            ByteBuffer body = ByteBuffer.allocate(9 + bytes.size());
            body.putInt(epoch).put(all ? ALL : 0).putInt(count).put(bytes.toByteArray());
            main.send(Link.LOOT_STATE, body.array());
        }
    }

    /** The host's player picked up gold: half of it (rounded down) goes to the other player. */
    private void splitHostGold(Player player, int goldGone) {
        int now = player.gold;
        if (goldSeen >= 0 && goldGone > 0 && now > goldSeen) {
            int found = Math.min(now - goldSeen, goldGone);
            int theirs = found / 2;
            if (together && theirs > 0) {
                player.gold -= theirs;
                ByteBuffer body = ByteBuffer.allocate(8);
                body.putInt(theirs).putInt(found);
                main.send(Link.LOOT_GOLD, body.array());
                Main.log("loot: the host's player found " + found + " gold: keeps " + (found - theirs) + ", sends " + theirs
                        + " to the other player (host gold " + goldSeen + " -> " + player.gold + ")");
            } else {
                Main.log("loot: the host's player found " + found + " gold" + (together ? "" : " while the other player is not in the level; it keeps it all"));
            }
        }
        goldSeen = player.gold;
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

    /** Sends the whole item, as a save would hold it, for the joiner to put in its level. */
    private void spawn(int number, Entity entity, int tag, String why) {
        byte[] whole = EntityBytes.write(entity);
        if (whole == null) return;
        ByteBuffer body = ByteBuffer.allocate(9 + whole.length);
        body.putInt(epoch).putInt(number).put((byte) tag).put(whole);
        main.send(Link.LOOT_SPAWN, body.array());
        Main.log("loot: sent " + name(entity) + " " + number + " (" + why + ") at " + round(entity.x) + ", " + round(entity.y) + ", "
                + whole.length + " bytes");
    }

    private void resend(int number, String why) {
        Entity entity = ids.get(number);
        int tag = entity == null || !entity.isActive ? -1 : Ids.listOf(level, entity);
        if (tag < 0) {
            Main.log("loot: the joiner " + why + " item " + number + ", which is gone here");
            ByteBuffer body = ByteBuffer.allocate(8);
            body.putInt(epoch).putInt(number);
            main.send(Link.LOOT_DESPAWN, body.array());
            return;
        }
        spawn(number, entity, tag, why);
    }

    /** Host: the joiner wants an item. First come: it gets it only if it is still lying here. */
    private void take(Game game, ByteBuffer body) {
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
            ByteBuffer answer = ByteBuffer.allocate(10);
            answer.putInt(theirs).putInt(number).put(how).put(why);
            main.send(Link.LOOT_REFUSE, answer.array());
            Main.log("loot: refused the joiner item " + number + " (" + reason(why) + (entity != null ? ", " + name(entity) : "") + ")");
            return;
        }
        Item item = (Item) entity;
        int share = 0;
        Player player = game.player;
        if (item instanceof Gold) {
            int amount = ((Gold) item).goldAmount;
            int mine = amount / 2;
            share = amount - mine;   // the one who picked it up keeps the odd coin
            player.gold += mine;
            if (goldSeen >= 0) goldSeen += mine;
            Main.log("loot: the joiner found " + amount + " gold: " + share + " for them, " + mine + " for the host (host gold now " + player.gold + ")");
        }
        ids.forget(number);
        sent.remove(number);
        EntityBytes.remove(level, item);
        item.isActive = false;
        // The host's world runs the triggers; the joiner's game is told not to.
        if (item.triggersOnPickup != null && !item.triggersOnPickup.isEmpty()) level.trigger(item, item.triggersOnPickup, item.name);
        given++;
        ByteBuffer answer = ByteBuffer.allocate(13 + whole.length);
        answer.putInt(theirs).putInt(number).put(how).putInt(share).put(whole);
        main.send(Link.LOOT_GIVE, answer.array());
        Main.log("loot: gave the joiner " + name(item) + " " + number + " (" + how(how) + ")");
    }

    /** Host: the joiner put an item down. It goes into this level and gets the next number. */
    private void drop(Game game, ByteBuffer body) {
        int theirs = body.getInt(), token = body.getInt(), tag = body.get();
        byte[] whole = new byte[body.remaining()];
        body.get(whole);
        Entity entity = theirs == epoch && game.level == level ? EntityBytes.read(whole) : null;
        if (!(entity instanceof Item)) {
            ByteBuffer answer = ByteBuffer.allocate(4);
            answer.putInt(token);
            main.send(Link.LOOT_RETURNED, answer.array());
            Main.log("loot: sent back an item the joiner dropped" + (theirs != epoch ? " in level " + theirs + " (now " + epoch + ")" : ", which could not be read"));
            return;
        }
        entity.isActive = true;
        EntityBytes.place(level, entity, tag < 0 || tag > 2 ? 0 : tag);
        int number = ids.assign(entity);
        remember(number, entity);
        dropsPlaced++;
        ByteBuffer answer = ByteBuffer.allocate(12);
        answer.putInt(epoch).putInt(token).putInt(number);
        main.send(Link.LOOT_PLACED, answer.array());
        Main.log("loot: the joiner dropped " + name(entity) + "; it lies here as " + number + " at " + round(entity.x) + ", " + round(entity.y));
    }

    // Messages

    @Override
    boolean received(byte type, ByteBuffer body, Game game) {
        if (type < Link.LOOT_MANIFEST || type > Link.LOOT_TEST) return false;
        try {
            if (type == Link.LOOT_TEST) {
                if (test != null) test.received(body, game);
            } else if (main.hosting()) {
                if (type == Link.LOOT_REPORT) report(body);
                else if (type == Link.LOOT_ASK) askedFor(body);
                else if (type == Link.LOOT_TAKE) take(game, body);
                else if (type == Link.LOOT_DROP) drop(game, body);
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
            }
        } catch (RuntimeException bad) {
            Main.log("loot: a message of type " + type + " could not be read: " + bad);
            bad.printStackTrace();
        }
        return true;
    }

    private void report(ByteBuffer body) {
        int theirs = body.getInt(), listed = body.getInt(), matched = body.getInt(), outOfOrder = body.getInt(), extra = body.getInt();
        int missing = body.getInt();
        StringBuilder which = new StringBuilder();
        for (int i = 0; i < missing; i++) {
            int number = body.getInt();
            which.append(i == 0 ? " " : ", ").append(number);
            if (theirs == epoch) resend(number, "could not find");
        }
        Main.log("loot: the joiner matched " + matched + " of " + listed + " item(s) in level " + theirs
                + (theirs == epoch ? "" : " (an old level; now " + epoch + ")") + "; " + outOfOrder + " out of order, "
                + missing + " missing" + which + ", " + extra + " extra of its own taken away");
    }

    private void askedFor(ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt();
        if (theirs == epoch) resend(number, "asked for");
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
        if (why == GONE) Game.ShowMessage("The other player got there first", 1.5f);
        Main.log("loot: the host refused item " + number + " (" + reason(why) + ", asked " + how(how) + ")");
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
        Player player = game.player;
        player.gold += share;
        goldBefore = player.gold;
        main.tell("The other player found " + found + " gold: " + share + " is yours");
        Main.log("loot: the other player found " + found + " gold; this player's share is " + share + ", gold now " + player.gold);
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
        return why == GONE ? "gone: the host's player got there first" : why == OLD_LEVEL ? "an old level" : why == MOVING ? "still moving" : "could not be sent";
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
