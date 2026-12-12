package delvermp;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A Link over a Carrier: the same messages as a SocketLink, cut into packets to one peer.
 *
 * A packet is a kind byte (Link.PACKET_*), a sequence number (int, counting up from 0 in each direction), and for
 * DATA a piece of the message stream. The message stream is each message in turn: type (byte), flags (byte, 1 =
 * deflated), length (int), then that many bytes; a deflated body starts with its length unpacked (int). Messages
 * queued in one frame share packets; a big one runs over as many as it needs, each at most Carrier.PACKET. The
 * carrier delivers packets in order and whole, so they are put back together by appending; the sequence numbers
 * are checked, and one out of place ends the link rather than letting a broken message be read.
 *
 * Sends the carrier refuses stay at the head of the queue and are tried again the next time (at the start and
 * end of each frame); nothing is dropped. When there has been nothing to send for a second, ALIVE goes, so
 * silence means something: a peer heard nothing from for SILENT_LIMIT is taken as gone. That is long, because a
 * game's thread stops for several seconds while it loads a level and sends nothing then.
 *
 * Game thread only (the carrier and Packets drive it from Main's frame).
 */
final class PacketLink extends Link {
    static final int HEADER = 5;
    /** Bodies at least this long are deflated (when that makes them smaller). */
    private static final int SQUEEZE_FROM = 1024;
    private static final int SQUEEZE_LEVEL = Deflater.BEST_SPEED;
    private static final long ALIVE_EVERY = 1000, SILENT_WARN = 8000;
    /** Longer than any level load; see the class comment. */
    static final long SILENT_LIMIT = 30000;
    /** Messages this long or longer get a line in the log of their own. */
    private static final int NOTE_FROM = 64 * 1024;

    private final Packets hub;
    private final Carrier carrier;
    final String peer;
    private final ArrayDeque<byte[]> outgoing = new ArrayDeque<byte[]>();
    private byte[] filling;
    private int filled;
    private int sendSeq;
    int expectSeq;
    private final ConcurrentLinkedQueue<Message> received = new ConcurrentLinkedQueue<Message>();
    private boolean open = true;
    private String why;
    private long lastHeard, lastSent;
    final long opened;
    private boolean warnedSilent, closeSent, closeAnswered, closeReceived;

    // The message being read: its 6 header bytes, then its body.
    private final byte[] head = new byte[6];
    private int headFill;
    private byte[] body;
    private int bodyFill;

    // For the log.
    long messagesOut, rawOut, packetsOut, wireOut, refusals, messagesIn, rawIn, packetsIn, wireIn;
    private long squeezeMillis;

    PacketLink(Packets hub, Carrier carrier, String peer) {
        this.hub = hub;
        this.carrier = carrier;
        this.peer = peer;
        opened = now();
        lastHeard = lastSent = opened;
        control(PACKET_OPEN);
    }

    static long now() {
        return System.nanoTime() / 1000000L;
    }

    // Sending

    @Override
    void send(byte type, byte[] message) {
        if (!open) return;
        byte flags = 0;
        byte[] data = message;
        long started = now();
        if (message.length >= SQUEEZE_FROM) {
            byte[] squeezed = squeeze(message);
            if (squeezed.length < message.length) {
                flags = 1;
                data = squeezed;
            }
        }
        long took = now() - started;
        squeezeMillis += took;
        byte[] header = new byte[6];
        header[0] = type;
        header[1] = flags;
        putInt(header, 2, data.length);
        append(header, 0, header.length);
        append(data, 0, data.length);
        messagesOut++;
        rawOut += message.length;
        if (message.length >= NOTE_FROM) {
            Main.log("sending message " + type + " " + carrier.name() + ": " + message.length / 1024 + " KB"
                    + (flags == 1 ? ", deflated to " + data.length / 1024 + " KB in " + took + " ms" : "")
                    + ", " + ((data.length + 6) / (Carrier.PACKET - HEADER) + 1) + " packet(s) or so");
        }
    }

    private static byte[] squeeze(byte[] raw) {
        Deflater deflater = new Deflater(SQUEEZE_LEVEL);
        try {
            deflater.setInput(raw);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 4 + 64);
            byte[] length = new byte[4];
            putInt(length, 0, raw.length);
            out.write(length, 0, 4);
            byte[] chunk = new byte[64 * 1024];
            while (!deflater.finished()) {
                int n = deflater.deflate(chunk);
                out.write(chunk, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private void append(byte[] from, int offset, int length) {
        while (length > 0) {
            if (filling == null) {
                filling = new byte[Carrier.PACKET];
                filled = HEADER;
            }
            int n = Math.min(Carrier.PACKET - filled, length);
            System.arraycopy(from, offset, filling, filled, n);
            filled += n;
            offset += n;
            length -= n;
            if (filled == Carrier.PACKET) seal();
        }
    }

    /** Closes the DATA packet being filled and queues it. */
    private void seal() {
        if (filling == null) return;
        if (filled > HEADER) {
            byte[] packet = filled == filling.length ? filling : Arrays.copyOf(filling, filled);
            packet[0] = PACKET_DATA;
            putInt(packet, 1, sendSeq++);
            outgoing.add(packet);
        }
        filling = null;
    }

    private void control(byte kind) {
        seal();
        byte[] packet = new byte[HEADER];
        packet[0] = kind;
        putInt(packet, 1, sendSeq++);
        outgoing.add(packet);
    }

    /** Hands the carrier what is queued, oldest first, until it refuses one; the rest waits for the next try. */
    void flush() {
        seal();
        while (!outgoing.isEmpty()) {
            byte[] packet = outgoing.peek();
            if (!carrier.send(peer, packet, packet.length)) {
                refusals++;
                if (refusals == 1 || refusals % 100 == 0) {
                    Main.log("the carrier refused a packet to " + carrier.describe(peer) + " (" + refusals + " so far); it will be sent again");
                }
                return;
            }
            outgoing.poll();
            packetsOut++;
            wireOut += packet.length;
            lastSent = now();
        }
    }

    boolean drained() {
        return outgoing.isEmpty() && filling == null;
    }

    /** Once a frame: "still here" when quiet, and a peer silent for too long is gone. */
    void upkeep(long now) {
        if (!open) return;
        if (now - lastSent >= ALIVE_EVERY && drained()) control(PACKET_ALIVE);
        long silent = now - lastHeard;
        if (silent >= SILENT_WARN && !warnedSilent) {
            warnedSilent = true;
            Main.log("nothing from " + carrier.describe(peer) + " for " + silent / 1000 + " s (a level loading can do that; gone after " + SILENT_LIMIT / 1000 + " s)");
        }
        if (silent >= SILENT_LIMIT) lose("Nothing came from the other game for " + silent / 1000 + " seconds");
    }

    // Receiving

    void received(byte[] packet, int length) {
        lastHeard = now();
        if (warnedSilent) {
            warnedSilent = false;
            Main.log("heard from " + carrier.describe(peer) + " again");
        }
        if (length < HEADER) {
            lose("A broken packet came from the other game");
            return;
        }
        int seq = getInt(packet, 1);
        if (seq != expectSeq) {
            Main.log("packet " + seq + " came from " + carrier.describe(peer) + " when " + expectSeq + " was due: the connection is broken");
            lose("The connection to the other game broke (a packet out of order)");
            return;
        }
        expectSeq++;
        packetsIn++;
        wireIn += length;
        switch (packet[0]) {
            case PACKET_OPEN:
                if (seq != 0) lose("The connection to the other game broke (it started again)");
                break;
            case PACKET_DATA:
                read(packet, HEADER, length - HEADER);
                break;
            case PACKET_ALIVE:
                break;
            case PACKET_CLOSE:
                // Everything sent before it has been read. Answer, so the other side knows, and close.
                closeReceived = true;
                control(PACKET_CLOSED);
                flush();
                if (open) {
                    open = false;
                    note("closed by the other game");
                    hub.closed(this);
                }
                break;
            case PACKET_CLOSED:
                closeAnswered = true;
                break;
            default:
                lose("The connection to the other game broke (a packet of an unknown kind)");
        }
    }

    /** Takes a piece of the message stream; every message completed by it is queued for poll(). */
    private void read(byte[] from, int offset, int length) {
        while (length > 0 && open) {
            if (body == null) {
                int n = Math.min(head.length - headFill, length);
                System.arraycopy(from, offset, head, headFill, n);
                headFill += n;
                offset += n;
                length -= n;
                if (headFill < head.length) return;
                int size = getInt(head, 2);
                if (size < 0 || size > LARGEST) {
                    lose("The other game sent a message of " + size + " bytes");
                    return;
                }
                body = new byte[size];
                bodyFill = 0;
            }
            int n = Math.min(body.length - bodyFill, length);
            System.arraycopy(from, offset, body, bodyFill, n);
            bodyFill += n;
            offset += n;
            length -= n;
            if (bodyFill == body.length) {
                byte type = head[0];
                boolean squeezed = (head[1] & 1) != 0;
                byte[] whole = body;
                body = null;
                headFill = 0;
                if (squeezed) {
                    whole = unsqueeze(whole);
                    if (whole == null) return;
                }
                messagesIn++;
                rawIn += whole.length;
                if (whole.length >= NOTE_FROM) Main.log("received message " + type + " " + carrier.name() + ": " + whole.length / 1024 + " KB");
                received.add(new Message(type, whole));
            }
        }
    }

    private byte[] unsqueeze(byte[] data) {
        if (data.length < 4) {
            lose("The other game sent a broken message");
            return null;
        }
        int size = getInt(data, 0);
        if (size < 0 || size > LARGEST) {
            lose("The other game sent a message of " + size + " bytes");
            return null;
        }
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data, 4, data.length - 4);
            byte[] out = new byte[size];
            int got = 0;
            while (got < size) {
                int n = inflater.inflate(out, got, size - got);
                if (n == 0 && (inflater.finished() || inflater.needsInput() || inflater.needsDictionary())) break;
                got += n;
            }
            if (got != size || !inflater.finished()) {
                lose("The other game sent a broken message (" + got + " of " + size + " bytes unpacked)");
                return null;
            }
            return out;
        } catch (DataFormatException broken) {
            lose("The other game sent a broken message");
            return null;
        } finally {
            inflater.end();
        }
    }

    // Link

    @Override
    Message poll() {
        return received.poll();
    }

    @Override
    boolean open() {
        return open;
    }

    /** Closed, and nothing more to wait for from the other side: it confirmed, closed too, or is gone. */
    boolean settled() {
        return !open && (closeAnswered || closeReceived || why != null);
    }

    /**
     * Closes after what is queued. While the game plays on, that is a plain close(): the packets already queued go
     * first and the link is kept (Packets) until the other side confirms. When the game is closing, and Steam
     * with it, this waits (at most millis) for the other side to confirm that everything arrived.
     */
    @Override
    void finish(long millis) {
        if (open && !Main.closingDown) {
            close();
            return;
        }
        if (open) {
            control(PACKET_CLOSE);
            closeSent = true;
            long until = now() + millis;
            while (!closeAnswered && open && now() < until) {
                flush();
                hub.readOnly();
                if (closeAnswered || !open) break;
                try {
                    Thread.sleep(2);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (!closeAnswered) Main.log("the other game did not confirm the last messages within " + millis + " ms");
        }
        close();
    }

    @Override
    void close() {
        if (!open) return;
        // Tells the other side at once, rather than leaving it to notice the silence.
        if (!closeSent) control(PACKET_CLOSE);
        flush();
        open = false;
        note("closed by this game");
        hub.closed(this);
    }

    /** The peer is gone, or the link can't go on: closed without a word to it. */
    void lose(String reason) {
        if (!open) return;
        why = reason;
        open = false;
        note("lost: " + reason);
        hub.closed(this);
    }

    private void note(String what) {
        Main.log("connection " + carrier.name() + " with " + carrier.describe(peer) + " " + what + " after " + (now() - opened) / 1000 + " s: sent "
                + messagesOut + " messages (" + rawOut / 1024 + " KB) in " + packetsOut + " packets (" + wireOut / 1024 + " KB), "
                + refusals + " refused and sent again, " + squeezeMillis + " ms deflating; received " + messagesIn + " messages ("
                + rawIn / 1024 + " KB) in " + packetsIn + " packets (" + wireIn / 1024 + " KB)");
    }

    @Override
    String why() {
        return why;
    }

    @Override
    String verifiedId() {
        return carrier.verifiedId(peer);
    }

    @Override
    String carrierName() {
        return carrier.name();
    }

    static void putInt(byte[] to, int at, int value) {
        to[at] = (byte) (value >>> 24);
        to[at + 1] = (byte) (value >>> 16);
        to[at + 2] = (byte) (value >>> 8);
        to[at + 3] = (byte) value;
    }

    static int getInt(byte[] from, int at) {
        return ((from[at] & 0xff) << 24) | ((from[at + 1] & 0xff) << 16) | ((from[at + 2] & 0xff) << 8) | (from[at + 3] & 0xff);
    }
}
