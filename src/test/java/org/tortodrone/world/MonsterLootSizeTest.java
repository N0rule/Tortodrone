package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.LootCatalog;
import org.tortodrone.core.world.MonsterCatalog;
import org.tortodrone.core.world.SceneCollision;
import org.tortodrone.core.world.SceneContent;

/**
 * Phase 1 export contract: a monster's loot size is authored by its own native shut-down graph, so
 * the catalogue carries it and a kill pays the shared table without the floor carrying one. A type
 * whose loot the client delegates to a spawned actor authors no size and must pay nothing.
 */
public final class MonsterLootSizeTest {
    private MonsterLootSizeTest() {}

    public static void main(String[] args) throws Exception {
        var catalog = MonsterCatalog.load(Path.of("content/monsters"));
        var loot = LootCatalog.load(Path.of("content/loot"));

        // The size travels with the type: the catalogue id and the native actor config both answer,
        // so a floor that places the actor keeps no table of its own.
        check(
                catalog.loot("almirian_crusader", "").equals("medium"),
                "the catalogue carries the size its Monster/Loot Drop handler authors");
        check(
                catalog.loot("", "Character/NPC/Monster/Undead/Soldier/Soldier of Almire/Soldier of Almire")
                        .equals("medium"),
                "a placement resolves the same size from its native actor config alone");
        check(
                catalog.loot("trojan", "Character/NPC/Monster/Fiend/Trojan/Trojan 2")
                        .isEmpty(),
                "a type whose loot the client delegates to a spawned actor authors no size");

        // A sized monster pays on death, on bare terrain that carries no placement and no table.
        var world = scene(catalog, loot, "Character/NPC/Monster/Undead/Soldier/Soldier of Almire/Soldier of Almire", 8);
        int stamp = 2000;
        var member = List.of(knight(219, stamp));
        world.advance(stamp + 5, member);
        slash(world, stamp + 10);
        world.advance(stamp + 20, member);
        long paid = pickups(world);
        check(paid > 0, "a sized monster leaves loot pickups on death: " + paid);

        // The unsized type dies the same way and pays nothing: the drop follows the type, and the
        // client authors none for it, so the engine must not invent one.
        var bare = scene(catalog, loot, "Character/NPC/Monster/Fiend/Trojan/Trojan 2", 4);
        bare.advance(stamp + 5, member);
        slash(bare, stamp + 10);
        bare.advance(stamp + 20, member);
        check(pickups(bare) == 0, "a monster with no authored size pays nothing: " + pickups(bare));

        // Treasure/Health/Monster Health, large is a guaranteed OptionalEntry over the hearts
        // ladder. At depth 18 the band minimum is 2, so after the table's -1 value offset the
        // ladder always spends at least one Heart.
        var large = scene(catalog, loot, "Character/NPC/Monster/Undead/Deadnought", 1);
        large.world(loot, 18, 1f);
        large.advance(stamp + 5, member);
        slash(large, stamp + 10);
        large.advance(stamp + 20, member);
        check(hearts(large) >= 1, "a large monster always pays its native heart at depth 18: " + hearts(large));

        System.out.println(
                "PASS: a monster's exported loot size reaches the kill, pays the shared monster table on bare terrain, a large corpse pays the hearts ladder, and a type the client authors no size for pays nothing");
    }

    /** Heal pickups a killed monster paid: the hearts ladder is resolved on the death path. */
    private static long hearts(SceneEntities world) {
        long hearts = 0;
        for (var entity : world.entityValues()) if (entity.spec.integer("pickup-heal", 0) > 0) hearts++;
        return hearts;
    }

    /** A placement-shaped scene: the catalogue spec plus the health a placement resolves. */
    private static SceneEntities scene(MonsterCatalog catalog, LootCatalog loot, String config, int count)
            throws Exception {
        var entries = new ArrayList<SceneContent.Entry>();
        for (int index = 0; index < count; index++) {
            var fields = new TreeMap<>(catalog.fields(catalog.resolveSpawnable(config)));
            fields.put("health", "40");
            // A placement also carries the damage types its actor accepts; the type does not.
            fields.put("damage-mask", "3");
            float angle = (float) (Math.PI * 2 * index / count);
            entries.add(new SceneContent.Entry(
                    "m" + index,
                    count == 1 ? 0 : 3 * (float) Math.cos(angle),
                    count == 1 ? 0 : 3 * (float) Math.sin(angle),
                    0,
                    new SceneContent.Spec(fields)));
        }
        var world = new SceneEntities(
                new SceneContent(entries, Map.of()),
                SceneWeaponsTest.openTerrain(),
                SceneCollision.empty(),
                new Random(7),
                true,
                1000,
                catalog);
        world.world(loot, 0, 1f);
        return world;
    }

    /** The one member a solo instance carries: a per-member award needs a claimant. */
    private static ActorState knight(int id, int now) {
        return new ActorState(
                id,
                1001,
                "Knight",
                0,
                now,
                1,
                0,
                0,
                0,
                0,
                0,
                now,
                new StarterCatalog.Model("Character/PC/Level", Map.of()),
                false);
    }

    /** Lethal area damage, so the drop is observed through the death path rather than a fixture. */
    private static void slash(SceneEntities world, int stamp) {
        world.damage(
                new StarterCatalog.Model(
                        "DamageRegion",
                        Map.of(
                                "shape",
                                new FireCatalog.DataValue("Shape$Circle", Map.of("radius", 8f)),
                                "damage",
                                new FireCatalog.DataValue(
                                        "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                                        Map.of(
                                                "flags",
                                                2,
                                                "amount",
                                                100_000f,
                                                "shouldReact",
                                                true,
                                                "majorReact",
                                                true)))),
                0,
                0,
                0,
                stamp,
                219);
    }

    private static long pickups(SceneEntities world) {
        return world.actors().stream()
                .filter(actor -> actor.entity() != null && actor.entity().kind().equals("Pickup"))
                .count();
    }
}
