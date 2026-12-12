package delvermp;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * One connection to the other player. Reading and writing happen on two threads of its own, so the
 * game's thread never waits on the network: it queues messages to send and polls for ones received.
 *
 * On the wire a message is its length (type and body together), its type, then its body. This is the
 * only class that knows the connection is a TCP socket; Steam P2P can stand in for it later.
 */
final class Link {
    /**
     * Message types. 1 to 15 are Main's and the first features'; each later feature takes a range of its
     * own and says so here, so two never pick the same number.
     */
    static final byte LEVEL = 1, POSITION = 2, HIT = 3;
    /** 16 to 39: Mirror, the host's monsters (and later its other entities) shown in the joiner's game. */
    static final byte MIRROR_MANIFEST = 16, MIRROR_REPORT = 17, MIRROR_SPAWN = 18, MIRROR_DESPAWN = 19, MIRROR_STATE = 20,
            MIRROR_ASK = 21;
    /**
     * 22 to 24: fighting the host's monsters (Fight). HURT, joiner to host: what the joiner's game did to its copy
     * of a monster. DIED, host to joiner: a monster died, with the experience it gave. LOOT, joiner to host:
     * something the joiner's game put in a copy's loot (an arrow that stuck).
     */
    static final byte MIRROR_HURT = 22, MIRROR_DIED = 23, MIRROR_LOOT = 24;
    /** 48 to 63: the stairs rule (PartyStairs) and downed players (Downed). */
    static final byte READY = 48, GO = 49, RESEND = 50, DOWNED = 52, REVIVE = 53, ALL_DOWN = 54;
    /** 40 to 47: Monsters. HURT is damage already decided (a monster's arrow or spell, an explosion). */
    static final byte HURT = 40;
    /**
     * 96 to 111: Loot, the items lying in the shared level. TAKE is the joiner asking for one, GIVE and
     * REFUSE the host's answer; DROP is an item the joiner put down, PLACED and RETURNED the host's answer.
     */
    static final byte LOOT_MANIFEST = 96, LOOT_REPORT = 97, LOOT_SPAWN = 98, LOOT_DESPAWN = 99, LOOT_STATE = 100, LOOT_ASK = 101,
            LOOT_TAKE = 102, LOOT_GIVE = 103, LOOT_REFUSE = 104, LOOT_DROP = 105, LOOT_PLACED = 106, LOOT_RETURNED = 107,
            LOOT_GOLD = 108, LOOT_TEST = 111;
    /** 80 to 95: Fixtures, the level's doors, buttons, movers, spikes and breakables (the host's in both games). */
    static final byte FIX_MANIFEST = 80, FIX_REPORT = 81, FIX_SPAWN = 82, FIX_GONE = 83, FIX_STATE = 84, FIX_ASK = 85,
            FIX_USE = 86, FIX_HIT = 87, FIX_USED = 88;
    /**
     * 112 to 119: the co-op run and who is in it (Session). HELLO, joiner to host: who is asking to join.
     * WELCOME and REFUSE, the host's answer (with the joiner's character if the run has one). CHARACTER,
     * joiner to host: the joiner's character as the game would save it; SAVED, the host's word that it is
     * kept. BYE, joiner to host: leaving on purpose. END, host to joiner: the session is over, and why.
     * These are dealt with at once, in menus too, not held until a level is being played.
     */
    static final byte HELLO = 112, WELCOME = 113, REFUSE = 114, CHARACTER = 115, SAVED = 116, BYE = 117, END = 118;

    static boolean isSession(byte type) {
        return type >= 112 && type <= 119;
    }

    /** Levels run to a few megabytes; anything far past that is not ours. */
    private static final int LARGEST = 64 * 1024 * 1024;

    static final class Message {
        final byte type;
        final byte[] body;
        /** For finish(): not sent, only counted down when everything queued before it has gone. */
        final java.util.concurrent.CountDownLatch sent;

        Message(byte type, byte[] body) {
            this(type, body, null);
        }

        Message(byte type, byte[] body, java.util.concurrent.CountDownLatch sent) {
            this.type = type;
            this.body = body;
            this.sent = sent;
        }
    }

    private final Socket socket;
    private final ConcurrentLinkedQueue<Message> received = new ConcurrentLinkedQueue<Message>();
    private final LinkedBlockingQueue<Message> toSend = new LinkedBlockingQueue<Message>();
    private volatile boolean open = true;

    Link(Socket socket) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        final DataInputStream in = new DataInputStream(socket.getInputStream());
        final DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        start("reader", new Runnable() {
            @Override
            public void run() {
                try {
                    while (open) {
                        int length = in.readInt();
                        if (length < 1 || length > LARGEST) throw new IOException("a message of " + length + " bytes");
                        byte type = in.readByte();
                        byte[] body = new byte[length - 1];
                        in.readFully(body);
                        received.add(new Message(type, body));
                    }
                } catch (IOException ended) {
                    close();
                }
            }
        });
        start("writer", new Runnable() {
            @Override
            public void run() {
                try {
                    while (open) {
                        Message next = toSend.take();
                        if (next.sent != null) {
                            out.flush();
                            next.sent.countDown();
                            continue;
                        }
                        out.writeInt(next.body.length + 1);
                        out.writeByte(next.type);
                        out.write(next.body);
                        out.flush();
                    }
                } catch (IOException ended) {
                    close();
                } catch (InterruptedException stopped) {
                    close();
                }
            }
        });
    }

    private void start(String name, Runnable work) {
        Thread thread = new Thread(work, "Delver Multiplayer " + name);
        thread.setDaemon(true);
        thread.start();
    }

    void send(byte type, byte[] body) {
        if (open) toSend.add(new Message(type, body));
    }

    /** The next message received, or null when there is none waiting. */
    Message poll() {
        return received.poll();
    }

    boolean open() {
        return open;
    }

    /**
     * Closes once everything already queued has been written, waiting on this thread at most this long: for
     * a last word (a character, "the session is over") before a game closes or leaves.
     */
    void finish(long millis) {
        if (open) {
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            toSend.add(new Message((byte) 0, new byte[0], done));
            try {
                if (!done.await(millis, java.util.concurrent.TimeUnit.MILLISECONDS)) Main.log("the last messages were not all sent in " + millis + " ms");
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }
        close();
    }

    void close() {
        open = false;
        try {
            socket.close();
        } catch (IOException alreadyClosed) {
            // nothing to do
        }
        // Wakes the writer if it is waiting for something to send.
        toSend.add(new Message((byte) 0, new byte[0]));
    }
}
