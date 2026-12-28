package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.town.TownCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.protocol.*;
import org.tortodrone.resources.SceneCatalog;
import org.tortodrone.storage.Database;
import org.tortodrone.world.*;

/** Native inventory Use dispatch and dialog ownership, on a disposable authenticated session. */
public final class TownServicesSessionTest {
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("tortodrone-town-services-");
        var previous = org.tortodrone.world.SceneRegistry.system();
        try {
            var db = new Database(home, true);
            int account = db.create("Alice", new Passwords.Protection(new byte[16], new byte[32]), false);
            var items = ItemCatalog.load(org.tortodrone.support.ContentFixture.path("items/catalog.json"));
            var characters = new CharacterStore(db, account, "Alice", items);
            var knight = characters.create(new Knight(
                    0,
                    "Service-Knight",
                    "Gear/Helm/Spiral Sallet (Blue)",
                    "Gear/Armor/Spiral Culet (Blue)",
                    null,
                    null,
                    "Blue",
                    1,
                    2,
                    0,
                    0));
            db.setCurrency(
                    "Alice", knight.name(), account, -1, org.tortodrone.core.character.Currency.ENERGY, 1_000_000);
            db.setCurrency("Alice", knight.name(), account, -1, org.tortodrone.core.character.Currency.CROWNS, 10_000);
            String recipe = "Recipe/Armor/Padded Armor Recipe";
            String paper = "Upgrade/Wrapping Paper/Checker Wrapping (Blue)";
            db.grantItems("Alice", knight.name(), -1, -1, items.require(recipe), 2, -1, -1);
            db.grantItems("Alice", knight.name(), -1, -1, items.require("Upgrade/Rename Knight"), 1, -1, -1);
            db.grantItems("Alice", knight.name(), -1, -1, items.require(paper), 1, -1, -1);
            db.grantItems("Alice", knight.name(), -1, -1, items.require("Weapon/Sword/Calibur"), 1, -1, -1);
            var scenes = new SceneRegistry(SceneCatalog.load(org.tortodrone.support.ContentFixture.path("maps")));
            scenes.town(TownCatalog.load(org.tortodrone.support.ContentFixture.path("town/catalog.json")));
            org.tortodrone.world.SceneRegistry.install(scenes);
            var frames = new java.util.concurrent.LinkedBlockingQueue<byte[]>();
            var socket = new Socket() {
                public OutputStream getOutputStream() {
                    return new OutputStream() {
                        public void write(int value) {
                            throw new AssertionError("Expected complete downstream frames");
                        }

                        public void write(byte[] frame) {
                            frames.add(frame);
                        }
                    };
                }
            };
            try (var output = new SessionOutput(socket);
                    var world = new WorldSession(
                            socket, characters, output, new SessionCodec(items), 1001, 1, m -> {}, scenes)) {
                world.select(knight.name(), Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0));
                drain(output, frames);
                world.subscribe((short) 1);
                var firstFrame = frames.poll(3, java.util.concurrent.TimeUnit.SECONDS);
                check(firstFrame != null, "initial Town subscription publishes before readiness");
                try (var in = new DataInputStream(new ByteArrayInputStream(firstFrame))) {
                    in.readInt();
                    check(
                            in.readShort() < 0
                                    && in.readUTF().equals("com.threerings.presents.net.UpdateThrottleMessage"),
                            "fresh Haven configures the shared native TCP queue before its scene snapshot");
                    check(
                            in.readShort() == -1
                                    && in.readInt() == SessionCodec.TCP_MESSAGES_PER_SECOND
                                    && in.read() == -1,
                            "bounded native TCP throttle payload");
                }
                drain(output, frames);
                world.unsubscribe();
                world.subscribe((short) 2);
                var repeated = frames.poll(3, java.util.concurrent.TimeUnit.SECONDS);
                check(repeated != null, "resubscription publishes a scene");
                check(
                        !new String(repeated, java.nio.charset.StandardCharsets.ISO_8859_1)
                                .contains("UpdateThrottleMessage"),
                        "resubscription retains the connection throttle");
                world.entered();
                long id = db.worldProfile(account, knight.id(), 1).items().stream()
                        .filter(i -> i.config().equals(recipe))
                        .findFirst()
                        .orElseThrow()
                        .id();
                var confirm = new SessionDecoder.Listener(
                        "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller", (short) 7);
                check(
                        world.townInvocation(new SessionDecoder.Invocation(3, 9, 1, List.of(id, confirm))),
                        "stock Trash dispatches to the deletion handler");
                var trashed = db.worldProfile(account, knight.id(), 1);
                long trashedItem = id;
                check(
                        trashed.town().recipes().isEmpty()
                                && trashed.items().stream().noneMatch(i -> i.id() == trashedItem),
                        "Trash deletes the whole owned item and never touches recipes");
                db.grantItems("Alice", knight.name(), -1, -1, items.require(recipe), 1, -1, -1);
                id = db.worldProfile(account, knight.id(), 1).items().stream()
                        .filter(i -> i.config().equals(recipe))
                        .findFirst()
                        .orElseThrow()
                        .id();
                var use = new SessionDecoder.Invocation(3, 9, 15, Arrays.asList(id, null, confirm));

                var simulation = world.currentScene().simulation();
                var baseline = simulation.snapshot();
                check(world.townInvocation(use), "stock inventory Use reaches the recipe handler");
                var learnedEffects = simulation.snapshot().effectsSince(baseline);
                check(
                        learnedEffects.size() == 1
                                && learnedEffects.getFirst().config().name().equals("Player/Learn Recipe")
                                && learnedEffects.getFirst().ownerOid() == 0,
                        "committed recipe effect reaches learner and observers");
                var learned = db.worldProfile(account, knight.id(), 1);
                check(
                        learned.town().recipes().size() == 1
                                && learned.items().stream()
                                                .filter(i -> i.config().equals(recipe))
                                                .mapToInt(WorldProfile.Item::count)
                                                .sum()
                                        == 1,
                        "native Use consumes one recipe and publishes the learned book");
                world.townInvocation(use);
                check(
                        simulation.snapshot().effectsSince(baseline).size() == 1,
                        "failed duplicate recipe Use cannot replay its effect");
                check(
                        db.worldProfile(account, knight.id(), 1).equals(learned),
                        "duplicate Use preserves recipes, currency, revision and remaining item");
                var giftState = db.worldProfile(account, knight.id(), 1);
                long paperId = giftState.items().stream()
                        .filter(i -> i.config().equals(paper))
                        .findFirst()
                        .orElseThrow()
                        .id();
                long giftSwordId = giftState.items().stream()
                        .filter(i -> i.config().equals("Weapon/Sword/Calibur"))
                        .findFirst()
                        .orElseThrow()
                        .id();
                var wrapConfirm = new SessionDecoder.Listener(
                        "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller", (short) 20);
                check(
                        world.townInvocation(new SessionDecoder.Invocation(
                                3,
                                9,
                                16,
                                List.of(
                                        paperId,
                                        new org.tortodrone.core.wire.Multiset(Map.of(giftSwordId, 1)),
                                        "For a friend",
                                        wrapConfirm))),
                        "stock gift wrap method 16 dispatches");
                var wrapped = db.worldProfile(account, knight.id(), 1);
                long giftBoxId = wrapped.items().stream()
                        .filter(i -> i.gift() != null)
                        .mapToLong(WorldProfile.Item::id)
                        .findFirst()
                        .orElseThrow();
                check(
                        wrapped.items().stream().noneMatch(i -> i.id() == giftSwordId),
                        "wrapping moves the item into the native gift box");
                var unwrapResult = new SessionDecoder.Listener(
                        "com.threerings.presents.data.InvocationMarshaller$ResultMarshaller", (short) 21);
                check(
                        world.townInvocation(new SessionDecoder.Invocation(3, 9, 14, List.of(giftBoxId, unwrapResult))),
                        "stock gift unwrap method 14 dispatches");
                var unwrapped = db.worldProfile(account, knight.id(), 1);
                check(
                        unwrapped.items().stream().anyMatch(i -> i.config().equals("Weapon/Sword/Calibur"))
                                && unwrapped.items().stream().noneMatch(i -> i.id() == giftBoxId),
                        "unwrapping restores the wrapped item and consumes the box");
                check(
                        world.guildInvocation(new SessionDecoder.Invocation(
                                3, SessionCodec.GUILD_SERVICE, 8, List.of("Gift Guild", confirm))),
                        "guild formation dispatches on the current service");
                int guildId = Math.toIntExact(characters
                        .services()
                        .guilds()
                        .guildOf(db.worldProfile(account, knight.id(), 1).worldId())
                        .id());
                var hallGlobalConfirm = new SessionDecoder.Listener(
                        "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller", (short) 22);
                check(
                        world.guildInvocation(new SessionDecoder.Invocation(
                                3,
                                SessionCodec.GUILD_SERVICE,
                                20,
                                List.of(
                                        guildId,
                                        new org.tortodrone.core.wire.EnumValue(
                                                "com.threerings.projectx.guild.data.HallGlobalType", 0),
                                        hallGlobalConfirm))),
                        "guild hall theme dialog method 20 uses the current confirm listener");
                var hallOpenConfirm = new SessionDecoder.Listener(
                        "com.threerings.presents.data.InvocationMarshaller$ConfirmMarshaller", (short) 23);
                check(
                        world.guildInvocation(new SessionDecoder.Invocation(
                                3, SessionCodec.GUILD_SERVICE, 17, List.of(guildId, true, hallOpenConfirm))),
                        "guild hall open flag dispatches");
                check(world.ownsOpenHall(SessionCodec.OPEN_HALL_OID), "bootstrap open hall object is owned");
                drain(output, frames);
                world.subscribeOpenHall((short) 44);
                var openHallFrame = frames.poll(3, java.util.concurrent.TimeUnit.SECONDS);
                check(openHallFrame != null, "open hall subscription publishes a snapshot frame");
                try (var in = new DataInputStream(new ByteArrayInputStream(openHallFrame))) {
                    in.readInt();
                    short typeCode = in.readShort();
                    if (typeCode < 0) in.readUTF();
                    check(in.readShort() == 44, "open hall snapshot keeps the subscribe message id");
                    check(
                            new String(openHallFrame, java.nio.charset.StandardCharsets.ISO_8859_1)
                                    .contains("Gift Guild"),
                            "open hall snapshot carries the open guild's name");
                }
                var energyOffer = characters.services().depot(scenes.town()).catalog().offers().stream()
                        .filter(o -> o.enabled()
                                && o.good().energy() > 0
                                && o.good().limit() == 0
                                && items.find(o.good().item()).grantable())
                        .findFirst()
                        .orElseThrow();
                var offerReply = new SessionDecoder.Listener(
                        "com.threerings.presents.data.InvocationMarshaller$ResultMarshaller", (short) 19);
                world.townInvocation(new SessionDecoder.Invocation(3, 16, 5, List.of(offerReply)));
                var energyBaseline = simulation.snapshot();
                var beforePurchase = db.worldProfile(account, knight.id(), 1);
                world.townInvocation(new SessionDecoder.Invocation(3, 16, 14, List.of(energyOffer.id(), -1, confirm)));
                check(
                        db.worldProfile(account, knight.id(), 1).equals(beforePurchase)
                                && simulation
                                        .snapshot()
                                        .effectsSince(energyBaseline)
                                        .isEmpty(),
                        "refused purchase preserves balance, inventory and effects");
                world.townInvocation(new SessionDecoder.Invocation(
                        3, 16, 14, List.of(energyOffer.id(), energyOffer.good().energy(), confirm)));
                check(
                        db.worldProfile(account, knight.id(), 1).energy()
                                == beforePurchase.energy() - energyOffer.good().energy(),
                        "native purchase commits Energy debit");
                var energyEffects = simulation.snapshot().effectsSince(energyBaseline);
                check(
                        energyEffects.size() == 1
                                && energyEffects.getFirst().config().name().equals("Energy Spent")
                                && energyEffects.getFirst().ownerOid() == 0,
                        "committed Energy purchase effect reaches buyer and observers");
                learned = db.worldProfile(account, knight.id(), 1);
                var temporary = world.temporaryItems();
                temporary.put(
                        -1L,
                        new WorldProfile.Item(
                                -1,
                                WorldProfile.Slot.OTHER,
                                "Gear/Dungeon/Vitapod/Health +01",
                                null,
                                0,
                                0,
                                false,
                                false,
                                false,
                                1,
                                false));
                temporary.put(
                        -2L,
                        new WorldProfile.Item(
                                -2, WorldProfile.Slot.OTHER, recipe, null, 0, null, false, false, false, 1, true));
                temporary.put(
                        -3L,
                        new WorldProfile.Item(
                                -3, WorldProfile.Slot.OTHER, recipe, null, 0, null, false, false, false, 3, false));
                world.townInvocation(new SessionDecoder.Invocation(3, 9, 1, List.of(-1L, confirm)));
                world.townInvocation(new SessionDecoder.Invocation(3, 9, 1, List.of(-2L, confirm)));
                check(
                        temporary.containsKey(-1L) && temporary.containsKey(-2L),
                        "temporary equipped and permanent items cannot be trashed");
                world.townInvocation(new SessionDecoder.Invocation(3, 9, 1, List.of(-3L, confirm)));
                world.townInvocation(new SessionDecoder.Invocation(3, 9, 1, List.of(-3L, confirm)));
                check(
                        !temporary.containsKey(-3L)
                                && db.worldProfile(account, knight.id(), 1).equals(learned),
                        "temporary stack Trash and replay leave persistent state unchanged");
                temporary.clear();
                check(
                        world.townInvocation(new SessionDecoder.Invocation(3, 1, 2, List.of(confirm))),
                        "native rename eligibility callback is implemented");
                world.townInvocation(new SessionDecoder.Invocation(3, 1, 8, List.of("Renamed-Knight", confirm)));
                check(
                        characters.roster().getFirst().name().equals("Renamed-Knight"),
                        "native rename updates the connected character store");
                check(world.takeRenameDisconnect(), "rename ends the native session");
                var store = new org.tortodrone.storage.TownStore(db, items, scenes.town());
                try {
                    store.canRename(account, knight.id(), 1);
                    check(false, "renaming inside thirty days is refused");
                } catch (IOException failure) {
                    check(
                            failure.getMessage().equals("m.rename_too_soon"),
                            "thirty-day rename clock is the official refusal");
                }
                // Depot replacement and late close must not erase a newer dialog.
                var open = WorldSession.class.getDeclaredMethod(
                        "openTownDialog", TownCatalog.Station.class, ActorState.class);
                open.setAccessible(true);
                var station = scenes.town().station("Shop/Haven/Exchange");
                open.invoke(world, station, null);
                long first = world.townDialogCreated();
                open.invoke(world, station, null);
                long second = world.townDialogCreated();
                check(second > first, "replacement dialog has a fresh ownership token");
                int oid = world.currentScene().oid();
                check(
                        world.townInvocation(new SessionDecoder.Invocation(oid, 6, 1, List.of(first))),
                        "stale dialog close is handled without dispatching an unrelated operation");
                check(world.townDialogOpen(), "stale close preserves the newer depot");
                world.townInvocation(new SessionDecoder.Invocation(oid, 6, 1, List.of(second)));
                check(!world.townDialogOpen(), "matching close releases the native modal dialog");
                check(
                        world.townInvocation(new SessionDecoder.Invocation(oid, 6, 1, List.of(second))),
                        "repeated close is idempotently acknowledged");
            }
            System.out.println(
                    "PASS: native recipe/Energy effects, gift wrap/unwrap, guild dialog callback, purchase refusal/rollback, rename dispatch and Depot dialog ownership/close lifecycle");
        } finally {
            org.tortodrone.world.SceneRegistry.install(previous);
            try (var paths = Files.walk(home)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void drain(SessionOutput output, java.util.concurrent.BlockingQueue<byte[]> frames)
            throws Exception {
        byte[] marker = new byte[] {0};
        output.send(() -> marker);
        for (; ; ) {
            byte[] frame = frames.poll(3, java.util.concurrent.TimeUnit.SECONDS);
            check(frame != null, "queued output drains");
            if (frame == marker) return;
        }
    }
}
