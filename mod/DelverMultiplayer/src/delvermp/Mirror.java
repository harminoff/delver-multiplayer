package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.IntSet;
import com.interrupt.dungeoneer.entities.Actor;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * The joiner's game shows the host's monsters where the host's game has them.
 *
 * Each monster gets a number both games agree on (see Ids). The host then sends, twenty times a second,
 * where each monster is, which frame of its sprite it shows and its health (only those that changed; all of
 * them once a second). A monster that appears in the host's level is sent whole, as the game would save it;
 * one that goes away there is taken away here, and one that dies there dies here too (Fight). The joiner's
 * copies never run themselves: they are moved and drawn from what the host says, and a monster of the
 * joiner's own making (the game spawns them now and then) is taken away.
 *
 * The joiner fights the copies with the game's own weapons; what that does to a copy is sent to the host,
 * whose real monster takes it (Fight).
 *
 * Built for monsters, but nothing below is particular to them except KIND and the sprite frame: items,
 * doors and projectiles can widen KIND and add what else they need to the state record.
 *
 * More than two players (protocol 5). The numbers are the host's, the same in every game. A new level (or the
 * level sent to everyone again) is numbered afresh and its list goes to every joiner. A player sent the level
 * alone (one who joins late, or whose game asked for it again) is sent the list of the numbers as they are now,
 * to that player only: nobody else's numbering changes. Each joiner's report, and a monster it asks for, is
 * answered to that joiner alone. The state, a new monster, a monster gone and a death go to every joiner.
 */
final class Mirror extends Feature {
    /** What is mirrored. */
    static final Ids.Kind KIND = new Ids.Kind() {
        @Override
        public boolean is(Entity entity) {
            return entity instanceof Monster;
        }
    };

    private static final float SEND_EVERY = 0.05f, ALL_EVERY = 1f, PRUNE_EVERY = 0.5f;
    /** Bit 0 of the state flags: every mirrored entity is listed, so any not listed is gone. */
    private static final byte ALL = 1;
    /** Bits of an entry's flags. */
    private static final byte ALIVE = 1;
    /**
     * One entry of a state message: number, x, y, z, frame, the game's rotation, the way it faces (Backs:
     * a turn in 65536ths), flags, health.
     */
    private static final int ENTRY = 4 + 12 + 4 + 4 + 2 + 1 + 4;

    final Ids ids = new Ids();
    /** The shared level these numbers belong to, and the host's count of levels shared for it. */
    private Level level;
    private int epoch;

    // Host
    private int levelsShared;
    /** The highest number the manifest gave out; anything after it appeared later. */
    int manifestTop;
    private float sendClock, allClock;
    private final IntMap<float[]> sent = new IntMap<float[]>();
    private final IntSet present = new IntSet();

    // Joiner
    private boolean awaitingManifest, ready;
    private final IntMap<Shown> shown = new IntMap<Shown>();
    private final IntSet asked = new IntSet();
    private float pruneClock;
    private int allStates;
    private final Check check = new Check();

    private final MirrorTest test = MirrorTest.ON ? new MirrorTest(this) : null;
    /** The joiner's hits on the copies, and deaths, in both games. */
    final Fight fight = new Fight(this);
    final Ailments ailments = new Ailments(this);
    final Voices voices = new Voices(this);
    private final FightTest fightTest = FightTest.ifWanted(this);

    /** Joiner: where the host last said a mirrored entity is, and how well this game has kept up. */
    private static final class Shown {
        final String name;
        float x, y, z, rotZ;
        /** The way the host's game says it faces (degrees, see Backs); NaN until it has said. */
        float facing = Float.NaN;
        int tex;
        boolean alive = true, placed;
        int checks;
        float worst, travelled;

        Shown(Entity entity) {
            name = Ids.describe(entity);
            x = entity.x;
            y = entity.y;
            z = entity.z;
            tex = entity.tex;
            rotZ = entity.getRotation().z;
        }

        String summary() {
            return checks + " checks, moved " + round(travelled) + " tiles on the host, worst " + round(worst) + " tiles behind";
        }
    }

    /** Joiner: the run's totals, for the log. */
    private static final class Check {
        int states, samples, unknown, stale;
        float worst;
        int worstNumber;
    }

    @Override
    void levelShared(Game game) {
        level = game.level;
        sent.clear();
        shown.clear();
        asked.clear();
        fight.clear();
        ailments.clear();
        voices.clear();
        sendClock = 0f;
        allClock = ALL_EVERY;
        if (main.hosting()) {
            epoch = ++levelsShared;
            byte[] manifest = ids.numberAndDescribe(level, KIND, epoch);
            manifestTop = ids.size();
            main.send(Link.MIRROR_MANIFEST, manifest);
            listedTo.clear();
            listedTo.addAll(main.peers());
            Main.log("mirror: level " + epoch + " (" + level.levelName + ") has " + ids.size() + " monster(s), numbered 1 to " + ids.size()
                    + "; the list went to " + main.peers().size() + " joiner(s)");
        } else {
            ids.clear();
            epoch = 0;
            ready = false;
            awaitingManifest = true;
            allStates = 0;
        }
        if (test != null) test.levelShared(game);
        if (fightTest != null) fightTest.levelShared(game);
    }

    /**
     * Host: the level went to this player alone (they joined late, or their game asked again); everyone else
     * keeps the numbers they have. The player is sent the list as it stands, numbered as it is now.
     */
    @Override
    void levelSentTo(Game game, Peer peer) {
        if (!main.hosting()) return;
        if (level == null || game.level != level) {
            // Nobody had this level's numbers (everyone else had gone, and the feature started over): number it now.
            levelShared(game);
            return;
        }
        byte[] manifest = describe();
        main.sendTo(peer, Link.MIRROR_MANIFEST, manifest);
        listedTo.add(peer);
        // A whole state and the whole list of effects at the next chance, so the newcomer is in step at once.
        allClock = ALL_EVERY;
        ailments.sendAllSoon();
        Main.log("mirror: sent the list of level " + epoch + "'s " + ByteBuffer.wrap(manifest, 4, 4).getInt() + " monster(s), numbered as they are now, to "
                + peer + " alone");
    }

    /**
     * Host: the manifest of the numbers as they are now (Ids' format, read by Ids.claim), without numbering
     * anything again: what persists, is active and is of the kind, in the order the level is packed. One with
     * no number yet (it appeared this frame) is left out; it is numbered and sent to everyone whole as usual.
     */
    private byte[] describe() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1024);
        DataOutputStream out = new DataOutputStream(bytes);
        int count = 0;
        try {
            Array<Entity>[] lists = Ids.lists(level);
            for (int tag = 0; tag < lists.length; tag++) {
                if (lists[tag] == null) continue;
                for (Entity entity : lists[tag]) {
                    if (!entity.persists || !entity.isActive || !KIND.is(entity)) continue;
                    int number = ids.of(entity);
                    if (number == 0) continue;
                    byte[] name = entity.getClass().getName().getBytes(Characters.UTF8);
                    out.writeInt(number);
                    out.writeByte(tag);
                    out.writeShort(name.length);
                    out.write(name);
                    out.writeFloat(entity.x);
                    out.writeFloat(entity.y);
                    out.writeFloat(entity.z);
                    count++;
                }
            }
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        ByteBuffer body = ByteBuffer.allocate(8 + bytes.size());
        body.putInt(epoch).putInt(count).put(bytes.toByteArray());
        return body.array();
    }

    @Override
    void joined(Peer peer) {
        // The host's catch-up for a newcomer is levelSentTo, once the level has gone to them.
    }

    @Override
    void left(Peer peer) {
        // Host: one joiner gone; the numbers, and everyone else's copies, stay as they are.
        listedTo.remove(peer);
        fight.left(peer);
    }

    @Override
    void stopped() {
        // The joiner's copies are ordinary monsters again, and run themselves from here on.
        ids.clear();
        sent.clear();
        shown.clear();
        asked.clear();
        fight.clear();
        ailments.clear();
        voices.clear();
        level = null;
        ready = false;
        awaitingManifest = false;
        listedTo.clear();
    }

    @Override
    void frame(Game game, boolean together) {
        if (level == null || game.level != level) return;
        if (main.hosting()) {
            if (test != null) test.frame(game, together);
            if (game.level == level) {
                fight.hostSense(level, game.player);
                host(game);
                if (together) ailments.host(ids, epoch);
                if (together) voices.host(ids, epoch);
            }
        } else {
            if (ready) fight.senseAll();
            show(game);
            if (ready) ailments.show(ids, game);
            if (ready) voices.walk(ids, game);
            if (test != null && ready) test.joinFrame(game);
        }
        if (fightTest != null) fightTest.frame(game, together);
    }

    // Host

    private void host(Game game) {
        float delta = Gdx.graphics.getDeltaTime();
        sendClock += delta;
        allClock += delta;
        if (sendClock < SEND_EVERY) return;
        sendClock = 0f;
        boolean all = allClock >= ALL_EVERY;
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
                    if (!entity.isActive || !KIND.is(entity)) continue;
                    int number = ids.of(entity);
                    if (number == 0) {
                        // One that appeared earlier this frame (a death's spawn in a monster's turn) is made as
                        // tough as it is to be before any joiner gets a copy.
                        if (entity instanceof Monster) main.toughness.scale((Monster) entity);
                        number = ids.assign(entity);
                        spawn(number, entity, tag, "appeared", null);
                    }
                    present.add(number);
                    if (!all && !changed(number, entity)) continue;
                    remember(number, entity);
                    out.writeInt(number);
                    out.writeFloat(entity.x);
                    out.writeFloat(entity.y);
                    out.writeFloat(entity.z);
                    out.writeInt(entity.tex);
                    out.writeFloat(entity.getRotation().z);
                    out.writeShort(facing(entity));
                    out.writeByte(alive(entity) ? ALIVE : 0);
                    out.writeInt(health(entity));
                    count++;
                }
            }
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }

        IntArray numbers = ids.numbers().toArray();
        for (int i = 0; i < numbers.size; i++) {
            int number = numbers.get(i);
            if (present.contains(number)) continue;
            Entity gone = ids.forget(number);
            sent.remove(number);
            if (gone instanceof Monster && !((Monster) gone).isAlive()) {
                // Died, the game's own way: every joiner's copy dies too, and the player whose kill it was gets
                // the experience.
                Fight.Kill kill = fight.hostDied((Monster) gone, Game.instance.player);
                main.send(Link.MIRROR_DIED, Fight.deathMessage(epoch, number, (Monster) gone, kill));
                Main.log("mirror: " + Ids.describe(gone) + " " + number + " died in the host's level (health " + ((Monster) gone).hp
                        + "), the kill of " + fight.whose(kill.by, kill.slot)
                        + (kill.by == Fight.JOINER ? "; worth " + kill.exp + " experience to them" : "") + "; told " + main.peers().size() + " joiner(s)");
                continue;
            }
            ByteBuffer body = ByteBuffer.allocate(8);
            body.putInt(epoch).putInt(number);
            main.send(Link.MIRROR_DESPAWN, body.array());
            Main.log("mirror: " + Ids.describe(gone) + " " + number + " is gone from the host's level"
                    + (gone instanceof Actor && !((Actor) gone).isAlive() ? " (died)" : ""));
        }

        if (count == 0 && !all) return;
        ByteBuffer body = ByteBuffer.allocate(9 + bytes.size());
        body.putInt(epoch).put(all ? ALL : 0).putInt(count).put(bytes.toByteArray());
        main.send(Link.MIRROR_STATE, body.array());
    }

    private boolean changed(int number, Entity entity) {
        float[] last = sent.get(number);
        return last == null || Math.abs(last[0] - entity.x) + Math.abs(last[1] - entity.y) + Math.abs(last[2] - entity.z) > 0.0005f
                || last[3] != entity.tex || last[4] != entity.getRotation().z || last[5] != (alive(entity) ? 1f : 0f)
                || last[6] != health(entity) || last[7] != facing(entity);
    }

    /** Host: the way the monster faces as Backs has it, in 65536ths of a turn. */
    private short facing(Entity entity) {
        float degrees = entity instanceof Monster ? main.backs.facing((Monster) entity) : -entity.getRotation().z;
        return (short) Math.round(Backs.wrap(degrees) * 65536f / 360f);
    }

    /** Joiner: the way the host's game says this monster faces (degrees, see Backs), or NaN if it is not one of the host's. */
    float hostFacing(Entity entity) {
        Shown s = shownOf(entity);
        return s == null ? Float.NaN : s.facing;
    }

    /** Joiner: whether the host's game says this monster is dying or dead. */
    boolean hostSaysDead(Entity entity) {
        Shown s = shownOf(entity);
        return s != null && !s.alive;
    }

    private Shown shownOf(Entity entity) {
        if (main.hosting() || level == null || !ready) return null;
        int number = ids.of(entity);
        return number == 0 ? null : shown.get(number);
    }

    private void remember(int number, Entity entity) {
        float[] last = sent.get(number);
        if (last == null) sent.put(number, last = new float[8]);
        last[0] = entity.x;
        last[1] = entity.y;
        last[2] = entity.z;
        last[3] = entity.tex;
        last[4] = entity.getRotation().z;
        last[5] = alive(entity) ? 1f : 0f;
        last[6] = health(entity);
        last[7] = facing(entity);
    }

    private static boolean alive(Entity entity) {
        return !(entity instanceof Actor) || ((Actor) entity).isAlive();
    }

    private static int health(Entity entity) {
        return entity instanceof Actor ? ((Actor) entity).hp : 0;
    }

    /** Sends the whole entity, as a save would hold it, for joiners to put in their level: to every joiner (to null) or to one. */
    private void spawn(int number, Entity entity, int tag, String why, Peer to) {
        byte[] whole = EntityBytes.write(entity);
        if (whole == null) return;
        ByteBuffer body = ByteBuffer.allocate(9 + whole.length);
        body.putInt(epoch).putInt(number).put((byte) tag).put(whole);
        if (to == null) main.send(Link.MIRROR_SPAWN, body.array());
        else main.sendTo(to, Link.MIRROR_SPAWN, body.array());
        Main.log("mirror: sent " + Ids.describe(entity) + " " + number + " (" + why + ") at " + round(entity.x) + ", " + round(entity.y)
                + ", " + whole.length + " bytes, to " + (to == null ? "every joiner" : to + " alone"));
    }

    /** A joiner could not find, or asked for, a monster: sent whole to that joiner alone (or said to be gone). */
    private void resend(int number, String why, Peer to) {
        Entity entity = ids.get(number);
        int tag = entity == null || !entity.isActive ? -1 : Ids.listOf(level, entity);
        if (tag < 0) {
            Main.log("mirror: " + to + " " + why + " " + number + ", which is gone here");
            ByteBuffer body = ByteBuffer.allocate(8);
            body.putInt(epoch).putInt(number);
            main.sendTo(to, Link.MIRROR_DESPAWN, body.array());
            return;
        }
        spawn(number, entity, tag, why, to);
    }

    // Messages

    @Override
    boolean received(byte type, ByteBuffer body, Game game, Peer from) {
        if (type < Link.MIRROR_MANIFEST || type > Link.MIRROR_VOICES) return false;
        try {
            if (main.hosting()) {
                // From any joiner; an answer goes to that joiner alone.
                if (type == Link.MIRROR_REPORT) report(body, from);
                else if (type == Link.MIRROR_ASK) asked(body, from);
                else if (type == Link.MIRROR_HURT) fight.hurt(body, from);
                else if (type == Link.MIRROR_LOOT) fight.loot(body, from);
                return true;
            }
            // The host's world: only ever the host's word.
            if (!from.isHost()) return true;
            // What the joiner's game did to the copies last frame is seen before the host's word changes them.
            if (ready && game.level == level) fight.senseAll();
            if (type == Link.MIRROR_MANIFEST) {
                manifest(game, body);
            } else if (type == Link.MIRROR_SPAWN) {
                spawned(game, body);
            } else if (type == Link.MIRROR_DESPAWN) {
                despawned(game, body);
            } else if (type == Link.MIRROR_STATE) {
                state(game, body);
            } else if (type == Link.MIRROR_DIED) {
                died(game, body);
            } else if (type == Link.MIRROR_AILMENTS) {
                if (ready && game.level == level) ailments.received(body, epoch);
            } else if (type == Link.MIRROR_VOICES) {
                if (ready && game.level == level) voices.received(body, epoch, ids);
            }
        } catch (RuntimeException bad) {
            Main.log("mirror: a message of type " + type + " could not be read: " + bad);
        }
        return true;
    }

    /** Host: what a joiner made of the manifest. */
    private void report(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), listed = body.getInt(), matched = body.getInt(), outOfOrder = body.getInt(), extra = body.getInt();
        int missing = body.getInt();
        if (missing < 0 || missing > body.remaining() / 4) throw new IllegalArgumentException("a report of " + missing + " missing, cut short");
        StringBuilder which = new StringBuilder();
        for (int i = 0; i < missing; i++) {
            int number = body.getInt();
            which.append(i == 0 ? " " : ", ").append(number);
            if (theirs == epoch) resend(number, "could not find", from);
        }
        Main.log("mirror: " + from + " matched " + matched + " of " + listed + " monster(s) in level " + theirs
                + (theirs == epoch ? "" : " (an old level; now " + epoch + ")") + "; " + outOfOrder + " out of order, "
                + missing + " missing" + which + ", " + extra + " extra of its own taken away");
    }

    private void asked(ByteBuffer body, Peer from) {
        int theirs = body.getInt(), number = body.getInt();
        if (theirs == epoch) resend(number, "asked for", from);
    }

    private boolean current(Game game, int theirs) {
        return ready && theirs == epoch && game.level == level;
    }

    /** Joiner: claims the host's numbers for the monsters this game loaded with the level. */
    private void manifest(Game game, ByteBuffer body) {
        if (!awaitingManifest || game.level != level) {
            Main.log("mirror: a list of monsters arrived for a level this game is not in; ignored");
            return;
        }
        Ids.Match match = ids.claim(level, KIND, body);
        epoch = match.epoch;
        for (Entity extra : match.extra) {
            EntityBytes.remove(level, extra);
            Main.log("mirror: took away " + Ids.describe(extra) + " at " + round(extra.x) + ", " + round(extra.y) + ": not in the host's list");
        }
        for (IntMap.Entry<Entity> entry : ids.entries()) {
            shown.put(entry.key, new Shown(entry.value));
            fight.watch(entry.key, entry.value);
        }
        awaitingManifest = false;
        ready = true;

        ByteBuffer report = ByteBuffer.allocate(24 + 4 * match.missing.size);
        report.putInt(epoch).putInt(match.listed).putInt(match.matched).putInt(match.outOfOrder).putInt(match.extra.size).putInt(match.missing.size);
        for (int number : match.missing) report.putInt(number);
        main.send(Link.MIRROR_REPORT, report.array());
        Main.log("mirror: level " + epoch + " (" + level.levelName + "): matched " + match.matched + " of " + match.listed
                + " of the host's monsters, " + match.outOfOrder + " out of order, " + match.missing.size + " missing"
                + (match.missing.size == 0 ? "" : " " + match.missing) + ", " + match.extra.size + " extra taken away");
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
        Shown s = new Shown(entity);
        shown.put(number, s);
        fight.watch(number, entity);
        Main.log("mirror: " + s.name + " " + number + " arrived from the host at " + round(entity.x) + ", " + round(entity.y)
                + (old != null ? " (in place of the copy here)" : ""));
    }

    private void despawned(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt();
        if (!current(game, theirs)) return;
        drop(number, "gone on the host");
    }

    /** Joiner: the host's monster died; so does the copy, and this player gets the experience if the kill was theirs. */
    private void died(Game game, ByteBuffer body) {
        int theirs = body.getInt(), number = body.getInt(), exp = body.getInt();
        float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
        byte by = body.hasRemaining() ? body.get() : Fight.NOBODY;
        int slot = body.hasRemaining() ? body.get() & 0xff : -1;
        if (!current(game, theirs)) return;
        Entity entity = ids.forget(number);
        Shown s = shown.remove(number);
        fight.forget(number);
        fight.died(level, entity, s != null ? s.name : "monster", number, exp, by, slot, x, y, z);
    }

    private void drop(int number, String why) {
        Entity entity = ids.forget(number);
        Shown s = shown.remove(number);
        fight.forget(number);
        if (entity != null) EntityBytes.remove(level, entity);
        Main.log("mirror: took away " + (s != null ? s.name : Ids.describe(entity)) + " " + number + " (" + why + ")"
                + (entity != null ? " at " + round(entity.x) + ", " + round(entity.y) : ", which this game did not have")
                + (s != null ? "; " + s.summary() : ""));
    }

    private void state(Game game, ByteBuffer body) {
        int theirs = body.getInt();
        boolean all = (body.get() & ALL) != 0;
        int count = body.getInt();
        if (!current(game, theirs) || body.remaining() < count * ENTRY) return;
        IntSet listed = all ? new IntSet(count) : null;
        float worstNow = 0f;
        int worstNow1 = 0;
        StringBuilder moving = new StringBuilder();
        for (int i = 0; i < count; i++) {
            int number = body.getInt();
            float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
            int tex = body.getInt();
            float rotZ = body.getFloat();
            float facing = body.getShort() * 360f / 65536f;
            boolean alive = (body.get() & ALIVE) != 0;
            int hp = body.getInt();
            if (listed != null) listed.add(number);
            Entity entity = ids.get(number);
            Shown s = shown.get(number);
            if (entity == null || s == null) {
                if (asked.add(number)) {
                    check.unknown++;
                    ByteBuffer ask = ByteBuffer.allocate(8);
                    ask.putInt(epoch).putInt(number);
                    main.send(Link.MIRROR_ASK, ask.array());
                    Main.log("mirror: the host has a monster " + number + " this game does not; asked for it");
                }
                continue;
            }
            float step = (float) Math.hypot(x - s.x, y - s.y);
            if (step < 3f) s.travelled += step;
            // A jump (a teleport) is shown at once, not walked, so it is no measure of keeping up.
            if (all && step < 3f) {
                // How far behind the host this game's copy is drawn, as the host's word arrives.
                float off = (float) Math.hypot(entity.x - x, entity.y - y);
                s.checks++;
                s.worst = Math.max(s.worst, off);
                check.samples++;
                if (off > check.worst) {
                    check.worst = off;
                    check.worstNumber = number;
                }
                if (off >= worstNow) {
                    worstNow = off;
                    worstNow1 = number;
                }
                if (step > 0.01f || off > 0.01f) {
                    moving.append("; ").append(s.name).append(' ').append(number).append(" shown at ").append(round(entity.x)).append(", ")
                            .append(round(entity.y)).append(", host has ").append(round(x)).append(", ").append(round(y))
                            .append(" (off ").append(round(off)).append(")");
                }
            }
            s.x = x;
            s.y = y;
            s.z = z;
            s.tex = tex;
            s.rotZ = rotZ;
            s.facing = facing;
            s.alive = alive;
            if (entity instanceof Monster) fight.hostHealth(number, (Monster) entity, hp);
        }
        if (!all) return;
        check.states++;
        IntArray mine = ids.numbers().toArray();
        for (int i = 0; i < mine.size; i++) {
            int number = mine.get(i);
            if (!listed.contains(number)) {
                check.stale++;
                drop(number, "not in the host's full list");
            }
        }
        allStates++;
        // In a test, whenever something moved (and now and then otherwise); in play, every half a minute.
        boolean say = MirrorTest.ON ? moving.length() > 0 || allStates % 5 == 1 : allStates % 30 == 1;
        if (say) {
            Main.log("mirror check: level " + epoch + ", host lists " + count + ", this game has " + ids.size() + ", worst now "
                    + round(worstNow) + (worstNow1 == 0 ? "" : " (" + worstNow1 + ")") + "; over the run " + check.samples + " samples, worst "
                    + round(check.worst) + " (" + check.worstNumber + "), " + check.unknown + " unknown, " + check.stale + " stale" + moving);
        }
    }

    // Joiner, every frame

    private void show(Game game) {
        if (!ready) return;
        float delta = Gdx.graphics.getDeltaTime();
        float ease = Math.min(1f, delta * 20f);
        for (IntMap.Entry<Shown> entry : shown.entries()) {
            Entity entity = ids.get(entry.key);
            if (entity == null) continue;
            Shown s = entry.value;
            // The host's game runs it; this one only draws it.
            entity.skipTick = true;
            entity.xa = 0f;
            entity.ya = 0f;
            entity.za = 0f;
            float dx = s.x - entity.x, dy = s.y - entity.y, dz = s.z - entity.z;
            float k = !s.placed || dx * dx + dy * dy > 9f ? 1f : ease;
            s.placed = true;
            entity.x += dx * k;
            entity.y += dy * k;
            entity.z += dz * k;
            entity.tex = s.tex;
            Vector3 facing = entity.getRotation();
            entity.setRotation(facing.x, facing.y, s.rotZ);
            entity.updateDrawable();
        }
        pruneClock += delta;
        if (pruneClock < PRUNE_EVERY) return;
        pruneClock = 0f;
        // The game spawns a monster now and then; in the joiner's game only the host's are real.
        Array<Entity> strays = null;
        for (Array<Entity> list : Ids.lists(level)) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity entity = list.get(i);
                if (KIND.is(entity) && ids.of(entity) == 0) {
                    if (strays == null) strays = new Array<Entity>();
                    strays.add(entity);
                }
            }
        }
        if (strays == null) return;
        for (Entity stray : strays) {
            EntityBytes.remove(level, stray);
            Main.log("mirror: took away " + Ids.describe(stray) + " at " + round(stray.x) + ", " + round(stray.y) + ", which this game made itself");
        }
    }

    /** Whether this game knows the shared level's numbers: always on the host, on the joiner once the host's list has come. */
    boolean ready() {
        return level != null && (main.hosting() || ready);
    }

    /**
     * Per player (protocol 5): whether this game and that player know the shared level's numbers alike. On the
     * host, whether the player has been sent this level's list (with it sent to everyone at a new level, or to
     * them alone when the level went to them alone); on a joiner, whether the host's list has come (the numbers
     * are the host's, the same for every player).
     */
    boolean ready(Peer peer) {
        if (peer == null || level == null) return false;
        if (!main.hosting()) return ready;
        return listedTo.contains(peer);
    }

    /** Host: the players who have been sent this level's list (see ready(Peer)). */
    private final java.util.Set<Peer> listedTo = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Peer, Boolean>());

    // For the test helper

    Level level() {
        return level;
    }

    int epoch() {
        return epoch;
    }

    static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
