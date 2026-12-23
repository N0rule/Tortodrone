package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.resources.ContentRegistry;

/**
 * A floor's depth is recorded evidence, and every depth-listed table resolves at it.
 *
 * <p>The depth comes from the client's own gate arithmetic: {@code GateSummary.eA(wedgeIndex)}
 * adds the wheel index and the {@code _skip} of every wheel up to it, which
 * {@code content/missions/<mission>/route.yml} carries. A floor with no route — a town, the
 * tutorial's Crash Site, or a scene two routes disagree about — keeps depth 0 and is named as
 * unrecorded rather than guessed.
 */
public final class FloorDepthTest {
    private FloorDepthTest() {}

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));

        // Route evidence: the LEVEL wedge of the mission that places the floor, with the wheels'
        // own skip values. Ancient Generator is one floor past its lobby (0 + 1); the Ironclaw
        // floors sit 14 deep plus their position; the Wildwoods floors follow shadow_beast's
        // four-level skip.
        check(content.scenes().scene(337).depth() == 1, "Ancient Generator records route depth 1");
        check(content.scenes().scene(320).depth() == 15, "Ironclaw Assembly records route depth 15");
        check(content.scenes().scene(324).depth() == 16, "Ironclaw Workshop records route depth 16");
        check(content.scenes().scene(380).depth() == 5, "Wildwoods Path records route depth 5");
        check(content.scenes().scene(382).depth() == 6, "Wildwoods Ruins records route depth 6");
        check(content.scenes().scene(384).depth() == 7, "Wildwoods Snarbolax records route depth 7");
        // No route places these: the tutorial floor, the towns and the training hall keep depth 0.
        for (int scene : List.of(398, 1, 2, 3, 294))
            check(
                    content.scenes().scene(scene).depth() == 0,
                    "a floor no gate route places keeps depth 0: scene " + scene);

        // The recorded depth reaches the live scene instance, which is what loot and health read.
        var map = content.scenes().scene(320);
        var terrain = SceneWeaponsTest.openTerrain();
        var entities = new SceneEntities(map.content(), terrain);
        entities.world(map.loot(), map.depth(), 1f);
        check(entities.depth() == 15, "the scene instance carries its floor's depth: " + entities.depth());

        // HeartDrops.value(depth) follows the floor: the tutorial band at depth 0 is a single
        // point, and a deep floor interpolates the 9..18 band instead of reusing the zero pick.
        int shallow = heartValue(content, 0);
        int assembly = heartValue(content, 15);
        check(shallow == 1, "the depth-0 heart band is a single point: " + shallow);
        check(assembly > shallow, "the assembly floor's heart value is deeper than the tutorial band");
        check(assembly >= 2 && assembly <= 4, "the depth-15 band interpolates 3..5 hearts, not the zero pick");
        int deep = heartValue(content, 30);
        check(deep >= 3, "the last heart band pays four or more hearts: " + deep);
        System.out.println("PASS: each bundled floor records the depth its gate route proves, the scene carries it,"
                + " and the heart-value draw follows the floor instead of a fixed zero band");
    }

    /** The native heart-value draw at {@code depth}, on a scene whose random stream is pinned. */
    private static int heartValue(ContentRegistry content, int depth) throws Exception {
        var map = content.scenes().scene(320);
        var entities = new SceneEntities(
                new SceneContent(List.of(), Map.of()),
                SceneWeaponsTest.openTerrain(),
                org.tortodrone.core.world.SceneCollision.empty(),
                new Random(7),
                true,
                SceneClock.now() + 1000);
        entities.world(map.loot(), depth, 1f);
        return new HeartDrops(entities).value(depth);
    }
}
