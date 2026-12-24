package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.OpeningMission;
import org.tortodrone.core.mission.TutorialRoute;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.protocol.*;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.storage.Database;
import org.tortodrone.support.ContentFixture;
import org.tortodrone.world.*;

/** Real exit sensor/session/storage handoff. Server-side test placement skips combat;
 * this is not a full gameplay or graphical acceptance test. */
public final class TutorialTravelSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = org.tortodrone.world.SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-tutorial-travel-");
        try {
            var db = new Database(home, true);
            int account = db.create("TravelOwner", new Passwords.Protection(new byte[16], new byte[32]), false);
            var characters = new CharacterStore(db, account, "TravelOwner", content.items());
            var knight = characters.createForOpening(
                    new Knight(
                            0,
                            "Travel-Knight",
                            "Gear/Helm/Spiral Sallet (Blue)",
                            "Gear/Armor/Spiral Culet (Blue)",
                            null,
                            null,
                            "Blue",
                            1,
                            2,
                            0,
                            0),
                    1);
            var before = characters.worldProfile(knight.name(), 1);
            var route = registry.tutorial();
            try (var socket = new RecordingSocket();
                    var output = new SessionOutput(socket);
                    var world = new WorldSession(
                            socket,
                            characters,
                            output,
                            new SessionCodec(content.items()),
                            1601,
                            1,
                            m -> {},
                            registry)) {
                world.select(knight.name(), RECEIVERS, true);
                move(world, route.source());
                world.subscribeInteriorParty((short) 2);
                world.subscribe((short) 3);
                world.entered();
                int party = registry.parties().view(world.partyMemberSnapshot()).oid();
                world.interiorPartyInvocation(report(party));
                check(
                        characters.worldProfile(knight.name(), 1).equals(before),
                        "premature report cannot skip Crash Site");
                var member = world.membership();
                var exit = route.source().content().entries().stream()
                        .filter(e -> e.key().equals(Integer.toString(TutorialRoute.EXIT)))
                        .findFirst()
                        .orElseThrow();
                check(member.teleport(exit.x(), exit.y(), 0), "server-only fixture placement at original exit");
                await(() -> world.floorReport() != null);
                synchronized (world) {
                    var pending = world.floorReport();
                    check(
                            route.exit(pending.request()) && pending.valid(),
                            "report belongs to the actual authored exit and current membership");
                    String location = "world." + before.worldId() + ".last-town-scene";
                    db.write(c -> {
                        try (var s = c.createStatement()) {
                            org.tortodrone.support.TestTriggers.create(
                                    c,
                                    "CREATE TRIGGER reject_haven BEFORE INSERT ON metadata WHEN NEW.key='" + location
                                            + "' BEGIN SELECT RAISE(ABORT,'injected Haven failure'); END");
                        }
                        return null;
                    });
                    try {
                        world.interiorPartyInvocation(report(party));
                        throw new AssertionError("Failed settlement accepted");
                    } catch (IOException expected) {
                    }
                    check(
                            characters.worldProfile(knight.name(), 1).equals(before)
                                    && characters.lastTownScene(knight.id(), 1) == 0
                                    && !world.sceneTravelPending()
                                    && pending.valid(),
                            "failed Haven write rolls back progress and publishes no travel; report remains retryable");
                    db.write(c -> {
                        try (var s = c.createStatement()) {
                            org.tortodrone.support.TestTriggers.drop(c, "reject_haven");
                        }
                        return null;
                    });
                    var finish = WorldSession.class.getDeclaredMethod("finishTutorialFloor", int.class);
                    finish.setAccessible(true);
                    check(
                            (boolean) finish.invoke(world, SceneClock.now()),
                            "same ready report retries through production settlement and handoff");
                    check(
                            world.sceneTravelPending() && !pending.valid(),
                            "successful commit retires the report before publishing movement");
                    check(
                            !socket.contains("m.welcome_to_haven_1a"),
                            "the tutorial handoff itself sends no arrival comlink dialog");
                }
                var after = characters.worldProfile(knight.name(), 1);
                check(
                        after.progress().openingStage() == 3
                                && after.progress().progressFlags() == 20
                                && characters.lastTownScene(knight.id(), 1) == 1,
                        "direct Haven checkpoint and town access committed");
                check(
                        after.items().equals(before.items())
                                && after.progress().rankPair().equals("2-1")
                                && after.progress().prestige() == 0
                                && after.town().mail().stream()
                                                .filter(m -> m.subject().equals("%uplink:s.skipped_rescue_camp"))
                                                .count()
                                        == 1,
                        "skipped Camp missions grant no receipts or prestige; arrival is 2-1 with one orientation letter");
                move(world, route.destination());
                // The comlink must ride the zone-change batch (behind moveSucceeded, before the
                // place object): the stock client defers such a dialog to the visible scene,
                // while one delivered after enteredPlace shows over its loading screen.
                await(() -> socket.contains("m.welcome_to_haven_1a"));
                check(
                        socket.indexOf("m.welcome_to_haven_1a")
                                > socket.lastIndexOf("com.threerings.whirled.zone.data.ZoneSummary"),
                        "the zone-change response delivers the arrival comlink behind moveSucceeded");
                check(
                        OpeningComlinks.get(OpeningMission.WELCOME_HAVEN)
                                .initial()
                                .equals(world.conversationNode()),
                        "the arrival comlink opens during the move, before the client can answer enteredPlace");
                world.subscribe((short) 4);
                await(() -> socket.contains("com.threerings.projectx.town.data.TownSceneObject"));
                check(
                        socket.indexOf("com.threerings.projectx.town.data.TownSceneObject")
                                > socket.indexOf("m.welcome_to_haven_1a"),
                        "the deferred comlink precedes the destination place object");
                world.entered();
                var haven = registry.destination(1, before.worldId());
                var pawn = haven.simulation().snapshot().players().stream()
                        .filter(p -> p.id() == before.worldId())
                        .findFirst()
                        .orElseThrow();
                check(
                        world.ownsScene(haven.oid())
                                && pawn.x() == route.entrance().x()
                                && pawn.y() == route.entrance().y(),
                        "forced move handshake attaches at Haven's authored spawn");
                check(
                        socket.count("m.welcome_to_haven_1a") == 1 && world.arrivalComlinkValue() == null,
                        "enteredPlace publication never re-delivers the spent arrival comlink");
                world.interiorPartyInvocation(report(party));
                check(characters.worldProfile(knight.name(), 1).equals(after), "late report does not settle twice");
            }
            try (var socket = new RecordingSocket();
                    var output = new SessionOutput(socket);
                    var world = new WorldSession(
                            socket,
                            characters,
                            output,
                            new SessionCodec(content.items()),
                            1602,
                            1,
                            m -> {},
                            registry)) {
                world.select(knight.name(), RECEIVERS, true);
                check(
                        registry.destination(1, before.worldId()).simulation().playerCount() == 0,
                        "reconnect stages in Ready Room without a world pawn");
                world.invocation(new SessionDecoder.Invocation(3, 1, 11, List.of()));
                move(world, route.destination());
                check(
                        socket.count("m.welcome_to_haven_1a") == 0 && world.arrivalComlinkValue() == null,
                        "a comlink delivered before the reconnect is not auto-opened again");
                world.subscribe((short) 5);
                world.entered();
                check(
                        world.ownsScene(
                                registry.destination(1, before.worldId()).oid()),
                        "Return to Game resumes Haven rather than Camp or Crash Site");
            }
            check(
                    registry.statuses().stream().noneMatch(s -> s.templateId() == 398)
                            && registry.destination(1, before.worldId())
                                            .simulation()
                                            .playerCount()
                                    == 0,
                    "disconnect releases private floor and Haven pawn");
            System.out.println(
                    "PASS: real Crash Site exit sensor -> floor report -> atomic Haven handoff, injected rollback/retry, authored spawn, replay protection and Ready Room reconnect (combat skipped by fixture placement)");
        } finally {
            SceneRegistry.install(previous);
            ContentFixture.delete(home);
        }
    }

    private static SessionDecoder.Invocation report(int party) {
        return new SessionDecoder.Invocation(party, SessionCodec.LEVEL_PARTY_SERVICE, 3, List.of(true));
    }

    private static void move(WorldSession world, org.tortodrone.core.world.MapScene map) throws IOException {
        world.invocation(new SessionDecoder.Invocation(
                3,
                5,
                1,
                List.of(
                        map.zone(),
                        map.id(),
                        0,
                        new SessionDecoder.Listener(
                                "com.threerings.whirled.zone.data.ZoneMarshaller$ZoneMoveMarshaller", (short) 1))));
    }

    private static Object field(WorldSession world, String name) throws Exception {
        synchronized (world) {
            var f = WorldSession.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(world);
        }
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
        throw new AssertionError("Exit sensor did not open a floor report");
    }

    private static final class RecordingSocket extends Socket {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public OutputStream getOutputStream() {
            return bytes;
        }

        boolean contains(String text) {
            return indexOf(text) >= 0;
        }

        int indexOf(String text) {
            return bytes.toString(java.nio.charset.StandardCharsets.ISO_8859_1).indexOf(text);
        }

        int lastIndexOf(String text) {
            return bytes.toString(java.nio.charset.StandardCharsets.ISO_8859_1).lastIndexOf(text);
        }

        int count(String text) {
            var all = bytes.toString(java.nio.charset.StandardCharsets.ISO_8859_1);
            int total = 0;
            for (int at = all.indexOf(text); at >= 0; at = all.indexOf(text, at + text.length())) total++;
            return total;
        }
    }
}
