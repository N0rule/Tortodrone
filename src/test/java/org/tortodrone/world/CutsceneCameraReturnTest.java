package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/**
 * The Ancient Generator's cutscene cameras are native two-state {@code DumbSwitch}es: each
 * placement authors "Startup State: Off" plus a {@code Set Tag} argument, so the floor starts
 * with every camera locked and the authored {@code next} signals step them back to the free
 * camera that follows the knight.
 *
 * <p>This pins the exported half of bug #17 on the mission floor itself: the state count and
 * startup state are exported (they are {@code actors.yml} fields, not bindings), the
 * {@code Set Tag} argument resolves into the placement's scene tags, the cameras spawn outside
 * the START state, and the authored cutscene signal returns each one. The client-side bounded
 * camera rendering is unverified here: this environment has no working GLX.
 */
public final class CutsceneCameraReturnTest {
    private static final int SCENE = 337;
    private static final String CAMERA = "Environment/Stateful Camera";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(SCENE);
        var cameras = map.content().entries().stream()
                .filter(e -> e.spec().config().name().equals(CAMERA))
                .toList();
        check(cameras.size() == 6, "six authored cutscene cameras: " + cameras.size());
        var tagged = new TreeSet<String>();
        var locked = new TreeSet<String>();
        for (var camera : cameras) {
            check(
                    camera.spec().integer("switch-states", 0) == 2,
                    "camera " + camera.key() + " carries the native two-state count");
            String tags = camera.spec().text("tags", "");
            check(!tags.isBlank(), "camera " + camera.key() + " resolves its Set Tag argument");
            tagged.addAll(Arrays.asList(tags.split(",")));
            // A camera the author leaves "On" keeps state 0 and exports no startup-state at all.
            if (camera.spec().integer("startup-state", 0) == 1) locked.addAll(Arrays.asList(tags.split(",")));
            else
                check(
                        !camera.spec().fields().containsKey("startup-state"),
                        "camera " + camera.key() + " starts On only when it authors no startup state");
        }
        check(
                locked.equals(new TreeSet<>(
                        List.of("cam_battle1", "cam_battle2", "cam_battle3", "cam_outro0", "cam_outro1"))),
                "the five Off cameras are the cutscene cameras: " + locked);
        check(
                tagged.equals(new TreeSet<>(List.of(
                        "cam_battle0", "cam_battle1", "cam_battle2", "cam_battle3", "cam_outro0", "cam_outro1"))),
                "every authored camera tag is exported: " + tagged);
        // The cutscene script that hands the camera back is exported as a tagged native signal.
        var handsBack = map.content().entries().stream()
                .filter(e -> e.spec().text("action", "").contains("\"name\":\"next\",\"tag\":\"cam_battle1\""))
                .toList();
        check(!handsBack.isEmpty(), "the authored cutscene signal that returns cam_battle1 is exported");

        var entities = new SceneEntities(map.content(), map.collision(), map.staticCollision());
        int stamp = SceneClock.now() + 100;
        entities.advance(stamp, List.of());
        for (var camera : live(entities)) {
            String tags = specification(entities, camera.id()).text("tags", "");
            boolean off = locked.contains(tags);
            check(
                    camera.entity().state() == (off ? 1 : 0),
                    "camera " + camera.id() + " (" + tags + ") spawns in its authored startup state, not "
                            + camera.entity().state());
            check(((camera.flags() & 4) == 0) == off, "camera " + camera.id() + " keeps START exactly in state 0");
            check(camera.entity().stateEntered() == camera.created(), "camera enters its startup state at creation");
        }
        var signal =
                SceneEntities.class.getDeclaredMethod("signal", String.class, String.class, int.class, String.class);
        signal.setAccessible(true);
        for (String tag : List.of("cam_battle1", "cam_outro0")) {
            int before = live(entities).size();
            int id = camera(entities, tag);
            signal.invoke(entities, tag, "next", stamp + 1, "entry:429");
            entities.advance(stamp + 2, List.of());
            var returned = live(entities).stream()
                    .filter(a -> a.id() == id)
                    .findFirst()
                    .orElseThrow();
            check(
                    returned.entity().state() == 0 && (returned.flags() & 4) != 0,
                    "next on " + tag + " returns the camera to the free state with START re-armed");
            check(live(entities).size() == before, "returning " + tag + " touches no other actor");
        }
        // Wrapping is what keeps a cutscene from freezing the view: a second next goes back to Off.
        int id = camera(entities, "cam_battle1");
        signal.invoke(entities, "cam_battle1", "next", stamp + 3, "entry:429");
        entities.advance(stamp + 4, List.of());
        var relocked =
                live(entities).stream().filter(a -> a.id() == id).findFirst().orElseThrow();
        check(
                relocked.entity().state() == 1 && (relocked.flags() & 4) == 0,
                "a further next re-locks the camera like DumbSwitchLogic wrap");
        System.out.println("PASS: the Ancient Generator cutscene cameras export their native two-state startup, resolve"
                + " their Set Tag argument and return to the free camera on the authored next signal");
    }

    /** Live camera actors, identified by the config the exporter bound. */
    private static List<org.tortodrone.core.world.ActorState> live(SceneEntities entities) {
        return entities.actors().stream()
                .filter(actor -> actor.config().name().equals(CAMERA))
                .toList();
    }

    private static org.tortodrone.core.world.SceneContent.Spec specification(SceneEntities entities, int id) {
        var spec = entities.specification(id);
        check(spec != null, "live camera " + id + " keeps its prepared spec");
        return spec;
    }

    /** The live camera the exporter tagged with this scene tag. */
    private static int camera(SceneEntities entities, String tag) {
        var matches = live(entities).stream()
                .filter(actor -> Arrays.asList(specification(entities, actor.id())
                                .text("tags", "")
                                .split(","))
                        .contains(tag))
                .toList();
        check(matches.size() == 1, "exactly one camera answers " + tag + ": " + matches.size());
        return matches.getFirst().id();
    }
}
