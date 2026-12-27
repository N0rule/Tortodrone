package org.tortodrone.server.network;

import java.io.*;
import java.net.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import org.tortodrone.protocol.HandshakeCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.support.TestWire;

/** Untrusted post-login frames and object ownership, independent of game files. */
public final class SessionTest {
    public static void main(String[] args) throws Exception {
        // Match production's content-before-listen startup; ownership rejection
        // deadlines should not include first-use loading of the default scene pack.
        org.tortodrone.world.SceneRegistry.system();
        TestWire.Writer writer = new TestWire.Writer();
        byte[] creation = writer.body(out -> {
            writer.message(out, "ForwardEventRequest", 7);
            writer.type(out, TestWire.DOB + "InvocationRequestEvent");
            out.writeInt(3);
            out.writeInt(1);
            out.writeByte(5);
            out.writeBoolean(true);
            out.writeInt(5);
            out.writeShort(0);
            writer.type(out, "com.threerings.projectx.data.ProjectXCodes$KnightHeight");
            out.writeByte(2);
            writer.type(out, "com.threerings.projectx.data.ProjectXCodes$EyeType");
            out.writeByte(46);
            writer.type(out, "java.util.List");
            out.writeInt(0);
            writer.type(out, TestWire.INV + "ConfirmMarshaller");
            out.writeShort(0);
        });
        var parsed = new HandshakeCodec().sessionRequest(creation);
        var invocation = (SessionDecoder.Invocation) parsed.event();
        TestWire.check(
                invocation.method() == 5
                        && invocation.arguments().get(0) == null
                        && invocation
                                .arguments()
                                .get(1)
                                .equals(new org.tortodrone.core.wire.EnumValue(
                                        "com.threerings.projectx.data.ProjectXCodes$KnightHeight", 2))
                        && invocation.arguments().get(3).equals(List.of())
                        && ((SessionDecoder.Listener) invocation.arguments().get(4)).requestId() == 0,
                "character creation value subset");
        rejected(out -> {
            newMessage(out, "CompoundUpstreamMessage");
            out.writeBoolean(true);
            out.writeInt(129);
        });
        rejected(out -> {
            newMessage(out, "CompoundUpstreamMessage");
            out.writeBoolean(true);
            out.writeInt(-1);
        });
        rejected(out -> {
            newMessage(out, "CompoundUpstreamMessage");
            out.writeByte(2);
        });
        rejected(out -> newMessage(out, "ForwardEventRequest"));
        rejected(out -> {
            TestWire.Writer nested = new TestWire.Writer();
            for (int i = 0; i < 10; i++) {
                nested.message(out, "CompoundUpstreamMessage", i);
                out.writeBoolean(true);
                out.writeInt(1);
            }
            nested.message(out, "PingRequest", 11);
        });
        rejected(out -> {
            newMessage(out, "ForwardEventRequest");
            out.writeShort(-2);
            out.writeUTF(TestWire.DOB + "InvocationRequestEvent");
            out.writeInt(3);
            out.writeInt(1);
            out.writeByte(5);
            out.writeBoolean(true);
            out.writeInt(1);
            out.writeShort(-3);
            out.writeUTF("com.threerings.projectx.data.ProjectXCodes$EyeType");
            out.writeByte(48);
        });
        rejected(out -> {
            newMessage(out, "ForwardEventRequest");
            out.writeShort(-2);
            out.writeUTF(TestWire.DOB + "InvocationRequestEvent");
            out.writeInt(3);
            out.writeInt(1);
            out.writeByte(5);
            out.writeBoolean(true);
            out.writeInt(1);
            out.writeShort(-3);
            out.writeUTF("java.lang.Runtime"); // No reflective class loading.
        });
        ownership(1004, "receivers", "Unauthorized object mutation");
        ownership(1002, "crowns", "Unauthorized object mutation");
        duplicateReceivers();
        configReferences();
        internedReferences();
        currentEnums();
        System.out.println(
                "PASS: bounded events/batches/collections/enums, null arguments, foreign object/field mutations, duplicate receivers, config references and connection interning");
    }

    /** Current client enum counts stay decodable for character, guild, event-log and admin calls. */
    private static void currentEnums() throws Exception {
        var writer = new TestWire.Writer();
        String[] types = {
            "com.threerings.projectx.data.ProjectXCodes$EyeType",
            "com.threerings.projectx.guild.data.HallExpansion",
            "com.threerings.projectx.guild.data.HallGlobalType",
            "com.threerings.projectx.guild.data.GuildLogEntry$Category",
            "com.threerings.projectx.guild.data.GuildBagType",
            "com.threerings.projectx.client.EventLogService$EventHubEntry",
            "com.threerings.projectx.data.Achievement$Type"
        };
        int[] ordinals = {47, 11, 1, 5, 3, 4, 65};
        byte[] body = writer.body(out -> {
            writer.message(out, "ForwardEventRequest", 7);
            writer.type(out, TestWire.DOB + "InvocationRequestEvent");
            out.writeInt(3);
            out.writeInt(1);
            out.writeByte(1);
            out.writeBoolean(true);
            out.writeInt(types.length);
            for (int i = 0; i < types.length; i++) {
                writer.type(out, types[i]);
                out.writeByte(ordinals[i]);
            }
        });
        var invocation = (SessionDecoder.Invocation)
                new HandshakeCodec().sessionRequests(body).getFirst().event();
        for (int i = 0; i < types.length; i++) {
            var value =
                    (org.tortodrone.core.wire.EnumValue) invocation.arguments().get(i);
            TestWire.check(
                    value.type().equals(types[i]) && value.ordinal() == ordinals[i], "current client enum " + types[i]);
        }
    }

    /** A live connection reuses its interned config names across frames, like its class codes. */
    private static void internedReferences() throws Exception {
        TestWire.Writer writer = new TestWire.Writer();
        HandshakeCodec connection = new HandshakeCodec();
        var names = new ArrayList<String>();
        for (int code : new int[] {-1, 1}) {
            byte[] body = writer.body(out -> {
                writer.message(out, "ForwardEventRequest", 7);
                writer.type(out, TestWire.DOB + "InvocationRequestEvent");
                out.writeInt(3);
                out.writeInt(org.tortodrone.protocol.SessionCodec.ADMIN_SERVICE);
                out.writeByte(7);
                out.writeBoolean(true);
                out.writeInt(2);
                writer.type(out, "com.threerings.config.ConfigReference");
                out.writeShort(code);
                if (code < 0) out.writeUTF("Gear/Shield/Proto Shield");
                writer.type(out, "com.threerings.config.ArgumentMap");
                out.writeInt(0);
                writer.type(out, TestWire.INV + "ConfirmMarshaller");
                out.writeShort(22);
            });
            names.add(((org.tortodrone.core.wire.ConfigReference) ((SessionDecoder.Invocation)
                                    connection.sessionRequests(body).getFirst().event())
                            .arguments()
                            .get(0))
                    .name());
        }
        if (!names.get(0).equals("Gear/Shield/Proto Shield") || !names.get(0).equals(names.get(1)))
            throw new AssertionError("Interned config name not reused across frames: " + names);
        TestWire.check(true, "connection intern mapping");
    }

    /** Stock ConfigReference: interned config name plus a streamed argument map, reusing intern codes. */
    private static void configReferences() throws Exception {
        TestWire.Writer writer = new TestWire.Writer();
        byte[] body = writer.body(out -> {
            writer.message(out, "ForwardEventRequest", 7);
            writer.type(out, TestWire.DOB + "InvocationRequestEvent");
            out.writeInt(3);
            out.writeInt(org.tortodrone.protocol.SessionCodec.ADMIN_SERVICE);
            out.writeByte(7);
            out.writeBoolean(true);
            out.writeInt(3);
            writer.type(out, "com.threerings.config.ConfigReference");
            out.writeShort(-1);
            out.writeUTF("Gear/Shield/Proto Shield"); // new intern
            writer.type(out, "com.threerings.config.ArgumentMap");
            out.writeInt(1);
            out.writeShort(-2);
            out.writeUTF("Colorization"); // new intern
            writer.type(out, "java.lang.Integer");
            out.writeInt(7);
            writer.type(out, "com.threerings.config.ConfigReference");
            out.writeShort(1); // repeated interned config name
            writer.type(out, "com.threerings.config.ArgumentMap");
            out.writeInt(0);
            writer.type(out, TestWire.INV + "ConfirmMarshaller");
            out.writeShort(22);
        });
        var invocation = (SessionDecoder.Invocation)
                new HandshakeCodec().sessionRequests(body).getFirst().event();
        var arguments = invocation.arguments();
        TestWire.check(
                arguments
                        .get(0)
                        .equals(new org.tortodrone.core.wire.ConfigReference(
                                "Gear/Shield/Proto Shield", Map.of("Colorization", 7))),
                "config reference name and arguments");
        TestWire.check(
                arguments
                        .get(1)
                        .equals(new org.tortodrone.core.wire.ConfigReference("Gear/Shield/Proto Shield", Map.of())),
                "repeated interned config reference");
        TestWire.check(((SessionDecoder.Listener) arguments.get(2)).requestId() == 22, "config reference listener");
        rejected(out -> {
            TestWire.Writer nested = new TestWire.Writer();
            nested.message(out, "ForwardEventRequest", 7);
            nested.type(out, TestWire.DOB + "InvocationRequestEvent");
            out.writeInt(3);
            out.writeInt(org.tortodrone.protocol.SessionCodec.ADMIN_SERVICE);
            out.writeByte(7);
            out.writeBoolean(true);
            out.writeInt(1);
            nested.type(out, "com.threerings.config.ConfigReference");
            out.writeShort(-1);
            out.writeUTF("Gear/Shield/Proto Shield");
            nested.type(out, "com.threerings.config.ArgumentMap");
            out.writeInt(1);
            out.writeShort(0); // missing interned argument key
        });
    }

    private static void ownership(int oid, String field, String reason) throws Exception {
        sessionRejected(
                (writer, out) -> {
                    writer.message(out, "ForwardEventRequest", 1);
                    writer.type(out, TestWire.DOB + "AttributeChangedEvent");
                    out.writeInt(oid);
                    out.writeBoolean(true);
                    out.writeUTF(field);
                    out.writeShort(0);
                },
                reason);
    }

    private static void duplicateReceivers() throws Exception {
        sessionRejected(
                (writer, out) -> {
                    writer.message(out, "ForwardEventRequest", 1);
                    writer.type(out, TestWire.DOB + "CompoundEvent");
                    out.writeInt(1002);
                    writer.type(out, "com.threerings.util.StreamableArrayList");
                    out.writeInt(2);
                    for (String code : List.of("receiver-a", "receiver-b")) {
                        writer.type(out, TestWire.DOB + "EntryAddedEvent");
                        out.writeInt(1002);
                        out.writeBoolean(true);
                        out.writeUTF("receivers");
                        writer.type(out, "com.threerings.presents.client.InvocationReceiver$Registration");
                        out.writeBoolean(true);
                        out.writeUTF(code);
                        out.writeShort(0);
                    }
                },
                "Duplicate receiver ID");
    }

    private static void sessionRejected(Request operation, String reason) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            List<String> logs = new ArrayList<>();
            Future<Void> result = executor.submit(() -> {
                try (Socket socket = listener.accept()) {
                    ClientSession.run(socket, new HandshakeCodec(), 1, "127.0.0.1", listener.getLocalPort(), logs::add);
                }
                return null;
            });
            try (Socket socket = new Socket(listener.getInetAddress(), listener.getLocalPort())) {
                socket.setSoTimeout(3000);
                TestWire wire = new TestWire();
                wire.bootstrap(wire.frame(socket.getInputStream()), socket.getPort());
                TestWire.Writer writer = new TestWire.Writer();
                writer.send(socket.getOutputStream(), out -> operation.write(writer, out));
                writer.send(socket.getOutputStream(), out -> writer.message(out, "PingRequest", 30));
                var pong = wire.frame(socket.getInputStream());
                TestWire.check(
                        wire.type(pong).equals(TestWire.NET + "PongResponse") && pong.readShort() == 30,
                        "dispatch rejection keeps the session alive");
                TestWire.check(pong.readLong() > 0 && pong.readInt() >= 0, "pong timestamp");
                TestWire.end(pong);
                writer.send(socket.getOutputStream(), out -> writer.message(out, "LogoffRequest", 31));
                TestWire.check(socket.getInputStream().read() == -1, "clean logoff after rejected mutation");
            }
            result.get(3, TimeUnit.SECONDS);
            TestWire.check(
                    logs.stream().anyMatch(line -> line.equals("Request refused; reason=" + reason)),
                    "session ownership rejection reason: " + logs);
        } finally {
            executor.shutdownNow();
        }
    }

    private static void newMessage(DataOutputStream out, String type) throws IOException {
        out.writeShort(-1);
        out.writeUTF(TestWire.NET + type);
        out.writeShort(1);
    }

    private static void rejected(TestWire.Encoder encoder) throws Exception {
        byte[] body = new TestWire.Writer().body(encoder);
        try {
            new HandshakeCodec().sessionRequests(body);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Invalid session frame accepted");
    }

    @FunctionalInterface
    private interface Request {
        void write(TestWire.Writer writer, DataOutputStream out) throws IOException;
    }
}
