package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.KnightMemory;
import org.tortodrone.core.character.OpeningMission;
import org.tortodrone.core.wire.EnumValue;
import org.tortodrone.protocol.*;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.resources.ContentRegistry;
import org.tortodrone.storage.Database;
import org.tortodrone.world.OpeningComlinks;
import org.tortodrone.world.SceneRegistry;
import org.tortodrone.world.SceneSnapshot;

/** Real Resurrection Camp 217/218 content and session travel: fresh stage 3, grandfathered
 *  stage -1 replay into the opening gate, and legacy stage 2 /haven plus First Contact B. */
public final class OpeningCampAccessSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);
    private static final String CONFIRM = "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller";

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-opening-camp-");
        try {
            var db = new Database(home, true);
            var protection = new Passwords.Protection(new byte[16], new byte[32]);
            freshHavenCard(content, registry, db, protection);
            grandfatheredCampReplay(content, registry, db, protection);
            legacyStageTwo(content, registry, db, protection);
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println(
                "PASS: fresh Haven Securing Camp forces real Camp 217 with Rhendon, grandfathered replay reaches the opening gate 337, and legacy stage 2 /haven plus First Contact B opens its arrival comlink even when delivered");
    }

    private static void freshHavenCard(
            ContentRegistry content, SceneRegistry registry, Database db, Passwords.Protection protection)
            throws Exception {
        int account = db.create("FreshCampOwner", protection, false);
        var store = new CharacterStore(db, account, "FreshCampOwner", content.items());
        var knight = store.createForOpening(knight("Fresh-Camp"), 1);
        var profile = store.worldProfile(knight.name(), 1);
        profile = store.completeTutorial(knight.id(), 1, profile);
        check(
                profile.progress().openingStage() == 3
                        && profile.progress().rankPair().equals("2-1")
                        && store.lastTownScene(knight.id(), 1) == 1,
                "a fresh Crash Site completion settles at Haven stage 3, rank 2-1");
        var socket = new RecordingSocket();
        try (var output = new SessionOutput(socket);
                var world = new WorldSession(
                        socket, store, output, new SessionCodec(content.items()), 2201, 1, message -> {}, registry)) {
            world.select(knight.name(), RECEIVERS);
            enterScene(world, registry, 1);
            check(world.currentScene().map().id() == 1 && world.sceneEntered(), "fresh knight stands in Haven");
            int mark = socket.mark();
            world.townInvocation(comlink(OpeningMission.SECURING_CAMP.id(), 2));
            var move = world.runtime().portalMove();
            check(
                    move != null
                            && move.destination().map().id() == 217
                            && move.destination().map().zone() == 16777221,
                    "Securing Camp forces travel from Haven to real Rescue Camp 217");
            check(!socket.since(mark).contains("m.internal_error"), "the forced travel answers no internal error");
            enterScene(world, registry, 217);
            check(
                    world.currentScene().map().id() == 217 && world.sceneEntered(),
                    "the forced destination enters real Rescue Camp 217");
            boolean rhendon = snapshot(world).actors().stream()
                    .anyMatch(a -> a.config() != null
                            && a.config().name().equals("Character/NPC/Rescue Camp/Rhendon, Rescue Camp"));
            check(rhendon, "Rescue Camp 217 includes the real Rhendon briefing NPC");
            int lockedMark = socket.mark();
            world.townInvocation(comlink(OpeningMission.FIRST_CONTACT.id(), 6));
            await(() -> socket.since(lockedMark).length() > 0);
            String lockedReply = socket.since(lockedMark);
            check(
                    world.currentScene().map().id() == 217
                            && world.conversationNode() == null
                            && !lockedReply.contains("locked")
                            && !lockedReply.contains("Complete")
                            && !lockedReply.contains("Continue")
                            && !lockedReply.contains("not available")
                            && !lockedReply.contains("m.elig_not")
                            && !lockedReply.contains("m.internal_error"),
                    "a locked opening card confirms silently instead of printing chat text");
            int gateLockedMark = socket.mark();
            world.townInvocation(gateStart("ancient_generator", 7, 0));
            await(() -> socket.since(gateLockedMark).length() > 0);
            check(
                    world.currentScene().map().id() == 217
                            && world.runtime().portalMove() == null
                            && !socket.since(gateLockedMark).contains("locked")
                            && !socket.since(gateLockedMark).contains("Complete")
                            && !socket.since(gateLockedMark).contains("Continue")
                            && !socket.since(gateLockedMark).contains("m.elig_not")
                            && !socket.since(gateLockedMark).contains("m.internal_error"),
                    "a locked opening gate confirms silently without chat text or travel");
        }
    }

    private static void grandfatheredCampReplay(
            ContentRegistry content, SceneRegistry registry, Database db, Passwords.Protection protection)
            throws Exception {
        int account = db.create("OldCampOwner", protection, false);
        var store = new CharacterStore(db, account, "OldCampOwner", content.items());
        var knight = store.create(knight("Old-Camp"));
        var profile = store.worldProfile(knight.name(), 1);
        check(profile.progress().openingStage() == -1, "the grandfathered knight has no opening stage");
        profile = store.knightStory(
                        knight.id(), 1, profile, List.of(new KnightMemory("talkedRhendonRC", true)), List.of())
                .profile();
        var opening = store.services().openingMissions(content.town(), content.missions());
        var settled = opening.complete(account, knight.id(), 1, profile, OpeningMission.SECURING_CAMP.id(), null);
        check(
                settled.first() && settled.profile().progress().openingStage() == -1,
                "grandfathered Securing Camp completion remains past the opening stage");
        var socket = new RecordingSocket();
        try (var output = new SessionOutput(socket);
                var world = new WorldSession(
                        socket, store, output, new SessionCodec(content.items()), 2202, 1, message -> {}, registry)) {
            world.select(knight.name(), RECEIVERS);
            enterScene(world, registry, 1);
            check(world.currentScene().map().id() == 1, "grandfathered knight enters Haven");
            world.townInvocation(comlink(OpeningMission.SECURING_CAMP.id(), 3));
            var move = world.runtime().portalMove();
            check(
                    move != null && move.destination().map().id() == 217,
                    "a completed Securing Camp card replays into Rescue Camp 217 for a Haven knight");
            enterScene(world, registry, 217);
            check(world.currentScene().map().id() == 217 && world.sceneEntered(), "replay arrives in Rescue Camp 217");
            int mark = socket.mark();
            world.townInvocation(gateStart("ancient_generator", 4, 0));
            var gate = world.runtime().portalMove();
            check(
                    gate != null && gate.destination().map().id() == 337,
                    "Ancient Generator starts from Rescue Camp 217 into scene 337");
            check(!socket.since(mark).contains("m.internal_error"), "the opening gate start answers no internal error");
        }
    }

    private static void legacyStageTwo(
            ContentRegistry content, SceneRegistry registry, Database db, Passwords.Protection protection)
            throws Exception {
        int account = db.create("LegacyCampOwner", protection, false);
        var store = new CharacterStore(db, account, "LegacyCampOwner", content.items());
        var knight = store.createForOpening(knight("Legacy-Camp"), 1);
        var profile = store.worldProfile(knight.name(), 1);
        int worldId = profile.worldId();
        db.write(c -> {
            try (var s = c.prepareStatement(
                    "INSERT INTO metadata(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
                s.setString(1, "world." + worldId + ".opening-stage");
                s.setString(2, "1");
                s.executeUpdate();
            }
            return null;
        });
        profile = store.worldProfile(knight.name(), 1);
        check(profile.progress().openingStage() == 1, "legacy checkpoint starts at stage 1");
        profile = store.knightStory(
                        knight.id(), 1, profile, List.of(new KnightMemory("talkedRhendonRC", true)), List.of())
                .profile();
        var opening = store.services().openingMissions(content.town(), content.missions());
        var afterCamp = opening.complete(account, knight.id(), 1, profile, OpeningMission.SECURING_CAMP.id(), null);
        check(
                afterCamp.first()
                        && afterCamp.profile().progress().openingStage() == 1
                        && afterCamp.profile().progress().rankPair().equals("1-2"),
                "legacy Securing Camp advances to rank 1-2 while remaining at stage 1");
        var afterGenerator = opening.complete(
                account, knight.id(), 1, afterCamp.profile(), OpeningMission.ANCIENT_GENERATOR.id(), "EASY");
        check(
                afterGenerator.first()
                        && afterGenerator.profile().progress().openingStage() == 2
                        && afterGenerator.profile().progress().rankPair().equals("1-3")
                        && store.lastTownScene(knight.id(), 1) == 218,
                "legacy Ancient Generator advances to stage 2 with Camp 218 saved");
        opening.delivered(account, knight.id(), 1, OpeningMission.FIRST_CONTACT.id());
        var socket = new RecordingSocket();
        try (var output = new SessionOutput(socket);
                var world = new WorldSession(
                        socket, store, output, new SessionCodec(content.items()), 2203, 1, message -> {}, registry)) {
            world.select(knight.name(), RECEIVERS);
            check(world.currentScene().map().id() == 218, "a stage 2 knight resumes at camp 218");
            enterScene(world, registry, 218);
            check(
                    world.currentScene().map().id() == 218 && world.sceneEntered() && world.conversationNode() == null,
                    "entering delivered Camp 218 shows no duplicate arrival dialog");
            world.invocation(new SessionDecoder.Invocation(SessionCodec.INVOCATION_OID, 1, 11, List.of()));
            var home = world.runtime().portalMove();
            check(
                    home != null && home.destination().map().id() == 1,
                    "the native /haven command forces travel from Camp 218 to Haven");
            enterScene(world, registry, 1);
            check(world.currentScene().map().id() == 1 && world.sceneEntered(), "the knight enters Haven");
            int mark = socket.mark();
            world.townInvocation(gateStart("choose_your_sprite", 4, 0));
            await(() -> socket.since(mark).length() > 0);
            String lockedSprite = socket.since(mark);
            check(
                    world.runtime().portalMove() == null
                            && !lockedSprite.contains("not available")
                            && !lockedSprite.contains("locked")
                            && !lockedSprite.contains("m.elig_not")
                            && !lockedSprite.contains("m.internal_error"),
                    "a locked gate-conversation card confirms silently without chat text or travel");
            for (var rotating : List.of("beyond_axes_of_evil", "return_of_ur", "rotting_metropolis")) {
                int rotatingMark = socket.mark();
                world.townInvocation(gateStart(rotating, 4, 0));
                await(() -> socket.since(rotatingMark).length() > 0);
                String lockedRotating = socket.since(rotatingMark);
                check(
                        world.runtime().portalMove() == null
                                && !lockedRotating.contains("not available")
                                && !lockedRotating.contains("locked")
                                && !lockedRotating.contains("m.elig_not")
                                && !lockedRotating.contains("m.internal_error"),
                        "a rotating rank wheel confirms silently without chat text or travel: " + rotating);
            }
            int cardMark = socket.mark();
            world.townInvocation(comlink(OpeningMission.FIRST_CONTACT.id(), 5));
            var camp = world.runtime().portalMove();
            check(
                    camp != null
                            && camp.destination().map().id() == 218
                            && camp.destination().map().zone() == 16777222,
                    "First Contact B card forces travel from Haven to Camp 218");
            check(!socket.since(cardMark).contains("m.internal_error"), "the card travel answers no internal error");
            enterScene(world, registry, 218);
            String initial = OpeningComlinks.get(OpeningMission.FIRST_CONTACT).initial();
            check(
                    world.currentScene().map().id() == 218
                            && world.sceneEntered()
                            && initial.equals(world.conversationNode()),
                    "First Contact B arrival opens node_1 even when its comlink was already delivered");
        }
    }

    private static SceneSnapshot snapshot(WorldSession world) {
        synchronized (world) {
            return world.currentScene().simulation().snapshot();
        }
    }

    private static SessionDecoder.Invocation comlink(String id, int request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                3,
                List.of(id, new SessionDecoder.Listener(CONFIRM, (short) request)));
    }

    private static SessionDecoder.Invocation gateStart(String id, int request, int band) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                2,
                List.of(
                        id,
                        new EnumValue("com.threerings.projectx.dungeon.data.DungeonCodes$Difficulty", band),
                        true,
                        false,
                        false,
                        new SessionDecoder.Listener(CONFIRM, (short) request)));
    }

    private static void enterScene(WorldSession world, SceneRegistry registry, int sceneId) throws Exception {
        var map = registry.catalog().scene(sceneId);
        if (world.inReadyRoom()) world.invocation(new SessionDecoder.Invocation(3, 1, 11, List.of()));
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

    private interface Check {
        boolean ok() throws Exception;
    }

    private static void await(Check check) throws Exception {
        long until = System.nanoTime() + 8_000_000_000L;
        while (System.nanoTime() < until) {
            if (check.ok()) return;
            Thread.sleep(10);
        }
        throw new AssertionError("Timed out awaiting camp session response");
    }

    private static final class RecordingSocket extends Socket {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public OutputStream getOutputStream() {
            return new OutputStream() {
                public void write(int value) {
                    throw new AssertionError("Whole frames required");
                }

                public void write(byte[] frame) {
                    synchronized (RecordingSocket.this) {
                        bytes.write(frame, 0, frame.length);
                    }
                }
            };
        }

        synchronized int mark() {
            return bytes.size();
        }

        synchronized String since(int mark) {
            byte[] all = bytes.toByteArray();
            int start = Math.min(mark, all.length);
            return new String(all, start, all.length - start, StandardCharsets.ISO_8859_1);
        }
    }
}
