package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.LootTable;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/** Shared loot: one deterministic case per table shape, then a bundled floor whose monsters and
 *  green treasure block pay their shared tables.
 *
 *  <p>A mineral node is no shared table. Its native config is {@code Block/Mineral/<Theme> Node}:
 *  a {@code DungeonActorConfig$StoneBlock} (hits 3) whose only payout is a
 *  {@code HandlerConfig$Shutdown} running {@code DungeonActionConfig$TableSpawn} of
 *  {@code Treasure/Mineral/<Theme> Deposit}. That table is an {@code ItemRarityListEntry} over
 *  {@code Mineral/Dungeon/<Theme> Deposit 1..4} weighted by the {@code Mineral Deposit}
 *  {@code ItemDepthWeightConfig} ladder, i.e. a rarity pool whose weights are interpolated per
 *  depth. {@code content/loot/minerals.yml} states that pool directly and
 *  {@link org.tortodrone.core.world.LootCatalog.Mineral#roll} repeats the native weighted draw. */
public final class LootTableTest {
    private static final float NEVER = 0f, ALWAYS = 1f;
    /** The original crown denominations UseStore.pickup converts directly to currency. */
    private static final Set<String> CROWNS = Set.of(
            "Instant/Crown/Copper Crown",
            "Instant/Crown/Copper-Silver Crown",
            "Instant/Crown/Silver Crown",
            "Instant/Crown/Silver-Gold Crown",
            "Instant/Crown/Gold Crown");

    public static void main(String[] args) throws Exception {
        weightedPicksOneChild();
        equalPicksOneChild();
        sequenceRunsEveryChild();
        optionalRespectsItsChance();
        firstStopsAtTheFirstAward();
        depthResolvesTheSceneBand();
        tableRepeatsItsCount();
        crownsSpendTheValueLadder();
        heatDrawsItsBand();
        difficultyScalesValueBounds();
        valueBoundsUseTheNativeTruncatingClamp();
        refusedShapesResolveNothing();
        bundledFloorPays();
        System.out.println("PASS: every shared loot shape resolves deterministically; monsters and the green"
                + " treasure box pay on a bundled floor; mineral nodes resolve their native deposit ladder");
    }

    private static LootTable.Node item(String config) {
        return LootTable.Node.item(config, config);
    }

    private static LootTable.Node nothing() {
        return LootTable.Node.empty(LootTable.Shape.NOTHING);
    }

    private static LootTable.Context context(int depth, double... rolls) {
        var random = new Queue(rolls);
        return new LootTable.Context(depth, random, name -> null, 1f);
    }

    private static LootTable.Context scaledContext(int depth, float rewardScale, double... rolls) {
        var random = new Queue(rolls);
        return new LootTable.Context(depth, random, name -> null, rewardScale);
    }

    /** A recorded RandomGenerator so every draw is exact. */
    private static final class Queue implements java.util.random.RandomGenerator {
        private final ArrayDeque<Double> doubles = new ArrayDeque<>();
        private final ArrayDeque<Double> gaussians = new ArrayDeque<>();

        Queue(double... rolls) {
            for (int i = 0; i < rolls.length; i += 2) {
                if (rolls[i] >= 0) doubles.add(rolls[i]);
                if (i + 1 < rolls.length && rolls[i + 1] >= 0) gaussians.add(rolls[i + 1]);
            }
        }

        @Override
        public double nextDouble() {
            return doubles.isEmpty() ? 0 : doubles.poll();
        }

        @Override
        public double nextGaussian(double mean, double dev) {
            return gaussians.isEmpty() ? mean : gaussians.poll();
        }

        @Override
        public long nextLong() {
            return 0;
        }
    }

    private static void weightedPicksOneChild() {
        var table = new LootTable(
                "weighted", LootTable.Node.weighted(List.of(item("first"), item("second")), List.of(0.25f, 0.75f)));
        check(table.resolve(context(0, 0.1)).getFirst().config().equals("first"), "weighted picks by weight");
        check(table.resolve(context(0, 0.9)).getFirst().config().equals("second"), "weighted picks the heavier tail");
    }

    private static void equalPicksOneChild() {
        var table = new LootTable("equal", LootTable.Node.of(LootTable.Shape.EQUAL, List.of(item("a"), item("b"))));
        check(table.resolve(context(0, 0.0)).getFirst().config().equals("a"), "equal starts at the first child");
    }

    private static void sequenceRunsEveryChild() {
        var table =
                new LootTable("sequence", LootTable.Node.of(LootTable.Shape.SEQUENCE, List.of(item("a"), item("b"))));
        check(table.resolve(context(0)).size() == 2, "a sequence runs every child");
    }

    private static void optionalRespectsItsChance() {
        var table = new LootTable("optional", LootTable.Node.optional(0.25f, item("gated")));
        check(table.resolve(context(0, 0.24)).size() == 1, "an optional child inside its chance yields");
        check(table.resolve(context(0, 0.26)).isEmpty(), "an optional child past its chance yields nothing");
    }

    private static void firstStopsAtTheFirstAward() {
        var table = new LootTable(
                "first",
                LootTable.Node.of(LootTable.Shape.FIRST, List.of(nothing(), item("fallback"), item("unreached"))));
        var awards = table.resolve(context(0));
        check(awards.size() == 1 && awards.getFirst().config().equals("fallback"), "first stops at the first award");
    }

    private static void depthResolvesTheSceneBand() {
        var table = new LootTable(
                "depth",
                LootTable.Node.depth(
                        List.of(
                                new LootTable.DepthBand(0, item("shallow")),
                                new LootTable.DepthBand(9, item("deep")),
                                new LootTable.DepthBand(19, item("deeper"))),
                        0.05f,
                        0.05f));
        check(table.resolve(context(0)).getFirst().config().equals("shallow"), "depth 0 uses the first band");
        check(table.resolve(context(8)).getFirst().config().equals("shallow"), "depth 8 stays in the first band");
        check(table.resolve(context(9)).getFirst().config().equals("deep"), "depth 9 enters the second band");
        check(table.resolve(context(40)).getFirst().config().equals("deeper"), "a deeper floor keeps the last band");
    }

    private static void tableRepeatsItsCount() {
        var tables = new HashMap<String, LootTable>();
        tables.put("leaf", new LootTable("leaf", item("leaf")));
        var table = new LootTable("root", LootTable.Node.table("leaf", 3));
        var context = new LootTable.Context(0, new Queue(), tables::get, 1f);
        check(table.resolve(context).size() == 3, "a table node repeats its count");
    }

    private static void crownsSpendTheValueLadder() {
        var table = new LootTable(
                "crowns",
                LootTable.Node.value(
                        LootTable.Shape.CROWNS,
                        List.of(new LootTable.Band(0, 3, 4)),
                        0.35f,
                        0.25f,
                        -1,
                        false,
                        List.of(
                                new LootTable.ValueStep(1, "copper", "copper"),
                                new LootTable.ValueStep(5, "silver", "silver"))));
        // Bounds 3..4 at depth 0; the recorded draw lands on 4, minus the table's -1 value offset.
        var awards = table.resolve(context(0, -1, 4));
        check(
                awards.size() == 3
                        && awards.stream().allMatch(award -> award.config().equals("copper")),
                "crowns spend the value largest tier first, three ones for three crowns: " + awards);
    }

    private static void heatDrawsItsBand() {
        var table = new LootTable(
                "heat",
                LootTable.Node.value(
                        LootTable.Shape.HEAT,
                        List.of(new LootTable.Band(0, 5, 5)),
                        0.35f,
                        0.25f,
                        -1,
                        false,
                        List.of(new LootTable.ValueStep(1, "ember", "ember"))));
        var awards = table.resolve(context(0, -1, 5));
        // The band draws 5, the table's offset takes one, and the ladder spends four Ember 1s.
        check(
                awards.size() == 4 && awards.stream().allMatch(award -> award.heat() == 1),
                "heat draws the band, applies its offset and spends the ladder: " + awards);
    }

    private static void difficultyScalesValueBounds() {
        check(
                LootTable.rewardScale(0) == .8f && LootTable.rewardScale(1) == 1f && LootTable.rewardScale(2) == 1.25f,
                "the native Easy/Medium/Hard reward scales are 0.8/1/1.25");
        var ladder = List.of(new LootTable.Band(0, 10, 20));
        var steps = List.of(new LootTable.ValueStep(1, "copper", "copper"));
        var table =
                new LootTable("crowns", LootTable.Node.value(LootTable.Shape.CROWNS, ladder, .35f, 0f, 0, true, steps));
        // A draw past the authored maximum clamps to the truncated, scaled bound.
        check(
                table.resolve(scaledContext(0, .8f, -1, 100)).size() == 16,
                "Easy scales the authored bound to 16 crowns");
        check(
                table.resolve(scaledContext(0, 1.25f, -1, 100)).size() == 25,
                "Hard scales the authored bound to 25 crowns");
        var unscaled = new LootTable(
                "hearts", LootTable.Node.value(LootTable.Shape.HEARTS, ladder, .35f, 0f, 0, false, steps));
        check(
                unscaled.resolve(scaledContext(0, .8f, -1, 100)).size() == 20,
                "a ladder without modifyForDifficulty keeps its authored bounds");
    }

    private static void valueBoundsUseTheNativeTruncatingClamp() {
        var table = new LootTable(
                "crowns",
                LootTable.Node.value(
                        LootTable.Shape.CROWNS,
                        List.of(new LootTable.Band(0, 1.66f, 40.22f)),
                        .35f,
                        .25f,
                        0,
                        false,
                        List.of(new LootTable.ValueStep(1, "copper", "copper"))));
        var awards = table.resolve(context(0, -1, 0));
        // The native clamp casts the bounds, so a fractional minimum floors to one, not two.
        check(awards.size() == 1, "a fractional band minimum clamps with the native cast: " + awards);
    }

    private static void refusedShapesResolveNothing() {
        var table = new LootTable(
                "refused", LootTable.Node.refused("Treasure/Item Loot/AutoItem Materials: needs item pools"));
        check(table.resolve(context(0)).isEmpty(), "a refused native shape resolves nothing");
        check(table.refusals().size() == 1, "a refused native shape is reported");
    }

    /** The floor proof: bundled content resolves a monster, a green box and a mineral node. */
    private static void bundledFloorPays() throws Exception {
        var content = ContentManager.load(Path.of("."));
        var loot = content.scenes().scene(337).loot();
        var crownSteps = new TreeSet<String>();
        for (var table : loot.tables().values()) payable(table.root(), content.items(), crownSteps);
        // The crown ladder pays the original Instant/Crown denominations that UseStore.pickup
        // converts to currency; the pickup actor config alone is not a payable item.
        check(crownSteps.containsAll(CROWNS), "every shared crown ladder pays an original denomination: " + crownSteps);
        check(loot.tables().containsKey("monster_primary_small"), "the shared monster sizes are loaded");
        var monster = loot.table("monster_primary_small");
        check(
                monster != null && !monster.resolve(lootContext(loot)).isEmpty(),
                "a small monster pays its shared primary drop");
        var block = loot.block("Block/Treasure");
        check(block != null, "the green treasure box resolves its shared table by native config name");
        check(!block.resolve(lootContext(loot)).isEmpty(), "the green treasure box pays");
        // A Sky Islands shrub's Shutdown is a TableSpawnPerMember of Treasure/Breakable Object/
        // Breakable Object Loot; at a 0.9 share of its 2301-point roll it pays the plain Heart
        // actor, and its pickup profile carries the max-health failure effect.
        String shrubConfig = "Dynamic/Breakable Objects/Sky Islands, Day/Shrub 1";
        var shrub = loot.block(shrubConfig);
        check(shrub != null && loot.blockPerMember(shrubConfig), "a shrub resolves its per-member breakable table");
        var shrubAwards = shrub.resolve(new LootTable.Context(0, new Queue(0.9), loot::table, 1f));
        check(
                shrubAwards.size() == 1
                        && shrubAwards.getFirst().isHeal()
                        && shrubAwards.getFirst().heal() == 40,
                "a shrub pays its authored Heart: " + shrubAwards);
        check(
                "Player/Max Health"
                        .equals(loot.pickup("Item/Consumable/Hearts/Heart").get("failure-effect")),
                "a heart pickup carries its native failure effect");
        // The mineral node's native Shutdown is a rarity pool, not a shared table: the catalogue
        // states the deposit ladder and repeats the native weighted draw over rarity 1..4.
        for (String mineral : List.of("Crimsonite", "Valestone", "Moonstone", "Luminite", "Dark Matter")) {
            var node = loot.mineralNode("Block/Mineral/" + mineral + " Node");
            check(
                    node != null && node.deposits().size() == 4,
                    "the " + mineral + " node resolves its four native rarity deposits");
        }
        var crimsonite = loot.mineralNode("Block/Mineral/Crimsonite Node");
        check(
                crimsonite != null
                        && crimsonite.inventory().equals("Mineral/Inventory/Crimsonite")
                        && crimsonite.deposits().getFirst().count() == 1
                        && crimsonite.deposits().getLast().count() == 6,
                "a mineral deposits the inventory item with the native 1/2/4/6 counts");
        check(
                crimsonite != null
                        && crimsonite.roll(0, new Queue(0)).size() == 1
                        && crimsonite.roll(0, new Queue(0.999)).size() == 4,
                "the depth ladder favours the small deposit at depth 0");
        check(
                loot.mineralNode("Block/Mineral/Parts/Mineral (Base)") == null,
                "a non-exported mineral base node claims no deposits");
        check(
                loot.refusals().stream().anyMatch(r -> r.contains("AutoItem Materials")),
                "the item-pool refusals are reported instead of dropping loot silently: " + loot.refusals());

        // The same drops reach the scene: a killed monster and a broken green box both leave pickups.
        var map = content.scenes().scene(337);
        var terrain = SceneWeaponsTest.openTerrain();
        var entities = new SceneEntities(map.content(), terrain);
        entities.world(map.loot(), map.depth(), 1f);
        var boxFields = new TreeMap<String, String>();
        boxFields.put("config", "Block/Treasure");
        boxFields.put("kind", "Block");
        boxFields.put("native-type", "com.threerings.projectx.dungeon.data.actor.Block");
        boxFields.put("radius", "0.4");
        // A placed block also carries the damage types it accepts; without it nothing can break it.
        boxFields.put("damage-mask", "3");
        boxFields.put("shape", "Circle");
        // Six boxes, so the weighted draw is not a single coin flip on one branch.
        for (int index = 0; index < 6; index++) {
            var binding = new SceneContent.Entry("box" + index, -5 + index * 2, 0, 0, new SceneContent.Spec(boxFields));
            check(
                    entities.spawn(binding, binding.spec(), null, SceneClock.now()) != null,
                    "the green box spawns as a scene block");
        }
        // The floor may already carry placed pickups, so the proof is the increase the break adds.
        long placed = pickups(entities);
        int stamp = SceneClock.now() + 100;
        var member = List.of(knight(219, stamp));
        entities.advance(stamp - 1, member);
        entities.damage(
                new StarterCatalog.Model(
                        "DamageRegion",
                        Map.of(
                                "shape",
                                new FireCatalog.DataValue("Shape$Circle", Map.of("radius", 20f)),
                                "damage",
                                new FireCatalog.DataValue(
                                        "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                                        Map.of("flags", 2, "amount", 500f, "shouldReact", true, "majorReact", true)))),
                0,
                0,
                0,
                stamp,
                219);
        entities.advance(stamp + 1, member);
        long paid = pickups(entities) - placed;
        check(paid > 0, "breaking the green boxes adds loot pickups to the scene: " + paid);
    }

    /** Every award a shared table can pay must name an item the persistent reward path accepts. */
    private static void payable(
            LootTable.Node node, org.tortodrone.core.character.ItemCatalog items, Set<String> crownSteps) {
        switch (node.shape()) {
            case ITEM -> check(items.find(node.item()) != null, "shared loot pays a catalogued item: " + node.item());
            case CROWNS -> {
                for (var step : node.steps()) {
                    check(
                            items.find(step.item()) != null,
                            "shared crown step names a catalogued instance: " + step.item());
                    if (CROWNS.contains(step.item())) crownSteps.add(step.item());
                }
            }
            default -> {}
        }
        for (var child : node.children()) payable(child, items, crownSteps);
        for (var band : node.bands()) payable(band.then(), items, crownSteps);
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

    private static long pickups(SceneEntities entities) {
        return entities.actors().stream()
                .filter(a -> a.entity() != null && a.entity().kind().equals("Pickup"))
                .count();
    }

    private static LootTable.Context lootContext(org.tortodrone.core.world.LootCatalog loot) {
        return new LootTable.Context(0, new Queue(-1, -1), loot::table, 1f);
    }
}
