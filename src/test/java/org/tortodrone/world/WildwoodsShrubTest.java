package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/**
 * Gloaming Wildwoods bushes: the installed client strips the destroy-only damage action of every
 * {@code Block/Breakable} family member, so the shared family rule in
 * {@code content/_internal/provenance/actor-rules.properties} restores it and a hit removes the
 * shrub. The unbreakable sky-island blocks on the same floor must keep ignoring damage, which is
 * what the family boundary buys.
 */
public final class WildwoodsShrubTest {
    private static final String SHRUB = "Block/Breakable/Shrub - Sky Islands, Night";
    private static final String UNBREAKABLE = "Block/Unbreakable/Sky Islands, Night";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(380);
        var shrub = entry(map, SHRUB);
        check(
                shrub.spec().text("damage-action", "").equals("destroy"),
                "the imported Wildwoods shrub carries the shared destroy action");
        var unbreakable = entry(map, UNBREAKABLE);
        check(
                unbreakable.spec().text("damage-action", "").isEmpty(),
                "the family rule leaves unbreakable sky-island blocks alone");

        int stamp = SceneClock.now() + 5000;
        var world = new SceneEntities(map.content(), map.collision());
        int shrubId = world.actors().stream()
                .filter(a -> a.config().name().equals(SHRUB))
                .findFirst()
                .orElseThrow()
                .id();
        int unbreakableId = world.actors().stream()
                .filter(a -> a.config().name().equals(UNBREAKABLE))
                .findFirst()
                .orElseThrow()
                .id();
        world.damage(hit(), shrub.x(), shrub.y(), 0, stamp, 0);
        world.damage(hit(), unbreakable.x(), unbreakable.y(), 0, stamp, 0);
        check(world.actor(shrubId) == null, "a Wildwoods bush is removed by one normal hit");
        check(world.actor(unbreakableId) != null, "an unbreakable sky-island block survives the same hit");
        System.out.println("PASS: Wildwoods shrubs break on a hit and unbreakable sky-island blocks stay put");
    }

    private static SceneContent.Entry entry(org.tortodrone.core.world.MapScene map, String config) {
        return map.content().entries().stream()
                .filter(e -> e.spec().text("config", "").equals(config))
                .findFirst()
                .orElseThrow();
    }

    private static StarterCatalog.Model hit() {
        var damage = new FireCatalog.DataValue(
                "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                Map.of("flags", 1, "amount", 10f, "shouldReact", true, "majorReact", false));
        return new StarterCatalog.Model(
                "DamageRegion",
                Map.of(
                        "shape",
                        new FireCatalog.DataValue("Shape$Circle", Map.of("radius", 1f)),
                        "damage",
                        damage,
                        "targets",
                        List.of()));
    }
}
