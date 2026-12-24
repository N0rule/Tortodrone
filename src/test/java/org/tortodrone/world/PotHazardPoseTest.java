package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneDamage;
import org.tortodrone.resources.SceneCatalog;

/** Live-capture pot hazard poses: the Oil Pot writes all nine slicks at the pot's own pose,
 *  the Fire Pot writes one torch there, and lighting a slick replaces each of the nine with
 *  one torch at that same pose. */
public final class PotHazardPoseTest {
    private static final float X = 5.5f, Y = -12.5f, ROTATION = -.25f;

    public static void main(String[] args) throws Exception {
        var map = SceneCatalog.load(org.tortodrone.support.ContentFixture.path("maps"))
                .scene(294);
        firePot(map);
        oilPot(map);
        System.out.println("PASS: pot hazard count, pose, arguments and slick ignition");
    }

    private static void firePot(org.tortodrone.core.world.MapScene map) throws Exception {
        var world = world(map, "Dynamic/Lift Objects/Fire Pot");
        var pot = world.actors().getFirst();
        world.potLand(entity(world, pot.id()), 1000);
        var torches = hazards(world, "Bomb/Monster/ScorcherTorch");
        check(torches.size() == 1, "the Fire Pot lands one ScorcherTorch");
        var torch = torches.getFirst();
        check(samePose(torch, X, Y, ROTATION), "the Fire Pot torch sits at the pot's pose");
        check(entity(world, torch.id()).spec.integer("hazard-lifetime", 0) == 6000, "Fire Pot torch cleanup fuse");
        check(
                entity(world, torch.id()).spec.integer("hazard-active-lifetime", 0) == 4000,
                "Fire Pot flame damage window");
        check(arguments(world, torch).get("Lifetime").equals("4 Seconds"), "Fire Pot torch Lifetime argument");
        check(arguments(world, torch).get("Nature").equals("Neutral"), "Fire Pot torch Nature argument");
        check(arguments(world, torch).get("Tag").equals("ScorcherTorch"), "Fire Pot torch Tag argument");
        assertStatus(world, torch, "Fire", 2, 1f, 100);
    }

    private static void oilPot(org.tortodrone.core.world.MapScene map) throws Exception {
        var world = world(map, "Dynamic/Lift Objects/Oil Pot");
        var pot = world.actors().getFirst();
        world.potLand(entity(world, pot.id()), 1000);
        var slicks = hazards(world, "Bomb/Monster/Oil Slick");
        check(slicks.size() == 9, "the Oil Pot lands nine Oil Slick patches");
        for (var slick : slicks) {
            check(samePose(slick, X, Y, ROTATION), "every slick stacks on the pot's own pose");
            check(entity(world, slick.id()).spec.number("radius", 0) == .45f, "slick radius");
            check(entity(world, slick.id()).spec.integer("hazard-lifetime", 0) == 15000, "slick fuse");
            check(entity(world, slick.id()).spec.integer("collision-flags", 0) == 16, "slick is non-solid");
        }
        var fire = new FireCatalog.DataValue(
                "Damage$Status", Map.of("flags", 2, "statusCondition", new StarterCatalog.Model("Fire", Map.of())));
        world.damage(pointHit(fire), X, Y, ROTATION, 1001, 7);
        for (var slick : slicks)
            check(entity(world, slick.id()).destroyed != Integer.MAX_VALUE, "ignition consumes slick " + slick.id());
        var torches = hazards(world, "Bomb/Monster/ScorcherTorch");
        check(torches.size() == 9, "lighting nine stacked slicks writes nine torches");
        for (var torch : torches) {
            check(samePose(torch, X, Y, ROTATION), "an ignited slick's torch stays on the slick's pose");
            check(torch.created() == 1001, "stacked slicks ignite on the same tick");
            check(entity(world, torch.id()).spec.integer("hazard-lifetime", 0) == 4000, "ignited torch cleanup fuse");
            check(
                    entity(world, torch.id()).spec.integer("hazard-active-lifetime", 0) == 2000,
                    "ignited torch damage window");
            check(arguments(world, torch).get("Lifetime").equals("2 Seconds"), "ignited torch Lifetime argument");
            check(arguments(world, torch).get("Nature").equals("Neutral"), "ignited torch Nature argument");
            check(arguments(world, torch).get("Tag").equals("ScorcherTorch"), "ignited torch Tag argument");
            assertStatus(world, torch, "Fire (Scaled)", 1, 0f, 0);
        }
    }

    private static SceneEntities world(org.tortodrone.core.world.MapScene map, String config)
            throws java.io.IOException {
        var fields = new HashMap<String, String>();
        fields.put("native-type", "com.threerings.projectx.dungeon.data.actor.DungeonLift");
        fields.put("config", config);
        fields.put("kind", "DungeonLift");
        fields.put("radius", ".45");
        fields.put("collision-flags", "514");
        fields.put("source-shape", sourceShape());
        var entry = new SceneContent.Entry("pot", X, Y, ROTATION, new SceneContent.Spec(fields));
        return new SceneEntities(
                new SceneContent(
                        List.of(entry),
                        map.content().scales(),
                        Map.of(),
                        map.content().stats(),
                        Map.of(),
                        Map.of(),
                        map.content().statuses()),
                map.collision());
    }

    private static String sourceShape() throws java.io.IOException {
        return FireCatalog.modelJson(new StarterCatalog.Model(
                "shape",
                Map.of(
                        "value",
                        new FireCatalog.DataValue(
                                org.tortodrone.core.WireTypes.SHAPE_CIRCLE,
                                List.of(new FireCatalog.FieldValue("radius", "float", .45f))))));
    }

    private static SceneEntity entity(SceneEntities world, int id) throws Exception {
        var entities = SceneEntities.class.getDeclaredField("entities");
        entities.setAccessible(true);
        return (SceneEntity) ((Map<?, ?>) entities.get(world)).get(id);
    }

    private static List<ActorState> hazards(SceneEntities world, String config) {
        return world.actors().stream()
                .filter(a -> a.config().name().equals(config))
                .toList();
    }

    private static boolean samePose(ActorState actor, float x, float y, float rotation) {
        return Math.abs(actor.x() - x) < 1e-4f
                && Math.abs(actor.y() - y) < 1e-4f
                && Math.abs(actor.rotation() - rotation) < 1e-4f;
    }

    private static Map<String, Object> arguments(SceneEntities world, ActorState actor) throws Exception {
        return entity(world, actor.id()).spec.config().arguments();
    }

    private static void assertStatus(
            SceneEntities world, ActorState torch, String name, int flags, float chance, int power) throws Exception {
        var damage = (FireCatalog.DataValue) entity(world, torch.id()).hazardStatus;
        check(damage != null, "a hazard patch carries its damage config");
        check(((Number) SceneDamage.field(damage, "flags")).intValue() == flags, "torch damage flags");
        var condition = (StarterCatalog.Model) SceneDamage.field(damage, "statusCondition");
        check(condition.name().equals(name), "torch status model: " + condition.name());
        check(((Number) condition.arguments().get("Chance")).floatValue() == chance, "torch status chance");
        check(((Number) condition.arguments().get("Power")).intValue() == power, "torch status power");
        check(
                ((FireCatalog.EnumValue) condition.arguments().get("Status Chance"))
                        .name()
                        .equals("ULTRA"),
                "torch status chance grade");
        check(
                ((FireCatalog.EnumValue) condition.arguments().get("Status Power"))
                        .name()
                        .equals("MODERATE"),
                "torch status power grade");
    }

    private static StarterCatalog.Model pointHit(Object damage) {
        return new StarterCatalog.Model(
                "DamageRegionFromPoint",
                Map.of(
                        "damage", damage,
                        "region",
                                new FireCatalog.DataValue(
                                        org.tortodrone.core.WireTypes.REGION_DEFAULT, Map.of("expansion", 0f)),
                        "shape",
                                new FireCatalog.DataValue(
                                        org.tortodrone.core.WireTypes.SHAPE_CIRCLE,
                                        List.of(new FireCatalog.FieldValue("radius", "float", .1f)))));
    }
}
