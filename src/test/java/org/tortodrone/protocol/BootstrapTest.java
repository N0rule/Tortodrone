package org.tortodrone.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import org.tortodrone.support.TestWire;

/** Independent structural checks for the verified session wire subset. */
public final class BootstrapTest {
    private static final String PREFIX = "com.threerings.presents.net.";

    public static void main(String[] args) throws Exception {
        org.tortodrone.world.SceneRegistry.install(org.tortodrone.world.SceneRegistry.system());
        HandshakeCodec incoming = new HandshakeCodec();
        byte[] ping = request(-1, "PingRequest", (short) 3, null);
        var parsed = incoming.sessionRequest(ping);
        check(parsed.type().equals("PingRequest") && parsed.messageId() == 3, "ping request");
        var reused = incoming.sessionRequest(request(1, null, (short) 4, null));
        check(reused.type().equals("PingRequest") && reused.messageId() == 4, "reused incoming mapping");
        var subscription = incoming.sessionRequest(request(-2, "SubscribeRequest", (short) 5, 123));
        check(subscription.objectId() == 123 && subscription.type().equals("SubscribeRequest"), "object subscription");
        expectFailure(() -> incoming.sessionRequest(request(2, null, (short) 6, 0)));
        expectFailure(() -> new HandshakeCodec().sessionRequest(Arrays.copyOf(ping, ping.length + 8)));
        byte[] truncated = request(-1, "SubscribeRequest", (short) 1, 123);
        expectFailure(() -> new HandshakeCodec().sessionRequest(Arrays.copyOf(truncated, truncated.length - 1)));
        expectFailure(() -> new HandshakeCodec().sessionRequest(request(1, null, (short) 1, null)));
        expectFailure(() -> new HandshakeCodec().sessionRequest(request(-2, "PingRequest", (short) 1, null)));
        expectFailure(() -> new HandshakeCodec().sessionRequest(request(-1, "UnimplementedRequest", (short) 1, null)));
        var unsubscribe = incoming.sessionRequest(request(-3, "UnsubscribeRequest", (short) 7, 123));
        check(unsubscribe.objectId() == 123 && unsubscribe.type().equals("UnsubscribeRequest"), "unsubscribe request");
        var logoff = incoming.sessionRequest(request(-4, "LogoffRequest", (short) 8, null));
        check(logoff.type().equals("LogoffRequest"), "logoff request");

        SessionCodec outgoing = new SessionCodec();
        TestWire wire = new TestWire();
        check(
                wire.bootstrap(input(outgoing.bootstrap(101, 201, "192.0.2.10", 47624)), 47624) == 201,
                "bootstrap identity");
        check(
                wire.bootstrap(
                                input(outgoing.bootstrap(102, 202, "192.0.2.10", 47624, new int[] {47625})),
                                47624,
                                null,
                                new int[] {47625})
                        == 202,
                "bootstrap advertises its datagram endpoint");
        long received = System.currentTimeMillis() - 10;
        DataInputStream pong = input(outgoing.pong((short) 9, received));
        check(wire.type(pong).equals(PREFIX + "PongResponse"), "first pong mapping");
        check(pong.readShort() == 9, "pong correlation");
        long packed = pong.readLong();
        check(
                packed >= received && pong.readInt() == packed - received && pong.available() == 0,
                "pong time and processing delay");
        pong = input(outgoing.pong((short) 10, received));
        check(wire.type(pong).equals(PREFIX + "PongResponse") && pong.readShort() == 10, "repeated pong mapping");
        DataInputStream failure = input(outgoing.subscriptionFailure((short) 11, 201, "unavailable"));
        check(wire.type(failure).equals(PREFIX + "FailureResponse"), "failure mapping");
        check(
                failure.readShort() == 11
                        && failure.readInt() == 201
                        && failure.readBoolean()
                        && failure.readUTF().equals("unavailable")
                        && failure.available() == 0,
                "subscription failure fields");
        DataInputStream unsub = input(outgoing.unsubscribe((short) 12, 201));
        check(wire.type(unsub).equals(PREFIX + "UnsubscribeResponse"), "unsubscribe response mapping");
        check(
                unsub.readShort() == 12 && unsub.readInt() == 201 && unsub.available() == 0,
                "unsubscribe response fields");
        var player = wire.snapshot(input(outgoing.player((short) 13, 201, 1, "test-player")), (short) 13, 201);
        check(
                player.get("username").equals("test-player")
                        && player.get("playerId").equals(1)
                        && player.get("availableKnights").equals(java.util.List.of())
                        && player.get("queuePosition").equals(0),
                "empty player roster");
        var server = wire.snapshot(input(outgoing.server((short) 14)), (short) 14, 1);
        check(
                server.get("towns").equals(java.util.List.of())
                        && server.get("spamwords").equals(java.util.List.of()),
                "server schema");
        var interiorServer = wire.snapshot(input(outgoing.server((short) 17, true)), (short) 17, 1);
        var gates = (java.util.List<?>) interiorServer.get("gates");
        var tutorial = org.tortodrone.world.SceneRegistry.system().tutorial();
        var registry = org.tortodrone.world.SceneRegistry.system();
        var available = registry.availableGates();
        check(gates.size() == 1 + (tutorial == null ? 0 : 1) + 1 + available.size(), "solo interior render transport");
        // A dobj DSet is binary-searched, so entries arrive sorted by gate id;
        // assert by id instead of by position.
        var gate = gateById(gates, 0);
        var transportWheels = gate == null ? null : (java.util.List<?>) gate.get("_wheels");
        check(
                gate != null
                        && transportWheels != null
                        && transportWheels.size() == 1
                        && gate.get("_destId").equals(0)
                        && !gate.get("_icon").equals(""),
                "interior transport exposes no dungeon destination but a town wedge the party row can draw");
        if (tutorial != null) {
            var tutorialGate = gateById(gates, org.tortodrone.core.mission.TutorialRoute.GATE);
            check(
                    tutorialGate != null
                            && ((java.util.List<?>) tutorialGate.get("_wheels")).size() == 1
                            && tutorialGate.get("_tokens").equals(9)
                            && tutorialGate
                                    .get("_colorizations")
                                    .equals(java.util.List.of(
                                            java.util.Map.of("colorization", 544),
                                            java.util.Map.of("colorization", 799)))
                            && ((java.util.List<?>) tutorialGate.get("_wheels"))
                                    .stream()
                                            .allMatch(w -> ((java.util.Map<?, ?>) w)
                                                    .get("start")
                                                    .equals(1798416000000L)),
                    "tutorial transport gate keeps its colors, tokens and latest wheel start");
        }
        var shared = available.stream()
                .filter(g -> g.kind() != org.tortodrone.core.mission.MissionGates.Kind.MISSION)
                .toList();
        check(
                shared.size() == 23
                        && available.stream()
                                .noneMatch(g -> g.kind() != org.tortodrone.core.mission.MissionGates.Kind.MISSION
                                        && (g.gateId() == 397 || g.ownerKnightId() != 0)),
                "the bootstrap advertises 23 shared generic/rotating gates without the tutorial or owner gate");
        var missionAvailable = available.stream()
                .filter(g -> g.kind() == org.tortodrone.core.mission.MissionGates.Kind.MISSION)
                .toList();
        if (!missionAvailable.isEmpty()) {
            var lastMission = missionAvailable.getLast();
            var missionGate = gateById(gates, lastMission.gateId());
            check(
                    missionGate != null
                            && missionGate.get("_name").equals("%mission:m." + lastMission.missionId())
                            && ((java.util.List<?>) missionGate.get("_wheels")).size()
                                    == lastMission.wheels().size(),
                    "imported mission gate transport");
        }
        var sharedRotating = gateById(gates, 3312);
        var sharedRotatingWheels = sharedRotating == null ? null : (java.util.List<?>) sharedRotating.get("_wheels");
        check(
                sharedRotating != null
                        && sharedRotating.get("@").equals("com.threerings.projectx.dungeon.data.RotatingGateSummary")
                        && sharedRotating
                                .get("_colorizations")
                                .equals(java.util.List.of(
                                        java.util.Map.of("clazz", 2, "hue", 0.225f, "saturation", 0.0f, "value", -0.3f),
                                        java.util.Map.of(
                                                "clazz", 3, "hue", 0.11f, "saturation", 0.0f, "value", 0.065f)))
                        && sharedRotating
                                .get("themes")
                                .equals(java.util.List.of("FIEND", "FIRE", "UNDEAD", "FREEZE", "UNDEAD", "FIRE"))
                        && sharedRotatingWheels != null
                        && sharedRotatingWheels.size() == 30
                        && sharedRotatingWheels.stream()
                                .anyMatch(w ->
                                        ((java.util.Map<?, ?>) w).get("kind").equals("RANDOM")),
                "shared rotating gate transport keeps custom colors, themes, Random wheels and all 30 floors");
        var sharedGeneric = gateById(gates, 201);
        check(
                sharedGeneric != null
                        && sharedGeneric.get("@").equals("com.threerings.projectx.dungeon.data.GateSummary")
                        && sharedGeneric.get("_colorizations").equals(java.util.List.of()),
                "shared generic gate transport keeps its empty colorizations and base class");
        var opening = gateById(gates, 398);
        var openingWheels = opening == null ? null : (java.util.List<?>) opening.get("_wheels");
        check(
                opening != null
                        && opening.get("@").equals("com.threerings.projectx.dungeon.data.MissionGateSummary")
                        && opening.get("_prestigeId") == null
                        && openingWheels != null
                        && openingWheels.size() == 2
                        && openingWheels.stream()
                                .allMatch(w ->
                                        ((java.util.Map<?, ?>) w).get("start").equals(1798416000000L))
                        && openingWheels.stream()
                                .flatMap(w -> ((java.util.List<?>) ((java.util.Map<?, ?>) w).get("wedges")).stream())
                                .allMatch(w -> ((java.util.Map<?, ?>) w)
                                                .get("colors")
                                                .equals(java.util.List.of(
                                                        java.util.Map.of("colorization", 533),
                                                        java.util.Map.of("colorization", 795)))
                                        || ((java.util.Map<?, ?>) w)
                                                .get("colors")
                                                .equals(java.util.List.of(
                                                        java.util.Map.of("colorization", 524),
                                                        java.util.Map.of("colorization", 779)))),
                "opening Generator gate transport keeps its latest wedge colors, start and null prestige");
        var rotating = gateById(gates, 313);
        var rotatingWheels = rotating == null ? null : (java.util.List<?>) rotating.get("_wheels");
        var rotatingLast = rotatingWheels != null && rotatingWheels.size() == 4 ? rotatingWheels.get(3) : null;
        var rotatingWedges = rotatingLast instanceof java.util.Map<?, ?> wheel ? wheel.get("wedges") : null;
        var rotatingLengths = rotatingLast instanceof java.util.Map<?, ?> wheel ? wheel.get("lengths") : null;
        check(
                rotating != null
                        && rotating.get("_name").equals("%mission:m.beyond_axes_of_evil")
                        && rotatingLast instanceof java.util.Map<?, ?> wheel
                        && wheel.get("skip").equals(0)
                        && wheel.get("start").equals(1798416000000L)
                        && rotatingWedges instanceof java.util.List<?> wedges
                        && wedges.size() == 2
                        && wedges.stream().allMatch(w -> ((java.util.Map<?, ?>) w).containsKey("colors"))
                        && rotatingLengths instanceof java.util.List<?> lengths
                        && lengths.size() == 2
                        && wheel.get("velocity").equals(0.017453292f),
                "multi-wedge mission gate transport keeps every wheel, wedge, colors and latest start");
        var synthetic = new org.tortodrone.core.mission.MissionGates.Gate(
                org.tortodrone.core.mission.MissionGates.Kind.GENERIC,
                "1481",
                "",
                1481,
                "~Mtax's Gate (#1481)",
                "pawn",
                java.util.List.of(),
                "~",
                0,
                0,
                0,
                0,
                6852255,
                0,
                java.util.List.of(new org.tortodrone.core.mission.MissionGates.Wheel(
                        0,
                        0f,
                        1798416000000L,
                        java.util.List.of((float) (2 * Math.PI)),
                        java.util.List.of(new org.tortodrone.core.mission.MissionGates.Wedge.Test()))),
                null,
                java.util.List.of());
        var gateOut = new ByteArrayOutputStream();
        new GateWire(new WireContext(), org.tortodrone.core.character.ItemCatalog.starter())
                .gate(new DataOutputStream(gateOut), synthetic);
        var syntheticWire = new TestWire();
        var syntheticGate = (java.util.Map<?, ?>)
                syntheticWire.object(new DataInputStream(new ByteArrayInputStream(gateOut.toByteArray())));
        var syntheticWheels = (java.util.List<?>) syntheticGate.get("_wheels");
        var syntheticWheel = (java.util.Map<?, ?>) syntheticWheels.getFirst();
        var syntheticWedges = (java.util.List<?>) syntheticWheel.get("wedges");
        check(
                syntheticGate.get("@").equals("com.threerings.projectx.dungeon.data.GateSummary")
                        && syntheticGate.get("_ownerKnightId").equals(6852255)
                        && syntheticWheel.get("kind").equals("CONSTANT")
                        && syntheticWedges.size() == 1
                        && ((java.util.Map<?, ?>) syntheticWedges.getFirst())
                                .get("type")
                                .equals("TEST"),
                "generic owner gate transport keeps the observed Test wedge shape");
        var config = wire.snapshot(input(outgoing.configuration((short) 15)), (short) 15, 2);
        check(
                config.get("dconfigService") == null && config.get("removed").equals(java.util.List.of()),
                "configuration schema");
        var missionWire = new TestWire();
        DataInputStream missionObject = missionWire.frame(new SessionCodec().missionObject((short) 18));
        check(
                missionWire.type(missionObject).equals(PREFIX + "ObjectResponse")
                        && missionObject.readShort() == 18
                        && missionWire.type(missionObject).equals("com.threerings.projectx.mission.data.MissionObject")
                        && missionObject.readInt() == SessionCodec.MISSION_OID
                        && missionObject.available() == 0,
                "served MissionObject has no fields after its object id");
        player = wire.snapshot(
                input(outgoing.player((short) 16, 201, 1, "test-player", java.util.Map.of("test-receiver", (short) 0))),
                (short) 16,
                201);
        check(
                player.get("receivers")
                        .equals(java.util.List.of(java.util.Map.of("code", "test-receiver", "id", (short) 0))),
                "zero-based receiver snapshot");
        // Role and inspection changes must keep the native notification HUD usable.
        for (boolean gm : new boolean[] {true, false})
            for (boolean hidden : new boolean[] {true, false}) {
                DataInputStream flags = input(outgoing.playerFlags(201, gm, hidden));
                check(
                        wire.type(flags).equals(PREFIX + "EventNotification") && flags.readShort() == -1,
                        "player flags event envelope");
                check(
                        wire.type(flags).equals(TestWire.DOB + "CompoundEvent")
                                && flags.readInt() == 201
                                && wire.type(flags).equals("com.threerings.util.StreamableArrayList")
                                && flags.readInt() == 2,
                        "atomic flags and token update");
                check(
                        wire.type(flags).equals(TestWire.DOB + "AttributeChangedEvent")
                                && flags.readInt() == 201
                                && wire.string(flags).equals("flags"),
                        "player flags attribute");
                check(
                        wire.object(flags).equals(32 | (gm ? 256 : 0) | (hidden ? 1024 : 0)),
                        "notification HUD flag survives role/privacy changes without granting another role");
                check(
                        wire.type(flags).equals(TestWire.DOB + "AttributeChangedEvent")
                                && flags.readInt() == 201
                                && wire.string(flags).equals("tokens")
                                && wire.object(flags).equals(gm ? 9 : 0)
                                && flags.available() == 0,
                        "staff tokens stay independent of the notification HUD");
            }
        expectFailure(() -> new SessionCodec().bootstrap(0, 1, "127.0.0.1", 47624));
        expectFailure(() -> new SessionCodec().bootstrap(1, 1, "127.0.0.1", 47624, new int[] {0}));
        expectFailure(
                () -> new SessionCodec().bootstrap(1, 1, "127.0.0.1", 47624, new int[] {1, 2, 3, 4, 5, 6, 7, 8, 9}));
        System.out.println(
                "PASS: bootstrap services, complete player/server/configuration schemas, persistent mappings, ping/pong, malformed messages");
    }

    private static DataInputStream input(byte[] frame) throws IOException {
        return new DataInputStream(new ByteArrayInputStream(HandshakeCodec.readFrame(new ByteArrayInputStream(frame))));
    }

    private static java.util.Map<?, ?> gateById(java.util.List<?> gates, int id) {
        for (var candidate : gates)
            if (((java.util.Map<?, ?>) candidate).get("_gateId").equals(id)) return (java.util.Map<?, ?>) candidate;
        return null;
    }

    private static byte[] request(int type, String name, short id, Integer objectId) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(body);
        out.writeShort(type);
        if (type < 0) out.writeUTF(PREFIX + name);
        out.writeShort(id);
        if (objectId != null) out.writeInt(objectId);
        return body.toByteArray();
    }

    @FunctionalInterface
    private interface Operation {
        void run() throws Exception;
    }

    private static void expectFailure(Operation operation) throws Exception {
        try {
            operation.run();
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Expected invalid message rejection");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
