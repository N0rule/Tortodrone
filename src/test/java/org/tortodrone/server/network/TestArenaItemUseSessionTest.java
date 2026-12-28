package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.protocol.*;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.resources.ContentRegistry;
import org.tortodrone.storage.Database;
import org.tortodrone.world.*;

/** Real session item use over the prepared test arenas: respawn-pad vials and Ultra Orbital
 *  Barrier capsules travel pickup -> native ItemMarshaller 15 -> scene item action. */
public final class TestArenaItemUseSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);
    private static final String CONFIRM = "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller";

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-test-arena-use-");
        try {
            var db = new Database(home, true);
            var protection = new Passwords.Protection(new byte[16], new byte[32]);
            vialPad(content, registry, db, protection, 0, -22f, 2f);
            vialPad(content, registry, db, protection, 1, 21f, 2f);
            barrierPads(content, registry, db, protection);
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println(
                "PASS: PvP spawn pads collect and use Fire Vials, and all four combat lab Ultra Orbital Barrier capsules emit two Orbital/Barrier projectiles without errors");
    }

    private static void vialPad(
            ContentRegistry content,
            SceneRegistry registry,
            Database db,
            Passwords.Protection protection,
            int index,
            float x,
            float y)
            throws Exception {
        int account = db.create("VialOwner" + index, protection, false);
        var store = new CharacterStore(db, account, "VialOwner" + index, content.items());
        var knight = store.create(knight(index == 0 ? "Vial-Knight-Left" : "Vial-Knight-Right"));
        var socket = new RecordingSocket();
        try (var output = new SessionOutput(socket);
                var world = new WorldSession(
                        socket,
                        store,
                        output,
                        new SessionCodec(content.items()),
                        2101 + index,
                        1,
                        message -> {},
                        registry)) {
            world.select(knight.name(), RECEIVERS);
            enter(world, registry, 1501);
            check(world.membership().teleport(x, y, 0), "the knight stands on the PvP respawn pad");
            long item = awaitItem(world, "Pickup/Vial/Fire Vial");
            int mark = socket.mark();
            short request = (short) (10 + index);
            check(world.invocation(use(item, request)), "native ItemMarshaller 15 handles the vial");
            await(() -> socket.confirmedSince(mark, request) && hasLift(snapshot(world)) && !temporary(world, item));
            check(hasLift(snapshot(world)), "a used Fire Vial creates its native carried DungeonLift");
            check(!temporary(world, item), "a used temporary Fire Vial leaves the carried inventory on publication");
            check(
                    !world.isClosed() && world.currentScene().simulation().failure() == null,
                    "vial use leaves the arena scene healthy");
        }
    }

    private static void barrierPads(
            ContentRegistry content, SceneRegistry registry, Database db, Passwords.Protection protection)
            throws Exception {
        int account = db.create("BarrierOwner", protection, false);
        var store = new CharacterStore(db, account, "BarrierOwner", content.items());
        var knight = store.create(knight("Barrier-Knight"));
        var pads = List.of(
                new Pad(3.6000013f, 3.5f, "Pickup/Capsule/Orbital Barrier/Fire Barrier, Ultra"),
                new Pad(6.000001f, 3.5f, "Pickup/Capsule/Orbital Barrier/Freeze Barrier, Ultra"),
                new Pad(8.400001f, 3.5f, "Pickup/Capsule/Orbital Barrier/Shock Barrier, Ultra"),
                new Pad(10.8f, 3.5f, "Pickup/Capsule/Orbital Barrier/Poison Barrier, Ultra"));
        var socket = new RecordingSocket();
        try (var output = new SessionOutput(socket);
                var world = new WorldSession(
                        socket, store, output, new SessionCodec(content.items()), 2110, 1, message -> {}, registry)) {
            world.select(knight.name(), RECEIVERS);
            enter(world, registry, 1500);
            int request = 20;
            for (var pad : pads) {
                check(world.membership().teleport(pad.x, pad.y, 0), "the knight stands on the capsule pad");
                long item = awaitItem(world, pad.item);
                var before = ids(snapshot(world));
                int mark = socket.mark();
                short reply = (short) request++;
                check(world.invocation(use(item, reply)), "native ItemMarshaller 15 handles the barrier capsule");
                await(() -> socket.confirmedSince(mark, reply)
                        && barrierProjectiles(snapshot(world), before) == 2
                        && !temporary(world, item));
                check(
                        barrierProjectiles(snapshot(world), before) == 2,
                        "the Ultra barrier capsule emits two Orbital/Barrier projectiles");
                check(!temporary(world, item), "the used barrier capsule leaves the temporary inventory");
                check(
                        !world.isClosed() && world.currentScene().simulation().failure() == null,
                        "barrier capsule use leaves the combat lab scene healthy");
                await(() -> playerActivity(world) != org.tortodrone.world.TownMovement.USE_ITEM);
            }
        }
    }

    private static int barrierProjectiles(SceneSnapshot snapshot, Set<Integer> before) {
        long count = snapshot.actors().stream()
                .filter(a -> !before.contains(a.id()))
                .filter(a -> a.projectile() != null
                        && "ORBITAL".equals(a.projectile().nativeType())
                        && a.projectile().config() != null
                        && "Orbital/Barrier".equals(a.projectile().config().name()))
                .count();
        return (int) count;
    }

    private static Set<Integer> ids(SceneSnapshot snapshot) {
        var ids = new HashSet<Integer>();
        for (var actor : snapshot.actors()) ids.add(actor.id());
        return ids;
    }

    private static boolean hasLift(SceneSnapshot snapshot) {
        return snapshot.actors().stream()
                .anyMatch(a ->
                        a.entity() != null && "DungeonLift".equals(a.entity().kind()));
    }

    private static int playerActivity(WorldSession world) {
        int id = world.currentProfile().worldId();
        return snapshot(world).players().stream()
                .filter(p -> p.id() == id)
                .findFirst()
                .map(ActorState::activity)
                .orElse(-1);
    }

    private static SceneSnapshot snapshot(WorldSession world) {
        synchronized (world) {
            return world.currentScene().simulation().snapshot();
        }
    }

    private static boolean temporary(WorldSession world, long id) {
        synchronized (world) {
            return world.temporaryItems().containsKey(id);
        }
    }

    private static long awaitItem(WorldSession world, String config) throws Exception {
        long until = System.nanoTime() + 8_000_000_000L;
        while (System.nanoTime() < until) {
            synchronized (world) {
                for (var item : world.temporaryItems().values()) {
                    if (item.config().equals(config)) return item.id();
                }
            }
            if (world.isClosed()) throw new AssertionError("Session closed awaiting pickup " + config);
            Thread.sleep(10);
        }
        throw new AssertionError("Timed out awaiting pickup " + config);
    }

    private static SessionDecoder.Invocation use(long id, short request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.ITEM_SERVICE,
                15,
                Arrays.asList(id, null, new SessionDecoder.Listener(CONFIRM, request)));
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

    private record Pad(float x, float y, String item) {}

    private interface Check {
        boolean ok() throws Exception;
    }

    private static void await(Check check) throws Exception {
        long until = System.nanoTime() + 8_000_000_000L;
        while (System.nanoTime() < until) {
            if (check.ok()) return;
            Thread.sleep(10);
        }
        throw new AssertionError("Timed out awaiting test arena item use");
    }

    private static final class RecordingSocket extends Socket {
        private final List<byte[]> frames = new ArrayList<>();

        @Override
        public OutputStream getOutputStream() {
            return new OutputStream() {
                public void write(int value) {
                    throw new AssertionError("Whole frames required");
                }

                public void write(byte[] bytes) {
                    synchronized (RecordingSocket.this) {
                        frames.add(bytes.clone());
                    }
                }
            };
        }

        synchronized int mark() {
            return frames.size();
        }

        synchronized List<byte[]> since(int mark) {
            return List.copyOf(frames.subList(Math.min(mark, frames.size()), frames.size()));
        }

        boolean confirmedSince(int mark, short request) {
            int expected = (request << 16) | 0x0100;
            for (var frame : since(mark)) {
                if (frame.length >= 4
                        && ByteBuffer.wrap(frame, frame.length - 4, 4).getInt() == expected) return true;
            }
            return false;
        }
    }
}
