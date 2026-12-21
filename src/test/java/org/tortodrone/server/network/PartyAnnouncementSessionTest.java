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

/**
 * A town announces its party, and the same party identity is dropped and re-announced when the
 * scene-derived payload changes.
 *
 * <p>The stock client invites only through the subscribed party object: its invite action invokes
 * {@code PartyObject.partyService}, so a Haven party of one that is never announced leaves the
 * client with no way to form a party in town at all. The stock PartyDirector subscribes once per
 * {@code partyOid} value and keeps whatever payload arrived then, so a party that keeps its
 * identity across a town and a mission boundary has to be re-announced to pick up the
 * {@code MissionPartyObject} the mission bar and gate map are drawn from.
 */
public final class PartyAnnouncementSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-party-announcement-");
        try {
            var db = new Database(home, true);
            int account = db.create("TownOwner", new Passwords.Protection(new byte[16], new byte[32]), false);
            var characters = new CharacterStore(db, account, "TownOwner", content.items());
            var knight = characters.create(new Knight(
                    0,
                    "Announce-Knight",
                    "Gear/Helm/Spiral Sallet (Blue)",
                    "Gear/Armor/Spiral Culet (Blue)",
                    null,
                    null,
                    "Blue",
                    1,
                    2,
                    0,
                    0));
            int world = characters.worldProfile(knight.name(), 1).worldId();
            // A knight past the intro so the mission service answers a real start.
            db.write(c -> {
                try (var s = c.prepareStatement(
                        "INSERT INTO metadata(key,value) VALUES(?,32) ON CONFLICT(key) DO UPDATE SET value=32")) {
                    s.setString(1, "knight.progress." + world + ".rank");
                    s.executeUpdate();
                }
                return null;
            });
            var socket = new RecordingSocket();
            try (var output = new SessionOutput(socket);
                    var session = new WorldSession(
                            socket,
                            characters,
                            output,
                            new SessionCodec(content.items()),
                            1601,
                            1,
                            message -> {},
                            registry)) {
                session.select(knight.name(), RECEIVERS);
                enter(session, registry, 1);
                int party = session.announcedPartyOid();
                check(party != 0, "Haven announces the solo party instead of hiding it");
                socket.clear();
                session.subscribeInteriorParty((short) 7);
                check(session.publishedParty() != null, "the town party object is published");
                check(
                        socket.awaitText("com.threerings.projectx.dungeon.data.LevelPartyObject"),
                        "the town party is a LevelPartyObject");
                check(
                        socket.text().contains("com.threerings.projectx.dungeon.data.PartyMarshaller"),
                        "the town party carries the invite service the stock client invokes");

                socket.clear();
                session.townInvocation(gateStart("shadow_beast"));
                enter(session, registry, 351);
                check(session.announcedPartyOid() == party, "the mission keeps the party identity");
                long oidDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                int oidCount = occurrences(socket.text(), "partyOid");
                while (oidCount < 2 && System.nanoTime() < oidDeadline) {
                    Thread.sleep(10);
                    oidCount = occurrences(socket.text(), "partyOid");
                }
                check(oidCount == 2, "the changed payload drops and re-announces the same identity");
                socket.clear();
                session.subscribeInteriorParty((short) 9);
                check(
                        socket.awaitText("com.threerings.projectx.dungeon.data.MissionPartyObject"),
                        "the mission party is re-encoded as MissionPartyObject");
                check(session.sceneRun() != null, "the mission lobby owns the run the party object describes");
            }
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println(
                "PASS: Haven announces its party for the stock invite path and the mission lobby re-announces it as MissionPartyObject");
    }

    private static int occurrences(String text, String needle) {
        int count = 0;
        for (int at = text.indexOf(needle); at >= 0; at = text.indexOf(needle, at + 1)) count++;
        return count;
    }

    private static void enter(WorldSession world, SceneRegistry registry, int sceneId) throws Exception {
        var map = registry.catalog().scene(sceneId);
        world.invocation(new SessionDecoder.Invocation(
                3,
                5,
                1,
                List.of(
                        map.zone(),
                        map.id(),
                        map.version(),
                        new SessionDecoder.Listener(
                                "com.threerings.whirled.zone.data.ZoneMarshaller$ZoneMoveMarshaller", (short) 1))));
        world.subscribe((short) 2);
        world.entered();
    }

    private static SessionDecoder.Invocation gateStart(String mission) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                2,
                List.of(
                        mission,
                        new EnumValue("com.threerings.projectx.dungeon.data.DungeonCodes$Difficulty", 1),
                        true,
                        false,
                        false,
                        new SessionDecoder.Listener(
                                "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller", (short) 20)));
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

        boolean awaitText(String text) throws InterruptedException {
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (!this.text().contains(text) && System.nanoTime() < deadline) Thread.sleep(10);
            return this.text().contains(text);
        }

        void clear() {
            bytes.reset();
        }
    }
}
