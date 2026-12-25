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
import org.tortodrone.core.mission.MissionRun;
import org.tortodrone.core.wire.EnumValue;
import org.tortodrone.core.world.MapScene;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.storage.Database;
import org.tortodrone.world.SceneMembership;
import org.tortodrone.world.SceneRegistry;

/** Two disposable authenticated sessions form a real party and share one Shadow Beast run. */
public final class CooperativeMissionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-party-mission-");
        try {
            var db = new Database(home, true);
            var leader = fixture(db, content, registry, 0, "Party-Owner", "Party-Leader");
            var peer = fixture(db, content, registry, 1, "Party-Peer", "Party-Follower");
            try (leader;
                    peer) {
                join(leader.session, peer.session);
                int party = party(leader.session);
                check(party(peer.session) == party, "both sessions share the invited party");

                // A multi-member party must not silently start a single-knight private run.
                leader.session.townInvocation(gateStart("shadow_beast", 1, 0, true, false, false));
                check(portalDestination(leader.session) == null, "a multi-member party cannot start a solo mission");
                await(() -> leader.socket.text().contains("solo party"), 5_000);

                leader.session.townInvocation(gateStart("shadow_beast", 2, 1, true, true, true));
                var lobby = portalDestination(leader.session);
                check(lobby != null && lobby.map().id() == 351, "the private start opens the authored lobby");
                await(() -> portalDestination(peer.session) != null, 10_000);
                var peerLobby = portalDestination(peer.session);
                check(peerLobby == lobby, "the peer receives the same private mission instance");
                enter(leader.session, registry, lobby.map());
                enter(peer.session, registry, peerLobby.map());
                check(scene(leader.session) == scene(peer.session), "both party members are in one live mission scene");
                var run = scene(leader.session).run();
                check(
                        run != null
                                && run.mode() == MissionRun.Mode.PRIVATE
                                && run.partyOid() == party
                                && scene(peer.session).run().partyOid() == party,
                        "the shared run keeps the private mode and party identity");

                var leaderBefore = leader.characters.worldProfile("Party-Leader", 1);
                var peerBefore = peer.characters.worldProfile("Party-Follower", 1);
                advanceParty(leader.session, peer.session, party, 0.5f, 17.5f);
                check(portalDestination(leader.session).run().floor() == 1, "the lobby advances for the leader");
                check(portalDestination(peer.session).run().floor() == 1, "the lobby advances for the peer");
                check(
                        portalMapId(leader.session) == 380 && portalMapId(peer.session) == 380,
                        "both members travel to the first authored level");
                check(
                        portalInstance(leader.session) == portalInstance(peer.session),
                        "one party owns one next-floor instance");
                enter(
                        leader.session,
                        registry,
                        portalDestination(leader.session).map());
                enter(peer.session, registry, portalDestination(peer.session).map());
                check(
                        leader.characters.worldProfile("Party-Leader", 1).equals(leaderBefore)
                                && peer.characters
                                        .worldProfile("Party-Follower", 1)
                                        .equals(peerBefore),
                        "an intermediate floor grants no settlement to either member");

                advanceParty(leader.session, peer.session, party, 138.5f, 51.5f);
                check(
                        portalDestination(leader.session).run().floor() == 2
                                && portalDestination(peer.session).run().floor() == 2,
                        "both members advance to the second level");
                check(
                        portalMapId(leader.session) == 382 && portalMapId(peer.session) == 382,
                        "both members travel to the second authored level");
                enter(
                        leader.session,
                        registry,
                        portalDestination(leader.session).map());
                enter(peer.session, registry, portalDestination(peer.session).map());

                advanceParty(leader.session, peer.session, party, 50.5f, 104.5f);
                check(
                        portalDestination(leader.session).run().floor() == 3
                                && portalDestination(peer.session).run().floor() == 3,
                        "both members advance to the final floor");
                check(
                        portalMapId(leader.session) == 384 && portalMapId(peer.session) == 384,
                        "both members travel to the Snarbolax arena");
                enter(
                        leader.session,
                        registry,
                        portalDestination(leader.session).map());
                enter(peer.session, registry, portalDestination(peer.session).map());

                advanceParty(leader.session, peer.session, party, 17.5f, 59.5f);
                check(
                        portalMapId(leader.session) == 1 && portalMapId(peer.session) == 1,
                        "the party returns to Haven after the final vote");
                var leaderAfter = leader.characters.worldProfile("Party-Leader", 1);
                var peerAfter = peer.characters.worldProfile("Party-Follower", 1);
                check(
                        leaderAfter.progress().prestige()
                                        > leaderBefore.progress().prestige()
                                && peerAfter.progress().prestige()
                                        > peerBefore.progress().prestige(),
                        "each party member settles the shared mission exactly once");
                check(
                        leader.characters
                                        .services()
                                        .openingMissions(registry.town(), registry.missions())
                                        .load(leader.account, leader.knight.id(), 1)
                                        .containsKey("shadow_beast")
                                && peer.characters
                                        .services()
                                        .openingMissions(registry.town(), registry.missions())
                                        .load(peer.account, peer.knight.id(), 1)
                                        .containsKey("shadow_beast"),
                        "each member stores their own completion receipt");
                enter(
                        leader.session,
                        registry,
                        portalDestination(leader.session).map());
                enter(peer.session, registry, portalDestination(peer.session).map());
                check(
                        scene(leader.session) == scene(peer.session)
                                && scene(leader.session).map().town()
                                && scene(leader.session).run() == null,
                        "the returned town scenes no longer carry the mission run");
                check(
                        leader.session.sceneRegistry().parties().owns(partyMember(leader.session), party)
                                && peer.session.sceneRegistry().parties().owns(partyMember(peer.session), party),
                        "the party survives the mission");
            }
            System.out.println(
                    "PASS: invited party refuses a solo start, shares one private Shadow Beast run through every authored floor, advances each member once and settles each receipt");
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }

    /** One disposable account, knight, database profile and authenticated session. */
    private record Fixture(
            int account, Knight knight, CharacterStore characters, RecordingSocket socket, WorldSession session)
            implements AutoCloseable {
        @Override
        public void close() throws Exception {
            session.close();
        }
    }

    private static Fixture fixture(
            Database db,
            org.tortodrone.resources.ContentRegistry content,
            SceneRegistry registry,
            int index,
            String accountName,
            String knightName)
            throws Exception {
        int account = db.create(accountName, new Passwords.Protection(new byte[16], new byte[32]), false);
        var characters = new CharacterStore(db, account, accountName, content.items());
        var knight = characters.create(new Knight(
                0,
                knightName,
                "Gear/Helm/Spiral Sallet (Blue)",
                "Gear/Armor/Spiral Culet (Blue)",
                null,
                null,
                "Blue",
                1,
                2,
                0,
                0));
        var seeded = characters.worldProfile(knight.name(), 1);
        int world = seeded.worldId();
        db.write(c -> {
            try (var s = c.prepareStatement(
                    "INSERT INTO metadata(key,value) VALUES(?,32) ON CONFLICT(key) DO UPDATE SET value=32")) {
                s.setString(1, "knight.progress." + world + ".rank");
                s.executeUpdate();
            }
            return null;
        });
        var socket = new RecordingSocket();
        var output = new SessionOutput(socket);
        var session = new WorldSession(
                socket,
                characters,
                output,
                new SessionCodec(content.items()),
                2701 + index,
                1,
                message -> {},
                registry);
        session.select(knight.name(), RECEIVERS);
        enter(session, registry, registry.catalog().scene(1));
        return new Fixture(account, knight, characters, socket, session);
    }

    private static void join(WorldSession leader, WorldSession peer) throws Exception {
        var owner = partyMember(leader);
        var follower = partyMember(peer);
        int oid = leader.sceneRegistry().parties().view(owner).oid();
        leader.sceneRegistry().parties().invite(owner, peer.selectedKnight().name());
        leader.sceneRegistry().parties().respond(follower, "PARTY_INV:" + oid, 1);
        leader.refreshParty();
        peer.refreshParty();
    }

    /** Both members stand on the authored elevator, report, drop and then enter the next scene. */
    private static void advanceParty(WorldSession leader, WorldSession peer, int party, float x, float y)
            throws Exception {
        check(sceneMember(leader).teleport(x, y, 0), "leader fixture placement on the floor elevator");
        check(sceneMember(peer).teleport(x, y, 0), "peer fixture placement on the floor elevator");
        await(() -> leader.floorReport() != null && peer.floorReport() != null, 20_000);
        synchronized (leader) {
            check(leader.floorReport().valid(), "the leader's live elevator report is valid");
        }
        synchronized (peer) {
            check(peer.floorReport().valid(), "the peer's live elevator report is valid");
        }
        leader.interiorPartyInvocation(report(party, true));
        peer.interiorPartyInvocation(report(party, true));
        await(() -> leader.sceneTravelPending() && peer.sceneTravelPending(), 20_000);
    }

    private static SceneMembership sceneMember(WorldSession world) throws Exception {
        return world.membership();
    }

    private static org.tortodrone.world.PartyRegistry.Member partyMember(WorldSession world) {
        return world.partyMemberSnapshot();
    }

    private static int party(WorldSession world) throws Exception {
        return world.sceneRegistry().parties().view(world.partyMemberSnapshot()).oid();
    }

    private static void enter(WorldSession world, SceneRegistry registry, MapScene map) throws Exception {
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
        world.subscribeInteriorParty((short) 2);
        world.subscribe((short) 3);
        world.entered();
    }

    private static SessionDecoder.Invocation gateStart(
            String mission, int request, int difficulty, boolean privateInstance, boolean friends, boolean guild) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                2,
                List.of(
                        mission,
                        new EnumValue("com.threerings.projectx.dungeon.data.DungeonCodes$Difficulty", difficulty),
                        privateInstance,
                        friends,
                        guild,
                        new SessionDecoder.Listener(
                                "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller",
                                (short) request)));
    }

    private static SessionDecoder.Invocation report(int party, boolean descend) {
        return new SessionDecoder.Invocation(party, SessionCodec.LEVEL_PARTY_SERVICE, 3, List.of(descend));
    }

    private static int portalMapId(WorldSession world) throws Exception {
        return portalDestination(world).map().id();
    }

    private static int portalInstance(WorldSession world) throws Exception {
        return portalDestination(world).oid();
    }

    private static SceneRegistry.Instance portalDestination(WorldSession world) throws Exception {
        synchronized (world) {
            return world.pendingPortalDestination();
        }
    }

    private static SceneRegistry.Instance scene(WorldSession world) throws Exception {
        synchronized (world) {
            return world.currentScene();
        }
    }

    private interface Check {
        boolean ok() throws Exception;
    }

    private static void await(Check check, long millis) throws Exception {
        long end = System.nanoTime() + millis * 1_000_000L;
        while (System.nanoTime() < end) {
            if (check.ok()) return;
            Thread.sleep(10);
        }
        throw new AssertionError("Timed out waiting for the shared party mission");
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
