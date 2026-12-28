package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.wire.EnumValue;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.storage.Database;
import org.tortodrone.world.SceneRegistry;

/** A grandfathered Haven knight with no opening receipts can start the rank 2-1 cards. */
public final class HavenOpeningBoardSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);
    private static final String CONFIRM = "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller";
    private static final String RESULT = "com.threerings.presents.data.InvocationMarshaller$ResultMarshaller";

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-haven-board-");
        try {
            var db = new Database(home, true);
            int account = db.create("HavenBoard", new Passwords.Protection(new byte[16], new byte[32]), false);
            var store = new CharacterStore(db, account, "HavenBoard", content.items());
            var knight = store.createForOpening(knight("Haven-Board"), 1);
            var base = store.worldProfile(knight.name(), 1);
            db.write(c -> {
                try (var s = c.prepareStatement("INSERT INTO metadata(key,value) VALUES(?,?) "
                        + "ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
                    s.setString(1, "knight.progress." + base.worldId() + ".rank");
                    s.setString(2, "104");
                    s.executeUpdate();
                    s.setString(1, "world." + base.worldId() + ".opening-stage");
                    s.setString(2, "3");
                    s.executeUpdate();
                }
                return null;
            });
            var socket = new RecordingSocket();
            try (var output = new SessionOutput(socket);
                    var session = new WorldSession(
                            socket, store, output, new SessionCodec(content.items()), 1701, 1, m -> {}, registry)) {
                session.select(knight.name(), RECEIVERS);
                enter(session, registry, 1);
                check(
                        session.currentProfile().progress().openingStage() == 3
                                && session.currentProfile()
                                        .progress()
                                        .rankPair()
                                        .equals("10-4"),
                        "grandfathered Haven rank 10-4 with no receipts");
                session.townInvocation(comlink("reporting_duty", 1));
                check("node_1".equals(session.conversationNode()), "reporting_duty opens its comlink");
                check(!socket.text().contains("m.internal_error"), "reporting_duty has no refusal");
                session.townInvocation(comlink("welcome_to_haven", 2));
                check("part 1a".equals(session.conversationNode()), "welcome_to_haven opens its comlink");
                check(!socket.text().contains("m.internal_error"), "welcome_to_haven has no refusal");
                session.townInvocation(gateStart("pumping_up", 3, false, false, false));
                var pump = portal(session);
                check(pump != null && pump.map().id() == 28906, "pumping_up starts its authored floor");
                check(!socket.text().contains("m.internal_error"), "pumping_up has no refusal");
            }
            var labSocket = new RecordingSocket();
            try (var output = new SessionOutput(labSocket);
                    var session = new WorldSession(
                            labSocket, store, output, new SessionCodec(content.items()), 1702, 1, m -> {}, registry)) {
                session.select(knight.name(), RECEIVERS);
                enter(session, registry, 1);
                session.townInvocation(joinParty("laboratory_visit", 4, 0));
                check(portal(session) == null, "join-party laboratory asks to create a party");
                session.townInvocation(gateStart("laboratory_visit", 5, false, false, false));
                var lab = portal(session);
                check(lab != null && lab.map().id() == 30893, "laboratory_visit starts its authored floor");
                check(!labSocket.text().contains("m.internal_error"), "laboratory_visit has no refusal");
            }
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println(
                "PASS: rank 10-4 Haven knight starts reporting_duty, welcome_to_haven, pumping_up and laboratory_visit");
    }

    private static void enter(WorldSession world, SceneRegistry registry, int sceneId) throws Exception {
        var map = registry.catalog().scene(sceneId);
        if (world.inReadyRoom()) world.invocation(new SessionDecoder.Invocation(3, 1, 11, List.of()));
        world.invocation(new SessionDecoder.Invocation(
                3,
                5,
                1,
                List.of(
                        map.zone(),
                        map.id(),
                        1,
                        new SessionDecoder.Listener(
                                "com.threerings.whirled.zone.data.ZoneMarshaller$ZoneMoveMarshaller", (short) 1))));
        world.subscribe((short) 2);
        world.entered();
    }

    private static SessionDecoder.Invocation comlink(String id, int request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                3,
                List.of(id, new SessionDecoder.Listener(CONFIRM, (short) request)));
    }

    private static SessionDecoder.Invocation joinParty(String id, int request, int difficulty) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                12,
                List.of(
                        id,
                        new EnumValue("com.threerings.projectx.dungeon.data.DungeonCodes$Difficulty", difficulty),
                        false,
                        false,
                        new SessionDecoder.Listener(RESULT, (short) request)));
    }

    private static SessionDecoder.Invocation gateStart(
            String id, int request, boolean solo, boolean friends, boolean guild) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                2,
                List.of(
                        id,
                        new EnumValue("com.threerings.projectx.dungeon.data.DungeonCodes$Difficulty", 2),
                        solo,
                        friends,
                        guild,
                        new SessionDecoder.Listener(CONFIRM, (short) request)));
    }

    private static SceneRegistry.Instance portal(WorldSession world) throws Exception {
        synchronized (world) {
            var move = world.runtime().portalMove();
            return move == null ? null : move.destination();
        }
    }

    private static Knight knight(String name) {
        return new Knight(
                0,
                name,
                "Gear/Helm/Spiral Sallet (Blue)",
                "Gear/Armor/Spiral Culet (Blue)",
                null,
                null,
                "Blue",
                1,
                2,
                0,
                0);
    }

    private static final class RecordingSocket extends Socket {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public OutputStream getOutputStream() {
            return bytes;
        }

        String text() {
            return bytes.toString(StandardCharsets.ISO_8859_1);
        }
    }
}
