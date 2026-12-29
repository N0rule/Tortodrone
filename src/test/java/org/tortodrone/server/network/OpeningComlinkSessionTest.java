package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.KnightMemory;
import org.tortodrone.core.character.OpeningMission;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneConversation;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.protocol.*;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.resources.SceneCatalog;
import org.tortodrone.storage.Database;
import org.tortodrone.world.*;

/** Production session/dialogue/storage acceptance from explicit post-floor checkpoints.
 * Camp 218 uses synthetic geometry; this does not exercise either mission floor. */
public final class OpeningComlinkSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var base = org.tortodrone.world.SceneRegistry.create(content);
        var haven = base.catalog().scene(1);
        var camp = new org.tortodrone.core.world.MapScene(
                218,
                16777222,
                "%town:m.fixture",
                "Fixture powered Camp",
                haven.image(),
                "town",
                1,
                haven.spawnX(),
                haven.spawnY(),
                haven.spawnRotation(),
                1,
                haven.collision(),
                haven.layout(),
                ScenePortals.EMPTY,
                SceneContent.empty());
        var maps = new TreeMap<Integer, org.tortodrone.core.world.MapScene>();
        for (var map : base.catalog().scenes()) maps.put(map.id(), map);
        maps.put(218, camp);
        var registry = new SceneRegistry(SceneCatalog.of(maps, 1));
        registry.town(content.town());
        registry.missions(content.missions());
        registry.comlinks(content.comlinks());
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-comlinks-");
        try {
            var db = new Database(home, true);
            var protection = new Passwords.Protection(new byte[16], new byte[32]);
            int ownerId = db.create("ComlinkOwner", protection, false),
                    peerId = db.create("ComlinkPeer", protection, false);
            var owner = new CharacterStore(db, ownerId, "ComlinkOwner", content.items());
            var peer = new CharacterStore(db, peerId, "ComlinkPeer", content.items());
            var foreign = peer.createForOpening(knight("Foreign-Comlink"), 1);
            var untouched = peer.worldProfile(foreign.name(), 1);
            for (var mission : List.of(OpeningMission.FIRST_CONTACT, OpeningMission.WELCOME_HAVEN)) {
                var knight = owner.createForOpening(
                        knight(mission == OpeningMission.FIRST_CONTACT ? "Comlink-Camp" : "Comlink-Haven"), 1);
                var checkpoint = checkpoint(db, owner, knight, registry, mission);
                var socket = new RecordingSocket();
                try (var interruptedOutput = new SessionOutput(new RecordingSocket());
                        var interrupted = new WorldSession(
                                new RecordingSocket(),
                                owner,
                                interruptedOutput,
                                new SessionCodec(),
                                1201 + mission.ordinal(),
                                1,
                                message -> {},
                                registry)) {
                    interrupted.select(knight.name(), RECEIVERS, true);
                    enter(interrupted, registry, mission);
                    await(() -> node(interrupted) != null);
                    int oid = registry.destination(OpeningComlinks.scene(mission), checkpoint.worldId())
                            .oid();
                    interrupted.conversationInvocation(response(oid, 0, 90));
                }
                check(
                        owner.worldProfile(knight.name(), 1).equals(checkpoint),
                        "disconnect during an unfinished comlink grants nothing and keeps the checkpoint");
                try (var output = new SessionOutput(socket);
                        var world = new WorldSession(
                                socket,
                                owner,
                                output,
                                new SessionCodec(),
                                1001 + mission.ordinal(),
                                1,
                                message -> {},
                                registry)) {
                    refuse(() -> world.select(foreign.name(), RECEIVERS, true));
                    world.select(knight.name(), RECEIVERS, true);
                    world.townInvocation(start(mission.id(), 10));
                    check(
                            node(world) == null,
                            "Ready Room attempt cannot create a phantom scene dialog or complete a mission");
                    enter(world, registry, mission);
                    int oid = registry.destination(OpeningComlinks.scene(mission), checkpoint.worldId())
                            .oid();
                    check(node(world) == null, "a comlink delivered before the reconnect does not auto-open again");
                    world.townInvocation(start(mission.id(), 9));
                    check(
                            OpeningComlinks.get(mission).initial().equals(node(world)),
                            "the mission card still opens the delivered comlink manually");
                    long mark = socket.mark();
                    world.townInvocation(start("arbitrary_mission", 11));
                    await(() -> socket.since(mark).contains("Unknown mission"));
                    check(
                            node(world).equals(OpeningComlinks.get(mission).initial())
                                    && !socket.since(mark).contains("m.internal_error")
                                    && !socket.since(mark).contains("m.elig_not"),
                            "unknown mission answers plain refusal text and never replaces the arrival comlink");
                    if (mission == OpeningMission.FIRST_CONTACT) {
                        long beyondMark = socket.mark();
                        world.townInvocation(start(OpeningMission.WELCOME_HAVEN.id(), 12));
                        await(() -> socket.since(beyondMark).length() > 0);
                        String beyondReply = socket.since(beyondMark);
                        check(
                                node(world).equals(OpeningComlinks.get(mission).initial())
                                        && !beyondReply.contains("locked")
                                        && !beyondReply.contains("Continue")
                                        && !beyondReply.contains("not available")
                                        && !beyondReply.contains("m.elig_not")
                                        && !beyondReply.contains("m.internal_error"),
                                "an opening card beyond this checkpoint confirms silently without chat text");
                    } else {
                        // The Haven knight holds the First Contact receipt, so the earlier
                        // conversation card is a stock replay rather than an out-of-stage card.
                        world.townInvocation(start(OpeningMission.FIRST_CONTACT.id(), 12));
                        var campMove = world.runtime().portalMove();
                        check(
                                campMove != null
                                        && campMove.destination().map().id() == 218
                                        && campMove.destination().map().zone() == 16777222,
                                "a completed earlier opening card forces travel from Haven to Camp 218");
                        enterScene(world, registry, 218);
                        check(
                                world.currentScene().map().id() == 218
                                        && OpeningComlinks.get(OpeningMission.FIRST_CONTACT)
                                                .initial()
                                                .equals(node(world)),
                                "First Contact B arrival opens its comlink from Camp 218");
                        world.invocation(new SessionDecoder.Invocation(SessionCodec.INVOCATION_OID, 1, 11, List.of()));
                        var homeMove = world.runtime().portalMove();
                        check(
                                homeMove != null && homeMove.destination().map().id() == 1,
                                "the native /haven command forces travel from Camp 218 to Haven");
                        enterScene(world, registry, 1);
                        check(world.currentScene().map().id() == 1, "the knight returns to Haven");
                        world.townInvocation(start(mission.id(), 33));
                    }
                    world.townInvocation(start(mission.id(), 13));
                    check(
                            node(world).equals(OpeningComlinks.get(mission).initial()),
                            "native mission attempt opens the actual first node");
                    world.townInvocation(start(mission.id(), 13));
                    check(owner.worldProfile(knight.name(), 1).equals(checkpoint), "duplicate opener grants nothing");
                    check(
                            !world.conversationInvocation(response(oid + 1, 0, 14)),
                            "foreign scene cannot answer the owner's panel");
                    world.conversationInvocation(response(oid, 99, 14));
                    check(
                            node(world).equals(OpeningComlinks.get(mission).initial()),
                            "invalid choice preserves the node");
                    var first = response(oid, 0, 15);
                    world.conversationInvocation(first);
                    String second = node(world);
                    world.conversationInvocation(first);
                    check(node(world).equals(second), "retried response cannot answer another panel");
                    for (int panel = 2; panel < 5; panel++) world.conversationInvocation(response(oid, 0, 20 + panel));
                    if (mission == OpeningMission.WELCOME_HAVEN) {
                        world.conversationInvocation(response(oid, 0, 25));
                        check(
                                node(world) == null
                                        && owner.worldProfile(knight.name(), 1).equals(checkpoint),
                                "native first choice at Welcome 5a closes without completing or paying");
                        world.townInvocation(start(mission.id(), 26));
                        for (int panel = 1; panel < 5; panel++)
                            world.conversationInvocation(response(oid, 0, 50 + panel));
                    }
                    world.conversationInvocation(response(oid, mission == OpeningMission.WELCOME_HAVEN ? 1 : 0, 27));
                    check(
                            owner.worldProfile(knight.name(), 1).equals(checkpoint),
                            "all nonterminal panels leave inventory/rank/receipts unchanged");
                    String receipt = "world." + checkpoint.worldId() + ".mission." + mission.id();
                    db.write(c -> {
                        try (var s = c.createStatement()) {
                            org.tortodrone.support.TestTriggers.create(
                                    c,
                                    "CREATE TRIGGER fail_comlink BEFORE INSERT ON metadata WHEN NEW.key='" + receipt
                                            + "' BEGIN SELECT RAISE(ABORT,'injected terminal failure'); END");
                        }
                        return null;
                    });
                    var terminal = response(oid, 0, 30);
                    world.conversationInvocation(terminal);
                    check(
                            owner.worldProfile(knight.name(), 1).equals(checkpoint) && node(world) != null,
                            "failed transaction preserves the final panel and rolls back every reward/progression write");
                    db.write(c -> {
                        try (var s = c.createStatement()) {
                            org.tortodrone.support.TestTriggers.drop(c, "fail_comlink");
                        }
                        return null;
                    });
                    world.conversationInvocation(terminal);
                    var settled = owner.worldProfile(knight.name(), 1);
                    check(
                            settled.revision() == checkpoint.revision() + 1
                                    && settled.progress().prestige()
                                            == checkpoint.progress().prestige() + mission.prestige()
                                    && node(world) == null,
                            "proper final answer commits once and replaces the comlink with completion presentation");
                    for (var reward : registry.missions().grants(mission.id()))
                        check(
                                count(settled, reward.config()) - count(checkpoint, reward.config()) == reward.count(),
                                "exact sourced reward quantity");
                    world.conversationInvocation(terminal);
                    check(
                            owner.worldProfile(knight.name(), 1).equals(settled) && node(world) == null,
                            "a duplicate terminal answer neither pays nor reopens the finished comlink");
                    world.townInvocation(start(mission.id(), 31));
                    boolean replay = registry.missions()
                            .eligible(
                                    mission.id(),
                                    owner.worldProfile(knight.name(), 1).progress(),
                                    world.completedOpeningKeys());
                    check(
                            owner.worldProfile(knight.name(), 1).equals(settled),
                            "a completed-card attempt cannot pay again: mission=" + mission.id());
                    check(
                            replay == (node(world) != null),
                            "a completed card reopens its comlink only when the stock replay rule allows it: mission="
                                    + mission.id() + " eligible=" + replay + " node=" + node(world));
                    await(() -> socket.contains("com.threerings.projectx.mission.data.MissionCompleteDialogInfo")
                            && socket.contains(mission.id()));
                    if (mission == OpeningMission.WELCOME_HAVEN) {
                        // A Haven knight keeps the whole Crash Site chain in the completed list.
                        // The opening checkpoint no longer applies to a completed card, so the
                        // earlier First Contact conversation still travels to Camp 218 and opens
                        // its arrival comlink without paying again.
                        world.townInvocation(start(OpeningMission.FIRST_CONTACT.id(), 32));
                        var replayMove = world.runtime().portalMove();
                        check(
                                replayMove != null
                                        && replayMove.destination().map().id() == 218
                                        && owner.worldProfile(knight.name(), 1).equals(settled),
                                "a Haven knight replays First Contact B toward Camp 218 without paying again");
                        enterScene(world, registry, 218);
                        check(
                                OpeningComlinks.get(OpeningMission.FIRST_CONTACT)
                                                .initial()
                                                .equals(node(world))
                                        && owner.worldProfile(knight.name(), 1).equals(settled),
                                "First Contact B reopens its comlink at Camp 218 without paying again");
                        world.invocation(new SessionDecoder.Invocation(SessionCodec.INVOCATION_OID, 1, 11, List.of()));
                        var replayHome = world.runtime().portalMove();
                        check(
                                replayHome != null
                                        && replayHome.destination().map().id() == 1,
                                "the native /haven command returns from the replay to Haven");
                        enterScene(world, registry, 1);
                        check(world.currentScene().map().id() == 1, "the replay ends back in Haven");
                    }
                }
                var persisted = owner.worldProfile(knight.name(), 1);
                var reopened = new CharacterStore(new Database(home, false), ownerId, "ComlinkOwner", content.items());
                try (var output = new SessionOutput(new RecordingSocket());
                        var world = new WorldSession(
                                new RecordingSocket(),
                                reopened,
                                output,
                                new SessionCodec(),
                                1101 + mission.ordinal(),
                                1,
                                message -> {},
                                registry)) {
                    world.select(knight.name(), RECEIVERS, true);
                    enter(world, registry, mission);
                    world.townInvocation(start(mission.id(), 40));
                    boolean replay = registry.missions()
                            .eligible(
                                    mission.id(),
                                    reopened.worldProfile(knight.name(), 1).progress(),
                                    world.completedOpeningKeys());
                    check(
                            replay == (node(world) != null)
                                    && reopened.worldProfile(knight.name(), 1).equals(persisted),
                            "reconnect keeps completion and inventory; a paid card reopens only under the stock replay rule: mission="
                                    + mission.id() + " eligible=" + replay + " node=" + node(world));
                }
                check(
                        registry.destination(OpeningComlinks.scene(mission), checkpoint.worldId())
                                        .simulation()
                                        .playerCount()
                                == 0,
                        "disconnect releases every owned pawn");
            }
            check(
                    peer.worldProfile(foreign.name(), 1).equals(untouched),
                    "foreign account inventory and progress unaffected");
            var generic = owner.createForOpening(knight("Generic-Comlink"), 1);
            int genericWorld = owner.worldProfile(generic.name(), 1).worldId();
            db.write(c -> {
                try (var s = c.prepareStatement(
                        "INSERT INTO metadata(key,value) VALUES(?,52) ON CONFLICT(key) DO UPDATE SET value=52")) {
                    s.setString(1, "knight.progress." + genericWorld + ".rank");
                    s.executeUpdate();
                }
                return null;
            });
            var genericBefore = owner.worldProfile(generic.name(), 1);
            try (var output = new SessionOutput(new RecordingSocket());
                    var world = new WorldSession(
                            new RecordingSocket(),
                            owner,
                            output,
                            new SessionCodec(),
                            1301,
                            1,
                            message -> {},
                            registry)) {
                world.select(generic.name(), RECEIVERS, true);
                enterScene(world, registry, 218);
                var definition = registry.comlinks().get("another_trace");
                check(definition != null, "imported catalogue supplies the generic comlink graph");
                world.townInvocation(start("another_trace", 120));
                check(definition.initial().equals(node(world)), "method 3 opens the imported initial node");
                int oid = sceneOid(world);
                for (int step = 0; step < 3; step++) world.conversationInvocation(response(oid, 0, 121 + step));
                check("node_end".equals(node(world)), "imported chain reaches its closing screen");
                world.conversationInvocation(response(oid, 0, 124));
                var genericAfter = owner.worldProfile(generic.name(), 1);
                check(
                        node(world) == null
                                && genericAfter.progress().prestige()
                                        == genericBefore.progress().prestige()
                                                + content.missions().prestige("another_trace")
                                && genericAfter.revision() == genericBefore.revision() + 1,
                        "generic comlink closes and settles once with catalogue prestige");
                check(
                        count(genericAfter, "Rarity/Spark of Life") - count(genericBefore, "Rarity/Spark of Life") == 3,
                        "generic comlink pays its catalogue grant");
                world.townInvocation(start("another_trace", 125));
                boolean replay = registry.missions()
                        .eligible(
                                "another_trace",
                                owner.worldProfile(generic.name(), 1).progress(),
                                world.completedOpeningKeys());
                check(
                        owner.worldProfile(generic.name(), 1).equals(genericAfter) && replay == (node(world) != null),
                        "a completed comlink pays nothing again and reopens only under the stock replay rule: eligible="
                                + replay + " node=" + node(world));
            }
            // Rank 1.1 is the Rescue Camp briefing: pressing START on its card from Haven forces
            // travel to Rescue Camp 217, where Rhendon is talked to in the scene. The card is
            // never a phantom comlink and must not answer an internal error or eligibility hint.
            var briefingStore = new CharacterStore(
                    db, db.create("BriefingOwner", protection, false), "BriefingOwner", content.items());
            var briefing = briefingStore.create(knight("Briefing-Haven"));
            var briefingSocket = new RecordingSocket();
            try (var output = new SessionOutput(briefingSocket);
                    var world = new WorldSession(
                            briefingSocket,
                            briefingStore,
                            output,
                            new SessionCodec(),
                            1401,
                            1,
                            message -> {},
                            registry)) {
                world.select(briefing.name(), RECEIVERS, true);
                enterScene(world, registry, 1);
                long mark = briefingSocket.mark();
                world.townInvocation(start(OpeningMission.SECURING_CAMP.id(), 130));
                var move = world.runtime().portalMove();
                check(
                        move != null
                                && move.destination().map().id() == 217
                                && move.destination().map().zone() == 16777221,
                        "Securing Camp start from Haven installs forced travel to Rescue Camp 217");
                await(() -> briefingSocket.since(mark).length() > 0);
                String forced = briefingSocket.since(mark);
                check(
                        node(world) == null && !forced.contains("m.internal_error") && !forced.contains("m.elig_not"),
                        "the scene-bound Rescue Camp briefing opens no phantom comlink and answers no ineligible hint");
                enterScene(world, registry, 217);
                check(
                        world.currentScene().map().id() == 217 && node(world) == null,
                        "forced travel enters Rescue Camp 217");
                long refused = briefingSocket.mark();
                world.townInvocation(start("arbitrary_mission", 131));
                await(() -> briefingSocket.since(refused).contains("Unknown mission"));
                check(
                        node(world) == null
                                && !briefingSocket.since(refused).contains("m.internal_error")
                                && !briefingSocket.since(refused).contains("m.elig_not"),
                        "an unknown mission card answers plain refusal text from the Rescue Camp");
            }
            // The five rank NPC conversations whose stock A dialogue is empty or a town launch are
            // pinned comlinks (import_rank_npc_comlinks.py). Pressing START on such a card must open
            // the NPC's B dialogue and settle its catalogue grant, never answer m.internal_error.
            var alchemyStore = new CharacterStore(
                    db, db.create("AlchemyOwner", protection, false), "AlchemyOwner", content.items());
            var alchemist = alchemyStore.create(knight("Comlink-Alchemy"));
            int alchemyWorld = alchemyStore.worldProfile(alchemist.name(), 1).worldId();
            db.write(c -> {
                try (var s = c.prepareStatement(
                        "INSERT INTO metadata(key,value) VALUES(?,41) ON CONFLICT(key) DO UPDATE SET value=41")) {
                    s.setString(1, "knight.progress." + alchemyWorld + ".rank");
                    s.executeUpdate();
                }
                return null;
            });
            var alchemySocket = new RecordingSocket();
            try (var output = new SessionOutput(alchemySocket);
                    var world = new WorldSession(
                            alchemySocket,
                            alchemyStore,
                            output,
                            new SessionCodec(),
                            1501,
                            1,
                            message -> {},
                            registry)) {
                world.select(alchemist.name(), RECEIVERS, true);
                enterScene(world, registry, 1);
                var alchemyBefore = alchemyStore.worldProfile(alchemist.name(), 1);
                world.townInvocation(start("advanced_alchemy", 140));
                check(
                        "node_1".equals(node(world)) && !alchemySocket.contains("m.internal_error"),
                        "a pinned rank NPC conversation opens from its mission card");
                int oid = sceneOid(world);
                world.conversationInvocation(response(oid, 0, 141));
                world.conversationInvocation(response(oid, 0, 142));
                check("node_end".equals(node(world)), "the pinned chain reaches its closing screen");
                world.conversationInvocation(response(oid, 0, 143));
                var alchemyAfter = alchemyStore.worldProfile(alchemist.name(), 1);
                int brandish =
                        count(alchemyAfter, "Weapon/Sword/Brandish") - count(alchemyBefore, "Weapon/Sword/Brandish");
                check(
                        node(world) == null && alchemyAfter.revision() == alchemyBefore.revision() + 1 && brandish == 1,
                        "the pinned comlink settles once and pays its mission grant");
            }
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println(
                "PASS: native First Contact B and Welcome to Haven attempts, earlier opening replay from Haven, delivered-comlink reconnect skip, pinned rank NPC comlink open/settle, all captured panels, ownership, eligibility, invalid/duplicate responses, rollback/retry, exact rewards and completion publication (post-floor checkpoints; synthetic Camp geometry)");
    }

    private static WorldProfile checkpoint(
            Database db, CharacterStore owner, Knight knight, SceneRegistry registry, OpeningMission target)
            throws Exception {
        // Legacy route fixture, not the current Crash Site -> Haven settlement.
        var profile = owner.worldProfile(knight.name(), 1);
        int world = profile.worldId();
        db.write(c -> {
            try (var s = c.prepareStatement("UPDATE metadata SET value=1 WHERE key=?")) {
                s.setString(1, "world." + world + ".opening-stage");
                s.executeUpdate();
            }
            return null;
        });
        profile = owner.worldProfile(knight.name(), 1);
        profile = owner.knightStory(
                        knight.id(), 1, profile, List.of(new KnightMemory("talkedRhendonRC", true)), List.of())
                .profile();
        for (var mission : OpeningMission.values()) {
            if (mission == target) break;
            profile = owner.services()
                    .openingMissions(registry.town(), registry.missions())
                    .complete(owner.accountId(), knight.id(), 1, profile, mission.id(), mission.gate() ? "EASY" : null)
                    .profile();
        }
        return profile;
    }

    private static void enterScene(WorldSession world, SceneRegistry registry, int sceneId) throws Exception {
        var map = registry.catalog().scene(sceneId);
        // KnightMarshaller 11 is the Ready Room return request; outside it the same call is
        // the live-scene /haven command and would install a forced move before the zone move.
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

    private static int sceneOid(WorldSession world) throws Exception {
        synchronized (world) {
            return world.currentScene().oid();
        }
    }

    private static void enter(WorldSession world, SceneRegistry registry, OpeningMission mission) throws Exception {
        var map = registry.catalog().scene(OpeningComlinks.scene(mission));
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

    private static int count(WorldProfile profile, String config) {
        return profile.items().stream()
                .filter(i -> i.config().equals(config))
                .mapToInt(WorldProfile.Item::count)
                .sum();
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

    private static SessionDecoder.Invocation start(String id, int request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                3,
                List.of(
                        id,
                        new SessionDecoder.Listener(
                                "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller",
                                (short) request)));
    }

    private static SessionDecoder.Invocation response(int oid, int choice, int request) {
        return new SessionDecoder.Invocation(
                oid,
                SceneConversation.SERVICE,
                1,
                List.of(
                        choice,
                        new SessionDecoder.Listener(
                                "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller",
                                (short) request)));
    }

    private static String node(WorldSession world) {
        return world.conversationNode();
    }

    private static void refuse(Operation op) throws Exception {
        try {
            op.run();
            throw new AssertionError("Unauthorized selection accepted");
        } catch (IOException | CharacterStore.Refused expected) {
        }
    }

    private interface Operation {
        void run() throws Exception;
    }

    private interface Check {
        boolean ok() throws Exception;
    }

    private static void await(Check check) throws Exception {
        long end = System.nanoTime() + 4_000_000_000L;
        while (System.nanoTime() < end) {
            if (check.ok()) return;
            Thread.sleep(10);
        }
        throw new AssertionError("Timed out awaiting comlink state/publication");
    }

    private static final class RecordingSocket extends Socket {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public OutputStream getOutputStream() {
            return bytes;
        }

        synchronized boolean contains(String text) {
            return bytes.toString(java.nio.charset.StandardCharsets.ISO_8859_1).contains(text);
        }

        synchronized long mark() {
            return bytes.size();
        }

        synchronized String since(long mark) {
            var all = bytes.toByteArray();
            int start = (int) Math.min(mark, all.length);
            return new String(all, start, all.length - start, java.nio.charset.StandardCharsets.ISO_8859_1);
        }
    }
}
