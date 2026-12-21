package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.SceneCatalog;

/**
 * A thrown lift publishes an absolute z, so a raised layer has to add the floor's native tile
 * elevation or the client draws the pot under the map.
 *
 * <p>The elevations used here are read from the installed client's own scene layout of floor 337
 * ({@code native/scene.dat}), whose floor tile at (6,0) authors elevation 12 and the one at (2,0)
 * elevation 6; the client places z at {@code elevation * elevation_scale}, and its tudey accessor
 * resolves the scale to 0.5 because the build ships no overriding {@code tudey/scene.properties}.
 */
public final class ThrownLiftFloorTest {
    /** Native tile elevation of the raised floor and its neighbour, from scene 337's own tiles. */
    private static final int RAISED_ELEVATION = 12;

    private static final int LOWER_ELEVATION = 6;
    /** {@code player.elevation-scale} in the shared combat table and the client default. */
    private static final float ELEVATION_SCALE = .5f;
    /** {@code player.lift-height}: the native one-unit launch height above the floor. */
    private static final float LIFT_HEIGHT = 1f;

    public static void main(String[] args) throws Exception {
        var map = SceneCatalog.load(org.tortodrone.support.ContentFixture.path("maps"))
                .scene(337);
        exportedElevation(map);
        thrownLiftLandsOnTheRaisedFloor(map);
        flatFloorKeepsTheAuthoredHeight(map);
        System.out.println("PASS: thrown lifts publish floor z + launch height and land on the floor");
    }

    /** The exported collision pack carries the native tile elevation, not a server guess. */
    private static void exportedElevation(org.tortodrone.core.world.MapScene map) {
        check(
                map.staticCollision().floorElevation(6, 0) == RAISED_ELEVATION,
                "collision pack keeps scene 337's elevation 12 floor tile at (6,0)");
        check(
                map.staticCollision().floorElevation(2, 0) == LOWER_ELEVATION,
                "collision pack keeps scene 337's elevation 6 floor tile at (2,0)");
        check(map.staticCollision().floorElevation(2000, 2000) == 0, "a cell with no floor tile reports no elevation");
        check(
                Math.abs(map.content().stats().getOrDefault("player.elevation-scale", -.5f) - ELEVATION_SCALE) < 1e-6,
                "the shared combat table carries the client's elevation scale");
    }

    private static void thrownLiftLandsOnTheRaisedFloor(org.tortodrone.core.world.MapScene map) throws Exception {
        float floor = RAISED_ELEVATION * ELEVATION_SCALE;
        int stamp = SceneClock.now();
        var world = world(map, pot("raised", 6.5f, .5f), pot("neighbour", 2.5f, .5f));
        var player = player(stamp, 6.5f, .5f);
        world.advance(stamp, List.of(player));
        check(world.carry(id(world, "raised"), player, stamp + 1), "knight grabs the pot on the raised layer");
        world.throwLift(id(world, "raised"), player, stamp + 1);
        check(
                Math.abs(liftZ(world, "raised") - (floor + LIFT_HEIGHT)) < 1e-4,
                "a thrown lift launches from the floor, not from world zero: z=" + liftZ(world, "raised"));
        // The served fall speed is ten units a second, so a ten millisecond tick drops a tenth of
        // a unit: the pot is still above the raised floor and has not sunk toward world zero.
        world.advance(stamp + 11, List.of(player));
        check(
                liftZ(world, "raised") > floor && liftZ(world, "raised") < floor + LIFT_HEIGHT,
                "the thrown lift falls toward the raised floor, not past it: z=" + liftZ(world, "raised"));
        world.advance(stamp + 111, List.of(player));
        check(
                Math.abs(liftZ(world, "raised") - floor) < 1e-4,
                "the landed lift rests on the raised floor at z=" + liftZ(world, "raised"));
        check((flags(world, "raised") & 4) == 0, "the landed lift stops flying instead of sinking through the layer");
    }

    /** A layer at elevation zero keeps the authored one-unit launch, so nothing regresses. */
    private static void flatFloorKeepsTheAuthoredHeight(org.tortodrone.core.world.MapScene map) throws Exception {
        int stamp = SceneClock.now();
        var world = world(map, pot("flat", 6.5f, .5f));
        var player = player(stamp, 2000.5f, 2000.5f);
        world.advance(stamp, List.of(player));
        check(world.carry(id(world, "flat"), player, stamp + 1), "knight grabs a pot with no floor tile underfoot");
        world.throwLift(id(world, "flat"), player, stamp + 2);
        check(
                Math.abs(liftZ(world, "flat") - LIFT_HEIGHT) < 1e-4,
                "without a native floor tile the launch height is unchanged: z=" + liftZ(world, "flat"));
        world.advance(stamp + 500, List.of(player));
        check(Math.abs(liftZ(world, "flat")) < 1e-4, "an elevation-zero floor lands the lift at world zero");
    }

    private static SceneEntities world(org.tortodrone.core.world.MapScene map, SceneContent.Entry... entries)
            throws Exception {
        var content = new SceneContent(
                List.of(entries),
                map.content().scales(),
                Map.of(),
                map.content().stats(),
                Map.of(),
                Map.of(),
                map.content().statuses());
        return new SceneEntities(content, map.collision(), map.staticCollision());
    }

    /** The served Fire Pot lift: throwable, one-unit launch, ten units a second of fall. */
    private static SceneContent.Entry pot(String key, float x, float y) throws Exception {
        var fields = new HashMap<String, String>();
        fields.put("native-type", "com.threerings.projectx.dungeon.data.actor.DungeonLift");
        fields.put("config", "Dynamic/Lift Objects/Fire Pot");
        fields.put("kind", "DungeonLift");
        fields.put("radius", ".45");
        fields.put("collision-flags", "514");
        fields.put("can-throw", "true");
        fields.put("speed", "5");
        fields.put("throw-time", "1");
        fields.put("fall-speed", "10");
        fields.put("fuse", "1500");
        fields.put(
                "source-shape", FireCatalog.modelJson(new StarterCatalog.Model("shape", Map.of("value", shape(.45f)))));
        return new SceneContent.Entry(key, x, y, 0, new SceneContent.Spec(fields));
    }

    private static Object shape(float radius) {
        return new FireCatalog.DataValue(
                org.tortodrone.core.WireTypes.SHAPE_CIRCLE,
                List.of(new FireCatalog.FieldValue("radius", "float", radius)));
    }

    private static ActorState player(int stamp, float x, float y) {
        return new ActorState(
                219, 1001, "Fixture", 256, stamp, x, y, 0, 0, 0, new StarterCatalog.Model("Fixture", Map.of()));
    }

    private static int id(SceneEntities world, String key) {
        return world.actors().stream()
                .filter(a -> a.entity().key().equals(key))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing lift " + key))
                .id();
    }

    private static float liftZ(SceneEntities world, String key) {
        var actor = world.actors().stream()
                .filter(a -> a.entity().key().equals(key))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing lift " + key));
        check(actor.entity().lift() != null, "a lift publishes its z: " + key);
        return actor.entity().lift().z();
    }

    private static int flags(SceneEntities world, String key) {
        return world.actors().stream()
                .filter(a -> a.entity().key().equals(key))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing lift " + key))
                .flags();
    }
}
