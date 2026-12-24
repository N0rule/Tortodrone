package org.tortodrone.server.network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * One UDP socket shared by every connection. The stock client keeps a datagram stream beside
 * its reliable Presents stream for movement and scene deltas; this endpoint receives those
 * datagrams, authenticates them by connection, and hands them to the owning {@link DatagramPeer}.
 *
 * <p>Datagrams are never trusted for identity: the connection is selected by the connection id
 * the client received in its bootstrap (the same value the stock client writes there), and the
 * payload must match an MD5 digest keyed by the account's password hash. The socket is bound to
 * the same numeric port as the game TCP listener (TCP and UDP port spaces are independent); if
 * that port is unavailable the server keeps running over TCP and simply advertises no datagram
 * endpoint.
 */
public final class DatagramEndpoint implements AutoCloseable {
    /** The stock client refuses to send a datagram above this size. */
    static final int MAX_DATAGRAM = 1450;

    private final DatagramSocket socket;
    private final Consumer<String> warn;
    private final ConcurrentHashMap<Integer, DatagramPeer> peers = new ConcurrentHashMap<>();
    private final Thread receiver;
    private volatile boolean closed;

    private DatagramEndpoint(DatagramSocket socket, Consumer<String> warn) {
        this.socket = socket;
        this.warn = warn;
        this.receiver = new Thread(this::receive, "DatagramEndpoint");
        this.receiver.setDaemon(true);
        this.receiver.start();
    }

    public static DatagramEndpoint bind(InetAddress address, int port, Consumer<String> warn) throws IOException {
        DatagramSocket socket = new DatagramSocket(null);
        try {
            socket.bind(new InetSocketAddress(address, port));
            return new DatagramEndpoint(socket, warn);
        } catch (IOException | RuntimeException failure) {
            socket.close();
            throw failure;
        }
    }

    int port() {
        return socket.getLocalPort();
    }

    void register(DatagramPeer peer) {
        peers.put(peer.connectionId(), peer);
    }

    void unregister(DatagramPeer peer) {
        peers.remove(peer.connectionId(), peer);
    }

    void send(byte[] packet, InetSocketAddress destination) throws IOException {
        socket.send(new DatagramPacket(packet, packet.length, destination));
    }

    private void receive() {
        byte[] buffer = new byte[MAX_DATAGRAM];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        while (!closed) {
            try {
                packet.setLength(buffer.length);
                socket.receive(packet);
                int length = packet.getLength();
                if (length < 16 || length > MAX_DATAGRAM) continue;
                int connectionId = ((buffer[0] & 0xff) << 24)
                        | ((buffer[1] & 0xff) << 16)
                        | ((buffer[2] & 0xff) << 8)
                        | (buffer[3] & 0xff);
                DatagramPeer peer = peers.get(connectionId);
                if (peer != null && packet.getSocketAddress() instanceof InetSocketAddress source)
                    peer.receive(buffer, length, source);
            } catch (java.net.SocketException stopped) {
                if (!closed) warn.accept("Datagram socket failed: " + stopped.getMessage());
                return;
            } catch (IOException failure) {
                if (closed) return;
                warn.accept("Datagram receive failed: " + failure.getMessage());
            } catch (RuntimeException failure) {
                // One malformed packet must never stop the shared reader.
                warn.accept("Datagram handling failed: " + failure);
            }
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        socket.close();
        try {
            receiver.join(1000);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
