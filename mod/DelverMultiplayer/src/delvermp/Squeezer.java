package delvermp;

import java.io.ByteArrayOutputStream;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.zip.Deflater;

/**
 * Deflates messages for every PacketLink of one Packets. A host sends the same message to every joiner, one link
 * after another (Main.send): it is deflated for the first, and the others are given the same bytes. What is known is
 * forgotten at the end of each frame (Packets.flush), so a level isn't held on to, and a message is known by the very
 * array it is in, so nobody may change an array between sending it to one player and to the next.
 *
 * One Deflater and one buffer serve for as long as the connections do, where each message once made its own.
 * Game thread only.
 */
final class Squeezer {
    private final Deflater deflater = new Deflater();
    private final byte[] chunk = new byte[64 * 1024];
    private final ByteArrayOutputStream out = new ByteArrayOutputStream(8 * 1024);
    private final Map<byte[], byte[]> thisFrame = new IdentityHashMap<byte[], byte[]>();

    /** The message's length unpacked (int), then the message deflated. The same array for the same message in one frame. */
    byte[] squeeze(byte[] raw) {
        byte[] known = thisFrame.get(raw);
        if (known != null) return known;
        deflater.reset();
        // What goes twenty times a second is small, and worth packing well; a level is big, and must not hold a frame up.
        deflater.setLevel(raw.length < 32 * 1024 ? Deflater.DEFAULT_COMPRESSION : Deflater.BEST_SPEED);
        deflater.setInput(raw);
        deflater.finish();
        PacketLink.putInt(chunk, 0, raw.length);
        out.reset();
        out.write(chunk, 0, 4);
        while (!deflater.finished()) out.write(chunk, 0, deflater.deflate(chunk));
        byte[] squeezed = out.toByteArray();
        thisFrame.put(raw, squeezed);
        return squeezed;
    }

    void frameOver() {
        thisFrame.clear();
    }
}
