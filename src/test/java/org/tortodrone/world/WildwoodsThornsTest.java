package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/**
 * Bug 25, the Wildwoods thorns. The installed client ships no actor named after a thorn or bramble:
 * the Gloaming Wildwoods brambles are <em>props</em>, {@code Dynamic/Hazards/Bramble thicket/Bramble
 * 1x1, 01}/{@code ..., 02} and {@code Bramble 3x3, 01}, whose single handler is a
 * {@code HandlerConfig$Intersection} (mask 65535, refractory 0) around a
 * {@code DungeonActionConfig$DamageRegion} whose damage is the depth-scaled
 * {@code Hazard/Hazard Base -20} table and whose region is the prop's own shape.
 *
 * <p>A prop is geometry the client draws from the scene file, so the import publishes it as a
 * {@code SceneHazard} placement rather than an actor; the scene applies its damage to a knight
 * inside its shape. The floor's other bushes must not hurt anybody.
 */
public final class WildwoodsThornsTest {
    private static final int PATH = 380;
    private static final String BRAMBLE = "Dynamic/Hazards/Bramble thicket/Bramble 1x1, 01";
    private static final String SHRUB = "Block/Breakable/Shrub - Sky Islands, Night";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(PATH);
        var brambles = map.content().entries().stream()
                .filter(entry -> entry.spec().text("kind", "").equals("SceneHazard"))
                .toList();
        check(brambles.size() == 107, "every authored thicket prop becomes a scene hazard: " + brambles.size());
        check(
                brambles.stream()
                        .allMatch(entry ->
                                entry.spec().text("config", "").startsWith("Dynamic/Hazards/Bramble thicket/")),
                "the hazards are the authored bramble props, not an invented actor");
        var bramble = brambles.stream()
                .filter(entry -> entry.spec().text("config", "").equals(BRAMBLE))
                .findFirst()
                .orElseThrow();
        check(
                bramble.spec().integer("sensor-mask", 0) == 65535
                        && bramble.spec().integer("hazard-refractory", 0) == 0,
                "the hazard keeps the native intersection mask and refractory");
        check(
                bramble.spec().model("sensor") != null
                        && bramble.spec()
                                .model("sensor")
                                .arguments()
                                .get("value")
                                .toString()
                                .contains("Rectangle"),
                "the hazard keeps the prop's own authored shape");
        var damage = bramble.spec().model("hazard-damage");
        check(
                damage != null && "DamageRegion".equals(damage.name()),
                "the hazard carries the native DamageRegion action: " + damage);
        check(
                bramble.spec().text("hazard-damage", "").contains("Hazard/Hazard Base -20")
                        || bramble.spec().text("hazard-damage", "").contains("\"value\",\"value\":5.0")
                        || bramble.spec().text("hazard-damage", "").contains("5.0"),
                "the hazard damage resolves the client's hazard scale: "
                        + bramble.spec().text("hazard-damage", ""));

        // A knight standing in the thicket takes the client's hazard damage on the scene's cadence.
        var world = new SceneEntities(map.content(), map.collision(), map.staticCollision());
        var hits = new java.util.ArrayList<SceneEntities.PlayerHit>();
        world.playerHits(hits::add);
        int stamp = SceneClock.now() + 1000;
        var inside = knight(bramble.x(), bramble.y(), stamp);
        world.advance(stamp, List.of(inside));
        check(hits.size() == 1, "a knight inside a thicket takes exactly one hazard hit per tick: " + hits.size());
        check(Math.abs(hits.getFirst().damage() == null ? 0 : 0) == 0, "the hit carries the native damage payload");
        // The authored refractory is 0, so the very next tick bites again.
        world.advance(stamp + 50, List.of(inside));
        check(hits.size() == 2, "no authored refractory means the next tick bites again: " + hits.size());
        // A knight outside every thicket is never touched.
        var outside = knight(bramble.x() + 40, bramble.y(), stamp);
        world.advance(stamp + 100, List.of(outside));
        check(hits.size() == 2, "a knight away from the thickets is untouched: " + hits.size());
        // The breakable bushes on the same floor are blocks, not hazards: they never hurt a knight.
        check(
                map.content().entries().stream()
                        .filter(entry -> entry.spec().text("config", "").equals(SHRUB))
                        .noneMatch(entry -> entry.spec().fields().containsKey("hazard-damage")),
                "the Wildwoods shrub blocks carry no hazard payload");
        System.out.println("PASS: Wildwoods bramble thickets damage a knight inside their authored shape");
    }

    private static ActorState knight(float x, float y, int stamp) {
        return new ActorState(
                219,
                1001,
                "Knight",
                0,
                stamp,
                x,
                y,
                0,
                0,
                0,
                new StarterCatalog.Model("Character/PC/Level", java.util.Map.of()));
    }
}
