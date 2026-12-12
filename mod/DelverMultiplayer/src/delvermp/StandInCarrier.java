package delvermp;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A stand-in for Steam P2P between two test games on this PC, so that everything above the handful of Steam
 * calls (PacketLink's packets, reassembly, deflating, retries, silence, who may connect) runs with real levels
 * and real play. Test only: on when DELVERMP_TEST has "standin".
 *
 * It keeps Steam's shape (see Carrier): whole packets, in order, at most Carrier.PACKET bytes (a bigger one is a
 * bug and throws), sends that can be refused (a share of them at random, and any while a megabytes-deep queue is
 * full, as Steam's send buffer would), and peers whose going may never be reported. Underneath, each pair of
 * games has a localhost TCP connection, which gives the in-order, nothing-lost delivery Steam's reliable sends
 * promise; packets keep their boundaries over it. The host listens on DELVERMP_PORT + 1. A peer is a name: the
 * host is "host", a joiner "joiner" unless "peer=NAME" says otherwise.
 *
 * Options (in DELVERMP_TEST):
 *   standin      use this carrier instead of Steam (F9 hosts on it too; F10 joins "host" on it)
 *   refuse=P     refuse P percent of sends at random
 *   goquiet=T    from T seconds after the game started, send nothing and read nothing, telling nobody (a peer
 *                that vanished without a word: only silence can show it)
 *   nofail       never report a broken connection (as if Steam never posted its session failure); without
 *                it, a connection lost is reported after FAIL_AFTER, as Steam reports a failed session
 *   peer=NAME    this game's name as a stand-in peer
 *   allow=A+B    host: only these peers may connect (stands for "a member of the lobby and a friend")
 */
final class StandInCarrier extends Carrier {
    private static final long FAIL_AFTER = 3000, UNREACHABLE_AFTER = 1000;
    private static final long FULL = 8L * 1024 * 1024;
    static final String HOST = "host";

    private final String me;
    private final int refusePercent;
    private final long quietAfter;
    private final boolean reportFailures;
    private final String[] allowed;
    private final Random random = new Random(1);
    private final Map<String, Conn> conns = new ConcurrentHashMap<String, Conn>();
    private final ConcurrentLinkedQueue<Packet> inbox = new ConcurrentLinkedQueue<Packet>();
    private ServerSocket server;
    private boolean quiet;
    private final java.util.Set<String> refusedPeers = new java.util.HashSet<String>();
    private long quietDropped;

    static boolean wanted() {
        return Dev.has("standin");
    }

    StandInCarrier() {
        String peer = Dev.value("peer");
        me = peer != null && !peer.isEmpty() ? peer : "joiner";
        refusePercent = number("refuse", 0);
        quietAfter = number("goquiet", -1) * 1000L;
        reportFailures = !Dev.has("nofail");
        String allow = Dev.value("allow");
        allowed = allow == null || allow.isEmpty() ? null : allow.split("\\+");
        Main.log("test stand-in carrier on: packets of at most " + PACKET + " bytes, " + refusePercent + "% of sends refused"
                + (quietAfter >= 0 ? ", going quiet at " + quietAfter / 1000 + " s" : "") + (reportFailures ? "" : ", lost connections never reported")
                + (allowed == null ? "" : ", only " + allow.replace('+', ' ') + " let in"));
    }

    private static int number(String option, int otherwise) {
        try {
            return Integer.parseInt(Dev.value(option).trim());
        } catch (Throwable unset) {
            return otherwise;
        }
    }

    @Override
    String name() {
        return "over the test stand-in";
    }

    @Override
    String describe(String peer) {
        return "stand-in peer '" + peer + "'";
    }

    // One connection to one peer: a writer and a reader thread, as Steam's own client would buffer both ways.
    private final class Conn {
        final String peer;
        final LinkedBlockingQueue<byte[]> out = new LinkedBlockingQueue<byte[]>();
        final AtomicLong waiting = new AtomicLong();
        volatile Socket socket;
        volatile long brokenAt;
        volatile String broken;
        volatile boolean forgotten;

        Conn(String peer) {
            this.peer = peer;
        }

        /** Joiner: connects in the background; sends queue up meanwhile. */
        void dial() {
            thread("dial " + peer, new Runnable() {
                @Override
                public void run() {
                    try {
                        Socket s = new Socket();
                        s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), Main.PORT + 1), 3000);
                        s.setTcpNoDelay(true);
                        new DataOutputStream(s.getOutputStream()).writeUTF(me);
                        Conn.this.run(s);
                    } catch (IOException unreachable) {
                        fail("could not reach " + peer + ": " + unreachable.getMessage(), UNREACHABLE_AFTER - FAIL_AFTER);
                    }
                }
            });
        }

        void run(final Socket s) {
            socket = s;
            if (forgotten) {
                close();
                return;
            }
            thread("write " + peer, new Runnable() {
                @Override
                public void run() {
                    try {
                        DataOutputStream to = new DataOutputStream(s.getOutputStream());
                        while (true) {
                            byte[] packet = out.take();
                            if (packet.length == 0) return;
                            to.writeInt(packet.length);
                            to.write(packet);
                            to.flush();
                            waiting.addAndGet(-packet.length);
                        }
                    } catch (Exception ended) {
                        fail("writing: " + ended, 0);
                    }
                }
            });
            thread("read " + peer, new Runnable() {
                @Override
                public void run() {
                    try {
                        DataInputStream from = new DataInputStream(s.getInputStream());
                        while (true) {
                            int length = from.readInt();
                            if (length < 1 || length > PACKET) throw new IOException("a packet of " + length + " bytes");
                            byte[] packet = new byte[length];
                            from.readFully(packet);
                            if (!forgotten) inbox.add(new Packet(peer, packet, length));
                        }
                    } catch (IOException ended) {
                        fail("reading: " + ended, 0);
                    }
                }
            });
        }

        void fail(String why, long sooner) {
            if (broken != null || forgotten) return;
            broken = why;
            brokenAt = PacketLink.now() + sooner;
            Main.log("stand-in: the connection to " + peer + " is lost (" + why + ")" + (reportFailures ? "" : "; not reporting it (nofail)"));
        }

        void close() {
            forgotten = true;
            out.add(new byte[0]);
            try {
                if (socket != null) socket.close();
            } catch (IOException ignored) {
                // closed
            }
        }
    }

    private static void thread(String name, Runnable work) {
        Thread thread = new Thread(work, "Delver Multiplayer stand-in " + name);
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    void listen(boolean on) {
        if (on && server == null) {
            try {
                server = new ServerSocket(Main.PORT + 1, 8, InetAddress.getLoopbackAddress());
            } catch (IOException problem) {
                Main.log("stand-in: could not listen on port " + (Main.PORT + 1) + ": " + problem);
                return;
            }
            final ServerSocket listening = server;
            thread("listen", new Runnable() {
                @Override
                public void run() {
                    while (!listening.isClosed()) {
                        try {
                            Socket s = listening.accept();
                            s.setTcpNoDelay(true);
                            s.setSoTimeout(5000);
                            String peer = new DataInputStream(s.getInputStream()).readUTF();
                            s.setSoTimeout(0);
                            Conn conn = new Conn(peer);
                            Conn old = conns.put(peer, conn);
                            if (old != null) old.close();
                            conn.run(s);
                            Main.log("stand-in: " + peer + " connected");
                        } catch (IOException closedOrBad) {
                            if (listening.isClosed()) return;
                        }
                    }
                }
            });
            Main.log("stand-in: listening on port " + (Main.PORT + 1) + " as '" + HOST + "'");
        } else if (!on && server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
                // closed
            }
            server = null;
        }
    }

    private boolean quietNow() {
        if (!quiet && quietAfter >= 0 && java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() >= quietAfter) {
            quiet = true;
            Main.log("stand-in: going quiet now (goquiet): nothing will be sent or read from here on");
        }
        return quiet;
    }

    @Override
    boolean send(String peer, byte[] packet, int length) {
        if (length > PACKET || length < 1) throw new IllegalArgumentException("a packet of " + length + " bytes (at most " + PACKET + ")");
        if (quietNow()) {
            quietDropped++;
            return true;
        }
        if (refusePercent > 0 && random.nextInt(100) < refusePercent) return false;
        Conn conn = conns.get(peer);
        if (conn == null || conn.forgotten) {
            if (server != null) return true;   // a host sends only to peers that connected; this one is gone
            conn = new Conn(peer);
            conns.put(peer, conn);
            conn.dial();
        }
        if (conn.waiting.get() > FULL) return false;
        byte[] copy = java.util.Arrays.copyOf(packet, length);
        conn.waiting.addAndGet(length);
        conn.out.add(copy);
        return true;
    }

    @Override
    Packet receive() {
        if (quietNow()) {
            for (Packet unread; (unread = inbox.poll()) != null;) quietDropped++;
            return null;
        }
        return inbox.poll();
    }

    @Override
    void frame() {
        long now = PacketLink.now();
        for (Conn conn : conns.values()) {
            if (conn.broken != null && now - conn.brokenAt >= FAIL_AFTER) {
                conns.remove(conn.peer);
                conn.close();
                if (reportFailures && !quiet) lost(conn.peer, "The connection to the other game failed");
            }
        }
    }

    @Override
    void forget(String peer) {
        Conn conn = conns.remove(peer);
        if (conn != null) conn.close();
    }

    @Override
    boolean welcome(String peer) {
        if (allowed == null) return true;
        for (String one : allowed) {
            if (one.equals(peer)) return true;
        }
        if (refusedPeers.add(peer)) Main.log("stand-in: " + peer + " is not on the allow list; its packets are dropped unread");
        return false;
    }

    String me() {
        return me;
    }
}
