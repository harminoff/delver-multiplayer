package delvermp;

import com.badlogic.gdx.utils.IntMap;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * How the monsters stand, said short (Link.MIRROR_SHORT, from 0.6.3). MIRROR_STATE says all of a monster each time, 35
 * bytes, when most often it only took a step. Here the host says what changed since it last told that same joiner of that
 * monster, and the joiner's game, which keeps what it was last told, works out the rest: two to eight bytes for most.
 * Messages come whole and in order, so both sides always have the same last word to go on from.
 *
 * The joiner's game makes the MIRROR_STATE message out of it that the host would have sent, to the last bit, and takes that
 * as ever (Mirror.state). Only a game whose HELLO said it knows this is sent it (Session.knowsShorthand).
 *
 * The message: the level's number, then a byte: 128 for the whole list, or else how many of these this joiner has been sent
 * since the last whole list (it goes round at 128). Then for each monster its number, as the step from the one before it in
 * the message; a byte that says which of the fields below follow; and those. A monster that is said whole (WHOLE) has its
 * fields told as steps from nothing: all of them in the whole list, and one this joiner has not been told of. One told again
 * though nothing changed (Updates does that about once a second) has no fields at all.
 *
 *   X, Y, Z   the step, in 512ths of a tile (Updates.place)
 *   FRAME     the step to the sprite's frame
 *   FACING    the way it faces, in 256ths of a turn (a byte)
 *   HEALTH    its health, with whether it is alive in the lowest bit
 *   TURNED    the step of the game's own rotation, in 1024ths of a turn
 *
 * Numbers and steps are written seven bits to a byte, small ones (either way from nothing) in one byte.
 *
 * Should a joiner's game ever miss one, the count shows it: it forgets what it knew, and takes no step of a monster until
 * that one is said whole again, in the next whole list at the latest.
 */
final class Shorthand {
    private static final int X = 1, Y = 2, Z = 4, FRAME = 8, FACING = 16, HEALTH = 32, TURNED = 64, WHOLE = 128;
    /** In place of the count: every monster is listed, whole. */
    private static final int LIST = 128;
    /** A record as Mirror makes it, without the number: x, y, z, frame, rotation, facing, flags, health. */
    static final int RECORD = 12 + 4 + 4 + 2 + 1 + 4;
    private static final int AT_FRAME = 12, AT_TURNED = 16, AT_FACING = 20, AT_FLAGS = 22, AT_HEALTH = 23;
    /** A 1024th of a turn, in degrees (a float says it, and any number of it, exactly). */
    private static final float TURN = 360f / 1024f;
    private static final byte[] NOTHING = new byte[RECORD];

    // Joiner: what this game was last told of each monster, and the count the next message should have.
    private final IntMap<byte[]> known = new IntMap<byte[]>();
    private int due;
    /** How many messages were not the one due (for the log). */
    int missed;
    /** For tests: how many monsters were told of, and in how many bytes. */
    long told, bytes;

    // Host

    /** What a message begins with. */
    static void begin(ByteArrayOutputStream out, int epoch, boolean list, int count) {
        number(out, epoch);
        out.write(list ? LIST : count & 127);
    }

    /** One monster: before is the record this joiner was last sent, or null to say it whole. */
    static void write(ByteArrayOutputStream out, int step, byte[] before, byte[] now) {
        number(out, zigzag(step));
        ByteBuffer is = ByteBuffer.wrap(now), was = ByteBuffer.wrap(before == null ? NOTHING : before);
        int x = steps(is, 0) - steps(was, 0), y = steps(is, 4) - steps(was, 4), z = steps(is, 8) - steps(was, 8);
        int frame = is.getInt(AT_FRAME) - was.getInt(AT_FRAME);
        boolean facing = is.getShort(AT_FACING) != was.getShort(AT_FACING);
        boolean health = is.getInt(AT_HEALTH) != was.getInt(AT_HEALTH) || is.get(AT_FLAGS) != was.get(AT_FLAGS);
        int turned = turns(is) - turns(was);
        out.write((x != 0 ? X : 0) | (y != 0 ? Y : 0) | (z != 0 ? Z : 0) | (frame != 0 ? FRAME : 0) | (facing ? FACING : 0) | (health ? HEALTH : 0)
                | (turned != 0 ? TURNED : 0) | (before == null ? WHOLE : 0));
        if (x != 0) number(out, zigzag(x));
        if (y != 0) number(out, zigzag(y));
        if (z != 0) number(out, zigzag(z));
        if (frame != 0) number(out, zigzag(frame));
        if (facing) out.write(is.getShort(AT_FACING) >> 8);
        if (health) {
            long hp = is.getInt(AT_HEALTH);
            number(out, ((hp << 1 ^ hp >> 63) << 1) | is.get(AT_FLAGS) & 1);
        }
        if (turned != 0) number(out, zigzag(turned));
    }

    /** The way a monster faces (65536ths of a turn), as near as FACING can say it. */
    static short facing(int turn) {
        return (short) (turn + 128 & 0xff00);
    }

    /** The game's rotation (degrees), as near as TURNED can say it. */
    static float turned(float degrees) {
        return Math.round(degrees / TURN) * TURN;
    }

    private static int turns(ByteBuffer record) {
        return Math.round(record.getFloat(AT_TURNED) / TURN);
    }

    private static int steps(ByteBuffer record, int at) {
        return Math.round(record.getFloat(at) * 512f);
    }

    // Joiner

    void clear() {
        known.clear();
        due = 0;
    }

    /**
     * The same as a MIRROR_STATE message, or null when it is not of this level. Throws on one that does not read, as every
     * message is read; what it said is then missed.
     */
    ByteBuffer read(ByteBuffer body, int epoch) {
        int from = body.position();
        if (number(body) != epoch) return null;
        int count = body.get() & 0xff;
        boolean list = count == LIST;
        if (count > LIST) throw new IllegalArgumentException("a count of " + count);
        if (list) {
            known.clear();
        } else if (count != due) {
            missed++;
            known.clear();
        }
        // Not known to be right again until this one has been read to its end.
        due = -1;
        // No monster takes fewer than two bytes.
        ByteBuffer full = ByteBuffer.allocate(9 + body.remaining() / 2 * (4 + RECORD));
        full.putInt(epoch).put(list ? Updates.ALL : 0).putInt(0);
        int number = 0, listed = 0;
        while (body.hasRemaining()) {
            number += unzigzag((int) number(body));
            int has = body.get() & 0xff;
            byte[] was = (has & WHOLE) != 0 ? NOTHING : known.get(number);
            int x = (has & X) != 0 ? unzigzag((int) number(body)) : 0;
            int y = (has & Y) != 0 ? unzigzag((int) number(body)) : 0;
            int z = (has & Z) != 0 ? unzigzag((int) number(body)) : 0;
            int frame = (has & FRAME) != 0 ? unzigzag((int) number(body)) : 0;
            int facing = (has & FACING) != 0 ? body.get() << 8 : 0;
            long health = (has & HEALTH) != 0 ? number(body) : 0;
            int turned = (has & TURNED) != 0 ? unzigzag((int) number(body)) : 0;
            // Steps from something this game missed.
            if (was == null) continue;
            byte[] now = was.clone();
            ByteBuffer record = ByteBuffer.wrap(now);
            if (x != 0) record.putFloat(0, (steps(record, 0) + x) / 512f);
            if (y != 0) record.putFloat(4, (steps(record, 4) + y) / 512f);
            if (z != 0) record.putFloat(8, (steps(record, 8) + z) / 512f);
            if (frame != 0) record.putInt(AT_FRAME, record.getInt(AT_FRAME) + frame);
            if ((has & FACING) != 0) record.putShort(AT_FACING, (short) facing);
            if ((has & HEALTH) != 0) {
                record.put(AT_FLAGS, (byte) (health & 1));
                long hp = health >>> 1;
                record.putInt(AT_HEALTH, (int) (hp >>> 1 ^ -(hp & 1)));
            }
            if (turned != 0) record.putFloat(AT_TURNED, (turns(record) + turned) * TURN);
            known.put(number, now);
            full.putInt(number).put(now);
            listed++;
        }
        full.putInt(5, listed);
        full.flip();
        due = list ? 0 : (count + 1) % LIST;
        told += listed;
        bytes += body.position() - from;
        return full;
    }

    // Numbers

    private static int zigzag(int n) {
        return n << 1 ^ n >> 31;
    }

    private static int unzigzag(int n) {
        return n >>> 1 ^ -(n & 1);
    }

    private static void number(ByteArrayOutputStream out, int n) {
        number(out, n & 0xffffffffL);
    }

    private static void number(ByteArrayOutputStream out, long n) {
        while ((n & ~127L) != 0) {
            out.write((int) (n & 127 | 128));
            n >>>= 7;
        }
        out.write((int) n);
    }

    private static long number(ByteBuffer body) {
        long n = 0;
        for (int shift = 0; shift < 42; shift += 7) {
            byte b = body.get();
            n |= (long) (b & 127) << shift;
            if (b >= 0) return n;
        }
        throw new IllegalArgumentException("a number without an end");
    }
}
