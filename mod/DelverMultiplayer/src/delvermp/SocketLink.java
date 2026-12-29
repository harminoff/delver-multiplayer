package delvermp;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * A Link over a TCP socket. Reading and writing happen on two threads of its own, so the game's thread never
 * waits on the network. On the wire a message is its length (type and body together), its type, then its body.
 */
final class SocketLink extends Link {
    private final Socket socket;
    private final ConcurrentLinkedQueue<Message> received = new ConcurrentLinkedQueue<Message>();
    private final LinkedBlockingQueue<Message> toSend = new LinkedBlockingQueue<Message>();
    private volatile boolean open = true;

    SocketLink(Socket socket) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        final DataInputStream in = new DataInputStream(socket.getInputStream());
        // Buffered, so a message goes as one piece: unbuffered, each byte of its length went as a packet of its own.
        final DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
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
                        wireIn += 4 + length;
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
                        wireOut += 5 + next.body.length;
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

    @Override
    void send(byte type, byte[] body) {
        if (!open) return;
        count(type, body.length);
        toSend.add(new Message(type, body));
    }

    @Override
    int waiting() {
        return toSend.size();
    }

    @Override
    Message poll() {
        return received.poll();
    }

    @Override
    boolean open() {
        return open;
    }

    @Override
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

    @Override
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

    @Override
    String carrierName() {
        return "by socket";
    }
}
