package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/**
 * The Advanced Training Hall's timed button (scene 294, actor 349) and the {@code _door 2} iron
 * gate it opens. Native {@code ThresholdIntersectionCount} fires on the crossing into its
 * threshold, the {@code Delayed} callback only returns the button to its up state, and
 * {@code DoorLogic.signal} ignores {@code open} on a door that is already open: pressing the
 * button again must neither replay the gate's opening animation nor close it.
 */
public final class TrainingHallButtonTest {
    private static final String TAG = "_door 2";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(294);
        var world = new SceneEntities(map.content(), map.collision());
        SceneEntity button = null, gate = null;
        for (var entity : world.entityValues()) {
            if (entity.kind.equals("Switch")
                    && entity.spec.text("switch-mode", "").equals("button")) button = entity;
            if (entity.kind.equals("Door")
                    && List.of(entity.spec.text("tags", "").split(",")).contains(TAG)) gate = entity;
        }
        check(button != null, "the Training Hall places its timed button");
        check(gate != null, "the Training Hall places the _door 2 gate");
        check(button.spec.integer("switch-delay", 0) == 15000, "the button reset is the native 15000 ms");
        check(button.spec.text("state.0.signal", "").isEmpty(), "the button's up state signals nothing");

        int start = SceneClock.now();
        world.advance(start, List.of(knight(button.x - 3, button.y, start)));
        check(button.state == 0 && gate.flags == 0, "the gate is up and the button ready before the press");

        world.advance(start + 100, List.of(knight(button.x + .3f, button.y, start)));
        check(button.state == 1, "standing on the button presses it");
        check(gate.flags == 12, "the press starts the gate opening animation");
        int opened = gate.stateEntered;

        world.advance(start + 700, List.of(knight(button.x + .3f, button.y, start)));
        check(gate.flags == 4 && world.walkable(gate.x, gate.y, 219), "the gate finishes opening");

        world.advance(start + 15100, List.of(knight(button.x + .3f, button.y, start)));
        check(button.state == 0, "the delayed callback returns the button to its up state");
        check(gate.flags == 4 && gate.stateEntered == opened, "the gate stays open when the button resets");

        // Native needs a fresh intersection crossing: holding the button down is not a press.
        world.advance(start + 60000, List.of(knight(button.x + .3f, button.y, start)));
        check(button.state == 0, "a pawn that keeps standing on the button never presses it again");

        world.advance(start + 60100, List.of(knight(button.x - 3, button.y, start)));
        world.advance(start + 60200, List.of(knight(button.x + .3f, button.y, start)));
        check(button.state == 1, "stepping off and back on presses the button again");
        check(
                gate.flags == 4 && gate.stateEntered == opened,
                "re-signalling open to an open gate neither replays the animation nor closes it");
        check(world.walkable(gate.x, gate.y, 219), "the gate stays walkable after the second press");
        System.out.println(
                "PASS: Training Hall timed button resets without replaying its open gate, and needs a fresh crossing");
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
