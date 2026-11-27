package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/**
 * Ironclaw's Stop Rockets button. The installed client strips the press action into the
 * {@code (On Signal)}/{@code (On Tag)} parameters of every One-Time button, so the shared
 * switch-mode rule restores them; pressing the Rocket Block Control button must signal
 * {@code DOWN} to its rocket-block tag and stop that group's traps.
 */
public final class RocketBlockButtonTest {
    private static final String BUTTON = "Dynamic/Switch/Button/Rocket Block Control/One-Time (Multi)";
    private static final String ROCKET = "Dynamic/Traps and Hazards/Rocket Block/Rocket Block";
    private static final String TAG = "rocketblock 1a";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(320);
        var button = map.content().entries().stream()
                .filter(e -> e.spec().text("config", "").equals(BUTTON)
                        && e.spec().text("state.1.tag", "").equals(TAG))
                .findFirst()
                .orElseThrow();
        check(
                button.spec().text("switch-mode", "").equals("button-once"),
                "the imported Ironclaw button carries the shared one-time press mode");
        check(
                button.spec().text("state.1.signal", "").equals("DOWN"),
                "the imported Stop Rockets button signals DOWN when it is pressed");
        var traps = new ArrayList<SceneEntity>();
        var world = new SceneEntities(map.content(), map.collision());
        for (var entity : world.entityValues())
            if (entity.kind.equals("Trap")
                    && entity.spec.text("config", "").equals(ROCKET)
                    && List.of(entity.spec.text("tags", "").split(",")).contains(TAG)) traps.add(entity);
        check(traps.size() >= 2, "the floor places rocket blocks for the button's tag");

        // The authored QUICK trap cycle is up between 2 s and 4 s of its 4 s period, so a stamp
        // in that window proves the traps fire before the press and stay down at the same phase
        // afterwards, without a client and without any tick that runs the rockets themselves.
        int stamp = (SceneClock.now() / 4000 + 1) * 4000 + 2500;
        world.advance(stamp, List.of());
        for (var trap : traps) check(trap.state == 2, "the rocket block is up before the press");
        world.advance(stamp + 100, List.of(knight(button.x() + .3f, button.y(), stamp)));
        for (var trap : traps)
            check(trap.cycle.equals("DOWN") && trap.state == 0, "pressing the button stops the rocket block");
        world.advance(stamp + 30000, List.of(knight(button.x() + .3f, button.y(), stamp)));
        for (var trap : traps) check(trap.state == 0, "a pressed one-time button never restarts them");
        System.out.println("PASS: Ironclaw's Stop Rockets button halts its rocket blocks");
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
                0,
                stamp,
                new StarterCatalog.Model("Character/PC/Level", Map.of()),
                false);
    }
}
