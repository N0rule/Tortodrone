package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/** Mineral nodes, deposits and the slot-5 carry, checked against the native config semantics. */
public final class MineralTest {
    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var map = content.scenes().scene(337);
        var world = new SceneEntities(map.content(), map.collision());
        world.world(map.loot(), 0, 1f);
        // The scene constructor stamps its startup actors with the process clock, so every
        // fixture stamp stays ahead of it instead of assuming a fresh JVM.
        int base = SceneClock.now() + 1000;

        // A mineral node's Shutdown spawns Treasure/Mineral/<Theme> Deposit, which resolves one
        // Mineral/Dungeon/<Theme> Deposit <size> and becomes a standing Mineral/Base actor.
        var nodeFields = new TreeMap<String, String>();
        nodeFields.put("native-type", "com.threerings.projectx.dungeon.data.actor.Block");
        nodeFields.put("config", "Block/Mineral/Crimsonite Node");
        nodeFields.put("kind", "StoneBlock");
        nodeFields.put("block-hits", "3");
        nodeFields.put("radius", "0.4");
        var nodeSpec = new SceneContent.Spec(nodeFields);
        var node = world.spawn(new SceneContent.Entry("fixture-node", 1, 2, 0, nodeSpec), nodeSpec, null, base);
        world.dropMineralNode(node, base + 1);
        var deposits = world.entityValues().stream()
                .filter(e -> e.config.name().equals("Mineral/Base"))
                .toList();
        check(deposits.size() == 1, "a broken mineral node leaves one standing Mineral/Base deposit");
        var deposit = deposits.getFirst();
        var arguments = deposit.spec.config().arguments();
        var meta = (StarterCatalog.Model) arguments.get("Meta Mineral");
        var model = (StarterCatalog.Model) arguments.get("Model");
        var description = (StarterCatalog.Model) arguments.get("Description");
        check(
                meta != null
                        && meta.name().equals(deposit.spec.text("mineral-config", ""))
                        && deposit.spec.text("mineral-config", "").startsWith("Mineral/Dungeon/Crimsonite Deposit "),
                "the deposit names its own Mineral/Dungeon item: " + deposit.spec.text("mineral-config", ""));
        check(
                model != null
                        && model.name().equals("item/live/mineral/model.dat")
                        && "mineral-Red".equals(model.arguments().get("Color"))
                        && String.valueOf(model.arguments().get("Mesh")).startsWith("mesh"),
                "the standing actor carries the themed mineral mesh: " + model);
        check(
                description != null
                        && description.name().equals("Mineral/Description")
                        && String.valueOf(description.arguments().get("Name")).startsWith("m.crimsonite_deposit_"),
                "the deposit description is its own name key: " + description);
        check(
                deposit.mineral != null && deposit.mineral.count() >= 1 && deposit.mineral.count() <= 6,
                "the carry keeps the rarity's native 1/2/4/6 count");

        // Lift equips the deposit; taking damage tosses it one Toss Distance ahead.
        var player = new ActorState(
                7, 1001, "Fixture", 0, 1000, 1, 2, 0, 0, 0, new StarterCatalog.Model("Fixture", Map.of()));
        var taken = world.takeMineral(deposit.id, player, base + 2);
        check(taken != null && taken.equals(deposit.mineral), "lifting a deposit takes its MineralCarry");
        check(deposit.destroyed == base + 2, "the lifted actor is consumed");
        check(world.takeMineral(deposit.id, player, base + 3) == null, "a consumed deposit cannot be lifted twice");
        world.dropMineral(taken, player, base + 4);
        var dropped = world.entityValues().stream()
                .filter(e -> e.mineral != null && e.destroyed == Integer.MAX_VALUE)
                .toList();
        check(dropped.size() == 1, "the tossed deposit becomes one standing actor again");
        var tossed = dropped.getFirst();
        check(
                Math.abs(tossed.x - (player.x() + .75f)) < .0001f && tossed.rotation == player.rotation(),
                "the toss lands one native Toss Distance ahead");
        check(
                "boolean|true".equals(tossed.spec.fields().get("config.argument.Decaying"))
                        && "float|0.75".equals(tossed.spec.fields().get("config.argument.Toss Distance")),
                "a tossed deposit is the native Decaying actor");
        world.advance(base + 7010, List.of(player));
        check(tossed.destroyed == tossed.created + 6000, "the native Decay Interval expires the dropped deposit");
        world.advance(base + 7110, List.of(player));
        check(world.entity(tossed.id) == null, "the expired deposit is removed after its publication grace");

        // The client draws the carried mineral from equipment slot 5 only on the dungeon knight.
        var items = content.items();
        var depositItem = items.find("Mineral/Dungeon/Crimsonite Deposit 1");
        check(depositItem != null, "the deposit item is a bound level item");
        check(
                content.equipment().find("Mineral/Dungeon/Crimsonite Deposit 1") != null,
                "the slot-5 deposit resolves zero-modifier combat gear instead of refusing the loadout");
        var material = depositItem.arguments(256).get("Material");
        check(
                material instanceof StarterCatalog.Model modelEquipped
                        && modelEquipped.name().equals("item/live/mineral/model_equipped.dat")
                        && "mineral-Red".equals(modelEquipped.arguments().get("Color"))
                        && "mesh1".equals(modelEquipped.arguments().get("Model")),
                "the deposit item exposes the native Material model arguments: " + material);
        var knight = new Knight(0, "Miner", null, null, null, null, "Blue", 0, 2, 0, 0);
        var carried = new WorldProfile(
                1,
                1,
                1,
                0,
                0,
                0,
                List.of(new WorldProfile.Item(
                        9,
                        WorldProfile.Slot.OTHER,
                        "Mineral/Dungeon/Crimsonite Deposit 1",
                        null,
                        0,
                        5,
                        false,
                        false,
                        false,
                        1,
                        false)));
        check(
                StarterCatalog.interior(knight, carried, items).arguments().containsKey("Material"),
                "the dungeon knight carries the slot-5 mineral material");
        check(
                !StarterCatalog.town(knight, carried, items).arguments().containsKey("Material"),
                "the town model never carries a dungeon mineral");
        check(
                !StarterCatalog.equipped(knight, carried, items).arguments().containsKey("Material"),
                "the held-equipment model ignores slot 5");
        System.out.println("PASS: mineral nodes spawn their native deposit, lift/toss follows the slot-5 carry,"
                + " and only the dungeon knight draws the material");
    }
}
