package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.SceneCatalog;

/** Stock Seraphynx Ray of Light endpoint clamping against the Training Hall crystal blocks.
 *
 * <p>An official-server capture (scene 294) shows the beam tip resting exactly on each block's
 * lower edge (y 10.0, 11.0, 12.0) and extending to 9.6666155 + 4.0 one tick after every block
 * breaks. That staircase is obstruction clamping, not warmup growth.
 */
public final class PetLaserReachTest {
    private static final String RAY = "Sprite/Seraphynx/Ray of Light|3|0|ELEMENTAL";
    private static final float X = 17.643465f, Y = 9.6666155f, ROT = 1.6022128f;
    private static final float LENGTH = 4f;

    public static void main(String[] args) throws Exception {
        var map = SceneCatalog.load(org.tortodrone.support.ContentFixture.path("maps"))
                .scene(294);
        var fires = FireCatalog.load(org.tortodrone.support.ContentFixture.path("town/pet-fires.json"));
        var entities = new SceneEntities(map.content(), map.collision(), map.staticCollision());
        var weapons = new SceneWeapons(SceneWeaponsTest.openTerrain());
        weapons.catalog(fires);
        weapons.targets(entities);
        weapons.staticCollision(map.staticCollision());

        int stamp = SceneClock.now() + 1000;
        for (int i = 0; i < 20; i++) {
            entities.advance(stamp, List.of());
            stamp += 50;
        }
        var blocks = entities.actors().stream()
                .filter(a -> a.entity() != null
                        && a.entity().kind().equals("Block")
                        && Math.abs(a.x() - 17.5f) < .01f
                        && a.y() >= 10.4f
                        && a.y() <= 12.6f)
                .sorted(Comparator.comparingDouble(ActorState::y))
                .toList();
        check(blocks.size() == 3, "Training Hall 17.5 column holds three crystal blocks: " + blocks.size());

        var fire = fires.find(RAY, 294);
        check(fire != null, "captured Seraphynx Ray of Light fire entry exists");
        var source = new ActorState(
                500, 1001, "Fixture", 0, stamp, X, Y, ROT, ROT, 0, new StarterCatalog.Model("Fixture", Map.of()));
        check(weapons.fire(fire.fireRefs().getFirst().action(), source, stamp), "laser action fires");
        var shot = beam(weapons);
        check(shot.isPresent(), "laser shot published");
        check(
                Math.abs(beam(weapons).orElseThrow() - (10f - Y)) < .01f,
                "beam stops on the first block's lower edge, got " + beam(weapons));

        var seen = new ArrayList<Float>();
        int end = stamp + 6000;
        for (int t = stamp; t <= end; t += 50) {
            entities.advance(t, List.of(source));
            weapons.disabledSources(entities.disabledCollisionSources());
            weapons.advance(t, List.of(source));
            entities.drainLinks(t);
            if (beam(weapons).isEmpty()) break;
            float value = beam(weapons).orElseThrow();
            if (seen.isEmpty() || Math.abs(seen.getLast() - value) > .01f) seen.add(value);
        }
        check(
                seen.size() == 4
                        && Math.abs(seen.get(0) - (10f - Y)) < .01f
                        && Math.abs(seen.get(1) - (11f - Y)) < .01f
                        && Math.abs(seen.get(2) - (12f - Y)) < .01f
                        && Math.abs(seen.get(3) - LENGTH) < .01f,
                "beam staircase matches the capture one block at a time: " + seen);
        System.out.println("PASS: Seraphynx Ray of Light endpoint " + seen);
    }

    private static Optional<Float> beam(SceneWeapons weapons) {
        return weapons.actors().stream()
                .filter(a ->
                        a.projectile() != null && a.projectile().nativeType().equals("LASER"))
                .map(a -> a.projectile().speed())
                .findFirst();
    }
}
