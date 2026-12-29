package delvermp;

import com.badlogic.gdx.utils.IntMap;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * How the host tells a joiner of things that change all the time: the monsters (Mirror), the doors and fixtures (Fixtures),
 * the items (Loot) and where the other players are (Main). Each thing has a number both games know it by, and a record: a
 * row of whole numbers, which mean what the feature says they mean. The host keeps what it last told that joiner of each
 * (Said) and sends the steps from there; the joiner's game keeps the same (Heard) and works the record out again, exactly.
 * Messages come whole and in order, so both always have the same last word to go on from. Most things take two to eight
 * bytes, and one told again though nothing changed takes two.
 *
 * The message: the level's number; a byte (LIST: every thing there is, is in it; FRESH: the joiner's game forgets what it
 * knew; and in the lowest six bits a count that goes round); then for each thing its number, as the step from the one before
 * it in the message; which of its fields follow, a bit for each, and one bit more when they are steps from nothing (this
 * joiner had not been told of it); and those fields. Numbers are written seven bits to a byte, small ones (either way from
 * nothing) in one byte. A feature puts the fields that change most first: more than six of them need a second byte of bits.
 *
 * Should a joiner's game ever miss one, the count shows it. It then takes nothing more until it is told everything afresh,
 * which it asks for (Heard.lost).
 */
final class Shorthand {
    private static final int LIST = 128, FRESH = 64, COUNT = 63;

    private Shorthand() {
    }

    // What records are made of

    /** A place or a height, in 512ths of a tile: something that only trembles is not told again and again. */
    static int place(float at) {
        return Math.round(at * 512f);
    }

    static float place(int at) {
        return at / 512f;
    }

    /** An angle in degrees, in 1024ths of a turn (a float says any number of those exactly). */
    static int turn(float degrees) {
        return Math.round(degrees * (1024f / 360f));
    }

    static float turn(int at) {
        return at * (360f / 1024f);
    }

    /** Host: what one joiner has been told of one kind of thing, and the message being made for them. */
    static final class Said {
        private final IntMap<int[]> told = new IntMap<int[]>();
        private final ByteArrayOutputStream out = new ByteArrayOutputStream(512);
        private boolean fresh = true;
        private int last, count, things;

        /** A new message begins. */
        void begin(int level, boolean list) {
            out.reset();
            last = things = 0;
            number(out, level);
            out.write((list ? LIST : 0) | (fresh ? FRESH : 0) | count);
        }

        /** How the thing is now. The record is kept: a new one each time it changes. */
        void tell(int number, int[] now) {
            int[] was = told.get(number);
            told.put(number, now);
            things++;
            number(out, zigzag(number - last));
            last = number;
            int has = was == null ? 1 << now.length : 0;
            for (int i = 0; i < now.length; i++) if (now[i] != (was == null ? 0 : was[i])) has |= 1 << i;
            number(out, has);
            for (int i = 0; i < now.length; i++) if ((has & 1 << i) != 0) number(out, zigzag(now[i] - (was == null ? 0 : was[i])));
        }

        /** The message, which is then to be sent. */
        byte[] done() {
            fresh = false;
            count = count + 1 & COUNT;
            return out.toByteArray();
        }

        /** What they were last told of this thing, or null. */
        int[] of(int number) {
            return told.get(number);
        }

        /** How many things they have been told of, and how many are in this message. */
        int known() {
            return told.size;
        }

        int things() {
            return things;
        }

        /** The thing is gone, or its number means another one now. */
        void forget(int number) {
            told.remove(number);
        }
    }

    /** Joiner: what this game has been told of one kind of thing. */
    static final class Heard {
        private final IntMap<int[]> known = new IntMap<int[]>();
        private final int fields;
        private int due;
        private boolean lost, asked;
        /** The message just read: whether every thing there is was in it, how many were, and each one's number and record. */
        boolean list;
        int count;
        int[] numbers = new int[64];
        int[][] records = new int[64][];
        /** How many messages were missed, and for tests how many things were told of, and in how many bytes. */
        int missed;
        long things, bytes;

        /** @param fields how many numbers a record has */
        Heard(int fields) {
            this.fields = fields;
        }

        /** A new level, or none. */
        void clear() {
            known.clear();
            due = 0;
            lost = asked = false;
            count = 0;
        }

        /**
         * Reads a message; false when there is nothing to take from it (another level's, or one after a missed one). Throws on
         * one that does not read, as every message does. The records are this class's own: not to be changed.
         */
        boolean read(ByteBuffer body, int level) {
            int from = body.position();
            count = 0;
            if ((int) number(body) != level) return false;
            int flags = body.get();
            list = (flags & LIST) != 0;
            if ((flags & FRESH) != 0) {
                known.clear();
                lost = asked = false;
            } else if (lost || (flags & COUNT) != due) {
                if (!lost) missed++;
                lost = true;
                return false;
            }
            // Until this one has been read to its end.
            lost = true;
            int number = 0;
            while (body.hasRemaining()) {
                number += unzigzag((int) number(body));
                int has = (int) number(body);
                boolean whole = (has & 1 << fields) != 0;
                int[] was = known.get(number);
                if (has >>> fields > 1 || !whole && was == null) throw new IllegalArgumentException("steps from something that was never said");
                int[] now = was;
                if (whole || has != 0) {
                    now = whole ? new int[fields] : was.clone();
                    for (int i = 0; i < fields; i++) if ((has & 1 << i) != 0) now[i] += unzigzag((int) number(body));
                    known.put(number, now);
                }
                if (count == numbers.length) {
                    numbers = java.util.Arrays.copyOf(numbers, count * 2);
                    records = java.util.Arrays.copyOf(records, count * 2);
                }
                numbers[count] = number;
                records[count++] = now;
            }
            lost = false;
            due = (flags & COUNT) + 1 & COUNT;
            things += count;
            bytes += body.position() - from;
            return true;
        }

        /** Whether a message was missed and the host is to be asked to say everything afresh. True once for each time. */
        boolean lost() {
            if (!lost || asked) return false;
            return asked = true;
        }
    }

    // Numbers

    private static int zigzag(int n) {
        return n << 1 ^ n >> 31;
    }

    private static int unzigzag(int n) {
        return n >>> 1 ^ -(n & 1);
    }

    static void number(ByteArrayOutputStream out, int n) {
        while ((n & ~127) != 0) {
            out.write(n & 127 | 128);
            n >>>= 7;
        }
        out.write(n);
    }

    static long number(ByteBuffer body) {
        long n = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            byte b = body.get();
            n |= (long) (b & 127) << shift;
            if (b >= 0) return n;
        }
        throw new IllegalArgumentException("a number without an end");
    }
}
