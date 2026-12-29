package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.LootCatalog;
import org.tortodrone.core.world.LootTable;
import org.tortodrone.core.world.SceneCollision;
import org.tortodrone.core.world.SceneContent;

/**
 * Native Character/NPC/Monster/Loot Drop dispatch: each authored choice reaches its exact
 * shared/per-member table branch, monsters never drop vials, and a shared monster-health
 * TableSpawn rolls once for the whole party.
 */
public final class MonsterLootChoicesTest {
    private MonsterLootChoicesTest() {}

    public static void main(String[] args) throws Exception {
        var loot = LootCatalog.load(Path.of("content/loot"));
        monsterGraphsExcludeVials(loot);
        pickupsBranch(loot);
        primaryBranch(loot);
        sharedHealthBranch(loot);
        crownAndTutorialBranches(loot);
        hordeBranch(loot);
        breakableBranch(loot);
        noneBranch(loot);
        System.out.println(
                "PASS: every monster loot choice dispatches its authored branch, monster tables never pay vials, and shared Health rolls once for all members");
    }

    private static void monsterGraphsExcludeVials(LootCatalog loot) {
        for (String table : List.of(
                "monster_loot_mini",
                "monster_loot_small",
                "monster_loot_medium",
                "monster_loot_large",
                "monster_drop_pickups",
                "monster_crowns_mini",
                "monster_crowns_small",
                "monster_crowns_medium",
                "monster_crowns_large",
                "monster_heat_mini",
                "monster_heat_small",
                "monster_heat_medium",
                "monster_heat_large",
                "monster_scaled_crown",
                "monster_breakable_loot",
                "monster_horde_bounty",
                "monster_primary_mini",
                "monster_primary_small",
                "monster_primary_medium",
                "monster_primary_large")) {
            check(loot.table(table) != null, "monster loot table exists: " + table);
            check(!containsVial(loot, loot.table(table).root(), new HashSet<>()), table + " must not pay a vial");
        }
        check(
                containsVial(loot, loot.table("monster_pickups").root(), new HashSet<>()),
                "the treasure-block pickup table keeps its native vials");
    }

    private static boolean containsVial(LootCatalog loot, LootTable.Node node, Set<String> seen) {
        for (String text : List.of(node.item(), node.config()))
            if (text.toLowerCase(Locale.ROOT).contains("vial")) return true;
        for (var step : node.steps())
            if (step.item().toLowerCase(Locale.ROOT).contains("vial")
                    || step.config().toLowerCase(Locale.ROOT).contains("vial")) return true;
        if (node.shape() == LootTable.Shape.TABLE) {
            if (node.table().toLowerCase(Locale.ROOT).contains("vial")) return true;
            var target = loot.table(node.table());
            return target != null && seen.add(node.table()) && containsVial(loot, target.root(), seen);
        }
        for (var child : node.children()) if (containsVial(loot, child, seen)) return true;
        for (var band : node.bands()) if (containsVial(loot, band.then(), seen)) return true;
        return false;
    }

    private static void pickupsBranch(LootCatalog loot) throws Exception {
        var world = kill(loot, 18, "Pickups", "small", 1, 219);
        var drops = pickups(world);
        check(drops.size() == 1, "the Pickups choice pays one per-member Scaled Pickups draw: " + drops.size());
        check(
                drops.stream().noneMatch(MonsterLootChoicesTest::vial),
                "a monster Pickups draw never spawns a vial pickup");
        check(
                drops.stream().allMatch(e -> !e.spec.text("pickup-item", "").isBlank()),
                "the Pickups choice pays a capsule/barrier item drop");
    }

    private static void primaryBranch(LootCatalog loot) throws Exception {
        var world = kill(loot, 18, "Primary", "large", 1, 219);
        var drops = pickups(world);
        check(drops.stream().noneMatch(MonsterLootChoicesTest::vial), "Primary never pays a vial");
        check(
                drops.stream().anyMatch(e -> e.spec.text("pickup-item", "").startsWith("Instant/Crown/")),
                "Primary pays its shared monster crown ladder at depth 18");
        check(
                drops.stream().anyMatch(e -> e.spec.integer("pickup-heat", 0) > 0),
                "Primary pays its shared monster heat ladder at depth 18");
        check(
                drops.stream().anyMatch(e -> e.spec.integer("pickup-heal", 0) > 0),
                "Primary pays its shared monster health ladder at depth 18");
        check(
                drops.stream()
                        .filter(e -> !e.spec.text("pickup-item", "").isBlank())
                        .allMatch(e -> e.spec.text("pickup-item", "").startsWith("Instant/Crown/")
                                || e.spec.text("pickup-item", "").startsWith("Pickup/Capsule/")
                                || e.spec.text("pickup-item", "").startsWith("Pickup/Vial/")),
                "Primary's item drops stay within the authored crown and loot pools");
    }

    private static void sharedHealthBranch(LootCatalog loot) throws Exception {
        var world = kill(loot, 18, "Health Only", "large", 2, 219, 220);
        var drops = pickups(world);
        check(!drops.isEmpty(), "Health Only at depth 18 pays its guaranteed large health roll");
        check(
                drops.stream().allMatch(e -> e.spec.integer("pickup-heal", 0) > 0),
                "Health Only pays only hearts, never loot or vials");
        var first = heartSequence(drops, 219);
        var second = heartSequence(drops, 220);
        check(!first.isEmpty() && first.equals(second), "the shared Health roll gives each member the same hearts");
        check(
                drops.stream().allMatch(e -> e.spec.text("pickup-item", "").isBlank()),
                "Health Only never pays an item pickup");
    }

    private static List<String> heartSequence(List<SceneEntity> drops, int member) {
        var hearts = new ArrayList<String>();
        for (var drop : drops)
            if (drop.spec.integer("pickup-member", 0) == member) hearts.add(drop.spec.text("config", ""));
        hearts.sort(null);
        return hearts;
    }

    private static void crownAndTutorialBranches(LootCatalog loot) throws Exception {
        var crownWorld = kill(loot, 0, "Crown", "small", 1, 219);
        var crownDrops = pickups(crownWorld);
        check(crownDrops.size() == 1, "the Crown choice pays one shared Scaled Crown draw: " + crownDrops.size());
        check(
                crownDrops.getFirst().spec.text("pickup-item", "").startsWith("Instant/Crown/"),
                "Crown pays its Random Crown actor: "
                        + crownDrops.getFirst().spec.text("pickup-item", ""));
        check(crownDrops.stream().noneMatch(MonsterLootChoicesTest::vial), "Crown never pays a vial");

        var tutorialWorld = kill(loot, 18, "Tutorial", "large", 1, 219);
        var tutorialDrops = pickups(tutorialWorld);
        check(
                tutorialDrops.stream()
                        .anyMatch(e -> e.spec.text("pickup-item", "").startsWith("Instant/Crown/")),
                "Tutorial pays its shared crowns branch");
        check(
                tutorialDrops.stream().anyMatch(e -> e.spec.integer("pickup-heat", 0) > 0),
                "Tutorial pays its shared heat branch");
        check(
                tutorialDrops.stream().anyMatch(e -> e.spec.integer("pickup-heal", 0) > 0),
                "Tutorial pays its shared health branch");
        check(
                tutorialDrops.stream()
                        .allMatch(e -> e.spec.text("pickup-item", "").startsWith("Instant/Crown/")
                                || e.spec.integer("pickup-heat", 0) > 0
                                || e.spec.integer("pickup-heal", 0) > 0),
                "Tutorial pays no loot-table pickups");
    }

    private static void hordeBranch(LootCatalog loot) throws Exception {
        var world = kill(loot, 18, "Horde Bounty", "medium", 1, 219);
        var drops = pickups(world);
        var bounties = drops.stream()
                .filter(e -> e.spec.text("config", "").equals("Dynamic/Misc/Horde Mode/Horde Bounty"))
                .toList();
        check(bounties.size() == 1, "Horde Bounty pays exactly one shared heal-1 bounty pickup: " + bounties.size());
        check(
                bounties.getFirst().spec.integer("pickup-heal", 0) == 1
                        && bounties.getFirst().spec.text("pickup-item", "").isBlank(),
                "the Horde Bounty pickup carries its native heal 1 and no item");
        check(
                drops.stream()
                        .filter(e -> !e.spec.text("config", "").equals("Dynamic/Misc/Horde Mode/Horde Bounty"))
                        .allMatch(e -> e.spec.integer("pickup-heal", 0) > 0),
                "Horde Bounty's only other branch is the shared medium health roll");
    }

    private static void breakableBranch(LootCatalog loot) throws Exception {
        var world = kill(loot, 1, "Breakable Object", "small", 12, 219, 220);
        var drops = pickups(world);
        check(!drops.isEmpty(), "Breakable Object resolves its per-member loot table");
        long first = drops.stream()
                .filter(e -> e.spec.integer("pickup-member", 0) == 219)
                .count();
        long second = drops.stream()
                .filter(e -> e.spec.integer("pickup-member", 0) == 220)
                .count();
        check(first > 0 && first == second, "each party member gets its own identical Breakable Object awards");
        check(
                drops.stream()
                        .allMatch(e -> e.spec.text("pickup-item", "").startsWith("Instant/Crown/")
                                || e.spec.integer("pickup-heal", 0) == 40),
                "Breakable Object pays only its authored crowns and 40-heal heart");
        check(drops.stream().noneMatch(MonsterLootChoicesTest::vial), "Breakable Object never pays a vial");
    }

    private static void noneBranch(LootCatalog loot) throws Exception {
        check(pickups(kill(loot, 18, "None", "large", 1, 219)).isEmpty(), "None drops nothing");
        check(
                pickups(kill(loot, 18, "not-a-native-choice", "large", 1, 219)).isEmpty(),
                "an unrecognized choice falls to the unmodelled Heart Attack instead of inventing loot");
    }

    private static SceneEntities kill(
            LootCatalog loot, int depth, String choice, String size, int count, int... members) throws Exception {
        var entries = new ArrayList<SceneContent.Entry>();
        for (int index = 0; index < count; index++) {
            var fields = new TreeMap<String, String>();
            fields.put("config", "Character/NPC/Monster/Fixture/Loot");
            fields.put("kind", "Monster");
            fields.put("native-type", "com.threerings.projectx.dungeon.data.actor.Monster");
            fields.put("health", "100");
            fields.put("damage-mask", "3");
            fields.put("radius", "0.4");
            fields.put("death-time", "100");
            fields.put("loot-choice", choice);
            fields.put("loot-size", size);
            entries.add(new SceneContent.Entry("m" + index, index * 2, 0, 0, new SceneContent.Spec(fields)));
        }
        var world = new SceneEntities(
                new SceneContent(entries, Map.of()),
                SceneWeaponsTest.openTerrain(),
                SceneCollision.empty(),
                new Random(7),
                true,
                1000);
        world.world(loot, depth, 1f);
        int stamp = 2000;
        var players = new ArrayList<ActorState>();
        for (int member : members) players.add(knight(member, stamp));
        world.advance(stamp, players);
        world.damage(
                new StarterCatalog.Model(
                        "DamageRegion",
                        Map.of(
                                "shape",
                                new FireCatalog.DataValue("Shape$Circle", Map.of("radius", 50f)),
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
                stamp + 10,
                219);
        world.advance(stamp + 20, players);
        return world;
    }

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

    private static List<SceneEntity> pickups(SceneEntities world) {
        return world.entityValues().stream()
                .filter(e -> !e.entrySource() && e.kind.equals("Pickup") && e.destroyed == Integer.MAX_VALUE)
                .toList();
    }

    private static boolean vial(SceneEntity pickup) {
        return pickup.spec.text("pickup-item", "").toLowerCase(Locale.ROOT).contains("vial")
                || pickup.spec.text("config", "").toLowerCase(Locale.ROOT).contains("vial");
    }
}
