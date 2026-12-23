package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import org.tortodrone.core.config.SimulationSettings;
import org.tortodrone.resources.ContentManager;

/** Deployment simulation limits reach every scene instance, not only the config file. */
public final class SceneLimitsTest {
    private SceneLimitsTest() {}

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var defaults = SceneRegistry.create(content);
        check(
                defaults.entry().simulation().entities.maxAliveMonsters()
                                == SimulationSettings.DEFAULT_MAX_ALIVE_MONSTERS
                        && defaults.entry().simulation().entities.maxEngagedMonsters()
                                == SimulationSettings.DEFAULT_MAX_ENGAGED_MONSTERS,
                "default scene bounds match the stock tuning");
        var tuned = SceneRegistry.create(content, new SimulationSettings(40, 32, 64, 6, 3, 1000));
        check(
                tuned.entry().simulation().entities.maxAliveMonsters() == 6
                        && tuned.entry().simulation().entities.maxEngagedMonsters() == 3,
                "configured monster bounds are applied to the scene");
    }
}
