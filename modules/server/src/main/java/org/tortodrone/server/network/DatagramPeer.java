package org.tortodrone.server.network;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.protocol.HandshakeCodec;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;

/**
 * The unreliable datagram stream of one authenticated connection.
 *
 * <p>Wire layout is the stock one. Upstream: {@code int connectionId, byte[8] digest, int sequence,
 * int acknowledge, message}; the digest is MD5 over the bytes after the digest followed by the
 * UTF-8 password hash, so only the authenticated account can move its own knight. Downstream:
 * {@code int sequence, int acknowledge, message}, with no per-message length.
 *
 * <p>Class and string mappings on this stream are separate from the TCP stream and start empty.
 * Until an acknowledgement proves the client decoded a name, it is written again on every
 * datagram that needs it, so a lost datagram cannot leave the client's table out of step.
 */
final class DatagramPeer implements AutoCloseable {
    private static final int DIGEST_BYTES = 8;
    private static final int HEADER_BYTES = 8; // downstream sequence + acknowledge
    private static final int UPSTREAM_HEADER = 4 + DIGEST_BYTES + HEADER_BYTES;

    @FunctionalInterface
    interface InputSink {
        void input(SessionDecoder.Input input) throws IOException;
    }

    @FunctionalInterface
    interface Encoder {
        byte[] encode(SessionCodec codec) throws IOException;
    }

    private final DatagramEndpoint endpoint;
    private final int connectionId;
    private final byte[] secret;
    private final SessionLog log;
    private final SessionCodec codec;
    private final SessionDecoder decoder = SessionDecoder.datagram();
    private final MessageDigest md5;

    private final Object lock = new Object();
    private final Object digestLock = new Object();
    private final java.util.TreeSet<Integer> pending = new java.util.TreeSet<>();
    private InetSocketAddress remote;
    private int sequence;
    private int acknowledge;
    private boolean enabled;
    private boolean closed;
    private volatile InputSink inputs;
    private int rejected;

    DatagramPeer(
            DatagramEndpoint endpoint, int connectionId, byte[] secret, CharacterStore characters, SessionLog log) {
        this.endpoint = endpoint;
        this.connectionId = connectionId;
        this.secret = secret.clone();
        this.codec = new SessionCodec(characters.catalog(), org.tortodrone.protocol.WireContext.datagram());
        this.log = log;
        try {
            md5 = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("MD5 is required by the stock datagram protocol", unavailable);
        }
    }

    int connectionId() {
        return connectionId;
    }

    void attach(InputSink sink) {
        inputs = sink;
    }

    /** Called when the client confirms its datagram probe with TransmitDatagramsRequest. */
    void enable() {
        synchronized (lock) {
            if (closed || enabled) return;
            enabled = true;
        }
        log.debug("Datagram transport enabled; connectionId=" + connectionId);
    }

    boolean enabled() {
        synchronized (lock) {
            return enabled && !closed && remote != null;
        }
    }

    /**
     * Encode and send one unreliable message. Returns false when the message was not sent, so
     * the caller can fall back to the reliable stream. Symbols written by an unsent message are
     * forgotten; the next datagram writes their names again.
     */
    boolean send(Encoder encoder) {
        synchronized (lock) {
            if (closed || !enabled || remote == null) return false;
            int next = sequence + 1;
            codec.beginDatagram(next);
            byte[] body;
            try {
                body = encoder.encode(codec);
            } catch (IOException | RuntimeException failure) {
                codec.abortDatagram();
                log.debug("Datagram encode failed; falling back to TCP: " + failure.getMessage());
                return false;
            }
            if (body.length == 0 || body.length + HEADER_BYTES > DatagramEndpoint.MAX_DATAGRAM) {
                codec.abortDatagram();
                return false;
            }
            ByteBuffer packet = ByteBuffer.allocate(HEADER_BYTES + body.length);
            packet.putInt(next).putInt(acknowledge).put(body);
            try {
                endpoint.send(packet.array(), remote);
            } catch (IOException failure) {
                codec.abortDatagram();
                log.debug("Datagram send failed; falling back to TCP: " + failure.getMessage());
                return false;
            }
            codec.endDatagram();
            sequence = next;
            return true;
        }
    }

    void receive(byte[] packet, int length, InetSocketAddress source) {
        if (length < UPSTREAM_HEADER) return;
        byte[] expected;
        synchronized (digestLock) {
            md5.reset();
            md5.update(packet, 12, length - 12);
            md5.update(secret);
            expected = md5.digest();
        }
        if (!MessageDigest.isEqual(
                Arrays.copyOf(expected, DIGEST_BYTES), Arrays.copyOfRange(packet, 4, 4 + DIGEST_BYTES))) {
            reject("Datagram digest rejected from " + source);
            return;
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet, 12, length - 12));
        int incoming;
        int acknowledged;
        try {
            incoming = in.readInt();
            acknowledged = in.readInt();
        } catch (IOException malformed) {
            return;
        }
        byte[] body = Arrays.copyOfRange(packet, 20, length);
        List<HandshakeCodec.SessionRequest> requests;
        try {
            requests = decoder.decodeDatagram(body);
        } catch (IOException | RuntimeException rejected) {
            reject("Datagram message rejected: " + rejected.getMessage());
            return;
        }
        synchronized (lock) {
            if (closed || incoming <= acknowledge || pending.contains(incoming)) return;
            remote = source;
            codec.acknowledgeDatagram(acknowledged);
            if (incoming == acknowledge + 1) {
                acknowledge = incoming;
                while (pending.remove(acknowledge + 1)) acknowledge++;
            } else {
                // Acknowledge only contiguous datagrams: a gap means an earlier mapping may
                // still be unknown, and claiming it would stop the client repeating those names.
                if (pending.size() >= 64) return;
                pending.add(incoming);
            }
        }
        long now = System.currentTimeMillis();
        for (HandshakeCodec.SessionRequest request : requests) {
            if (request.type().equals("PingRequest")) {
                pong(request.messageId(), now);
            } else if (request.event() instanceof SessionDecoder.Input input) {
                InputSink sink = inputs;
                if (sink == null) continue;
                try {
                    sink.input(input);
                } catch (IOException | RuntimeException rejected) {
                    reject("Datagram input rejected: " + rejected.getMessage());
                }
            } else {
                reject("Unsupported datagram message " + request.type());
            }
        }
    }

    private void pong(short messageId, long receivedAt) {
        synchronized (lock) {
            if (closed || remote == null) return;
            int next = sequence + 1;
            codec.beginDatagram(next);
            byte[] body;
            try {
                body = codec.pongBody(messageId, receivedAt);
            } catch (IOException failure) {
                codec.abortDatagram();
                return;
            }
            ByteBuffer packet = ByteBuffer.allocate(HEADER_BYTES + body.length);
            packet.putInt(next).putInt(acknowledge).put(body);
            try {
                endpoint.send(packet.array(), remote);
            } catch (IOException failure) {
                codec.abortDatagram();
                return;
            }
            codec.endDatagram();
            sequence = next;
        }
    }

    private void reject(String message) {
        if (++rejected <= 5 || rejected % 1000 == 0)
            log.debug(message + "; connectionId=" + connectionId + "; count=" + rejected);
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
        }
        synchronized (digestLock) {
            Arrays.fill(secret, (byte) 0);
        }
        inputs = null;
    }
}
