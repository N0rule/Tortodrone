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
import org.tortodrone.world.SceneRegistry;

/** An open public Shadow Beast lobby admits a /invite and a board matchmaking join, then locks. */
public final class LobbyPartyJoinTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);
    private static final String CONFIRM = "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller";
    private static final String RESULT = "com.threerings.presents.data.InvocationMarshaller$ResultMarshaller";

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-lobby-join-");
        try {
            var db = new Database(home, true);
            var owner = fixture(db, content, registry, 0, "Lobby-Owner", "Lobby-Leader");
            var guest = fixture(db, content, registry, 1, "Lobby-Guest", "Lobby-Invited");
            var matcher = fixture(db, content, registry, 2, "Lobby-Matcher", "Lobby-Matched");
            var late = fixture(db, content, registry, 3, "Lobby-Late", "Lobby-Latecomer");
            var finder = fixture(db, content, registry, 4, "Lobby-Finder", "Lobby-Found");
            try (owner;
                    guest;
                    matcher;
                    late;
                    finder) {
                // Keep the finder rows identical to the stock member limit, so a refusal below is
                // the descent lock and not an accidental full party.
                registry.parties().capacity(8);
                // The board's public choice form-fills nothing: (false, false, false) is CREATE.
                owner.session.townInvocation(gateStart("shadow_beast", 0, false, false, false));
                var lobby = portalDestination(owner.session);
                check(lobby != null && lobby.map().id() == 351, "the public start opens the authored lobby");
                var run = lobby.run();
                check(
                        run != null && run.mode() == MissionRun.Mode.CREATE && lobby.missionLobby(),
                        "an open public run keeps its lobby joinable");
                check(!lobby.missionSolo(), "a public lobby advertises the shared member limit");
                var lobbyParty = party(owner.session);
                var open = owner.session.sceneRegistry().parties().view(partyMember(owner.session));
                check(
                        !open.inviteOnly() && open.allowFriends() && open.allowGuild(),
                        "a public mission party stays open for member, friend and guild invitations");
                enter(owner, registry, lobby.map());
                check(scene(owner.session) == lobby, "the leader is in the live lobby scene");

                // /invite in the lobby: the native party service must accept it, not refuse it as
                // a stale mission request. The guest accepts through the same native response.
                owner.session.partyInvocation(invite(lobbyParty, "Lobby-Invited", (short) 11));
                await(() -> guest.socket.text().contains("Notification$PartyInvite"), 5_000);
                guest.session.partyInvocation(accept(lobbyParty, (short) 12));
                var guestLobby = portalDestination(guest.session);
                check(
                        guestLobby == lobby && guestLobby.missionLobby(),
                        "an accepted lobby invitation sends the guest into the same mission instance");
                check(party(guest.session) == lobbyParty && members(guest.session) == 2, "the guest joins the party");
                enter(guest, registry, guestLobby.map());
                check(scene(owner.session) == scene(guest.session), "both knights share one lobby scene");

                // The Activities party finder lists this open lobby and joins it by its key. The
                // list wire layout is validated by the stock reader in party-check; here the row
                // must exist and the native method 5 join must land in the same instance.
                finder.session.friendInvocation(suggestions((short) 15));
                await(
                        () -> finder.socket.text().contains("com.threerings.projectx.social.data.PartySuggestion"),
                        5_000);
                finder.session.friendInvocation(findSuggestion(lobbyParty, (short) 16));
                var found = portalDestination(finder.session);
                check(found == lobby, "the party finder row joins the open lobby by its party key");
                check(
                        party(finder.session) == lobbyParty && members(finder.session) == 3,
                        "the finder accepts the row");
                enter(finder, registry, found.map());
                check(scene(owner.session) == scene(finder.session), "the finder enters the shared lobby");

                // The board's "Join Party" (method 12) matches this open lobby by mission and band.
                matcher.session.townInvocation(matchmake("shadow_beast", 0, (short) 13));
                var matched = portalDestination(matcher.session);
                check(
                        matched == lobby,
                        "matchmaking joins the open public lobby instead of answering 'nothing to join'");
                check(
                        party(matcher.session) == lobbyParty && members(matcher.session) == 4,
                        "matchmaking adds the knight");
                enter(matcher, registry, matched.map());
                check(scene(owner.session) == scene(matcher.session), "the matched knight enters the shared lobby");

                // A join the finder cannot authorize must not create a second party or travel.
                late.session.friendInvocation(findSuggestion(lobbyParty + 1_000, (short) 17));
                check(portalDestination(late.session) == null, "an unknown suggestion key does not travel");
                check(party(late.session) != lobbyParty, "an unknown suggestion key leaves the caller solo");

                // Descending the lobby elevator locks the party: no new invite or match may join.
                var next = registry.advanceRun(run, partyMember(owner.session).worldId, partyMember(owner.session));
                check(next.missionLobby() == false, "the first descent leaves the joinable lobby");
                check(
                        registry.joinOpenLobby(
                                        "shadow_beast",
                                        "EASY",
                                        partyMember(late.session).worldId,
                                        partyMember(late.session))
                                == null,
                        "a locked run admits no further matchmaking join");
                late.session.townInvocation(matchmake("shadow_beast", 0, (short) 14));
                check(portalDestination(late.session) == null, "the board answers a locked run as nothing to join");
                check(members(owner.session) == 4, "the locked party keeps exactly its four members");
                System.out.println(
                        "PASS: a public lobby accepts a native invite, a party-finder row and a board matchmaking join, then locks on descent");
            }
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }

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
                2801 + index,
                1,
                message -> {},
                registry);
        session.select(knight.name(), RECEIVERS);
        var fixture = new Fixture(account, knight, characters, socket, session);
        enter(fixture, registry, registry.catalog().scene(1));
        return fixture;
    }

    private static SessionDecoder.Invocation gateStart(
            String mission, int difficulty, boolean privateInstance, boolean friends, boolean guild) {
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
                        new SessionDecoder.Listener(CONFIRM, (short) 9)));
    }

    private static SessionDecoder.Invocation matchmake(String mission, int difficulty, short request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                12,
                List.of(
                        mission,
                        new EnumValue("com.threerings.projectx.dungeon.data.DungeonCodes$Difficulty", difficulty),
                        false,
                        false,
                        new SessionDecoder.Listener(RESULT, request)));
    }

    /** Native SocialMarshaller.a(int, Name[]): the Activities party finder's suggestion request. */
    private static SessionDecoder.Invocation suggestions(short request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.SOCIAL_SERVICE,
                2,
                List.of(11, List.of(), new SessionDecoder.Listener(RESULT, request)));
    }

    /** Native SocialMarshaller.c(PartyKey, Confirm): join the suggested party the player clicked. */
    private static SessionDecoder.Invocation findSuggestion(int party, short request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.SOCIAL_SERVICE,
                5,
                List.of(new SessionDecoder.PartyKey(null, party), new SessionDecoder.Listener(CONFIRM, request)));
    }

    /** Native PartyMarshaller.l(Name): the party object's own method 2. */
    private static SessionDecoder.Invocation invite(int party, String name, short request) {
        return new SessionDecoder.Invocation(
                party, 20, 2, List.of(name, new SessionDecoder.Listener(CONFIRM, request)));
    }

    /** Native SocialMarshaller.a(String, int): the invitation response. */
    private static SessionDecoder.Invocation accept(int party, short request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.SOCIAL_SERVICE,
                7,
                List.of("PARTY_INV:" + party, 1, new SessionDecoder.Listener(CONFIRM, request)));
    }

    private static org.tortodrone.world.PartyRegistry.Member partyMember(WorldSession world) {
        return world.partyMemberSnapshot();
    }

    private static int party(WorldSession world) throws Exception {
        return world.sceneRegistry().parties().view(world.partyMemberSnapshot()).oid();
    }

    private static int members(WorldSession world) throws Exception {
        return world.sceneRegistry()
                .parties()
                .view(world.partyMemberSnapshot())
                .members()
                .size();
    }

    private static void enter(Fixture fixture, SceneRegistry registry, MapScene map) throws Exception {
        var world = fixture.session;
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
        throw new AssertionError("Timed out waiting for the lobby party join");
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
