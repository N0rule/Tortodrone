package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneActions;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;

/**
 * A monster's fire deadline is native animation time from the tick its attack starts
 * ({@code AttackConfig.Vu()}), so a land-zero swing must connect on that same scene tick.
 * Leaving it for the next tick added a flat 50 ms of latency to every monster hit.
 */
public final class MonsterLandDeadlineTest {
    public static void main(String[] args) throws Exception {
        var fields = new HashMap<String, String>();
        fields.putAll(Map.of(
                "config",
                "Fixture/LandMonster",
                "native-type",
                "com.threerings.projectx.dungeon.data.actor.Monster",
                "kind",
                "Monster",
                "health",
                "10",
                "damage-mask",
                "2",
                "radius",
                ".2",
                "speed",
                "0"));
        fields.putAll(Map.of(
                "acquire-distance",
                "3",
                "attack-distance",
                "2",
                "attack",
                "0",
                "acquisition-interval",
                "0",
                "attack-interval",
                "100000",
                "attack.0.fires",
                "0"));
        fields.putAll(Map.of(
                "attack.0.fire-speed",
                "1",
                "attack.0.fire.0.delay",
                "0",
                "attack.0.fire.0.action",
                effect("Swing"),
                "attack.0.clear",
                "1000"));
        fields.put("attack.0.land", "0");
        new SceneActions.Spawn(fields);

        var instant = run(fields);
        int start = instant.start();
        instant.scene().advance(start, List.of(instant.player()));
        check(instant.scene().actor(instant.id()).activity() == 4, "the land-zero attack starts a swing");
        check(
                instant.events().equals(List.of("Swing")),
                "a land-zero swing connects on the tick it starts, not one scene tick later: " + instant.events());

        // The authored land is still the native deadline: no early hit, exactly one on time.
        var authored = new HashMap<>(fields);
        authored.put("attack.0.land", "80");
        var delayed = run(authored);
        int delayedStart = delayed.start();
        delayed.scene().advance(delayedStart, List.of(delayed.player()));
        check(delayed.events().isEmpty(), "an authored land waits for its native deadline: " + delayed.events());
        delayed.scene().advance(delayedStart + 79, List.of(delayed.player()));
        check(delayed.events().isEmpty(), "a deadline between scene ticks does not fire early");
        delayed.scene().advance(delayedStart + 80, List.of(delayed.player()));
        check(
                delayed.events().equals(List.of("Swing")),
                "the swing connects on the first tick at or after its authored land: " + delayed.events());
        System.out.println(
                "PASS: monster fire deadlines resolve on the scene tick that reaches them, land zero included");
    }

    private record Run(SceneEntities scene, int id, ActorState player, int start, List<String> events) {}

    private static Run run(Map<String, String> fields) throws Exception {
        var content = new SceneContent(
                List.of(new SceneContent.Entry("monster", 0, 0, 0, new SceneContent.Spec(fields))), Map.of());
        var scene = new SceneEntities(content, SceneWeaponsTest.openTerrain());
        var events = new ArrayList<String>();
        scene.attacks((actor, action) -> events.add(action.config().name()));
        int start = SceneClock.now() + 100;
        var player = new ActorState(
                219,
                1001,
                "Fixture",
                256,
                start,
                .5f,
                0,
                0,
                0,
                0,
                0,
                start,
                new StarterCatalog.Model("Fixture", Map.of()),
                false);
        return new Run(scene, scene.actors().getFirst().id(), player, start, events);
    }

    private static String effect(String name) throws java.io.IOException {
        return FireCatalog.actionJson(new FireCatalog.Action(
                FireCatalog.Kind.FIRE_EFFECT,
                new StarterCatalog.Model(name, Map.of()),
                null,
                "Source",
                "",
                "",
                0,
                0,
                0,
                0,
                true,
                0,
                0,
                0,
                0,
                false,
                List.of(),
                ""));
    }
}
