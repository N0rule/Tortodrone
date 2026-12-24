package org.tortodrone.server.network;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.protocol.HandshakeCodec;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.protocol.WireContext;

/**
 * The unreliable datagram stream end to end: stock framing, the MD5 digest keyed by the password
 * hash, contiguous acknowledgement with duplicate suppression, oversized fallback, and symbol
 * tables that stay independent of the reliable stream.
 */
public final class DatagramTransportTest {
    private static final String NET = "com.threerings.presents.net.";

    public static void main(String[] args) throws Exception {
        symbolConfirmation();
        upstreamDecoding();
        endToEnd();
        System.out.println("DatagramTransportTest PASS");
    }

    private static void symbolConfirmation() throws Exception {
        var codec = new SessionCodec(ItemCatalog.starter(), WireContext.datagram());
        byte[] first = pong(codec, 1, (short) 3);
        check(
                typeCode(first) == -1 && mapping(first).equals(NET + "PongResponse"),
                "first datagram introduces the class");
        byte[] second = pong(codec, 2, (short) 4);
        check(typeCode(second) == -1, "unacknowledged class is repeated");
        codec.acknowledgeDatagram(2);
        byte[] third = pong(codec, 3, (short) 5);
        check(typeCode(third) == 1, "acknowledged class reuses its code");

        // An ack names the highest decoded datagram. Datagram 1 was lost, so confirming it
        // would claim the client knows a name it never saw.
        var skipped = new SessionCodec(ItemCatalog.starter(), WireContext.datagram());
        byte[] lost = pong(skipped, 1, (short) 6);
        check(typeCode(lost) == -1, "lost datagram introduces its class");
        skipped.acknowledgeDatagram(2);
        byte[] afterGap = pong(skipped, 3, (short) 7);
        check(typeCode(afterGap) == -1, "skipped mapping is not confirmed");

        var strings = new SessionCodec(ItemCatalog.starter(), WireContext.datagram());
        strings.beginDatagram(1);
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        strings.context().intern(out, "repeated");
        strings.context().intern(out, "repeated");
        strings.endDatagram();
        var body = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        check(body.readShort() == -1 && body.readUTF().equals("repeated"), "first intern carries its name");
        check(body.readShort() == 1, "repeated intern inside one datagram reuses the code");
    }

    private static void upstreamDecoding() throws Exception {
        var decoder = SessionDecoder.datagram();
        byte[] body = inputEvent();
        List<HandshakeCodec.SessionRequest> requests = decoder.decodeDatagram(body);
        check(requests.size() == 1 && requests.get(0).type().equals("ForwardEventRequest"), "datagram request type");
        check(
                requests.get(0).event() instanceof SessionDecoder.Input input
                        && input.oid() == 77
                        && input.acknowledge() == 9
                        && input.smoothedTime() == 1234
                        && input.frames().size() == 1
                        && input.frames().get(0).timestamp() == 1234
                        && input.frames().get(0).rotation() == 0.5f
                        && input.frames().get(0).direction() == -0.25f
                        && input.frames().get(0).flags() == 3,
                "datagram input payload");
        // A lost acknowledgement makes the client re-send the same name at the same code.
        check(
                decoder.decodeDatagram(body).get(0).event() instanceof SessionDecoder.Input,
                "repeated mapping is accepted");
        // The element budget must reset per datagram; one decoder lives for the whole connection.
        for (int i = 0; i < 1_100; i++) decoder.decodeDatagram(body);
        expectFailure(
                () -> decoder.decodeDatagram(conflictingMapping()), "a different name at a used code is rejected");
        expectFailure(
                () -> SessionDecoder.datagram().decodeDatagram(unknownMapping()),
                "an unknown positive mapping is rejected");
    }

    private static void endToEnd() throws Exception {
        DatagramEndpoint endpoint = DatagramEndpoint.bind(InetAddress.getLoopbackAddress(), 0, message -> {});
        try (endpoint;
                DatagramSocket client =
                        new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))) {
            client.setSoTimeout(1_000);
            byte[] secret = "password-hash".getBytes(StandardCharsets.UTF_8);
            var peer = new DatagramPeer(endpoint, 77, secret, new CharacterStore(), message -> {});
            endpoint.register(peer);
            peer.enable();
            var destination = new InetSocketAddress(InetAddress.getLoopbackAddress(), endpoint.port());

            send(client, destination, 77, secret, 1, 0, (short) 11, false);
            expectNoDatagram(client, "a datagram without the account digest is ignored");

            send(client, destination, 77, secret, 1, 0, (short) 11, true);
            byte[] pong = receive(client);
            check(sequence(pong) == 1 && acknowledged(pong) == 1, "first pong framing");
            checkPong(pong, 11);

            check(!peer.send(codec -> new byte[2_000]), "oversized datagram falls back to TCP");
            check(peer.send(codec -> codec.pongBody((short) 12, System.currentTimeMillis())), "small datagram sent");
            pong = receive(client);
            check(sequence(pong) == 2 && acknowledged(pong) == 1, "aborted datagram does not consume a sequence");
            checkPong(pong, 12);

            send(client, destination, 77, secret, 1, 0, (short) 11, true);
            expectNoDatagram(client, "a repeated datagram is suppressed");

            send(client, destination, 77, secret, 3, 0, (short) 13, true);
            pong = receive(client);
            check(sequence(pong) == 3 && acknowledged(pong) == 1, "a gap leaves the acknowledgement behind");
            checkPong(pong, 13);

            send(client, destination, 77, secret, 2, 0, (short) 14, true);
            pong = receive(client);
            check(sequence(pong) == 4 && acknowledged(pong) == 3, "filling the gap advances the acknowledgement");
            checkPong(pong, 14);

            endpoint.unregister(peer);
            peer.close();
        }
    }

    private static byte[] pong(SessionCodec codec, int sequence, short messageId) throws Exception {
        codec.beginDatagram(sequence);
        byte[] body = codec.pongBody(messageId, 1_000);
        codec.endDatagram();
        return body;
    }

    private static byte[] inputEvent() throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeShort(-5);
        out.writeUTF(NET + "ForwardEventRequest");
        out.writeShort(42);
        out.writeShort(-7);
        out.writeUTF("com.threerings.tudey.data.InputEnqueueEvent");
        out.writeInt(77);
        out.writeInt(9);
        out.writeInt(1234);
        out.writeShort(-9);
        out.writeUTF("[Lcom.threerings.tudey.data.InputFrame;");
        out.writeInt(1);
        out.writeShort(-11);
        out.writeUTF("com.threerings.tudey.data.InputFrame");
        out.writeInt(1234);
        out.writeFloat(0.5f);
        out.writeFloat(-0.25f);
        out.writeInt(3);
        return bytes.toByteArray();
    }

    private static byte[] conflictingMapping() throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeShort(-5);
        out.writeUTF(NET + "LogoffRequest");
        out.writeShort(1);
        return bytes.toByteArray();
    }

    private static byte[] unknownMapping() {
        return new byte[] {0, 9, 0, 1};
    }

    private static void send(
            DatagramSocket client,
            InetSocketAddress destination,
            int oid,
            byte[] secret,
            int sequence,
            int acknowledge,
            short messageId,
            boolean valid)
            throws Exception {
        byte[] request = request(messageId);
        ByteBuffer packet = ByteBuffer.allocate(20 + request.length);
        packet.putInt(oid).put(new byte[8]).putInt(sequence).putInt(acknowledge).put(request);
        byte[] data = packet.array();
        if (valid) {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            md5.update(data, 12, data.length - 12);
            md5.update(secret);
            byte[] digest = md5.digest();
            System.arraycopy(digest, 0, data, 4, 8);
        }
        client.send(new DatagramPacket(data, data.length, destination));
    }

    private static byte[] request(short messageId) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeShort(-1);
        out.writeUTF(NET + "PingRequest");
        out.writeShort(messageId);
        return bytes.toByteArray();
    }

    private static byte[] receive(DatagramSocket client) throws Exception {
        byte[] buffer = new byte[1_450];
        var packet = new DatagramPacket(buffer, buffer.length);
        client.receive(packet);
        return Arrays.copyOf(buffer, packet.getLength());
    }

    private static void expectNoDatagram(DatagramSocket client, String message) throws Exception {
        int previous = client.getSoTimeout();
        client.setSoTimeout(250);
        try {
            client.receive(new DatagramPacket(new byte[1_450], 1_450));
            throw new AssertionError(message);
        } catch (SocketTimeoutException expected) {
            // No reply is the intended behavior.
        } finally {
            client.setSoTimeout(previous);
        }
    }

    private static int sequence(byte[] packet) {
        return ByteBuffer.wrap(packet).getInt(0);
    }

    private static int acknowledged(byte[] packet) {
        return ByteBuffer.wrap(packet).getInt(4);
    }

    private static void checkPong(byte[] packet, int messageId) throws Exception {
        var body = new DataInputStream(new ByteArrayInputStream(packet, 8, packet.length - 8));
        check(body.readShort() == -1, "pong introduces its class");
        check(body.readUTF().equals(NET + "PongResponse"), "pong class");
        check(body.readShort() == messageId, "pong correlation");
        check(body.readLong() > 0, "pong time");
        check(body.readInt() >= 0 && body.available() == 0, "pong delay and boundary");
    }

    /** The first short of a body, without disturbing symbol tables. */
    private static int typeCode(byte[] body) {
        return ByteBuffer.wrap(body).getShort(0);
    }

    private static String mapping(byte[] body) throws Exception {
        var in = new DataInputStream(new ByteArrayInputStream(body, 2, body.length - 2));
        return in.readUTF();
    }

    private static void expectFailure(Operation operation, String message) throws Exception {
        try {
            operation.run();
        } catch (java.io.IOException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    @FunctionalInterface
    private interface Operation {
        void run() throws Exception;
    }
}
